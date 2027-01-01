package com.marco.mlradio.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.marco.mlradio.MLRadioApp
import com.marco.mlradio.audio.EngineState
import com.marco.mlradio.data.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Prove dei gesti sulle schermate vere: scala di sintonia, tasti memoria, tasto indietro, pausa. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = ScreenshotApp::class, qualifiers = "w411dp-h891dp-xhdpi")
class GesturesTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app: MLRadioApp get() = ApplicationProvider.getApplicationContext()
    private val env: AppEnv get() = app.env

    // indirizzi che rifiutano subito la connessione: qui si provano i gesti, non l'ascolto
    private val radios = listOf("Alfa", "Beta", "Gamma", "Delta", "Epsilon", "Zeta").map {
        Station(uuid = "custom-$it", name = it, url = "http://127.0.0.1:9/$it", custom = true)
    }

    private val dial = hasContentDescription("Scala di sintonia", substring = true)

    @Before
    fun prepare() {
        rule.mainClock.autoAdvance = false
        app.favorites.replaceAll(radios)
    }

    private fun run(ms: Long = 1500) {
        repeat((ms / 50).toInt()) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(50)
        }
    }

    private fun show() {
        rule.setContent { MLRadioTheme(env.settings) { MainScreen(env) } }
        run()
    }

    private fun openPlayer(i: Int = 0) {
        env.engine.play(radios[i], radios)
        env.showPlayer = true
        show()
    }

    private val now: String? get() = env.engine.currentStation?.name

    @Test
    fun tappingTheDialTunesThatStation() {
        openPlayer()
        rule.onNode(dial).performTouchInput { down(center + Offset(104.dp(), 0f)); up() }
        run()
        assertEquals("Beta", now)
        // una seconda volta, e anche oltre la tacca vicina
        rule.onNode(dial).performTouchInput { down(center + Offset(104.dp() * 1.6f, 0f)); up() }
        run()
        assertEquals("Delta", now)
    }

    @Test
    fun draggingTheDialStopsOnTheNearestStation() {
        openPlayer()
        rule.onNode(dial).performTouchInput {
            down(centerRight - Offset(20f, 0f))
            repeat(24) { moveBy(Offset(-104.dp() * 2.1f / 24, 0f), 30) }
            advanceEventTime(300)
            up()
        }
        run()
        assertEquals("Gamma", now)
    }

    @Test
    fun tappingTheCurrentMarkDoesNotBlockTheDial() {
        openPlayer(2)
        rule.onNode(dial).performTouchInput { down(center); up() }
        run()
        assertEquals("Gamma", now)
        // i tasti devono continuare a spostare la scala
        env.engine.next()
        run()
        rule.onNode(hasContentDescription("radio 4 di 6", substring = true)).assertExists()
    }

    @Test
    fun swipingTheLogosChangesStation() {
        openPlayer(1)
        rule.onRoot().performTouchInput {
            val y = height * 0.18f
            down(Offset(width * 0.75f, y))
            repeat(10) { moveBy(Offset(-width * 0.05f, 0f), 16) }
            up()
        }
        run()
        assertEquals("Gamma", now)
    }

    @Test
    fun buttonsMoveTheDialWithoutSkippingBack() {
        openPlayer()
        repeat(3) { env.engine.next(); run(100) }
        run()
        assertEquals("Delta", now)
        rule.onNode(hasContentDescription("radio 4 di 6", substring = true)).assertExists()
    }

    @Test
    fun pullingDownClosesThePlayer() {
        openPlayer()
        rule.onRoot().performTouchInput {
            down(Offset(width / 2f, height * 0.40f))
            repeat(20) { moveBy(Offset(0f, height * 0.02f), 16) }
            up()
        }
        run()
        assertFalse(env.showPlayer)
    }

    @Test
    fun backClosesTheEqualizerBeforeThePlayer() {
        openPlayer()
        env.showEq = true
        run()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        run()
        assertFalse(env.showEq)
        assertTrue(env.showPlayer)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        run()
        assertFalse(env.showPlayer)
    }

    @Test
    fun draggingAMemoryKeyChangesTheOrder() {
        show()
        val to = rule.onNode(hasText("Gamma")).fetchSemanticsNode().boundsInRoot.center
        val from = rule.onNode(hasText("Alfa")).fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput {
            down(from)
            advanceEventTime(900)
            repeat(20) { moveBy((to - from) / 20f, 30) }
            advanceEventTime(200)
            up()
        }
        run()
        assertEquals(listOf("Beta", "Gamma", "Alfa", "Delta", "Epsilon", "Zeta"), app.favorites.items.map { it.name })
        assertEquals("trascinare non deve avviare la radio", null, now)
    }

    @Test
    fun pressingAKeyPlaysItAndRemembersIt() {
        show()
        rule.onNode(hasText("Beta")).performTouchInput { down(center); up() }
        run(300)
        assertEquals("Beta", now)
        assertEquals(6, env.engine.queue.size)
    }

    @Test
    fun pauseDuringRetriesStaysPaused() {
        env.engine.play(radios[0], radios)
        // si aspetta che la connessione venga rifiutata e che sia in programma un nuovo tentativo
        val end = System.currentTimeMillis() + 20_000
        while (env.engine.notice == null && System.currentTimeMillis() < end) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        }
        assertNotEquals("nessun tentativo in programma", null, env.engine.notice)
        assertEquals(EngineState.CONNECTING, env.engine.state)
        env.engine.togglePlayPause()
        assertEquals(EngineState.PAUSED, env.engine.state)
        repeat(50) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000))
        }
        assertEquals("la radio è ripartita da sola", EngineState.PAUSED, env.engine.state)
        env.engine.togglePlayPause()
        assertEquals(EngineState.CONNECTING, env.engine.state)
    }

    /** Piccolo server che manda [ms] di silenzio (WAV senza lunghezza, come una diretta) e poi stacca. */
    private fun liveServer(ms: Int): java.net.ServerSocket {
        val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        Thread {
            try {
                while (true) {
                    val c = server.accept()
                    Thread {
                        try {
                            val r = c.getInputStream().bufferedReader()
                            while (!r.readLine().isNullOrEmpty()) Unit
                            val o = c.getOutputStream()
                            o.write("HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\nConnection: close\r\n\r\n".toByteArray())
                            val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                            h.put("RIFF".toByteArray()).putInt(-1).put("WAVEfmt ".toByteArray()).putInt(16)
                            h.putShort(1).putShort(2).putInt(44100).putInt(176400).putShort(4).putShort(16)
                            h.put("data".toByteArray()).putInt(-1)
                            o.write(h.array())
                            o.write(ByteArray(176400 * ms / 1000 / 4 * 4))
                            o.flush()
                            if (ms >= 60_000) Thread.sleep(60_000)
                        } catch (_: Exception) {
                        } finally {
                            c.close()
                        }
                    }.apply { isDaemon = true }.start()
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true }.start()
        return server
    }

    private fun waitFor(what: String, ms: Long = 20_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue("$what (stato ${env.engine.state}, errore ${env.engine.errorText})", System.currentTimeMillis() < end)
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        }
    }

    @Test
    fun changingStationAfterAPauseIsNotSilent() {
        liveServer(60_000).use { server ->
            val a = Station("custom-a", "Uno", "http://127.0.0.1:${server.localPort}/a", custom = true)
            val b = Station("custom-b", "Due", "http://127.0.0.1:${server.localPort}/b", custom = true)
            env.engine.play(a, listOf(a, b))
            waitFor("la prima radio non parte") { env.engine.state == EngineState.PLAYING }
            assertEquals("Uno", app.recent.items.first().name)
            env.engine.togglePlayPause()
            waitFor("la pausa non arriva") { env.engine.state == EngineState.PAUSED }
            env.engine.play(b, listOf(a, b))
            waitFor("la seconda radio non parte") { env.engine.state == EngineState.PLAYING }
            waitFor("la seconda radio resta muta") { env.engine.player.volume > 0.99f }
            // titolo e radio arrivano alla notifica e all'auto
            assertEquals("Due", env.engine.player.mediaMetadata.artist.toString())
        }
    }

    private fun Int.dp(): Float = this * app.resources.displayMetrics.density
}
