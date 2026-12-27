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
| Transfer (**replaced 2026-12-26** by Upload songs, see "Phase 7 in detail") | **Same Wi-Fi, on demand.** Send a playlist or selected songs to another device running the app. They arrive as a new playlist. A 4-digit pairing code is required. No automatic sync. |
| Playlist import | **VLC files** (.m3u/.m3u8/.xspf) and **YouTube playlist links**. Songs already on the tablet play from the tablet, the rest from YouTube. Missing songs are only looked up on YouTube just before they play, to save the daily search allowance. |
| Staff lock | **Owner PIN** needed for deleting songs, Settings, the YouTube key, sending/receiving and deleting playlists. Staff can do everything else. Unlocking lasts 5 minutes. |
| Always on | Screen stays on while the app is open. Music plays from a foreground service, so it keeps going even if staff switch apps. No auto-start and no locking the tablet to the app. |
| Install | Signed APK published on GitHub releases (`greeeny101`). Free, no ads or tracking. |
| Later (not v1) | Phone **remote control**: a web page served by the tablet, opened on any phone on the same Wi-Fi by scanning a QR code, with no app to install. Its first part, sending YouTube links from a phone, comes in phase 5 (decided 2026-12-20). |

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
5. **YouTube.** API key screen and guide, search, paste link, embedded player in the queue, the fallback for videos that can't be embedded, and the phone link page. See "Phase 5 in detail" below.
6. **Playlists.** Create and edit playlists, VLC import, and YouTube playlist import with on-demand lookup of missing songs.
7. **Upload songs** (was Transfer; changed 2026-12-26). Songs from staff phones and the old tablet, through the phone page. See "Phase 7 in detail", which replaces the pairing-code plan and mockup 6's Send dialog.
8. **Release.** Create a signing key (kept outside git, with a backup reminder; **done early, 2026-12-19**), build the release APK, publish it on GitHub releases, and install it on the tablet.
9. **Song list from GitHub** (proposed 2026-12-19; **planning started 2026-12-22, see "Phase 9 in detail"**, which supersedes the rest of this paragraph). The owner keeps the master song list (playlist.json) in a GitHub repository, and the app fetches updates by itself instead of having them imported by hand. New music on the tablet is already matched against the saved list on every scan; this phase is about keeping the list itself up to date. Plan it with questions first (public or private repository, how often to check, what happens offline, whether staff see when it updated).

Commits: Claude offers a commit at the end of each phase, but only makes it when you say so.

## Phase 5 in detail (planned 2026-12-20)

Version **0.5.0** (versionCode 5). Built in four steps, each tried on the virtual tablet before the next (all four built and committed by 2026-12-20), then a fifth (5e) once the phone page had been used on the bar's Wi-Fi:

- **5a:** YouTube songs play (links, the video, handing over, failures, volume, recent requests).
- **5b:** search with the API key.
- **5c:** the phone link page.
- **5d:** "Number one on a date" (added 2026-12-20): the UK number one for a date's chart week, plus the weeks either side, on the phone page and the YouTube screen. Built-in list of every UK number one since 1952 from Wikipedia's lists, checked for new ones about weekly when online. Plays the tablet's copy if there is one, else YouTube (the song list's link, else one search, remembered while the app is open). The song list's YouTube links are kept in the database from version 5, so each tablet re-imports the list once after installing 0.5.0.
- **5e:** the phone page gets the Now Playing buttons and search (added 2026-12-20). **Back, Play/Pause, Skip** do exactly what the tablet's buttons do (Back restarts the song after 5 s), and the tablet says "From a phone: …"; no volume. **One box, "Search YouTube, or paste a link"**, like the tablet's: a link is checked as before; words list matching tablet songs straight away (no search used); **Search YouTube** shows up to 10 videos, using the tablet's key and the same 100 searches a day (the key never goes to phones), and a video whose song is on the tablet asks first. A YouTube song can only start playing while MusicPlayer is on the tablet's screen (YouTube's rule), and the phone says so.

### What was decided

| Topic | Decision |
|---|---|
| Video on Now Playing | While a YouTube song plays, the video sits at the **top of the Up Next column** (about 350 × 200 dp; YouTube requires at least 200 × 200). Up Next shows about 6 songs below it. The deck keeps its size and shows the video's picture where the artwork goes. |
| Other screens | The video **floats in a corner** (same size, with its title and a "Back" button to Now Playing). It can be dragged to any corner, and the corner is remembered. |
| Leaving the app | YouTube has to be visible while it plays, so a YouTube song **pauses** if staff leave the app (Home, another app). Songs from the tablet keep playing as before. |
| Links on the tablet | A link typed or pasted into the **search box** shows that video instead of searching, so it uses none of the allowance. The **Paste link** button takes the copied link straight away; if nothing usable was copied, it opens the text box. |
| Checking links | A pasted link is **checked straight away** (YouTube's free oEmbed check, no key): its title and picture appear, or "This video can't play in other apps [Open in YouTube]", or "Video not found". |
| Failing at its turn | If a queued video still fails when it comes up (removed, no internet, blocked), the app **skips to the next song after about 5 s**, and a bar says "Couldn't play Mr Brightside [Open in YouTube]". |
| Volume | The main VOLUME fader works on YouTube. **This song −** turns the video down in 3 dB steps, and **+** brings it back up, but not past normal (YouTube's player can't go above full). EQ, auto-level and the limiter don't reach YouTube: the EQ panel and the limiter light say so. |
| Search | **10 results**, any kind, only videos that allow other apps. Each shows its picture, title, channel and length, with Play now / Next / Queue. Each search uses about 1% of the day's allowance. "Searches left today: ~92" is the app's own count, reset when Google resets it (midnight Pacific time); when it runs out, search says when it's back, and links still work. |
| Already on the tablet | Choosing a YouTube video whose song is on the tablet asks first: **Play the tablet's copy** (main button) or **Play YouTube anyway**. Artist and title must both match; live and remix videos match the studio song (that's why it asks). The phone link page gets the same choice. While typing, tablet songs that match appear at the top of the YouTube screen, so no search is used. |
| Recent requests | The YouTube screen lists the **last 30 YouTube songs played**, newest first, before anything is searched. Typing filters them; YouTube is only searched when Search is pressed. |
| API key | Entered in Settings (PIN), with the "How to get one" guide. It's restricted to the YouTube Data API only, and never goes in the code, logs or screenshots. The owner makes it now, with Claude walking through it. |
| Saved session | YouTube requests in Up Next, and a YouTube song playing, are **kept** when the app reopens (`MixCodec` learns YouTube items). |
| Phone link page | **In phase 5.** It's a web page served by the tablet. Paste a YouTube link copied on the phone, see its title and picture, then Play now / Next / Queue; it also shows what's playing and the next few songs. Step 5e added Back / Play-Pause / Skip and search (tablet songs and YouTube); volume stays on the tablet. |
| Phone access | Through a **QR code with a hidden secret**. The phone keeps it, so the page can be saved to the home screen. Making a new QR code (PIN) locks out every phone that had the old one. It runs while the app is open, on the tablet's Wi-Fi address. If the router gives the tablet a new address, staff scan again. |
| QR code | A **Phone link** button on the YouTube screen shows the QR code and the address. Any staff member can show it; a new code needs the PIN. |
| Libraries | `android-youtube-player` **core 13.1.0**; **Ktor server (CIO)** for the phone page, brought forward from phase 7; **ZXing core** for the QR code (approved 2026-12-20). YouTube searches use Android's built-in `HttpURLConnection` + `org.json`, like the song-info lookups. kotlinx.serialization isn't needed: the phone page's small JSON uses `org.json`. |
| Mix segments | The player can **start and stop part-way through a video** (`start`/`end` seconds), ready for the song list's mix segments in phase 6. |

### Mockups

**Now Playing while a YouTube song plays**
```
┌──────────────────────────────────────────────────┬─────────────────────────────┐
│ ┌──────┐ YOUTUBE  REQUEST                        │ ┌─────────────────────────┐ │
│ │ YT   │ MR BRIGHTSIDE                           │ │                         │ │
│ │thumb │ The Killers · YouTube                   │ │      YouTube video      │ │
│ └──────┘ 1:02 ━━━━━━●━━━━━━━━━━━━━━━━━━━ 3:47    │ │       ~350 × 200        │ │
│  ⏮  (⏯)  ⏭        [− This song 0 dB +] [EQ]  ○  │ └─────────────────────────┘ │
│                                       No limiter │ UP NEXT                     │
├──────────────────────────────────────────────────┤ 1 Africa · Toto '82     ✕   │
│ MIX  [Friday night ▾]  [Save]   Genres: All      │ 2 R Faith · G.Michael   ✕   │
│  50s 60s 70s 80s 90s 00s 10s 20s ?? │ VOLUME     │ 3 Kids · Kylie '00      ✕   │
│   (faders unchanged)                │            │ 4 September · EW&F      ✕   │
└──────────────────────────────────────────────────┴─────────────────────────────┘
```

**Another screen while a YouTube song plays** (the video can be dragged to any corner)
```
┌ Library ─────────────────────────────────────────────────────────────────────┐
│ ☐ Africa           Toto         Toto IV    1982  Rock         ⋮              │
│ ☐ Dancing Queen    ABBA         Arrival    1976  Disco        ⋮              │
│ ☐ Faith            George Michael  Faith   1987  Pop   ┌───────────────────┐ │
│ ☐ Kids             Kylie        Light Years 2000 Pop   │   YouTube video   │ │
│ ☐ September        EW&F         The Best   1978  Soul  │                   │ │
│                                                        └───────────────────┘ │
│                                                        Mr Brightside  [Back] │
└──────────────────────────────────────────────────────────────────────────────┘
```

**YouTube screen**
```
│ [🔍 mr brightside  /  or paste a link            ] [Search] [Paste link] [Phone link] │
│ RECENT REQUESTS (before searching; typing filters them)                         │
│ ┌thumb┐ Mr Brightside – The Killers (Official Video) 3:47 [Play now][Next][Queue] │
│ ┌thumb┐ Sweet Caroline – Neil Diamond                 3:21 [Play now][Next][Queue] │
│ After Search: 10 results in the same rows             Searches left today: ~92  │
```

**A pasted link that can't play in the app**
```
┌ Paste a YouTube link ───────────────────────────────────────┐
│ ┌thumb┐ Some Song – Some Artist                              │
│ This video can't play in other apps.  [Open in YouTube]      │
└──────────────────────────────────────────────────── [Close] ┘
```

**A queued video failing at its turn** (snackbar, then skip to the next song after about 5 s)
```
│ Couldn't play "Mr Brightside" (no internet)   [Open in YouTube]  │
```

**Phone link (YouTube screen)**
```
┌ Phone link ─────────────────────────────────────────────────┐
│ ┌──────────┐  Scan with a phone on the bar's Wi-Fi.          │
│ │ QR CODE  │  Then copy a link in the YouTube app on the      │
│ │          │  phone, open this page and paste it.             │
│ └──────────┘  http://192.168.1.23:8765                        │
│ [🔒 New code: lock out old phones]                  [Close]  │
└──────────────────────────────────────────────────────────────┘
```

**Phone page** (in the phone's browser)
```
┌──────────────────────────┐
│ ♫ Bar music              │
│ Now: Africa · Toto       │
│ [ paste YouTube link… ]  │
│ ┌──────┐ Mr Brightside   │
│ │thumb │ The Killers 3:47│
│ └──────┘                 │
│ [Play now] [Next] [Queue]│
│ Up next: Faith, Kids, …  │
└──────────────────────────┘
```

### How it's built

- **`youtube/`:**
  - `YouTubeLinks` (parse video links, including music.youtube.com, shorts, `t=`; unit-tested)
  - `YouTubeApi` (search.list `type=video&videoEmbeddable=true&maxResults=10` (since June 2026 its own allowance of 100 a day), then videos.list `contentDetails` = 1 unit for lengths; oEmbed for pasted links: 401 means it can't be embedded, 404 means not found)
  - `SearchAllowance` (counting by Pacific day; unit-tested)
  - `RecentRequests` (the last 30, in DataStore)
  - `Thumbnails` (download and memory cache, no Coil)
- **The player lives at the app level:** one `YouTubePlayerView`, created once and placed with `AndroidView` in the app's root, so it isn't rebuilt when screens change. Now Playing's Up Next slot and the floating corner report where they are, and the video is moved there. It uses IFrame options without YouTube's own controls, since the deck's buttons, progress bar and seek drive it.
- **Handing over:** a `YouTubeController` (app-wide) holds the video's state (loading, playing, position, ended, error). When a YouTube item reaches the front, `QueueController` stops ExoPlayer and tells it to load the video; when the video ends or fails, the queue moves on and ExoPlayer takes over again. When the next item is YouTube, ExoPlayer holds only the current song. ExoPlayer's audio focus is checked so nothing gets stuck paused. The notification shows the YouTube title, and its play/pause and skip control the video.
- **Volume on YouTube** = 100 × fader² × this-song trim, capped at 100.
- **Phone page:** `remote/PhoneServer` (Ktor CIO on port 8765, only while the app is open). Pages come from `assets/phone/`. The secret is a random code in DataStore; the QR link carries it once, then a cookie remembers it. It has `GET /api/now` and `POST /api/link` (which goes through the same link check and Play now / Next / Queue as the tablet).
- No database change is expected (recent requests and the secret go in DataStore).

## Phase 6 in detail (planned 2026-12-21)

Version **0.6.0**, **database 7 onwards (one version per step that changes it)**. **6e was postponed** on 2026-12-21 and **brought back on 2026-12-23**, once the bar owner's Google account was on the bar tablet (see "The owner's feedback of 2026-12-23 in detail", step 5). Built in steps, each tried on the virtual tablet before the next. Before testing, the newer song list (`Combined_Playlist.json`, 3,528 entries) replaced `playlist.json`, and each tablet re-imports it once after installing 0.6.0 (the list gains a column).

- **6a: Playlists you can open and change.** Open a playlist; remove, drag, play and add songs. "Keep out of Everything" with optional dates. Folders in `Music/Playlists/` become playlists.
- **6b: The song list as a playlist, and YouTube songs in playlists.** Entries that aren't tablet songs can be stored and played. The mix can pick them, with the off-screen rule and the search cap. **Built 2026-12-21** (database 8), without the search cap and the "Not found yet" rows: every entry in the owner's list has a video, so those come with 6c, together with the online year lookup for YouTube entries with no year (76 in the list; they play under No year until then). Also fixed: the notification's Next did nothing with a YouTube song next.
- **6c: VLC import** (.m3u, .m3u8, .xspf), tested with made-up files until the owner has real ones, **plus CSV and text files** (proposed 2026-12-21: Amazon Music only exports those; columns to be checked against the owner's file). Built in three parts: **(1) importing files: built 2026-12-21** (no database change), tried on the virtual tablet with the owner's CSV (the owner’s 382-song playlist: 12 on the tablet, 134 from the song list's videos, 221 to find, 15 repeats), the combiner's 3,528-song .m3u and the 80s compilation's own .m3u (all 351 found by file name); **(2) the search at a song's turn: built 2026-12-21** (no database change: the video found goes into every "find:" row of that song, "Not on YouTube" is `kind = "not_on_youtube"`). A song to find is looked for once it's playing or in the top 2 of Up Next: songs the mix picked use the finds (20 a day, 60 for 3 days after an import), songs staff asked for use the staff's searches. Found: it plays the video. Not found: "Not on YouTube" and skipped. Couldn't search (none left, no key, no internet): skipped and left out of the mix until Google's next day. ⋮ › Choose video… (1 search, the 10 results, "Use this") saves a video for that playlist only. Tried on the virtual tablet (5 real searches); **(3) years for YouTube entries: built 2026-12-21, changed from the planned online lookup**: the combiner (youtube-playlist-combiner, the owner's companion project) already looks years up more carefully (MusicBrainz with two releases agreeing, the album's first release, Deezer only as a last resort) and adds imported playlists' songs to the song list. A test of 16 well-known songs found Deezer's album dates right for only 3–5 (reissues), and MusicBrainz was mostly busy. So importing the song list now also fills in missing years in saved playlists (`PlaylistRules.fillYears`, no database change): the owner's CSV playlist went from 225 songs with no year to 14. Also: opened playlists sort by any heading (view only, `PlaylistSort`), and Reshuffle says when Up Next is all requests, and shuffles a playlist playing in order.
- **6d: YouTube playlist import** (Public and Unlisted, with the key), with the update check.
- **6e: Google sign-in** for the bar owner's Private playlists.

### What was decided

| Topic | Decision |
|---|---|
| Opening a playlist | Tap its row: the playlist **fills the Playlists screen** (← goes back), with Play, Shuffle and **+ Add songs**. Each row shows where it plays from: **Tablet**, **YouTube** or **Not found yet**. Rows have a **≡ drag handle** (the Up Next code) and a ⋮ menu: Play now, Play next, Add to queue, Remove from playlist. Ticking several songs gives Remove. |
| Add songs | A searchable list of tablet songs to tick. The Library's "Add to playlist" works as before. |
| Song list as a playlist | **"Song list"** is in Source like any playlist: faders, genres and no-repeat apply. A song plays the **tablet's copy if there is one, otherwise its YouTube video**. It's **read-only**: open, play and search it, but it changes only by re-importing the list, and it can't be renamed or deleted. **Mix segments** play just their part. The **3 whole-video mixes never come up at random**; they can be played from the opened list by hand. |
| YouTube songs in a mix | A random or playlist YouTube song that comes up **while MusicPlayer isn't on screen is skipped for a tablet song** and kept for later. Requests still wait, as in phase 5. |
| Where an entry plays from | Checked each time it comes up. **(1)** a tablet song: by its id, or by artist and title (`SongMatch`), so **a song copied onto the tablet later plays from the tablet**. **(2)** a known video: the song list's, the YouTube playlist's, or one found before. **(3)** a **YouTube search at its turn, at most 20 a day** (80 stay for staff and phones). The video found is saved to the entry, so each song is searched only once. Over the cap, it's skipped until tomorrow. **For 3 days after an import the cap is 60 a day** (40 left for staff and phones; decided 2026-12-21). |
| Decades of YouTube entries | From the song list when it has the song (the combiner looks the years up). A newer song list fills in playlist songs with no year when it's imported (changed 2026-12-21: no in-app online lookup for YouTube entries). Otherwise **No year**. |
| Keep out of Everything | ⋮ › **Keep out of Everything** (**owner PIN**), e.g. Christmas or football teams. Its songs only play when that playlist is the source, or when requested, **even if they're also in a normal playlist**. An optional **"Joins Everything from … to …"** date range (day and month, may cross New Year, e.g. 15 Dec–6 Jan). The row shows *KEPT OUT OF EVERYTHING* or *IN EVERYTHING UNTIL 6 JAN*. |
| Folder structure | **`Music/Playlists/`** holds playlist folders: **each folder inside it becomes a playlist by itself** (📁), named after the folder, with a note "New playlist from folder: Christmas (24 songs)". Subfolders inside a playlist folder count as part of it. Everything else in `Music/` is normal library music; SoulSync's music is suggested to go in `Music/Library/`. **The same layout on an SD card**: a folder with the same name on the tablet and the card is one playlist. A folder playlist **gains songs copied into the folder later** and loses songs deleted from it; songs can't be added to it by hand. Deleting it in the app (PIN) leaves the files, and the folder isn't made into a playlist again. Its songs are also in Everything unless it's kept out. Songs already on the tablet are put in playlists in the app, not copied twice. |
| VLC import | **Import VLC file** opens Android's file picker. It reads .m3u, .m3u8 (#EXTINF titles) and .xspf (location, title, creator), and matches by **path, then file name, then artist and title**. Unmatched entries keep their artist and title, and fall back to the song list's video, then a search at their turn. A summary follows: "118 on the tablet, 4 from your song list's videos, 2 to find on YouTube". |
| Playlist files (6c, decided 2026-12-21) | **One "Import playlist file" button** (replaces "Import VLC file") for .m3u, .m3u8, .xspf, .csv and .txt; the app works out the kind of file. VLC files may hold **YouTube links with start and stop times** (the owner's combiner makes these: `#EXTVLCOPT:start-time=` / `stop-time=`, `vlc:option` in XSPF, "Artist - Title (Year)" titles, XSPF `annotation` as the year). **A name already on the tablet asks each time**: *Replace* (songs, order and videos already found are updated; Keep out settings stay) or *Keep both* ("Friday Mix (2)"). |
| CSV and text files (6c, decided 2026-12-21) | The owner's file comes from **Tune My Music** (columns `Track name, Artist name, Album, Playlist name, Type, ISRC, Amazon - id`; this copy has no byte-order mark, an earlier one did, so read both). A file with several playlists shows **a list of its real playlists to pick one**; Amazon's own "Library Songs", "Library Albums" and "Library Artists" are **never offered**. **A song twice in the file is kept once**, at its first place. Matching **ignores version words** ((Live …), (… Remix), (… Remaster), (Single Version), (Radio Edit), [Explicit], (feat. …) and the like), so a normal copy on the tablet or in the song list plays. **.txt files** are read one song a line ("Artist - Title"); the playlist is named after the file. |
| Search at a song's turn (6c) | The search saves **the first of its 10 results whose artist and title match** (`TabletMatch`). If none match, the song is marked **"Not on YouTube"**, skipped and never searched again. **⋮ › Choose video…** in an opened playlist (1 search, the 10 results with Play / Choose) lets staff pick a video for any YouTube or not-found song; it's saved for that song in that playlist. |
| YouTube import | Paste a playlist link (the Import YouTube link button, the YouTube screen's search box, or Paste link). It **makes a tablet copy**: playlistItems.list (1 unit per 50 songs, from the 10,000 a day, **not** the 100 searches), plus videos.list for lengths and whether each video can play in other apps. Videos that can't are listed and left out. Songs on the tablet play the tablet's copy. Artist and title come from "Artist - Title" or the channel (`TabletMatch`). |
| Updates from YouTube | The tablet checks each imported YouTube playlist **about once a day while online**, comparing the list of videos. **"Update from YouTube (3 new, 1 removed)" appears only when it has really changed**. Tapping it adds the new songs at the end and removes the removed ones. Songs edited on the tablet stay as they are. |
| Private playlists | The **bar owner signs in with Google** on the tablet (Settings › YouTube account, PIN; Sign out there too). The sign-in is used **only to read playlists**. Public and Unlisted playlists don't need it. A Private link pasted without a sign-in says so and points to Settings. |
| Libraries | **`play-services-auth`** (Google's sign-in; approved 2026-12-21). Nothing else new: parsing uses `XmlPullParser` (built in) and plain text. |

### Mockups

**Playlists** (folder offer, kept-out playlists, update waiting)
```
┌ Playlists                 [+ New] [Merge] [Import VLC file] [Import YouTube link] [Send] ┐
│ ⓘ New playlist from folder: Christmas (24 songs)                                  [OK]   │
│──────────────────────────────────────────────────────────────────────────────────────────│
│ 📁 Christmas       24 songs · KEPT OUT · IN EVERYTHING 1 DEC–31 DEC      [▶] [🔀]  ⋮     │
│ ▶ City songs       18 songs · 6 from YouTube · KEPT OUT OF EVERYTHING     [▶] [🔀]  ⋮     │
│ Friday night       124 songs · 3 from YouTube                             [▶] [🔀]  ⋮     │
│ ▶ Owner's 90s      212 songs · from YouTube   [Update from YouTube: 3 new, 1 removed] ⋮  │
│ ★ Song list        3,528 songs · read-only                                [▶] [🔀]  ⋮     │
└──────────────────────────────────────────────────────────────────────────────────────────┘
```

**An opened playlist**
```
← Friday night   124 songs · 3 YouTube · 1 not found yet    [▶ Play] [🔀 Shuffle] [+ Add songs]
┌──────────────────────────────────────────────────────────────────────────────────┐
│ ≡ ☐  1 Africa           Toto            1982   Tablet          ⋮ │
│ ≡ ☐  2 Mr Brightside    The Killers     2004   ▶ YouTube       ⋮ │
│ ≡ ☐  3 Faith            George Michael  1987   Tablet          ⋮ │
│ ≡ ☐  4 Kids             Kylie           2000   Not found yet   ⋮ │
└──────────────────────────────────────────────────────────────────────────────────┘
  ⋮ : Play now · Play next · Add to queue · Remove from playlist
```

**Keep out of Everything** (PIN)
```
┌ Christmas ─────────────────────────────────────────── ✕ ┐
│ ☑ Keep out of Everything                                │
│   Its songs only play when Christmas is chosen,         │
│   or when someone requests them.                        │
│ ☑ Join Everything from [ 1 Dec ▾] to [31 Dec ▾]          │
│                                             [ Save ]    │
└─────────────────────────────────────────────────────────┘
```

**After an import**
```
┌ Imported "Friday night.m3u" ─────────────────────────── ✕ ┐
│ 118 songs on this tablet                                   │
│   4 from your song list's YouTube videos                   │
│   2 to find on YouTube when they come up (max 20 a day)    │
│ [Open playlist]                                  [Done]    │
└────────────────────────────────────────────────────────────┘
```

### How it's built

- **Database 7** (auto-migration, tried over 6 on the virtual tablet):
  - `playlists` gains `keptOut`, `joinFrom` and `joinTo` (month × 100 + day, may wrap), `folder` (relative path, for folder playlists), `youTubeListId`, and `youTubeChange` (the waiting "3 new, 1 removed", with the video ids last seen).
  - `playlist_songs` gains nullable `title`, `artist`, `videoId`, `startSec`, `endSec` and `path`, for entries that aren't tablet songs. `songId` stays: a tablet song's id, `yt:…` for a video, or `find:…` for one not found yet.
  - `song_list` gains `kind` (video / mix_segment / whole_video).
  - Folders whose playlist was deleted go in DataStore, so they aren't made again.
- `playlists/`: `M3uParser`, `XspfParser`, `PlaylistMatcher` (path → file name → artist and title) and `EntryResolver` (tablet → video → capped search), all unit-tested. `FolderPlaylists` (which `Music/Playlists/` folders make or update playlists, on any storage), unit-tested with `ScanPlan`-style lists. `YouTubePlaylists` (playlistItems.list and videos.list, and the change check).
- `QueueController.pool()` takes YouTube entries as well as tablet songs (today it keeps only songs with a file). Kept-out songs are taken out of Everything unless it's within their dates. When a YouTube entry would start while the app isn't on screen, it's put back and a tablet song plays instead.
- **6e sign-in:** Android's `AuthorizationClient` (play-services-auth) with the read-only YouTube scope. **One-time setup with the owner** in the same Google Cloud project as the key: an OAuth consent screen, set to *In production* so sign-ins don't run out weekly (to check during setup), and Android OAuth clients for the release key's and the debug key's fingerprints. The owner's Google account needs to be on the tablet, or added at sign-in. The token is never logged or shown.
- Tests: the parsers with real-world oddities (BOM, Windows paths, `file://` and %20, relative paths, #EXTINF without artist), matching, resolution order and the 20-a-day cap, folder offers, kept-out dates across New Year.

## Step 6d in detail: YouTube playlist import (planned and built 2026-12-21)

Builds on "Phase 6 in detail" above (tablet copy, Public and Unlisted only, the daily change check). Private playlists wait for 6e.

### What was decided

| Topic | Decision |
|---|---|
| Where | The **Import YouTube link** button on Playlists, and the **YouTube screen's search box** (a playlist link there imports instead of searching). **No PIN**, like importing a playlist file. The phone page doesn't import: a playlist link there says "Import playlists on the tablet". |
| A video inside a playlist | A link like `watch?v=…&list=…` on the YouTube screen asks **"This video is part of a playlist"**: *Play this video* or *Import the playlist*. On the phone page it just plays the video. |
| What's copied | Each video becomes a song: artist and title from the video title or channel (the `TabletMatch` rules, "– Topic" channels included), its length, and the year from the song list (by artist and title), else a year in the title like "(1984)". **A song on the tablet plays the tablet's copy**, as in every playlist, worked out each time. Otherwise the playlist's own video plays. |
| Left out | Private, deleted and blocked videos, and ones that **can't play in other apps** (YouTube's "embeddable"). The summary lists how many and why. |
| Long videos | Videos **over 15 minutes** (DJ mixes, full albums) are kept but **only play by hand**, like the song list's whole-video mixes. |
| Name | The YouTube playlist's title. **The same playlist imported again** offers to update it instead of making a copy. A different playlist with a name already on the tablet asks *Replace* or *Keep both*, as with files. |
| Can't import | Clear messages for: no YouTube key (points to Settings), a Private playlist ("make it Unlisted on YouTube, or wait for Google sign-in"), YouTube's own Mixes and radio (`RD…`), Liked videos and Watch later, no internet, and the day's allowance used up. |
| Daily check | About **once a day while online**, for each imported YouTube playlist, the tablet reads the list of videos (no searches used) and compares it with what it saw last time. Only a **real change** shows **"Update from YouTube: 3 new, 1 removed"** on the playlist's row and in the opened playlist. A playlist deleted or made Private on YouTube shows "No longer on YouTube"; the tablet's copy stays. |
| Updating | Tapping it (no PIN) **adds songs new on YouTube at the end** and **removes songs removed on YouTube**. **The tablet's order stays** (YouTube's reordering is ignored), and **tablet edits stay**: a song taken out on the tablet isn't put back, and songs added on the tablet stay. |
| A video gone later | When a video that was fine at import has since been deleted, made private or blocked, it's skipped that time (as in phase 5) and becomes **Not found yet**: the app looks for another upload of the same song at its next turn (1 search, within the daily finds), as for imported files. |
| Cost | Reading playlists uses the key's separate 10,000 units a day, **not the 100 searches**: about 1 unit per 50 songs to read the list, plus 1 per 50 for lengths and checks. A 200-song playlist costs about 9 units to import and 4 a day to check. |

### Mockups

**Import** (Playlists › Import YouTube link, or a playlist link in the YouTube screen's search box)
```
┌ Import a YouTube playlist ───────────────────────────────────── ✕ ┐
│ Playlist link  [ https://youtube.com/playlist?list=PL…          ] │
│ Public and Unlisted playlists. Songs already on this tablet play   │
│ from the tablet; the rest from YouTube.                            │
│                                        [Cancel]  [Import]          │
└────────────────────────────────────────────────────────────────────┘
```

**Summary**
```
┌ Imported "90s Anthems" ──────────────────────────────────────── ✕ ┐
│ 212 songs                                                          │
│   38 on this tablet                                                │
│   170 from YouTube                                                 │
│   4 long videos (over 15 minutes): they only play when chosen      │
│ Left out: 3 private or deleted, 1 that can't play in other apps    │
│ The tablet checks this playlist on YouTube once a day.             │
│                                   [Open playlist]  [Done]          │
└────────────────────────────────────────────────────────────────────┘
```

**A video inside a playlist** (YouTube screen)
```
┌ This video is part of a playlist ───────────────────────────── ✕ ┐
│ "Oasis - Wonderwall (Official Video)" is in the playlist          │
│ "90s Anthems".                                                    │
│                  [Import the playlist]  [Play this video]         │
└───────────────────────────────────────────────────────────────────┘
```

**Playlists, with a change waiting**
```
│ ▶ 90s Anthems   212 songs · 170 from YouTube · from YouTube  [⟳ Update from YouTube: 3 new, 1 removed] ⋮ │
│ ▶ Road trip     54 songs · from YouTube · No longer on YouTube                          [▶] [🔀] ⋮ │
```

**Opened playlist** (a note under the title)
```
← 90s Anthems   212 songs · 170 from YouTube                [▶ Play] [🔀 Shuffle] [+ Add songs]
  ▶ From YouTube, checked today.   [⟳ Update: 3 new, 1 removed]
```

### How it's built

- **Database 9:** `playlists` gains `youTubeListId`, `youTubeSeen` (the video ids seen at the last import, update or check), `youTubeNew` / `youTubeRemoved` (the change waiting, as video ids), `youTubeCheckedAt` and `youTubeGone`. Imported songs are ordinary `playlist_songs` rows (`yt:…`); long videos use `kind = "whole_video"`, so they're `byHandOnly` as in the song list.
- `youtube/YouTubeApi`: `playlists.list` (title, and whether it's readable), `playlistItems.list` in pages of 50, `videos.list` in batches of 50 (`contentDetails.duration`, `status.embeddable`, `status.privacyStatus`, `contentDetails.regionRestriction` against the tablet's country). Requests and errors as for search (`YouTubeText` messages).
- `playlists/YouTubePlaylists` (plain Kotlin, unit-tested): video → song (artist, title, year, long or not), what's left out and why, and the update rule: new = now − seen, removed = seen − now; apply = tablet copy + new at the end − removed, keeping the tablet's order and its own edits.
- A daily check in the app (like `UkNumberOnes`' weekly check): 60 s after start, then once a day while the app is open and online.
- A video that fails at its turn in an imported YouTube playlist is turned into a song to find (`find:…`, keeping its artist and title), so `SongFinder` looks for another copy.
- Tests: link forms (`playlist?list=`, `watch?v=…&list=`, music.youtube.com, `RD`/`LL`/`WL`), title → artist and title, long videos, left-out reasons, the update rule with tablet edits, and the change counts.

### As built (differences from the mockups)

- **A video inside a playlist** shows a banner above the video's row on the YouTube screen ("This video is part of a playlist" + *Import the playlist*), rather than a pop-up: the video's own Play now / Next / Queue are right below it. YouTube Mix links (`&list=RD…`, the usual kind when copying from YouTube) show no banner.
- **The opened playlist's note** has *Check now* (reads the playlist at once, a few units) when no change is waiting, or *Try again* when it's no longer on YouTube.
- **"Blocked in this country"** uses the country of the tablet's time zone (Europe/London → GB), since the bar tablet's language is US English.
- **The daily check** counts as removed only songs the tablet's copy still has, so a video left out at import, or taken out on the tablet, never shows as a change.
- **Song lengths** aren't saved for imported videos (the Time column shows "—" until it plays), as with the song list's videos.

## Step 6f in detail: importing playlists from the phone page (planned 2026-12-23)

Until now importing was tablet only (step 6d: "The phone page doesn't import"). The owner asked for it on the phone page too.

### What was decided (owner, 2026-12-23)

1. **YouTube playlist links and playlist files** can be imported from the phone: a link pasted in the box, or a file picked on the phone (.m3u, .m3u8, .xspf, Tune My Music .csv, .txt), with the same steps as the tablet (a file with several playlists asks which one).
2. **It goes in the Add a song card** (renamed *Add a song or a playlist*), not a new card.
3. **A name already on the tablet: the same as the tablet**: *Replace* or *Keep both*, no PIN; a YouTube playlist imported before gets *Update*.
4. **Afterwards the phone shows the summary only** (the tablet's wording) and *Done*: the playlist is saved, and staff play it from the tablet. The phone never changes the Source.
5. **A video inside a playlist** (`watch?v=…&list=…`) **is offered like on the tablet**: a banner, "This video is part of a playlist", with *Import the playlist*, above the video's own Play now / Next / Queue. YouTube Mix links (`list=RD…`) get no banner, as on the tablet.
6. **Searches: the same as the tablet**: songs to find from a phone import start the 3 days of up to 60 finds a day, and the summary says so.
7. **The tablet shows a short message** when a phone imports one: "A phone imported "Friday" (48 songs). It's in Playlists."

**Defaults (stated, not asked):** YouTube links need the tablet's YouTube key (the phone says so if there's none) and use no searches; the song list (any JSON) is refused with a pointer to the tablet's Fix song info › Import song info; files up to 5 MB (built as 20 MB); one import at a time; *Choose video…* and *Open playlist* stay on the tablet.

### Mockups (phone page)

```
┌ ADD A SONG OR A PLAYLIST ────────┐
│ [Search YouTube, or paste a link]│
│ [ Search YouTube ]  [ Clear ]    │
│ Type a song or an artist: tablet │
│ songs show straight away. A      │
│ YouTube playlist link imports    │
│ the playlist.                    │
│ ──────────────────────────────── │
│ [ Import a playlist file… ]      │
│ .m3u .xspf .csv .txt, from this  │
│ phone                            │
└──────────────────────────────────┘

 playlist link pasted:              a video inside a playlist:
│ That's a YouTube playlist.       │  │ ┌ This video is part of a      │
│ It goes on the tablet as a new   │  │ │ playlist. [Import playlist]  │
│ playlist (no searches used).     │  │ ▶ Wham! - Last Christmas       │
│ [ Import to the tablet ][Cancel] │  │ [Play now] [Next] [Queue]      │

 same name:                         afterwards:
│ "Friday" is already on the       │  │ ✓ Imported "Friday"            │
│ tablet. Replace its songs with   │  │ 48 songs                       │
│ this playlist's 48, or keep      │  │   12 on this tablet            │
│ both? Replacing keeps its name   │  │   36 from YouTube              │
│ and its Keep out of Everything   │  │ Left out: 2 private or deleted │
│ setting.                         │  │ Play it from the tablet's      │
│ [ Replace ] [ Keep both ]        │  │ Playlists screen or Source.    │
│ [ Cancel ]                       │  │ [ Done ]                       │
```

### How it's built

- **The import steps move out of `AppViewModel`** into one app-wide class (`playlists/Imports`), used by the tablet's dialogs and the phone: read → (pick a playlist) → (Replace / Keep both / Update) → save → summary. The tablet's dialogs keep their look.
- `PhoneServer`: `POST /api/import/link`, `POST /api/import/file` (the file's bytes and name, up to 5 MB) and `POST /api/import/answer` (the playlist picked, or Replace / Keep both / Update / Cancel), each answering with the next question or the summary; a waiting import is kept for 10 minutes under a token.
- Phone page: `<input type="file">` behind the button; the questions and the summary show in the card's result area, like a link check; everything from the file or YouTube added as text, never HTML.
- The tablet's message goes through the app's snackbar.

### As built (2026-12-23, differences from the above)

- **Files up to 20 MB**, the tablet's own limit, not 5 MB.
- **One import at a time: a second one waits** for the first to finish instead of being told to try again.
- **Summaries start with the number of songs** for playlist files too, on the tablet as well as the phone.
- On the phone, the import's question and summary show **under the button that started it**: a file's under *Import a playlist file…*, a link's in the box's result area, and a playlist found from a video link inside the banner.
- The phone page's file picker allows **any file**: iPhones grey out kinds they don't know, such as .xspf, and the tablet refuses what isn't a playlist.

## Phase 9 in detail (planned 2026-12-22 and 2026-12-23)

Phase 9 (the song list from GitHub) and the SoulSync import, planned together. Three rounds of questions done 2026-12-22 (CLAUDE.md, Decisions log, "Phase 9 planning, round 1/2/3"); the proposals, the mockups and the step order confirmed 2026-12-23 ("round 4"). Version **0.8.0**, database **11** onwards. **Next: build 9a.**

### The companion app, and what's already decided there

The playlist combiner (`~/youtube-playlist-combiner`) is now also a **companion web app** on the owner's home server (LXC 121, LAN only). Read its `CLAUDE.md` and its plan `~/.claude/plans/it-has-been-decided-linear-tide.md` first. As of 2026-12-22:
- **Built:** its phase 1 (MP3 tablet copies of song-list songs only, VBR V2 or 160 kbps, cover and tags kept) and phase 2 (the song list built in the app; each song has a stable `id`, and a rebuild keeps the order). **`tools/tablet_sync.py`** on the Mac downloads the copies and pushes them by cable into the tablet's `Music/Library/` (or the SD card's): resumable, never deletes.
- **Not built:** its phase 5 (publishing the song list to a **private GitHub repo**, one key per tablet) and phase 6 (the **inbox**: playlists from the tablet, through the same repo). Both are needed for 9c and 9d, and are built in the companion's own sessions against the contract below.

### Decided (owner, 2026-12-22)

1. **Music stays cable-only**, through `tablet_sync.py` (or the owner's Copy to Bar Tablet app). MusicPlayer only scans what arrives; it downloads no music and nothing at home is opened to the internet.
2. **The song list comes from GitHub by itself:** checked **once a day** (a minute after the app opens, if not checked for 20 hours, like the YouTube playlist check), plus **Check now**. A new version is **imported by itself**, as Import song info does now (found videos kept, years filled in saved playlists), with a note of when and what changed **in Fix song info and Settings** only. Import song info by hand stays as a fallback.
3. **The GitHub key reaches the tablet by cable from the Mac**: nothing is typed. The tablet **warns 30 days before it expires** (GitHub sends the date as the `github-authentication-token-expiration` header), then says it stopped working; the last list keeps working.
4. **Exact matching:** the companion writes each song's song-list `id` into its tablet copy; MusicPlayer matches on that first, then on artist and title as now.
5. **Everything becomes the song list.** The Source menu keeps the word **Everything**, but it now means: **the song list** (each song from its tablet copy, else its YouTube video) **plus every other tablet song** (e.g. the 80s compilation, the old tablet's music), **minus songs in kept-out playlists** (except between their dates), minus hidden songs. The read-only **Song list** playlist stays in Playlists. Whole-video mixes stay by-hand only; "Not on YouTube" songs are left out.
6. **With no internet, the mix picks only tablet songs**; YouTube requests already in Up Next wait.
7. **The inbox is part of phase 9.** **Every playlist is sent** to the companion, kept-out ones too. The companion **adds their songs to the song list** (looked up, downloaded by SoulSync, copied to the tablet); the tablet keeps kept-out songs out of Everything itself. Songs not found yet are still searched at their turn, as now. An opened playlist shows **"Sent to the song list 22 Dec · 30 of 40 songs now in it"**, worked out from the newest list.

### Confirmed 2026-12-23 (owner, round 4)

8. **"Every playlist"** means imported (file and YouTube), folder and hand-made playlists, not the Song list itself. **A playlist is sent again after it changes** (Replace, Update from YouTube, songs added or removed), **at most once a day**: at the daily check, so a run of edits is one send.
9. **Deleting a playlist on the tablet doesn't remove its songs** from the song list (the companion's rule: removed songs' copies stay).
10. **A note above Up Next while offline:** "⚠ No internet: tablet songs only" beside the Up Next heading, gone when YouTube works again.
11. **Step order 9a → 9b → 9c → 9d** (below). Before 9a goes on the bar tablet, the owner runs `tablet_sync.py` so the song list's songs have tablet copies; until then about 9 in 10 of the new Everything's songs would play from YouTube.

Stated as defaults on 2026-12-23, no objection from the owner:

- The **key file** is `Android/data/io.github.greeeny101.musicplayer/files/companion.json`, holding `{"repo": "owner/name", "branch": "main", "token": "…"}`. adb can write there (checked on the virtual tablet, Android 15, 2026-12-22); **still to check that the app can read a file adb created** (early in 9c). The app reads it at start, keeps the key in its own storage, and deletes the file. Settings › Song list shows "Connected", the last update and song count, the key's expiry, **Check now** and **Forget key** (PIN). The key: a GitHub fine-grained token for that one repo, Contents read and write (write for the inbox), one year.
- **Without the key** (or before it's set up), everything works as now, with the song list imported by hand.
- **Offline** means the last YouTube load or search failed with no connection; the mix tries YouTube again after 5 minutes.
- **An automatic song list update doesn't reshuffle Up Next**: new songs come up in later picks.
- **Details** (in the Fix song info note) lists the songs added and removed, and each year or genre changed (song, old → new).

### The contract with the companion (the companion documents its side in its `HANDOFF.md`)

This replaces the companion plan's earlier sketch (`inbox/<date>-<name>.json`, one file per import): one file per playlist, replaced on each send, so the companion always sees each playlist's latest songs.

- **Song list:** `song-list.json` at the top of the private repo, branch `main`. The current shape, plus top-level `version` (a number that goes up with each publish) and `generated_at`, and `id` on each song (as in the companion's phase 2). The tablet fetches it with `GET /repos/{repo}/contents/song-list.json` (raw), sending the last `ETag`, so an unchanged list costs a "304 Not Modified" and nothing more.
- **Song id in tablet copies:** an ID3v2 `TXXX` frame named **`MUSICPLAYER_SONG_ID`** holding the song's `id`. Android's media list doesn't give TXXX frames, so the app reads them itself (like `library/FileTags`): only for MP3s, once per file while its size and date stay the same, saved on the song (a database change).
- **Inbox:** the tablet writes `inbox/<tablet name>/<playlist id>.json` with the Contents API (one file per playlist, replaced on each send): the playlist's name, kind (file, YouTube, folder, hand-made), YouTube playlist id if any, whether it's kept out (and its dates), and per song the artist, title, year, video id and start/end if known, and the song-list `id` if it has one. The companion reads the folder, adds the songs, and leaves the files in place.

### Steps (order agreed 2026-12-23: each can be tried on the virtual tablet)

- **9a. Everything = the song list** (no companion needed): the new Everything, offline → tablet songs only with the note above Up Next, the Source menu's wording. Changes `QueueController`/`MixEngine`'s pool and `letYouTubeWait`; a saved session with Everything carries on as the new Everything.
- **9b. Exact matching by song id:** reading `TXXX:MUSICPLAYER_SONG_ID`, matching on it first (database 12). **Built 2026-12-24, see "As built: 9b" below.** Tested with made-up MP3s; the companion's real copies carry the frame, and reach the bar tablet with the next `tablet_sync.py` run.
- **9c. Song list from GitHub:** the key file, the daily check with ETag, the import and the note, the expiry warning, Check now and Forget key. **Built 2026-12-25, see "As built: 9c" below.**
- **9d. The inbox:** sending playlists, and the "Sent to the song list" line. Needs the companion's phase 6. **Built 2026-12-26, see "As built: 9d" below.**

### As built: 9b (2026-12-24, tried on the virtual tablet)

- **The id is one more way to recognise a song, tried before artist and title.** It's used wherever songs are compared: which copy a playlist's song plays, Everything (a second copy isn't added again), kept-out playlists, Removed for good, imported playlists, "Already on this tablet" for a YouTube video, and Number 1s.
- **Everything still has every other song on the tablet**, on a playlist or not, with an id or not (the user asked, 2026-12-24; checked by adding and removing one).
- **When there are two copies, the companion's plays** (the one with the id in its file) rather than, say, the 80s compilation's.
- **A copy tagged with other names than the list's** is now found, and gets the list's year, genre and cover.
- **A song the list has twice** (3 of 3,746) is still in it once, and keeps both ids, so a copy with either is found.
- **Remove for good goes by the id first, and by artist and title only when a song has no id** (the user's rule, 2026-12-24). So two songs the list tells apart stay apart even with the same names, while a copy with no id, or a YouTube search result, still goes by its names. A copy with no id in its file gets the list's id by its names when it's scanned, so the 80s compilation's copies go too. Songs removed before 9b learn their id when the song list is next imported.
- **Playlist songs don't store an id** (the plan had a column for it): it's looked up in the newest list each time, so it's never out of date. 9d can look it up the same way when it sends a playlist.
- **The song list has to be imported once more after the update**, since the saved one has no ids. Until then songs with a video in the list already match by id.
- **The first scan opens every MP3 once** (358 in 4 s on the virtual tablet), in the background; after that only new and changed files.

### As built: 9c (2026-12-25, tried on the virtual tablet with a stand-in for GitHub)

- **The key by cable works:** the app reads `companion.json`, saves the key and deletes the file. It looks when it starts and each time it comes back on screen, and then fetches the list straight away. The folder may be made by adb first; Android hands it to the app when the app starts. Tried with the companion's own `tools/tablet_key.py`.
- **The first fetch always imports**, even when the songs are the same as the ones there, since the tablet has no ETag yet. That's what brings the ids to the bar tablet.
- **After that, only a changed list is downloaded** (304 otherwise). The same version with another ETag counts as unchanged, as a new key may get its own.
- **A list imported by hand stays** until the companion publishes a newer one, or somebody taps **Check now**, which always brings GitHub's back.
- **Details compares the list before and after** as the tablet has it: songs added and removed, years and genres old → new. A song is the same one by its id, else by its names, so a corrected name or a new video isn't "added and removed". The note is the same for an import by hand.
- **Safety, since nobody is asked:** a list that can't be read, or with **less than half the songs** of the one on the tablet, isn't used, and the note says so.
- **Warnings show in Fix song info and Settings only**, as decided: 30 days before the key expires, once it's refused, or when GitHub hasn't got the list. No internet or a busy GitHub is tried again within the hour; anything else the next day.
- **An automatic update doesn't touch Up Next** (compared before and after).
- **When a later version of the app reads something new from the list** (as with genres and ids), raising `SongListUpdates.LIST_READER` makes every tablet fetch it again, so nobody has to import it by hand after an update.
- **Tried for real 2026-12-26:** the real key on the bar tablet, 0.8.6-beta. The first fetch and import took 14 s (2.5–3.6 s on the virtual tablet); 3,825 of its songs are in the list, about 115 more than by hand on 0.8.3, thanks to the ids.

### As built: 9d (2026-12-26, tried on the virtual tablet with a stand-in for GitHub)

- **When:** after the daily check, after **Check now** (which says "2 playlists sent"), and as soon as a key is put on. Each playlist that's new or has changed is one file, one commit, a second apart.
- **What counts as changed:** its name, kind, kept-out setting and dates, and its songs (names, video, part of a video, order). **Not** years, lengths or ids, which a new song list fills in by itself, or every playlist would be sent again after each list.
- **The file is `inbox/<tablet's name>/<playlist id>-<when it was made>.json`.** The time is there because the ids start at 1 again if the app's data is ever wiped, and another playlist's file mustn't be replaced.
- **The tablet's name is now saved** (Settings › This tablet; it was only pretend, under Transfers). A new name moves the playlists to a new folder: each old file is deleted, but only if it's still as the tablet sent it.
- **Left out:** the song list itself, playlists with no songs, long mixes (they aren't songs, and could come up at random from the list), and songs with no artist, video or id. Songs missing for now (the SD card is out) still count.
- **What was sent is remembered apart from the key** (DataStore "inbox"), so a forgotten key put back, or next year's new one, sends nothing twice.
- **When it goes wrong:** no internet or a busy GitHub is tried again within the hour, without fetching the list again. A key that may only read says so in Fix song info and Settings, and what to change on GitHub. One playlist GitHub won't take doesn't stop the others. A file that isn't as the tablet left it (an answer got lost) is looked up and replaced.
- **Opened playlists** say "↑ Sent to the song list today 09:53 · 2 of 3 songs now in it", counted from the newest list. Songs the list knows only by its id count too.
- **Fixed on the way (from 9c):** after a failed Check now, "the tablet tries again within the hour" was only true when the day's check was still due.
- **Checked:** the 14 test playlists (4,458 songs) read with the companion's own inbox code: none skipped. **Then for real, the same day:** the bar tablet's 4 playlists (about 640 songs) reached the private repository in 10 s, and a second Check now sent nothing. **Not seen yet:** the companion taking them in and building a list from them.

### Mockups (shown to the owner 2026-12-23)

```
NOW PLAYING › UP NEXT, while offline
  UP NEXT    ⚠ No internet: tablet songs only

LIBRARY › FIX SONG INFO
┌──────────────────────────────────────────────────────┐
│ ← Library   Fix song info          [Import song info] │
│ ⟳ Song list updated today 14:02 from GitHub:         │
│   +12 songs, 3 years and 5 genres changed. [Details] │
│   Checked 10 min ago.                    [Check now] │
└──────────────────────────────────────────────────────┘

SETTINGS › SONG LIST
  From GitHub: connected · updated today 14:02 (3,760 songs)
  Key expires 3 Dec 2027                  [Check now]  [Forget key 🔒]

PLAYLISTS › Party Night (opened)
┌──────────────────────────────────────────────────────┐
│ ↑ Sent to the song list 22 Dec · 30 of 40 songs      │
│   now in it                                          │
└──────────────────────────────────────────────────────┘

NOW PLAYING › SOURCE
  ● Everything   the song list, plus the tablet's other songs
  ○ 80s compilation   ○ Party Night   ○ Christmas (kept out)  …
```

## The owner's feedback of 2026-12-23 in detail (planned 2026-12-23)

The bar owner's four items after using 0.8.1 in the bar, a fifth from the user the same evening (mark kept-out playlists clearly), and **step 6e brought back**: the bar owner signed into Google on the bar tablet on 2026-12-23, which is what 6e was waiting for. Planned with the user in three rounds of questions with mockups the same evening. No new libraries beyond `play-services-auth` (approved 2026-12-21). Database **11** for Remove for good (or 12, if 9b's database change is built first).

### What was decided

| Topic | Decision |
|---|---|
| Tap a song in Up Next | On the **phone page and the tablet**, tapping a song in Up Next **opens its choices under it**, so a scroll or a knock never plays anything. **Phone:** two lines, *Play now · Next* above *Remove · Remove for good* (red). **Tablet:** tap the song's words (not ≡ or ✕): *Play now · Play next · Remove for good*. One row open at a time; it closes after a choice or a tap elsewhere. *Play now* plays the song, and the songs above it stay in Up Next (as Play now of a song already in Up Next works today, `playback/Requests`). The phone's ⤒ stays on each row. |
| Number one on a date | **Shows only that week's number one.** **Settings** (PIN, like all of Settings) gets a switch, **off at first**, "Also show the weeks either side", covering **the phone page and the tablet's Number 1s dialog**. The code for the weeks either side stays (`NumberOnes.around`); only what's shown changes. |
| Before the UK chart (14 Nov 1952) | **A best guess** instead of "The UK singles chart started on…". **20 July 1940 to 13 Nov 1952: that week's US number one** (Billboard's Best Sellers in Stores, from Wikipedia's "List of Billboard number-one singles of 19xx" pages), clearly labelled: "No UK chart yet (it began on 14 Nov 1952). Best guess, the US number one that week", tagged *US NUMBER ONE*. ~~**Before 20 July 1940: a song from that year** on the tablet or in the song list.~~ (**Nothing**, decided 2026-12-24.) Each plays from the tablet copy, the song list's video or one search, as now. No UK list exists before 1952 (only a fan-compiled sheet-music chart), so none is used. |
| Remove for good | A **"Removed for good" list kept on each tablet**. It's **never sent to the companion or to other tablets**: another tablet elsewhere may want to keep the song (the user, 2026-12-23). **Anyone can remove a song or put it back, no PIN**; **deleting its tablet copy still needs the PIN** (from the list). A song on it **never plays**: not in Everything, the mix or any playlist (Song list included), and **it stays out after song-list imports**. It's **matched by artist and title, ignoring version words** (`SongMatch`, as imports do), so every version and copy goes, including copies added later. **Switch to the song id once 9b brings it** (the user's note). |
| Where Remove for good is offered | The Library (tick bar and each row's ⋮), **the song playing on Now Playing** (it then skips to the next song), **the Up Next choices** (tablet and phone), **each song's ⋮ in an opened playlist** (the Song list too), and **the phone page's Playing now card**. |
| Requesting a removed song | **Asks first**: "Wooden Heart · Elvis Presley was removed for good on 23 Dec": *Cancel*, *Play once anyway* (it stays on the list) or *Put back*. The same on the phone page. Covers the Library, the YouTube screen (its tablet songs, and videos whose song is on the list), the phone page, Number 1s and an opened playlist's Play now. |
| How removed songs show | **They leave the Library's list.** A **"Removed for good (3)"** button opens the list: each song with its date, "tablet copy here" or "YouTube only", *Put back*, and *Delete copy 🔒*. **In opened playlists they stay in place, greyed with ⊘**, and never play. |
| All-songs EQ | The EQ dialog gets a **This song / All songs** switch. **The All-songs EQ shapes every tablet song, and a song's own EQ adds on top** (band by band, the sum kept within ±12 dB). **Changing All songs needs the owner PIN** (unlocked for 5 minutes, as elsewhere); This song stays open to anyone. The deck's **EQ button shows a dot while the All-songs EQ isn't flat**. YouTube songs get neither (they play through YouTube's own player). |
| Kept-out playlists | **A coloured ⊘ KEPT OUT tag beside the name**, like PLAYING, with its dates if it has some (*⊘ KEPT OUT · JOINS 1 DEC*); during its dates it reads *IN EVERYTHING UNTIL 31 DEC*. **The same tag on the opened playlist's heading and in Now Playing's Source dialog.** It leaves the grey line under the name, where it was often cut to "…". |
| 6e: Private YouTube playlists | **Built now**, no longer postponed. As planned in "Phase 6 in detail": the bar owner signs in on the tablet (**Settings › YouTube account**, PIN; Sign out there too), read-only, used only to read playlists. **The Google setup goes in the owner's Google Cloud project** (the one with the YouTube key). **Until it's done, or while nobody is signed in, everything works as now** (Public and Unlisted playlists with the key; a Private link says so). **Signed in, Import YouTube link also lists his own playlists** (Private, Public and Unlisted, plus his Liked videos; YouTube doesn't let apps read Watch later) to tap and import. **Tested on the virtual tablet with the user's own Google account** and a small Private playlist made for it. |
| Build order | **Small things first:** (1) Up Next tap choices, the Number 1s switch and the kept-out tags; (2) the All-songs EQ; (3) Remove for good; (4) the pre-1952 best guess; (5) 6e (the code can come before the Google setup; signing in is tried once it's done). **Changed 2026-12-24: 9c and 9d are built before 6e.** Each is tried on the virtual tablet, then goes on the bar tablet when the user says. |

**Defaults (stated, not asked):**
- Remove for good asks no question; a message with **Undo** (about 10 s) follows, on the tablet and the phone.
- **Hide from mix stays as it is**: a song kept out of the random mix but still fine to request.
- **Phase 7 doesn't copy songs on the list** from the old tablet.
- Before July 1940, a tablet copy from that year is chosen before a song-list song; with no song from that year, the nearest year that has one, labelled with its year. With the weeks-either-side switch on, up to 3 songs.
- The phone page's date box accepts dates from 1900 (today it starts at 14 Nov 1952).
- The US list is built in and never fetched again (it's history); Settings › About credits Wikipedia for it, as for the UK list.
- 6e: Settings shows "Signed in as <his name>" (never in README screenshots). If Google wants him to sign in again (e.g. after a password change), Settings and the playlist say "Sign in again", and the daily check skips his Private playlists until then. A Private link pasted on the phone page works through the tablet's sign-in.

### Mockups

**Up Next: tap a song** (phone, then tablet)
```
PHONE · Up next
 2  Faith · George Michael      ⤒
┌─────────────────────────────────┐
│ 3  Wooden Heart · Elvis Presley │
│ [▶ Play now]     [⤒ Next]       │
│ [✕ Remove]  [⊘ Remove for good] │
└─────────────────────────────────┘
 4  Vogue · Madonna              ⤒

TABLET
 3  Wooden Heart · Elvis · 1960  ≡ ✕
    [▶ Play now] [⤒ Play next]
    [⊘ Remove for good]
```

**Number one on a date** (switch off), **before the UK chart**, and the Settings switch
```
NUMBER ONE ON 1 FEBRUARY 1984           NUMBER ONE ON 3 MARCH 1948
Relax · Frankie Goes to Hollywood       No UK chart yet (it began on
Number one for 5 weeks                  14 Nov 1952). Best guess, the US
[Play now] [Next] [Queue]               number one that week:
                                          Now Is the Hour · Bing Crosby
SETTINGS (PIN)                            US NUMBER ONE · MARCH 1948
┌ Number one on a date ──────────┐        [Play now] [Next] [Queue]
│ Also show the weeks        [  ]│
│ either side                    │      NUMBER ONE ON 9 MAY 1936
│ Phone page and tablet          │      No chart that early. A song from 1936:
└────────────────────────────────┘        Pennies from Heaven · Bing Crosby
```

**Remove for good:** the list, an opened playlist, and a request
```
LIBRARY                    [Removed for good (3)]

LIBRARY › REMOVED FOR GOOD
 Wooden Heart · Elvis Presley
   23 Dec · tablet copy here      [Put back]  [Delete copy 🔒]
 Agadoo · Black Lace
   23 Dec · YouTube only          [Put back]

OPENED PLAYLIST
 12 Wooden Heart   Elvis Presley   1960   ⊘      (greyed, never plays)

┌ Removed for good ─────────────────┐
│ Wooden Heart · Elvis Presley was │
│ removed for good on 23 Dec.      │
│ [Cancel]       [Play once anyway]│
│                [Put back]        │
└──────────────────────────────────┘
```

**All-songs EQ**
```
┌ EQ  [This song | ● All songs 🔒] ─────────────── ✕ ┐
│ Every song from the tablet. A song's own EQ adds   │
│ on top.                                            │
│  +4  +3  +2   0   0   0  -1  -2  -1   0            │
│  ┃   ┃   ┃   ┃   ┃   ┃   ┃   ┃   ┃   ┃             │
│  31  62 125 250 500  1k  2k  4k  8k 16k            │
│ Quick [Flat] [More bass] [Less bass] [Less harsh]… │
│                                         [Close]    │
└────────────────────────────────────────────────────┘
Deck: [EQ •]   (dot: the All-songs EQ isn't flat)
```

**Kept-out playlists**
```
PLAYLISTS
📁 Christmas  [⊘ KEPT OUT · JOINS 1 DEC]           [▶] [🔀] ⋮
   24 songs · from a folder
♪ City songs  [⊘ KEPT OUT]                         [▶] [🔀] ⋮
   18 songs · 6 from YouTube
♪ Friday night                                     [▶] [🔀] ⋮
   124 songs · 3 from YouTube

On 15 Dec:  📁 Christmas  [IN EVERYTHING UNTIL 31 DEC]
Opened:     ← City songs  [⊘ KEPT OUT]
Source:     ☐ City songs  [⊘ KEPT OUT]
```

**6e: importing when signed in**
```
┌ Import a YouTube playlist ──────────────── ✕ ┐
│ Link [ https://youtube.com/playlist?list=… ] │
│ ── Or one of the owner's ──                  │
│  🔒 Friday faves          82 videos          │
│  🔒 Xmas party            45 videos          │
│  ♡  Liked videos         310 videos          │
│  🌐 Bar classics         120 videos          │
│                       [Cancel]  [Import]     │
└──────────────────────────────────────────────┘
🔒 Private   🌐 Public or Unlisted
```

### How it's built

1. **Up Next tap choices, the Number 1s switch, kept-out tags** (no database change).
   - Tablet: `UpNextRow` becomes clickable (not the ≡ handle or ✕), with an open-row key in `UpNextPanel`. *Play now* goes through `Requests` (Play now of a song already in Up Next), *Play next* through `moveInUpNext(key, 0)`. *Remove for good* waits for step 3.
   - Phone page: tapping a row opens its choices; a new `/api/upnext` (key and action: play now, remove, remove for good) beside `/api/move`; everything added as text, as now.
   - `SettingsStore` gets the number-ones switch; `NumberOnesDialog` and `PhoneRequests.numberOnes` show one entry or three; the hints change ("The UK number one that week").
   - A kept-out tag helper (the text from today's `keptOutText`, plus whether it's within its dates) used by `PlaylistRow`, the `PlaylistDetail` heading and the Source dialog's rows; `playlistSubtitle` drops it.
2. **All-songs EQ** (no database change): `SettingsStore` saves 10 values; `SoundControl.globalEq` (volatile, read by the audio thread); `SoundChain` gives the EQ global + song per band (`Equalizer.setBands` already holds ±12 dB). `AppViewModel` keeps which side the dialog shows; editing All songs goes through `requirePin`; quick presets apply to the side shown; *Remember for this song* saves only the song's own EQ, as now. Tests: the two EQs add up and are held at ±12.
3. **Remove for good** (database 11, or 12 after 9b): a `removed_songs` table (the `SongMatch` key, artist, title, date; a song-id column added with 9b), and a repository with a flow of keys. Used by: `Everything` and `QueueController.pool()` (left out); Up Next (removed songs dropped at once; the playing one skips); `PlaylistEntries` (greyed ⊘, never playable); the Library (left out, plus the list screen); requests on the tablet and the phone (asks first; the phone's `/api/add`, `/api/song`, `/api/numberone` answer "removed" and the page asks, then sends again with "once anyway"); `NumberOneSongs`. Nothing in `ScanPlan`: the list is keyed by artist and title, not by file. Phase 7's copy skips listed songs. Tests: versions match, Everything leaves them out, playlist entries are marked.
4. **Before 1952** (no database change): `assets/charts/us_number_ones.txt` in the UK list's tab-separated form (20 July 1940 to 13 Nov 1952, made once on the Mac from Wikipedia's year pages and checked against a few known weeks); `NumberOnes` picks the US list before `FIRST_CHART`; before 20 July 1940, `NumberOneSongs` picks a song from that year (tablet copy first, then the song list, else the nearest year). `Status.BEFORE_CHARTS` goes; the phone page's date box starts at 1900. Tests: the US lookup, the year pick.
5. **6e** (no database change): `play-services-auth` (latest at build time); a `youtube/GoogleAccount` class around `AuthorizationClient` with the read-only YouTube scope. The token stays in memory only, is asked for silently before each use, and is never logged or shown. `YouTubeApi` sends it with playlist reads when signed in, plus `playlists.list` (mine) and the Liked videos playlist from `channels.list` (mine), all from the 10,000 units, never searches. Settings › YouTube account (PIN): Sign in, Sign out, "Signed in as…", and "Google sign-in isn't set up for this app yet" when Google answers that no Android client matches (the fallback). The import dialog lists his playlists when signed in. The daily check reads Private playlists with a silent token.
   - **One-time setup in the owner's Google Cloud project** (with the owner or his login; about 15 minutes, steps given at the time): the OAuth consent screen (app name MusicPlayer, read-only YouTube scope), **published** so sign-ins don't run out every 7 days (Google then shows "unverified app" once, and he taps Continue; check this during setup); Android OAuth clients for `io.github.greeeny101.musicplayer` with **the release key's SHA-1** (read from the APK with `apksigner verify --print-certs`, no password needed) and **the debug key's** (for the virtual tablet). The user signs into the virtual tablet with their own Google account (Claude never sees the password) and makes a 3–4 song Private playlist to test with.

### As built: step 1 (2026-12-24, tried on the virtual tablet)

- **Remove for good isn't in the choices yet**: it comes with step 3. Until then the tablet shows *Play now · Play next*, the phone *Play now · Next* above *Remove*.
- **The first song in Up Next has no Play next / Next** (it's next already), as the phone's ⤒ already worked.
- **In the Source dialog the kept-out tag sits under the playlist's name**: beside it, the narrow dialog cut "Combined Playlist" to "Co…".
- The phone page redraws Up Next only when it changed, so a choice isn't swapped under the finger by the 5-second refresh, and the "more below" fade is off while a song's choices are open (it dimmed the Remove button).
- The Settings switch is its own panel, *Number one on a date*, in the right-hand column.

### As built: step 2 (2026-12-24, tried on the virtual tablet)

- **The This song / All songs switch sits in the dialog's title row**, so the dialog is no taller. It has no tick (the tick's room cut the labels short); the filled half shows the side. *All songs* shows a 🔒 until the PIN is in, and a dot while it isn't flat.
- **The dialog always opens on This song.** Tapping *All songs* asks for the PIN (cancel stays on This song); when the 5 minutes run out, or on Lock, it goes back to This song.
- **This song says when the All songs EQ is on** ("The All songs EQ is on as well: this song's EQ adds to it"); its faders still show only the song's own EQ.
- **Changes are heard as the fader moves and saved straight away**; *Flat* removes the setting. After a restart the saved All-songs EQ is back before the first song plays (the `SoundProcessor` log lists it for each song).

### As built: step 3 (2026-12-24, tried on the virtual tablet and the phone page)

- **On Now Playing it's in a ⋮ menu at the deck's top right**, and on the phone's Playing now card behind a ⋮ too: two taps, so a knock doesn't remove a song. The menu keeps the song it was opened for, in case the next one starts.
- **The Library's button has its own line** under the tabs, shown only when the list isn't empty (the row above is full at the tablet's text size). The list is a screen of its own (`Screen.REMOVED`, back to the Library).
- **Undo puts everything back**: the song's place in Up Next, or the top of Up Next if it was playing. The tablet's message about a phone's removal has Undo as well.
- **Removing drops only that song from Up Next**, so a *Play once anyway* request stays when another song is removed. Previous doesn't bring a removed song back.
- **Put back in the question also carries on** with what was asked ("Put back. Beat It will play next").
- **On the tablet the question comes before "Already on this tablet"**, once for the video and the tablet's copy together; **on the phone it comes after** (the page asks which copy first, then the tablet says the song was removed). For Number 1s it comes before a search is spent.
- **Several ticked songs, some removed:** the removed ones are left out and the message says how many. All removed: it asks.
- **The YouTube screen and the phone still list removed songs**, marked "removed for good", so staff see why it asks. Add songs and Fix song info leave them out.
- **Matching:** by the song's id, or by artist and title (`SongMatch` keys, version words ignored). A video's title and channel are read with `TabletMatch`'s guesses. Songs with no artist match by id only.
- ⋮ in the Library and in opened playlists now puts the search box's keyboard away first: the menu grew by a line, and its last line was hidden after a search.

### As built: step 4 (2026-12-24, tried on the virtual tablet and the phone page)

- **The US list** (`assets/charts/us_number_ones.txt`, 145 number ones) has every week from July 1940 with no gaps. Wikipedia's pages give the **magazine's date**, 8–9 days after the sales week it reported, so the list has each date a week earlier: that's what makes the first one "20 July 1940" (the magazine of 27 July). As with the UK list, a date can be a day or two out.
- **3 March 1948 is "Mañana" by Peggy Lee**, not "Now Is the Hour" as in the mockup: that one topped the radio chart, never Best Sellers in Stores.
- **Tied weeks** (3 of them) stay with the song already at the top. **Backing bands are left out of the names** ("Bing Crosby", not "Bing Crosby with John Scott Trotter and His Orchestra"), but well-known singers with a band are kept ("Les Brown and His Orchestra with Doris Day").
- **Before 20 July 1940 nothing is offered** (the user, 2026-12-24), only "There were no charts that early. The first number one here is from 20 Jul 1940, in the US." The planned "song from that year" was built and tried, then taken out before the commit: the owner's song list has nothing before 1956, so every such date gave Elvis Presley, 1956.
- The words are the same on the tablet and the phone (`NumberOneSongs.Lookup.text`).

### As built: the song list isn't a playlist any more (2026-12-25, tried on the virtual tablet)

The owner's feedback of 2026-12-24: with "Song list" as the source, kept-out playlists were ignored, so a Christmas song could play in July.

- **It's gone from** the Source pop-up, the Playlists page, Merge and Send. It only feeds Everything. Staff find its songs in the Library.
- **A tablet whose source was the song list moves to Everything** the first time the updated app opens; ticked together with other playlists, those stay. The song playing and the requests stay, the random songs in Up Next are picked again. Tried by updating from the version before with "Song list" as the source and a 3,526-song playlist kept out: nothing from that playlist was left in Up Next.
- **Choose video… in another playlist also fixes the song in the list**, when the list has no video for it or plays the one just replaced. A song the list has another video for is left alone. Tried with one real search.
- **The import message** says the songs are "now part of Everything" instead of "it's in Playlists".
- **With no playlists at all** (more likely now), the Playlists page says so, and the Source pop-up shows only Everything.
- **Not reachable any more:** the list's 3 whole-video mixes (they only ever played by hand), except by pasting their YouTube links.

## Phase 7 in detail: Upload songs (planned and built 2026-12-26)

The job: get songs from staff phones and the old tablet onto the bar tablet. Songs used to go over by Bluetooth, which took weeks. **Staff mustn't spend an hour uploading when only a few of the files are used**, so the page checks first and sends only what's missing.

This replaces the original plan (tablet to tablet, found by themselves, with a pairing code), whose only purpose was the same job.

### What was decided (the user, 2026-12-26)

| Topic | Decision |
|---|---|
| How | **An "Upload songs" card on the phone page**, over the staff Wi-Fi, used by phones and by the old tablet's own Chrome. MusicPlayer on the old tablet only if that isn't enough (thousands of songs in the background). |
| Check first | The page sends the list of songs; the tablet answers with the ones it needs. Staff see "258 already on the tablet, 42 to send" before anything is copied. |
| Pick a folder | Makes a playlist with the folder's name, which can be changed before sending. |
| Pick songs | Songs go in the Library. *Put them in a playlist too?* offers **No, just the Library** (ticked to start with), **A new playlist**, or **One already on the tablet**. Confirmed by the user the same day. |
| Choosing songs | **Every song has a tick**; unticked ones aren't sent and don't go in the playlist. The songs already on the tablet have ticks too. |
| Same song | The companion's synced copy wins, and the playlist uses it, also when it arrives later. A length more than about 10 s different is a different version: sent and kept. If the page can't tell, the song is sent. |
| Playlist already there | *Add the 20 new songs* (main button), *Replace its songs*, *Keep both*, *Cancel*. |
| Stopping | What was sent stays, and the playlist works. Picking the same folder again sends the rest. |
| Nearly full | Offers to send as many as fit. |
| PIN | None, like playlist imports from the phone. |
| Send / receive | **Dropped**, with *Send to another tablet* in the ⋮ menu. *Upload songs* takes the button's place and shows the phone page's QR code. |

**Defaults (stated, not asked):** songs in folders inside the picked folder are included; pictures and other files are left out; one upload at a time, and a second phone is told to wait; the tablet shows "A phone is sending "Friday Disco": 42 new songs"; the phone never changes the Source.

### Mockups

Ten numbered screens on a private page (link in docs/handoff-next.md): 1 the card, 2 a folder picked, 2b songs picked, 3 choose which songs, 4 sending, 5 finished, 6 stopped halfway, 7 playlist already there, 8 nearly full, 9 the bar tablet.

### Tried first (2026-12-26, an Android phone with Chrome 159, a throwaway page)

- Picking a folder works (18 songs, the start of each read in 0.7 s). iPhones can from iOS 18.4, by WebKit's notes; not tried.
- **Opening another app stops sending after 5–8 s.** Sent one song at a time, it carried on by itself on coming back, repeating only the song it was on. One long upload failed. So songs go **one at a time**, and the page says to keep it on the screen, and to start VLC first if they want music.
- Plain http pages can't keep the screen on, so a phone going to sleep pauses it too.

### How it's built

- **Reading songs on the phone:** the page's JavaScript reads artist, title, the companion's song id and the length from each file (MP3, FLAC, M4A, Ogg), without sending the file. The length may need the browser to open the file, which is slower, so only for songs whose name matches one on the tablet. Files with no names inside use "Artist - Title" from the file name, as the library scan does.
- **Matching** (plain Kotlin, unit-tested): `Everything.keys` plus the length.
- **Phone page addresses:** `/api/upload/check` (the list in; what's needed, free space and a token out), `/api/upload/song` (one file, streamed to storage, not held in memory), `/api/upload/finish`. All with the phone's code, as now. The check's size limit has to be larger than today's 4 KB.
- **Saving:** through MediaStore into `Music/MusicPlayer/Uploads/`, **not** `Music/Playlists/`, which would make a folder playlist by itself. A file shows up only once it has fully arrived. The app owns these files, so it can delete them without Android asking.
- **The playlist** is an ordinary saved one, with every ticked song in the folder's order. A song still to come needs a mark of its own: as things are, a playlist song that isn't on the tablet counts as "Not found yet" and would use a YouTube search. That's a database change (13, or the next free one).
- **Coming back to an unfinished upload:** the tablet remembers which songs were ticked and which have arrived.
- **Goes:** `ui/transfer/`, `prototype/FakeData` and the "Test version" note, the last pretend part of the app.

### Order and testing

1. Reading and matching, with no copying: try it with a real folder on a phone.
2. Copying, the playlist, stopping and carrying on.
3. The tablet's side, and removing Send / receive.

On the virtual tablet through `adb forward`, with a desktop browser; then on the bar tablet from a phone and the old tablet. **Using the synced copy when it arrives later** follows 9d and stands on its own.

### As built (2026-12-26, tried on the virtual tablet with Chrome on the Mac at phone size)

All ten mockup screens are there. What differs from the plan above, or was settled while building:

- **Keep it out of Everything** (the user, the same day): a tick under the playlist's name, for a **new** playlist only, no PIN. A playlist already on the tablet keeps its own setting, because changing that needs the owner PIN there; the page says so when the two differ. The page also says how many songs already on the tablet would leave Everything with it. Dates are still set on the tablet.
- **Number one on a date sits above Upload songs** on the phone page (the user: it will be used more).
- **Every length is read at the start** from the file itself (`assets/phone/tags.js`), so there's one round of questions, not two. The browser is only asked to open the few files that don't say.
- **No database change.** A song still to come is a playlist row whose `songId` is `upload:<size>:<path on the phone>`. It's only counted, never played or searched for. The same mark is how a folder picked again is recognised, days later and after a restart, so nothing else has to be remembered.
- **Files keep their folders:** `Music/MusicPlayer/Uploads/<picked folder>/<folders inside it>/`. A folder called "80s Hits" tells the scan a song's decade, and two discs can both have a "Track 01.mp3".
- **The very same file** (name, size, and a title that agrees) counts as already here, which is how untagged files are recognised the second time.
- **1 GB is kept free** on the tablet.
- **Arrivals join the library and the playlist every 15 seconds**, not one by one, as each time both are worked out again. Scans are held back meanwhile.
- **A phone that goes quiet for 2 minutes loses its turn**; its playlist keeps waiting, and it can carry on later. If MusicPlayer is closed meanwhile, the page checks its songs again by itself and carries on. Songs that had arrived just before it closed join their playlist at the next start.
- **On the tablet:** the playlist's row shows "8 songs · 5 still arriving from a phone" with a bar. After a stop, the opened playlist says how many weren't sent, with *Leave them out*.
- A song **removed for good** starts without a tick, tagged with the date.
- Files the tablet can't play (.wma and similar) are left out and named; a damaged one is refused at the end of its copy, with a reason.

**Tried:** MP3 (every tag version), FLAC, M4A, Ogg, Opus, WAV and AAC; accents; folders inside folders; another version, untagged, twice in the folder, removed for good; Add, Replace and Keep both; stop, reload and carry on; the connection lost mid-song; MusicPlayer closed mid-upload, with the phone waiting and with it gone; a second phone; too little room at the start and partway.

**Not tried:** a real phone, an iPhone, the old tablet's Chrome, a folder of hundreds of songs, and the bar's Wi-Fi speed. Uploads go to the tablet's own storage, not an SD card.

## Phase 8 in detail: updates over the internet (planned 2026-12-27, not built)

**Deadline: proved on the bar tablet by 31 December 2026**, the last day with the cable for months. Version **0.9.0**, no database change.

### What was decided (the user, 2026-12-27)

| Question | Decision |
|---|---|
| Google's developer verification (from January 2027 it can refuse installs and updates of unregistered apps) | **A full Android Developer Console account** (25 US dollars, photo ID, proof of address). Nothing to do on any tablet |
| When a new version goes on | **By itself, only between 2:00 and 12:00** (the tablet's clock), once the music has been stopped for 30 minutes. **Update now** in Settings works at any time |
| The window keeps being missed | **After 2 days**, an *Update ready* sign in the top bar, which staff can tap at any time |
| Where versions come from | **Releases on the public MusicPlayer page** (`greeeny101/music-player`); no key needed |
| Reporting back | **Yes, to the private repository:** version, how the last update went, crash details |
| Publishing | **One command, only after the user's OK**, with GitHub's `gh` tool (the user signs in once) |
| Trying it | At the user's home, on their Wi-Fi, with the cable in |

Claude's defaults, not asked: it also waits until nobody has touched the screen for 5 minutes, so opening the app in the morning to play isn't interrupted. No PIN for *Update now*. A new version is looked for a minute after start, then every 6 hours, and is downloaded straight away. The first version leaves 6e out.

### Mockups

```
SETTINGS › ABOUT
  MusicPlayer 0.9.0-beta
  0.9.1-beta is ready. It goes on by itself between 2:00 and
  12:00, when the music has been stopped for 30 minutes.
                                  [Check now]  [Update now]

TOP BAR, only after 2 missed days
  Now Playing  Library  …     [Update ready]   Wi-Fi  Battery  ⚙

UPDATE NOW, or the sign tapped
┌────────────────────────────────────────────────┐
│ A new version is ready                       ✕ │
│ 0.9.1-beta                                     │
│  • The padlock only shows while unlocked       │
│ The music stops for about a minute.            │
│ Playlists and settings are kept.               │
│                      [Later]   [Update now]    │
└────────────────────────────────────────────────┘

MUSICPLAYER CAN'T START (after 2 failed starts)
┌────────────────────────────────────────────────┐
│ MusicPlayer couldn't start                     │
│ Looking for a repaired version…                │
│ Your music and playlists are safe.             │
│                [Try again]   [Look again]      │
└────────────────────────────────────────────────┘
```

### How it works

1. **Which version is newest:** each release holds the APK and a small `update.json` (`versionCode`, `versionName`, the APK's name, size and SHA-256, and what's new in plain words). The tablet reads `https://github.com/greeeny101/music-player/releases/latest/download/update.json`: no key, no GitHub API. A release marked *pre-release* isn't "latest", so it can be tried on the virtual tablet without reaching the bar.
2. **Before installing:** the size and SHA-256 must match, the app id must be ours, the version code higher, and the signing certificate the same as the installed app's. Otherwise the file is deleted and the problem reported. Android checks the signature again itself.
3. **Installing:** save the session, copy the database aside (`files/before-update/`, the last one only), then `PackageInstaller` with `USER_ACTION_NOT_REQUIRED`. If Android wants a tap after all (status -1), show its question for *Update now*; by itself, try again the next day and show the *Update ready* sign.
4. **Afterwards:** a `MY_PACKAGE_REPLACED` receiver reopens the app, paused, if it was on screen before. That needs "appear on top" allowed; without it a notification says *Updated: tap to open MusicPlayer*.
5. **If a version can't start:** `MusicPlayerApplication` counts starts that crash before 20 s have passed. After 2 in a row it opens a plain screen **before** the database, player or anything else is touched. That screen only looks for a newer version and installs it, at any hour. It must stay tiny, with no Compose, Room or DataStore.
6. **Going back** is the older code published under a higher version number. Android never installs a lower one over a higher one without wiping the data. **Rule from now on: database changes only add**, and code that goes back keeps the newer database version and its columns, taking out only the feature. The copy from step 3 is a last resort.
7. **Reports:** `reports/<tablet name>.json` in the private repository, replaced each time, sent with the daily check, after an update and at the first start after a crash: version, when, the update's result, and the last crash's stack trace (cut to 20 KB, without the message, since messages can hold names or addresses). It needs the tablet's GitHub key; updates don't.

### Publishing (`tools/release.sh`, on the Mac)

Checks: a clean commit, tests passing, a version code above the last release's, and `apksigner` showing `CN=MusicPlayer, O=greeeny101`. Then it shows what would go out and stops. Only with the user's OK does it tag the commit, push the tag and create the release with `gh`. Every release keeps its tag, APK and `mapping.txt` (needed to read crash reports; kept on the Mac).

### Order

| By | What | Who |
|---|---|---|
| 27–28 Dec | **Open the Android Developer Console account** and pay (Google reviews it, and gives no time) | The user |
| 28 Dec | Build the updater, the rescue screen and the reports; tests; try it all on the virtual tablet, with pre-releases or a stand-in server | Claude |
| 28–29 Dec | Register `io.github.greeeny101.musicplayer`: the release key's SHA-256, then an APK signed with that key holding Google's snippet | Claude prepares, the user uploads |
| 29 Dec | `gh` installed and signed in; `tools/release.sh`. 0.9.0 (code 28) on the bar tablet **by cable**, with both permissions allowed. Tablet on the user's Wi-Fi | Both |
| 29 Dec | 0.9.1 (code 29) over the internet with *Update now* | Both |
| 30 Dec, morning | 0.9.2 (code 30), **going back** to 0.9.0's code, left to go on **by itself** in the window | Both |
| 30–31 Dec | The good version again. Check the bar's Wi-Fi is saved, the report arrived, and Settings shows the right version | Both |

**If Google hasn't accepted the registration by 30 December, midday:** switch on *Developer options › Allow apps from unverified developers* on the bar tablet then. It needs a restart and 24 hours, then choose *indefinitely*. Android may then ask for an *Install anyway* tap at each update, which is better than none going on. It's harmless if the registration comes through later; turn it off then.

### To try

- **Virtual tablet:** window edges (1:59, 2:00, 12:00) and a changed clock; music playing; a touch 4 minutes ago; Wi-Fi lost halfway; a damaged file; another key; a lower version; "install unknown apps" off; "appear on top" off; two updates within a minute; a version made to crash at start, then rescued; the newest version going back with a newer database. Playlists, Up Next, PIN, YouTube key and GitHub key must all survive.
- **Only the bar tablet can show:** Play Protect with our key, its own Android's behaviour, and how long it takes there.

### What stays risky

- Google's verification hasn't been seen refusing or passing anything here; the registration is the best protection there is.
- A version that starts but works badly isn't caught by the rescue screen: it's put right by publishing the older code.
- The bar tablet has to be on Wi-Fi. The trial is on the user's own, so check it connects to the bar's by itself once it's back there.

### As built (2026-12-27, in the worktree `~/MusicPlayer-updates`, branch `updates`; differences from the above)

- **`update/`:** `UpdateRules` (plain Kotlin: the window, the sign, Settings' words), `UpdateStore` (one small file, so the rescue screen can read it), `Updater` (fetch, check, install; blocking), `Updates` (the minute-by-minute loop and the screens' status), `UpdateReceiver` (Android's answers, reopening), `StartGuard` and `CrashText` (crashes at the start), `RescueActivity` (a process of its own, `:rescue`), `DataCopy`. Reports: `companion/TabletReport`. Screens: `ui/settings/UpdateSection`.
- **The rescue screen comes after 2 crashes within 90 s of starting** (planned: 20 s), because the first daily checks begin 60 s in. It shows the error's name and place in small print, and sends the report too, if one was ever sent before.
- **No notification when the app can't reopen itself:** Android 13+ wants another permission for that. Settings › About says which of Android's two permissions is missing, with *Allow…*.
- **While the padlock shows too, the sign only says *Update*:** there's no room for more at the bar tablet's text size.
- **After a failed check it looks again in 30 minutes**, not 6 hours. An update by itself that didn't go on is tried again after 20 hours.
- **Nothing is installed by itself while a phone is sending songs or the song list is being updated.** Anything that changes what's playing or Up Next counts as somebody using the app.
- **Trying it:** `-PtestVersion=<code> -PtestUpdatePage=http://127.0.0.1:9010` with a small server on the Mac (`update.json` and the APKs at the paths GitHub uses) and `adb reverse`. The virtual tablet's clock can't be set, but `adb shell cmd alarm set-timezone <zone>` moves the window. Put it back afterwards (Atlantic/Canary).

## Parked, for later phases

Noted while starting phase 5 (moved here from the phase 5 handoff note, 2026-12-20):

- **Storage for the full song list** (SoulSync notes, section 2): about 35 GB at 320 kbps against the bar tablet's 40 GB free; the owner plans a microSD card. Rescans are already card-safe (phase 4). Plan it with the owner before the music goes on.
- **Deezer names as extra match keys** (SoulSync notes, section 4): small, any time.
- **ReplayGain tags:** decided against on 2026-12-20 (CLAUDE.md, Decisions log).
- **FLAC:** tested 2026-12-22 on the virtual tablet with made-up files (`Music/Test/Format Test - …`): 16-bit and 24-bit/96 kHz FLAC and AAC .m4a are listed, measured (24-bit too), play through the sound chain with auto-level, and show embedded covers; an untagged FLAC is named from "Artist - Title". **One problem: FLAC years.** Android only reads a FLAC's year from a `YEAR` tag; `DATE` (what most taggers write), a full date or `ORIGINALDATE` give no year, even next to `YEAR`. **Fixed the same day** (`library/FlacTags`, owner's go-ahead): the app reads the year from the file's own tags when Android gives none (earliest of DATE, ORIGINALDATE, ORIGINALYEAR, YEAR), once per file. **Ogg and Opus checked the same evening** with made-up files: the same gap (only `YEAR` read; `DATE`, a full date and `ORIGINALDATE` give no year), so `FlacTags` became `library/FileTags`, which reads all three (owner's go-ahead). Both play through the sound chain with auto-level. Still worth trying a couple of real SoulSync / old-tablet files.
- **Measuring Ogg and Opus is slow** (found 2026-12-22, virtual tablet, 4-minute files): MP3 2.3 s, Opus 23.6 s, Ogg Vorbis 33.6 s, nearly all in Android's decoder (each small packet is a round trip to the decoder service; measuring itself took under 0.2 s). MP3's trick of packing several frames into one buffer doesn't work for these. Only worth looking at if the old tablet's or SoulSync's music has many such files; ask the owner what formats it is first.
- **Phase 9** (song list from GitHub) and **importing from SoulSync over Wi-Fi** overlap. Plan them together.
- ~~Step 6e, Google sign-in for Private YouTube playlists~~: **brought back 2026-12-23** (the bar owner's Google account is on the bar tablet); see "The owner's feedback of 2026-12-23 in detail", step 5.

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
