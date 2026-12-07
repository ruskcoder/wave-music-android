package com.ruskcoder.wavemusic.data.innertube

import com.ruskcoder.wavemusic.data.ArtistRef
import com.ruskcoder.wavemusic.data.Song

/** Anything YouTube Music shows as a row or a card. */
sealed interface YtItem {
    val key: String
    val title: String
    val thumbnail: String?
}

data class SongItem(val song: Song, val subtitle: String) : YtItem {
    override val key get() = "song:${song.videoId}"
    override val title get() = song.title
    override val thumbnail get() = song.thumbnailUrl
}

data class AlbumItem(
    /** MPREb_… browse ID. */
    val id: String,
    override val title: String,
    val artists: List<ArtistRef>,
    val year: String?,
    /** "Album", "Single", "EP". */
    val type: String?,
    override val thumbnail: String?,
    val playlistId: String? = null,
    val subtitle: String = "",
) : YtItem {
    override val key get() = "album:$id"
}

data class ArtistItem(
    /** UC… channel/browse ID. */
    val id: String,
    override val title: String,
    val subtitle: String,
    override val thumbnail: String?,
) : YtItem {
    override val key get() = "artist:$id"
}

data class PlaylistItem(
    /** Playlist ID without the VL browse prefix. */
    val id: String,
    override val title: String,
    val subtitle: String,
    override val thumbnail: String?,
) : YtItem {
    override val key get() = "playlist:$id"
}

/** A browse request: a page ID plus optional params, e.g. an artist's "See all" link. */
data class BrowseRef(val browseId: String, val params: String? = null)

enum class SectionLayout { List, Carousel, Grid }

data class Section(
    val title: String,
    val strapline: String? = null,
    val items: List<YtItem>,
    val more: BrowseRef? = null,
    val layout: SectionLayout,
)

data class SearchFilter(val label: String, val params: String)

data class TopResult(val item: YtItem, val subtitle: String, val songs: List<SongItem>)

data class SearchPage(
    val filters: List<SearchFilter>,
    val top: TopResult?,
    val items: List<YtItem>,
    val continuation: String?,
)

data class ListPage(val items: List<YtItem>, val continuation: String?)

/** Where a play/shuffle/radio button starts playback. */
data class WatchRef(val videoId: String?, val playlistId: String?, val params: String? = null)

data class ArtistPage(
    val id: String,
    val name: String,
    val audience: String?,
    val subscribers: String?,
    val description: String?,
    val banner: String?,
    /** The channel to subscribe to (can differ from [id] for "topic" artists). */
    val channelId: String?,
    val subscribed: Boolean,
    val shuffle: WatchRef?,
    val radio: WatchRef?,
    val sections: List<Section>,
)

data class AlbumPage(
    val id: String,
    val playlistId: String?,
    val title: String,
    val type: String?,
    val year: String?,
    val artists: List<ArtistRef>,
    val thumbnail: String?,
    val stats: String?,
    val description: String?,
    val songs: List<Song>,
    val sections: List<Section>,
)

/** Who made a playlist: "anna" or "anna and 2 more", and their pictures. */
data class Byline(val text: String, val photos: List<String?>)

data class PlaylistPage(
    val id: String,
    val title: String,
    val author: String?,
    val subtitle: String?,
    val stats: String?,
    val description: String?,
    val thumbnail: String?,
    val songs: List<Song>,
    val continuation: String?,
    /** The signed-in user owns it, so songs can be added and removed. */
    val editable: Boolean,
    val byline: Byline? = null,
    /** PUBLIC, UNLISTED or PRIVATE: only known for the user's own playlists. */
    val privacy: String? = null,
)

data class GridPage(val title: String?, val items: List<YtItem>, val continuation: String?)

data class HomePage(val sections: List<Section>, val continuation: String?)

/** A button on the "Moods & genres" page. [color] is its ARGB stripe colour from YouTube. */
data class MoodItem(val title: String, val color: Int?, val ref: BrowseRef)

data class MoodGroup(val title: String, val items: List<MoodItem>)

/**
 * The charts page. [countries] are the region codes it can show ("ZZ" is global) and [selected]
 * is the name of the one showing.
 */
data class ChartsPage(val sections: List<Section>, val countries: List<String>, val selected: String?)

data class AccountInfo(val name: String, val email: String?, val photo: String?)

data class SearchSuggestions(val queries: List<String>, val items: List<YtItem>)
