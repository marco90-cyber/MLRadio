package com.marco.mlradio.audio

import com.marco.mlradio.data.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSearchTest {
    private fun st(name: String, cc: String = "IT") = Station(uuid = "$name-$cc", name = name, url = "http://x", countryCode = cc)
    private fun names(l: List<Station>) = l.map { it.name + if (it.countryCode == "IT") "" else " (${it.countryCode})" }

    @Test
    fun favouritesComeFirst() {
        val known = AutoSearch.known("deejay", listOf(st("Radio Italia"), st("Deejay 80"), st("Radio Deejay")))
        assertEquals(listOf("Radio Deejay", "Deejay 80"), names(known))
        val all = AutoSearch.merge("deejay", known, listOf(st("Deejay Time"), st("Deejay", "GR"), st("Deejay 80")), "IT")
        assertEquals(listOf("Radio Deejay", "Deejay 80", "Deejay Time", "Deejay (GR)"), names(all))
    }

    @Test
    fun exactNameAtHomeBeatsAFavouriteThatOnlyContainsIt() {
        val known = AutoSearch.known("radio 105", listOf(st("105 Classics")))
        val all = AutoSearch.merge("radio 105", known, listOf(st("Radio 105", "ES"), st("Radio 105")), "IT")
        assertEquals(listOf("Radio 105", "105 Classics", "Radio 105 (ES)"), names(all))
    }

    @Test
    fun theWordRadioAloneMatchesNothingKnown() {
        assertTrue(AutoSearch.known("radio", listOf(st("Radio Italia"))).isEmpty())
        assertTrue(AutoSearch.known("  ", listOf(st("Radio Italia"))).isEmpty())
        assertEquals("deejay", AutoSearch.withoutRadio("Radio Deejay"))
    }

    @Test
    fun mediaIdsRememberTheirList() {
        val id = StationItems.mediaId("rr|IT|Valle d'Aosta #1", "abc-123")
        assertEquals("abc-123", StationItems.uuidOf(id))
        assertEquals("rr|IT|Valle d'Aosta #1", StationItems.listIdOf(id))
        assertEquals("abc", StationItems.uuidOf("abc"))
        assertEquals("", StationItems.listIdOf("abc"))
    }

    @Test
    fun onlyDefinitiveAnswersStopTheRetries() {
        assertTrue(StreamRetry.isFinal(404))
        assertFalse(StreamRetry.isFinal(429))
        assertFalse(StreamRetry.isFinal(503))
    }
}
