package com.ruskcoder.wavemusic.data.innertube

import java.io.File
import java.security.MessageDigest

/**
 * YouTube Music page responses (playlists, the library, home, albums, artists) saved on the phone,
 * so they still open without a connection. Online, pages always come from the server and the copy
 * here is refreshed; offline (or when the request fails) the last saved copy is used instead.
 *
 * Kept in app storage rather than the cache folder so Android doesn't clear it, and trimmed to
 * [maxBytes] by dropping the pages opened longest ago.
 */
class ResponseCache(private val dir: File, private val maxBytes: Long = 64L * 1024 * 1024) {
    init {
        dir.mkdirs()
    }

    fun key(vararg parts: String?): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(parts.joinToString("\u0000") { it.orEmpty() }.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun get(key: String): String? {
        val file = File(dir, key)
        if (!file.isFile) return null
        file.setLastModified(System.currentTimeMillis())
        return runCatching { file.readText() }.getOrNull()
    }

    @Synchronized
    fun put(key: String, text: String) {
        runCatching {
            val tmp = File(dir, "$key.tmp")
            tmp.writeText(text)
            tmp.renameTo(File(dir, key))
            trim()
        }
    }

    private fun trim() {
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes) break
            total -= f.length()
            f.delete()
        }
    }
}
