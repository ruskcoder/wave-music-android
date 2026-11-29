package com.ruskcoder.wavemusic.data

object VideoIds {
    private val BARE_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val IN_LINK = Regex("(?:[?&]v=|youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})")

    /** Accepts a bare ID or any common YouTube / YouTube Music link. */
    fun parse(input: String): String? {
        val text = input.trim()
        if (BARE_ID.matches(text)) return text
        return IN_LINK.find(text)?.groupValues?.get(1)
    }
}

object Thumbnails {
    /**
     * mqdefault is 320x180 (~10 KB). maxresdefault is 1280x720 (~100 KB) and may not exist.
     * hqdefault is avoided: it's 4:3 with letterbox bars, which look wrong cropped square.
     */
    fun url(videoId: String, small: Boolean, large: Boolean = false): String =
        "https://i.ytimg.com/vi/$videoId/${if (small || !large) "mqdefault" else "maxresdefault"}.jpg"
}
