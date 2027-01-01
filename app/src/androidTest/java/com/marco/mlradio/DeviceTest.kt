package com.marco.mlradio

import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.marco.mlradio.audio.EngineState
import com.marco.mlradio.audio.NativeDsp
import com.marco.mlradio.data.RadioApi
import com.marco.mlradio.data.SongCovers
import com.marco.mlradio.data.Station
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Prova su un Android vero (emulatore): l'app ascolta una radio finta che manda i titoli dei brani come le
 * radio vere, e si usa toccando lo schermo. Trova ciò che i test sul computer non vedono.
 */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as MLRadioApp
    private val device = UiDevice.getInstance(inst)
    private val radio = FakeRadio()
    private val report = File(app.getExternalFilesDir(null), "prova").apply { mkdirs() }

    private val stations = listOf("Prova Uno", "Prova Due", "Prova Tre", "Prova Quattro").mapIndexed { i, n ->
        Station(uuid = "custom-$i", name = n, url = "http://127.0.0.1:${radio.port}/$i", custom = true)
    }

    private companion object {
        var errors = 1
    }

    private fun <T> ui(block: () -> T): T {
        var out: Result<T>? = null
        inst.runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    private fun note(text: String) {
        File(report, "esito.txt").appendText(text + "\n")
    }

    private fun shot(name: String) {
        Thread.sleep(700)
        val full = inst.uiAutomation.takeScreenshot() ?: return
        val small = Bitmap.createScaledBitmap(full, full.width / 2, full.height / 2, true)
        File(report, "$name.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 82, it) }
    }

    private fun find(what: BySelector, ms: Long = 10_000): UiObject2 {
        // si rilegge lo schermo ogni volta: UiAutomator può tenere una copia vecchia dei testi
        val end = System.currentTimeMillis() + ms
        var o: UiObject2? = null
        while (o == null && System.currentTimeMillis() < end) {
            inst.uiAutomation.clearCache()
            o = device.findObject(what)
            if (o == null) Thread.sleep(150)
        }
        if (o == null) {
            shot("errore-${errors++}")
            device.dumpWindowHierarchy(File(report, "errore.xml"))
            note("mancava $what; testi: " + Regex("text=\"([^\"]+)\"").findAll(File(report, "errore.xml").readText()).map { it.groupValues[1] }.joinToString(" | "))
        }
        assertNotNull("sullo schermo manca $what", o)
        return o!!
    }

    private fun waitFor(what: String, ms: Long = 20_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ui(done)) {
            if (System.currentTimeMillis() > end) {
                shot("errore-${errors++}")
                val e = app.engine
                throw AssertionError(
                    "$what: stato ${ui { e.state }}, brano «${ui { e.nowPlaying }}», errore ${ui { e.errorText }}, " +
                        "posizione ${ui { e.player.currentPosition }} ms, buffer ${ui { e.bufferedMs() }} ms, collegamenti ${radio.connections}"
                )
            }
            Thread.sleep(100)
        }
    }

    @Before
    fun open() {
        ui {
            app.favorites.replaceAll(stations)
            app.history.clear()
            app.env.showPlayer = false
            app.env.showEq = false
            app.env.tab = 0
        }
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        find(By.text("Preferiti"))
    }

    @After
    fun close() {
        note("fine prova: posizione ${ui { app.engine.player.currentPosition }} ms")
        ui { app.engine.controls.pause() }
        radio.close()
        File(report, "registro.txt").writeText(com.marco.mlradio.util.AppLog.text())
    }

    @Test
    fun a_listenToARadioThatSendsTitles() {
        radio.title = "Luna Verdi - Marea (Radio Edit) [2027] {x}"
        find(By.text("Prova Uno")).click()
        waitFor("la radio non parte") { app.engine.state == EngineState.PLAYING }
        waitFor("il titolo non arriva") { app.engine.nowPlaying == radio.title }
        assertEquals(44100, ui { app.engine.sampleRate })
        assertEquals("MP3", ui { app.engine.codecLabel })
        assertTrue("motore audio nativo non caricato", NativeDsp.available)
        assertTrue("l'equalizzatore non riceve audio", ui { app.engine.eqProcessor.info.sampleRate } == 44100)

        // notifica (la stessa fonte usata da Bluetooth e auto)
        waitFor("il titolo non arriva alla notifica") {
            app.engine.player.mediaMetadata.title.toString() == "Marea (Radio Edit) [2027] {x}" &&
                app.engine.player.mediaMetadata.artist.toString() == "Luna Verdi · Prova Uno"
        }
        val nm = app.getSystemService(NotificationManager::class.java)
        waitFor("la notifica non mostra il brano") {
            nm.activeNotifications.any { it.notification.extras.getCharSequence("android.title").toString().startsWith("Marea") }
        }
        shot("1-preferiti")

        // player: si apre dalla barra in basso
        device.findObjects(By.text("Prova Uno")).maxByOrNull { it.visibleBounds.top }!!.click()
        find(By.text("IN ONDA"))
        find(By.text("Marea (Radio Edit) [2027] {x}"))
        find(By.text("Luna Verdi"))
        shot("2-player")

        // la radio cambia brano
        radio.title = "Gli Argini - Ponte rosso"
        waitFor("il nuovo titolo non arriva", 30_000) { app.engine.nowPlaying == radio.title }
        find(By.text("Ponte rosso"))
        assertTrue("l'audio si è interrotto al cambio di titolo", ui { app.engine.state } == EngineState.PLAYING)

        // scala di sintonia
        find(By.descContains("Scala di sintonia")).swipe(Direction.LEFT, 0.35f)
        waitFor("la scala non cambia radio") { app.engine.currentStation?.name != "Prova Uno" }
        waitFor("la radio scelta sulla scala non parte") { app.engine.state == EngineState.PLAYING }
        shot("3-scala")

        // pausa, altra radio, volume di nuovo su
        find(By.desc("Pausa")).click()
        waitFor("la pausa non arriva") { app.engine.state == EngineState.PAUSED }
        find(By.desc("Radio successiva")).click()
        waitFor("dopo la pausa l'altra radio non parte") { app.engine.state == EngineState.PLAYING }
        waitFor("dopo la pausa l'altra radio è muta") { app.engine.player.volume > 0.99f }

        // equalizzatore e tasto indietro
        find(By.desc("Equalizzatore")).click()
        find(By.text("Equalizzatore"))
        shot("4-equalizzatore")
        device.pressBack()
        waitFor("il tasto indietro non chiude l'equalizzatore") { !app.env.showEq }
        assertTrue("il tasto indietro ha chiuso anche il player", ui { app.env.showPlayer })
        device.pressBack()
        waitFor("il tasto indietro non chiude il player") { !app.env.showPlayer }

        // cronologia e impostazioni
        find(By.text("Cronologia")).click()
        find(By.textContains("Ponte rosso"))
        shot("5-cronologia")
        find(By.text("Impostazioni")).click()
        find(By.text("Buffer"))
        shot("6-impostazioni")
        note("ascolto, titoli, notifica, scala, pausa, equalizzatore, cronologia: OK")
    }

    @Test
    fun b_reconnectsWhenTheServerHangsUp() {
        radio.title = "Luna Verdi - Marea"
        find(By.text("Prova Due")).click()
        waitFor("la radio non parte") { app.engine.state == EngineState.PLAYING }
        val before = radio.connections
        radio.hangUp()
        waitFor("l'app non si ricollega", 60_000) { radio.connections > before && app.engine.state == EngineState.PLAYING }
        note("ricollegamento dopo la caduta del server: OK")
    }

    @Test
    fun c_allScreensOpen() {
        find(By.text("Esplora")).click()
        find(By.text("Cerca un paese o una radio")).click()
        device.findObject(By.clazz("android.widget.EditText")).text = "deejay"
        Thread.sleep(6000)
        shot("7-esplora")
        device.pressBack()
        ui { app.env.explore.countryQuery = ""; app.env.tab = 3 }
        find(By.text("Impostazioni"))
        ui { app.env.showAbout = true }
        find(By.text("Autore"))
        device.pressBack()
        waitFor("il tasto indietro non chiude Informazioni") { !app.env.showAbout }
        assertFalse(ui { app.env.showAbout })
        note("tutte le schermate si aprono: OK")
    }

    /** Servizi esterni: se non rispondono si segnala nel rapporto, ma non si blocca la pubblicazione. */
    @Test
    fun d_onlineServices() = runBlocking {
        fun line(what: String, r: Result<String>) =
            note("$what: " + r.getOrElse { "NON RIUSCITO (${it.javaClass.simpleName}: ${it.message})" })
        line("Paesi", runCatching { RadioApi.countries().let { l -> "${l.size}, Italia ${l.first { it.code == "IT" }.count} radio" } })
        line("Regioni d'Italia", runCatching {
            val it = RadioApi.countries().first { c -> c.code == "IT" }
            val direct = RadioApi.states(it)
            "${direct.size} dal server, ${RadioApi.statesFromStations(it).size} ricavate dalle radio"
        })
        line("Radio non più nel database", runCatching {
            val t0 = System.currentTimeMillis()
            RadioApi.resolveUrl(Station("46904395-5af6-444d-bbf9-786000f39bac", "x", "http://esempio")) +
                " in ${System.currentTimeMillis() - t0} ms"
        })
        for (s in listOf("Dua Lipa - Levitating", "MANESKIN - ZITTI E BUONI", "Ricchi e Poveri - Mamma Maria (Radio Edit)")) {
            line("Copertina di «$s»", runCatching { SongCovers.find(s) ?: "nessuna" })
        }
    }
}
