package com.ruskcoder.wavemusic.data.spotify

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The headers the web player sends with its requests. Held in memory only. */
class SpotifyTokens(val authorization: String, val clientToken: String?, val appVersion: String?) {
    private val at = SystemClock.elapsedRealtime()
    val fresh get() = SystemClock.elapsedRealtime() - at < 45 * 60_000
}

/**
 * Gets access tokens by loading Spotify's own web player out of sight and reading the headers of
 * its first data request, so Wave needn't follow the changing codes its token call is signed with.
 *
 * The page is closed as soon as that's seen. Until then everything that would make it a playback
 * device or send listening events is blocked: this is for the library, not for playing.
 */
class SpotifySession(private val context: Context, private val account: SpotifyAccount) {
    private val lock = Mutex()
    @Volatile private var tokens: SpotifyTokens? = null

    fun clear() {
        tokens = null
    }

    /** Current tokens; [rejected] are ones Spotify just turned down. */
    suspend fun get(rejected: SpotifyTokens? = null): SpotifyTokens = lock.withLock {
        tokens?.takeIf { it !== rejected && it.fresh }?.let { return@withLock it }
        tokens = null
        // Also keeps a dead session out of the cookie jar while the user signs in again.
        if (account.state.value.expired) throw SpotifySignedOut()
        val cookie = account.cookie ?: throw SpotifySignedOut()
        val got = load(cookie) ?: throw java.io.IOException("Spotify didn't respond. Try again.")
        // Signed out, or in as someone else, while it loaded: not this account's tokens.
        if (account.cookie != cookie) throw SpotifySignedOut()
        got.also { tokens = it }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun load(cookie: String): SpotifyTokens? = withContext(Dispatchers.Main) {
        val found = CompletableDeferred<SpotifyTokens>()
        val jar = CookieManager.getInstance()
        jar.setAcceptCookie(true)
        // Kept as they are when there (Spotify renews them); signing out of Google clears the jar.
        if (!SpotifyAccount.hasSession(jar.getCookie("https://open.spotify.com"))) cookie.split(";").map { it.trim() }.filter { it.startsWith("sp_") }.forEach {
            jar.setCookie("https://open.spotify.com", "$it; Domain=.spotify.com; Path=/; Secure; SameSite=None")
        }
        val web = WebView(context)
        try {
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.blockNetworkImage = true
            web.settings.userAgentString = USER_AGENT
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val host = request.url.host.orEmpty()
                    val path = request.url.path.orEmpty()
                    if (host == "api-partner.spotify.com" && path.startsWith("/pathfinder/")) {
                        val h = request.requestHeaders.mapKeys { it.key.lowercase() }
                        h["authorization"]?.takeIf { it.startsWith("Bearer ") }?.let {
                            found.complete(SpotifyTokens(it, h["client-token"], h["spotify-app-version"]))
                        }
                    }
                    return if (blocked(host, path)) WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0))) else null
                }
            }
            web.loadUrl("https://open.spotify.com/")
            withTimeoutOrNull(30_000) { found.await() }
        } finally {
            web.stopLoading()
            web.destroy()
        }
    }

    companion object {
        /** The desktop web player: phones are sent a cut-down site. */
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"

        /** Playback, device and event services, and anything that isn't Spotify's own site. */
        fun blocked(host: String, path: String): Boolean {
            val own = listOf("spotify.com", "spotifycdn.com", "scdn.co").any { host == it || host.endsWith(".$it") }
            return !own || "dealer" in host || path.startsWith("/track-playback/") || path.startsWith("/connect-state/") ||
                path.startsWith("/melody/") || "gabo-receiver" in path || path.endsWith("/events")
        }
    }
}
