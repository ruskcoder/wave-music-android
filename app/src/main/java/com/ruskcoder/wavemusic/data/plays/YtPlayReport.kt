package com.ruskcoder.wavemusic.data.plays

import android.util.Log
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.innertube.PlayTracking
import com.ruskcoder.wavemusic.data.isOnline
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Tells YouTube about one play the way its website does: that it started, then every few seconds
 * which parts have been heard, and when it's over. YouTube takes a skip from the play ending early.
 * Parts that fail to send go with the next report; a play that never got through at all is sent
 * from the database later.
 */
class YtPlayReport(private val wave: WaveApp, private val uid: String, private val videoId: String, private val account: String) {

    private val lock = Mutex()
    private val unsent = ArrayList<Pair<Long, Long>>()
    @Volatile private var tracking: PlayTracking? = null

    fun started() {
        wave.appScope.launch {
            val ok = lock.withLock { connect() }
            if (ok) runCatching { flushPending(wave, account, uid) }
        }
    }

    fun heard(fromMs: Long, toMs: Long) {
        if (toMs <= fromMs) return
        synchronized(unsent) {
            // Carries straight on from the last stretch: one longer stretch.
            val last = unsent.lastOrNull()
            if (last != null && last.second == fromMs) unsent[unsent.size - 1] = last.first to toMs else unsent.add(fromMs to toMs)
        }
    }

    fun send(durationMs: Long, playing: Boolean, final: Boolean) {
        wave.appScope.launch {
            // The last report has nothing after it to carry what it fails to send.
            for (attempt in 0 until if (final) 3 else 1) {
                if (attempt > 0) delay(attempt * 5_000L)
                if (lock.withLock { trySend(durationMs, playing, final) }) return@launch
                // Never got through: it's in the database, to be sent whole later.
                if (tracking == null) return@launch
            }
        }
    }

    private fun allowed() = wave.account.key == account && wave.settings.state.value.syncHistory

    private suspend fun connect(): Boolean {
        if (tracking != null) return true
        if (!allowed() || !isOnline(wave)) return false
        return runCatching {
            val t = wave.ytm.playTracking(videoId)
            wave.ytm.reportPlayStart(t)
            tracking = t
            wave.plays.markReported(uid)
        }.onFailure { Log.w(TAG, "Couldn't report $videoId starting", it) }.isSuccess
    }

    private suspend fun trySend(durationMs: Long, playing: Boolean, final: Boolean): Boolean {
        if (!allowed()) return true
        val parts = synchronized(unsent) { unsent.toList() }
        if (parts.isEmpty() && !final) return true
        if (!connect()) return false
        val t = tracking ?: return false
        return runCatching { wave.ytm.reportWatchTime(t, parts, durationMs, playing, final) }
            .onSuccess {
                synchronized(unsent) {
                    // The last one may have grown (see [heard]) while being sent: keep the new part.
                    val last = parts.lastOrNull() ?: return@synchronized
                    val now = unsent[parts.size - 1]
                    unsent.subList(0, parts.size).clear()
                    if (now.second > last.second) unsent.add(0, last.second to now.second)
                }
            }
            .onFailure { Log.w(TAG, "Couldn't report watch time for $videoId", it) }
            .isSuccess
    }

    private companion object {
        const val TAG = "WaveHistory"
        val flushing = Mutex()

        /** Sends plays from while the phone was offline. */
        suspend fun flushPending(wave: WaveApp, account: String, currentUid: String) {
            if (!flushing.tryLock()) return
            try {
                for (p in wave.plays.pending(account, currentUid)) {
                    if (wave.account.key != account || !wave.settings.state.value.syncHistory || !isOnline(wave)) return
                    runCatching {
                        val t = wave.ytm.playTracking(p.videoId)
                        wave.ytm.reportPlayStart(t)
                        // From here it's in the history; sending it again would count it twice.
                        wave.plays.markReported(p.uid)
                        wave.ytm.reportWatchTime(t, p.segments.filter { it.second > it.first }, p.durationMs, playing = false, final = true)
                    }.onFailure {
                        Log.w(TAG, "Couldn't report offline play of ${p.videoId}", it)
                        wave.plays.markTried(p.uid)
                    }
                    delay(1_000)
                }
            } finally {
                flushing.unlock()
            }
        }
    }
}
