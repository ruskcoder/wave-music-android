package com.ruskcoder.wavemusic.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps downloads going with the screen off or the app in the background. Android freezes or
 * cuts the network of a background app, so while any song is queued or downloading this runs as
 * a foreground service with a progress notification, holding the CPU and Wi-Fi awake. It stops
 * itself once the queue is empty.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var started = false
    /** Songs this run has seen in the queue, for "3 of 12". */
    private val batch = LinkedHashSet<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                },
            )
        }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wave:downloads")
            .apply { setReferenceCounted(false) }
        @Suppress("DEPRECATION")
        wifiLock = applicationContext.getSystemService(WifiManager::class.java)
            ?.createWifiLock(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_HIGH_PERF else WifiManager.WIFI_MODE_FULL,
                "wave:downloads",
            )
            ?.apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must go foreground promptly after startForegroundService, even if there's nothing left.
        goForeground(notification(0, 0, null))
        if (!started) {
            started = true
            wakeLock?.acquire(6 * 60 * 60 * 1000L)
            wifiLock?.acquire()
            val downloads = (application as WaveApp).downloads
            scope.launch {
                downloads.states.collectLatest { states ->
                    val active = states.filterValues { it !is DownloadState.Done }
                    batch += active.keys
                    // Forget songs removed mid-run, so the count stays honest.
                    batch.retainAll(states.keys)
                    if (active.isEmpty()) {
                        stopSelf()
                        return@collectLatest
                    }
                    val done = batch.count { states[it] is DownloadState.Done }
                    val running = active.values.filterIsInstance<DownloadState.Running>().firstOrNull()
                    val fraction = running?.takeIf { it.total > 0 }?.let { it.done.toFloat() / it.total }
                    getSystemService(NotificationManager::class.java)
                        .notify(ID, notification(done, batch.size, fraction))
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 caps data-sync services at 6 hours a day; stop cleanly when told. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        if (wifiLock?.isHeld == true) wifiLock?.release()
        super.onDestroy()
    }

    private fun goForeground(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, ID, n, type)
    }

    private fun notification(done: Int, total: Int, fraction: Float?): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Overall progress: finished songs plus however far the current one is.
        val progress = if (total > 0) ((done + (fraction ?: 0f)) / total * 1000).toInt() else 0
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(com.composables.icons.lucide.R.drawable.lucide_ic_download)
            .setContentTitle("Downloading songs")
            .setContentText(if (total > 0) "${(done + 1).coerceAtMost(total)} of $total" else "Starting…")
            .setProgress(1000, progress, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID = 4107

        /** Starts the service if it isn't running; called whenever songs are queued. */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            }
        }
    }
}
