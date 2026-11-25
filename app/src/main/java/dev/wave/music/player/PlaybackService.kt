package dev.wave.music.player

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.wave.music.WaveApp

/**
 * Hosts the media session so the system shows the playback notification and lock-screen
 * controls, and keeps playback alive in the background. The session itself is created by the
 * player view model (see [WaveApp.mediaSession]); this service only publishes it.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private val session: MediaSession? get() = (application as WaveApp).mediaSession

    override fun onCreate() {
        super.onCreate()
        session?.let(::addSession)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away while paused ends it; while playing, playback carries on.
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.let(::removeSession)
        super.onDestroy()
    }
}
