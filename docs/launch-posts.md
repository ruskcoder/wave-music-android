# Launch posts

Drafts for getting Wave known. Post only after a release with an APK is live.
Attach a screen recording (player, blur, lyrics) to every post where the site allows it: video gets far more clicks than a link.

Links to use:
- Repo: https://github.com/ruskcoder/wave-music-android
- APK: https://github.com/ruskcoder/wave-music-android/releases/latest

## Order

1. IzzyOnDroid listing request (takes a few days, start first)
2. r/androidapps and r/fossdroid
3. Telegram channel, then link it from the README and the app's What's new page
4. awesome-list pull requests
5. Short video on YouTube Shorts / TikTok
6. r/Android (self-promo days only), XDA, then Show HN once early bugs are fixed

---

## Reddit: r/androidapps, r/fossdroid

**Title:** I made Wave, an open-source YouTube Music client built around blur and a cinematic UI

**Body:**

I loved InnerTune for how simple it was, and when it ended I wasn't happy with how cluttered the forks got. So I built Wave.

What it does:
- Real backdrop blur everywhere, with backgrounds taken from the album art
- Hand-tuned animations for the player, queue and menus
- Synced lyrics from LRCLIB, KuGou, YouTube Music and BetterLyrics, word by word
- Spotify library import, matched to YouTube Music
- Last.fm and ListenBrainz scrobbling, Discord status, Android Auto
- Downloads, gapless playback, crossfade, normalization

It's free, GPL-3.0, no ads and no tracking. Android 8+, 64-bit ARM.

APK: https://github.com/ruskcoder/wave-music-android/releases/latest
Source: https://github.com/ruskcoder/wave-music-android

I'd love feedback, especially on what feels off in the UI.

## Reddit: r/Android (check the self-promotion rules and day first)

**Title:** Wave: a free YouTube Music client focused on design (blur, artwork backgrounds, smooth motion)

Body: same as above, shorter. Lead with the video.

## IzzyOnDroid

Open an issue at https://gitlab.com/IzzyOnDroid/repo/-/issues using the "inclusion request" template:

- App: Wave
- Source: https://github.com/ruskcoder/wave-music-android
- License: GPL-3.0
- APKs: attached to GitHub Releases, signed with the same key every release
- Note any anti-features honestly (it uses YouTube Music and Spotify, which are non-free network services: `NonFreeNet`)

## Telegram channel

Name: Wave Music
Description: Releases and news for Wave, an open-source YouTube Music client for Android. https://github.com/ruskcoder/wave-music-android

Post every release with the changelog and two or three screenshots.

## awesome lists (pull requests)

- https://github.com/offa/android-foss (Multimedia section)
- https://github.com/Psyhackological/AAA (if it accepts music clients)

One line each:
`[Wave](https://github.com/ruskcoder/wave-music-android) - YouTube Music client built around blur and a cinematic UI.`

## Short video (YouTube Shorts / TikTok / Instagram Reels)

15 to 30 seconds, no talking needed:
1. Open the app on home (blur visible)
2. Play a song, open the full player
3. Swipe to lyrics as they sync
4. Open the queue and reorder a song
5. End on the repo name

Caption: "I built my own YouTube Music app because the others looked cluttered. It's free and open source."

## Show HN (later)

**Title:** Show HN: Wave, an open-source YouTube Music client for Android focused on design

Body: two or three sentences on why you built it, then what's technically interesting (lyrics auto-offset on the phone with whisper.cpp, stream start optimisations, Spotify matching). HN cares about the how.

## XDA forums

Start a thread in the Android Apps & Games section with the screenshots, feature list, download link and a changelog you update each release.
