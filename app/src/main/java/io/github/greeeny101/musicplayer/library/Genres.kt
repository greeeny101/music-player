package io.github.greeeny101.musicplayer.library

/**
 * The 19 genres every song is put into (decided 2026-12-22; Northern Soul since 0.9.16). **The companion project youtube-playlist-combiner
 * owns this list and the tag table below** (its GENRES.md and `_GENRE_TAGS` / `DZ_GENRE` /
 * `genre_of_tag()` in combine_playlists.py): change them there first, then copy the change here.
 *
 * Songs in the owner's song list get the list's genre. Other tablet songs get their file's genre tag mapped
 * onto the list with the combiner's table ([fromTag]); a tag that fits none gives no genre. A genre set by
 * hand in the app wins over both.
 *
 * Northern Soul is only given by hand (in the companion or the app): its MusicBrainz tag still means Soul & Motown.
 */
object Genres {

    /** In the combiner's order, which is also the order the Genres panel shows them in. */
    val LIST = listOf(
        "Pop", "Rock", "Hard Rock & Metal", "Indie & Alternative", "New Wave & Synth-pop", "Punk", "Rock & Roll",
        "Soul & Motown", "Northern Soul", "Funk & Disco", "R&B", "Hip-Hop", "Dance & Electronic", "Reggae & Ska",
        "Country & Folk", "Blues", "Jazz & Swing", "Party & Novelty", "Film & TV",
    )

    /** Copied from the combiner's `_GENRE_TAGS` (2026-12-22): MusicBrainz genres and tags for each genre. */
    private val TAGS = mapOf(
        "Pop" to "pop, dance-pop, europop, teen pop, bubblegum pop, bubblegum, ballad, pop ballad, adult contemporary, " +
            "boy band, girl group, sophisti-pop, latin pop, piano pop, chamber pop, sunshine pop, baroque pop, " +
            "brill building, operatic pop, soft pop, swedish pop, vocal pop, pop soul, christmas music",
        "Rock" to "rock, pop rock, soft rock, classic rock, album rock, aor, arena rock, glam rock, glam, folk rock, " +
            "psychedelic rock, progressive rock, art rock, blues rock, southern rock, heartland rock, roots rock, " +
            "beat music, beat, merseybeat, british invasion, garage rock, yacht rock, rock ballad, power ballad, " +
            "power pop, piano rock, stadium rock, britpop, symphonic rock, celtic rock, pub rock, acoustic rock, " +
            "jazz rock, christian rock, comedy rock",
        "Hard Rock & Metal" to "hard rock, heavy metal, metal, glam metal, hair metal, nu metal, thrash metal, " +
            "alternative metal, rap metal, speed metal, nwobhm, new wave of british heavy metal, " +
            "power metal, industrial metal, stoner rock, symphonic metal, metalcore, groove metal, " +
            "progressive metal, gothic metal, sleaze rock, funk metal",
        "Indie & Alternative" to "alternative rock, alternative, indie rock, indie pop, indie, grunge, post-grunge, " +
            "post-punk revival, garage rock revival, post-punk, shoegaze, dream pop, emo, " +
            "alternative pop, art pop, madchester, baggy, noise rock, post-rock, alternative dance, " +
            "indietronica, neo-psychedelia, college rock, jangle pop, gothic rock, post-britpop, " +
            "industrial rock, industrial, dance-punk, noise pop, math rock, experimental rock, " +
            "lo-fi, indie folk",
        "New Wave & Synth-pop" to "new wave, synth-pop, synthpop, new romantic, minimal synth, darkwave, dark wave, " +
            "coldwave",
        "Punk" to "punk, punk rock, pop punk, hardcore punk, ska punk, skate punk, oi, celtic punk, proto-punk, " +
            "emo pop, melodic hardcore, new york punk, anarcho-punk",
        "Rock & Roll" to "rock and roll, rock & roll, rock 'n' roll, rock'n'roll, rock n roll, rockabilly, doo-wop, " +
            "doo wop, surf rock, surf, instrumental rock, skiffle, teen idol",
        "Soul & Motown" to "soul, motown, northern soul, philly soul, philadelphia soul, southern soul, deep soul, " +
            "blue-eyed soul, smooth soul, retro soul, classic soul, gospel, chicago soul, memphis soul, " +
            "psychedelic soul",
        "Funk & Disco" to "funk, disco, boogie, post-disco, nu-disco, nu disco, euro-disco, eurodisco, euro disco, " +
            "p-funk, jazz-funk, electro-funk, electro funk, funk rock",
        "R&B" to "contemporary r&b, new jack swing, neo soul, neo-soul, quiet storm, urban contemporary, " +
            "alternative r&b",
        "Hip-Hop" to "hip hop, hip-hop, rap, pop rap, gangsta rap, east coast hip hop, west coast hip hop, " +
            "southern hip hop, trap, grime, conscious hip hop, hardcore hip hop, g-funk, crunk, dirty south, " +
            "uk hip hop, boom bap, jazz rap, golden age hip hop, old school hip hop, miami bass, " +
            "comedy hip hop, political hip hop, emo rap, cloud rap, drill, uk drill",
        "Dance & Electronic" to "dance, electronic, house, eurodance, euro dance, euro-dance, trance, techno, edm, " +
            "electro house, progressive house, uk garage, 2-step, garage, drum and bass, " +
            "drum & bass, drum n bass, jungle, big beat, electronica, electro, acid house, " +
            "deep house, hard house, vocal house, vocal trance, uplifting trance, progressive trance, " +
            "hardcore, happy hardcore, breakbeat, breaks, dubstep, future house, tropical house, " +
            "bass house, club, italo dance, hands up, eurotrance, euro house, hi-nrg, hi nrg, " +
            "italo-disco, italo disco, ambient, trip hop, downtempo, synthwave, garage house, " +
            "french house, filter house, speed garage, bassline, electroclash, moombahton, " +
            "big room house, big room, complextro, electro swing, rave, freestyle, hip house, " +
            "dance music, electronic dance music, uk funky, chill out, chillout, balearic, " +
            "hardstyle, gabber",
        "Reggae & Ska" to "reggae, ska, 2 tone, two-tone, 2-tone, dancehall, lovers rock, roots reggae, dub, rocksteady, " +
            "reggae fusion, pop reggae, ska revival",
        "Country & Folk" to "country, country pop, bluegrass, folk, americana, alt-country, outlaw country, " +
            "contemporary country, country rock, honky tonk, nashville sound, bro-country, " +
            "traditional country, celtic, irish folk, contemporary folk, folk pop, sea shanty, " +
            "sea shanties, country and western, western swing",
        "Blues" to "blues, electric blues, chicago blues, delta blues, texas blues, british blues, piano blues",
        "Jazz & Swing" to "jazz, swing, big band, vocal jazz, traditional pop, crooner, easy listening, lounge, " +
            "bossa nova, smooth jazz, jazz pop, exotica",
        "Party & Novelty" to "novelty, comedy, parody, party, novelty song, humour, humor, football chant, " +
            "children's music, line dance",
        "Film & TV" to "film score, tv theme, television music, theme, video game music, film music",
    )

    /**
     * Copied from the combiner's `DZ_GENRE`: Deezer's genre names, which taggers (and SoulSync) often write into
     * files. Ones with a "/" are split by [fromTag] anyway, so only the halves need to be here.
     */
    private val DEEZER = mapOf(
        "soul & funk" to "Soul & Motown", "old school soul" to "Soul & Motown", "east coast" to "Hip-Hop",
        "west coast" to "Hip-Hop", "ragga" to "Reggae & Ska", "alternative country" to "Country & Folk",
        "electro pop" to "Dance & Electronic", "electro rock" to "Dance & Electronic",
    )

    private val byTag: Map<String, String> = buildMap {
        for ((genre, names) in TAGS) for (name in names.split(',')) name.trim().takeIf { it.isNotEmpty() }?.let { put(norm(it), genre) }
        for ((name, genre) in DEEZER) putIfAbsent(norm(name), genre)
        // The list's own names, e.g. a file the combiner or SoulSync tagged "New Wave & Synth-pop".
        for (genre in LIST) put(norm(genre), genre)
    }

    /** Lower case, with hyphens, dots and underscores as spaces ("Dance.Pop" and "dance-pop" are the same). */
    private fun norm(text: String): String =
        text.lowercase().replace('–', '-').replace(Regex("[-._]"), " ").replace(Regex("""\s+"""), " ").trim()

    /**
     * One part of a tag ("Dance Pop", "hip-hop", "R&B") as a list genre, or null. [year] matters for two, as in
     * the combiner: R&B before 1975 is what became soul, and electropop before 1990 is synth-pop.
     */
    fun ofTag(part: String, year: Int?): String? {
        val t = norm(part)
        if (t.isEmpty()) return null
        if (t == "r&b" || t == "rnb" || t == "rhythm and blues" || t == "rhythm & blues") {
            return if (year != null && year < 1975) "Soul & Motown" else "R&B"
        }
        if (t == "electropop") return if (year != null && year < 1990) "New Wave & Synth-pop" else "Pop"
        return byTag[t] ?: byTag[t.replace(" ", "")]
    }

    /**
     * A file's genre tag as one of the 19, or null if nothing in it fits. A tag with several genres
     * ("Dance.Pop,Rock,Slow,80s") gives the first that fits.
     */
    fun fromTag(tag: String?, year: Int?): String? {
        if (tag.isNullOrBlank()) return null
        ofTag(tag, year)?.let { return it }
        return tag.split(',', ';', '/', '|', '\\', '\u0000').firstNotNullOfOrNull { ofTag(it, year) }
    }

    /** The Genres panel's and the Set genre dialog's order: the 19, then any other name (an old hand-set one). */
    fun ordered(names: Collection<String>): List<String> {
        val extra = names.filter { it !in LIST }.distinct().sortedBy { it.lowercase() }
        return LIST + extra
    }
}
