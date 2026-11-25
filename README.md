# Wave (Android)

A music player built for fast loading on slow or limited mobile data.

Right now it's a single test screen: paste a YouTube video ID or link, press Play, and see how
long each step took. Toggles below let you switch each speed optimization on and off to measure
what it's worth.

## Stack

- Kotlin, Jetpack Compose (Material 3)
- Media3 ExoPlayer with OkHttp
- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) to turn video IDs into audio URLs
- Coil for artwork, Palette for tint colors
- [Haze](https://github.com/chrisbanes/haze) for backdrop blur (real blur on Android 12+, tinted scrim below)
- [Lucide](https://lucide.dev) icons, Barlow (OFL) for headings

## Open it

1. Open this folder in Android Studio (Ladybug or newer).
2. Let Gradle sync, then run the `app` configuration on a device or emulator (API 26+).

From the command line: `./gradlew installDebug`.

## What the screen measures

| Stat | Meaning |
|---|---|
| Wait for stream URL | Time from tapping Play until a playable URL was ready, and where it came from (URL cache, resolved on paste, or extracted after the tap) |
| Extraction time | How long NewPipe Extractor took, when it ran |
| Tap → first audio | Total time from tapping Play to hearing sound |
| Downloaded / Read from disk cache | Bytes from the network vs. from the local audio cache |

## Speed options

| Option | What it does |
|---|---|
| Low-data audio | Picks itag 249 (~50 kbps Opus) instead of 251 (~160 kbps) |
| Cache stream URLs | Keeps resolved URLs in memory and on disk until they expire (~6 h). Retries once with a fresh URL if a cached one is rejected |
| Resolve on paste | Starts extracting as soon as a valid ID is entered |
| Fast start buffer | `DefaultLoadControl` starts playback after 250 ms instead of 2.5 s |
| Chunked range requests | `ChunkedDataSource` fetches 512 KB ranges to avoid googlevideo throttling |
| Audio disk cache | Media3 `SimpleCache`, 200 MB LRU, keyed by `videoId:itag` |
| Small thumbnails | `mqdefault` (320×180) instead of `hqdefault` (480×360) |
| Pre-warm connections | HEAD requests at launch so TLS is set up before the first Play |

## Code map

```
app/src/main/java/dev/wave/music/
├── WaveApp.kt                 shared OkHttp client, audio cache, NewPipe init, pre-warm
├── data/
│   ├── NewPipeDownloader.kt   NewPipe's HTTP calls go through the shared OkHttp client
│   ├── StreamResolver.kt      video ID → audio URL, itag choice, URL cache
│   ├── SampleLibrary.kt       placeholder playlists of real YouTube music videos
│   ├── SettingsStore.kt       speed toggles, theme and accent (SharedPreferences)
│   └── YouTubeIds.kt          ID/link parsing, thumbnail URLs
├── player/
│   ├── PlayerFactory.kt       builds ExoPlayer from the current toggles
│   ├── ChunkedDataSource.kt   splits a stream into Range requests
│   └── StreamUserAgent.kt     matches User-Agent to the URL's YouTube client
└── ui/
    ├── MainActivity.kt        theme switch + edge-to-edge
    ├── PlayerViewModel.kt     shared playback state (activity-scoped)
    ├── shell/WaveShell.kt     top bar, tab bar, overlays; one Haze source for all blur
    ├── screens/               Home (blank), Search (template), Library list, playlist page
    ├── player/                MiniPlayer (art-tinted glass), FullPlayer
    ├── settings/              theme + accent picker, playback test, loading-speed toggles
    ├── components/            Lucide icons, glass style, inset rows, pill slider
    └── theme/                 dark/light schemes, Barlow
```

## Known gaps

- Playback runs inside the activity. There's no `MediaSessionService` yet, so there are no
  notification controls and Android may stop playback in the background.
- YouTube changes often. If extraction breaks, bump `newpipeExtractor` in
  `gradle/libs.versions.toml`. If playback returns HTTP 403, update the user agents in
  `StreamUserAgent.kt`.
- This uses YouTube's internal API, which is against YouTube's Terms of Service.
  Distribute through GitHub or IzzyOnDroid, not the Play Store.
