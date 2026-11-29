package com.ruskcoder.wavemusic.ui.settings

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.LocalNavEntry
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import org.json.JSONArray

private const val DISCORD_LOGIN = "https://discord.com/login"

/**
 * Discord sign-in in a web page. You sign in on Discord's own page; once it reaches the app,
 * Wave reads the session token from the page's storage to publish your listening status.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DiscordLoginScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val wave = app.player.getApplication<WaveApp>()
    var loading by remember { mutableStateOf(true) }
    var done by remember { mutableStateOf(false) }
    val entry = LocalNavEntry.current
    androidx.compose.runtime.SideEffect {
        entry?.title = "Sign in to Discord"
        entry?.barSolid = 1f
    }

    FrostedPage {
        AndroidView(
            factory = { context ->
                // Start signed out, so an old session doesn't skip the sign-in page.
                WebStorage.getInstance().deleteAllData()
                WebView(context).apply {
                    // AndroidView defaults to WRAP_CONTENT, which makes the WebView size its viewport
                    // to the content. Discord's layout is height: 100%, so it collapses to 0 and the
                    // form ends up off screen. A fixed (parent-sized) height gives it a real viewport.
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(colors.background.toArgb())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    // Discord's login (and its hCaptcha) refuses Android WebViews, which it spots by
                    // the "; wv" and "Version/4.0" markers. Without them the page sees plain Chrome.
                    settings.userAgentString = settings.userAgentString
                        .replace("; wv)", ")")
                        .replace(Regex("""Version/\d+(\.\d+)* """), "")
                    val page = this
                    CookieManager.getInstance().apply {
                        setAcceptCookie(true)
                        // hCaptcha runs in a cross-site iframe and needs its own cookies.
                        setAcceptThirdPartyCookies(page, true)
                    }
                    webChromeClient = WebChromeClient()
                    fun finish(token: String) {
                        if (done) return
                        done = true
                        wave.discord.signIn(token)
                        app.toast("Discord connected")
                        app.navigator.pop()
                    }
                    fun readToken(view: WebView, attempt: Int = 0) {
                        // Discord hides localStorage from its own window; a fresh iframe sees it.
                        view.evaluateJavascript(
                            "(function(){var i=document.createElement('iframe');document.body.appendChild(i);" +
                                "var t=i.contentWindow.localStorage.token;i.remove();return t||null;})()",
                        ) { raw ->
                            val token = runCatching { JSONArray("[$raw]").optString(0) }.getOrNull()
                                ?.trim('"')
                                ?.takeIf { it.isNotBlank() && it != "null" }
                            if (token != null) {
                                view.post { finish(token) }
                            } else if (!done && attempt < 20) {
                                view.postDelayed({ readToken(view, attempt + 1) }, 500)
                            }
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            loading = true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            loading = false
                        }

                        // Once signed in, the page calls Discord's API with the token in a header.
                        // That's the most reliable place to pick it up.
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            if (!done && request.url.host?.endsWith("discord.com") == true && request.url.path?.startsWith("/api/") == true) {
                                val auth = request.requestHeaders.entries
                                    .firstOrNull { it.key.equals("Authorization", ignoreCase = true) }?.value
                                if (!auth.isNullOrBlank() && auth != "null" && auth != "undefined" && !auth.startsWith("Bot ") && !auth.startsWith("Bearer ")) {
                                    view.post { finish(auth) }
                                }
                            }
                            return null
                        }

                        // Discord moves to the app with pushState, which only shows up here.
                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            if (!done && url != null && (url.contains("/channels/") || url.endsWith("/app"))) readToken(view)
                        }
                    }
                    loadUrl(DISCORD_LOGIN)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = contentPadding.calculateTopPadding()),
        )
        if (loading) {
            Box(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding()), contentAlignment = Alignment.TopCenter) {
                LinearProgressIndicator(color = colors.accent)
            }
        }
    }
}
