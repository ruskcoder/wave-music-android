package dev.wave.music.ui.nav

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
import dev.wave.music.data.LibraryStore
import dev.wave.music.data.Song
import dev.wave.music.data.innertube.AlbumItem
import dev.wave.music.data.innertube.ArtistItem
import dev.wave.music.data.innertube.BrowseRef
import dev.wave.music.data.innertube.PlaylistItem
import dev.wave.music.data.innertube.YouTubeMusic
import dev.wave.music.ui.PlayerViewModel
import dev.wave.music.ui.menus.MenuState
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
    data object Settings : Route
    data object Appearance : Route
    data object Playback : Route
    data object Accounts : Route
    data object Developer : Route
    data object Login : Route
    data object Discord : Route
    data object DiscordLogin : Route

    /** Settings and login pages cover the tab bar. */
    val fullScreen: Boolean get() = this is Settings || this is Appearance || this is Playback || this is Accounts || this is Developer || this is Login || this is Discord || this is DiscordLogin

    /** Sign-in pages built on a WebView, which breaks when recorded into a haze layer. */
    val isWebView: Boolean get() = this is Login || this is DiscordLogin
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
    var onMore: (() -> Unit)? by mutableStateOf(null)
    /** The page lists songs the bar can filter: shows a search button. */
    var searchable by mutableStateOf(false)
    /** What's typed in the bar's search field; null while the bar shows the title. */
    var query: String? by mutableStateOf(null)
}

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

    fun openAlbum(id: String, preview: AlbumItem? = null) = open(Route.Album(id, preview))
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

    fun openPlaylist(item: PlaylistItem) = open(Route.OnlinePlaylist(item.id, preview = item))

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
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** Runs [block] when [key] changes (or on retry) and exposes the result as [Load]. */
@Composable
fun <T> rememberLoad(key: Any?, retry: Retry = remember { Retry() }, block: suspend () -> T): Load<T> {
    var state by remember(key) { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(key, retry.tick) {
        if (state !is Load.Ready) state = Load.Loading
        state = runCatching { block() }.fold(
            onSuccess = { Load.Ready(it) },
            onFailure = { Load.Failed(it.message ?: it.javaClass.simpleName) },
        )
    }
    return state
}
