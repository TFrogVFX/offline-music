package de.tfrog.offlinemusic

import androidx.compose.runtime.Immutable

/** The library as the screens show it: hidden folders left out, sorted, with favorites and playlists filled in. */
@Immutable
class Shelf(
    val allowed: Boolean = true,
    val loaded: Boolean = false,
    val songs: List<Song> = emptyList(),
    val byId: Map<Long, Song> = emptyMap(),         // all songs, hidden ones too
    val favorites: Set<Long> = emptySet(),
    val mixes: List<Mix> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val data: Data = Data(),
) {
    val hidden get() = byId.size - songs.size

    companion object {
        private const val SHORT = 30_000L

        fun build(lib: Library.State, data: Data): Shelf {
            fun shown(folder: String) = data.folders[folder] ?: !Rules.quiet(folder)
            val folders = lib.songs.groupingBy { it.folder }.eachCount().map { (path, n) -> Folder(path, n, shown(path)) }.sortedBy { Rules.fold(it.path) }
            val on = folders.filter { it.shown }.map { it.path }.toSet()
            val visible = lib.songs.filter { it.folder in on && !(data.hideShort && it.duration in 1 until SHORT) }

            val byPath = lib.songs.associateBy { it.path }
            val byName = lib.songs.associateBy { Ref.nameOf(it.title, it.artist, it.duration) }
            fun find(list: List<Ref>) = list.mapNotNull { byPath[it.path] ?: byName[it.name] }.distinctBy { it.id }

            val favorites = find(data.favorites)
            val most = visible.mapNotNull { s -> data.plays[s.path]?.let { s to it } }.filter { it.second.count > 1 }
                .sortedWith(compareByDescending<Pair<Song, Plays>> { it.second.count }.thenByDescending { it.second.last }).take(50).map { it.first }
            return Shelf(
                allowed = lib.allowed,
                loaded = lib.loaded,
                songs = Rules.sorted(visible, data.sort),
                byId = lib.songs.associateBy { it.id },
                favorites = favorites.map { it.id }.toSet(),
                mixes = buildList {
                    add(Mix(Mix.FAVORITES, "Favorites", favorites))
                    if (visible.isNotEmpty()) add(Mix(Mix.RECENT, "Recently added", Rules.sorted(visible, Sort.NEWEST).take(50)))
                    if (most.isNotEmpty()) add(Mix(Mix.MOST, "Most played", most))
                    data.playlists.sortedBy { Rules.fold(it.name) }.forEach { add(Mix(it.id, it.name, find(it.songs))) }
                },
                albums = Rules.albums(visible),
                artists = Rules.artists(visible),
                folders = folders,
                data = data,
            )
        }
    }
}
