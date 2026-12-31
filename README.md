# MusicPlayer

A music app for the bar's tablet. It plays an endless mix of the music on the tablet and lets you choose how much of each decade you hear. Staff can add requests from the tablet, from YouTube or from their own phones.

This guide covers everyday use. You don't need to know anything technical to follow it.

![Now Playing: the song, Up Next, and a slider for each decade](docs/images/now-playing.png)

---

## The screens

Along the top of the app:

- **Now Playing**: what's playing, what's next, and the mix controls. This is the main screen.
- **Library**: every song on the tablet.
- **Playlists**: saved lists of songs.
- **YouTube**: search YouTube, paste links, and find the number one on a date.
- **⚙ Settings**: owner settings, and the QR code for connecting phones (needs the PIN).
- **Update ready**: only there when a new version of the app is waiting (see "Updates" below).
- **Not charging** (red): only there when the tablet is plugged in but its battery is still going down. Tap it to see what to do.
- **An open padlock**: only there for the 5 minutes after the owner's PIN is entered. Tap it to lock again (see "The owner PIN" below).
- **Wi-Fi and battery** (far right): the tablet's own signs are hidden while the app is open, so they're shown here. The battery turns **red** at 20% or less when it isn't charging, and a small bolt shows while it is. The Wi-Fi sign turns **red** when the Wi-Fi is off, or on but with no internet. Songs on the tablet still play then, but YouTube doesn't.

---

## Everyday use

### Start the music
Open MusicPlayer and press **Play**. It carries on from where it was last time.

### Choose the mood: the decade sliders
Under the player there's a slider for each decade (50s, 60s, 70s and so on).
- **Push a slider up** to hear more of that decade, and **down** for less.
- **All the way down** means that decade won't play.
- Up Next changes as soon as you let go.

**Genres** (beside the sliders) lets you skip a style of music, for example "No Hip-Hop tonight". There are 19 styles, the same as in your song list. Songs in the song list use its style; other songs use the style written in the music file, when it matches one of the 19.

### Save a favourite mix
Set the sliders how you like them, then tap the **💾 save icon** beside the mix name and give it a name (for example "Friday night"). Next time, tap the name beside **MIX** and pick it from the list. The tick shows the one in use.

**A mix remembers the genres too, not just the decades.** So you can have a rock night, a disco night or a soul Sunday, ready with one tap:
1. Tap **Genres**, then **Skip all**, then tap just the styles you want (say, **Rock** and **Hard Rock & Metal**).
2. Set the decade sliders: all the same for rock from every decade, or push up the 70s and 80s for classic rock.
3. Tap the **💾 save icon** and call it "Rock night".

To go back to normal, pick your usual mix. The odd song with no style set can still come up; **Fix song info** in the Library lists them.

### Play from everything, or from playlists
**Source** (top of the right-hand side) chooses where the music comes from:
- **Everything**: the song list (each song from the tablet if it's there, otherwise from YouTube), plus every other song on the tablet. Songs in playlists kept out of Everything (Christmas, football) stay out. Before the song list is imported, it's all the songs on the tablet. The song list isn't in your playlists: to find one of its songs, look in the **Library**.
- **Playlists**: tick one or more playlists.

If the internet goes down, **"⚠ No internet: tablet songs only"** shows under **UP NEXT**: the music carries on with songs from the tablet, and YouTube requests wait at the top of Up Next. The tablet checks every 5 minutes and goes back to normal by itself.

### Up Next
The right-hand side shows the next songs.
- **Tap a song** to see its choices: **Play now** (it plays straight away; the songs above it stay in the list), **Play next** or **Remove for good** (see "Songs you never want to hear again" below). Tap it again, or anywhere outside the list, to close them.
- **✕** takes a song off the list.
- **Drag the ≡ handle** to move a song up or down.
- **R** marks a request.
- **Reshuffle** picks new random songs. Requests stay put, so if every song in Up Next is a request, there's nothing to reshuffle. A playlist started with **Play** (in order) switches to shuffled.

### Too loud or too quiet?
- **VOLUME** (the slider at the right of the mix) is the main volume.
- **This song − / +** changes just the song that's playing. The next song goes back to normal.
- **EQ** adjusts bass and treble for this song.
- **Remember for this song** keeps your change for every time that song plays.
- **EQ › All songs** (needs your PIN) shapes every song from the tablet, for example a little more bass for the bar's speakers. A song's own EQ is added on top. While it's on, a small dot shows on the **EQ** button. Tap **Flat** to turn it off. YouTube songs aren't changed.

The app evens out loud and quiet songs by itself, so you shouldn't need these often.

![This song: volume and bass/treble for the song that's playing](docs/images/this-song.png)

---

## Requests

### A song that's on the tablet
Go to **Library** and find the song (type in **Search library**, or tap a heading such as Artist to sort). Tap **⋮** at the end of its row, or tick it, and choose:
- **Play now**: plays it straight away.
- **Play next**: puts it at the top of Up Next.
- **Add to queue**: puts it at the bottom of Up Next.

You can tick several songs at once.

Songs from playlists kept out of Everything (Christmas, football) don't show while you look through the Library; a line at the bottom says how many. **Search for one and it shows**, marked **⊘ KEPT OUT**. Between a playlist's dates its songs show as normal.

![Library: every song on the tablet](docs/images/library.png)

### A song from YouTube
Go to **YouTube**, type the song name and tap **Search**, or paste a YouTube link. Then choose **Play now**, **Next** or **Queue**.
- If the song is already on the tablet, the app asks which one to play. The tablet's copy usually sounds better.
- YouTube allows about **100 searches a day**. Pasting a link doesn't use any.
- **Want to keep a video?** While it plays, tap **⋮** beside its name on Now Playing and choose **Add to playlist…**. Recent YouTube requests have **⋮** too. Correct the title and artist if they're wrong, then pick a playlist or make a new one. If the tablet has its own copy of the song, now or later, the playlist plays that one.
- **Finding it again:** type part of its name on the YouTube screen. YouTube songs in your playlists show up without using a search.
- **Using another app while a video plays?** Just leave MusicPlayer: the video carries on in a small window on top. Drag it out of the way, or tap it for Pause, Next song, and the button that goes back to MusicPlayer. When a song from the tablet comes up, the window shows its cover, and the next video plays there too.
- A video only plays while it can be seen (YouTube's rule): if you close the small window or the screen goes off, it pauses. Songs from the tablet carry on.
- The window opens only if a video is playing as you leave. If you leave during a song from the tablet, YouTube songs wait until you open MusicPlayer again.

![YouTube: search, paste a link, or replay a recent request](docs/images/youtube.png)

### Number one on a date
Someone's birthday? On the **YouTube** screen, tap **Number 1s** and type a date. It shows the UK number one that week. The UK chart began in November 1952, so for an earlier date it says so and offers its best guess: the **US number one** that week, back to July 1940. There's nothing for dates before that. To see the weeks either side as well, turn on **Settings › Number one on a date › Also show the weeks either side** (on the tablet and the phone page).

---

## Using your phone as a remote

Staff can add requests and skip songs from their own phone, with nothing to install.

1. On the tablet, open **Settings** (the cog, needs your PIN), find **Phone link** and tap **Show the QR code**.
2. Scan it with the phone's camera. The phone must be on the **bar's Wi-Fi**.
3. The page opens. Save it to the phone's home screen to find it again easily.

The page has two tabs at the top:
- **Basic**, for every day: what's playing, Back / Play-Pause / Skip, Up Next, adding a song (search, or paste a YouTube link), and the number one on a date (for birthdays). The page always opens here.
- **Advanced**, for the rest: import a playlist file and upload songs.

In Up Next, **⤒** moves a song to the top, and **tapping a song** shows **Play now**, **Next**, **Remove** and **Remove for good**. For the song that's playing, tap **⋮** beside its name to add it to a playlist or remove it for good.

Playlists can be brought in from the phone too: paste a YouTube playlist link under **Add a song** and tap **Import to the tablet**, or on the **Advanced** tab tap **Import a playlist file…** and choose a playlist file saved on the phone. The phone asks the same questions as the tablet and shows the same summary, and the tablet shows a short message so whoever is there knows a new playlist arrived. The playlist is only saved: play it from the tablet.

The page can also copy songs from the phone to the tablet: see "Copy songs from a phone" below.

<img src="docs/images/phone-page.png" alt="The phone page" width="300">


If a phone gets lost or someone leaves, tap **New code** under the QR code (needs the PIN). Every phone then has to scan the new QR code.

---

## Putting music on the tablet

### Copy songs from a phone
Staff can put their own music on the tablet from their phone, over the bar's Wi-Fi, with nothing to install. It works from another tablet too.

1. On the tablet, go to **Playlists** and tap **Upload songs**. Scan the QR code with the phone (it's the same page as the phone remote).
2. The page opens at **Upload songs** (on the **Advanced** tab). Tap:
   - **Pick a folder**: makes a playlist with the folder's name. You can change the name before sending.
   - **Pick songs**: for a few songs. They go in the Library, and in a playlist if you want.
3. The phone says how many songs the tablet already has and how many it will send. Tap **See the songs** to untick any you don't want, then **Send**.

<img src="docs/images/upload-songs.png" alt="Upload songs on the phone: 14 songs already on the tablet, 6 to send" width="300">

- **Songs the tablet already has aren't sent again**, but they still go in the playlist. A different version of a song (a longer mix, for example) is sent and kept beside the tablet's.
- **Keep it out of Everything** is for songs that shouldn't come up by themselves, such as Christmas or football ones. Tick it before you send, and the new playlist's songs only play when that playlist is chosen, or when someone asks for them. A playlist that's already on the tablet keeps its own setting: change that on the tablet (**⋮ › Keep out of Everything**, needs the PIN).
- **Keep the page on the phone's screen while it sends.** It pauses if you open another app or the phone goes to sleep, and carries on when you come back. If you want music from the phone meanwhile, start it first.
- **Stopped halfway?** What was sent stays, and the playlist already works. Pick the same folder again to send the rest, even days later. If you don't want the rest, open the playlist on the tablet and tap **Leave them out**.
- **Name already taken?** The phone asks whether to add the new songs to that playlist, replace its songs, or keep both.
- **Nearly full?** The phone offers to send as many as fit.
- **SD card in the tablet?** Uploaded songs go on it by themselves, then on the tablet once the card is full. Close MusicPlayer before taking the card out: songs on it can't play until it's back in.
- Songs saved for offline in Spotify, Apple Music or Amazon Music can't be copied, because those apps lock them. Bring in the playlist instead (see "Bring in a playlist from another app" below).

### Copy songs from a computer or SD card
Copy music into the tablet's **Music** folder, using a USB cable from a computer or an SD card. Then, in **Library**, tap **⟳** (beside Search library) to look for new songs.

**New songs can also arrive by themselves over the internet**, once this has been set up for your tablet. About once a day, while the app is open, the tablet fetches new songs from your song collection: 5 on the first day, then up to 100 a day. They show up in the Library by themselves and the music isn't interrupted. **Settings › Song list** says how many have arrived, and **Check now** there fetches them straight away. Songs you removed for good don't come back.

**A suggested layout:**

```
Music/
├─ Library/          ← most of your music, in any folders you like
├─ Playlists/        ← one folder per playlist (see below)
│  ├─ Christmas/
│  └─ Football/
└─ …
```

- **From version 0.6:** each folder inside **Music/Playlists** becomes a playlist by itself, named after the folder. Songs you add to that folder later join the playlist.
- Use the same layout on an SD card. A folder with the same name on the tablet and the card makes one playlist.

### Your song list
The song list says which songs belong in **Everything**, with each song's year, style and cover. There are two ways to get it onto the tablet:

- **By itself, from GitHub.** Once the key has been put on the tablet (done once, from the computer, with a cable), the tablet checks for a new list once a day while the app is open, and uses it straight away. The music isn't interrupted, and Up Next stays as it is.
- **By hand:** **Library › Fix song info › Import song info**, then pick the file.

**Library › Fix song info** shows when the list was last updated and what changed. Tap **Details** for the songs, or **Check now** if you don't want to wait. **Settings › Song list** shows the same, and when the key runs out. The key lasts a year: the tablet warns you 30 days before. If it does run out, the list already on the tablet keeps working.

**Your playlists help the song list grow.** With the key on, the tablet also sends its playlists back once a day, when they've changed. Their songs join the song list the next time it's made, so they get their year, style and cover, and a copy for the tablet. Songs you've added to the tablet yourself get their year, style and cover the same way, and **Settings › Song list** says when they were last sent. Only the songs' details are sent, never the music. Open a playlist to see how far it is, for example "Sent to the song list 22 Dec · 30 of 40 songs now in it". Deleting a playlist on the tablet doesn't take its songs out of the song list. If you have more than one tablet, give each its own name in **Settings › This tablet**.

### Wrong decade or genre?
In **Library**, tick the songs, then **Set decade / genre**. **Fix song info** (top right of Library) lists songs the app wasn't sure about. Your music files are never changed. The fixes are only kept in the app.

### Hide or delete songs
- **Hide from mix**: the song stays on the tablet but won't come up at random.
- **Delete**: removes the file from the tablet (needs the PIN). If the song is also in your song list, it can still play from YouTube: use **Remove for good** to stop that.

### Songs you never want to hear again
**Remove for good** stops a song from ever coming up by itself: not from the tablet, not from YouTube, not in any playlist. Every version of it goes (live, remastered and so on), and it stays out when you import a newer song list. Anyone can do it, with no PIN.

- **Where to find it:** tap **⋮** beside the song that's playing (the next song then starts), tap a song in **Up Next**, or use **⋮** on a song in the Library or in an open playlist. In the Library you can also tick several songs at once. It's on the phone page too.
- **Changed your mind?** Tap **Undo** in the message that follows (it stays for about 10 seconds).
- **Removed for good** (top right of the Library, once there's something in it) lists the songs. Tap **Put back** to let one play again. If the tablet has its own copy, **Delete copy** deletes the file (needs the PIN); the song stays on the list.
- **If a customer asks for one**, the app tells you it was removed and when. Choose **Play once anyway** (it stays removed) or **Put back**.
- In an open playlist, removed songs are greyed out with **⊘** and never play.

The list belongs to this tablet only. It isn't sent anywhere.

---

## Playlists

- **+ New** makes an empty playlist. In **Library**, tick songs and choose **Add to playlist**. For the song that's playing, tap **⋮** beside its name.
- **Play** plays every song in order, then starts again from the first. The decade sliders and skipped genres don't matter.
- **Shuffle** plays it in a random order, following the decade sliders and skipped genres.
- **Merge** combines two or more playlists into one.
- **Upload songs** copies songs from a phone (see "Copy songs from a phone" above). While they arrive, the playlist says how many are still to come, and you can play it already.

- **Tap a playlist** to open it: drag songs into a new order with **≡**, take songs out, or **+ Add songs**.

![An open playlist: each song's year, style and where it plays from](docs/images/playlist.png)

- The **Source** column shows where each song plays from: a little **tablet** for the tablet's own copy, a red **YT** for YouTube, a **globe with a magnifying glass** for a song the app will look for on YouTube at its turn (**Not found yet**), **?** for a song YouTube doesn't have, and **⊘** for a song that's been removed for good.
- In an open playlist, tick songs to **Play now**, **Play next** or **Add to queue**, like in the Library. With several ticked, Play now plays the first and puts the rest next.
- In an open playlist, tap a heading (Title, Artist, Year, Genre, Source, Time) to sort the list, and again to reverse it. This only changes what you see: **Play** still plays the playlist's own order. Tap **#** to go back to that order (you can only drag songs in it).
- **⋮ › Keep out of Everything** (needs the PIN) is for Christmas or football playlists: their songs only play when you choose that playlist, or between dates you set (for example 1–31 December). A red **⊘ KEPT OUT** label beside the playlist's name shows it's kept out (with **JOINS 1 DEC** if it has dates); between its dates it says **IN EVERYTHING UNTIL 31 DEC**. The label also shows in the opened playlist and in Now Playing's **Source** list.
- **Deleting a playlist**: the PIN box says which one. **Undo** shows for about 10 seconds afterwards and brings it back.
- **Deleting a kept-out playlist** asks first, because its songs could then come up at any time. Keep the playlist, delete it and let its songs play, or delete it and remove its songs for good. **Undo** shows for a few seconds afterwards and brings everything back.

### Bring in a playlist from another app
1. Save the playlist as a file and put it in the tablet's **Download** folder (with a USB cable, or by email or Google Drive). Or import it straight from a phone (see **Using your phone as a remote**).
   - **VLC**: save the playlist (.m3u or .xspf).
   - **Amazon Music, Spotify and others**: use the free **Tune My Music** website to save it as a CSV file.
   - Or a plain text file (.txt) with one song a line, like `Toto - Africa`.
   - Your **song list** (`playlist.json`) isn't a playlist file: import it in **Library › Fix song info › Import song info**, and its songs become part of **Everything**.
2. In **Playlists**, tap **Import playlist file** and choose the file. If it holds several playlists, pick one.
3. If a playlist with that name is already on the tablet, choose **Replace** (new songs, same name and settings) or **Keep both**.

The app then says where the songs will play from: the tablet's own copy if it has one, otherwise the song's YouTube video (from the file, or from your song list). A song that's in the playlist twice is kept once.

Each song's year (for the decade sliders) also comes from your song list. When a newer song list arrives, songs in your playlists that had no year get one. Songs still without a year play under the **No year** slider. Importing a list or playlist again keeps the videos the app already found, so they aren't searched for again.

Songs with neither are marked **Not found yet** (the globe in the Source column). The app looks each one up on YouTube once, just before its turn, and keeps the video it finds. To leave searches for staff, it uses at most 60 a day for the first 3 days after an import, then 20 a day. A song YouTube doesn't have is marked **Not on YouTube** (**?**) and is skipped. If the app picked the wrong video, or found none, tap **⋮** on the song and choose **Choose video…** to pick the right one from YouTube's results. If the song is also in your song list with the same wrong video, or none, it's put right there too.

### Bring in a YouTube playlist
1. On YouTube, open the playlist and use **Share › Copy link**. The playlist must be **Public** or **Unlisted**, or be one of the owner's own once they've signed in (see "Private playlists and Liked videos" below).
2. In **Playlists**, tap **Import YouTube link**, tap **Paste**, then **Import**. Or paste the link into the box on the **YouTube** screen and tap **Import the playlist**, or into the phone page's box and tap **Import to the tablet**. (A link to one video inside a playlist lets you play the video or import the whole playlist.) Once the owner is signed in, **Import YouTube link** also lists their playlists: tap one, then **Import**.
3. The app makes a copy on the tablet with the playlist's name, and says how many songs it has, how many are on this tablet, and any it left out (private, deleted or not allowed in other apps).

Songs already on the tablet play from the tablet; the rest play the playlist's own YouTube videos. Videos over 15 minutes (DJ mixes, whole albums) only play when you choose them. Years come from your song list, or from the video's title, like "(1984)".

About once a day the tablet looks at the playlist on YouTube. If songs were added or removed there, the playlist shows **Update: 3 new, 1 removed**. Tap it to bring the copy up to date: new songs go at the end, songs removed on YouTube are taken out, and your own changes on the tablet (order, songs taken out or added) stay. In an open YouTube playlist, **Check now** looks straight away. Importing the same link again offers to update it too. YouTube's own Mixes and Watch later can't be imported, and Liked videos only once the owner has signed in. None of this uses the day's searches.

If a video stops working later (deleted or made private), the app looks for another upload of the same song at its next turn.

### Private playlists and Liked videos
Only needed if the owner wants playlists that are set to **Private** on YouTube, or their Liked videos. Everything else works without it.

1. Go to **Settings › YouTube account** and tap **Sign in with Google**.
2. Choose the account. Google may ask for its password.
3. Google says it **hasn't verified this app**. That's expected: tap **Go to MusicPlayer (unsafe)** (under **Advanced** if you can't see it), then **Continue** or **Allow**.
4. **Playlists › Import YouTube link** now lists that account's playlists. A padlock marks the Private ones.

MusicPlayer can only look at the playlists. It can't change anything in the account. To stop, tap **Sign out** in the same place: playlists already on the tablet stay and keep playing, but Private ones aren't checked for changes any more.

---

## The owner PIN

Staff can do everything they need without it. The PIN is only asked for things that are hard to undo:
- deleting songs or playlists
- Settings, including the YouTube key, signing in with Google, and updating the app from there
- changing or deleting saved mixes
- keeping a playlist out of Everything
- the **All songs** EQ
- making a new phone code

Once entered, it stays unlocked for 5 minutes. An **open padlock** shows at the top right during that time: tap it to lock straight away.

**The PIN starts as 0000. Change it in Settings › Change PIN** on day one.

---

## The screen and the battery

- **The screen dims** after 5 minutes without a touch, to save the battery, but not during a YouTube video. Touch it anywhere and the light comes back.
- **How dim?** Move the slider in **Settings › Screen**. Right to the end means **Don't dim**.
- **Not charging** at the top means the tablet uses more than its charger gives. Use its own charger in a wall socket, check the cable, or turn the brightness down.

---

## Updates

MusicPlayer keeps itself up to date over the internet. There's normally nothing to do.

- **By itself:** a new version goes on between **4:00 and 12:00**, once the music has been stopped for 30 minutes. The app closes, updates, and opens again where it was. Your playlists, songs and settings stay.
- **At closing time:** stop the music, press the button at the side so the screen goes dark, and leave the tablet plugged in with the Wi-Fi on. Updates go on behind the dark screen. If the tablet is powered right off instead, a waiting update goes on when it's next turned on and MusicPlayer is opened.
- **Straight away:** stop the music, go to **Settings › About**, tap **Check now**, then **Update now**.
- **Update ready** at the top of the screen means one has been waiting for a couple of days, or needs a tap. Tap it to see what's new.
- An update waits while a phone is sending songs.
- **Settings › About** shows which version you have.
- After an update, or if the app crashed, the tablet sends a short report to whoever looks after it: the version, and what went wrong. (Only on a tablet with the song list key.)

---

## Getting the app

MusicPlayer is for Android tablets (Android 10 or newer) and is designed to be used sideways (landscape). It's free, with no adverts or tracking. The latest version is on this page's **Releases** section. A new tablet needs a few one-off steps, so ask whoever looks after the app to set it up.

---

## If something goes wrong

- **No sound:** check the tablet's own volume and the **VOLUME** slider, and that the speaker is connected.
- **A YouTube song won't play:** check the Wi-Fi. The app skips it after a few seconds and carries on.
- **New songs don't show up:** Library › **⟳**.
- **Phone page won't open:** the phone must be on the bar's Wi-Fi, not mobile data. If the tablet's address has changed, scan the QR code again. A VPN on the phone can also block it.
- **"The GitHub key has expired" in Fix song info:** the song list has stopped updating, but the music carries on with the list you have. Ask whoever set up the tablet to put a new key on.
- **Anything else:** close MusicPlayer and open it again. It carries on where it left off.
