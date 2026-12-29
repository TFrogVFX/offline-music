package de.tfrog.offlinemusic

import java.text.Normalizer
import java.util.Locale

/** How songs are named, sorted, found and grouped. No Android in here, so it can be tested on any computer. */
object Rules {
    private val UNKNOWN = setOf("", "<unknown>", "unknown", "unknown artist", "unknown album")
    private val DASH = Regex("""^(.{1,80}?)\s+[-–—]\s+(.+)$""")
    private val MARKS = Regex("\\p{Mn}+")
    private val PLAIN_FOLDERS = setOf("music", "musik", "download", "downloads", "offline music")
    private val QUIET = setOf(
        "android", "miui", "signal", "ringtones", "notifications", "alarms", "recordings", "voice recorder", "sound recorder", "voicerecorder", "call", "callrecordings",
        "call recordings", "audiobooks", "podcasts",
    )

    fun known(s: String?): String = s?.trim().orEmpty().let { if (it.lowercase(Locale.ROOT) in UNKNOWN) "" else it }

    /** Title and artist. Files without tags are often called "Artist - Title.mp3". */
    fun names(title: String?, artist: String?, file: String): Pair<String, String> {
        val t = known(title).ifEmpty { file.substringBeforeLast('.').trim() }.ifEmpty { file }
        val a = known(artist)
        if (a.isNotEmpty()) {
            val rest = t.removePrefix("$a - ").removePrefix("$a – ").trim()
            return rest.ifEmpty { t } to a
        }
        val m = DASH.find(t) ?: return t to ""
        val (first, second) = m.destructured
        if (first.all(Char::isDigit)) return names(second, "", second).let { it.first to it.second }
        return second.trim() to first.trim()
    }

    /**
     * Android uses the folder name as the album when a file has none. That would put every loose song into an
     * album called "Download", so such albums are dropped again.
     */
    fun realAlbum(album: String, folder: String, anyTrackNumber: Boolean): Boolean {
        if (album.isEmpty()) return false
        val last = folder.substringAfterLast('/')
        if (!album.equals(last, ignoreCase = true)) return true
        return last.lowercase(Locale.ROOT) !in PLAIN_FOLDERS && anyTrackNumber
    }

    /** Folders that are hidden until the user turns them on: voice messages, ringtones and the like. Never anything inside Music or Download. */
    fun quiet(folder: String): Boolean {
        val top = folder.substringAfter(':').substringBefore('/').lowercase(Locale.ROOT)
        return top in QUIET || top.startsWith("whatsapp") || top.startsWith("telegram")
    }

    /** For comparing: small letters, no accents. */
    fun fold(s: String): String = MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

    fun sorted(songs: List<Song>, by: Sort): List<Song> = when (by) {
        Sort.NEWEST -> songs.sortedWith(compareByDescending<Song> { it.added }.thenBy { fold(it.title) })
        Sort.TITLE -> songs.map { fold(it.title) to it }.sortedWith(compareBy({ rank(it.first) }, { it.first })).map { it.second }
        Sort.ARTIST -> songs.map { Triple(fold(it.artist), fold(it.title), it) }
            .sortedWith(compareBy({ it.first.isEmpty() }, { rank(it.first) }, { it.first }, { it.second })).map { it.third }
    }

    /** Letters first, then numbers and signs. */
    private fun rank(s: String) = if (s.firstOrNull()?.isLetter() == true) 0 else 1

    /** The sign that stands for a name in the fast scroller. */
    fun letter(name: String): String {
        val c = fold(name).firstOrNull() ?: return "#"
        return if (c.isLetter()) c.uppercase() else "#"
    }

    fun search(songs: List<Song>, query: String): List<Song> {
        val words = fold(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val whole = words.joinToString(" ")
        return songs.mapNotNull { s ->
            val title = fold(s.title)
            val all = "$title ${fold(s.artist)} ${fold(s.album)}"
            if (words.any { it !in all }) return@mapNotNull null
            val score = when {
                title.startsWith(whole) -> 0
                " $whole" in " $title" -> 1
                whole in title -> 2
                else -> 3
            }
            Triple(score, title, s)
        }.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
    }

    fun albums(songs: List<Song>): List<Album> = songs.filter { it.album.isNotEmpty() }.groupBy { it.albumId }.map { (id, list) ->
        val artists = list.map { it.artist }.filter { it.isNotEmpty() }.distinct()
        Album(id, list.first().album, artists.singleOrNull() ?: if (artists.isEmpty()) "" else "Various artists",
            list.sortedWith(compareBy({ it.track }, { fold(it.title) })))
    }.sortedBy { fold(it.name) }

    fun artists(songs: List<Song>): List<Artist> = songs.filter { it.artist.isNotEmpty() }.groupBy { fold(it.artist) }
        .map { (_, list) -> Artist(list.first().artist, list.sortedBy { fold(it.title) }) }
        .sortedWith(compareBy({ rank(fold(it.name)) }, { fold(it.name) }))

    /** 3:07 or 1:02:09 */
    fun time(ms: Long): String {
        val s = (ms.coerceAtLeast(0) / 1000)
        return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
    }

    /** 24 songs, 1 h 32 min */
    fun summary(songs: List<Song>): String {
        val min = (songs.sumOf { it.duration } + 30_000) / 60_000
        val length = when {
            songs.isEmpty() -> return "No songs"
            min < 1 -> "under a minute"
            min < 60 -> "$min min"
            min % 60 == 0L -> "${min / 60} h"
            else -> "${min / 60} h ${min % 60} min"
        }
        return "${count(songs.size)}, $length"
    }

    fun count(n: Int, what: String = "song"): String = if (n == 1) "1 $what" else "$n ${what}s"
}
