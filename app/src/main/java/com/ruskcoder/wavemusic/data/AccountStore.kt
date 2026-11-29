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

    fun signIn(cookie: String) {
        prefs.edit().putString(K_COOKIE, cookie).apply()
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
    }
}
