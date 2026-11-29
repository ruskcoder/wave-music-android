# Wave

A YouTube Music client for Android, built around blur and a cinematic look and feel.

Wave is about how music *feels* on a phone. Frosted glass sits over the whole app, the backdrop
takes its colours from the artwork that's playing, and every sheet, page and button moves with
motion that has been tuned by hand. Under the glass it's a full music app that starts songs fast,
even on slow or limited mobile data.

> [!IMPORTANT]
> **About how this was made:** Wave is about 95% written with [Claude Code](https://claude.com/claude-code).
> Every animation and every part of the look and feel, though, has been polished by hand, carefully
> and in detail, by a human, to give a smoothness that AI alone cannot deliver.

## Inspiration

Wave stands on the shoulders of two open-source YouTube Music clients:

- [InnerTune](https://github.com/z-huang/InnerTune) by z-huang
- [ArchiveTune](https://github.com/koiverse/ArchiveTune)

They showed what a YouTube Music client on Android can do. Wave takes that idea in a different
direction: blur, depth and cinematic motion first.

## Features

**Look and feel**
- Real backdrop blur across the app (Android 12+), with a tinted scrim on older versions
- Backgrounds and tints taken from the current artwork
- Hand-tuned motion for the player sheet, queue, menus and page changes
- A morphing play/pause button, dark and light themes, and a choice of accent colours

**Playback**
- Fast starts on slow connections: stream URL caching, a short start buffer, chunked range
  requests and a 200 MB audio cache
- Gapless playback, crossfade (1 to 12 seconds), volume normalization and skip silence
- A sleep timer, and music videos with full-screen video

**Library and Explore**
- YouTube Music search, home, artists, albums, playlists, Moods & genres and Charts
- Likes that sync with YouTube Music when signed in, plus play history
- Downloads for offline listening, with sorting for playlists

**Lyrics**
- Synced lyrics from LRCLIB, KuGou, YouTube Music and BetterLyrics (word by word), in the order
  you choose
- Edit words and timing, refetch, romanize other scripts, shift the offset, and search every
  provider yourself
- Lyrics are saved on the phone so they show offline

**Around the phone**
- Notification controls, Android Auto and a home-screen widget
- Discord status
- Backup and restore of settings, playlists, sign-ins and downloads
- A What's new page for each release

## Stack

- Kotlin, Jetpack Compose (Material 3)
- Media3 ExoPlayer and MediaLibraryService, with OkHttp
- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) to turn video IDs into audio URLs
- YouTube Music's InnerTube API for browsing, search and the library
- [Haze](https://github.com/chrisbanes/haze) for backdrop blur
- Coil for artwork, Palette for tint colours, AndroidX Graphics Shapes for morphing shapes
- [Lucide](https://lucide.dev) icons, Barlow (OFL) for headings

## Build it

1. Open this folder in Android Studio (Ladybug or newer).
2. Let Gradle sync, then run the `app` configuration on a device or emulator (API 26+).

From the command line: `./gradlew installDebug`.

## Code map

```
app/src/main/java/com/ruskcoder/wavemusic/
├── WaveApp.kt        shared OkHttp client, audio cache, the app-wide player
├── data/             stream resolving, InnerTube client, library, likes, history,
│                     lyrics and lyric edits, downloads, backup, settings
├── player/           ExoPlayer setup, PlaybackService, Android Auto library, chunked requests
├── widget/           home-screen widget
└── ui/
    ├── shell/        top bar, tab bar, app backdrop; one Haze source for all blur
    ├── player/       mini player, full player, artwork stack, lyrics, queue, play/pause morph
    ├── screens/      home, search, explore, artist, album, playlists, collections
    ├── menus/        glass popups, song and lyrics menus
    ├── settings/     options, sign-in, background and accent pickers, What's new
    ├── components/   glass style, motion, sheet drag, rows and shared pieces
    └── theme/        dark/light schemes, Barlow
```

## Known gaps

- Browse artwork in Android Auto uses web URLs, which some head units don't load.
- Crossfade overlaps two players, so it replaces gapless while it's on. Music videos with video
  showing fall back to playing one song at a time.
- KuGou, BetterLyrics and YouTube Music lyrics use unofficial endpoints, like the rest of the app.
- YouTube changes often. If extraction breaks, bump `newpipeExtractor` in
  `gradle/libs.versions.toml`. If playback returns HTTP 403, update the user agents in
  `StreamUserAgent.kt`.
- Wave uses YouTube's internal API, which is against YouTube's Terms of Service.
  Distribute through GitHub or IzzyOnDroid, not the Play Store.
