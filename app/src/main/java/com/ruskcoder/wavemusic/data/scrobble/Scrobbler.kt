package com.ruskcoder.wavemusic.data.scrobble

import android.content.Context
import android.util.Log
import com.ruskcoder.wavemusic.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class ScrobbleState(
    val listenBrainzUser: String? = null,
    val lastFmUser: String? = null,
    /** Last.fm's page was opened and Wave is waiting for the user to allow it there. */
    val lastFmPending: Boolean = false,
    val lastFmKey: String = "",
    val lastFmSecret: String = "",
)

/** Sends songs listened to (half of one, or four minutes) to ListenBrainz and Last.fm. */
class Scrobbler(context: Context, private val client: OkHttpClient, private val scope: CoroutineScope) {
    private val file = File(context.noBackupFilesDir, "scrobble.json")
    private val saved = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    private val lock = Mutex()
    private val _state = MutableStateFlow(stateOf(false))
    val state: StateFlow<ScrobbleState> = _state.asStateFlow()

    private fun value(key: String): String? = synchronized(saved) { saved.optString(key).takeIf { it.isNotEmpty() } }

    private fun stateOf(pending: Boolean) = ScrobbleState(value("lbUser"), value("fmUser"), pending, value("fmKey").orEmpty(), value("fmSecret").orEmpty())

    private fun change(pending: Boolean = false, f: JSONObject.() -> Unit) {
        synchronized(saved) {
            saved.f()
            val tmp = File(file.parentFile, "scrobble.json.tmp")
            tmp.writeText(saved.toString())
            tmp.renameTo(file)
        }
        _state.update { stateOf(pending) }
    }

    // ---- Accounts --------------------------------------------------------------------------------

    suspend fun connectListenBrainz(token: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("https://api.listenbrainz.org/1/validate-token").header("Authorization", "Token $token").build()
        val answer = client.newCall(request).execute().use { JSONObject(it.body?.string().orEmpty()) }
        if (!answer.optBoolean("valid")) throw IOException("ListenBrainz didn't accept that token")
        answer.getString("user_name").also { name -> change { put("lbToken", token).put("lbUser", name) } }
    }

    fun disconnectListenBrainz() = change {
        remove("lbToken")
        remove("lbUser")
        remove("lbQueue")
    }

    fun setLastFmApp(key: String, secret: String) = change { put("fmKey", key).put("fmSecret", secret) }

    /** The page where the user allows Wave; [finishLastFm] follows. */
    suspend fun startLastFm(): String {
        val token = lastFm(mapOf("method" to "auth.getToken")).getString("token")
        change(pending = true) { put("fmToken", token) }
        return "https://www.last.fm/api/auth/?api_key=${value("fmKey")}&token=$token"
    }

    suspend fun finishLastFm(): String {
        val session = lastFm(mapOf("method" to "auth.getSession", "token" to (value("fmToken") ?: throw IOException("Connect again")))).getJSONObject("session")
        return session.getString("name").also { name ->
            change {
                put("fmSession", session.getString("key")).put("fmUser", name)
                remove("fmToken")
            }
        }
    }

    fun disconnectLastFm() = change {
        listOf("fmSession", "fmUser", "fmToken", "fmQueue").forEach(::remove)
    }

    // ---- Sending -------------------------------------------------------------------------------

    fun scrobble(song: Song, durationMs: Long, startedAtMs: Long) {
        val lb = value("lbToken") != null
        val fm = value("fmSession") != null
        if (!lb && !fm) return
        val listen = JSONObject().put("at", startedAtMs / 1000).put("title", song.title)
            .put("artist", song.artists.firstOrNull()?.name ?: song.artist).put("album", song.album?.name).put("ms", durationMs)
        scope.launch {
            change(_state.value.lastFmPending) {
                if (lb) put("lbQueue", (optJSONArray("lbQueue") ?: JSONArray()).put(listen))
                if (fm) put("fmQueue", (optJSONArray("fmQueue") ?: JSONArray()).put(listen))
            }
            flush()
        }
    }

    /** Sends everything waiting; what fails stays for the next song. */
    private suspend fun flush() = lock.withLock {
        runCatching { drain("lbQueue", ::sendListenBrainz) }.onFailure { Log.w("WaveScrobble", "ListenBrainz", it) }
        runCatching { drain("fmQueue", ::sendLastFm) }.onFailure { Log.w("WaveScrobble", "Last.fm", it) }
    }

    private suspend fun drain(key: String, send: suspend (List<JSONObject>) -> Unit) {
        while (true) {
            val batch = synchronized(saved) { saved.optJSONArray(key)?.let { a -> (0 until minOf(a.length(), 50)).map { a.getJSONObject(it) } } }.orEmpty()
            if (batch.isEmpty()) return
            send(batch)
            change(_state.value.lastFmPending) {
                // Only what was sent: more may have joined the end, or the account been removed.
                optJSONArray(key)?.let { a -> put(key, JSONArray((batch.size until a.length()).map { a.get(it) })) }
            }
        }
    }

    private suspend fun sendListenBrainz(batch: List<JSONObject>) = withContext(Dispatchers.IO) {
        val payload = JSONArray(
            batch.map {
                JSONObject().put("listened_at", it.getLong("at")).put(
                    "track_metadata",
                    JSONObject().put("track_name", it.getString("title")).put("artist_name", it.getString("artist"))
                        .put("release_name", it.optString("album").takeIf(String::isNotEmpty))
                        .put("additional_info", JSONObject().put("duration_ms", it.optLong("ms")).put("media_player", "Wave")),
                )
            },
        )
        val body = JSONObject().put("listen_type", if (batch.size == 1) "single" else "import").put("payload", payload)
        val request = Request.Builder().url("https://api.listenbrainz.org/1/submit-listens").header("Authorization", "Token ${value("lbToken")}")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use {
            // 400: it won't ever take these, so they're dropped rather than block the rest.
            if (!it.isSuccessful && it.code != 400) throw IOException("ListenBrainz answered ${it.code}")
        }
    }

    private suspend fun sendLastFm(batch: List<JSONObject>) {
        val params = HashMap<String, String>()
        params["method"] = "track.scrobble"
        params["sk"] = value("fmSession") ?: return
        batch.forEachIndexed { i, o ->
            params["artist[$i]"] = o.getString("artist")
            params["track[$i]"] = o.getString("title")
            params["timestamp[$i]"] = o.getLong("at").toString()
            o.optString("album").takeIf { it.isNotEmpty() }?.let { params["album[$i]"] = it }
            o.optLong("ms").takeIf { it > 0 }?.let { params["duration[$i]"] = (it / 1000).toString() }
        }
        lastFm(params)
    }

    private suspend fun lastFm(params: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val key = value("fmKey") ?: throw IOException("Add your Last.fm API key first")
        val secret = value("fmSecret") ?: throw IOException("Add your Last.fm shared secret first")
        val all = params + ("api_key" to key)
        val form = FormBody.Builder()
        all.forEach { (k, v) -> form.add(k, v) }
        form.add("api_sig", signature(all, secret)).add("format", "json")
        val request = Request.Builder().url("https://ws.audioscrobbler.com/2.0/").post(form.build()).build()
        val answer = client.newCall(request).execute().use { r ->
            runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrElse { throw IOException("Last.fm answered ${r.code}") }
        }
        if (answer.has("error")) throw IOException(answer.optString("message").ifEmpty { "Last.fm refused" })
        answer
    }

    companion object {
        /** Longer than 30 seconds, and half of it or four minutes heard. */
        fun counts(heardMs: Long, durationMs: Long) = durationMs > 30_000 && heardMs >= minOf(durationMs / 2, 240_000L)

        fun signature(params: Map<String, String>, secret: String): String {
            val text = params.toSortedMap().entries.joinToString("") { it.key + it.value } + secret
            return MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }
}
