package com.ruskcoder.wavemusic.data

import android.os.Build

/**
 * Turns lyrics in other scripts into Latin letters, on the phone, with the ICU transliterator that
 * ships in Android 10 and later ("Any-Latin", then "Latin-ASCII" to drop accent marks). No
 * download and no network.
 *
 * Good for scripts that are written as they sound: Devanagari (Hindi), Cyrillic, Greek, Arabic,
 * Hebrew, Thai, Korean Hangul and Japanese kana. Chinese characters come out as pinyin. Japanese
 * kanji also come out as Chinese readings, since ICU has no Japanese dictionary.
 */
object Romanizer {
    val available: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    private val transliterator by lazy {
        if (available) android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII") else null
    }

    /** Whether [text] has letters outside the Latin alphabet, so romanizing it would change it. */
    fun needs(text: String): Boolean = text.any { ch ->
        ch.isLetter() && Character.UnicodeScript.of(ch.code) !in LatinScripts
    }

    /** [text] in Latin letters, or null when it's already Latin (or this Android can't do it). */
    fun romanize(text: String): String? {
        if (!needs(text)) return null
        val t = transliterator ?: return null
        return synchronized(this) { runCatching { t.transliterate(text) }.getOrNull() }
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != text }
    }

    private val LatinScripts = setOf(
        Character.UnicodeScript.LATIN,
        Character.UnicodeScript.COMMON,
        Character.UnicodeScript.INHERITED,
    )
}
