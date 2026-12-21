package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Track

/**
 * Playlists made from folders (decided 2026-12-21): every folder inside `Music/Playlists/` is a playlist named
 * after it, and its songs are whatever is in that folder (subfolders included) right now, so songs copied in later
 * join by themselves. The same folder name on the tablet and on an SD card is one playlist.
 */
object FolderPlaylists {

    /** Where playlist folders go, as Android's media list writes a song's folder (Track.folder starts with "/"). */
    const val TOP = "Music/Playlists"

    /** The playlist folder a song is in ("Christmas" for /Music/Playlists/Christmas/Classics), or null. */
    fun folderName(trackFolder: String): String? {
        val parts = trackFolder.trim('/').split('/')
        if (parts.size < 3 || !parts[0].equals("Music", ignoreCase = true) || !parts[1].equals("Playlists", ignoreCase = true)) return null
        return parts[2].trim().takeIf { it.isNotEmpty() }
    }

    /** Folder names compare without case, so "christmas" on the card joins "Christmas" on the tablet. */
    fun key(name: String): String = name.trim().lowercase()

    /**
     * The songs of every playlist folder, by [key], in folder then file-name order (so "01 - …" names play in
     * order). The display name is the first spelling met.
     */
    fun songsByFolder(library: List<Track>): Map<String, Folder> {
        val found = LinkedHashMap<String, Pair<String, MutableList<Track>>>()
        for (track in library) {
            if (track.isYouTube) continue
            val name = folderName(track.folder) ?: continue
            found.getOrPut(key(name)) { name to mutableListOf() }.second += track
        }
        return found.mapValues { (_, value) ->
            val (name, tracks) = value
            Folder(name, tracks.sortedWith(compareBy({ it.folder.lowercase() }, { it.fileName.lowercase() })).map { it.id })
        }
    }

    data class Folder(val name: String, val trackIds: List<String>)

    /**
     * Folders that need a playlist made: not made before (a folder playlist that was deleted stays in
     * [knownKeys], so it isn't made again).
     */
    fun toCreate(folders: Map<String, Folder>, knownKeys: Set<String>): List<Folder> =
        folders.filterKeys { it !in knownKeys }.values.sortedBy { it.name.lowercase() }

    /** A new folder playlist's name: the folder's, unless a playlist is already called that. */
    fun playlistName(folder: String, takenNames: Collection<String>): String {
        val taken = takenNames.mapTo(HashSet()) { it.trim().lowercase() }
        if (folder.lowercase() !in taken) return folder
        val withNote = "$folder (folder)"
        if (withNote.lowercase() !in taken) return withNote
        return generateSequence(2) { it + 1 }.map { "$folder (folder $it)" }.first { it.lowercase() !in taken }
    }
}
