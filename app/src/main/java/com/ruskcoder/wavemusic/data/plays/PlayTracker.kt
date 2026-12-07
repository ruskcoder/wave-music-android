package com.ruskcoder.wavemusic.data.plays

import android.os.SystemClock
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.isOnline
import java.util.TimeZone
import java.util.UUID

/** What the player knows about the song playing, asked for when it's written down. */
data class PlayContext(val song: Song, val durationMs: Long, val queueName: String?, val shuffled: Boolean, val loopMode: String)

/**
 * Follows playback and writes down every play: time actually heard (not position, so seeking and
 * buffering don't count), where in the song, seeks, pauses, and how it started and ended. Each time
 * round of a song on repeat is a play of its own. Saved every few seconds, so being killed loses
 * little. Main thread only.
 */
class PlayTracker(private val wave: WaveApp, private val contextOf: (videoId: String) -> PlayContext) {

    private class Session(val videoId: String, val startReason: String, var lastPos: Long) {
        val uid: String = UUID.randomUUID().toString()
        /** 0 until it first makes a sound. */
        var startedAt = 0L
        var startPos = 0L
        var maxPos = 0L
        var heard = 0L
        var seeks = 0
        var pauses = 0
        var downloaded = false
        var offline = false
        var ytAccount: String? = null
        var report: YtPlayReport? = null
        var scrobbled = false
        lateinit var context: PlayContext

        // The stretch being heard now, while audio is coming out.
        var playing = false
        var segFrom = 0L
        var segAt = 0L
        var segClock = 0L

        var unsaved = ArrayList<PlaySegment>()
        var savedClock = 0L

        fun heardNow(): Long = heard + if (playing) SystemClock.elapsedRealtime() - segClock else 0
    }

    private var session: Session? = null

    /** A song is loaded (playing, or about to). */
    val active: Boolean get() = session != null

    fun begin(videoId: String, startReason: String, positionMs: Long = 0) {
        end("replaced", session?.lastPos ?: 0)
        session = Session(videoId, startReason, positionMs)
    }

    /** Audio started or stopped coming out, at [positionMs] of [videoId]. */
    fun setPlaying(videoId: String, playing: Boolean, positionMs: Long) {
        // Nothing open and playing: it's being played again after it ended.
        if (session == null && playing) begin(videoId, "replayed", positionMs)
        val s = session ?: return
        if (playing == s.playing) return
        if (playing) {
            if (s.startedAt == 0L) start(s, positionMs)
            open(s, positionMs)
        } else {
            close(s, positionMs)
            save(s, null)
        }
    }

    /** Paused, by the user or another app (buffering isn't a pause). */
    fun paused() {
        session?.let { if (it.startedAt != 0L) it.pauses++ }
    }

    /** A jump within the song. One back to its start, once it's been listened to, is a new play. */
    fun seeked(fromMs: Long, toMs: Long) {
        val s = session ?: return
        if (s.startedAt == 0L) return
        val playing = s.playing
        if (toMs < RESTART_WITHIN_MS && fromMs >= COUNTED_MS && s.heardNow() >= COUNTED_MS) {
            end("restarted", fromMs)
            begin(s.videoId, "restarted", toMs)
            if (playing) setPlaying(s.videoId, true, toMs)
            return
        }
        s.seeks++
        moved(fromMs, toMs)
    }

    /** The position jumped without the user seeking (a retry, the video being merged in). */
    fun moved(fromMs: Long, toMs: Long) {
        val s = session ?: return
        if (!s.playing) return
        close(s, fromMs)
        open(s, toMs)
    }

    /** Called a few times a second while a song is loaded. */
    fun tick(positionMs: Long) {
        val s = session ?: return
        if (!s.playing) return
        s.lastPos = positionMs
        if (SystemClock.elapsedRealtime() - s.savedClock < SAVE_EVERY_MS) return
        close(s, positionMs)
        open(s, positionMs)
        save(s, null)
    }

    fun end(reason: String, positionMs: Long) {
        val s = session ?: return
        session = null
        close(s, positionMs)
        // Never made a sound (skipped while loading, or loaded paused): not a play.
        if (s.startedAt != 0L) save(s, reason)
    }

    private fun start(s: Session, positionMs: Long) {
        s.startedAt = System.currentTimeMillis()
        s.startPos = positionMs.coerceAtLeast(0)
        s.offline = !isOnline(wave)
        s.downloaded = wave.downloads.fileFor(s.videoId) != null
        // Taken now, while it's surely this song's: by the end the queue may be a different one.
        s.context = contextOf(s.videoId)
        if (wave.settings.state.value.syncHistory) s.ytAccount = wave.account.key
        s.report = s.ytAccount?.let { YtPlayReport(wave, s.uid, s.videoId, it).also(YtPlayReport::started) }
        s.savedClock = SystemClock.elapsedRealtime()
        // The row exists from the first moment, so its YouTube status has somewhere to go.
        save(s, null)
    }

    private fun open(s: Session, positionMs: Long) {
        s.playing = true
        s.segFrom = positionMs.coerceAtLeast(0)
        s.segAt = System.currentTimeMillis()
        s.segClock = SystemClock.elapsedRealtime()
        s.lastPos = s.segFrom
        s.maxPos = maxOf(s.maxPos, s.segFrom)
    }

    private fun close(s: Session, positionMs: Long) {
        if (!s.playing) return
        s.playing = false
        val to = positionMs.coerceAtLeast(s.segFrom)
        val heard = SystemClock.elapsedRealtime() - s.segClock
        s.lastPos = to
        s.maxPos = maxOf(s.maxPos, to)
        s.heard += heard
        if (heard > 0) {
            s.unsaved.add(PlaySegment(s.segFrom, to, s.segAt, heard))
            s.report?.heard(s.segFrom, to)
        }
    }

    private fun save(s: Session, endReason: String?) {
        s.savedClock = SystemClock.elapsedRealtime()
        // The length can come in a little after the song starts.
        if (s.context.durationMs <= 0 && endReason == null) s.context = contextOf(s.videoId)
        val c = s.context
        wave.plays.save(
            PlayRow(
                uid = s.uid,
                song = c.song,
                startedAtMs = s.startedAt,
                updatedAtMs = System.currentTimeMillis(),
                tzOffsetMin = TimeZone.getDefault().getOffset(s.startedAt) / 60_000,
                heardMs = s.heard,
                startPosMs = s.startPos,
                endPosMs = s.lastPos,
                maxPosMs = s.maxPos,
                durationMs = c.durationMs,
                seeks = s.seeks,
                pauses = s.pauses,
                startReason = s.startReason,
                endReason = endReason,
                queueName = c.queueName,
                shuffled = c.shuffled,
                loopMode = c.loopMode,
                offline = s.offline,
                downloaded = s.downloaded,
                ytAccount = s.ytAccount,
            ),
            s.unsaved,
        )
        s.unsaved = ArrayList()
        if (!s.scrobbled && com.ruskcoder.wavemusic.data.scrobble.Scrobbler.counts(s.heard, c.durationMs)) {
            s.scrobbled = true
            wave.scrobbler.scrobble(c.song, c.durationMs, s.startedAt)
        }
        s.report?.send(c.durationMs, playing = endReason == null && s.playing, final = endReason != null)
    }

    private companion object {
        const val SAVE_EVERY_MS = 10_000L
        const val COUNTED_MS = 30_000L
        const val RESTART_WITHIN_MS = 3_000L
    }
}
