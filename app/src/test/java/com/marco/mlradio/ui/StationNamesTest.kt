package com.marco.mlradio.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StationNamesTest {

    @Test
    fun dialLabelsAreShortButRecognisable() {
        assertEquals("Deejay", dialLabel("Radio Deejay"))
        assertEquals("105", dialLabel("Radio 105"))
        assertEquals("RTL 102.5", dialLabel("RTL 102.5"))
        assertEquals("Kiss Kiss", dialLabel("Radio Kiss Kiss"))
        assertEquals("RDS 100%", dialLabel("RDS 100% Grandi Successi"))
        assertEquals("Radio", dialLabel("Radio"))
        for (n in listOf("Österreichischer Rundfunk", "Radio Maria - Italia", "a b c d e f g h i j k", "  ")) {
            assertTrue(n, dialLabel(n).length <= 10)
        }
    }

    @Test
    fun initialsPreferNumbers() {
        assertEquals("105", stationInitials("Radio 105 - Zoo"))
        assertEquals("KK", stationInitials("Radio Kiss Kiss"))
        assertEquals("97", stationInitials("Onda 97"))
        assertEquals("RDS", stationInitials("RDS Relax"))
    }
}
