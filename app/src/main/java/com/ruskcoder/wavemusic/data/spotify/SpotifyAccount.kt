package com.ruskcoder.wavemusic.data.spotify

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.File

data class SpotifyAccountState(
    val signedIn: Boolean = false,
    val profile: SpotifyProfile? = null,
    /** Spotify turned the session down: sign in again. */
    val expired: Boolean = false,
    val syncLikes: Boolean = true,
    val showHome: Boolean = true,
)

/**
 * The linked Spotify account: its web session cookies, and choices about syncing. Kept in the
 * no-backup folder, out of Android's cloud backup and Wave's own backup file.
 */
class SpotifyAccount(context: Context) {
    private val file = File(context.noBackupFilesDir, "spotify.json")

    @Volatile
    var cookie: String? = null
        private set
    private val _state = MutableStateFlow(read())
    val state: StateFlow<SpotifyAccountState> = _state.asStateFlow()
    val username: String? get() = _state.value.profile?.username

    fun signIn(cookie: String) {
        this.cookie = cookie
        change { SpotifyAccountState(signedIn = true, syncLikes = it.syncLikes, showHome = it.showHome) }
    }

    fun signOut() {
        cookie = null
        change { SpotifyAccountState(syncLikes = it.syncLikes, showHome = it.showHome) }
    }

    fun setProfile(profile: SpotifyProfile) = change { if (it.signedIn) it.copy(profile = profile, expired = false) else it }
    fun setExpired() = change { it.copy(expired = it.signedIn) }
    fun setSyncLikes(on: Boolean) = change { it.copy(syncLikes = on) }
    fun setShowHome(on: Boolean) = change { it.copy(showHome = on) }

    private fun change(f: (SpotifyAccountState) -> SpotifyAccountState) {
        _state.update(f)
        write()
    }

    @Synchronized
    private fun write() {
        val s = _state.value
        val o = JSONObject().put("cookie", cookie).put("likes", s.syncLikes).put("home", s.showHome).put("expired", s.expired)
        s.profile?.let { o.put("user", it.username).put("name", it.name).put("photo", it.photo) }
        val tmp = File(file.parentFile, "spotify.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file)
    }

    private fun read(): SpotifyAccountState = runCatching {
        val o = JSONObject(file.readText())
        cookie = o.optString("cookie").takeIf { hasSession(it) }
        SpotifyAccountState(
            signedIn = cookie != null,
            profile = o.optString("user").takeIf { it.isNotEmpty() && cookie != null }
                ?.let { SpotifyProfile(it, o.optString("name"), o.optString("photo").takeIf(String::isNotEmpty)) },
            expired = o.optBoolean("expired"),
            syncLikes = o.optBoolean("likes", true),
            showHome = o.optBoolean("home", true),
        )
    }.getOrDefault(SpotifyAccountState())

    companion object {
        /** Whether [cookie] holds a signed-in web session. */
        fun hasSession(cookie: String?) = cookie?.split(";")?.any { it.trim().startsWith("sp_dc=") && it.trim().length > 6 } == true
    }
}
