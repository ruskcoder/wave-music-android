package com.ruskcoder.wavemusic.ui.wrapped

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.wrapped.ListeningAge
import com.ruskcoder.wavemusic.data.wrapped.WrappedStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** The listener's year, told a page at a time. Its own window, over whatever was open. */
class WrappedActivity : ComponentActivity() {
    private val wave get() = application as WaveApp
    private lateinit var audio: WrappedAudio
    private var state by mutableStateOf<WrappedState>(WrappedState.Loading)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setOnAudioFocusChangeListener { change -> if (change < 0) audio.hold(true) else audio.hold(false) }
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        wave.player.setPlaying(false)
        audio = WrappedAudio(wave, lifecycleScope)
        lifecycleScope.launch { state = load() }
        setContent { WrappedScreen(wave, state, audio, onClose = ::finish, onShare = ::share) }
    }

    override fun onStart() {
        super.onStart()
        getSystemService(AudioManager::class.java).requestAudioFocus(focus)
        audio.hold(false)
    }

    override fun onStop() {
        super.onStop()
        audio.hold(true)
        getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focus)
    }

    override fun onDestroy() {
        audio.release()
        super.onDestroy()
    }

    private suspend fun load(): WrappedState {
        val year = intent.getIntExtra(YEAR, 0).takeIf { it > 0 } ?: wave.plays.years().firstOrNull() ?: return WrappedState.Empty
        val listens = wave.plays.listensIn(year)
        val stats = withContext(Dispatchers.Default) { WrappedStats.of(listens, year) } ?: return WrappedState.Empty
        audio.prefetch(everySong(stats))
        return WrappedState.Ready(stats, withTimeoutOrNull(9_000) { extras(stats) } ?: WrappedExtras())
    }

    /** Artists' pictures, and when the songs came out. */
    private suspend fun extras(stats: WrappedStats): WrappedExtras = coroutineScope {
        val gate = Semaphore(5)
        val artists = (stats.artists.take(5) + listOfNotNull(stats.twin?.topArtist, stats.twin?.yourArtist)).distinctBy { it.name }
        val art = artists.map { a ->
            async {
                val id = a.id ?: return@async null
                gate.withPermit { withTimeoutOrNull(6_000) { runCatching { wave.ytm.artist(id).banner }.getOrNull() } }?.let { a.name to it }
            }
        }
        val years = stats.songs.filter { it.song.album != null }.take(25).map { s ->
            async {
                gate.withPermit { withTimeoutOrNull(6_000) { runCatching { wave.ytm.album(s.song.album!!.id).year?.toIntOrNull() }.getOrNull() } }?.let { it to s.plays }
            }
        }
        WrappedExtras(ListeningAge.of(years.awaitAll().filterNotNull(), stats.year), art.awaitAll().filterNotNull().toMap())
    }

    /** Offers [picture] of a page to other apps; [done] once they're on screen. */
    private fun share(picture: Bitmap, done: () -> Unit) {
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, "shared").apply { mkdirs() }
                    val file = File(dir, "wave-wrapped.jpg")
                    // The grain makes a PNG huge and slow to write.
                    file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                    FileProvider.getUriForFile(this@WrappedActivity, "$packageName.files", file)
                }
                val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri(null, uri)
                startActivity(Intent.createChooser(send, null))
                delay(700)
            } catch (e: java.io.IOException) {
                Toast.makeText(this@WrappedActivity, "Couldn't make the picture", Toast.LENGTH_SHORT).show()
            } finally {
                done()
            }
        }
    }

    companion object {
        private const val YEAR = "year"

        fun open(context: Context, year: Int) = context.startActivity(Intent(context, WrappedActivity::class.java).putExtra(YEAR, year))
    }
}

sealed interface WrappedState {
    data object Loading : WrappedState
    data object Empty : WrappedState
    class Ready(val stats: WrappedStats, val extras: WrappedExtras) : WrappedState
}
