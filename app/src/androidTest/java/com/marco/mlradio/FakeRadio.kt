package com.marco.mlradio

import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.sin

/** Radio finta sul telefono: un tono leggero in diretta, con i titoli dei brani nel formato ICY delle radio vere. */
class FakeRadio {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val clients = CopyOnWriteArrayList<Socket>()
    val port: Int get() = server.localPort

    @Volatile var title = ""

    @Volatile var connections = 0
        private set

    init {
        Thread {
            try {
                while (true) {
                    val c = server.accept()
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
                ("HTTP/1.0 200 OK\r\nContent-Type: audio/wav\r\nicy-name: Prova\r\nicy-br: 1411\r\n" +
                    "icy-metaint: $META\r\n\r\n").toByteArray()
            )
            val out = Icy(o)
            out.write(header())
            // sei secondi subito, come fanno le radio, poi in tempo reale
            val chunk = ByteArray(RATE * 4 / 5)
            var n = 0L
            val t0 = System.currentTimeMillis()
            while (true) {
                val b = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
                while (b.hasRemaining()) {
                    val v = (sin(2 * PI * 330 * n / RATE) * 1500).toInt().toShort()
                    b.putShort(v).putShort(v)
                    n++
                }
                out.write(chunk)
                val ahead = n * 1000 / RATE - (System.currentTimeMillis() - t0) - 6000
                if (ahead > 0) Thread.sleep(ahead)
            }
        } catch (_: Exception) {
        } finally {
            clients -= c
            runCatching { c.close() }
        }
    }

    private fun header(): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(-1).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(2).putInt(RATE).putInt(RATE * 4).putShort(4).putShort(16)
        .put("data".toByteArray()).putInt(-1).array()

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
        const val RATE = 44100
        const val META = 16000
    }
}
