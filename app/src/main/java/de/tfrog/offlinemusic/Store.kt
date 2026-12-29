package de.tfrog.offlinemusic

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Theme(val label: String) { SYSTEM("System"), DARK("Dark"), LIGHT("Light") }

enum class Sort(val label: String) { NEWEST("Newest"), TITLE("Title"), ARTIST("Artist") }

/** A song as it is remembered in favorites and playlists. Found again by its place, or by its name if it was moved. */
data class Ref(val path: String, val title: String, val artist: String, val duration: Long) {
    val name get() = nameOf(title, artist, duration)

    companion object {
        fun of(s: Song) = Ref(s.path, s.title, s.artist, s.duration)
        fun nameOf(title: String, artist: String, duration: Long) = "${Rules.fold(title)}|${Rules.fold(artist)}|${(duration + 500) / 1000}"
    }
}

data class Playlist(val id: Long, val name: String, val songs: List<Ref> = emptyList())

data class Plays(val count: Int, val last: Long)

/** Everything the app remembers. */
data class Data(
    val favorites: List<Ref> = emptyList(),             // newest first
    val playlists: List<Playlist> = emptyList(),
    val plays: Map<String, Plays> = emptyMap(),         // by path
    val sort: Sort = Sort.NEWEST,
    val theme: Theme = Theme.SYSTEM,
    val color: Int? = null,                             // null = from the cover
    val folders: Map<String, Boolean> = emptyMap(),     // folders the user turned on or off
    val hideShort: Boolean = true,
) {
    fun toggleFavorite(r: Ref): Data {
        val rest = favorites.filterNot { it.path == r.path || it.name == r.name }
        return copy(favorites = if (rest.size < favorites.size) rest else listOf(r) + favorites)
    }

    fun isFavorite(r: Ref): Boolean = favorites.any { it.path == r.path || it.name == r.name }

    fun change(id: Long, f: (Playlist) -> Playlist): Data = copy(playlists = playlists.map { if (it.id == id) f(it) else it })

    fun newId(): Long = (playlists.maxOfOrNull { it.id } ?: 0) + 1

    fun played(path: String, now: Long): Data = copy(plays = plays + (path to Plays((plays[path]?.count ?: 0) + 1, now)))

    /** Adds what a backup has and this phone doesn't. Nothing is lost or doubled. */
    fun merge(b: Data): Data {
        val fav = favorites.map { it.name }.toSet()
        var out = copy(
            favorites = favorites + b.favorites.filter { it.name !in fav },
            plays = b.plays + plays.mapValues { (k, v) -> b.plays[k]?.let { if (it.count > v.count) it else v } ?: v },
        )
        for (p in b.playlists) {
            val own = out.playlists.firstOrNull { it.name == p.name }
            out = if (own == null) out.copy(playlists = out.playlists + p.copy(id = out.newId()))
            else own.songs.map { it.name }.toSet().let { has -> out.change(own.id) { o -> o.copy(songs = o.songs + p.songs.filter { it.name !in has }) } }
        }
        return out
    }

    fun json(): String = JSONObject().apply {
        put("app", "Offline Music")
        put("version", 1)
        put("favorites", refs(favorites))
        put("playlists", JSONArray().also { a -> playlists.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("songs", refs(it.songs))) } })
        put("plays", JSONObject().also { o -> plays.forEach { (k, v) -> o.put(k, JSONArray().put(v.count).put(v.last)) } })
        put("sort", sort.name)
        put("theme", theme.name)
        color?.let { put("color", it) }
        put("folders", JSONObject().also { o -> folders.forEach { (k, v) -> o.put(k, v) } })
        put("hideShort", hideShort)
    }.toString()

    companion object {
        private fun refs(list: List<Ref>) = JSONArray().also { a ->
            list.forEach { a.put(JSONObject().put("path", it.path).put("title", it.title).put("artist", it.artist).put("ms", it.duration)) }
        }

        private fun refs(a: JSONArray?): List<Ref> = objects(a).map { Ref(it.optString("path"), it.optString("title"), it.optString("artist"), it.optLong("ms")) }

        private fun objects(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }

        /** Throws if [text] isn't a file of this app. */
        fun parse(text: String): Data {
            val o = JSONObject(text)
            require(o.has("favorites") && o.has("playlists")) { "not an Offline Music file" }
            val plays = o.optJSONObject("plays") ?: JSONObject()
            val folders = o.optJSONObject("folders") ?: JSONObject()
            return Data(
                favorites = refs(o.optJSONArray("favorites")),
                playlists = objects(o.optJSONArray("playlists")).map { Playlist(it.getLong("id"), it.getString("name"), refs(it.optJSONArray("songs"))) },
                plays = plays.keys().asSequence().associateWith { k -> plays.getJSONArray(k).let { Plays(it.getInt(0), it.getLong(1)) } },
                sort = Sort.entries.firstOrNull { it.name == o.optString("sort") } ?: Sort.NEWEST,
                theme = Theme.entries.firstOrNull { it.name == o.optString("theme") } ?: Theme.SYSTEM,
                color = if (o.has("color")) o.getInt("color") else null,
                folders = folders.keys().asSequence().associateWith { folders.getBoolean(it) },
                hideShort = o.optBoolean("hideShort", true),
            )
        }
    }
}

/** Keeps [Data] in a small file inside the app. */
class Store(private val file: File, scope: CoroutineScope) {
    private val state = MutableStateFlow(load())
    val data: StateFlow<Data> = state.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            state.drop(1).collectLatest {
                delay(300)
                save()
            }
        }
    }

    fun change(f: (Data) -> Data) = state.update(f)

    @Synchronized
    fun save() {
        val tmp = File(file.path + ".new")
        runCatching {
            tmp.writeText(state.value.json())
            check(tmp.renameTo(file))
        }.onFailure { Log.e("Store", "can't save", it) }
    }

    private fun load(): Data = if (!file.exists()) Data() else runCatching { Data.parse(file.readText()) }.getOrElse {
        Log.e("Store", "can't read, kept as .broken", it)
        file.copyTo(File(file.path + ".broken"), overwrite = true)
        Data()
    }
}
