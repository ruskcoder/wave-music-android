package com.ruskcoder.wavemusic.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.ui.MainActivity
import com.ruskcoder.wavemusic.ui.Status
import com.ruskcoder.wavemusic.ui.UiState

/**
 * The home-screen player: artwork, title and artist, with previous, play/pause and next. Tapping
 * the rest opens the app. The player pushes its state here as it changes ([update]); the buttons
 * come back as broadcasts and act on the app-wide player.
 */
class WaveWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        lastKey = null
        update(context, (context.applicationContext as WaveApp).player.ui.value)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val player = (context.applicationContext as WaveApp).player
        when (intent.action) {
            ACTION_TOGGLE -> player.togglePause()
            ACTION_NEXT -> player.skipNext()
            ACTION_PREVIOUS -> player.skipPrevious()
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val ACTION_TOGGLE = "com.ruskcoder.wavemusic.widget.TOGGLE"
        private const val ACTION_NEXT = "com.ruskcoder.wavemusic.widget.NEXT"
        private const val ACTION_PREVIOUS = "com.ruskcoder.wavemusic.widget.PREVIOUS"

        private var lastKey: List<Any?>? = null
        private var artUrl: String? = null
        private var art: Bitmap? = null

        /** Redraws every Wave widget for [ui]; does nothing when there are none or nothing changed. */
        fun update(context: Context, ui: UiState) {
            // Called on every player tick: only what the widget shows is compared, before any IPC.
            val playing = ui.isPlaying || ui.status == Status.Resolving || ui.status == Status.Buffering
            val url = ui.thumbnailUrl
            val key = listOf(ui.currentId, ui.title, ui.artist, playing, url, ui.hasNext)
            if (key == lastKey) return
            lastKey = key
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, WaveWidget::class.java)) }.getOrNull()
            if (ids == null || ids.isEmpty()) return
            if (url != artUrl) {
                artUrl = url
                art = null
                if (url != null) loadArt(context, url)
            }
            push(context, manager, ids, ui, playing)
        }

        private fun loadArt(context: Context, url: String) {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(256)
                .allowHardware(false)
                .target(onSuccess = { drawable ->
                    if (artUrl != url) return@target
                    art = rounded(drawable.toBitmap(256, 256))
                    lastKey = null
                    update(context, (context.applicationContext as WaveApp).player.ui.value)
                })
                .build()
            context.imageLoader.enqueue(request)
        }

        private fun push(context: Context, manager: AppWidgetManager, ids: IntArray, ui: UiState, playing: Boolean) {
            val views = RemoteViews(context.packageName, R.layout.widget_player)
            val hasSong = ui.currentId != null
            views.setTextViewText(R.id.widget_title, if (hasSong) ui.title ?: "Loading…" else "Nothing playing")
            views.setTextViewText(R.id.widget_artist, if (hasSong) ui.artist.orEmpty() else "Open Wave to pick some music")
            views.setViewVisibility(R.id.widget_artist, if (hasSong && ui.artist.isNullOrBlank()) View.GONE else View.VISIBLE)
            val bitmap = art
            if (bitmap != null && hasSong) {
                views.setImageViewBitmap(R.id.widget_art, bitmap)
            } else {
                views.setImageViewResource(R.id.widget_art, R.drawable.widget_art_placeholder)
            }
            views.setImageViewResource(R.id.widget_play, if (playing) R.drawable.immersive_pause else R.drawable.immersive_play)
            views.setContentDescription(R.id.widget_play, if (playing) "Pause" else "Play")
            views.setOnClickPendingIntent(R.id.widget_play, broadcast(context, ACTION_TOGGLE, 1))
            views.setOnClickPendingIntent(R.id.widget_next, broadcast(context, ACTION_NEXT, 2))
            views.setOnClickPendingIntent(R.id.widget_previous, broadcast(context, ACTION_PREVIOUS, 3))
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            runCatching { manager.updateAppWidget(ids, views) }
        }

        private fun broadcast(context: Context, action: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                code,
                Intent(context, WaveWidget::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        /** Widgets can't clip their views, so the artwork's corners are rounded in the bitmap. */
        private fun rounded(source: Bitmap): Bitmap {
            val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            val radius = source.width * 0.12f
            Canvas(out).drawRoundRect(RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()), radius, radius, paint)
            return out
        }
    }
}
