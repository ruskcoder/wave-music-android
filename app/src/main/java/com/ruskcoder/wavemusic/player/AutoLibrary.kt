package com.ruskcoder.wavemusic.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.DownloadState
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.Thumbnails
import com.ruskcoder.wavemusic.data.innertube.SongItem
import com.ruskcoder.wavemusic.ui.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What Android Auto (and other media browsers) can browse and play: liked songs, playlists,
 * downloads and history, plus voice search. Songs are listed under their list, so picking one plays
 * the whole list from there. Media IDs are "<list>|<videoId>" for songs and the list ID for lists.
 */
@OptIn(UnstableApi::class)
class AutoLibrary(private val app: WaveApp, private val vm: () -> PlayerViewModel) : MediaLibrarySession.Callback {

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Wave", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED), params))

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> = async {
        val item = rootChildren().firstOrNull { it.mediaId == mediaId }
            ?: mediaId.split("|").takeIf { it.size == 2 }?.let { (parent, id) ->
                songsOf(parent).first.firstOrNull { it.videoId == id }?.let { songItem(parent, it) }
            }
        if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = async {
        val items = when (parentId) {
            ROOT -> rootChildren()
            PLAYLISTS -> playlistFolders()
            else -> songsOf(parentId).first.map { songItem(parentId, it) }
        }
        LibraryResult.ofItemList(paged(items, page, pageSize), params)
    }

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> {
        app.appScope.launch {
            val count = runCatching { searchSongs(query).size }.getOrDefault(0)
            session.notifySearchResultChanged(browser, query, count, params)
        }
        return Futures.immediateFuture(LibraryResult.ofVoid())
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = async {
        val songs = searchSongs(query)
        LibraryResult.ofItemList(paged(songs.map { songItem("$SEARCH:$query", it) }, page, pageSize), params)
    }

    /**
     * A browser picked something to play. The whole list it came from becomes the queue (or, for
     * a voice request, the best search match starts a radio); the player then reports that queue
     * back through the session, so the items returned here are only placeholders.
     */
    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = async {
        val first = mediaItems.getOrNull(startIndex.coerceAtLeast(0)) ?: mediaItems.firstOrNull()
        val voice = first?.requestMetadata?.searchQuery
        val parts = first?.mediaId?.split("|")
        when {
            !voice.isNullOrBlank() && parts?.size != 2 -> {
                val song = searchSongs(voice).firstOrNull()
                if (song != null) withContext(Dispatchers.Main) { vm().startRadio(song) }
            }
            parts != null && parts.size == 2 -> {
                val (parent, id) = parts
                val (songs, name) = songsOf(parent)
                val index = songs.indexOfFirst { it.videoId == id }
                withContext(Dispatchers.Main) {
                    if (index >= 0) vm().playQueue(songs, index, name) else vm().startRadio(Song(id, first.mediaMetadata.title?.toString().orEmpty(), first.mediaMetadata.artist?.toString().orEmpty(), 0))
                }
            }
        }
        MediaSession.MediaItemsWithStartPosition(mediaItems, 0, C.TIME_UNSET)
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> = async {
        val songs = mediaItems.mapNotNull { item ->
            val parts = item.mediaId.split("|")
            if (parts.size == 2) songsOf(parts[0]).first.firstOrNull { it.videoId == parts[1] } else null
        }
        if (songs.isNotEmpty()) withContext(Dispatchers.Main) { vm().addToQueue(songs) }
        mediaItems
    }

    /** "Resume" from a car or headset with the app closed: the queue saved from last time. */
    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val q = vm().queueState.value
        val song = q.songs.getOrNull(q.index)
            ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Nothing to resume"))
        return Futures.immediateFuture(
            MediaSession.MediaItemsWithStartPosition(listOf(songItem(QUEUE, song)), 0, vm().livePositionMs()),
        )
    }

    // ---- The tree ------------------------------------------------------------------------------

    private fun rootChildren(): List<MediaItem> = listOf(
        folder(LIKED, "Liked songs", MediaMetadata.MEDIA_TYPE_PLAYLIST, "${app.likes.state.value.songs.size} songs"),
        folder(PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
        folder(DOWNLOADS, "Downloads", MediaMetadata.MEDIA_TYPE_PLAYLIST),
        folder(HISTORY, "History", MediaMetadata.MEDIA_TYPE_PLAYLIST, "Recently played"),
    )

    private fun playlistFolders(): List<MediaItem> {
        val lib = app.library.state.value
        val account = lib.accountPlaylists.filter { it.id != "LM" && it.id != "SE" }.map {
            folder("$ACCOUNT:${it.id}", it.title, MediaMetadata.MEDIA_TYPE_PLAYLIST, "YouTube Music", it.thumbnail)
        }
        val local = lib.playlists.map {
            folder("$LOCAL:${it.id}", it.name, MediaMetadata.MEDIA_TYPE_PLAYLIST, "${it.songs.size} songs", it.songs.firstOrNull()?.thumbnailUrl)
        }
        return account + local
    }

    /** The songs of a list, and the name to give the queue. */
    private suspend fun songsOf(parent: String): Pair<List<Song>, String> = when {
        parent == LIKED -> app.likes.state.value.songs.map { it.song } to "Liked songs"
        parent == DOWNLOADS -> {
            val done = app.downloads.states.value.filterValues { it is DownloadState.Done }.keys
            app.downloads.songs.value.values.filter { it.song.videoId in done }.sortedByDescending { it.addedAtMs }.map { it.song } to "Downloads"
        }
        parent == HISTORY -> app.history.entries.value.map { it.song } to "History"
        parent == QUEUE -> vm().queueState.value.songs to (vm().queueState.value.name ?: "Queue")
        parent.startsWith("$LOCAL:") -> app.library.localPlaylist(parent.removePrefix("$LOCAL:"))?.let { it.songs to it.name } ?: (emptyList<Song>() to "")
        parent.startsWith("$ACCOUNT:") -> {
            val page = runCatching { app.ytm.playlist(parent.removePrefix("$ACCOUNT:")) }.getOrNull()
            (page?.songs.orEmpty()) to (page?.title ?: "Playlist")
        }
        parent.startsWith("$SEARCH:") -> searchSongs(parent.removePrefix("$SEARCH:")) to parent.removePrefix("$SEARCH:")
        else -> emptyList<Song>() to ""
    }

    private suspend fun searchSongs(query: String): List<Song> {
        val page = runCatching { app.ytm.search(query) }.getOrNull() ?: return emptyList()
        val top = (page.top?.item as? SongItem)?.song
        val rest = page.top?.songs.orEmpty().map { it.song } + page.items.filterIsInstance<SongItem>().map { it.song }
        return (listOfNotNull(top) + rest).distinctBy { it.videoId }.take(40)
    }

    private fun folder(id: String, title: String, type: Int, subtitle: String? = null, art: String? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtworkUri(art?.let(Uri::parse))
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .build(),
            )
            .build()

    private fun songItem(parent: String, song: Song): MediaItem =
        MediaItem.Builder()
            .setMediaId("$parent|${song.videoId}")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album?.name)
                    .setArtworkUri(Uri.parse(song.thumbnailUrl ?: Thumbnails.url(song.videoId, small = true)))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()

    private fun <T> paged(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return items
        val from = (page.coerceAtLeast(0).toLong() * pageSize).coerceAtMost(items.size.toLong()).toInt()
        return items.subList(from, (from + pageSize).coerceAtMost(items.size))
    }

    /** Runs [block] off the main thread and hands back its result as a future. */
    private fun <T : Any> async(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        app.appScope.launch {
            runCatching { block() }.fold(onSuccess = { future.set(it) }, onFailure = { future.setException(it) })
        }
        return future
    }

    private companion object {
        const val ROOT = "root"
        const val LIKED = "liked"
        const val PLAYLISTS = "playlists"
        const val DOWNLOADS = "downloads"
        const val HISTORY = "history"
        const val QUEUE = "queue"
        const val LOCAL = "local"
        const val ACCOUNT = "account"
        const val SEARCH = "search"
    }
}
