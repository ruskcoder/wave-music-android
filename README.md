# Wave

A YouTube Music/Spotify client for Android, built around blur and a cinematic look to redefine how music feels.

## A Personal Anecdote
Modern apps like Spotify or YouTube Music play music well but seem to all have crappy UI interfaces! 

Even the open source options, based on InnerTune, like Metrolist and ArchiveTune, in my opinion, have been filling up with clutter everywhere making it hard to use. I loved InnerTune for its simplicity, and when that project ended I was annoyed at the clutter that the forks had. **For example: The library page in ArchiveTune has a huge unnessary info card at the top, a grid/list button that could be in settings, and has badges that on a small phone like mine, cuts the track count off.** This is just one gripe of mine on one app, among many others. However, I really liked ArchiveTune's Immersive Extended player, which, combined with InnerTune, is the inspiration for the current player design.

I especially don't prefer the material background colors, and I also wanted animations and UI elements to be fine tuned to have minimal clutter. Also, loading times on other apps were horrendus, so I added many fallbacks and alternatives. So yeah, that's a short summary about why I created Wave! 

> [!IMPORTANT]
> **About how this was made:** Wave almost completely written with [Claude Code](https://claude.com/claude-code). However, every animation and every part of the look and feel, though, has been requested and polished by hand, carefully and in detail, by a human, to give a smoothness that AI alone cannot deliver.
> Many prompters let the AI loose to make its own decisions, but I manually drew out a UI I wanted in Figma before handing it over to the agents. 

## Screenshots

<table>
  <tr>
    <td><img src="screenshots/home.png" alt="Home" width="260"></td>
    <td><img src="screenshots/search.png" alt="Search" width="260"></td>
    <td><img src="screenshots/library.png" alt="Library" width="260"></td>
  </tr>
  <tr>
    <td><img src="screenshots/player-2.png" alt="Player" width="260"></td>
    <td><img src="screenshots/lyrics.png" alt="Lyrics" width="260"></td>
    <td><img src="screenshots/settings.png" alt="Settings" width="260"></td>
  </tr>
</table>

More screenshots are in [screenshots/](screenshots).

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

## Inspiration & Thanks

Wave gives thanks to two open-source YouTube Music clients:

- [InnerTune](https://github.com/z-huang/InnerTune) by z-huang
- [ArchiveTune](https://github.com/koiverse/ArchiveTune)

