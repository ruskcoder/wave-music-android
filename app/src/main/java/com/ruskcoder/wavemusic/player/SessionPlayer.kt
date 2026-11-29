package com.ruskcoder.wavemusic.player

import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.ruskcoder.wavemusic.ui.PlayerViewModel
import com.ruskcoder.wavemusic.ui.Status
import com.ruskcoder.wavemusic.ui.UiState

/**
 * What the media session (notification, lock screen, headset buttons) sees and controls.
 *
 * Wave hands songs between players (crossfade), so the session can't hold one directly. This
 * player mirrors the view model's state instead (one item: the song now loaded) and forwards the
 * session's commands back to it. Call [update] whenever the state changes.
 */
@OptIn(UnstableApi::class)
class SessionPlayer(private val vm: PlayerViewModel) : SimpleBasePlayer(Looper.getMainLooper()) {

    private var ui: UiState = UiState()

    fun update(state: UiState) {
        ui = state
        invalidateState()
    }

    override fun getState(): State {
        val s = ui
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                // Android Auto and other browsers start playback by setting items; the view
                // model builds the real queue (see AutoLibrary), so these are accepted as-is.
                Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_CHANGE_MEDIA_ITEMS,
                Player.COMMAND_PREPARE,
            )
            .apply {
                if (s.hasNext) addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            }
            .build()
        val builder = State.Builder().setAvailableCommands(commands)
        val id = s.currentId ?: return builder.setPlaybackState(Player.STATE_IDLE).build()

        val metadata = MediaMetadata.Builder()
            .setTitle(s.title ?: "Loading…")
            .setArtist(s.artist)
            .setAlbumTitle(s.queueName)
            .setArtworkUri((s.artworkUrl ?: s.thumbnailUrl)?.let(Uri::parse))
            .build()
        val item = MediaItemData.Builder(id)
            .setMediaItem(MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build())
            .setMediaMetadata(metadata)
            .setDurationUs(if (s.durationMs > 0) s.durationMs * 1000 else androidx.media3.common.C.TIME_UNSET)
            .setIsSeekable(s.durationMs > 0)
            .build()

        val loading = s.status == Status.Resolving || s.status == Status.Buffering
        return builder
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(
                when {
                    loading -> Player.STATE_BUFFERING
                    s.status == Status.Ended -> Player.STATE_ENDED
                    else -> Player.STATE_READY
                },
            )
            // While loading the song is about to play, so show the pause button.
            .setPlayWhenReady(s.isPlaying || loading, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs { vm.livePositionMs() }
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (ui.status == Status.Ended && playWhenReady) {
            vm.seekTo(0f)
            vm.setPlaying(true)
        } else {
            vm.setPlaying(playWhenReady)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> vm.skipNext()
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> vm.skipPrevious()
            else -> vm.seekToMs(positionMs)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> =
        Futures.immediateVoidFuture()

    override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> =
        Futures.immediateVoidFuture()

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        vm.stop()
        return Futures.immediateVoidFuture()
    }
}
