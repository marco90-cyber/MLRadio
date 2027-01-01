package com.marco.mlradio.data

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Risposte di Radio Browser salvate sul telefono (compresse). Servono ad Android Auto: l'app viene spesso
 * riavviata a ogni viaggio e senza copia riscaricherebbe tutto, anche dove la rete è poca.
 */
class DiskCache(private val dir: File, private val maxFiles: Int = 80) {
    private val locks = ConcurrentHashMap<String, Any>()

    init {
        dir.mkdirs()
    }

    private fun file(key: String): File {
        val sha = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        return File(dir, sha.joinToString("") { "%02x".format(it) } + ".gz")
    }

    private fun read(f: File): String? = try {
        GZIPInputStream(f.inputStream()).bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        null
    }

    /**
     * Testo di [key] più recente di [maxAgeMs], altrimenti quello di [fetch]. Se [fetch] fallisce vale la copia
     * vecchia: un elenco di ieri è meglio di uno vuoto. Due richieste uguali insieme fanno un solo download.
     */
    fun get(key: String, maxAgeMs: Long, now: Long = System.currentTimeMillis(), fetch: () -> String): String {
        val f = file(key)
        synchronized(locks.getOrPut(key) { Any() }) {
            val age = now - f.lastModified()
            // un'età appena negativa capita quando due richieste arrivano insieme e una ha aspettato l'altra
            if (f.exists() && age in -60_000L..maxAgeMs) read(f)?.let { return it }
            val fresh = try {
                fetch()
            } catch (e: Exception) {
                return read(f) ?: throw e
            }
            write(f, fresh, now)
            return fresh
        }
    }

    private fun write(f: File, text: String, now: Long) {
        try {
            val tmp = File(dir, f.name + ".tmp")
            GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { it.write(text) }
            if (!tmp.renameTo(f)) tmp.delete()
            f.setLastModified(now)
            val all = dir.listFiles { x -> x.name.endsWith(".gz") } ?: return
            if (all.size > maxFiles) all.sortedBy { it.lastModified() }.take(all.size - maxFiles).forEach { it.delete() }
        } catch (_: Exception) {
        }
    }
}
