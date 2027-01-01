package com.marco.mlradio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongTitleTest {

    @Test
    fun splitsArtistAndTitle() {
        assertEquals(SongTitle("Dua Lipa", "Levitating"), SongTitle.parse("  Dua Lipa  -  Levitating "))
        assertEquals(SongTitle("Jovanotti", "L'ombelico del mondo"), SongTitle.parse("Jovanotti – L'ombelico del mondo"))
        // il trattino dentro una parola non separa
        assertEquals(SongTitle("Jay-Z", "99 Problems"), SongTitle.parse("Jay-Z - 99 Problems"))
    }

    @Test
    fun programmeNamesAreNotSearched() {
        val p = SongTitle.parse("Il giornale del mattino")
        assertEquals("", p.artist)
        assertEquals("Il giornale del mattino", p.title)
        assertFalse(p.searchable)
        assertFalse(SongTitle.parse("Notizie - ").searchable)
    }

    @Test
    fun queryDropsGuestsAndBrackets() {
        assertEquals("Calvin Harris One Kiss", SongTitle.parse("Calvin Harris feat. Dua Lipa - One Kiss (Radio Edit)").query())
        assertEquals("Ricchi e Poveri Mamma Maria", SongTitle.parse("Ricchi e Poveri - Mamma Maria").query())
    }

    @Test
    fun matchesTheSameSongWrittenDifferently() {
        val s = SongTitle.parse("DUA LIPA - LEVITATING (Radio Edit)")
        assertTrue(s.matches("Dua Lipa", "Levitating (feat. DaBaby)"))
        assertTrue(SongTitle.parse("Beyonce - Halo").matches("Beyoncé", "Halo"))
        assertTrue(SongTitle.parse("AC/DC - Back In Black").matches("AC/DC", "Back in Black - 2010 Remaster"))
        assertTrue(SongTitle.parse("Måneskin - Zitti E Buoni").matches("Maneskin", "ZITTI E BUONI"))
        // alcune radio mandano prima il titolo
        assertTrue(SongTitle.parse("Zitti e buoni - Maneskin").matches("Måneskin", "ZITTI E BUONI"))
    }

    @Test
    fun rejectsOtherSongs() {
        val s = SongTitle.parse("Dua Lipa - Levitating")
        assertFalse(s.matches("Dua Lipa", "Physical"))
        assertFalse(s.matches("Karaoke Band", "Levitating"))
        assertFalse(SongTitle.parse("Sia - Alive").matches("Sia", "Alive and Kicking Tonight"))
    }

    @Test
    fun readsCoversFromDeezerAndItunes() {
        val s = SongTitle.parse("Dua Lipa - Levitating")
        val deezer = """{"data":[
            {"title":"Levitating","artist":{"name":"Cover Kings"},"album":{"cover_xl":"https://x/no.jpg"}},
            {"title":"Levitating","artist":{"name":"Dua Lipa"},"album":{"cover_xl":"","cover_big":"https://x/si.jpg"}}]}"""
        assertEquals("https://x/si.jpg", SongCovers.fromDeezer(deezer, s))
        assertNull(SongCovers.fromDeezer("""{"error":{"code":4}}""", s))
        val itunes = """{"results":[{"trackName":"Levitating","artistName":"Dua Lipa",
            "artworkUrl100":"https://x/a/100x100bb.jpg"}]}"""
        assertEquals("https://x/a/800x800bb.jpg", SongCovers.fromItunes(itunes, s))
    }
}
