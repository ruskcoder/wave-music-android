package com.ruskcoder.wavemusic.ui.nav

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.ruskcoder.wavemusic.data.LibraryStore
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.innertube.AlbumItem
import com.ruskcoder.wavemusic.data.innertube.ArtistItem
import com.ruskcoder.wavemusic.data.innertube.BrowseRef
import com.ruskcoder.wavemusic.data.innertube.PlaylistItem
import com.ruskcoder.wavemusic.data.innertube.YouTubeMusic
import com.ruskcoder.wavemusic.ui.PlayerViewModel
import com.ruskcoder.wavemusic.ui.menus.MenuState
import com.ruskcoder.wavemusic.ui.spotify.isSpotify
import com.ruskcoder.wavemusic.ui.spotify.mirrorLike
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A page pushed over the tabs. Previews let a page draw its header before the network returns. */
sealed interface Route {
    data class Album(val id: String, val preview: AlbumItem? = null) : Route
    data class Artist(val id: String, val preview: ArtistItem? = null) : Route
    /**
     * [heroArt] and [subtitle] come from the page that opened it (an artist's "Top songs"): the
     * artist banner, already loaded there, and the artist's name.
     */
    data class OnlinePlaylist(
        val id: String,
        val params: String? = null,
        val preview: PlaylistItem? = null,
        val title: String? = null,
        val subtitle: String? = null,
        val heroArt: String? = null,
    ) : Route
    data class LocalPlaylist(val id: String) : Route
    data class Grid(val ref: BrowseRef, val title: String) : Route
    /** A page of YouTube Music shelves, e.g. one mood or genre. */
    data class Browse(val ref: BrowseRef, val title: String) : Route
    data object LikedSongs : Route
    /** Wrapped and the year's numbers, with the listening history below. */
    data object Stats : Route
    data object MoodsAndGenres : Route
    data object Charts : Route
    data object Settings : Route
    data object WhatsNew : Route
    data class WhatsNewEntry(val key: String) : Route
    data object Lyrics : Route
    data object Backup : Route
    data object Appearance : Route
    data object Recommended : Route
    data object PlayerAppearance : Route
    data object MiniPlayerAppearance : Route
    data object LyricsAppearance : Route
    data object Playback : Route
    data object DownloadSettings : Route
    data object Accounts : Route
    data object Developer : Route
    data object Login : Route
    data object Discord : Route
    data object DiscordLogin : Route
    /** A Spotify playlist, album or Liked Songs. */
    data class SpotifyPlaylist(val uri: String, val title: String, val art: String?) : Route
    data object Spotify : Route
    data object SpotifyLogin : Route
    data object Scrobbling : Route

    /** Settings and login pages cover the tab bar. */
    val fullScreen: Boolean get() = this is Settings || this is WhatsNew || this is WhatsNewEntry || this is Lyrics || this is Backup || this is Appearance || this is Recommended || this is PlayerAppearance || this is MiniPlayerAppearance || this is LyricsAppearance || this is Playback || this is Accounts || this is Developer || this is Login || this is Discord || this is DiscordLogin || this is Spotify || this is SpotifyLogin || this is Scrobbling

    /** Pages with their own player preview: the real player is hidden while they're open. */
    val hidesPlayer: Boolean get() = this is PlayerAppearance || this is MiniPlayerAppearance || this is LyricsAppearance

    /** Sign-in pages built on a WebView, which breaks when recorded into a haze layer. */
    val isWebView: Boolean get() = this is Login || this is DiscordLogin || this is SpotifyLogin
}

/**
 * One page on the stack. The page writes its bar state here ([title], [barSolid], [onMore]) and
 * the shell draws the glass bar from it, outside the page, so the bar can blur the page itself.
 */
@Stable
class NavEntry(val id: Int, val route: Route) {
    val visibility = MutableTransitionState(false).apply { targetState = true }
    var title by mutableStateOf("")
    /** 0 = transparent bar over a header image, 1 = full glass. Pages without a header keep 1. */
    var barSolid by mutableFloatStateOf(1f)
    /**
     * The page has no header image and no scroll hookup of its own: the shell clears the bar at
     * the top and frosts it in as the page scrolls, and the title always shows.
     */
    var autoBar by mutableStateOf(false)
    /**
     * Asked before the page is left with back (the system gesture or the bar's arrow). Returns
     * true when it has handled it itself, e.g. by asking first, and the page should stay.
     */
    var interceptBack: (() -> Boolean)? by mutableStateOf(null)
    /** How far an [autoBar] page has scrolled, px. */
    var scrollPx by mutableFloatStateOf(0f)
    var onMore: (() -> Unit)? by mutableStateOf(null)
    /** Extra icon buttons the page puts in its bar, before the search and more buttons. */
    var actions: (@Composable () -> Unit)? by mutableStateOf(null)
    /** The page's sort button, drawn left of the search button. */
    var sort: (@Composable () -> Unit)? by mutableStateOf(null)
    /** The page lists songs the bar can filter: shows a search button. */
    var searchable by mutableStateOf(false)
    /** What's typed in the bar's search field; null while the bar shows the title. */
    var query: String? by mutableStateOf(null)
    /** The search field's placeholder. */
    var searchHint by mutableStateOf("Search this playlist")
    /** Set while the page is picking songs: the bar shows the count and the selection's buttons. */
    var selection: SelectionBar? by mutableStateOf(null)
}

/** The bar in multi-select: how many are picked, a pick-all checkbox, and the picked songs' menu. */
class SelectionBar(
    val count: Int,
    val allPicked: Boolean,
    val onToggleAll: () -> Unit,
    val onMore: () -> Unit,
    val onExit: () -> Unit,
)

@Stable
class Navigator {
    val stack = mutableStateListOf<NavEntry>()
    private var nextId = 0

    val top: NavEntry? get() = stack.lastOrNull()

    fun push(route: Route) {
        if (stack.lastOrNull()?.route == route) return
        stack.add(NavEntry(nextId++, route))
    }

    /** Starts the top page's exit animation; [settle] removes it once that finishes. */
    fun pop() {
        stack.lastOrNull { it.visibility.targetState }?.visibility?.targetState = false
    }

    fun clear() = stack.clear()

    fun settle(entry: NavEntry) {
        if (!entry.visibility.targetState && entry.visibility.isIdle) stack.remove(entry)
    }

    val canPop: Boolean get() = stack.any { it.visibility.targetState }
}

/**
 * Everything pages need to act: navigate, play, open menus, edit the library. Provided once by
 * the shell through [LocalApp].
 */
@Stable
class AppController(
    val navigator: Navigator,
    val player: PlayerViewModel,
    val library: LibraryStore,
    val ytm: YouTubeMusic,
    val scope: CoroutineScope,
    val menus: MenuState,
    private val onToast: (String) -> Unit,
    private val onCollapsePlayer: () -> Unit,
    private val onOpenQueue: () -> Unit,
) {
    fun open(route: Route) {
        onCollapsePlayer()
        navigator.push(route)
    }

    fun openAlbum(id: String, preview: AlbumItem? = null) =
        open(if (isSpotify(id)) Route.SpotifyPlaylist(id, preview?.title.orEmpty(), preview?.thumbnail) else Route.Album(id, preview))
    fun openArtist(id: String, preview: ArtistItem? = null) = open(Route.Artist(id, preview))
    /** Opens an artist known only by name: the best artist match from a search. */
    fun openArtistByName(name: String) {
        scope.launch {
            val page = runCatching { ytm.search(name) }.getOrNull()
            val artist = (page?.top?.item as? ArtistItem)
                ?: page?.items?.filterIsInstance<ArtistItem>()?.firstOrNull()
            if (artist != null) openArtist(artist.id, artist) else toast("Couldn't find $name")
        }
    }

    fun openPlaylist(item: PlaylistItem) =
        open(if (isSpotify(item.id)) Route.SpotifyPlaylist(item.id, item.title, item.thumbnail) else Route.OnlinePlaylist(item.id, preview = item))

    fun play(songs: List<Song>, index: Int, name: String) = player.playQueue(songs, index, name)
    fun shuffle(songs: List<Song>, name: String) {
        if (songs.isNotEmpty()) player.playQueue(songs.shuffled(), 0, name)
    }

    fun playNext(songs: List<Song>, label: String = "Playing next") {
        player.playNext(songs)
        toast(label)
    }

    fun addToQueue(songs: List<Song>) {
        player.addToQueue(songs)
        toast(if (songs.size == 1) "Added to queue" else "Added ${songs.size} songs to queue")
    }

    /** Likes or unlikes [song] (mirrored to YouTube Music and Spotify when signed in). */
    fun toggleLike(song: Song) {
        val liked = wave.likes.toggle(song)
        if (liked && wave.settings.state.value.downloadOnLike) wave.downloads.download(listOf(song))
        mirrorLike(song, liked, null)
    }

    /** Likes [song], which is the Spotify track [track]. */
    fun like(song: Song, track: String) {
        if (song.videoId !in wave.likes.state.value.ids) {
            wave.likes.toggle(song)
            if (wave.settings.state.value.downloadOnLike) wave.downloads.download(listOf(song))
        }
        mirrorLike(song, true, track)
    }

    val wave: com.ruskcoder.wavemusic.WaveApp get() = player.getApplication()

    fun toast(message: String) = onToast(message)
    fun openQueue() = onOpenQueue()
}

val LocalApp = staticCompositionLocalOf<AppController> { error("No AppController") }

/** The page entry a composable is drawn in; null on the root tabs. */
val LocalNavEntry = staticCompositionLocalOf<NavEntry?> { null }

/** Ticks to make a [rememberLoad] retry. */
@Stable
class Retry {
    var tick by mutableIntStateOf(0)
    fun retry() {
        tick++
    }
}

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    /** [refreshing]: [value] is the saved copy and the fresh one is still loading. */
    data class Ready<T>(val value: T, val refreshing: Boolean = false) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/**
 * Runs [block] when [key] changes (or on retry) and exposes the result as [Load]. With [saved],
 * its result (the copy saved on the phone) shows first, marked refreshing, while [block] fetches
 * the fresh one; a failed refresh keeps the saved copy up.
 */
@Composable
fun <T> rememberLoad(
    key: Any?,
    retry: Retry = remember { Retry() },
    saved: (suspend () -> T?)? = null,
    block: suspend () -> T,
): Load<T> {
    var state by remember(key) { mutableStateOf<Load<T>>(Load.Loading) }
    val entry = LocalNavEntry.current
    LaunchedEffect(key, retry.tick) {
        // Results that land while the page is still sliding in wait for the slide to finish:
        // composing a whole song list mid-slide stalled the animation part way through.
        suspend fun settled() {
            if (entry != null) androidx.compose.runtime.snapshotFlow { entry.visibility.isIdle }.first { it }
        }
        val current = state
        if (current is Load.Ready) {
            state = current.copy(refreshing = true)
        } else {
            state = Load.Loading
            saved?.let { s ->
                runCatching { withContext(Dispatchers.Default) { s() } }.getOrNull()?.let {
                    settled()
                    state = Load.Ready(it, refreshing = true)
                }
            }
        }
        // Off the main thread: parsing a big page (a long playlist) would drop frames while the
        // page slides in.
        val result = runCatching { withContext(Dispatchers.Default) { block() } }
        settled()
        val shown = state
        state = result.fold(
            onSuccess = { Load.Ready(it) },
            onFailure = {
                if (it is kotlinx.coroutines.CancellationException) throw it
                if (shown is Load.Ready) shown.copy(refreshing = false) else Load.Failed(it.message ?: it.javaClass.simpleName)
            },
        )
    }
    return state
}

/** [rememberLoad] for YouTube Music pages: the saved copy at once, then the fresh page. */
@Composable
fun <T> rememberPageLoad(key: Any?, retry: Retry = remember { Retry() }, block: suspend com.ruskcoder.wavemusic.data.innertube.YouTubeMusic.() -> T): Load<T> {
    val ytm = LocalApp.current.ytm
    return rememberLoad(key, retry, saved = { ytm.saved(block) }) { ytm.block() }
}
