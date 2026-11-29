package com.ruskcoder.wavemusic.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.ui.PlayerViewModel
import com.ruskcoder.wavemusic.ui.Status
import kotlinx.coroutines.delay

/** The video drawn into an inline box (the player's artwork slot), fitted to its aspect ratio. */
@Composable
internal fun InlineVideo(player: Player, aspect: Float, modifier: Modifier = Modifier) {
    // A TextureView, so the rounded clip of the artwork box applies to the video too.
    PlayerSurface(player = player, modifier = modifier.aspectRatio(aspect), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
}

/**
 * The video over the whole app: system bars hidden, rotated to landscape for a landscape video.
 * Lives above the shell (not inside the player sheet) so it survives the rotation recreating the
 * activity. Tap to show the controls; back or the button exits.
 */
@Composable
fun VideoFullscreen(viewModel: PlayerViewModel) {
    val fullscreen by viewModel.videoFullscreen.collectAsStateWithLifecycle()
    val player by viewModel.videoPlayer.collectAsStateWithLifecycle()
    val p = player
    if (!fullscreen || p == null) return
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val exit = { viewModel.setVideoFullscreen(false) }

    BackHandler(onBack = exit)
    val activity = LocalContext.current.findActivity()
    val landscapeVideo = ui.videoAspect >= 1f
    DisposableEffect(activity, landscapeVideo) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        if (landscapeVideo) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            // Rotating recreates the activity and disposes this; leave the state alone then,
            // or it would rotate straight back.
            if (activity?.isChangingConfigurations != true) {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    LaunchedEffect(controlsVisible, ui.isPlaying) {
        if (controlsVisible && ui.isPlaying) {
            delay(3_000)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { controlsVisible = !controlsVisible },
        contentAlignment = Alignment.Center,
    ) {
        PlayerSurface(player = p, modifier = Modifier.aspectRatio(ui.videoAspect), surfaceType = SURFACE_TYPE_SURFACE_VIEW)

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
                Box(Modifier.align(Alignment.Center)) {
                    V8PlayButton(
                        isLoading = ui.status == Status.Buffering || ui.status == Status.Resolving,
                        isEnded = ui.status == Status.Ended,
                        isPlaying = ui.isPlaying,
                        onClick = {
                            if (ui.status == Status.Ended) viewModel.seekTo(0f)
                            viewModel.togglePause()
                        },
                    )
                }
                Surface(
                    onClick = exit,
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.immersive_fullscreen_exit),
                            contentDescription = "Exit full screen",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
