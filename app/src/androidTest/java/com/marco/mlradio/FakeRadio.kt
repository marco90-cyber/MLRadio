package com.marco.mlradio

import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/** Radio finta sul telefono: un MP3 di silenzio in diretta, con i titoli dei brani nel formato ICY delle radio vere. */
class FakeRadio(fixedPort: Int = 0) {
    private val server = ServerSocket().apply {
        reuseAddress = true
        bind(java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), fixedPort), 50)
    }
    private val clients = CopyOnWriteArrayList<Socket>()
    val port: Int get() = server.localPort

    @Volatile var title = ""

    /** Come in galleria: i collegamenti aperti cadono e quelli nuovi non ricevono risposta. */
    @Volatile var unreachable = false
        set(value) {
            field = value
            if (value) for (c in clients) runCatching { c.setSoLinger(true, 0); c.close() }
        }

    @Volatile var connections = 0
        private set

    init {
        Thread {
            try {
                while (true) {
                    val c = server.accept()
                    if (unreachable) {
                        runCatching { c.setSoLinger(true, 0); c.close() }
                        continue
                    }
                    clients += c
                    connections++
                    Thread { serve(c) }.apply { isDaemon = true }.start()
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true }.start()
    }

    private fun serve(c: Socket) {
        try {
            val r = c.getInputStream().bufferedReader()
            while (!r.readLine().isNullOrEmpty()) Unit
            val o = c.getOutputStream()
            o.write(
                ("HTTP/1.0 200 OK\r\nContent-Type: audio/mpeg\r\nicy-name: Prova\r\nicy-br: 128\r\n" +
                    "icy-metaint: $META\r\n\r\n").toByteArray()
            )
            val out = Icy(o)
            // sei secondi subito, come fanno le radio, poi in tempo reale
            val t0 = System.currentTimeMillis()
            var n = 0L
            while (true) {
                out.write(FRAME)
                n++
                val ahead = n * 1152 * 1000 / 44100 - (System.currentTimeMillis() - t0) - 6000
                if (ahead > 50) Thread.sleep(ahead)
            }
        } catch (_: Exception) {
        } finally {
            clients -= c
            runCatching { c.close() }
        }
    }

    /** Inserisce il blocco del titolo ogni [META] byte di audio. */
    private inner class Icy(private val out: OutputStream) {
        private var left = META
        private var sent = ""

        fun write(b: ByteArray) {
            var at = 0
            while (at < b.size) {
                val n = minOf(left, b.size - at)
                out.write(b, at, n)
                at += n
                left -= n
                if (left == 0) {
                    val t = title
                    if (t == sent) out.write(0)
                    else {
                        val text = "StreamTitle='$t';".toByteArray()
                        val blocks = (text.size + 15) / 16
                        out.write(blocks)
                        out.write(text.copyOf(blocks * 16))
                        sent = t
                    }
                    left = META
                }
            }
            out.flush()
        }
    }

    /** Il server stacca tutti, come quando una radio riavvia il suo impianto. */
    fun hangUp() {
        for (c in clients) runCatching { c.close() }
    }

    fun close() {
        runCatching { server.close() }
        hangUp()
    }

    private companion object {
        const val META = 16000

        /** Un fotogramma MP3 di silenzio: 128 kbps, 44,1 kHz, stereo. */
        val FRAME = ByteArray(417).apply {
            this[0] = 0xFF.toByte()
            this[1] = 0xFB.toByte()
            this[2] = 0x90.toByte()
        }
    }
}
