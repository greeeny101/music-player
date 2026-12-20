# CLAUDE.md

Guidance for Claude Code in this repository. Keep it short and current: update it whenever a decision is made or the project structure changes.

## Project

**MusicPlayer** (working title) is a landscape tablet app for playing music in a bar (see Working with the user). Staff use it to run an endless decade/genre-weighted mix of local files, slot in YouTube requests, fix loud or quiet tracks, and send songs between tablets.

- [requirements.md](requirements.md): the user's spec (*what*), including "Decisions from Q&A" at the end.
- [docs/plan.md](docs/plan.md): the approved build plan, with mockups, architecture, phases 0–8 and verification.
- [docs/recommendations-soulsync-music.md](docs/recommendations-soulsync-music.md): the owner's notes from their SoulSync and playlist-combiner work (2026-12-20): the new song list, music on an SD card, ReplayGain tags, Deezer names and IDs, mix segments, importing from SoulSync. Untracked for now; **never delete it**. Read it when planning phases 5–9.
- This file: *how* it's built, and what has been decided since.

**Status (2026-12-20):** Phases 0–4 are committed (version 0.4.0, which the bar tablet runs). Phase 4 (sound) added: auto-level from background loudness measuring, this-song volume (−12 to +6 dB), the 10-band EQ, the limiter with its light, Remember/Forget for a song, the loudness target and limiter ceiling saved in Settings, and songs that go missing (e.g. an SD card taken out) kept hidden for 90 days instead of deleted. Checked on the bar tablet: measuring about 5–6 s a song in the background, smooth scrolling, no audio dropouts, and the owner listened and found it fine. **Phase 5 (YouTube) is planned** (docs/plan.md, "Phase 5 in detail", 2026-12-20). **Step 5a is built and tested on the virtual tablet** (not committed, not on the bar tablet): links, the video in Up Next and floating, hand-over both ways, failures, recent requests, saved session, and the "Already on this tablet" check. Next: 5b (search with the API key, which the owner is making), then 5c (phone link page). YouTube, playlist importing and sending are still demo, with "Test version" notes on screen.

## Working with the user

- The user is building it for a bar they know well (requirements.md is written as the person who plays the music) and isn't an Android developer. Explain Android-specific steps (permissions, signing, adb) briefly and plainly.
- Read requirements.md and docs/plan.md before feature work. If something needed is missing or ambiguous, ask rather than guess. For bigger features the user likes several rounds of questions plus mockups.
- When the user decides something, add it to the Decisions log below.
- Ask before adding a third-party dependency not listed in docs/plan.md, or before changing minSdk/targetSdk.
- Offer a commit at the end of each phase. Only commit when the user says so.

## Target device

One tablet, a **Relndoo T10P** (manufacturer "incar"), read via adb on 2026-12-17:

- **Android 15 (API 35)**, Google Play services present
- **Screen:** 800 × 1280 px, natural orientation portrait. Density 160, **overridden to 186**, so in landscape the app sees about **1101 × 688 dp**, minus the system bars.
- **Hardware:** Rockchip RK3562, arm64-v8a only, **3 GB RAM**, 64 GB storage, Wi-Fi, Bluetooth, no telephony
- **adb serial:** `<bar-tablet-serial>`. USB debugging is on and this Mac is authorised.
- **Display settings (checked 2026-12-18):** **font scale 1.3** (text 30% larger than default), **3-button navigation with an always-visible taskbar** (about 56 dp at the bottom). The app now runs full screen (bars hidden), which got the space back. The virtual tablet has been set to match: 1.3 font and 3-button navigation.
- **Performance (2026-12-19):** cold start on the bar tablet: debug build **8–10 s**, release build **1.8 s** (2.8 s on its very first launch, which also builds the database). Virtual tablet: debug 2.0 s, release 0.8 s. APK: debug 79 MB, release **4.6 MB**.
- **The bar tablet runs release builds** (signed with the real key) since 2026-12-19. Never install a debug build there: it's signed with a different key, so Android would refuse unless the app is uninstalled, which wipes its data.

## Environment (macOS)

- **Build JDK:** use Android Studio's bundled JDK 25. Before `./gradlew` run `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`. The system OpenJDK 24 isn't used.
- **Android SDK:** `~/Library/Android/sdk`, with platforms android-37.0 and **android-37.2** (Compose BOM 2026.12 needs ≥ 37.1), build-tools 36.0.0, platform-tools, the emulator, `cmdline-tools/latest` (v24) and the system image `android-35;google_apis_playstore;arm64-v8a`. `local.properties` holds `sdk.dir` (not committed).
- **Installing SDK packages:** `sdkmanager` v24 is a deprecated wrapper for Google's `android` CLI, which collects usage metrics by default. Use `~/Library/Android/sdk/cmdline-tools/latest/bin/android --no-metrics --sdk=$HOME/Library/Android/sdk sdk install "<package>"`.
- **Emulator:** the AVD **`T10P_API35`** mirrors the target tablet (800 × 1280, `wm density 186`, **font scale 1.3**, **3-button navigation**, 3 GB RAM, Play Store image). These are saved in the AVD's data. If it's ever wiped, reapply them with `adb shell settings put system font_scale 1.3`, `adb shell wm density 186` and `adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton`. Start it with `~/Library/Android/sdk/emulator/emulator -avd T10P_API35`. adb serial `emulator-5554`. The other AVD, `LayoutTest_API35`, isn't this project's and its system image is missing, so leave it alone. **Its music volume is muted** for testing (`adb shell cmd audio set-volume 3 0`) so playback tests are silent on the Mac. Never play anything on the real tablet unless the user asks.

## Tech stack

Versions are in `gradle/libs.versions.toml`.

- **Build:** AGP 9.5.3 (built-in Kotlin, so no `kotlin-android` plugin), Kotlin 2.5.0 + Compose compiler plugin, Gradle 9.9.4 wrapper, Kotlin DSL with a version catalog
- **SDK levels:** compileSdk 37.2 (`release(37) { minorApiLevel = 2 }`), **targetSdk 35** (36+ can't lock orientation on Android 16+ tablets), minSdk 29
- **UI:** Jetpack Compose (BOM 2026.12.00) + Material 3, `material-icons-extended` 1.7.8, a single activity, landscape-only (`sensorLandscape`), screen kept on
- **Added in phase 2:** Media3 (`exoplayer`, `session`), Room + KSP (with the Room Gradle plugin; schemas exported to `app/schemas/`, commit them), DataStore (preferences)
- **Phase 3 added no libraries**: internet requests use Android's own `HttpURLConnection` and `org.json`; the song list is read with `android.util.JsonReader`. The app now has the `INTERNET` permission.
- **Phase 4 adds no libraries** (WorkManager was dropped: loudness measuring runs inside the app; see Decisions log). androidx.activity went to 1.13.1.
- **Phase 5:** `android-youtube-player` core **13.1.0** (added in 5a). Still to add: Ktor server (CIO) and ZXing core in 5c. YouTube API requests use `HttpURLConnection` + `org.json`, not Ktor. **Coil was dropped**: cover art comes from Android's own thumbnails (see Decisions log).
- **Navigation:** a `Screen` enum plus `BackHandler`, with no Navigation Compose. That's enough for 6 screens. Revisit if deep links or a back stack are needed.

## Commands

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew assembleDebug                    # build debug APK
./gradlew testDebugUnitTest                # unit tests
./gradlew lint                             # Android lint
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -n io.github.greeeny101.musicplayer/.MainActivity
adb -s emulator-5554 exec-out screencap -p > shot.png   # check layouts
./gradlew assembleRelease                  # release APK, signed with the real key (bar tablet)
adb -s <bar-tablet-serial> install -r app/build/outputs/apk/release/app-release.apk
```

`adb` is at `~/Library/Android/sdk/platform-tools/adb` and isn't on PATH. When driving the emulator with `adb shell input tap x y`, the coordinates are in pixels of the 1280 × 800 landscape screen.

**Test music:** the user's compilation "VA - 80s Top Hits - (2025)" (351 MP3s, 3.3 GB, plus an .m3u and a .cue) is in `/sdcard/Music/` on **both** tablets. Its tags are a good stress test: good titles, artists and artwork, but every song says **year 2025** (the compilation's release) and **genre "Dance.Pop,Rock,Slow,80s"**. Files copied with `adb push` aren't read by Android's media list until a scan: `adb shell content call --uri content://media --method scan_volume --arg external_primary`.

## Project structure

`app/src/main/java/io/github/greeeny101/musicplayer/`:

- `MusicPlayerApplication.kt`: `AppContainer`, wired by hand (no Hilt): database, `Http`, `LibraryRepository`, `SettingsStore`, `SessionStore`, `PlaylistRepository`, `PresetRepository`, `OnlineLookup`, `CoverStore`, `SoundControl`, `QueueController`, `LoudnessScanner`. It also copies the loudness target and limiter ceiling into `SoundControl`, adds the starting presets once and saves the session (1 s after any change, every 15 s while playing).
- `MainActivity.kt`: sets up edge-to-edge, keeps the screen on, **hides the status bar and taskbar** (shown briefly by swiping in from an edge, re-hidden when the window regains focus), hosts `MusicPlayerApp`
- `model/`: domain types (`Track`, `Decade`, `QueueItem`, `Playlist`, `MixSettings`, `PlaySource`…) and formatting helpers. They're kept for the real app.
- `data/`:
  - `Songs.kt`: Room `AppDatabase` (**version 4**, auto-migrated from 1, 2 and 3) and `SongEntity`/`SongDao` (one row per song: tags as read, the guessed decade/genre, what the app sets (overrides, hidden, plays, the remembered sound), the song list's year and cover, the online lookup's result, the measured loudness and peak, and `missingSince` for songs no longer in Android's list). `songYear()` combines them. `observeAll()` (the library) leaves missing songs out; `all()` includes them.
  - `Saved.kt`: playlists (`playlists` + `playlist_songs`, song ids as text so YouTube entries fit later), `mix_presets` (faders and genres as text via `MixCodec`), `song_list` (the owner's list, keyed by `SongMatch` key)
  - `PlaylistRepository`, `PresetRepository` (holds the three starting presets), `SettingsStore` (DataStore: theme, PIN as salted SHA-256, no-repeat hours, loudness target, limiter ceiling), `SessionStore` (DataStore "session": song, position, Up Next, mix, preset, source, volume; plus `firstTime()` flags)
  - `Http` (the app's User-Agent; follows https redirects), `CoverStore` (song-list covers, downloaded once to `files/covers/`)
- `library/`: `ScanPlan` (what a scan changes: keeps app-set info, follows files to new ids, keeps missing songs hidden for 90 days), `LibraryRepository` (reads Android's media list, watches it for changes, Rescan, hide, set info, delete requests, song list import; files with no artist tag named "Artist - Title" are read that way), `SongInfoRules` (decade/genre from tags, plus `choose()`: earliest year wins), `SongMatch` (matching songs written differently; earliest matching year from MusicBrainz), `SongList` (reads the owner's JSON list), `OnlineLookup` (MusicBrainz, see Decisions log)
- `mix/`: `MixEngine` (share-based pick with artist spacing and no-repeat fallback), `MixCodec` (mix, source and Up Next as text for saving)
- `audio/` (phase 4): pure Kotlin DSP, unit-tested with made-up signals: `LoudnessMeter` (BS.1770 integrated LUFS and sample peak), `Equalizer` (10 RBJ peaking filters, ±12 dB, faders glide 0.5 dB per buffer), `Limiter` (5 ms look-ahead, 150 ms release, never over the ceiling), `SoundChain` (gain → EQ → limiter for one song). Android parts: `SoundProcessor` (Media3 `BaseAudioProcessor` in the player's audio sink; 16-bit in and out, float inside), `SoundControl` (per-song settings keyed by queue key, shared between the main and audio threads; `levelDb()` is the auto-level rule), `LoudnessAnalyzer` (MediaExtractor + MediaCodec decode, no sound), `LoudnessScanner` (what to measure next, on one lowest-priority thread; results saved 10 at a time)
- `playback/`: `PlaybackService` (Media3 `MediaSessionService`: ExoPlayer with `SoundProcessor` in its audio sink, notification, audio focus), `Requests` (how a request goes into Up Next without duplicates) and `QueueController` (current song, Up Next, history, mix and preset name, source, volume, this-song volume and EQ; every state change also updates `SoundControl` for the playing and next songs; app-wide, so it outlives the screen; restores the saved session once the library has loaded). The player only ever holds two items, the current song and the next, and each item's `mediaId` is its queue key.
- `youtube/` (phase 5): `YouTubeLinks` (reads video links and start times), `YouTubeApi` (oEmbed link check, no key; search in 5b), `YouTubeController` (app-wide: what the video should do; tells `QueueController` when it starts, ends, fails or is paused from the video; logs each event), `RecentRequests` (last 30, DataStore "youtube"), `TabletMatch` (is a video's song on the tablet: artist and title)
- `prototype/`: **temporary.** Only `FakeData` is left (other tablets, YouTube results), until phases 5 and 7 replace them.
- `ui/`:
  - `MusicPlayerApp.kt` (top bar, screen switch, snackbar, PIN prompt, delete confirmation) and `Screen.kt`
  - `AppViewModel.kt`: the screens' one view model. It keeps the API the prototype's view model had, reads playback from `QueueController` and songs from `LibraryRepository`, and shows "comes in phase N" messages for what isn't built yet
  - `PermissionScreen.kt`: asks for access to music on first launch
  - `theme/`: dark (default) and light colour schemes
  - `components/`: `VideoOverlay` (the one YouTube player, at the app's root: over Now Playing's `VideoSlotBox`, floating in a corner elsewhere, off-screen while a video is only next), `Panel`, `DropdownButton`, `Tag`, `ArtworkTile`, `YouTubeVideoBox`, `VerticalFader` (DJ-style fader, also used for EQ), `PanelDialog` (the EQ-style pop-up: dimmed screen, raised card, title and ✕; `DialogPlacement.Left` keeps Up Next in view), `TestVersionNote`, `Artwork.kt` (`rememberArtwork`: cover thumbnails with a small memory cache)
  - one package per screen: `nowplaying/` (deck, mixer, Up Next, `SoundPanel`), `library/`, `fixinfo/`, `youtube/`, `playlists/`, `transfer/`, `settings/`, `pin/`

Tests are in `app/src/test/...`: `youtube/` (`YouTubeLinks`, `TabletMatch`), `model/`, `library/` (`SongInfoRules`, `SongMatch`, `SongList`, `ScanPlan`), `mix/` (`MixEngine`, `MixCodec`), `playback/` (`Requests`), `audio/` (`LoudnessMeter` against the EBU Tech 3341 reference cases, `Limiter`, `Equalizer`, `SoundChain`; `Signals` makes the test sounds): 96 tests. `SongList.read` and `OnlineLookup` use Android's JSON classes, so they're only tested on the virtual tablet.

## Code notes

- Screens take `AppViewModel`. Keep the composables' look and parameters when replacing demo parts.
- `produceState` keeps its old value when its keys change, so reset it at the start of the producer (this hid a "wrong cover art" bug, because all the test songs share one cover).
- Checking volume on the virtual tablet: `adb shell dumpsys media.audio_flinger` lists the app's active track with its L/R dB. Player volume is fader² only, so a 70% fader reads −6.2 dB; auto-level, this-song volume and EQ happen inside the app's audio and don't show there. To see what the chain applied, logcat `SoundProcessor` logs each song's settings as its audio starts, and `LoudnessScanner`/`LoudnessAnalyzer` log each measurement and how long it took.
- Songs copied with `adb push` can first appear with only a file name (no artist, not counted as music) until Android scans them. The Library's Rescan button does that scan.
- In a class with `var x by mutableStateOf(...)` and `private set`, don't also declare a public `fun setX(...)`: it clashes with the JVM setter. Use names like `changeX` or `chooseX`.
- **Virtual tablet network:** if it was left running while the Mac's network changed, its DNS goes stale ("No internet" in Fix song info while the Mac is online). Cold-boot it: `emulator -avd T10P_API35 -no-snapshot-load`. A cold boot unmutes music, so run `adb shell cmd audio set-volume 3 0` again.
- MusicBrainz often answers 503 ("busy") for a few seconds at a time, even from the Mac; the lookup retries after 5 s, doubling.
- Android's file picker (Import song info) is another app, so it shows upright; ours turns back to landscape afterwards.
- The database is version 4 (3 and 4 both came in phase 4; the virtual tablet had already been upgraded to 3 when 4 was added). Any change to an entity needs version 5 plus a migration (the tablets keep their data), and the new schema JSON in `app/schemas/` committed. New `SongEntity` fields that the app sets must also be carried over in `ScanPlan`'s `merged = row.copy(...)`, or every rescan wipes them (loudness is kept only while the file's size and date are unchanged).
- **Testing an SD card on the virtual tablet:** `adb shell sm set-virtual-disk true`, then `sm list-disks` and `sm partition disk:<id> public`; it mounts under `/storage/XXXX-XXXX` (`sm list-volumes`). `sm unmount` / `sm mount public:<id>` take it out and put it back; `sm set-virtual-disk false` removes it. Turning it on or off remounts the tablet's own storage, which stops the app. Tested 2026-12-20: card songs came back hidden as set and weren't measured again.
- **Per-song sound at the right moment:** ExoPlayer decodes ahead, so the next song's audio goes through the processor while the current one is still heard. Media3 1.11 flushes the processors at each item boundary with `StreamMetadata` (timeline + periodUid); `SoundProcessor` turns that into the item's `mediaId` (= queue key) and reads that song's settings from `SoundControl`. A flush for the old song (with 0 dB in the log) just before a skip is normal: no audio goes through then.
- **Measuring speed:** Android's MP3 decoder is a separate service, so each hand-over is slow; `LoudnessAnalyzer` packs several MP3 frames into one input buffer (5× faster: about 5 s per song on the virtual tablet, gentle pacing included). `LoudnessMeter`'s inner loop runs one channel at a time with everything in local variables: on the bar tablet that cut the maths from about 4 s to 0.7 s a song. **Bar tablet (release, 2026-12-20):** about 5–6 s a song in the background, so 351 songs take about 33 minutes; Library scrolling stayed smooth while measuring (90% of frames within 16 ms). Other formats go one frame per buffer. Background songs are paced (200 ms decoding, 100 ms rest); the playing and next songs aren't, and they interrupt a background song.
- **YouTube (phase 5):** the player only holds tablet songs; while a YouTube song is current it's stopped and emptied, and `onPlayWhenReadyChanged`/errors from it are ignored. A tablet song ending with a YouTube song next reaches `STATE_ENDED`, which starts the video. `logcat -s YouTubeController` shows load/start/end/failure. The virtual tablet's WebView is 124 (the bar tablet's is 159); videos play there with no referrer error. Tapping "Watch on YouTube" inside the video opens YouTube outside the app and pauses the video. Testing needs internet on the virtual tablet; `svc wifi disable` / `svc data disable` test the no-internet path. Memory with a video playing: about 217 MB PSS on the virtual tablet.
- **Start-up** is 1.8 s on the bar tablet (release). If it needs to be faster, a baseline profile is the next step, but that's a new build dependency, so ask first.
- **Start-up:** `MainActivity` holds back the first frame (so Android's icon screen stays) until `AppViewModel.readyToShow` (theme known, songs read, session restored), at most 3 s; after that Now Playing says "Loading your music…" while `vm.loading`.
- **Signing:** the release key is kept outside the project (its path is in CLAUDE.local.md; PKCS12, alias `musicplayer`, RSA 4096, valid to 2054, certificate `CN=MusicPlayer, O=greeeny101`, SHA-256 `58:03:C0:57:…:57:53:89`). Its path, alias and password are in `~/.gradle/gradle.properties` (`MUSICPLAYER_KEYSTORE`, `MUSICPLAYER_KEYSTORE_PASSWORD`, `MUSICPLAYER_KEY_ALIAS`), which `app/build.gradle.kts` reads; the user keeps the file and password in Bitwarden. Never print the password or copy either file into the project. Without that file, release builds come out unsigned.
- Debug and release share the app id, so Android only installs one over the other if they're signed with the same key; otherwise it needs an uninstall, which wipes playlists, presets, song fixes and play history. To try a release build on the **virtual** tablet (debug key) without losing its data, add `-Pandroid.injected.signing.store.file=$HOME/.android/debug.keystore -Pandroid.injected.signing.store.password=android -Pandroid.injected.signing.key.alias=androiddebugkey -Pandroid.injected.signing.key.password=android` to `assembleRelease`.
- Design for font scale 1.3: give labels `maxLines = 1` and use auto-size (`BasicText` + `TextAutoSize`) where space is fixed, and make dialogs scrollable. Full screen gives about 620 dp of content height. The mixer faders are about 170 dp tall and need at least 150 dp to be usable, so check any layout change with a screenshot on the virtual tablet.

## Decisions log

| Date | Decision | Why |
|------|----------|-----|
| 2026-12-17 | Requirements in requirements.md, plan in docs/plan.md, Claude's notes here | Keep the spec, the plan and the implementation notes separate |
| 2026-12-17 | All Q&A decisions (YouTube in-app player, DJ faders, same-Wi-Fi transfer on demand, owner PIN, etc.) | See requirements.md "Decisions from Q&A" and docs/plan.md |
| 2026-12-17 | targetSdk 35 instead of the planned 36 | Android 16+ ignores the orientation lock on tablets for apps targeting 36+. The app is sideloaded, so there's no Play Store target requirement |
| 2026-12-17 | Added a **50s** fader (covers anything before 1960; removed 2026-12-18); "Unknown" fader shown as **No year** | Older songs need a bucket for a 40+ crowd; "??" was unclear |
| 2026-12-17 | Main **VOLUME** is a fader in the mixer (master-fader style), not a slider in the deck | Freed enough height for the decade faders to be usable by touch |
| 2026-12-17 | No Navigation Compose; simple `Screen` enum | Fewer dependencies for a 6-screen app |
| 2026-12-17 | App ID `io.github.greeeny101.musicplayer` | Matches the user's GitHub account, where the APK will be published |
| 2026-12-18 | **Full screen**: status bar and taskbar hidden while the app is open; swipe in from an edge to show them | The real tablet's 1.3 text and permanent taskbar shrank the faders to about 90 dp. Fewer accidental exits by staff too |
| 2026-12-18 | Virtual tablet set to font scale 1.3 and 3-button navigation | So screenshots match what the real tablet shows |
| 2026-12-18 | **50s fader removed**; anything before 1970 counts as 60s (reverses the 2026-12-17 decision; **reversed again 2026-12-19**) | The user found it unnecessary |
| 2026-12-18 | Decade faders rebuild Up Next only when the finger lifts (`VerticalFader.onValueChangeFinished`) | Rebuilding on every move made dragging laggy |
| 2026-12-18 | Genres: the mixer header shows a summary ("All playing" / "Skipping Hip-Hop"), and tapping it opens a panel with every genre, over the faders | Only 1–2 chips fitted in the header row; real libraries may have dozens of genres |
| 2026-12-18 | "Mix changed since the preset was chosen" is a dot on the Save button, not "(edited)" in the preset name | The longer name squeezed the genre summary |
| 2026-12-18 | EQ dialog 880 dp wide with 250 dp faders; added a **More bass** quick preset | User asked for bigger EQ sliders |
| 2026-12-18 | **Merge playlists** (Playlists screen and ⋮ menu): into a new playlist or into one of the ticked ones; originals kept, duplicates appear once | User request |
| 2026-12-18 | **Source can be several playlists** (`PlaySource.FromPlaylists`): the Now Playing source menu has "Everything" or ticks for any number of playlists; a song in more than one isn't more likely to play. Play/Shuffle on the Playlists screen still picks just that one | User request: e.g. two playlists at once |
| 2026-12-18 | **Genres and Source pop-ups are dialogs like the EQ one** (`PanelDialog`): dimmed screen, lighter card, title and ✕. Both open over the left of the screen so Up Next stays visible while it changes | The drop-down menus were the same colour as the panels behind and hard to see |
| 2026-12-18 | **Working out a song's decade:** a decade in the folder or album name ("80s Top Hits") wins; then a decade word in the genre tag; then the year tag, but **not on compilations or best-ofs** (album artist VA/Various, or names like "Greatest Hits"), where it's usually the release year. Songs still without a decade get **looked up online** (free music database, brought forward from "later"); No year if that fails | The test compilation tags all 351 songs as 2025; most of the user's folders are compilations or best-ofs |
| 2026-12-18 | **Genre tags with several genres** ("Dance.Pop,Rock,Slow,80s"): use the first, tidied ("Dance Pop"); decade words and "Slow" aren't genres | One genre per song keeps skipping genres predictable |
| 2026-12-18 | **Owner PIN starts as 0000**, changed in Settings (Settings warns while it's still 0000) | User's choice: nothing to set up on first launch |
| 2026-12-18 | **Coil not added**: cover art comes from Android's own thumbnails of the art inside each file (`loadThumbnail`), with a 10 MB memory cache | One fewer dependency; the art is already in the music files |
| 2026-12-18 | Playlists stay **in memory until phase 3** (lost when the app closes), and the Playlists screen says so | Saving playlists and presets is phase 3 work |
| 2026-12-18 | "Add to playlist" has a **New playlist…** option that creates it with the chosen songs | Found in testing: with no playlists the dialog was empty |
| 2026-12-18 | Library **selection bar has two rows**: Play now / Play next / Add to queue on top, Add to playlist / Hide / Set decade-genre / Delete below. Play now with several songs plays the first and puts the rest next | User couldn't find Play now and Add to queue (they were only in each row's ⋮ menu); the one-row bar was full |
| 2026-12-18 | **Faders set each decade's share of the music**, not each song's chance (70s 90% / 80s 80% / 90s 20% ≈ 47% / 42% / 11% of songs, however many songs each decade has). A small decade's songs come round more often, but never inside the no-repeat window | User's choice in phase 3 planning. Per-song weighting let big decades (e.g. a whole 80s compilation) drown out the faders |
| 2026-12-18 | **Same artist at least 10 songs apart** in the random mix (requests ignore it; relaxed only if the mix can't manage it) | User's choice; compilations have several songs per artist |
| 2026-12-18 | **Online year lookup only for songs with no decade.** Folder/album-name decades are never overridden | User's choice. The user is also making a playlist with years, to use when importing music |
| 2026-12-18 | Online lookups use **MusicBrainz** (free, no key, 1 request a second) with User-Agent `MusicPlayer/<version> (https://github.com/greeeny101)`. The user agreed to their GitHub page being sent; send nothing else about them. Only artist and title are sent | MusicBrainz requires apps to identify themselves with a contact |
| 2026-12-18 | **Years found online are used straight away**, and Fix song info lists them under "Found online" to confirm or change | User's choice |
| 2026-12-18 | **Presets:** anyone can save a new one; overwriting or deleting needs the owner PIN. The three example presets become the starting ones | User's choice |
| 2026-12-18 | **Reopening carries on where it left off**: same song and position, Up Next (with requests), mix, source and volume, paused | User's choice |
| 2026-12-18 | **The user's song list** (`playlist.json` in the repo root: `{"songs":[{artist, song, year, cover_art, youtube{video_id,…}, musicbrainz{…}, …}]}`, 4,005 songs) is used for **song info from phase 3** ("Import song info" in Fix song info; kept in the app, so songs added later get their year) and **as a playlist in phase 6** (tablet copy if there, otherwise YouTube) | User's choice |
| 2026-12-18 | **Earliest year wins** when the song list disagrees with a folder/album-name decade or a year tag. The list has some re-release years (Thriller 2008, Beat It 1992), always later than the original | User's choice, based on the test songs: 6 of 109 matched had wrong later years |
| 2026-12-18 | **Cover art from the song list's links** is downloaded (once, kept on the tablet) only for songs with no picture in the file | User's choice |
| 2026-12-18 | Playlists **played in order** ignore the no-repeat window and the artist gap; Shuffle and Everything use both | The playlist's order is what staff asked for |
| 2026-12-18 | Set decade/genre has **Automatic**, which removes a hand-set decade or genre. A year from a different decade than a hand-set one isn't shown | Found in testing: a 70s override still showed "1986" |
| 2026-12-18 | **Song lists stay out of git**: `.gitignore` has `/*.json` (top folder only). `app/schemas/*.json` must still be committed | User's request. The list is personal and keeps changing; a plain `*.json` would have hidden the database layouts |
| 2026-12-19 | **Add to queue puts songs at the bottom of Up Next** (Play next still puts them at the top). Requests make Up Next longer instead of pushing random songs out; moving a fader replaces the random songs in place, so requests keep their positions | User request: with no other requests, Add to queue and Play next both went to the top |
| 2026-12-19 | **A request for a song already in Up Next doesn't add a copy**: it's marked as a request; Play next moves it to the top, Play now plays it, Add to queue leaves it where it is. A request for the song playing now marks it and doesn't restart it (`playback/Requests.kt`) | User request: requesting a song already in Up Next added a second copy |
| 2026-12-19 | **50s fader back**: anything before 1960 counts as 50s. Mixes and presets saved without it get 50s at 20% (or the same as the others if all their faders are equal); new starting presets: Afternoon 50+ 20%, Friday night 10%, Everything equal 50% | The user heard a few 50s songs in the bar and wants them back as their own decade |
| 2026-12-19 | **Start-up shows the finished screen**: Android's icon screen stays until the theme and the music are loaded (at most 3 s), then "Loading your music…" if it's still not ready | The bar tablet showed a dark "Nothing playing / Nothing matches the mix" for a moment before the real screen |
| 2026-12-19 | **Release signing key made now** (brought forward from phase 8), a **new key just for this app** rather than the user's existing one; the bar tablet switched to release builds (one-time reset of its app data; song list re-imported) | Release builds open about 5× faster on the bar tablet, and switching keys later would have wiped the data then. A separate key can be handed over without exposing the user's other app |
| 2026-12-19 | Requests are marked **R** in Up Next (the deck still says REQUEST) | User request: more room for the title |
| 2026-12-19 | **Proposed phase 9: the song list from GitHub**, fetched by the app (see docs/plan.md). To be planned with questions | User idea; needs thinking through |
| 2026-12-19 | **Auto-level is full strength**: every song is brought to the loudness target (default −14 LUFS), but boosted by **at most +6 dB**; the limiter catches the peaks. How much a song was levelled shows **only in the This song panel** | User's choice in phase 4 planning |
| 2026-12-19 | **Measuring order:** the song playing and the top of Up Next first (a few seconds each), so almost nothing plays un-levelled; then the rest of the library, one song at a time at low priority, **whenever the app is open** (also while music plays). Progress shows in Settings › Sound. Songs not yet measured play as they are | User's choice |
| 2026-12-19 | **No WorkManager**: measuring runs inside the app, since it only needs to run while the app is open | User's choice; one fewer library and nothing extra to check in R8 |
| 2026-12-19 | **Remember for this song** saves the volume and the EQ; **anyone can save or forget** (no PIN), with a "Forget saved sound" button in the panel | It only affects one song and is easy to undo |
| 2026-12-19 | The **limiter dot glows while the limiter is turning peaks down** (it always says "Limiter on") | User's choice: shows when a song is pushing hard |
| 2026-12-19 | **"This song" goes from −12 to +6 dB, and + can go past full volume**: the sound chain applies it, not the player's volume (which can only turn down) | User's choice; the limiter protects the speakers |
| 2026-12-20 | **Songs that disappear from Android's list are kept, hidden, for 90 days** with everything set for them (decade, genre, hidden, plays, remembered sound, loudness), and come back as they were; after 90 days missing they're removed. Done in phase 4, before 0.4.0 goes on the bar tablet | From the owner's SoulSync notes: music may go on an SD card, and a rescan while the card is out (or still being listed again after going back in) used to delete it all. Chosen over checking the card is mounted, because that misses the re-listing gap |
| 2026-12-20 | **SoulSync's ReplayGain tags aren't read**: the app measures every song itself | Timed on the bar tablet: about 5–6 s a song in the background (351 songs in about 33 minutes, a few thousand in one or two opening days, once), and the playing and next songs are measured first. One way of measuring, the same result for every file |
| 2026-12-20 | **Phase 5 plan** (docs/plan.md, "Phase 5 in detail"): the video goes at the top of Up Next (YouTube needs at least 200 × 200) and floats, movable, on other screens; links are checked when pasted and skipped after about 5 s if they fail at their turn; This song − works on YouTube, + only back to normal; 10 search results; the last 30 YouTube requests are listed; links work in the search box and the Paste button; YouTube requests are kept in the saved session | User's choices in phase 5 planning |
| 2026-12-20 | **Phone link page brought into phase 5**: staff paste YouTube links on their phone. Access is by QR code with a hidden secret (new code with the PIN); the QR code is shown from the YouTube screen. If the tablet's address changes, scan again | User request: staff copy links on their phones |
| 2026-12-20 | **New libraries for phase 5**: android-youtube-player core 13.1.0, Ktor server (CIO, brought forward from phase 7) and ZXing core (QR). YouTube API requests use the built-in `HttpURLConnection`, not Ktor | User's choice: one way of making requests; Ktor only where the tablet serves pages |
| 2026-12-20 | **A YouTube video whose song is already on the tablet asks first** ("Already on this tablet": *Play the tablet's copy* is the main button, *Play YouTube anyway* beside it; same Play now / Next / Queue). Artist **and** title must match (`youtube/TabletMatch`: artist from "Artist - Title" either way round, else from the channel name; tags like Official Video, VEVO, Topic ignored; live/remix videos match on purpose). The YouTube screen also lists **tablet songs matching what's typed** at the top, before any search | User: staff will search YouTube directly rather than the Library first |
| 2026-12-18 | Songs missing from the tablet stay in saved playlists but aren't shown or played; songs deleted in the app leave every playlist | A file copied over again gets a new id; the scan matches it by path and keeps it in its playlists |
