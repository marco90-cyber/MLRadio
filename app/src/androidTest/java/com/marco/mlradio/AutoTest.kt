package com.marco.mlradio

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.marco.mlradio.audio.AutoLibrary
import com.marco.mlradio.audio.EngineState
import com.marco.mlradio.audio.PlaybackService
import com.marco.mlradio.data.Station
import com.marco.mlradio.util.AppLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Comando dato da adb: esegue e restituisce quello che ha scritto. */
private fun shell(c: String): String = android.os.ParcelFileDescriptor.AutoCloseInputStream(
    InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(c)
).use { String(it.readBytes()) }

/** Si collega all'app come fa Android Auto: sfoglia e legge lo schermo dell'auto; i tasti li preme [CarActivity], da un'altra app. */
class Car(private val app: MLRadioApp) {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private lateinit var browser: MediaBrowser
    lateinit var controller: MediaController
        private set

    /** Errori visti dal guidatore durante la prova. */
    val errors = ArrayList<String>()

    fun connect(): Car {
        val done = CountDownLatch(1)
        inst.runOnMainSync {
            browser = MediaBrowser(app, ComponentName(app, PlaybackService::class.java), object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() {
                    controller = MediaController(app, browser.sessionToken)
                    controller.registerCallback(object : MediaController.Callback() {
                        override fun onPlaybackStateChanged(s: PlaybackState?) {
                            if (s?.state == PlaybackState.STATE_ERROR) errors += s.errorMessage.toString()
                        }
                    })
                    done.countDown()
                }
            }, null)
            browser.connect()
        }
        assertTrue("Android Auto non riesce a collegarsi", done.await(15, TimeUnit.SECONDS))
        return this
    }

    val root: String get() = browser.root

    fun press(cmd: String, arg: String = "") {
        val b64 = android.util.Base64.encodeToString(arg.toByteArray(), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP)
        shell("am start -n com.marco.mlradio.test/com.marco.mlradio.CarActivity --es cmd $cmd" + if (arg.isEmpty()) "" else " --es arg $b64")
    }

    fun open(id: String): List<MediaBrowser.MediaItem> {
        val done = CountDownLatch(1)
        var out: List<MediaBrowser.MediaItem>? = null
        val cb = object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) {
                out = children
                done.countDown()
            }

            override fun onError(parentId: String) = done.countDown()
        }
        inst.runOnMainSync { browser.subscribe(id, cb) }
        assertTrue("l'elenco $id non arriva", done.await(40, TimeUnit.SECONDS))
        inst.runOnMainSync { browser.unsubscribe(id, cb) }
        return out ?: throw AssertionError("l'elenco $id dà errore")
    }

    fun close() = inst.runOnMainSync { browser.disconnect() }
}

private fun titles(l: List<MediaBrowser.MediaItem>) = l.map { it.description.title.toString() }

@RunWith(AndroidJUnit4::class)
class AutoTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as MLRadioApp
    private val radio = FakeRadio()
    private val report = File(app.getExternalFilesDir(null), "prova").apply { mkdirs() }
    private val language = Locale.getDefault()
    private lateinit var car: Car

    private val stations = listOf("Auto Uno", "Auto Due", "Auto Tre").mapIndexed { i, n ->
        Station(uuid = "custom-auto$i", name = n, url = "http://127.0.0.1:${radio.port}/$i", custom = true)
    }

    private fun <T> ui(block: () -> T): T {
        var out: Result<T>? = null
        inst.runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    private fun note(text: String) = File(report, "esito.txt").appendText("Auto · $text\n")

    private fun waitFor(what: String, ms: Long = 20_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ui(done)) {
            val e = app.engine
            if (System.currentTimeMillis() > end) {
                note("DIAGNOSI $what: " + shell("logcat -d -t 500").lines().filter { l -> "ocus" in l || "AutoFinta" in l || "oreground" in l }.takeLast(15).joinToString("\n"))
                throw AssertionError("$what: stato ${ui { e.state }}, radio ${ui { e.currentStation?.name }}, errore ${ui { e.errorText }}")
            }
            Thread.sleep(100)
        }
    }

    private val playing: String? get() = app.engine.currentStation?.name.takeIf { app.engine.state == EngineState.PLAYING }

    @Before
    fun start() {
        Locale.setDefault(Locale.ITALY)
        radio.title = "Luna Verdi - Marea"
        ui { app.favorites.replaceAll(stations) }
        car = Car(app).connect()
    }

    @After
    fun stop() {
        ui { app.engine.controls.pause() }
        car.close()
        radio.close()
        Locale.setDefault(language)
        File(report, "registro.txt").writeText(AppLog.text())
    }

    @Test
    fun tabsAndFavorites() {
        assertEquals(listOf("Preferiti", "Recenti", "Italia", "Esplora"), titles(car.open(car.root)))
        val favs = car.open(AutoLibrary.FAVORITES)
        assertEquals(listOf("Auto Uno", "Auto Due", "Auto Tre"), titles(favs))

        // dalla seconda radio dei preferiti, «successiva» resta nei preferiti anche dopo aver sfogliato altro
        car.press("id", favs[1].mediaId!!)
        waitFor("la radio scelta in auto non parte") { playing == "Auto Due" }
        waitFor("l'auto non riceve il brano") { car.controller.metadata?.description?.title.toString() == "Marea" }
        assertNotNull("manca l'immagine nella schermata d'ascolto", ui { car.controller.metadata })
        assertEquals(favs[1].mediaId, ui { car.controller.metadata?.description?.mediaId })
        waitFor("la radio non entra nei recenti") { app.recent.items.firstOrNull()?.name == "Auto Due" }
        assertEquals("Auto Due", titles(car.open(AutoLibrary.RECENT)).first())
        car.press("successiva")
        waitFor("«successiva» non funziona") { playing == "Auto Tre" }
        car.press("successiva")
        waitFor("«successiva» esce dai preferiti") { playing == "Auto Uno" }

        car.press("pausa")
        waitFor("la pausa dall'auto non arriva") { app.engine.state == EngineState.PAUSED }
        car.press("play")
        waitFor("il play dall'auto non riparte") { playing == "Auto Uno" }
        note("schede, preferiti, recenti, successiva, pausa: OK")
    }

    @Test
    fun voice() {
        car.press("voce", "auto tre")
        waitFor("la richiesta a voce non parte") { playing == "Auto Tre" }
        assertEquals("a voce un preferito porta con sé i preferiti", 3, ui { app.engine.queue.size })
        car.press("pausa")
        waitFor("la pausa non arriva") { app.engine.state == EngineState.PAUSED }
        car.press("voce", "")
        waitFor("«metti la radio» non riparte") { playing == "Auto Tre" }
        note("comandi a voce: OK")
    }

    @Test
    fun tunnel() {
        val favs = car.open(AutoLibrary.FAVORITES)
        car.press("id", favs[0].mediaId!!)
        waitFor("la radio non parte") { playing == "Auto Uno" }
        Thread.sleep(2000)
        val before = radio.connections
        radio.unreachable = true
        waitFor("il buffer non finisce mai", 30_000) { app.engine.state == EngineState.BUFFERING }
        Thread.sleep(8000)
        assertEquals("in galleria l'auto deve mostrare il caricamento", PlaybackState.STATE_BUFFERING, ui { car.controller.playbackState?.state })
        radio.unreachable = false
        waitFor("fuori dalla galleria la radio non riprende", 15_000) { radio.connections > before && playing == "Auto Uno" }
        assertTrue("l'auto ha mostrato errori: ${car.errors}", car.errors.isEmpty())
        note("galleria: nessun errore mostrato, ripresa da sola: OK")
    }

    @Test
    fun logosAreLocalImages() {
        val icon = car.open(AutoLibrary.FAVORITES)[0].description.iconUri!!
        assertEquals("content", icon.scheme)
        val b = app.contentResolver.openInputStream(icon).use { BitmapFactory.decodeStream(it) }
        assertEquals(320, b.width)
        // l'auto è un'altra app: si chiede l'immagine da un processo diverso
        val fd = inst.uiAutomation.executeShellCommand("content read --uri $icon")
        val head = android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
        assertTrue("un'altra app non riesce a leggere il logo (${head.size} byte)", head.size > 500 && String(head, 1, 3) == "PNG")
        note("loghi leggibili dall'auto: OK")
    }

    /** Con Radio Browser vero: se il servizio non risponde si segnala, ma non si blocca la pubblicazione. */
    @Test
    fun realCatalogue() {
        fun gets() = AppLog.text().lines().count { "I/Rete" in it && "GET " in it }
        try {
            val g0 = gets()
            val italy = car.open("c|IT")
            val g1 = gets()
            val az = car.open("o|IT|name")
            val regions = car.open("r|IT")
            val genres = car.open("g|IT")
            val explore = car.open(AutoLibrary.EXPLORE)
            val europe = car.open("k|eu")
            val g2 = gets()
            for (c in europe.take(14)) car.open(c.mediaId!!) // l'auto chiede in anticipo i paesi visibili
            val g3 = gets()
            val t0 = System.currentTimeMillis()
            car.open("c|IT"); car.open("o|IT|name")
            note(
                "Italia: ${italy.size} voci; A-Z ${az.size} radio; regioni ${regions.size}; generi ${genres.size}; " +
                    "Esplora ${explore.size}; Europa ${europe.size} paesi"
            )
            note("richieste: Italia ${g1 - g0}, 14 paesi in anticipo ${g3 - g2}; Italia riaperta in ${System.currentTimeMillis() - t0} ms")
            val region = regions.firstOrNull { it.description.title == "Lombardia" }
            if (region != null) note("Lombardia: ${car.open(region.mediaId!!).size} radio")

            // loghi veri, per guardarli
            val side = 160
            val sheet = Bitmap.createBitmap(side * 6, side * 5, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet).apply { drawColor(0xFF202124.toInt()) }
            italy.filter { it.isPlayable }.take(30).forEachIndexed { i, it ->
                val logo = app.contentResolver.openInputStream(it.description.iconUri!!).use { s -> BitmapFactory.decodeStream(s) }
                canvas.drawBitmap(Bitmap.createScaledBitmap(logo, side - 12, side - 12, true), (i % 6) * side + 6f, (i / 6) * side + 6f, null)
            }
            File(report, "8-loghi-auto.jpg").outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 85, it) }

            car.press("voce", "radio deejay")
            waitFor("ricerca a voce") { app.engine.currentStation?.name?.contains("deejay", true) == true }
            note("a voce «radio deejay» → ${ui { app.engine.currentStation?.name }} (${ui { app.engine.queue.size }} in coda)")
        } catch (e: Throwable) {
            note("catalogo vero NON RIUSCITO: ${e.message}")
        }
    }

    @Test
    fun searchKeyboard() {
        val future = androidx.media3.session.MediaBrowser.Builder(
            app, androidx.media3.session.SessionToken(app, ComponentName(app, PlaybackService::class.java))
        ).setApplicationLooper(android.os.Looper.getMainLooper())
        val b = ui { future.buildAsync() }.get(15, TimeUnit.SECONDS)
        try {
            ui { b.search("auto", null) }.get(20, TimeUnit.SECONDS)
            val r = ui { b.getSearchResult("auto", 0, 50, null) }.get(30, TimeUnit.SECONDS)
            val names = r.value!!.map { it.mediaMetadata.title.toString() }
            assertEquals(listOf("Auto Uno", "Auto Due", "Auto Tre"), names.take(3))
            note("ricerca con la tastiera: ${names.size} risultati, prima i preferiti: OK")
        } finally {
            ui { b.release() }
        }
    }
}

/**
 * Prepara l'avvio a freddo: un preferito ascoltato una volta. Il seguito è in tools/prova_su_android.sh,
 * con MLRadio chiusa davvero e nessuna prova che la tiene in vita.
 */
@RunWith(AndroidJUnit4::class)
class ColdStartTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as MLRadioApp
    private val fixed = Station(uuid = "custom-fissa", name = "Radio Fissa", url = "http://127.0.0.1:18555/fissa", custom = true)

    @Test
    fun listenOnce() {
        val radio = FakeRadio(18555)
        val car = Car(app).connect()
        inst.runOnMainSync { app.favorites.replaceAll(listOf(fixed)) }
        car.press("id", car.open(AutoLibrary.FAVORITES)[0].mediaId!!)
        val end = System.currentTimeMillis() + 20_000
        var ok = false
        while (!ok) {
            inst.runOnMainSync { ok = app.engine.state == EngineState.PLAYING && app.engine.currentStation?.name == fixed.name }
            if (!ok && System.currentTimeMillis() > end) throw AssertionError("la radio non parte: ${app.engine.state}")
            Thread.sleep(100)
        }
        car.press("pausa")
        Thread.sleep(1500)
        car.close()
        radio.close()
    }
}
