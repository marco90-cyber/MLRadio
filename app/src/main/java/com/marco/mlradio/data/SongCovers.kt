package com.marco.mlradio.data

import com.marco.mlradio.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Copertina del brano in onda, cercata su Deezer e poi su iTunes (gratuiti, senza chiave).
 * Si usa solo se artista e titolo corrispondono davvero: meglio il logo che una copertina sbagliata.
 */
object SongCovers {
    /** titolo trasmesso → indirizzo della copertina ("" = cercata, non c'è) */
    private val cache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > 300
    }

    suspend fun find(raw: String): String? {
        val song = SongTitle.parse(raw)
        if (!song.searchable) return null
        val key = SongTitle.norm(raw)
        synchronized(cache) { cache[key] }?.let { return it.ifEmpty { null } }
        return withContext(Dispatchers.IO) {
            val q = URLEncoder.encode(song.query(), "UTF-8")
            var failed = false
            fun attempt(url: String, read: (String, SongTitle) -> String?): String? = try {
                read(httpGet(url), song)
            } catch (e: Exception) {
                failed = true
                AppLog.d("Copertine", "Ricerca non riuscita: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
            val url = attempt("https://api.deezer.com/search?limit=8&q=$q", ::fromDeezer)
                ?: attempt("https://itunes.apple.com/search?entity=song&limit=8&country=IT&term=$q", ::fromItunes)
            // senza rete non si ricorda «non trovata»: al prossimo passaggio si riprova
            if (url != null || !failed) synchronized(cache) { cache[key] = url.orEmpty() }
            AppLog.d("Copertine", "«$raw» → ${url ?: "nessuna"}")
            url
        }
    }

    internal fun fromDeezer(json: String, song: SongTitle): String? {
        val a = JSONObject(json).optJSONArray("data") ?: return null
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (!song.matches(o.optJSONObject("artist")?.optString("name").orEmpty(), o.optString("title"))) continue
            val album = o.optJSONObject("album") ?: continue
            val art = listOf("cover_xl", "cover_big", "cover_medium").map { album.optString(it) }
                .firstOrNull { it.startsWith("http") }
            if (art != null) return art
        }
        return null
    }

    internal fun fromItunes(json: String, song: SongTitle): String? {
        val a = JSONObject(json).optJSONArray("results") ?: return null
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (!song.matches(o.optString("artistName"), o.optString("trackName"))) continue
            val art = o.optString("artworkUrl100")
            if (art.startsWith("http")) return art.replace("100x100bb", "800x800bb")
        }
        return null
    }

    private fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.setRequestProperty("User-Agent", RadioApi.USER_AGENT)
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
