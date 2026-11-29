package com.ruskcoder.wavemusic.player

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.ruskcoder.wavemusic.WaveApp

/**
 * Hosts the media session so the system shows the playback notification and lock-screen
 * controls, keeps playback alive in the background, and lets Android Auto and other media
 * browsers find the library (see [AutoLibrary]). The session belongs to the app-wide player
 * ([WaveApp.player]); asking for it creates the player if a car connects with the app closed.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private val session: MediaLibrarySession
        get() = (application as WaveApp).let { app ->
            app.player // Creates the player, and with it the session, when nothing has yet.
            requireNotNull(app.mediaSession)
        }

    override fun onCreate() {
        super.onCreate()
        addSession(session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away while paused ends it; while playing, playback carries on.
        val player = session.player
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        (application as WaveApp).mediaSession?.let(::removeSession)
        super.onDestroy()
    }
}
