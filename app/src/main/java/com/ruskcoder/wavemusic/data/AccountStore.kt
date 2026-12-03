package com.ruskcoder.wavemusic.data

import android.content.Context
import android.webkit.CookieManager
import com.ruskcoder.wavemusic.data.innertube.AccountInfo
import com.ruskcoder.wavemusic.data.innertube.YouTubeMusic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The linked YouTube Music (Google) account: the music.youtube.com cookie the login page captured,
 * plus the name, email and photo shown in Settings. Stored in app-private preferences.
 */
class AccountStore(context: Context) {

    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    private val _info = MutableStateFlow(readInfo())
    val info: StateFlow<AccountInfo?> = _info.asStateFlow()

    val cookie: String? get() = prefs.getString(K_COOKIE, null)

    val signedIn: Boolean get() = cookie?.let(YouTubeMusic::sapisid) != null

    /**
     * Which signed-in Google account in the cookie the session is for (`X-Goog-AuthUser`), and
     * the brand account's ID when the YouTube channel belongs to one. Without these, requests for
     * a second account or a brand channel read the wrong (often empty) library or are refused.
     */
    val authUser: String? get() = prefs.getString(K_AUTH_USER, null)
    val pageId: String? get() = prefs.getString(K_PAGE_ID, null)

    /** Tells accounts apart without holding who they are; null when signed out. */
    val key: String?
        get() = if (!signedIn) null else {
            val id = "${prefs.getString(K_EMAIL, null)}|${authUser.orEmpty()}|${pageId.orEmpty()}"
            java.util.UUID.nameUUIDFromBytes(id.toByteArray()).toString()
        }

    fun signIn(cookie: String, authUser: String? = null, pageId: String? = null) {
        prefs.edit()
            .putString(K_COOKIE, cookie)
            .putString(K_AUTH_USER, authUser)
            .putString(K_PAGE_ID, pageId)
            .apply()
    }

    fun setInfo(info: AccountInfo?) {
        prefs.edit()
            .putString(K_NAME, info?.name)
            .putString(K_EMAIL, info?.email)
            .putString(K_PHOTO, info?.photo)
            .apply()
        _info.value = info
    }

    /** Forgets the account here and clears the WebView's Google cookies, so the next login is fresh. */
    fun signOut() {
        prefs.edit().clear().apply()
        _info.value = null
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }

    private fun readInfo(): AccountInfo? {
        val name = prefs.getString(K_NAME, null) ?: return null
        return AccountInfo(name, prefs.getString(K_EMAIL, null), prefs.getString(K_PHOTO, null))
    }

    private companion object {
        const val K_COOKIE = "cookie"
        const val K_NAME = "name"
        const val K_EMAIL = "email"
        const val K_PHOTO = "photo"
        const val K_AUTH_USER = "auth_user"
        const val K_PAGE_ID = "page_id"
    }
}
