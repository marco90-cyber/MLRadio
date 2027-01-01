package com.marco.mlradio.audio

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.marco.mlradio.MLRadioApp
import com.marco.mlradio.R
import com.marco.mlradio.data.Continents
import com.marco.mlradio.data.Country
import com.marco.mlradio.data.Logos
import com.marco.mlradio.data.RadioApi
import com.marco.mlradio.data.RegionInfo
import com.marco.mlradio.data.SearchFilter
import com.marco.mlradio.data.Station
import com.marco.mlradio.data.StationParser
import com.marco.mlradio.ui.Genres
import com.marco.mlradio.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

/**
 * Ciò che si sfoglia e si cerca da Android Auto.
 *
 * Schede: Preferiti · Recenti · il tuo paese · Esplora (Le mie radio e i paesi per continente).
 * Regole: le pagine con sole cartelle non usano la rete, perché l'auto le chiede in anticipo anche se non si
 * aprono; gli elenchi scaricati restano sul telefono; le radio non raggiungibili non si mostrano alla guida.
 */
class AutoLibrary(private val app: MLRadioApp) : MediaLibrarySession.Callback {

    // ------------------------------------------------------------------ collegamento e comandi

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        AppLog.i("Auto", "Collegato: ${controller.packageName}")
        val cmds = SessionCommands.Builder()
            .addSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.commands)
            .add(SessionCommand(CMD_FAV_ADD, Bundle.EMPTY))
            .add(SessionCommand(CMD_FAV_REMOVE, Bundle.EMPTY))
            .build()
        val st = app.engine.currentStation
        val layout = if (st == null) emptyList() else listOf(PlaybackService.favButton(app.favorites.contains(st.uuid)))
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(cmds)
            .setCustomLayout(layout)
            .build()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        val st = app.engine.currentStation
        // azioni distinte «aggiungi» e «togli»: premere due volte lo stesso tasto (o un tasto
        // non ancora aggiornato dall'auto) non annulla l'operazione
        when (customCommand.customAction) {
            CMD_FAV_ADD -> if (st != null) app.favorites.add(st)
            CMD_FAV_REMOVE -> if (st != null) app.favorites.remove(st.uuid)
            else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
        }
        if (st != null) {
            session.setCustomLayout(listOf(PlaybackService.favButton(app.favorites.contains(st.uuid))))
            AppLog.i("Auto", "Preferiti: ${st.name} -> ${app.favorites.contains(st.uuid)}")
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    /** Play da un comando esterno quando il player è vuoto: riparte l'ultima radio. */
    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val st = app.engine.currentStation ?: app.favorites.items.firstOrNull()
            ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Nessuna radio ascoltata"))
        return Futures.immediateFuture(
            MediaSession.MediaItemsWithStartPosition(listOf(StationItems.playItem(st, st.url)), 0, C.TIME_UNSET)
        )
    }

    // ------------------------------------------------------------------ sfogliare

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(
            LibraryResult.ofItem(
                folder(ROOT, "MLRadio"),
                LibraryParams.Builder()
                    .setExtras(Bundle().apply {
                        putBoolean(KEY_STYLE_SUPPORTED, true)
                        putInt(KEY_BROWSABLE_STYLE, STYLE_LIST)
                        putInt(KEY_PLAYABLE_STYLE, STYLE_GRID)
                    })
                    .build()
            )
        )

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer("Elenco $parentId") {
        val all = try {
            children(parentId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("Auto", "Elenco non disponibile: $parentId", e)
            // una riga da toccare al posto di una pagina vuota
            listOf(folder(RETRY + parentId.removePrefix(RETRY), "Non riesco a caricare l'elenco", subtitle = "Tocca per riprovare"))
        }
        LibraryResult.ofItemList(slice(all, page, pageSize), params)
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val st = app.directory.find(StationItems.uuidOf(mediaId))
        val item = when {
            st != null -> StationItems.browseItem(st, StationItems.listIdOf(mediaId))
            mediaId == ROOT -> folder(ROOT, "MLRadio")
            else -> tabs().firstOrNull { it.mediaId == mediaId }
                ?: folder(mediaId, mediaId.substringAfterLast('|').ifBlank { "Radio" })
        }
        return Futures.immediateFuture(LibraryResult.ofItem(item, null))
    }

    /** Paese del telefono, per la terza scheda. */
    private val home: String get() = Locale.getDefault().country.uppercase(Locale.ROOT)

    private fun countryName(code: String): String =
        Locale("", code).getDisplayCountry(Locale.ITALIAN).ifBlank { code }

    private fun tabs(): List<MediaItem> = listOfNotNull(
        folder(FAVORITES, "Preferiti", R.drawable.ic_fav_on),
        folder(RECENT, "Recenti", R.drawable.ic_auto_recent),
        if (home.length == 2) folder("c|$home", countryName(home), R.drawable.ic_auto_radio) else null,
        folder(EXPLORE, "Esplora", R.drawable.ic_auto_globe),
    )

    private suspend fun children(parentId: String): List<MediaItem> {
        val p = parentId.split('|', limit = 3)
        return when {
            parentId.startsWith(RETRY) -> children(parentId.removePrefix(RETRY))
            parentId == ROOT -> tabs()
            parentId == EXPLORE -> listOfNotNull(
                if (app.custom.items.isNotEmpty()) folder(CUSTOM, "Le mie radio", R.drawable.ic_auto_radio) else null
            ) + Continents.all.map { folder("k|${it.id}", it.name, R.drawable.ic_auto_globe) }
            p[0] == "k" -> {
                val col = Collator.getInstance(Locale.ITALIAN)
                countries().filter { it.continent.id == p[1] }.sortedWith { a, b -> col.compare(a.localName, b.localName) }
                    .map { folder("c|${it.code}", "${it.flag}  ${it.localName}", subtitle = "${it.count} radio") }
            }
            p[0] == "c" -> countryPage(p[1])
            p[0] == "g" -> Genres.map { (label, tag) -> folder("t|${p[1]}|$tag", label, R.drawable.ic_auto_genre) }
            p[0] == "r" -> regionsOf(p[1]).map {
                folder("rr|${p[1]}|${it.name}", it.name, R.drawable.ic_auto_place, subtitle = "${it.count} radio")
            }
            else -> items(parentId, stations(parentId))
        }
    }

    /**
     * Pagina di un paese. Per il proprio le più ascoltate sono già lì sotto, a un tocco dalla scheda; per gli altri
     * solo cartelle, così scorrere l'elenco dei paesi non scarica nulla.
     */
    private suspend fun countryPage(code: String): List<MediaItem> {
        val mine = code == home
        val pick = if (mine) "Scegli" else null
        val folders = listOfNotNull(
            if (mine) null else folder("o|$code|clickcount", "Più ascoltate", R.drawable.ic_auto_trending),
            folder("o|$code|votes", "Più votate", R.drawable.ic_auto_star, group = pick),
            folder("g|$code", "Genere", R.drawable.ic_auto_genre, listStyle = true, group = pick),
            folder("r|$code", "Regione", R.drawable.ic_auto_place, listStyle = true, group = pick),
            folder("o|$code|name", "Tutte (A-Z)", R.drawable.ic_auto_radio, listStyle = true, group = pick),
        )
        if (!mine) return folders
        val top = "o|$code|clickcount"
        // senza rete restano almeno le cartelle
        val list = try {
            stations(top)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("Auto", "Più ascoltate non disponibili", e)
            emptyList()
        }
        return folders + items(top, list, group = "Più ascoltate")
    }

    // ------------------------------------------------------------------ radio di un elenco

    /** Elenchi aperti di recente: servono anche come coda di precedente/successiva. */
    private val opened = object : LinkedHashMap<String, Pair<Long, List<Station>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<Station>>>): Boolean = size > 20
    }

    private suspend fun stations(listId: String): List<Station> {
        when (listId) {
            FAVORITES -> return app.favorites.items
            RECENT -> return app.recent.items
            CUSTOM -> return app.custom.items
        }
        val now = android.os.SystemClock.elapsedRealtime()
        opened[listId]?.let { (at, list) -> if (now - at < OPENED_MS) return list }
        val p = listId.split('|', limit = 3)
        val list = when (p[0]) {
            "o" -> RadioApi.search(
                SearchFilter(countryCode = p[1], order = p[2], onlyOnline = true), 0, if (p[2] == "name") 500 else 100, LIST_MS
            )
            "t" -> RadioApi.search(
                SearchFilter(countryCode = p[1], tag = p[2], order = "clickcount", onlyOnline = true), 0, 100, LIST_MS
            )
            "rr" -> {
                val region = regionsOf(p[1]).firstOrNull { it.name == p[2] } ?: return emptyList()
                RadioApi.searchRegion(
                    SearchFilter(countryCode = p[1], order = "clickcount", onlyOnline = true), region, 200, LIST_MS
                )
            }
            "q" -> return searchStations(p.drop(1).joinToString("|"))
            else -> return emptyList()
        }
        return StationParser.dedupe(list).filter { it.online }.also { opened[listId] = now to it }
    }

    private fun items(listId: String, list: List<Station>, group: String? = null): List<MediaItem> {
        app.directory.remember(list)
        // i loghi mancanti dei propri elenchi si cercano sul sito della radio, come fa l'app sul telefono
        if (listId == FAVORITES || listId == RECENT || listId == CUSTOM) list.forEach { Logos.ensure(it) }
        return list.map { st ->
            val item = StationItems.browseItem(st, listId)
            if (group == null) item
            else item.buildUpon().setMediaMetadata(
                item.mediaMetadata.buildUpon().setExtras(Bundle().apply { putString(KEY_GROUP, group) }).build()
            ).build()
        }
    }

    private suspend fun countries(): List<Country> = RadioApi.countries(COUNTRIES_MS)

    private suspend fun regionsOf(code: String): List<RegionInfo> {
        val country = countries().firstOrNull { it.code == code } ?: return emptyList()
        return RadioApi.states(country, COUNTRIES_MS).ifEmpty { RadioApi.statesFromStations(country, COUNTRIES_MS) }
    }

    /**
     * Cartella. [listStyle] = true: le radio dentro sono mostrate in elenco (elenchi lunghi), altrimenti a
     * griglia con i loghi grandi, più facili da toccare alla guida.
     */
    private fun folder(
        id: String,
        title: String,
        iconRes: Int? = null,
        listStyle: Boolean = false,
        subtitle: String? = null,
        group: String? = null,
    ): MediaItem {
        val extras = Bundle().apply {
            putInt(KEY_PLAYABLE_STYLE, if (listStyle) STYLE_LIST else STYLE_GRID)
            putInt(KEY_BROWSABLE_STYLE, STYLE_LIST)
            if (group != null) putString(KEY_GROUP, group)
        }
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
            .setExtras(extras)
        if (subtitle != null) meta.setSubtitle(subtitle)
        if (iconRes != null) meta.setArtworkUri(Uri.parse("android.resource://${app.packageName}/$iconRes"))
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(meta.build()).build()
    }

    // ------------------------------------------------------------------ cercare

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> {
        app.appScope.launch {
            val n = try {
                searchStations(query).size
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w("Auto", "Ricerca non riuscita: «$query»", e)
                0
            }
            session.notifySearchResultChanged(browser, query, n, params)
        }
        return Futures.immediateFuture(LibraryResult.ofVoid(params))
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer("Ricerca «$query»") {
        LibraryResult.ofItemList(slice(items("q|$query", searchStations(query)), page, pageSize), params)
    }

    /** Prima le radio che conosci (preferiti, recenti, tue), poi quelle del tuo paese, poi le altre. */
    private suspend fun searchStations(query: String): List<Station> {
        val q = query.trim()
        val id = "q|$q"
        val now = android.os.SystemClock.elapsedRealtime()
        opened[id]?.let { (at, list) -> if (now - at < OPENED_MS) return list }
        val known = AutoSearch.known(q, app.favorites.items + app.custom.items + app.recent.items)
        val found = try {
            val first = online(q)
            val short = AutoSearch.withoutRadio(q)
            first.ifEmpty { if (short != q && short.isNotBlank()) online(short) else first }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (known.isEmpty()) throw e
            emptyList() // senza rete si trovano almeno le proprie
        }
        return AutoSearch.merge(q, known, StationParser.dedupe(found), home).also { opened[id] = now to it }
    }

    private suspend fun online(name: String): List<Station> =
        if (name.isBlank()) emptyList()
        else RadioApi.search(SearchFilter(name = name, order = "clickcount", onlyOnline = true), 0, 80, LIST_MS)

    // ------------------------------------------------------------------ ascoltare

    /** La scelta fatta in auto (toccata o a voce) diventa un flusso da riprodurre, senza aspettare la rete. */
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> = answer("Radio da avviare") {
        val out = ArrayList<MediaItem>()
        for (item in mediaItems) {
            val voice = item.requestMetadata.searchQuery
            val (list, st) = when {
                item.mediaId.isNotBlank() -> {
                    val id = StationItems.listIdOf(item.mediaId)
                    id to station(StationItems.uuidOf(item.mediaId), id)
                }
                voice != null -> spoken(voice)
                else -> "" to StationItems.stationFrom(item)
            }
            if (st != null) {
                if (mediaItems.size == 1) {
                    val queue = if (list.isEmpty()) listOf(st) else try {
                        stations(list)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        listOf(st)
                    }
                    app.engine.setQueueFromAuto(if (queue.any { it.uuid == st.uuid }) queue else listOf(st), list)
                }
                out.add(StationItems.playItem(st, st.url, list))
            } else if (item.localConfiguration != null) {
                out.add(item)
            }
        }
        // se non si trova nulla la radio in ascolto continua: un elenco vuoto la fermerebbe
        if (out.isEmpty()) throw NoSuchElementException("Nessuna radio trovata")
        out
    }

    private suspend fun station(uuid: String, list: String): Station? {
        // i preferiti hanno sempre l'indirizzo più aggiornato
        app.directory.find(uuid)?.let { return it }
        // l'app è stata riavviata e l'auto ha ancora l'elenco di prima
        if (list.isNotEmpty()) stations(list).firstOrNull { it.uuid == uuid }?.let { return it }
        return RadioApi.byUuids(listOf(uuid)).firstOrNull()
    }

    /** «Riproduci Radio Deejay». Senza nome («metti un po' di musica») riparte l'ultima radio o il primo preferito. */
    private suspend fun spoken(query: String): Pair<String, Station?> {
        AppLog.i("Auto", "Richiesta a voce: «$query»")
        val favs = app.favorites.items
        if (query.isBlank()) {
            val st = app.engine.currentStation ?: favs.firstOrNull()
            return (if (favs.any { it.uuid == st?.uuid }) FAVORITES else "") to st
        }
        val st = searchStations(query).firstOrNull()
        return (if (favs.any { it.uuid == st?.uuid }) FAVORITES else "q|${query.trim()}") to st
    }

    // ------------------------------------------------------------------ utilità

    private fun slice(all: List<MediaItem>, page: Int, size: Int): List<MediaItem> =
        if (size <= 0 || size == Int.MAX_VALUE) all else all.drop((page.toLong() * size).coerceAtMost(all.size.toLong()).toInt()).take(size)

    private fun <T> answer(what: String, block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        app.appScope.launch {
            try {
                future.set(block())
            } catch (e: CancellationException) {
                future.cancel(false)
                throw e
            } catch (e: Exception) {
                AppLog.w("Auto", "$what: non riuscito", e)
                future.setException(e)
            }
        }
        return future
    }

    companion object {
        const val ROOT = "mlradio_root"
        const val FAVORITES = StationItems.FAVORITES
        const val RECENT = "mlradio_recent"
        const val CUSTOM = "mlradio_custom"
        const val EXPLORE = "mlradio_explore"
        private const val RETRY = "riprova|"

        const val CMD_FAV_ADD = "com.marco.mlradio.FAVORITE_ADD"
        const val CMD_FAV_REMOVE = "com.marco.mlradio.FAVORITE_REMOVE"

        private const val OPENED_MS = 30 * 60_000L
        private const val LIST_MS = 12 * 3600_000L
        private const val COUNTRIES_MS = 3 * 24 * 3600_000L

        // suggerimenti di impaginazione per Android Auto (androidx.media.utils.MediaConstants)
        private const val KEY_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val KEY_BROWSABLE_STYLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val KEY_PLAYABLE_STYLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val KEY_GROUP = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"
        private const val STYLE_LIST = 1
        private const val STYLE_GRID = 2
    }
}

/** Ordine dei risultati della ricerca in auto, a voce o con la tastiera. */
object AutoSearch {
    private fun norm(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun withoutRadio(q: String): String = norm(q).removePrefix("radio ").removeSuffix(" radio").trim()

    /** Radio già conosciute il cui nome contiene tutte le parole cercate («radio» non conta). */
    fun known(q: String, mine: List<Station>): List<Station> {
        val words = withoutRadio(q).split(' ').filter { it.isNotEmpty() && it != "radio" }
        if (words.isEmpty()) return emptyList()
        return mine.distinctBy { it.uuid }.filter { st ->
            val name = norm(st.name).split(' ')
            words.all { w -> name.any { it.startsWith(w) } }
        }.sortedBy { rank(q, it) }
    }

    /** 0 = nome identico, 1 = comincia così, 2 = lo contiene. */
    private fun rank(q: String, st: Station): Int {
        val a = withoutRadio(q)
        val b = withoutRadio(st.name)
        return when {
            a == b -> 0
            b.startsWith(a) -> 1
            else -> 2
        }
    }

    fun merge(q: String, known: List<Station>, found: List<Station>, home: String): List<Station> {
        val (here, abroad) = found.partition { it.countryCode == home }
        // il nome esatto nel proprio paese vince su un preferito che lo contiene soltanto
        val exactHere = here.filter { rank(q, it) == 0 }
        val first = known.filter { rank(q, it) == 0 } + exactHere + known
        return (first + here.sortedBy { rank(q, it) } + abroad.sortedBy { rank(q, it) }).distinctBy { it.uuid }
    }
}
