package com.ruskcoder.wavemusic.ui

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.compose.ui.graphics.Color as ComposeColor
import com.ruskcoder.wavemusic.data.AccentMode
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ruskcoder.wavemusic.ui.shell.WaveShell
import com.ruskcoder.wavemusic.ui.theme.WaveTheme

class MainActivity : ComponentActivity() {

    /** One player for the app (see [com.ruskcoder.wavemusic.WaveApp.player]), shared by every screen. */
    private val playerViewModel: PlayerViewModel get() = (application as com.ruskcoder.wavemusic.WaveApp).player

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by playerViewModel.settings.collectAsStateWithLifecycle()
            val dark = settings.darkTheme

            DisposableEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }

            val ui by playerViewModel.ui.collectAsStateWithLifecycle()
            val seed: ComposeColor? = when (settings.accentMode) {
                AccentMode.None -> null
                AccentMode.Wallpaper ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ComposeColor(getColor(android.R.color.system_accent1_500))
                    } else {
                        null
                    }
                // Monochrome until a song gives us a colour.
                AccentMode.AlbumArt -> ui.artSeed?.let { ComposeColor(it) }
                AccentMode.Custom -> ComposeColor(settings.accentColor)
            }

            WaveTheme(dark = dark, seed = seed, surfaceTint = settings.surfaceTint) {
                androidx.compose.foundation.layout.Box {
                    WaveShell(playerViewModel)
                    com.ruskcoder.wavemusic.ui.player.VideoFullscreen(playerViewModel)
                }
            }
        }
    }
}
