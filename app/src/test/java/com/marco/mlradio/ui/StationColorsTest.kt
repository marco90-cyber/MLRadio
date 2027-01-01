package com.marco.mlradio.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StationColorsTest {
    private val n = 16
    private fun image(f: (Int, Int) -> Long) = IntArray(n * n) { f(it % n, it / n).toInt() }
    private fun inside(x: Int, y: Int) = x in 4..11 && y in 4..11

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + 0.05f
        val y = b.luminance() + 0.05f
        return if (x > y) x / y else y / x
    }

    @Test
    fun textStaysReadableWithAnyLogoColour() {
        for (dark in listOf(false, true)) for (hue in 0..350 step 10) for (sat in listOf(0.1f, 0.5f, 1f)) {
            val s: ColorScheme = stationScheme(if (dark) darkColorScheme() else lightColorScheme(), Tint(hue.toFloat(), sat), dark)
            val at = "tinta $hue, saturazione $sat, scuro $dark"
            assertTrue(at, contrast(s.onPrimary, s.primary) >= 4.5f)
            assertTrue(at, contrast(s.onSurface, s.surfaceContainerHigh) >= 7f)
            assertTrue(at, contrast(s.onSurfaceVariant, s.surfaceContainerHigh) >= 4.5f)
            assertTrue(at, contrast(s.onSurfaceVariant, s.primaryContainer) >= 4.5f)
            assertTrue(at, contrast(s.primary, s.surfaceContainerHigh) >= 3f)
        }
    }

    @Test
    fun toneFollowsPerceivedLightness() {
        // giallo e blu con la stessa tonalità hanno la stessa luminosità
        assertEquals(toneOf(50f, 0.8f, 40).luminance(), toneOf(230f, 0.8f, 40).luminance(), 0.01f)
        assertEquals(Color.Black, toneOf(10f, 0.5f, 0))
        assertEquals(Color.White, toneOf(10f, 0.5f, 100))
    }

    @Test
    fun solidLogoFillsItsTile() {
        val look = LogoLook.analyze(image { x, y -> if (inside(x, y)) 0xFFFFFFFF else 0xFFD01020 }, n, n)
        assertTrue(look.bleed)
        assertEquals(0xFFD01020.toInt(), look.tile)
        assertEquals(355f, look.tint!!.hue, 4f)
    }

    @Test
    fun whiteLettersOnTransparentGetADarkTile() {
        val look = LogoLook.analyze(image { x, y -> if (inside(x, y)) 0xFFFFFFFF else 0x00000000 }, n, n)
        assertEquals(LogoLook.INK, look.tile)
        assertFalse(look.bleed)
        assertNull(look.tint)
    }

    @Test
    fun colouredLettersOnTransparentGetAWhiteTile() {
        val look = LogoLook.analyze(image { x, y -> if (inside(x, y)) 0xFF1565C0 else 0x00000000 }, n, n)
        assertEquals(LogoLook.WHITE, look.tile)
        assertNotNull(look.tint)
        assertEquals(212f, look.tint!!.hue, 4f)
    }

    @Test
    fun greyLogosHaveNoTint() {
        assertNull(LogoLook.analyze(image { x, y -> if (inside(x, y)) 0xFF111111 else 0xFFEEEEEE }, n, n).tint)
        assertEquals(LogoLook.Default, LogoLook.analyze(image { _, _ -> 0x00000000 }, n, n))
    }
}
