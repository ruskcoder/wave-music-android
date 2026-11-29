package com.ruskcoder.wavemusic.ui.settings

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.toArgb
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.innertube.YouTubeMusic
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.LocalNavEntry
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.launch

private const val LOGIN_URL = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"

/**
 * Google sign-in for YouTube Music, in a web page. You sign in on Google's own page; once it lands
 * on music.youtube.com, the session cookie is kept so Wave can read and edit your library.
 * Your password never passes through Wave.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val wave = app.player.getApplication<WaveApp>()
    var loading by remember { mutableStateOf(true) }
    var done by remember { mutableStateOf(false) }
    val entry = LocalNavEntry.current
    androidx.compose.runtime.SideEffect {
        entry?.title = "Sign in"
        entry?.barSolid = 1f
    }

    FrostedPage {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    // Match the page so it doesn't flash black between Google's pages.
                    setBackgroundColor(colors.background.toArgb())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            loading = true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            loading = false
                            if (done || url == null || !url.startsWith(YouTubeMusic.ORIGIN)) return
                            val cookie = CookieManager.getInstance().getCookie(YouTubeMusic.ORIGIN) ?: return
                            if (YouTubeMusic.sapisid(cookie) == null) return
                            done = true
                            wave.account.signIn(cookie)
                            app.scope.launch {
                                val info = runCatching { wave.ytm.account() }.getOrNull()
                                wave.account.setInfo(info)
                                app.library.refreshAccount()
                                wave.likes.refresh()
                                app.toast(info?.name?.let { "Signed in as $it" } ?: "Signed in")
                            }
                            app.navigator.pop()
                        }
                    }
                    loadUrl(LOGIN_URL)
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
