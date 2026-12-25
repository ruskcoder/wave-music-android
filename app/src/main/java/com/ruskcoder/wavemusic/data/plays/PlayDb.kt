package com.ruskcoder.wavemusic.data.plays

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ruskcoder.wavemusic.data.AlbumRef
import com.ruskcoder.wavemusic.data.ArtistRef
import com.ruskcoder.wavemusic.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A stretch of a song that was heard: media positions, and the clock time it started. */
data class PlaySegment(val fromMs: Long, val toMs: Long, val atMs: Long, val heardMs: Long)

/** What's known of one play so far; written over its row each time it's saved. */
data class PlayRow(
    val uid: String,
    val song: Song,
    val startedAtMs: Long,
    val updatedAtMs: Long,
    val tzOffsetMin: Int,
    val heardMs: Long,
    val startPosMs: Long,
    val endPosMs: Long,
    val maxPosMs: Long,
    val durationMs: Long,
    val seeks: Int,
    val pauses: Int,
    val startReason: String,
    /** Null until it ends; stays null when the app was killed mid-song. */
    val endReason: String?,
    val queueName: String?,
    val shuffled: Boolean,
    val loopMode: String,
    val offline: Boolean,
    val downloaded: Boolean,
    /** Account the play should be reported to; null when history sync was off or signed out. */
    val ytAccount: String?,
)

/** One listen, read back for stats: a play and any later ones that carried it on. */
data class Listen(
    val song: Song,
    val startedAtMs: Long,
    val tzOffsetMin: Int,
    val heardMs: Long,
    /** Heard for long enough to count as a play. */
    val counted: Boolean,
    val queueName: String?,
)

/** A play that never reached YouTube, to send once there's a connection. */
data class PendingReport(val uid: String, val videoId: String, val durationMs: Long, val segments: List<Pair<Long, Long>>)

/**
 * Every play, kept forever on the phone (plays.db): one row per time a song was played, the exact
 * stretches heard, and the song's details as they were. The source for listening stats.
 *
 * Read stats from the `listens` view: it joins a play picked up again after the app was closed to
 * the play it carries on from, and works out what counts (30 seconds heard, or half of a song
 * shorter than a minute) and what was skipped. Minutes come from `segments.heard_ms`, dated by
 * `segments.at`, so a play that runs over midnight lands on both days.
 */
class PlayDb(context: Context, private val scope: CoroutineScope) {

    private val file = File(context.filesDir, FILE)

    // One write at a time, in the order they were asked for.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val serial = Dispatchers.IO.limitedParallelism(1)
    private var closed = false

    private val helper = object : SQLiteOpenHelper(context, file.path, null, VERSION) {
        override fun onConfigure(db: SQLiteDatabase) {
            // One file with no write-ahead log beside it, so a copy of it is a whole backup.
            db.disableWriteAheadLogging()
        }

        override fun onCreate(db: SQLiteDatabase) = SCHEMA.forEach(db::execSQL)

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private fun write(what: String, block: (SQLiteDatabase) -> Unit) {
        scope.launch(serial) {
            if (closed) return@launch
            runCatching {
                val db = helper.writableDatabase
                db.beginTransaction()
                try {
                    block(db)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }.onFailure { android.util.Log.w("WavePlays", "Couldn't $what", it) }
        }
    }

    /** Saves [row] and adds the stretches heard since it was last saved. */
    fun save(row: PlayRow, segments: List<PlaySegment>) = write("save play ${row.uid}") { db ->
        saveSong(db, row)
        val values = ContentValues().apply {
            put("updated_at", row.updatedAtMs)
            put("heard_ms", row.heardMs)
            put("end_pos_ms", row.endPosMs)
            put("max_pos_ms", row.maxPosMs)
            put("duration_ms", row.durationMs)
            put("seeks", row.seeks)
            put("pauses", row.pauses)
            put("end_reason", row.endReason)
        }
        if (db.update("plays", values, "uid=?", arrayOf(row.uid)) == 0) {
            values.apply {
                put("uid", row.uid)
                put("root_uid", if (row.startReason == "resumed") rootOfLast(db, row) else row.uid)
                put("video_id", row.song.videoId)
                put("started_at", row.startedAtMs)
                put("tz_offset_min", row.tzOffsetMin)
                put("start_pos_ms", row.startPosMs)
                put("start_reason", row.startReason)
                put("queue_name", row.queueName)
                put("shuffled", row.shuffled)
                put("loop_mode", row.loopMode)
                put("offline", row.offline)
                put("downloaded", row.downloaded)
                put("yt_account", row.ytAccount)
            }
            db.insertOrThrow("plays", null, values)
        }
        segments.forEach { s ->
            db.insertOrThrow(
                "segments",
                null,
                ContentValues().apply {
                    put("play_uid", row.uid)
                    put("from_ms", s.fromMs)
                    put("to_ms", s.toMs)
                    put("at", s.atMs)
                    put("heard_ms", s.heardMs)
                },
            )
        }
    }

    /** The play a resumed song carries on from: the last one, if it was this song, cut off. */
    private fun rootOfLast(db: SQLiteDatabase, row: PlayRow): String =
        db.rawQuery("SELECT root_uid, video_id, end_reason FROM plays ORDER BY id DESC LIMIT 1", null).use { c ->
            val carriesOn = c.moveToFirst() && c.getString(1) == row.song.videoId && (c.isNull(2) || c.getString(2) == "closed")
            if (carriesOn) c.getString(0) else row.uid
        }

    private fun saveSong(db: SQLiteDatabase, row: PlayRow) {
        val s = row.song
        val values = ContentValues().apply {
            // A song can come from a list with less detail: never blank out what's known.
            if (s.title.isNotBlank()) put("title", s.title)
            if (s.artist.isNotBlank()) put("artist", s.artist)
            if (s.artists.isNotEmpty()) {
                put("artists", JSONArray(s.artists.map { JSONObject().put("id", it.id).put("name", it.name) }).toString())
            }
            s.album?.let {
                put("album_id", it.id)
                put("album", it.name)
            }
            s.thumbnailUrl?.let { put("thumbnail", it) }
            if (row.durationMs > 0) put("duration_ms", row.durationMs)
            put("is_video", s.isVideo)
        }
        if (db.update("songs", values, "video_id=?", arrayOf(s.videoId)) == 0) {
            values.put("video_id", s.videoId)
            db.insertOrThrow("songs", null, values)
        }
        // Each artist on its own row, so "top artists" is a plain join.
        s.artists.forEach { a ->
            db.execSQL(
                "INSERT OR IGNORE INTO song_artists(video_id, artist_key, name) VALUES(?,?,?)",
                arrayOf<Any>(s.videoId, a.id ?: a.name.lowercase(), a.name),
            )
        }
    }

    // ---- Reading ---------------------------------------------------------------------------------

    /** The years anything was played in, where it was played, newest first. */
    suspend fun years(): List<Int> = withContext(serial) {
        if (closed) return@withContext emptyList()
        helper.readableDatabase.rawQuery(
            "SELECT DISTINCT CAST(strftime('%Y', started_at / 1000 + tz_offset_min * 60, 'unixepoch') AS INTEGER) AS y FROM listens WHERE counted = 1 ORDER BY y DESC",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(c.getInt(0)) } }
    }

    /** Everything played in [year], by the clock where it was played. */
    suspend fun listensIn(year: Int): List<Listen> {
        fun utc(y: Int) = java.time.LocalDate.of(y, 1, 1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        val day = 86_400_000L
        return listens(utc(year) - day, utc(year + 1) + day).filter { it.startedAtMs + it.tzOffsetMin * 60_000L in utc(year) until utc(year + 1) }
    }

    /** Every listen, counted or not, started from [fromMs] up to [toMs], oldest first. */
    suspend fun listens(fromMs: Long, toMs: Long): List<Listen> = withContext(serial) {
        if (closed) return@withContext emptyList()
        helper.readableDatabase.rawQuery(
            "SELECT l.video_id, l.started_at, l.tz_offset_min, l.heard_ms, l.counted, s.title, s.artist, s.artists, " +
                "s.album_id, s.album, s.thumbnail, s.duration_ms, s.is_video, p.queue_name " +
                "FROM listens l JOIN songs s ON s.video_id=l.video_id JOIN plays p ON p.uid=l.root_uid " +
                "WHERE l.started_at>=CAST(? AS INTEGER) AND l.started_at<CAST(? AS INTEGER) ORDER BY l.started_at",
            arrayOf(fromMs.toString(), toMs.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val artists = c.getString(7)?.let { text ->
                        runCatching {
                            val a = JSONArray(text)
                            (0 until a.length()).map { i ->
                                a.getJSONObject(i).let { ArtistRef(if (it.isNull("id")) null else it.optString("id"), it.getString("name")) }
                            }
                        }.getOrNull()
                    }.orEmpty()
                    val albumId = c.getString(8)
                    val album = c.getString(9)
                    add(
                        Listen(
                            song = Song(
                                videoId = c.getString(0),
                                title = c.getString(5),
                                artist = c.getString(6),
                                durationSec = (c.getLong(11) / 1000).toInt(),
                                thumbnailUrl = c.getString(10),
                                artists = artists,
                                album = if (albumId != null && album != null) AlbumRef(albumId, album) else null,
                                isVideo = c.getInt(12) == 1,
                            ),
                            startedAtMs = c.getLong(1),
                            tzOffsetMin = c.getInt(2),
                            heardMs = c.getLong(3),
                            counted = c.getInt(4) == 1,
                            queueName = c.getString(13),
                        ),
                    )
                }
            }
        }
    }

    // ---- Reports to YouTube --------------------------------------------------------------------

    fun markReported(uid: String) = write("mark $uid reported") { db ->
        db.execSQL("UPDATE plays SET yt_reported=1 WHERE uid=?", arrayOf<Any>(uid))
    }

    fun markTried(uid: String) = write("count a try for $uid") { db ->
        db.execSQL("UPDATE plays SET yt_tries=yt_tries+1 WHERE uid=?", arrayOf<Any>(uid))
    }

    /** Plays for [account] from the last week that YouTube hasn't had, except [exceptUid]. */
    suspend fun pending(account: String, exceptUid: String): List<PendingReport> = withContext(serial) {
        if (closed) return@withContext emptyList()
        val db = helper.writableDatabase
        db.rawQuery(
            "SELECT uid, video_id, duration_ms FROM plays WHERE yt_reported=0 AND yt_tries<5 " +
                "AND yt_account=? AND uid<>? AND updated_at>CAST(? AS INTEGER) ORDER BY id LIMIT 20",
            arrayOf(account, exceptUid, (System.currentTimeMillis() - WEEK_MS).toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val uid = c.getString(0)
                    val segments = db.rawQuery("SELECT from_ms, to_ms FROM segments WHERE play_uid=? ORDER BY id", arrayOf(uid)).use { s ->
                        buildList { while (s.moveToNext()) add(s.getLong(0) to s.getLong(1)) }
                    }
                    add(PendingReport(uid, c.getString(1), c.getLong(2), segments))
                }
            }
        }
    }

    // ---- Backup --------------------------------------------------------------------------------

    /** Copies the database to [target], after every write asked for so far. False if there's none. */
    suspend fun copyTo(target: File): Boolean = withContext(serial) {
        if (!file.isFile) return@withContext false
        file.copyTo(target, overwrite = true)
        true
    }

    /** Stops writing for good, before a restore replaces the file and the app restarts. */
    suspend fun close() = withContext(serial) {
        closed = true
        helper.close()
        File(file.path + "-journal").delete()
        Unit
    }

    companion object {
        const val FILE = "plays.db"
        private const val VERSION = 1
        private const val WEEK_MS = 7 * 24 * 60 * 60 * 1000L

        private val SCHEMA = listOf(
            """CREATE TABLE songs(
                video_id TEXT PRIMARY KEY, title TEXT NOT NULL DEFAULT '', artist TEXT NOT NULL DEFAULT '', artists TEXT,
                album_id TEXT, album TEXT, thumbnail TEXT, duration_ms INTEGER, is_video INTEGER NOT NULL DEFAULT 0)""",
            """CREATE TABLE song_artists(
                video_id TEXT NOT NULL, artist_key TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(video_id, artist_key))""",
            """CREATE TABLE plays(
                id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT NOT NULL UNIQUE, root_uid TEXT NOT NULL,
                video_id TEXT NOT NULL, started_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
                tz_offset_min INTEGER NOT NULL, heard_ms INTEGER NOT NULL, start_pos_ms INTEGER NOT NULL,
                end_pos_ms INTEGER NOT NULL, max_pos_ms INTEGER NOT NULL, duration_ms INTEGER NOT NULL,
                seeks INTEGER NOT NULL, pauses INTEGER NOT NULL, start_reason TEXT NOT NULL, end_reason TEXT,
                queue_name TEXT, shuffled INTEGER NOT NULL, loop_mode TEXT NOT NULL,
                offline INTEGER NOT NULL, downloaded INTEGER NOT NULL,
                yt_account TEXT, yt_reported INTEGER NOT NULL DEFAULT 0, yt_tries INTEGER NOT NULL DEFAULT 0)""",
            "CREATE INDEX plays_started ON plays(started_at)",
            "CREATE INDEX plays_video ON plays(video_id)",
            "CREATE INDEX plays_root ON plays(root_uid)",
            """CREATE TABLE segments(
                id INTEGER PRIMARY KEY AUTOINCREMENT, play_uid TEXT NOT NULL, from_ms INTEGER NOT NULL,
                to_ms INTEGER NOT NULL, at INTEGER NOT NULL, heard_ms INTEGER NOT NULL)""",
            "CREATE INDEX segments_play ON segments(play_uid)",
            "CREATE INDEX segments_at ON segments(at)",
            """CREATE VIEW listens AS
                SELECT g.root_uid, g.video_id, g.started_at, l.tz_offset_min, g.heard_ms, g.duration_ms, l.end_reason,
                    (g.heard_ms >= 30000 OR (g.duration_ms > 0 AND g.heard_ms * 2 >= g.duration_ms)) AS counted,
                    (COALESCE(l.end_reason, '') = 'finished') AS finished,
                    (COALESCE(l.end_reason, '') IN ('next','previous','replaced')
                        AND (g.duration_ms <= 0 OR l.end_pos_ms < g.duration_ms * 0.9)) AS skipped
                FROM (SELECT root_uid, video_id, MIN(started_at) AS started_at,
                        SUM(heard_ms) AS heard_ms, MAX(duration_ms) AS duration_ms, MAX(id) AS last_id
                      FROM plays GROUP BY root_uid, video_id) g
                JOIN plays l ON l.id = g.last_id""",
        )
    }
}
