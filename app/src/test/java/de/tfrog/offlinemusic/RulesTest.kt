package de.tfrog.offlinemusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private var ids = 0L

fun song(title: String, artist: String = "", album: String = "", albumId: Long = 0, track: Int = 0, folder: String = "Music", added: Long = 0, seconds: Long = 180) =
    Song(++ids, "$folder/$title.mp3", title, artist, album, albumId, track, seconds * 1000, added, 1000 + ids)

class RulesTest {
    @Test fun names() {
        assertEquals("Kite" to "Odd Meridian", Rules.names("Kite", "Odd Meridian", "x.mp3"))
        assertEquals("Zugvögel" to "Linden & Rauch", Rules.names("Linden & Rauch - Zugvögel", "<unknown>", "Linden & Rauch - Zugvögel.mp3"))
        assertEquals("Zugvögel" to "Linden & Rauch", Rules.names(null, null, "Linden & Rauch - Zugvögel.mp3"))
        assertEquals("Kite" to "Odd Meridian", Rules.names("Odd Meridian - Kite", "Odd Meridian", "x.mp3"))
        assertEquals("Kite" to "", Rules.names("07 - Kite", null, "07 - Kite.mp3"))
        assertEquals("Kite" to "Odd Meridian", Rules.names("07 - Odd Meridian - Kite", null, "x.mp3"))
        assertEquals("recording_07" to "", Rules.names("", "", "recording_07.mp3"))
        assertEquals("Self-Made" to "", Rules.names("Self-Made", null, "x.mp3"))
        assertEquals("Odd Meridian" to "Odd Meridian", Rules.names("Odd Meridian", "Odd Meridian", "x.mp3"))
    }

    @Test fun albumsThatAreOnlyFolders() {
        assertFalse(Rules.realAlbum("Download", "Download", false))
        assertFalse(Rules.realAlbum("Music", "Music", true))
        assertFalse(Rules.realAlbum("Loose songs", "Music/Loose songs", false))
        assertTrue(Rules.realAlbum("Slow Harbor", "Music/Slow Harbor", true))
        assertTrue(Rules.realAlbum("Slow Harbor", "Music/Haru", false))
        assertFalse(Rules.realAlbum("", "Music", true))
    }

    @Test fun quietFolders() {
        assertTrue(Rules.quiet("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio"))
        assertTrue(Rules.quiet("Recordings"))
        assertFalse(Rules.quiet("Music/Offline Music"))
        assertTrue(Rules.quiet("WhatsApp/Media/WhatsApp Audio"))
        assertTrue(Rules.quiet("1234-ABCD:Podcasts/Weekly"))
        assertFalse(Rules.quiet("Download"))
        assertFalse("bands may be called like that", Rules.quiet("Music/Signal"))
        assertFalse(Rules.quiet("1234-ABCD:Music/Alarms"))
    }

    @Test fun sorting() {
        val a = song("Älter", "Zed", added = 5)
        val b = song("bus", "anna", added = 9)
        val c = song("99 Doors", "", added = 7)
        val all = listOf(a, b, c)
        assertEquals(listOf(b, c, a), Rules.sorted(all, Sort.NEWEST))
        assertEquals(listOf(a, b, c), Rules.sorted(all, Sort.TITLE))
        assertEquals(listOf(b, a, c), Rules.sorted(all, Sort.ARTIST))
        assertEquals("A", Rules.letter("Älter"))
        assertEquals("#", Rules.letter("99 Doors"))
    }

    @Test fun searching() {
        val a = song("Night Bus", "Mio Hanare")
        val b = song("The Night", "Vanta Kid")
        val c = song("Echo", "Night Watch")
        val d = song("夜の線路", "Mio Hanare")
        val all = listOf(c, b, a, d)
        assertEquals(listOf(a, b, c), Rules.search(all, "night"))
        assertEquals(listOf(a), Rules.search(all, "mio NIGHT"))
        assertEquals(listOf(d), Rules.search(all, "線路"))
        assertEquals(emptyList<Song>(), Rules.search(all, "  "))
        assertEquals(1, Rules.search(listOf(song("Zugvögel")), "zugvogel").size)
    }

    @Test fun grouping() {
        val songs = listOf(song("Two", "Haru", "Slow Harbor", 4, 2), song("One", "Haru", "Slow Harbor", 4, 1), song("Mix", "A", "Hits", 5, 1), song("Mix 2", "B", "Hits", 5, 2), song("Loose", "haru"))
        val albums = Rules.albums(songs)
        assertEquals(listOf("Hits", "Slow Harbor"), albums.map { it.name })
        assertEquals(listOf("Various artists", "Haru"), albums.map { it.artist })
        assertEquals(listOf("One", "Two"), albums[1].songs.map { it.title })
        assertEquals(listOf(1, 1, 3), Rules.artists(songs).map { it.songs.size })
    }

    @Test fun times() {
        assertEquals("0:00", Rules.time(-5))
        assertEquals("3:07", Rules.time(187_900))
        assertEquals("1:02:09", Rules.time(3_729_000))
        assertEquals("No songs", Rules.summary(emptyList()))
        assertEquals("1 song, 3 min", Rules.summary(listOf(song("a"))))
        assertEquals("2 songs, 1 h 32 min", Rules.summary(listOf(song("a", seconds = 3600), song("b", seconds = 1920))))
    }

    @Test fun waveBars() {
        val bars = Waves.bars(doubleArrayOf(4.0, 1.0, 0.0), longArrayOf(4, 4, 0))
        assertEquals(1f, bars[0], .001f)
        assertEquals(.379f, bars[1], .001f)
        assertEquals(0f, bars[2], .001f)
        assertEquals(0f, Waves.bars(doubleArrayOf(0.0), longArrayOf(4))[0], 0f)
    }
}
