package com.ruskcoder.wavemusic.player

import android.net.Uri

/**
 * googlevideo checks that the User-Agent matches the YouTube client that produced the URL
 * (the `c=` query param). A mismatch is a common cause of HTTP 403 on playback.
 *
 * The app versions below go stale; if playback starts returning 403, update them to match
 * whatever the current NewPipe Extractor release uses.
 */
object StreamUserAgent {
    const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
    private const val ANDROID = "com.google.android.youtube/19.28.35 (Linux; U; Android 15; US) gzip"
    const val VR = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    const val KIDS = "com.google.android.apps.youtube.kids/10.11.0 (Linux; U; Android 14) gzip"
    private const val IOS = "com.google.ios.youtube/20.03.02 (iPhone16,2; U; CPU iOS 18_2_1 like Mac OS X;)"

    /** Taken from NewPipe itself, so it always matches the visionOS client version it extracts with. */
    private val VISIONOS by lazy {
        org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
            .getVisionOsUserAgent(org.schabi.newpipe.extractor.localization.Localization.DEFAULT)
    }

    fun forUrl(uri: Uri): String {
        val client = uri.getQueryParameter("c")?.uppercase() ?: return BROWSER
        return when {
            client == "ANDROID_VR" -> VR
            client == "ANDROID_KIDS" -> KIDS
            client.startsWith("ANDROID") -> ANDROID
            client == "IOS" -> IOS
            // Without the matching UA, googlevideo serves the first few chunks then answers 403.
            client == "VISIONOS" -> VISIONOS
            else -> BROWSER
        }
    }
}
