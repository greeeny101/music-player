# MusicPlayer: build plan

## Context

The bar currently plays music from a tablet by switching between VLC (shuffle everything, or a chosen playlist) and the YouTube app (customer requests). Staff need **one easy app** that:

- plays the local library (several hundred files) as an endless random mix, tilted toward the decades and genres that suit who's in the bar
- slots YouTube requests into the queue
- fixes loud or quiet tracks
- sends songs between tablets running the app

Target device: the Relndoo T10P (Android 15, 800 × 1280, density 186, 3 GB RAM). The virtual tablet `T10P_API35` mirrors it. Both are listed in `CLAUDE.md`. The workspace is empty apart from `requirements.md`, `CLAUDE.md`, `.gitignore` and `docs/`.

## Decisions (from requirements.md + Q&A, 2026-12-17)

| Topic | Decision |
|---|---|
| Layout | **Landscape only**, designed for the tablet (≈1101 × 688 dp). Dark theme by default, light theme in Settings. Big touch targets. |
| Music source | Audio files on the tablet, plus **YouTube / YouTube Music** links and search. No Spotify. |
| YouTube | **In-app embedded player** in a small video window, queued like any song. It may show ads, because Premium can't be used inside other apps. Search shows only videos that allow embedding. A pasted link that can't be embedded gets an "Open in YouTube" button and is skipped automatically. |
| YouTube search | Uses a free YouTube Data API key, entered once in Settings (Claude will walk you through getting one). About 100 searches a day. Pasted links don't use any of the allowance. |
| Mix | **DJ-style faders per decade** (50s … 20s, plus "No year"; anything before 1960 counts as 50s), genre chips (✓ include / ✕ skip) and saved presets. The mix applies to "Everything" or to the chosen playlist. |
| Song info | Files are tagged inconsistently, so: read tags, then guess from folder names and from other tracks on the same album, then a **"Fix song info" screen** for bulk-setting decade and genre. Fixes are saved in the app's database; music files are never changed. |
| Queue | Shows the next 10. ✕ removes a song. Requests: Play now / Play next (top of Up Next) / Add to queue (bottom of Up Next; changed 2026-12-19). Requests make Up Next longer instead of pushing random songs out, and are marked **R**. A song already in Up Next isn't added twice: it's marked as a request and, for Play next / Play now, moved up (2026-12-19). |
| Sound | Peak **limiter** (always on). **Auto-level loudness** (each song measured once in the background). **"Quieter/louder until next song"** buttons. **10-band EQ** for the current song. A **"Remember for this song"** button saves the volume/EQ for next time. These don't apply to YouTube; the YouTube video's own volume still works. No crossfade. |
| Transfer | **Same Wi-Fi, on demand.** Send a playlist or selected songs to another device running the app. They arrive as a new playlist. A 4-digit pairing code is required. No automatic sync. |
| Playlist import | **VLC files** (.m3u/.m3u8/.xspf) and **YouTube playlist links**. Songs already on the tablet play from the tablet, the rest from YouTube. Missing songs are only looked up on YouTube just before they play, to save the daily search allowance. |
| Staff lock | **Owner PIN** needed for deleting songs, Settings, the YouTube key, sending/receiving and deleting playlists. Staff can do everything else. Unlocking lasts 5 minutes. |
| Always on | Screen stays on while the app is open. Music plays from a foreground service, so it keeps going even if staff switch apps. No auto-start and no locking the tablet to the app. |
| Install | Signed APK published on GitHub releases (`greeeny101`). Free, no ads or tracking. |
| Later (not v1) | Phone **remote control**: a web page served by the tablet, opened on any phone on the same Wi-Fi by scanning a QR code, with no app to install. Optional online lookup of missing years/genres. |

## Mockups (landscape tablet)

**1 · Now Playing (home screen)**
```
┌──────────────────────────────────────────────────────────────────────────────┐
│ ♫ MusicPlayer     [Now Playing]  Library  Playlists  YouTube          🔒  ⚙ │
├───────────────────────────────────────────────┬──────────────────────────────┤
│ ┌───────────┐  DANCING QUEEN                  │ SOURCE  [Everything ▾]       │
│ │  ARTWORK  │  ABBA · Arrival · 1976 · Disco  │──────────────────────────────│
│ │ (or small │                                 │ UP NEXT                      │
│ │ YT video) │  ━━━━━━━━━━━━━●━━━━━━  2:11/3:51│  1 Africa · Toto  '82     ✕  │
│ └───────────┘                                 │  2 ▶YT Mr Brightside (req) ✕ │
│        ⏮          ( ⏯ )          ⏭           │  3 Faith · G. Michael '87  ✕ │
│                                               │  4 Kids · Kylie  '00      ✕  │
│ VOL ━━━━━━●━━━  [− this song +]  [EQ]  LIMIT● │  5 September · EW&F '78   ✕  │
├───────────────────────────────────────────────┤  6 …                         │
│ MIX  [Afternoon 50+ ▾]  [Save preset]         │  7 …                         │
│  60s  70s  80s  90s  00s  10s  20s   ??       │  8 …                         │
│   ┃    █    █    ┃    ┃    ┃    ┃    ┃        │  9 …                         │
│   █    █    █    █    ┃    ┃    ┃    █        │ 10 …                         │
│   █    █    █    █    █    █    ┃    █        │                              │
│  40%  80%  80%  50%  25%  10%   0%  30%       │ [⟳ Reshuffle upcoming]       │
│ GENRES [Pop ✓] [Rock ✓] [Disco ✓] [Rap ✕] [+] │                              │
└───────────────────────────────────────────────┴──────────────────────────────┘
```
Moving a fader or chip immediately refreshes the random songs in Up Next. Requests stay where they are.

**2 · This-song sound panel (opens from [EQ] / [− this song +])**
```
┌ This song: Dancing Queen ─────────────────────────────────────┐
│ Volume  [−6 dB] [−3 dB] [ 0 ] [+3 dB]   resets at next song    │
│  31  62 125 250 500  1k  2k  4k  8k 16k   (±12 dB)            │
│   ┃   █   █   ┃   ┃   ┃   ┃   ┃   ┃   ┃                        │
│ Quick: [Flat] [Less bass] [Less harsh] [More vocals]           │
│ [ Remember for this song ]                          [ Close ]  │
└────────────────────────────────────────────────────────────────┘
```

**3 · Library**
```
│ Library  [Songs] Albums Artists Genres Decades  [🔍 search…]  [Fix song info (37)] │
│ ☐ Africa           Toto         Toto IV    1982  Rock    3:41  ⋮                 │
│ ☐ Dancing Queen    ABBA         Arrival    1976  Disco   3:51  ⋮                 │
│ ☐ Mr Brightside    The Killers  Hot Fuss    ??    ??     3:42  ⋮                 │
│ 2 selected: [Play next] [Add to playlist] [Hide from mix] [Set decade/genre] [🔒 Delete] │
```
The ⋮ menu has: Play now · Play next · Add to queue · Add to playlist · Hide from mix · Edit info.

**4 · Fix song info**
```
│ Fix song info: 37 songs are missing a year or genre      Group by [Album ▾]   │
│ ☑ Hot Fuss · The Killers (11)            Decade [00s ▾]  Genre [Rock ▾]     │
│ ☐ /Music/Party folder (9)                Decade [ ?  ▾]  Genre [ ?   ▾]     │
│ ☐ Unknown album · Various (17)           Decade [ ?  ▾]  Genre [ ?   ▾]     │
│                                                    [Apply to selected]       │
```

**5 · YouTube**
```
│ YouTube  [🔍 mr brightside                         ] [Search]   [Paste link]  │
│ ┌thumb┐ Mr Brightside – The Killers (Official Video) 3:47 [Play now][Next][Queue] │
│ ┌thumb┐ The Killers – Mr Brightside (Lyrics)         3:43 [Play now][Next][Queue] │
│                                                    Searches left today: ~92   │
```

**6 · Playlists, and Send to another tablet (🔒)**
```
│ Playlists                      [+ New] [Import VLC file] [Import YouTube link] │
│ Friday night      124 songs · 3 from YouTube        [▶ Play] [🔀 Shuffle]  ⋮   │
│ From: Bar tablet 2  34 songs · received 17 Dec      [▶ Play] [🔀 Shuffle]  ⋮   │

┌ Send to another tablet ───────────────────────────────────────┐
│ What:  ◉ Playlist [Friday night ▾]   ○ Selected songs (12)     │
│ To:    Bar tablet 2 (found on Wi-Fi)                           │
│ Code shown on the other tablet: [_ _ _ _]           [ Send ]   │
│ Sending 34 songs · 210 MB  ━━━━━━━━●━━━━━ 62%                  │
└────────────────────────────────────────────────────────────────┘
```

**7 · Settings (🔒)**: YouTube API key (with a "How to get one" guide) · loudness target · limiter ceiling · no-repeat window (default 3 h) · theme · owner PIN · device name (for transfers).

## Technical approach

**Stack:** Kotlin, Jetpack Compose + Material 3, a single activity, MVVM (ViewModel + StateFlow), Navigation Compose and Gradle Kotlin DSL with `gradle/libs.versions.toml`. Dependencies are wired by hand through an `AppContainer` (no Hilt). minSdk 29 (Android 10), targetSdk 36, compileSdk 37 (already installed). App ID `io.github.greeeny101.musicplayer`. Locked to landscape (`sensorLandscape`). Use the latest stable AGP/Gradle that supports compileSdk 37, building with Android Studio's bundled JDK.

**Dependencies:**
- **AndroidX:** Media3 (ExoPlayer + session), Room, DataStore, Navigation, Lifecycle (WorkManager dropped 2026-12-19: loudness measuring runs inside the app)
- **Coil:** artwork loading, with a small memory cache because the tablet has 3 GB RAM
- **Ktor:** a CIO server for receiving transfers (also the future web remote), and a client for the YouTube API and sending transfers, with kotlinx.serialization
- **`android-youtube-player` core (PierfrancescoSoffritti):** use v13 or later, which includes the 2025 fix for the referrer YouTube now requires. Check the latest release at scaffold time.

**Main parts** (package `io.github.greeeny101.musicplayer`):
- `data/`: Room `AppDatabase`, with these tables:
  - `Song`: MediaStore id, path, tags, decade/genre overrides, hidden, loudness, peak, play count, last played
  - `Playlist` and `PlaylistEntry`: each entry is either a song or a YouTube video
  - `MixPreset`
  - `SongAdjustment`: the remembered volume/EQ for a song
  - settings in DataStore, including the owner PIN (stored hashed)
- `library/MediaStoreScanner.kt`: reads audio through MediaStore (`READ_MEDIA_AUDIO`), so no "All files access" is needed. Then guesses missing decade/genre from folder names and album siblings. Deleting uses `MediaStore.createDeleteRequest` (behind the owner PIN).
- `mix/MixEngine.kt`: pure Kotlin, unit tested. Each song's chance of playing is its decade fader × genre include/skip × a no-repeat penalty. Hidden songs never play. It keeps a rolling Up Next of 10. Pinned requests stay in place, and the random songs are regenerated when the mix changes.
- `playback/PlaybackService.kt`: a Media3 `MediaSessionService` running as a foreground service. A `QueueController` combines the random mix, playlist songs and requests. When a YouTube item reaches the front, the local player pauses and the YouTube panel plays. When YouTube reports the video has ended, or that it can't be embedded, the queue moves on.
- `audio/`: a chain of Media3 `AudioProcessor`s, all unit-testable with synthetic signals:
  - `GainProcessor`: loudness auto-level, plus "this song" and remembered adjustments
  - `EqualizerProcessor`: 10 peaking filters
  - `LimiterProcessor`: lookahead peak limiter, ceiling −1 dBFS
  - `LoudnessAnalyzer`, run inside the app at low priority (the song playing and the next one first): decodes with MediaExtractor/MediaCodec and measures loudness the standard broadcast way (BS.1770, K-weighted). The default target is close to YouTube's level, so switching between local songs and YouTube doesn't jump in volume.
- `youtube/`:
  - `YouTubeApi.kt`: search with `videoEmbeddable=true`, embeddable check on video details, YouTube playlist items, and oEmbed for titles of pasted links (no API key needed)
  - `YouTubeUrl.kt`: parses video and playlist links
  - `YouTubePanel.kt`: the embedded player inside the artwork area
- `playlists/`: `M3uParser.kt` and `XspfParser.kt` for VLC files picked through the system file picker. Songs are matched by path, then filename, then a loose "artist – title" match.
- `transfer/`: `DeviceDiscovery.kt` (Android's built-in network discovery, NSD/mDNS, service `_musicplayer._tcp`) and `TransferServer.kt` / `TransferClient.kt`. The pairing code is checked, then the files are streamed along with a JSON manifest (song info, fixes, loudness, playlist order, YouTube entries). Received files are saved to `Music/MusicPlayer/Received/<playlist>/` through MediaStore.
- `ui/`: `theme/`, `nowplaying/`, `library/`, `fixinfo/`, `youtube/`, `playlists/`, `transfer/`, `settings/`, `pin/`. `MainActivity` keeps the screen on.

## Build phases (each ends with something to try on the tablet)

0. **Set up the project.** Create the project with the Gradle wrapper, add `.history/` to `.gitignore`, create `local.properties` with `sdk.dir`, and add a "Decisions from Q&A" section to `requirements.md`. Update `CLAUDE.md` (stack, commands, structure, decisions log).
1. **Clickable prototype.** Build all the screens above with made-up data and real navigation, theme and layout. You review it on the virtual tablet and the real one, and we adjust the look before anything works for real.
2. **Local playback.** Library scan, Now Playing, Up Next with ✕, play now/next/queue, hide songs, owner PIN, delete, keep screen on, and the background service with notification controls.
3. **Mix.** Decade faders, genre chips, presets, the no-repeat window, the playlist as source, and the Fix song info screen.
4. **Sound.** Audio processing chain, loudness measuring in the background, limiter, this-song volume and EQ, and Remember for this song.
5. **YouTube.** API key screen and guide, search, paste link, embedded player in the queue, and the fallback for videos that can't be embedded.
6. **Playlists.** Create and edit playlists, VLC import, and YouTube playlist import with on-demand lookup of missing songs.
7. **Transfer.** Discovery, pairing code, send and receive, arriving as a new playlist.
8. **Release.** Create a signing key (kept outside git, with a backup reminder; **done early, 2026-12-19**), build the release APK, publish it on GitHub releases, and install it on the tablet.
9. **Song list from GitHub** (proposed 2026-12-19, not yet planned). The owner keeps the master song list (playlist.json) in a GitHub repository, and the app fetches updates by itself instead of having them imported by hand. New music on the tablet is already matched against the saved list on every scan; this phase is about keeping the list itself up to date. Plan it with questions first (public or private repository, how often to check, what happens offline, whether staff see when it updated).

Commits: Claude offers a commit at the end of each phase, but only makes it when you say so.

## Verification

- **Unit tests** (`./gradlew test`):
  - MixEngine: weights, zero faders never play, no-repeat, requests stay pinned
  - M3U/XSPF parsing and matching
  - YouTube link parsing
  - Loudness measurement against reference signals
  - Limiter never goes over its ceiling
  - Gain and EQ responses
- **Every phase:** `./gradlew assembleDebug lint test`, then install on `T10P_API35` (`adb -s emulator-5554 install`), check the layout with `adb exec-out screencap`, then install on the real tablet (`adb -s <bar-tablet-serial>`).
- **Test music:** copy about 30 of your own songs, with a mix of tags, to the virtual tablet (`adb push … /sdcard/Music`).
- **Playback checks:** keeps playing with the screen dimmed and after switching apps. Moving faders changes Up Next. A deliberately loud track gets levelled. A YouTube request plays in the panel and hands back to the mix. A video that can't be embedded is skipped.
- **Transfer:** the virtual tablet and the real tablet on the same Wi-Fi send a playlist both ways.
- **Before release:** run a whole evening's worth of mix on the real tablet while watching memory use (`adb shell dumpsys meminfo`).

## Things to know

- **YouTube:** expect occasional ads in the in-app player. While YouTube is playing, its video window has to stay visible (YouTube's rule). The EQ, limiter and auto-level can't reach YouTube audio. YouTube's terms, including Premium, cover personal, non-commercial use, so playing it to customers in the bar isn't covered by them; that's the same as with the YouTube app today.
- **Guest Wi-Fi:** bar guest Wi-Fi often stops devices from seeing each other. Use the staff Wi-Fi, or one tablet's hotspot, for transfers.
- **First measurement takes a while:** the first loudness measurement of several hundred songs could take tens of minutes on the tablet. It runs in the background, and songs play un-levelled until they've been measured.
