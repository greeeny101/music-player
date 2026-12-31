# Genres for the song list

The MusicPlayer app's **Genres** panel lets staff skip a style of music ("No Hip-Hop tonight"). It only works well
if every song has **one genre from a short, fixed list**. This file is that list, for the playlist combiner
(`youtube-playlist-combiner`) to tag each song in `Combined_Playlist.json`.

Written 2026-12-21 as the starting list. **The combiner manages genres from now on** (decided 2026-12-21): it owns the
list and tags the songs, and the app takes the genre it's given. If the combiner's list changes, this file is out of
date; the combiner's own notes (`GENRES.md` in that project) are the reference.

**The app reads them since 2026-12-22** (database 10; see CLAUDE.md, Decisions log): the song list's genre wins for
songs in the list, and other tablet songs get their file's genre tag mapped onto the 19 with a copy of the combiner's
tag table (`library/Genres.kt`). If the combiner's list or table changes, copy the change into that file.

## The list (19 genres; Northern Soul since 0.9.16)

Use these names exactly: same spelling, capitals and `&`.

| Genre | What goes in it (examples) |
|---|---|
| Pop | Mainstream pop, teen pop, ballads, Europop, Britpop's poppier side, boy and girl bands |
| Rock | Classic rock, pop rock, soft rock, AOR, glam rock, folk rock, Britpop |
| Hard Rock & Metal | Hard rock, heavy metal, glam metal, nu metal (Guns N' Roses, AC/DC, Metallica) |
| Indie & Alternative | Alternative rock, grunge, indie rock and pop, post-punk revival (Nirvana, The Killers, Arctic Monkeys) |
| New Wave & Synth-pop | New wave, synth-pop, new romantic, electropop of the 80s (Depeche Mode, Duran Duran, A-ha) |
| Punk | Punk rock, pop punk (Sex Pistols, The Clash, Green Day, Blink-182) |
| Rock & Roll | 50s and early 60s rock and roll, rockabilly, doo-wop, surf (Elvis, Chuck Berry, Buddy Holly) |
| Soul & Motown | Soul, Motown, Philly soul (Marvin Gaye, The Supremes, Aretha Franklin) |
| Northern Soul | Only set by hand, for the songs chosen as northern soul (Frank Wilson, Dobie Gray). The tag "northern soul" still gives Soul & Motown |
| Funk & Disco | Funk, disco, boogie (Chic, Bee Gees' disco, Earth, Wind & Fire, Sister Sledge) |
| R&B | Contemporary R&B, new jack swing, neo soul (Usher, Destiny's Child, TLC) |
| Hip-Hop | Hip hop, rap, grime (Run-DMC, Eminem, 2Pac) |
| Dance & Electronic | Dance, house, eurodance, trance, techno, EDM, UK garage, drum and bass, big beat (Cascada, Faithless, Calvin Harris) |
| Reggae & Ska | Reggae, ska, 2 Tone, dancehall, lovers rock (Bob Marley, Madness, UB40) |
| Country & Folk | Country, country pop, bluegrass, folk, Americana (Dolly Parton, Johnny Cash, Shania Twain) |
| Blues | Blues, blues rock where blues is the main style (B.B. King, John Lee Hooker) |
| Jazz & Swing | Jazz, swing, big band, crooners and traditional pop (Frank Sinatra, Dean Martin, Ella Fitzgerald) |
| Party & Novelty | Novelty, party and dance-routine songs, comedy songs (Black Lace, Agadoo, Cha Cha Slide, Macarena) |
| Film & TV | Film and TV themes and soundtrack pieces that aren't pop songs (Star Wars, Mission: Impossible) |

Leave the genre out (`null`) when nothing fits well. The app then counts the song as having no genre: it still
plays, and can't be skipped by genre.

## In Combined_Playlist.json

Add two fields to each song, next to `year` and `year_source`:

```json
"genre": "New Wave & Synth-pop",
"genre_source": "musicbrainz"
```

- `genre`: one name from the list above, or `null`.
- `genre_source`: where it came from: `musicbrainz`, `deezer`, `manual` (a correction by hand), or `null`.
- Never put `/`, `,`, `;` or `|` in a genre: the app splits genre tags on those.

## How to choose (suggested)

1. **MusicBrainz first.** Its genres are voted on by users and are much finer than Deezer's. Collect the genres
   (and tags that are known genres) of the **recording**, then its **release group**, then the **artist**, with
   their vote counts. Map each one onto the list with a lookup table (for example "synth-pop", "new wave",
   "new romantic" → New Wave & Synth-pop; "grunge", "britpop" → see the table above).
2. **Pick the best-supported genre**, the most votes after mapping. On a tie, prefer the more specific genre: every
   genre beats **Rock**, and Rock beats **Pop**, because those two are what everything falls back to.
3. **Deezer only as a fallback**, when MusicBrainz has nothing. Deezer's album genres are broad: about 44% of the
   list's songs come out as "Pop" and 22% as "Rock". Its "Films/Games" means the album is a soundtrack, not that
   the song is a theme. A rough mapping: Pop → Pop; Rock → Rock; Alternative, Indie Rock, Indie Pop → Indie &
   Alternative; Dance, Electro, Techno/House, Trance → Dance & Electronic; Rap/Hip Hop → Hip-Hop; R&B → R&B;
   Soul & Funk → Soul & Motown; Disco → Funk & Disco; Metal, Hard Rock → Hard Rock & Metal; Reggae → Reggae & Ska;
   Country, Folk → Country & Folk; Jazz → Jazz & Swing; Blues → Blues; Rock & Roll/Rockabilly → Rock & Roll;
   Comedy → Party & Novelty. Leave Films/Games, International Pop and Singer & Songwriter to MusicBrainz, or `null`.
4. **Corrections by hand** (in the combiner's corrections file) win over both, with `genre_source: "manual"`.

The report could list songs whose genre came from Deezer or is `null`, for checking.

## In the app (not built yet)

The app doesn't read a genre from the song list yet. When it does (a database change):
- YouTube songs from the song list get the list's genre, so the Genres panel can skip them too. Today they have none.
- Tablet songs could take the list's genre too. Which should win, the list or the file's own genre tag, is still
  to be decided.
