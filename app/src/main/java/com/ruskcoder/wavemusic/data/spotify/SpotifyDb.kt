package com.ruskcoder.wavemusic.data.spotify

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ruskcoder.wavemusic.data.LibraryStore
import com.ruskcoder.wavemusic.data.Song
import org.json.JSONObject

data class SavedMatch(val song: Song, val sure: Boolean)

/** An edit waiting to reach Spotify. With [song], its track is still to be found ([uri] is the YouTube ID). */
data class SpotifyEdit(val id: Long, val kind: String, val target: String, val uri: String, val tries: Int, val song: Song?)

/** Which YouTube song each Spotify track is, and edits made while Spotify couldn't be reached. */
class SpotifyDb(context: Context) : SQLiteOpenHelper(context, "spotify.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE matches(track_id TEXT PRIMARY KEY, video_id TEXT NOT NULL, sure INTEGER NOT NULL, song TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX matches_video ON matches(video_id)")
        db.execSQL(
            "CREATE TABLE edits(id INTEGER PRIMARY KEY AUTOINCREMENT, account TEXT NOT NULL, kind TEXT NOT NULL, " +
                "target TEXT NOT NULL, uri TEXT NOT NULL, tries INTEGER NOT NULL DEFAULT 0, song TEXT)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun match(trackId: String): SavedMatch? =
        readableDatabase.rawQuery("SELECT song, sure FROM matches WHERE track_id=?", arrayOf(trackId)).use { c ->
            if (!c.moveToFirst()) null else runCatching { SavedMatch(LibraryStore.songFrom(JSONObject(c.getString(0))), c.getInt(1) == 1) }.getOrNull()
        }

    /** The track a YouTube song is known to be; guesses aren't returned. */
    fun trackFor(videoId: String): String? =
        readableDatabase.rawQuery("SELECT track_id FROM matches WHERE video_id=? AND sure=1 ORDER BY at DESC LIMIT 1", arrayOf(videoId))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }

    fun save(trackId: String, song: Song, sure: Boolean) {
        val values = ContentValues().apply {
            put("track_id", trackId)
            put("video_id", song.videoId)
            put("sure", sure)
            put("song", LibraryStore.songJson(song).toString())
            put("at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("matches", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun queue(account: String, kind: String, target: String, uri: String, song: Song? = null) {
        // A later like or unlike of the same song replaces one still waiting.
        if (kind != "add") dropLikes(account, uri)
        val values = ContentValues().apply {
            put("account", account)
            put("kind", kind)
            put("target", target)
            put("uri", uri)
            put("song", song?.let { LibraryStore.songJson(it).toString() })
        }
        writableDatabase.insert("edits", null, values)
    }

    /** Forgets waiting likes and unlikes of [uri]: a newer one has gone through. */
    fun dropLikes(account: String, uri: String) {
        writableDatabase.delete("edits", "account=? AND uri=? AND kind IN ('like','unlike')", arrayOf(account, uri))
    }

    fun edits(account: String): List<SpotifyEdit> =
        readableDatabase.rawQuery("SELECT id, kind, target, uri, tries, song FROM edits WHERE account=? ORDER BY id LIMIT 100", arrayOf(account)).use { c ->
            buildList { while (c.moveToNext()) add(SpotifyEdit(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4), c.getString(5)?.let { s -> LibraryStore.songFrom(JSONObject(s)) })) }
        }

    fun done(id: Long) {
        writableDatabase.delete("edits", "id=?", arrayOf(id.toString()))
    }

    fun tried(id: Long) = writableDatabase.execSQL("UPDATE edits SET tries=tries+1 WHERE id=?", arrayOf<Any>(id))

    fun clearEdits() {
        writableDatabase.delete("edits", null, null)
    }
}
