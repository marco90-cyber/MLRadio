package com.marco.mlradio.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.marco.mlradio.data.Logos
import com.marco.mlradio.data.Station
import kotlin.math.abs
import kotlin.math.pow

/** Tinta ricavata da un logo: gradi (0..360) e saturazione (0..1). */
data class Tint(val hue: Float, val sat: Float)

/**
 * Come mostrare un logo.
 * [tile] è il colore della tessera dietro al logo, [bleed] = il logo ha già un suo sfondo pieno e
 * riempie tutta la tessera, [tint] il suo colore dominante (null = logo in bianco e nero).
 */
data class LogoLook(val tile: Int, val bleed: Boolean, val tint: Tint?) {
    val tileColor: Color get() = Color(tile)

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val INK = 0xFF23262B.toInt()
        val Default = LogoLook(WHITE, false, null)

        private fun max3(c: Int) = maxOf((c shr 16) and 255, (c shr 8) and 255, c and 255)
        private fun min3(c: Int) = minOf((c shr 16) and 255, (c shr 8) and 255, c and 255)

        private fun hueOf(c: Int): Float {
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            val mx = maxOf(r, g, b)
            val d = (mx - minOf(r, g, b)).toFloat()
            if (d == 0f) return 0f
            val h = when (mx) {
                r -> (g - b) / d
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            } * 60f
            return (h + 360f) % 360f
        }

        private fun near(a: Int, b: Int): Boolean =
            abs(((a shr 16) and 255) - ((b shr 16) and 255)) < 32 &&
                abs(((a shr 8) and 255) - ((b shr 8) and 255)) < 32 &&
                abs((a and 255) - (b and 255)) < 32

        /** Analizza i pixel (ARGB) di un logo, meglio se già rimpicciolito. */
        fun analyze(px: IntArray, w: Int, h: Int): LogoLook {
            if (w < 2 || h < 2 || px.size < w * h) return Default
            val corners = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1])
            val solid = corners.all { (it ushr 24) > 240 }
            val flat = solid && corners.all { near(it, corners[0]) }

            val bins = FloatArray(24)
            val binSat = FloatArray(24)
            val binHue = FloatArray(24)
            var opaque = 0
            var light = 0f
            for (c in px) {
                if ((c ushr 24) < 128) continue
                opaque++
                val mx = max3(c)
                val sat = if (mx == 0) 0f else (mx - min3(c)) / mx.toFloat()
                val v = mx / 255f
                light += (0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)) / 255f
                if (sat < 0.28f || v < 0.22f) continue
                val hue = hueOf(c)
                val i = (hue / 15f).toInt().coerceIn(0, 23)
                val weight = sat * v
                bins[i] += weight
                binSat[i] += sat * weight
                binHue[i] += hue * weight
            }
            if (opaque == 0) return Default
            val best = bins.indices.maxByOrNull { bins[it] } ?: 0
            // il colore conta solo se occupa una parte visibile del logo
            val tint = if (bins[best] / opaque < 0.03f) null
            else Tint(binHue[best] / bins[best], (binSat[best] / bins[best]).coerceIn(0f, 1f))
            return when {
                flat -> LogoLook(corners[0] or (0xFF shl 24), true, tint)
                solid -> LogoLook(WHITE, true, tint)
                // scritte bianche su fondo trasparente: su una tessera bianca non si vedrebbero
                light / opaque > 0.82f -> LogoLook(INK, false, tint)
                else -> LogoLook(WHITE, false, tint)
            }
        }
    }
}

/** Aspetto dei loghi già caricati (indirizzo → [LogoLook]): lo usa il player per i suoi colori. */
object LogoLooks {
    val known = mutableStateMapOf<String, LogoLook>()

    fun of(d: Drawable): LogoLook = try {
        val src = (d as? BitmapDrawable)?.bitmap
        if (src == null) LogoLook.Default
        else {
            val soft = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
            val n = 32
            val small = Bitmap.createScaledBitmap(soft, n, n, true)
            val px = IntArray(n * n)
            small.getPixels(px, 0, n, 0, 0, n, n)
            LogoLook.analyze(px, n, n)
        }
    } catch (_: Throwable) {
        LogoLook.Default
    }

    /** Tinta della radio: dal logo, o dal colore del segnaposto se il logo non c'è. Null = nessun colore. */
    fun tintOf(st: Station?): Tint? {
        if (st == null) return null
        val url = Logos.urlFor(st) ?: return Tint(nameHue(st.name), 0.55f)
        return known[url]?.tint
    }
}

/** Tonalità stabile ricavata dal nome della radio. */
fun nameHue(name: String): Float = ((name.lowercase().hashCode().toLong() and 0xffffffffL) % 360).toFloat()

/** Tonalità alla Material 3: stessa tinta, luminosità percepita [tone] da 0 (nero) a 100 (bianco). */
fun toneOf(hue: Float, sat: Float, tone: Int): Color {
    if (tone <= 0) return Color.Black
    if (tone >= 100) return Color.White
    val y = if (tone > 8) ((tone + 16) / 116.0).pow(3.0) else tone / 903.3
    val h = ((hue % 360f) + 360f) % 360f
    val s = sat.coerceIn(0f, 1f)
    var lo = 0f
    var hi = 1f
    repeat(18) {
        val mid = (lo + hi) / 2f
        if (Color.hsl(h, s, mid).luminance() < y) lo = mid else hi = mid
    }
    return Color.hsl(h, s, (lo + hi) / 2f)
}

/**
 * Schema di colori completo a partire dalla tinta di una radio. Le luminosità sono quelle di Material 3,
 * quindi i testi restano leggibili con qualsiasi logo (anche giallo o azzurro chiaro).
 */
fun stationScheme(base: ColorScheme, tint: Tint, dark: Boolean): ColorScheme {
    val h = tint.hue
    val s = tint.sat.coerceIn(0.35f, 0.85f)
    val s2 = s * 0.38f
    // nelle superfici chiare serve più saturazione per lo stesso effetto, altrimenti sembrano grigie
    val n = s * if (dark) 0.18f else 0.42f
    val nv = s * if (dark) 0.24f else 0.30f
    fun p(t: Int) = toneOf(h, s, t)
    fun q(t: Int) = toneOf(h, s2, t)
    fun k(t: Int) = toneOf(h, n, t)
    fun v(t: Int) = toneOf(h, nv, t)
    return if (!dark) base.copy(
        primary = p(40), onPrimary = Color.White, primaryContainer = p(88), onPrimaryContainer = p(12),
        secondary = q(40), onSecondary = Color.White, secondaryContainer = q(88), onSecondaryContainer = q(14),
        background = k(98), onBackground = k(10), surface = k(98), onSurface = k(10),
        surfaceVariant = v(90), onSurfaceVariant = v(32), surfaceTint = p(40),
        surfaceContainerLowest = Color.White, surfaceContainerLow = k(96), surfaceContainer = k(94),
        surfaceContainerHigh = k(92), surfaceContainerHighest = k(90),
        outline = v(48), outlineVariant = v(78),
    ) else base.copy(
        primary = p(80), onPrimary = p(18), primaryContainer = p(30), onPrimaryContainer = p(92),
        secondary = q(80), onSecondary = q(18), secondaryContainer = q(30), onSecondaryContainer = q(92),
        background = k(6), onBackground = k(91), surface = k(6), onSurface = k(91),
        surfaceVariant = v(30), onSurfaceVariant = v(80), surfaceTint = p(80),
        surfaceContainerLowest = k(4), surfaceContainerLow = k(10), surfaceContainer = k(12),
        surfaceContainerHigh = k(16), surfaceContainerHighest = k(21),
        outline = v(60), outlineVariant = v(32),
    )
}
