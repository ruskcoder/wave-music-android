package com.ruskcoder.wavemusic.data.innertube

import com.ruskcoder.wavemusic.data.AlbumRef
import com.ruskcoder.wavemusic.data.ArtistRef
import com.ruskcoder.wavemusic.data.Song
import org.json.JSONObject

/** Turns InnerTube responses into [YtItem]s and pages. */
internal object Parser {

    private const val ALBUM = "MUSIC_PAGE_TYPE_ALBUM"
    private const val ARTIST = "MUSIC_PAGE_TYPE_ARTIST"
    private const val USER_CHANNEL = "MUSIC_PAGE_TYPE_USER_CHANNEL"
    private const val PLAYLIST = "MUSIC_PAGE_TYPE_PLAYLIST"
    private const val AUDIOBOOK = "MUSIC_PAGE_TYPE_AUDIOBOOK"

    private val DURATION = Regex("""^\d{1,2}(:\d{2}){1,2}$""")
    private val SEPARATORS = setOf(" • ", " & ", ", ", " · ", "•", "&", ",")
    private val TYPE_LABELS = setOf("Song", "Video", "Episode", "Podcast", "Album", "Single", "EP", "Playlist", "Artist", "Profile")

    // ---- Items -------------------------------------------------------------------------------

    fun item(container: JSONObject): YtItem? =
        container.o("musicResponsiveListItemRenderer")?.let(::responsive)
            ?: container.o("musicTwoRowItemRenderer")?.let(::twoRow)
            ?: container.o("playlistPanelVideoRenderer")?.let { panelSong(it)?.let { s -> SongItem(s, s.artist) } }

    /** A list row: song, video, album, artist or playlist. */
    fun responsive(r: JSONObject): YtItem? {
        val columns = r.arr("flexColumns").map { it.o("musicResponsiveListItemFlexColumnRenderer", "text") }
        val fixed = r.arr("fixedColumns").map { it.o("musicResponsiveListItemFixedColumnRenderer", "text") }
        val titleObj = columns.firstOrNull() ?: return null
        val title = titleObj.text() ?: return null
        val detailRuns = columns.drop(1).flatMap { it.runs() }
        val thumb = bestThumbnail(r.o("thumbnail"))
        val browse = r.o("navigationEndpoint", "browseEndpoint")
        val pageType = browse.pageType()

        val videoId = r.o("playlistItemData").str("videoId")
            ?: titleObj.runs().firstNotNullOfOrNull { it.o("navigationEndpoint", "watchEndpoint").str("videoId") }
            ?: r.o("overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint", "watchEndpoint").str("videoId")

        if (videoId != null && (pageType == null || browse == null)) {
            val duration = fixed.firstNotNullOfOrNull { it.text() }?.takeIf { DURATION.matches(it.trim()) }
                ?: detailRuns.map { it.optString("text").trim() }.lastOrNull { DURATION.matches(it) }
            val videoType = r.o("overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint", "watchEndpoint", "watchEndpointMusicSupportedConfigs", "watchEndpointMusicConfig").str("musicVideoType")
            val firstLabel = detailRuns.firstOrNull()?.optString("text")
            val isVideo = firstLabel == "Video" || (videoType != null && videoType != "MUSIC_VIDEO_TYPE_ATV")
            val song = songFromRuns(
                videoId = videoId,
                title = title,
                runs = detailRuns,
                durationText = duration,
                thumbnail = thumb,
                isVideo = isVideo,
                setVideoId = r.o("playlistItemData").str("playlistSetVideoId"),
                explicit = isExplicit(r),
            )
            return SongItem(song, subtitleOf(detailRuns))
        }

        val id = browse.str("browseId") ?: return null
        val subtitle = subtitleOf(detailRuns)
        return when (pageType) {
            ALBUM, AUDIOBOOK -> AlbumItem(
                id = id,
                title = title,
                artists = artistRefs(detailRuns),
                year = detailRuns.map { it.optString("text") }.lastOrNull { it.matches(Regex("""\d{4}""")) },
                type = detailRuns.firstOrNull()?.optString("text")?.takeIf { it in TYPE_LABELS },
                thumbnail = thumb,
                playlistId = r.o("overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint", "watchPlaylistEndpoint").str("playlistId"),
                subtitle = subtitle,
            )
            ARTIST, USER_CHANNEL -> ArtistItem(id, title, subtitle, thumb)
            PLAYLIST -> PlaylistItem(id.removePrefix("VL"), title, subtitle, thumb)
            else -> null
        }
    }

    /** A card in a carousel or grid. */
    fun twoRow(r: JSONObject): YtItem? {
        val title = r.o("title").text() ?: return null
        val subRuns = r.o("subtitle").runs()
        val subtitle = subRuns.joinToString("") { it.optString("text") }
        val thumb = bestThumbnail(r.o("thumbnailRenderer"))
        val nav = r.o("navigationEndpoint")
        val browse = nav.o("browseEndpoint")
        val watch = nav.o("watchEndpoint")
        val pageType = browse.pageType()
        val browseId = browse.str("browseId")
        return when {
            browseId != null && (pageType == ALBUM || pageType == AUDIOBOOK) -> AlbumItem(
                id = browseId,
                title = title,
                artists = artistRefs(subRuns),
                year = subRuns.map { it.optString("text") }.lastOrNull { it.matches(Regex("""\d{4}""")) },
                type = subRuns.firstOrNull()?.optString("text")?.takeIf { it in TYPE_LABELS },
                thumbnail = thumb,
                playlistId = r.o("thumbnailOverlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint", "watchPlaylistEndpoint").str("playlistId"),
                subtitle = subtitle,
            )
            browseId != null && (pageType == ARTIST || pageType == USER_CHANNEL) -> ArtistItem(browseId, title, subtitle, thumb)
            browseId != null && pageType == PLAYLIST -> PlaylistItem(browseId.removePrefix("VL"), title, subtitle, thumb)
            watch?.str("videoId") != null -> {
                val videoType = watch.o("watchEndpointMusicSupportedConfigs", "watchEndpointMusicConfig").str("musicVideoType")
                val song = songFromRuns(
                    videoId = watch.str("videoId")!!,
                    title = title,
                    runs = subRuns,
                    durationText = null,
                    thumbnail = thumb,
                    isVideo = videoType != null && videoType != "MUSIC_VIDEO_TYPE_ATV",
                    setVideoId = null,
                    explicit = isExplicit(r),
                )
                SongItem(song, subtitle)
            }
            else -> null
        }
    }

    /** A song in a radio/queue response (`next`). */
    fun panelSong(r: JSONObject): Song? {
        val videoId = r.str("videoId") ?: return null
        val title = r.o("title").text() ?: return null
        val runs = r.o("longBylineText").runs()
        return songFromRuns(
            videoId = videoId,
            title = title,
            runs = runs,
            durationText = r.o("lengthText").text(),
            thumbnail = bestThumbnail(r.o("thumbnail")),
            isVideo = false,
            setVideoId = null,
            explicit = isExplicit(r),
        )
    }

    private fun songFromRuns(
        videoId: String,
        title: String,
        runs: List<JSONObject>,
        durationText: String?,
        thumbnail: String?,
        isVideo: Boolean,
        setVideoId: String?,
        explicit: Boolean,
    ): Song {
        val artists = artistRefs(runs).ifEmpty { plainArtists(runs) }
        val album = runs.firstNotNullOfOrNull { run ->
            val b = run.o("navigationEndpoint", "browseEndpoint")
            val id = b.str("browseId")
            if (id != null && (b.pageType() == ALBUM || id.startsWith("MPREb"))) AlbumRef(id, run.optString("text")) else null
        }
        return Song(
            videoId = videoId,
            title = title,
            artist = artists.joinToString(", ") { it.name },
            durationSec = parseDuration(durationText),
            thumbnailUrl = thumbnail?.let { Thumbs.square(it, 544) },
            artists = artists,
            album = album,
            isVideo = isVideo,
            setVideoId = setVideoId,
            explicit = explicit,
        )
    }

    /** Rows and queue entries carry `badges`; cards and the top result carry `subtitleBadges`. */
    private fun isExplicit(r: JSONObject): Boolean =
        (r.arr("badges") + r.arr("subtitleBadges")).any {
            it.o("musicInlineBadgeRenderer", "icon").str("iconType") == "MUSIC_EXPLICIT_BADGE"
        }

    private fun artistRefs(runs: List<JSONObject>): List<ArtistRef> = runs.mapNotNull { run ->
        val b = run.o("navigationEndpoint", "browseEndpoint") ?: return@mapNotNull null
        val id = b.str("browseId") ?: return@mapNotNull null
        val type = b.pageType()
        if (type == ARTIST || type == USER_CHANNEL || (type == null && id.startsWith("UC"))) {
            ArtistRef(id, run.optString("text"))
        } else {
            null
        }
    }

    /** Artists without links: the names before the first " • " that aren't a type label. */
    private fun plainArtists(runs: List<JSONObject>): List<ArtistRef> {
        val texts = runs.map { it.optString("text") }
        val start = if (texts.firstOrNull() in TYPE_LABELS) 2 else 0
        return texts.drop(start)
            .takeWhile { it.trim() != "•" }
            .filter { it !in SEPARATORS && it.isNotBlank() && !DURATION.matches(it.trim()) }
            .map { ArtistRef(null, it.trim()) }
            .take(4)
    }

    /** "Song • Artist • 3:21" without the type label. */
    private fun subtitleOf(runs: List<JSONObject>): String {
        val texts = runs.map { it.optString("text") }
        val trimmed = if (texts.firstOrNull() in TYPE_LABELS && texts.getOrNull(1)?.trim() == "•") texts.drop(2) else texts
        return trimmed.joinToString("").trim()
    }

    fun parseDuration(text: String?): Int {
        val parts = text?.trim()?.split(":")?.mapNotNull { it.toIntOrNull() } ?: return 0
        return parts.fold(0) { acc, n -> acc * 60 + n }
    }

    // ---- Sections ----------------------------------------------------------------------------

    /** A shelf in an artist page, album page or the home feed. */
    fun section(container: JSONObject): Section? {
        container.o("musicShelfRenderer")?.let { s ->
            val items = s.arr("contents").mapNotNull(::item)
            if (items.isEmpty()) return null
            val titleRun = s.o("title").runs().firstOrNull()
            val more = (s.o("bottomEndpoint", "browseEndpoint") ?: titleRun.o("navigationEndpoint", "browseEndpoint"))?.toRef()
            return Section(s.o("title").text().orEmpty(), null, items, more, SectionLayout.List)
        }
        container.o("musicCarouselShelfRenderer")?.let { s ->
            val header = s.o("header", "musicCarouselShelfBasicHeaderRenderer")
            val items = s.arr("contents").mapNotNull(::item)
            if (items.isEmpty()) return null
            val titleRun = header.o("title").runs().firstOrNull()
            val more = (header.o("moreContentButton", "buttonRenderer", "navigationEndpoint", "browseEndpoint")
                ?: titleRun.o("navigationEndpoint", "browseEndpoint"))?.toRef()
            val allRows = items.all { it is SongItem } && s.arr("contents").firstOrNull()?.has("musicResponsiveListItemRenderer") == true
            return Section(
                title = header.o("title").text().orEmpty(),
                strapline = header.o("strapline").text(),
                items = items,
                more = more,
                layout = if (allRows) SectionLayout.Grid else SectionLayout.Carousel,
            )
        }
        container.o("gridRenderer")?.let { g ->
            val items = g.arr("items").mapNotNull(::item)
            if (items.isEmpty()) return null
            return Section(g.o("header", "gridHeaderRenderer", "title").text().orEmpty(), null, items, null, SectionLayout.Carousel)
        }
        return null
    }

    private fun JSONObject.toRef(): BrowseRef? = str("browseId")?.let { BrowseRef(it, str("params")) }

    fun continuation(root: Any?): String? =
        findFirst(root, "continuationCommand").str("token")
            ?: findFirst(root, "nextContinuationData").str("continuation")
            ?: findFirst(root, "nextRadioContinuationData").str("continuation")

    // ---- Pages -------------------------------------------------------------------------------

    fun searchPage(json: JSONObject): SearchPage {
        val sectionList = findFirst(json.o("contents"), "sectionListRenderer")
        val filters = findFirst(sectionList?.o("header"), "chipCloudRenderer").arr("chips").mapNotNull { chip ->
            val c = chip.o("chipCloudChipRenderer") ?: return@mapNotNull null
            val label = c.o("text").text() ?: return@mapNotNull null
            val params = c.o("navigationEndpoint", "searchEndpoint").str("params") ?: return@mapNotNull null
            SearchFilter(label, params)
        }
        var top: TopResult? = null
        val items = ArrayList<YtItem>()
        sectionList.arr("contents").forEach { content ->
            val card = content.o("musicCardShelfRenderer")
            if (card != null) {
                top = topResult(card)
            } else {
                findAll(content, "musicResponsiveListItemRenderer").mapNotNullTo(items, ::responsive)
            }
        }
        return SearchPage(filters, top, items, continuation(sectionList))
    }

    private fun topResult(card: JSONObject): TopResult? {
        val titleRun = card.o("title").runs().firstOrNull() ?: return null
        val name = titleRun.optString("text")
        val thumb = bestThumbnail(card.o("thumbnail"))
        val subtitle = card.o("subtitle").text().orEmpty()
        val nav = titleRun.o("navigationEndpoint") ?: card.o("onTap")
        val browse = nav.o("browseEndpoint")
        val watch = nav.o("watchEndpoint")
        val subRuns = card.o("subtitle").runs()
        val item: YtItem = when {
            browse != null -> {
                val id = browse.str("browseId") ?: return null
                when (browse.pageType()) {
                    ALBUM -> AlbumItem(id, name, artistRefs(subRuns), null, subRuns.firstOrNull()?.optString("text"), thumb, subtitle = subtitle)
                    PLAYLIST -> PlaylistItem(id.removePrefix("VL"), name, subtitle, thumb)
                    else -> ArtistItem(id, name, subtitle, thumb)
                }
            }
            watch?.str("videoId") != null -> SongItem(
                songFromRuns(watch.str("videoId")!!, name, subRuns, subRuns.map { it.optString("text") }.lastOrNull { DURATION.matches(it.trim()) }, thumb, false, null, isExplicit(card)),
                subtitle,
            )
            else -> return null
        }
        val songs = card.arr("contents").mapNotNull { it.o("musicResponsiveListItemRenderer")?.let(::responsive) as? SongItem }
        return TopResult(item, subtitle.substringAfter(" • ", subtitle), songs)
    }

    fun listContinuation(json: JSONObject): ListPage {
        val items = findAll(json, "musicResponsiveListItemRenderer").mapNotNull(::responsive)
        return ListPage(items, continuation(json.o("continuationContents") ?: json.opt("onResponseReceivedActions")))
    }

    fun suggestions(json: JSONObject): SearchSuggestions {
        val queries = findAll(json, "searchSuggestionRenderer").mapNotNull {
            it.o("navigationEndpoint", "searchEndpoint").str("query")
        }
        val items = findAll(json, "musicResponsiveListItemRenderer").mapNotNull(::responsive)
        return SearchSuggestions(queries, items)
    }

    fun artistPage(id: String, json: JSONObject): ArtistPage {
        val h = json.o("header", "musicImmersiveHeaderRenderer")
            ?: json.o("header", "musicVisualHeaderRenderer")
            ?: findFirst(json.o("header"), "musicImmersiveHeaderRenderer")
        val sections = findFirst(json.o("contents"), "sectionListRenderer").arr("contents")
        val about = sections.firstNotNullOfOrNull { it.o("musicDescriptionShelfRenderer") }
        val sub = h.o("subscriptionButton", "subscribeButtonRenderer")
        return ArtistPage(
            id = id,
            name = h.o("title").text().orEmpty(),
            audience = h.o("monthlyListenerCount").text(),
            subscribers = sub.o("subscriberCountText").text(),
            description = about.o("description").text() ?: h.o("description").text(),
            banner = bestThumbnail(h.o("thumbnail")),
            channelId = sub.str("channelId"),
            subscribed = sub?.optBoolean("subscribed") == true,
            shuffle = h.o("playButton", "buttonRenderer", "navigationEndpoint", "watchEndpoint")?.toWatch(),
            radio = h.o("startRadioButton", "buttonRenderer", "navigationEndpoint", "watchEndpoint")?.toWatch(),
            sections = sections.mapNotNull(::section),
        )
    }

    private fun JSONObject.toWatch() = WatchRef(str("videoId"), str("playlistId"), str("params"))

    private fun header(json: JSONObject): JSONObject? {
        val keys = listOf("musicResponsiveHeaderRenderer", "musicDetailHeaderRenderer", "musicHeaderRenderer", "musicVisualHeaderRenderer")
        for (k in keys) {
            findFirst(json.o("contents"), k)?.let { return it }
            findFirst(json.o("header"), k)?.let { return it }
        }
        return null
    }

    fun albumPage(id: String, json: JSONObject): AlbumPage {
        val h = header(json)
        val subRuns = h.o("subtitle").runs()
        val subtitleTexts = subRuns.map { it.optString("text") }.filter { it.trim() != "•" }
        val strap = h.o("straplineTextOne").runs()
        val artists = artistRefs(strap).ifEmpty { artistRefs(subRuns) }
        val playlistId = json.o("microformat", "microformatDataRenderer").str("urlCanonical")
            ?.substringAfter("list=", "")?.takeIf { it.isNotEmpty() }
            ?: findFirst(h, "watchPlaylistEndpoint").str("playlistId")
        val thumb = bestThumbnail(h.o("thumbnail"))?.let { Thumbs.square(it, 1080) }
        val secondary = json.o("contents", "twoColumnBrowseResultsRenderer", "secondaryContents")
            ?: json.o("contents")
        val songShelf = findFirst(secondary, "musicShelfRenderer") ?: findFirst(secondary, "musicPlaylistShelfRenderer")
        val songs = songShelf.arr("contents").mapNotNull { c ->
            (c.o("musicResponsiveListItemRenderer")?.let(::responsive) as? SongItem)?.song
        }.map { s ->
            s.copy(
                thumbnailUrl = s.thumbnailUrl ?: thumb?.let { Thumbs.square(it, 544) },
                album = s.album ?: AlbumRef(id, h.o("title").text().orEmpty()),
                artists = s.artists.ifEmpty { artists },
                artist = s.artist.ifBlank { artists.joinToString(", ") { it.name } },
            )
        }
        val sections = findFirst(secondary, "sectionListRenderer").arr("contents")
            .filter { it.has("musicCarouselShelfRenderer") }
            .mapNotNull(::section)
        return AlbumPage(
            id = id,
            playlistId = playlistId,
            title = h.o("title").text().orEmpty(),
            type = subtitleTexts.firstOrNull(),
            year = subtitleTexts.lastOrNull { it.matches(Regex("""\d{4}""")) },
            artists = artists,
            thumbnail = thumb,
            stats = h.o("secondSubtitle").text(),
            description = findFirst(h, "musicDescriptionShelfRenderer").o("description").text() ?: h.o("description").text(),
            songs = songs,
            sections = sections,
        )
    }

    fun playlistPage(id: String, json: JSONObject): PlaylistPage {
        val h = header(json)
        val editable = findFirst(json, "musicEditablePlaylistDetailHeaderRenderer") != null
        val shelf = findFirst(json.o("contents"), "musicPlaylistShelfRenderer") ?: findFirst(json.o("contents"), "musicShelfRenderer")
        val songs = shelf.arr("contents").mapNotNull { (it.o("musicResponsiveListItemRenderer")?.let(::responsive) as? SongItem)?.song }
        val strap = h.o("straplineTextOne").text()
        val subtitle = h.o("subtitle").runs().map { it.optString("text") }.filter { it.trim() != "•" }
        val micro = json.o("microformat", "microformatDataRenderer")
        return PlaylistPage(
            id = id,
            title = h.o("title").text() ?: micro.str("title").orEmpty(),
            author = strap ?: subtitle.getOrNull(1),
            subtitle = subtitle.joinToString(" • ").ifBlank { null },
            stats = h.o("secondSubtitle").text(),
            description = findFirst(h, "musicDescriptionShelfRenderer").o("description").text() ?: h.o("description").text(),
            thumbnail = (bestThumbnail(h.o("thumbnail")) ?: bestThumbnail(micro.o("thumbnail")))?.let { Thumbs.square(it, 1080) },
            songs = songs,
            continuation = continuation(shelf),
            editable = editable,
            byline = byline(h, strap ?: subtitle.getOrNull(1)),
            privacy = findFirst(json, "musicPlaylistEditHeaderRenderer").str("privacy"),
        )
    }

    /** The playlist's makers: the header's pictures and names when it has them, else the author. */
    private fun byline(h: JSONObject?, author: String?): Byline? {
        val stack = findFirst(h, "avatarStackViewModel")
        val text = stack.o("text").str("content") ?: author ?: return null
        val photos = stack.arr("avatars").mapNotNull { a -> a.o("avatarViewModel", "image").arr("sources").lastOrNull()?.str("url") }
        return Byline(text, photos.ifEmpty { listOf(null) })
    }

    fun gridPage(json: JSONObject): GridPage {
        val title = header(json).o("title").text()
        val items = findAll(json.o("contents") ?: json, "musicTwoRowItemRenderer").mapNotNull(::twoRow)
            .ifEmpty { findAll(json.o("contents") ?: json, "musicResponsiveListItemRenderer").mapNotNull(::responsive) }
        return GridPage(title, items, continuation(json.o("contents")))
    }

    fun gridContinuation(json: JSONObject): GridPage {
        val items = findAll(json, "musicTwoRowItemRenderer").mapNotNull(::twoRow)
        return GridPage(null, items, continuation(json.o("continuationContents") ?: json.opt("onResponseReceivedActions")))
    }

    fun homePage(json: JSONObject): HomePage {
        val list = findFirst(json.o("contents") ?: json.o("continuationContents"), "sectionListRenderer")
            ?: json.o("continuationContents", "sectionListContinuation")
        val sections = list.arr("contents").mapNotNull(::section)
        return HomePage(sections, continuation(list))
    }

    fun radio(json: JSONObject): Pair<List<Song>, String?> {
        val panel = findFirst(json, "playlistPanelRenderer") ?: findFirst(json, "playlistPanelContinuation")
        val songs = findAll(panel ?: json, "playlistPanelVideoRenderer").mapNotNull(::panelSong)
        return songs to continuation(panel)
    }

    fun moods(json: JSONObject): List<MoodGroup> =
        findAll(json.o("contents") ?: json, "gridRenderer").mapNotNull { grid ->
            val title = grid.o("header", "gridHeaderRenderer", "title").text().orEmpty()
            val items = grid.arr("items").mapNotNull { it.o("musicNavigationButtonRenderer") }.mapNotNull { b ->
                val name = b.o("buttonText").text() ?: return@mapNotNull null
                val browse = b.o("clickCommand", "browseEndpoint") ?: return@mapNotNull null
                val id = browse.str("browseId") ?: return@mapNotNull null
                val color = b.o("solid").takeIf { it?.has("leftStripeColor") == true }?.optLong("leftStripeColor")?.toInt()
                MoodItem(name, color, BrowseRef(id, browse.str("params")))
            }
            if (items.isEmpty()) null else MoodGroup(title, items)
        }

    fun charts(json: JSONObject): ChartsPage {
        val sections = homePage(json).sections
        val countries = findAll(json.opt("frameworkUpdates"), "musicFormBooleanChoice")
            .mapNotNull { it.str("opaqueToken") }
            .distinct()
        val selected = findFirst(json.o("contents"), "musicSortFilterButtonRenderer").o("title").text()
        return ChartsPage(sections, countries, selected)
    }

    fun account(json: JSONObject): AccountInfo? {
        val h = findFirst(json, "activeAccountHeaderRenderer") ?: return null
        return AccountInfo(
            name = h.o("accountName").text() ?: return null,
            email = h.o("email").text() ?: h.o("channelHandle").text(),
            photo = bestThumbnail(h.o("accountPhoto")),
        )
    }
}

/** Thumbnail URL resizing for YouTube Music's image servers. */
object Thumbs {
    private val SIZE = Regex("""=w\d+-h\d+[^/]*$""")
    private val S_SIZE = Regex("""=s\d+[^/]*$""")

    fun square(url: String, px: Int): String = resize(url, px, px)

    fun resize(url: String, w: Int, h: Int): String = when {
        !url.contains("googleusercontent.com") && !url.contains("ggpht.com") -> url
        SIZE.containsMatchIn(url) -> url.replace(SIZE, "=w$w-h$h-p-l90-rj")
        S_SIZE.containsMatchIn(url) -> url.replace(S_SIZE, "=w$w-h$h-p-l90-rj")
        else -> url
    }
}
