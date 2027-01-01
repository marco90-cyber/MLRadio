package com.marco.mlradio.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.marco.mlradio.MLRadioApp
import com.marco.mlradio.audio.EngineState
import com.marco.mlradio.data.Country
import com.marco.mlradio.data.HistoryEntry
import com.marco.mlradio.data.Logos
import com.marco.mlradio.data.Station
import com.marco.mltheme.MLThemeSettings
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** L'app senza il servizio di riproduzione, che fuori da Android non si può avviare. */
class ScreenshotApp : MLRadioApp() {
    override fun connectPlayback() {}
}

/**
 * Disegna le schermate vere dell'app con radio inventate e le salva in app/build/schermate.
 * Non fa parte dei test normali: parte con -Pschermate (vedi .github/workflows/build.yml).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = ScreenshotApp::class, qualifiers = "w411dp-h891dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var env: AppEnv
    private val app: MLRadioApp get() = ApplicationProvider.getApplicationContext()

    private fun radio(id: String, name: String, place: String, tags: String, codec: String = "AAC", br: Int = 128, cc: String = "IT") =
        Station(
            uuid = id, name = name, url = "http://localhost/$id", country = "Italy", countryCode = cc, state = place,
            language = "italian", tags = tags, codec = codec, bitrate = br, homepage = "https://$id.example",
        )

    private val radios = listOf(
        radio("lido", "Radio Lido", "Liguria", "pop,hits"),
        radio("onda97", "Onda 97", "Lazio", "rock", "MP3", 192),
        radio("kcr", "KCR Classica", "Veneto", "classical", "AAC", 256),
        radio("nova", "Nova Jazz", "Piemonte", "jazz", "AAC", 96),
        radio("faro", "Radio Faro", "Sicilia", "news,talk", "MP3", 64),
        radio("b88", "B88 Dance", "Lombardia", "dance", "AAC", 128),
        radio("sole", "Radio Sole Mio Napoli Centrale", "Campania", "folk"),
        radio("notte", "Notte Lenta", "Toscana", "ambient"),
        radio("vetta", "Radio Vetta", "Trentino-Alto Adige", "folk").copy(online = false),
    )

    private fun png(name: String, px: Int, draw: (Canvas, Paint) -> Unit): String {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        draw(Canvas(b), Paint(Paint.ANTI_ALIAS_FLAG))
        val f = File(app.filesDir, "$name.png")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(f).toString()
    }

    private fun Canvas.word(t: String, p: Paint, color: Int, size: Float, y: Float) {
        p.color = color
        p.textSize = size
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        drawText(t, width / 2f, y, p)
    }

    @Before
    fun prepare() {
        env = app.env
        MLThemeSettings.get(app).accent = "blue"
        app.favorites.replaceAll(radios)
        Logos.setCustomUrl("lido", png("lido", 400) { c, p ->
            c.drawColor(0xFF0B6E8F.toInt())
            p.color = 0xFFFFC93C.toInt(); c.drawCircle(200f, 170f, 78f, p)
            c.word("LIDO", p, 0xFFFFFFFF.toInt(), 110f, 350f)
        })
        Logos.setCustomUrl("onda97", png("onda97", 400) { c, p ->
            c.word("97", p, 0xFFE03131.toInt(), 250f, 290f)
        })
        // scritta bianca su trasparente: si deve vedere anche nel tema chiaro
        Logos.setCustomUrl("kcr", png("kcr", 400) { c, p -> c.word("KCR", p, 0xFFFFFFFF.toInt(), 150f, 250f) })
        Logos.setCustomUrl("b88", png("b88", 400) { c, p ->
            c.drawColor(0xFFF7E017.toInt())
            c.word("B88", p, 0xFF111111.toInt(), 170f, 260f)
        })
        for (r in listOf(radios[4], radios[1], radios[3], radios[0], radios[5])) app.recent.pushFirst(r, 12)
    }

    private fun set(target: Any, property: String, type: Class<*>, value: Any?) {
        target.javaClass.getDeclaredMethod("set$property", type).apply { isAccessible = true }.invoke(target, value)
    }

    private fun listen(i: Int, song: String = "", cover: String = "", state: EngineState = EngineState.PLAYING) {
        val e = env.engine
        set(e, "CurrentStation", Station::class.java, radios[i])
        set(e, "Queue", List::class.java, radios)
        set(e, "NowPlaying", String::class.java, song)
        set(e, "SongCover", String::class.java, cover)
        set(e, "CodecLabel", String::class.java, radios[i].codec)
        set(e, "BitrateKbps", Int::class.javaPrimitiveType!!, radios[i].bitrate)
        set(e, "SampleRate", Int::class.javaPrimitiveType!!, 44100)
        set(e, "Channels", Int::class.javaPrimitiveType!!, 2)
        set(e, "State", EngineState::class.java, state)
    }

    private fun shoot(name: String, dark: Boolean, before: () -> Unit) {
        env.settings.themeMode = if (dark) 2 else 1
        before()
        rule.mainClock.autoAdvance = false
        rule.setContent { MLRadioTheme(env.settings) { MainScreen(env) } }
        // le immagini si caricano in sottofondo: si lascia girare l'app per un po'
        repeat(40) {
            Thread.sleep(25)
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(50)
        }
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val dir = File("build/schermate").apply { mkdirs() }
        File(dir, "$name.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
    }

    private fun cover() = png("cover", 600) { c, p ->
        c.drawColor(0xFF2B1B4D.toInt())
        for (i in 0 until 9) {
            p.color = intArrayOf(0xFFFF6B6B.toInt(), 0xFFFFD166.toInt(), 0xFF06D6A0.toInt())[i % 3]
            p.alpha = 150
            c.drawOval(RectF(40f + i * 45f, 120f, 190f + i * 45f, 480f), p)
        }
    }

    @Test
    fun playerCover() = shoot("1-player-copertina-scuro", true) {
        listen(0, "Luna Verdi - Marea di settembre", cover()); env.showPlayer = true
    }

    @Test
    fun playerLogo() = shoot("2-player-logo-chiaro", false) {
        listen(0, "Luna Verdi - Marea di settembre"); env.showPlayer = true
    }

    @Test
    fun playerYellow() = shoot("3-player-giallo-chiaro", false) {
        listen(5); env.showPlayer = true
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun playerSmall() = shoot("4-player-schermo-piccolo", true) {
        listen(1, "Gli Argini - Una canzone dal titolo davvero molto lungo che non ci sta", state = EngineState.BUFFERING)
        env.showPlayer = true
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-hdpi")
    fun playerTablet() = shoot("10-player-tablet", false) {
        listen(3, "Luna Verdi - Marea di settembre", cover()); env.showPlayer = true
    }

    @Test
    fun playerError() = shoot("11-player-errore", true) {
        listen(6, state = EngineState.ERROR)
        set(env.engine, "ErrorText", String::class.java, "Sei senza rete. La radio riparte appena torna.")
        env.showPlayer = true
    }

    @Test
    fun favoritesDark() = shoot("5-preferiti-scuro", true) { listen(5, "Luna Verdi - Marea di settembre") }

    @Test
    fun favoritesLight() = shoot("6-preferiti-chiaro", false) { listen(0, "Luna Verdi - Marea di settembre", cover()) }

    @Test
    fun exploreSearch() = shoot("7-esplora-ricerca", false) {
        val ex = env.explore
        set(ex, "Countries", List::class.java, listOf(Country("Italy", "IT", 1830), Country("Radonia", "RO", 420)))
        ex.countryQuery = "rad"
        set(ex, "Quick", List::class.java, radios.filter { it.name.startsWith("Radio") })
        set(ex, "QuickFor", String::class.java, "rad")
        env.tab = 1
    }

    @Test
    fun settings() = shoot("8-impostazioni", true) { env.tab = 3 }

    @Test
    fun history() = shoot("9-cronologia", false) {
        val now = System.currentTimeMillis()
        app.history.add(HistoryEntry(now - 400_000, "Gli Argini - Ponte rosso", "Onda 97", "onda97", ""))
        app.history.add(HistoryEntry(now, "Luna Verdi - Marea di settembre", "Radio Lido", "lido", "", cover()))
        env.tab = 2
    }
}
