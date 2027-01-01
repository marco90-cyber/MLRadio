package com.marco.mlradio.data

import java.text.Normalizer
import java.util.Locale

/** Titolo trasmesso dalla radio, diviso in artista e brano. [artist] vuoto = la radio manda solo un testo. */
data class SongTitle(val artist: String, val title: String) {

    /** Con artista e brano si può cercare la copertina; un testo solo è spesso il nome di un programma. */
    val searchable: Boolean get() = artist.isNotBlank() && title.isNotBlank()

    /** Testo per la ricerca: artista e titolo senza parentesi né ospiti. */
    fun query(): String =
        (artist.replace(brackets, " ").replace(guests, "") + " " + core(title)).replace(Regex("\\s+"), " ").trim()

    /** Il risultato trovato è davvero questo brano? Accetta anche «Titolo - Artista», che alcune radio usano. */
    fun matches(foundArtist: String, foundTitle: String): Boolean =
        same(artist, title, foundArtist, foundTitle) || same(title, artist, foundArtist, foundTitle)

    companion object {
        private val separator = Regex("\\s+[-–—]\\s+")
        // su Android (ICU) le parentesi di chiusura vanno sempre precedute da \, altrimenti l'app si chiude
        private val brackets = Regex("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}")
        private val guests = Regex("\\s+(?:feat|ft|featuring|vs)\\b\\.?.*$", RegexOption.IGNORE_CASE)
        private val joined = Regex("\\s*(?:,|;|&|\\+|/|\\s+e\\s+|\\s+and\\s+)\\s*", RegexOption.IGNORE_CASE)
        private val version = Regex(
            "\\s+-\\s+.*(?:remaster|version|edit|remix|mix|live|mono|stereo).*$", RegexOption.IGNORE_CASE
        )

        fun parse(raw: String): SongTitle {
            val t = raw.replace(Regex("\\s+"), " ").trim()
            val m = separator.find(t) ?: return SongTitle("", t)
            val a = t.substring(0, m.range.first).trim()
            val b = t.substring(m.range.last + 1).trim()
            return if (a.isEmpty() || b.isEmpty()) SongTitle("", t) else SongTitle(a, b)
        }

        internal fun norm(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase(Locale.ROOT)
                .replace(Regex("['’`]"), "")
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()

        /** Titolo senza parentesi, ospiti e diciture come «Radio Edit». */
        internal fun core(title: String): String {
            val t = title.replace(brackets, " ").replace(version, "").replace(guests, "")
            return t.replace(Regex("\\s+"), " ").trim().ifEmpty { title.trim() }
        }

        internal fun mainArtist(artist: String): String {
            val a = artist.replace(brackets, " ").replace(guests, "").trim()
            return a.split(joined).firstOrNull { it.isNotBlank() }?.trim() ?: a
        }

        private fun words(s: String): List<String> = norm(s).split(' ').filter { it.isNotEmpty() }

        private fun same(artist: String, title: String, foundArtist: String, foundTitle: String): Boolean {
            // artista: quello principale deve comparire per intero nell'altro
            val wanted = words(mainArtist(artist)).toSet()
            val found = words(foundArtist).toSet()
            val foundMain = words(mainArtist(foundArtist)).toSet()
            if (wanted.isEmpty() || found.isEmpty()) return false
            if (!found.containsAll(wanted) && !words(artist).toSet().containsAll(foundMain)) return false
            // titolo: uguale, oppure uno è l'inizio dell'altro (almeno due parole)
            val a = words(core(title))
            val b = words(core(foundTitle))
            if (a.isEmpty() || b.isEmpty()) return false
            if (a == b) return true
            val (short, long) = if (a.size < b.size) a to b else b to a
            return short.size >= 2 && long.subList(0, short.size) == short
        }
    }
}
