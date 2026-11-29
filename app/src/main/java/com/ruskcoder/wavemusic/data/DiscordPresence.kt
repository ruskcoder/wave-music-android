package com.ruskcoder.wavemusic.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater

/** What Discord should show: the song playing, or nothing. */
data class DiscordActivity(
    val title: String,
    val artist: String?,
    val startMs: Long,
    val endMs: Long?,
    val artworkUrl: String? = null,
)

data class DiscordState(
    val enabled: Boolean = false,
    val signedIn: Boolean = false,
    val username: String? = null,
    val connected: Boolean = false,
    /** The Discord application the status belongs to; needed for the album art to show. Wave's own unless changed. */
    val applicationId: String? = null,
)

/**
 * Discord Rich Presence over the Discord gateway ("Listening to Wave"), the way Android music
 * apps without a desktop client do it: the account's own token, captured from Discord's sign-in
 * page, identifies a gateway session that publishes the activity.
 *
 *  - The status is sent as soon as the session is identified, not after READY: for a user
 *    account READY carries every server and DM and can take several seconds to arrive.
 *  - The gateway traffic is zlib-compressed, which makes that READY a fraction of the size.
 *  - Album art goes through Discord's media proxy (`mp:external/...`), registered under
 *    [DiscordState.applicationId]; Discord only shows pictures for an activity tied to an app.
 */
class DiscordPresence(context: Context, private val http: OkHttpClient) {
    private val prefs = context.getSharedPreferences("discord", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(
        DiscordState(
            enabled = prefs.getBoolean(K_ENABLED, false),
            signedIn = prefs.getString(K_TOKEN, null) != null,
            username = prefs.getString(K_USER, null),
            applicationId = prefs.getString(K_APP, null) ?: DEFAULT_APP_ID,
        ),
    )
    val state: StateFlow<DiscordState> = _state.asStateFlow()

    private var socket: WebSocket? = null
    private var heartbeat: Job? = null
    private var reconnect: Job? = null
    private var pending: Job? = null
    @Volatile private var seq: Int? = null
    /** Identify sent: from here the gateway takes presence updates. */
    @Volatile private var identified = false
    @Volatile private var activity: DiscordActivity? = null
    /** Artwork URL → its `mp:external/...` key, so each picture is registered once. */
    private val assets = ConcurrentHashMap<String, String>()

    // zlib-stream: one inflater for the whole connection; each message ends with 00 00 FF FF.
    private var inflater = Inflater()
    private val compressed = Buffer()

    init {
        if (active()) connect()
    }

    private fun active() = _state.value.enabled && prefs.getString(K_TOKEN, null) != null

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(K_ENABLED, on).apply()
        _state.value = _state.value.copy(enabled = on)
        if (active()) connect() else disconnect()
    }

    fun signIn(token: String) {
        prefs.edit().putString(K_TOKEN, token).putBoolean(K_ENABLED, true).apply()
        _state.value = _state.value.copy(signedIn = true, enabled = true)
        connect()
    }

    fun signOut() {
        disconnect()
        prefs.edit().remove(K_TOKEN).remove(K_USER).apply()
        _state.value = _state.value.copy(signedIn = false, username = null)
    }

    fun setApplicationId(id: String?) {
        val clean = id?.trim()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        prefs.edit().apply { if (clean == null) remove(K_APP) else putString(K_APP, clean) }.apply()
        _state.value = _state.value.copy(applicationId = clean ?: DEFAULT_APP_ID)
        assets.clear()
        schedulePresence(0)
    }

    /**
     * Publishes [next] (null clears the status). Cheap to call often: only changes are sent, and
     * a burst (pause → buffering → play across a song change) settles into one update, since
     * Discord rate-limits presence changes and would otherwise lag behind.
     */
    fun update(next: DiscordActivity?) {
        if (next == activity) return
        activity = next
        schedulePresence(if (next == null) 1_500 else 400)
    }

    private fun schedulePresence(delayMs: Long) {
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            val a = activity
            // Register the picture first (one quick HTTP call), so it arrives with the song.
            val image = a?.artworkUrl?.let { externalAsset(it) }
            if (identified && a == activity) send(3, presence(a, image))
        }
    }

    /** The media proxy key for [url], or null when there's no app set or Discord refused. */
    private fun externalAsset(url: String): String? {
        assets[url]?.let { return it }
        val app = _state.value.applicationId ?: return null
        val token = prefs.getString(K_TOKEN, null) ?: return null
        return runCatching {
            val body = JSONObject().put("urls", JSONArray().put(url)).toString()
                .toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url("https://discord.com/api/v9/applications/$app/external-assets")
                .header("Authorization", token)
                .post(body)
                .build()
            http.newCall(request).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val path = JSONArray(r.body?.string() ?: return@use null)
                    .optJSONObject(0)?.optString("external_asset_path")?.takeIf { it.isNotBlank() }
                path?.let { "mp:$it" }
            }
        }.getOrNull()?.also { assets[url] = it }
    }

    private fun connect() {
        disconnect()
        inflater = Inflater()
        compressed.clear()
        val request = Request.Builder().url("wss://gateway.discord.gg/?v=10&encoding=json&compress=zlib-stream").build()
        socket = http.newWebSocket(request, Listener())
    }

    private fun disconnect() {
        reconnect?.cancel()
        heartbeat?.cancel()
        identified = false
        seq = null
        socket?.close(1000, null)
        socket = null
        _state.value = _state.value.copy(connected = false)
    }

    private fun scheduleReconnect() {
        heartbeat?.cancel()
        identified = false
        _state.value = _state.value.copy(connected = false)
        if (!active()) return
        reconnect?.cancel()
        reconnect = scope.launch {
            delay(3_000)
            if (active()) connect()
        }
    }

    private fun send(op: Int, d: Any?) {
        socket?.send(JSONObject().put("op", op).put("d", d ?: JSONObject.NULL).toString())
    }

    private fun presence(a: DiscordActivity? = activity, image: String? = a?.artworkUrl?.let { assets[it] }): JSONObject {
        val activities = JSONArray()
        if (a != null) {
            activities.put(
                JSONObject()
                    .put("name", "Wave")
                    .put("type", 2) // Listening
                    .put("details", a.title.take(128))
                    .apply { a.artist?.takeIf { it.isNotBlank() }?.let { put("state", it.take(128)) } }
                    .apply { _state.value.applicationId?.let { put("application_id", it) } }
                    .apply {
                        if (image != null) {
                            put("assets", JSONObject().put("large_image", image).put("large_text", a.title.take(128)))
                        }
                    }
                    .put(
                        "timestamps",
                        JSONObject().put("start", a.startMs).apply { a.endMs?.let { put("end", it) } },
                    ),
            )
        }
        return JSONObject()
            .put("since", 0)
            .put("activities", activities)
            .put("status", "online")
            .put("afk", false)
    }

    private fun handle(webSocket: WebSocket, text: String) {
        if (webSocket != socket) return
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (!msg.isNull("s")) seq = msg.optInt("s")
        when (msg.optInt("op")) {
            10 -> {
                val interval = msg.getJSONObject("d").optLong("heartbeat_interval", 41_250)
                heartbeat?.cancel()
                heartbeat = scope.launch {
                    while (isActive) {
                        delay(interval)
                        send(1, seq)
                    }
                }
                val token = prefs.getString(K_TOKEN, null) ?: return
                send(
                    2,
                    JSONObject()
                        .put("token", token)
                        .put("capabilities", 65)
                        .put("compress", false)
                        .put(
                            "properties",
                            JSONObject().put("os", "Android").put("browser", "Discord Android").put("device", "Android"),
                        )
                        .put("presence", presence()),
                )
                identified = true
                // The identify carried whatever was known then; send the song (with its picture)
                // straight away rather than waiting for READY.
                schedulePresence(0)
            }
            0 -> if (msg.optString("t") == "READY") {
                val name = msg.optJSONObject("d")?.optJSONObject("user")?.let { u ->
                    u.optString("global_name").takeIf { it.isNotBlank() && it != "null" } ?: u.optString("username")
                }
                if (name != null) prefs.edit().putString(K_USER, name).apply()
                _state.value = _state.value.copy(connected = true, username = name ?: _state.value.username)
            }
            1 -> send(1, seq)
            7, 9 -> {
                webSocket.close(1000, null)
                scheduleReconnect()
            }
        }
    }

    private inner class Listener : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) = handle(webSocket, text)

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (webSocket != socket) return
            compressed.write(bytes)
            val n = bytes.size
            val flushed = n >= 4 && bytes[n - 4] == 0.toByte() && bytes[n - 3] == 0.toByte() &&
                bytes[n - 2] == 0xFF.toByte() && bytes[n - 1] == 0xFF.toByte()
            if (!flushed) return
            val input = compressed.readByteArray()
            val text = runCatching {
                inflater.setInput(input)
                val out = java.io.ByteArrayOutputStream(input.size * 4)
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    val got = inflater.inflate(chunk)
                    if (got == 0) break
                    out.write(chunk, 0, got)
                }
                out.toString(Charsets.UTF_8.name())
            }.getOrNull() ?: return
            handle(webSocket, text)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (webSocket != socket) return
            // 4004: the token no longer works (password changed, signed out elsewhere).
            if (code == 4004) signOut() else scheduleReconnect()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (webSocket == socket) scheduleReconnect()
        }
    }

    private companion object {
        const val K_TOKEN = "token"
        const val K_ENABLED = "enabled"
        const val K_USER = "user"
        const val K_APP = "app"
        /** Wave's own Discord application, used unless another ID is set. Clearing the ID goes back to it. */
        const val DEFAULT_APP_ID = "1576596399200411708"
    }
}
