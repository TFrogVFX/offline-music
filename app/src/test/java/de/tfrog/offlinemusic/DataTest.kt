package de.tfrog.offlinemusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DataTest {
    private val echo = song("Echo", "Vanta Kid", folder = "Music/A", added = 3)
    private val kite = song("Kite", "Odd Meridian", folder = "Music/B", added = 2)
    private val slam = song("Door Slam", "", folder = "Music/B", added = 1, seconds = 4)
    private val note = song("Voice", "", folder = "WhatsApp Audio", added = 9)
    private val library = Library.State(allowed = true, loaded = true, songs = listOf(echo, kite, slam, note))

    @Test fun writtenAndReadAgain() {
        val d = Data(
            favorites = listOf(Ref.of(echo)), playlists = listOf(Playlist(3, "Späti „nachts“", listOf(Ref.of(kite), Ref.of(echo)))),
            plays = mapOf(echo.path to Plays(4, 99)), sort = Sort.TITLE, theme = Theme.DARK, color = 0xFF2456B8.toInt(), folders = mapOf("Music/B" to false), hideShort = false,
        )
        assertEquals(d, Data.parse(d.json()))
        assertEquals(Data(), Data.parse(Data().json()))
        assertThrows(Exception::class.java) { Data.parse("{\"hello\":1}") }
        assertThrows(Exception::class.java) { Data.parse("not json") }
    }

    @Test fun favorites() {
        val d = Data().toggleFavorite(Ref.of(echo)).toggleFavorite(Ref.of(kite))
        assertEquals(listOf("Kite", "Echo"), d.favorites.map { it.title })
        assertTrue(d.isFavorite(Ref.of(echo)))
        assertTrue("found again after moving the file", d.isFavorite(Ref.of(echo.copy(path = "Download/Echo.mp3"))))
        assertFalse(d.toggleFavorite(Ref.of(echo.copy(path = "Download/Echo.mp3"))).isFavorite(Ref.of(echo)))
    }

    @Test fun backupAddsButNeverDoubles() {
        val phone = Data(favorites = listOf(Ref.of(echo)), playlists = listOf(Playlist(1, "Run", listOf(Ref.of(echo)))), plays = mapOf("a" to Plays(5, 1)))
        val backup = Data(
            favorites = listOf(Ref.of(kite), Ref.of(echo)), playlists = listOf(Playlist(1, "Run", listOf(Ref.of(echo), Ref.of(kite))), Playlist(2, "Rain", listOf(Ref.of(kite)))),
            plays = mapOf("a" to Plays(2, 9), "b" to Plays(1, 1)), theme = Theme.LIGHT,
        )
        val m = phone.merge(backup)
        assertEquals(listOf("Echo", "Kite"), m.favorites.map { it.title })
        assertEquals(listOf("Run", "Rain"), m.playlists.map { it.name })
        assertEquals(listOf(2, 1), m.playlists.map { it.songs.size })
        assertEquals(2, m.playlists.map { it.id }.toSet().size)
        assertEquals(5, m.plays["a"]!!.count)
        assertEquals(1, m.plays["b"]!!.count)
        assertEquals("settings of the phone stay", Theme.SYSTEM, m.theme)
        assertEquals(m, m.merge(backup))
    }

    @Test fun shelf() {
        val s = Shelf.build(library, Data(favorites = listOf(Ref.of(kite)), playlists = listOf(Playlist(1, "Run", listOf(Ref.of(kite), Ref("gone.mp3", "Gone", "", 1), Ref.of(kite))))))
        assertEquals("voice messages and very short files are hidden", listOf(echo, kite), s.songs)
        assertEquals(2, s.hidden)
        assertEquals(setOf(kite.id), s.favorites)
        assertEquals(listOf("Favorites", "Recently added", "Run"), s.mixes.map { it.name })
        assertEquals("missing songs are left out, doubles too", listOf(kite), s.mixes.last().songs)
        assertEquals(listOf("Music/A" to true, "Music/B" to true, "WhatsApp Audio" to false), s.folders.map { it.path to it.shown })

        val all = Shelf.build(library, Data(folders = mapOf("WhatsApp Audio" to true, "Music/A" to false), hideShort = false))
        assertEquals(listOf(note, kite, slam), all.songs)
        assertEquals("favorites work for hidden songs", setOf(echo.id), Shelf.build(library, Data(favorites = listOf(Ref.of(echo)), folders = mapOf("Music/A" to false))).favorites)
    }

    @Test fun mostPlayed() {
        val s = Shelf.build(library, Data(plays = mapOf(echo.path to Plays(2, 5), kite.path to Plays(7, 1), slam.path to Plays(9, 1))))
        assertEquals(listOf(kite, echo), s.mixes.first { it.id == Mix.MOST }.songs)
    }
}
