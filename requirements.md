# MusicPlayer — App Requirements

> Fill in what you know. Leave the rest blank or write "not sure", and rough notes are fine.
> Claude will read this file, ask about any gaps and suggest options where you're undecided.
> Text in *italics* is a prompt: replace it or delete it.

**Last updated:** 2026-12-17

---

## 1. Overview

**App name:** MusicPlayer *(working title)*

**One-sentence description:**
An android application to play random music, playlists and streaming services

**Why build it?**
Currently I've several hundred music files that I play via multiple sources, such as VLC or 
via streaming service such as you tube premium
I'd like to combine everything into a single source for its easy for my employees to use
Add palylists, playlists by genres etc easy omit/add 70s 80s etc from the currentl playlist or favour 70s over 80s
depending on who is listening

**Who is it for?**
Myself and my employees. THe application will be used to control music playing in a bar so it needs to be easy
to control and swap between playlists,genres and streaming services
Sometimes I get asked to play specific songs from YT, so I'll input the URL and play next.

---

## 2. Music source

*Where does the music come from? Tick all that apply.*

- [X] Audio files already on the phone (MP3, FLAC, etc.)
- [ ] Files on an SD card or USB drive
- [ ] A home server or NAS (e.g. Plex, Jellyfin, Subsonic, a shared network folder)
- [ ] Internet radio or podcasts
- [X] A streaming service such as Spotify (these usually require the service's own SDK and an account)
- [ ] Other:

---

## 3. Features

### Must have (first version)

*The smallest set of features that makes the app useful. The rows below are examples: edit or delete them.*

| # | Feature | Details / notes |
|---|---------|-----------------|
| 1 | Browse library | *By song, album, artist, folder?* |
| 2 | Play / pause / skip / seek | |
| 3 | Needs to be always on
| 4 | Easy Random Play| Plays everything available - basically make a playlist on the fly|
| 5 | youtube search and play now/next/end of playlist| User has a YT subscription needs to enter details in some sort of settings page|
| 6 | Graphic equaliser for the current song only | sometimes a track is too loud/quiet to much bass etc.
| 7 | Set a peak volume limiter so things don;t distort/ or amplify if too quiet
| 8 | **important** File transfer between devices running this app. Import as a separate playlist
| 9 | PLaylist import, either use local files first or stream from YT


### Nice to have (later versions)

| # | Feature | Details / notes |
|---|---------|-----------------|
| 1 | Small video screen if YT video has been requested| I
| 2 | A cut down phone version to communicate with the app via wifi and quickly add a YT URL, controls. Essentially a remote control

### Not doing

sleep timer, lyrics, home-screen widget, Android Auto, gapless playback, headset buttons*
-

---

## 4. Screens

*List the main screens and what each one shows. Sketches, or screenshots of apps you like, are very useful: put them in the `docs/` folder and link them here.*

| Screen | What it shows / does |
|--------|---------------------|
| Library | Tabs for Songs, Albums, Artists, genres ignore from playlist/delete |
| Now Playing | Artwork, title progress bar easy controls, next 10 upcoming playlist/skip this one |
| | |

---

## 5. Look and feel

- **Style:** *e.g. Easy to operate but must look professional
- Apps whose design you like: an easy version of virtual DJ with 1 deck
- **Colours / branding:**
- **Theme:** [ X] Light [X] Dark [ ] Follow phone setting

---

## 6. Devices and platform

- **Your test phone(s):** *Model and Android version (Settings › About phone)*
- **Oldest Android version to support:** Unsure but the previous tablet is around 2 years old, same style of table
- **Devices:** [ ] Phones [X] Tablets [ ] Android Auto [ ] Wear OS (watches) [ ] Android TV
- **Orientation:** [] Portrait only [ X] Portrait and landscape - porttrait full app, portrait remote version

---

## 7. Data, accounts and privacy

- **Sign-in / user accounts needed?** [ ] No [X Yes: Youtube Premium
- **Data to save on the phone:** playlists, play counts, settings
- **Sync between devices: yes - running the same app
- **Internet access needed?** [ ] No, fully offline [X] Yes: YT
- **Ads, analytics or tracking?** [X] None [ ] Yes: *which?*

---

## 8. Release

- **How will it be installed?** [ ] Just on my phone [X] Shared as an APK file via my github repo greeeny101
- **Free or paid?** Free
- **Target date (if any):**

---

## 9. Open questions

More information on the context.

I've an existing tablet that is used to play music in the bar. I usually just press play and randomise all the songs in VLC
and depending on who is in the bar, I may switch apps to play another playlist of selected songs
Sometimes customers ask for specific songs so I use my YT premium account to play the song if its not on the tablet already

Sometimes music is too loud so I need to turn it down momentarily until the next song
THe bar is predominatyl customers 40+  so I need to tailor songs for 
who is in the bar, so genres, 70s 80s 90s 2000s the more recent the genre the less I'd usually want, 
that doesn't mean I don;t want any 2010's for example its just I dont want all 2010s when I've a load of 50+ customers

-

---

## 10. Decisions from Q&A (17 Dec 2026)

*Added by Claude from your answers. The full plan, with mockups, is in [docs/plan.md](docs/plan.md).*

- **Screen:** landscape only, dark theme by default, with a light theme in Settings.
- **Music sources:** songs on the tablet, plus YouTube and YouTube Music. No Spotify.
- **YouTube requests** play in a small video window inside the app, then the mix carries on.
  - Google doesn't let other apps use your Premium login, so ads may appear.
  - Search needs a free YouTube API key (about 100 searches a day). Pasted links always work.
  - Videos that block playing in other apps get an "Open in YouTube" button and are skipped.
- **Mix:** DJ-style faders for each decade (50s to 20s, plus "No year"; anything before 1960 counts as 50s), genre switches and saved presets. The mix applies to "everything" or to the chosen playlist.
- **Song info:** your files are tagged inconsistently, so the app reads what's there and guesses from folders and albums. A "Fix song info" screen lets you set decade and genre for many songs at once. Your music files are never changed.
- **Sound:**
  - a peak limiter that's always on
  - automatic loudness levelling between songs
  - "quieter/louder until the next song" buttons
  - a 10-band EQ for the current song, with an optional "Remember for this song"
  - no crossfade
- **Main volume** is a fader on the mixer, like a mixing desk.
- **Up Next** shows the next 10 songs. Any song can be removed. Requests can be played now, played next or added to the queue.
- **Sending songs:** to another tablet on the same Wi-Fi, only when you choose. They arrive as a new playlist, and a 4-digit code is needed.
- **Playlist import:** from VLC playlist files and YouTube playlist links.
- **Owner PIN** for deleting songs, Settings, sending or receiving songs, and deleting playlists. Unlocking lasts 5 minutes.
- **Always on:** the screen stays on while the app is open. No auto-start, and the tablet isn't locked to the app.
- **Later, not in the first version:** a phone remote. This would be a web page on the tablet that any phone on the Wi-Fi can open by scanning a QR code.
