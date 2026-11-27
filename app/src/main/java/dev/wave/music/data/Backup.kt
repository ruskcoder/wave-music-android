package dev.wave.music.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import dev.wave.music.WaveApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What a backup can hold. Each is chosen when backing up, and again when restoring. */
enum class BackupPart(val label: String, val detail: String) {
    Settings("Settings", "Playback, appearance, lyrics and sort choices"),
    Library("Playlists and library", "Phone playlists, liked songs, saved albums, followed artists, history and the queue"),
    SignIns("Sign-ins", "Your Google (YouTube Music) and Discord sign-ins. Keep this backup private."),
    Downloads("Downloaded songs", "Every song saved on the phone, so they play offline straight after restoring"),
}

/** What a backup file holds, read from its manifest. */
data class BackupInfo(val parts: Set<BackupPart>, val createdAtMs: Long, val downloadCount: Int, val downloadBytes: Long)

/**
 * Backs Wave up to a single zip file the user picks (through the system file picker), and restores
 * from one. Inside: manifest.json, each SharedPreferences file as JSON under prefs/, the library's
 * JSON files under files/, and downloaded songs under downloads/.
 */
class BackupManager(private val app: WaveApp) {

    private val filesDir: File get() = app.filesDir
    private val downloadsDir: File get() = File(filesDir, "downloads")

    /** Preferences files and app files that make up each part. */
    private val prefsByPart = mapOf(
        BackupPart.Settings to listOf("speed_settings", "sort"),
        BackupPart.Library to listOf("queue"),
        BackupPart.SignIns to listOf("account", "discord"),
    )
    private val filesByPart = mapOf(
        BackupPart.Library to listOf("library.json", "likes.json", "history.json", "lyrics_edits.json"),
        BackupPart.Downloads to listOf("downloads.json"),
    )

    fun downloadFiles(): List<File> =
        downloadsDir.listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".part") && it.length() > 0 }

    fun downloadBytes(): Long = downloadFiles().sumOf { it.length() }

    suspend fun export(uri: Uri, parts: Set<BackupPart>, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val songs = if (BackupPart.Downloads in parts) downloadFiles() else emptyList()
        val total = songs.sumOf { it.length() }.coerceAtLeast(1)
        var done = 0L
        val out = app.contentResolver.openOutputStream(uri, "w") ?: error("Couldn't open the file")
        ZipOutputStream(out.buffered()).use { zip ->
            val manifest = JSONObject()
                .put("app", "wave")
                .put("version", 1)
                .put("createdAt", System.currentTimeMillis())
                .put("parts", JSONArray(parts.map { it.name }))
                .put("downloadCount", songs.size)
                .put("downloadBytes", songs.sumOf { it.length() })
            zip.putText("manifest.json", manifest.toString())
            for (part in parts) {
                prefsByPart[part].orEmpty().forEach { name -> zip.putText("prefs/$name.json", prefsToJson(app.getSharedPreferences(name, Context.MODE_PRIVATE)).toString()) }
                filesByPart[part].orEmpty().forEach { name ->
                    val f = File(filesDir, name)
                    if (f.isFile) zip.putFile("files/$name", f) {}
                }
            }
            // Songs are already compressed audio, so they're stored as they are.
            zip.setLevel(Deflater.NO_COMPRESSION)
            songs.forEach { f ->
                zip.putFile("downloads/${f.name}", f) { n ->
                    done += n
                    onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        onProgress(1f)
    }

    suspend fun inspect(uri: Uri): BackupInfo = withContext(Dispatchers.IO) {
        val input = app.contentResolver.openInputStream(uri) ?: error("Couldn't open the file")
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "manifest.json") {
                    val m = JSONObject(zip.readBytes().toString(Charsets.UTF_8))
                    require(m.optString("app") == "wave") { "This isn't a Wave backup" }
                    val names = m.optJSONArray("parts") ?: JSONArray()
                    val parts = (0 until names.length()).mapNotNull { i -> BackupPart.entries.firstOrNull { it.name == names.getString(i) } }.toSet()
                    return@withContext BackupInfo(parts, m.optLong("createdAt"), m.optInt("downloadCount"), m.optLong("downloadBytes"))
                }
            }
        }
        error("This isn't a Wave backup")
    }

    /**
     * Restores [parts] from the backup, replacing what's there now. The app restarts afterwards
     * so every part of it reads the restored data.
     */
    suspend fun restore(uri: Uri, parts: Set<BackupPart>, total: Long, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val input = app.contentResolver.openInputStream(uri) ?: error("Couldn't open the file")
        val prefsWanted = parts.flatMap { prefsByPart[it].orEmpty() }.toSet()
        val filesWanted = parts.flatMap { filesByPart[it].orEmpty() }.toSet()
        val songs = BackupPart.Downloads in parts
        if (songs) downloadsDir.mkdirs()
        var done = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                // Only plain names inside the known folders, so a crafted zip can't write elsewhere.
                val leaf = name.substringAfterLast('/')
                if (entry.isDirectory || leaf.isBlank() || leaf.contains("..") || leaf.contains('\\')) continue
                when {
                    name.startsWith("prefs/") && name.count { it == '/' } == 1 -> {
                        val prefName = leaf.removeSuffix(".json")
                        if (prefName in prefsWanted) {
                            jsonToPrefs(JSONObject(zip.readBytes().toString(Charsets.UTF_8)), app.getSharedPreferences(prefName, Context.MODE_PRIVATE))
                        }
                    }
                    name.startsWith("files/") && name.count { it == '/' } == 1 -> {
                        if (leaf in filesWanted) writeAtomically(File(filesDir, leaf), zip) {}
                    }
                    name.startsWith("downloads/") && name.count { it == '/' } == 1 && songs -> {
                        writeAtomically(File(downloadsDir, leaf), zip) { n ->
                            done += n
                            onProgress((done.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }
        onProgress(1f)
    }

    // ---- Zip helpers -----------------------------------------------------------------------------

    private fun ZipOutputStream.putText(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun ZipOutputStream.putFile(name: String, file: File, onBytes: (Int) -> Unit) {
        putNextEntry(ZipEntry(name))
        file.inputStream().use { copy(it, this, onBytes) }
        closeEntry()
    }

    private fun writeAtomically(target: File, input: InputStream, onBytes: (Int) -> Unit) {
        val tmp = File(target.parentFile, "${target.name}.restore")
        tmp.outputStream().use { copy(input, it, onBytes) }
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    private fun copy(input: InputStream, output: OutputStream, onBytes: (Int) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            output.write(buffer, 0, n)
            onBytes(n)
        }
    }

    // ---- Preferences as JSON -------------------------------------------------------------------

    private fun prefsToJson(prefs: SharedPreferences): JSONObject {
        val root = JSONObject()
        prefs.all.forEach { (key, value) ->
            val entry = when (value) {
                is Boolean -> JSONObject().put("t", "b").put("v", value)
                is Int -> JSONObject().put("t", "i").put("v", value)
                is Long -> JSONObject().put("t", "l").put("v", value)
                is Float -> JSONObject().put("t", "f").put("v", value.toDouble())
                is String -> JSONObject().put("t", "s").put("v", value)
                is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(value.map { it.toString() }))
                else -> null
            }
            if (entry != null) root.put(key, entry)
        }
        return root
    }

    private fun jsonToPrefs(json: JSONObject, prefs: SharedPreferences) {
        val edit = prefs.edit().clear()
        json.keys().forEach { key ->
            val e = json.optJSONObject(key) ?: return@forEach
            when (e.optString("t")) {
                "b" -> edit.putBoolean(key, e.optBoolean("v"))
                "i" -> edit.putInt(key, e.optInt("v"))
                "l" -> edit.putLong(key, e.optLong("v"))
                "f" -> edit.putFloat(key, e.optDouble("v").toFloat())
                "s" -> edit.putString(key, e.optString("v"))
                "ss" -> edit.putStringSet(key, e.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet())
            }
        }
        edit.commit()
    }
}
