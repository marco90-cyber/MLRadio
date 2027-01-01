package com.marco.mlradio.audio

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.marco.mlradio.data.HistoryEntry
import com.marco.mlradio.data.HistoryStore
import com.marco.mlradio.data.RadioApi
import com.marco.mlradio.data.Settings
import com.marco.mlradio.data.SongCovers
import com.marco.mlradio.data.Station
import com.marco.mlradio.data.StationStore
import com.marco.mlradio.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class EngineState { IDLE, CONNECTING, BUFFERING, PLAYING, PAUSED, ERROR }

/**
 * Motore della radio: ExoPlayer + equalizzatore DSP.
 * Condiviso dall'interfaccia e dal servizio in background (notifica, Android Auto).
 */
class PlayerEngine(
    private val app: Application,
    private val settings: Settings,
    private val history: HistoryStore,
    private val recent: StationStore,
    private val scope: CoroutineScope,
) {
    val eqProcessor = EqAudioProcessor()

    val player: ExoPlayer

    /** Player con le dissolvenze (play e pausa senza click): lo usano l'app e la sessione multimediale. */
    val controls: FadingPlayer

    private val main = Handler(Looper.getMainLooper())

    var currentStation by mutableStateOf<Station?>(null)
        private set
    var state by mutableStateOf(EngineState.IDLE)
        private set

    /** Titolo del brano in onda, se la radio lo comunica (ICY / ID3). Vuoto = nessuna informazione. */
    var nowPlaying by mutableStateOf("")
        private set

    /** Copertina del brano in onda (indirizzo); vuota se non c'è o non si è trovata. */
    var songCover by mutableStateOf("")
        private set

    /** Dati reali del flusso aperto. 0 / vuoto = non noto. */
    var codecLabel by mutableStateOf("")
        private set
    var bitrateKbps by mutableIntStateOf(0)
        private set
    var sampleRate by mutableIntStateOf(0)
        private set
    var channels by mutableIntStateOf(0)
        private set
    var errorText by mutableStateOf<String?>(null)
        private set

    /** Cosa sta aspettando il motore durante una riconnessione (null = primo collegamento). */
    var notice by mutableStateOf<String?>(null)
        private set

    var volume by mutableIntStateOf(0)
        private set
    var maxVolume by mutableIntStateOf(15)
        private set
    var muted by mutableStateOf(false)
        private set

    /** Radio fra cui spostarsi con precedente/successiva (l'elenco da cui si è avviata la radio). */
    var queue by mutableStateOf<List<Station>>(emptyList())
        private set

    /** Elenco di Android Auto da cui viene [queue] (vuoto = elenco del telefono): vedi [StationItems.mediaId]. */
    private var queueList = ""

    /** True quando il flusso attuale ha già suonato: se cade si insiste (vedi [StreamRetry]). */
    @Volatile
    private var established = false

    /** True se l'ultima pausa è dovuta a cuffie/Bluetooth scollegati: serve per riprendere alla riconnessione. */
    @Volatile
    var pausedByNoisy = false

    /** True quando l'utente vuole ascoltare (in riproduzione, in connessione o in caricamento). */
    val wantsPlay: Boolean
        get() = state == EngineState.PLAYING || state == EngineState.BUFFERING || state == EngineState.CONNECTING

    private var resolving = false

    /** Nuovo tentativo in programma dopo un errore. */
    private var retry: Runnable? = null

    /** La radio scelta non è ancora nel player: al prossimo play va avviata da capo. */
    var needsRestart = false
        private set

    /** True finché nel player c'è l'ultima radio messa lì all'avvio e mai fatta partire (vedi [prime]). */
    private var primed = false
    private var online = true
    private var networkErrorAt = 0L

    /** Momento in cui il flusso ha iniziato a suonare (0 = non ancora). */
    private var connectedAt = 0L

    /** Frequenza dichiarata dal flusso, e true quando si conosce quella reale uscita dal decoder. */
    private var declaredRate = 0
    private var decoded = false
    private var coverJob: Job? = null
    private val loadControl = RadioLoadControl()
    private var connectedOnce = false
    private var resolveJob: Job? = null
    private var urls: List<String> = emptyList()
    private var urlIndex = 0
    private var attempts = 0
    private var pauseStartedAt = 0L
    private var lastRecorded = ""
    private var icyBitrate = 0
    private var controllerFuture: Any? = null

    init {
        val factory = object : DefaultRenderersFactory(app) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                val inner = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(true)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
                return ProcessingAudioSink(inner, eqProcessor)
            }
        }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(RadioApi.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val mediaSources = DefaultMediaSourceFactory(DefaultDataSource.Factory(app, http))
            .setLoadErrorHandlingPolicy(StreamRetry { established })

        loadControl.mode = BufferMode.of(settings.bufferMode)
        player = ExoPlayer.Builder(app, factory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSources)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true // pausa durante chiamate e altri audio
            )
            .setHandleAudioBecomingNoisy(true) // pausa se si staccano le cuffie
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // nessun volume dell'app: la dissolvenza lavora sul volume pieno
        controls = FadingPlayer(player, { settings.dsp.fades }) { 1f }

        eqProcessor.onFormat = { rate, ch -> scope.launch { onDecodedFormat(rate, ch) } }
        eqProcessor.setSettings(settings.dsp)
        settings.onDspChanged = { cfg ->
            eqProcessor.setSettings(cfg)
        }
        // la loudness segue il volume del telefono
        updateListenVolume()
        app.contentResolver.registerContentObserver(
            android.provider.Settings.System.CONTENT_URI, true,
            object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = updateListenVolume()
            }
        )

        syncVolume()
        val volFilter = android.content.IntentFilter().apply {
            addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
        }
        androidx.core.content.ContextCompat.registerReceiver(
            app, object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context?, i: android.content.Intent?) = syncVolume()
            }, volFilter, androidx.core.content.ContextCompat.RECEIVER_EXPORTED
        )

        // Ultima radio ascoltata: pronta nel mini player, senza partire da sola
        Station.fromJsonString(settings.lastStationJson)?.let { currentStation = it }

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !resolving) {
                    connectedOnce = true
                    established = true
                    if (connectedAt == 0L) connectedAt = SystemClock.elapsedRealtime()
                    notice = null
                    networkErrorAt = 0L
                    currentStation?.let { recent.pushFirst(it, MAX_RECENT) }
                }
                // una diretta non finisce: se il flusso si chiude è il server che ha staccato, ci si ricollega
                if (playbackState == Player.STATE_ENDED && !resolving && player.playWhenReady && player.isCurrentMediaItemLive) {
                    AppLog.w("Audio", "Il server ha chiuso il flusso")
                    val steady = connectedAt > 0L && SystemClock.elapsedRealtime() - connectedAt > STEADY_MS
                    val url = urls.getOrNull(urlIndex)
                    currentStation?.let {
                        // suonava bene: ci si ricollega subito, senza nemmeno fermare il servizio
                        if (steady && url != null) setItem(it, url, insist = true)
                        else recover(it, network = true, "La radio ha chiuso il collegamento. Riprova più tardi.")
                    }
                }
                if (playbackState == Player.STATE_BUFFERING && established && !online) {
                    notice = "Senza rete, riprendo appena torna"
                }
                refreshState()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                AppLog.i("Audio", (if (playWhenReady) "Play" else "Pausa") + when (reason) {
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> ": un'altra app usa l'audio"
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> ": cuffie o Bluetooth scollegati"
                    else -> ""
                })
                if (!playWhenReady) {
                    pauseStartedAt = SystemClock.elapsedRealtime()
                    // in pausa durante un collegamento: niente ripartenze a sorpresa
                    if (resolving || retry != null) {
                        cancelPending()
                        needsRestart = true
                    }
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) pausedByNoisy = true
                } else {
                    pausedByNoisy = false
                    val paused = pauseStartedAt
                    pauseStartedAt = 0L
                    // dopo una pausa lunga il flusso dal vivo è vecchio: si riparte dalla diretta
                    if (paused > 0 && SystemClock.elapsedRealtime() - paused > STALE_MS) {
                        main.post { currentStation?.let { startStation(it) } }
                    }
                }
                refreshState()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                refreshState()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                adoptExternalItem(mediaItem)
                refreshState()
            }

            override fun onTracksChanged(tracks: Tracks) {
                // mentre si cerca la radio nuova suona ancora quella vecchia: i suoi dati non vanno mostrati
                if (resolving) return
                for (g in tracks.groups) {
                    if (g.type == C.TRACK_TYPE_AUDIO && g.isSelected && g.length > 0) {
                        val f = g.getTrackFormat(0)
                        codecLabel = codecName(f.sampleMimeType, f.codecs)
                        val br = if (f.bitrate > 0) f.bitrate / 1000 else 0
                        if (br > 0) bitrateKbps = br
                        declaredRate = f.sampleRate.coerceAtLeast(0)
                        if (!decoded) {
                            sampleRate = declaredRate
                            channels = f.channelCount.coerceAtLeast(0)
                        }
                        refineCodec()
                        AppLog.i(
                            "Audio",
                            "Flusso: ${f.sampleMimeType} ${f.codecs ?: ""} ${f.sampleRate} Hz, ${f.channelCount} ch, bitrate=${f.bitrate}"
                        )
                        break
                    }
                }
            }

            override fun onMetadata(metadata: Metadata) {
                if (resolving) return
                var title: String? = null
                var artist: String? = null
                for (i in 0 until metadata.length()) {
                    when (val e = metadata.get(i)) {
                        is IcyInfo -> title = e.title
                        is IcyHeaders -> {
                            if (e.bitrate > 0) {
                                icyBitrate = e.bitrate / 1000
                                if (bitrateKbps <= 0) bitrateKbps = icyBitrate
                            }
                        }
                        is TextInformationFrame -> when (e.id) {
                            "TIT2" -> title = e.values.firstOrNull()
                            "TPE1" -> artist = e.values.firstOrNull()
                        }
                        else -> {}
                    }
                }
                if (title != null) {
                    val full = if (!artist.isNullOrBlank() && !title.contains(" - ")) "$artist - $title" else title
                    onSongTitle(full)
                }
            }

            override fun onDeviceVolumeChanged(v: Int, isMuted: Boolean) {
                syncVolume()
            }

            override fun onPlayerError(error: PlaybackException) {
                AppLog.e("Audio", "Errore di riproduzione: ${error.errorCodeName}", error)
                // errore della radio precedente mentre si cerca quella nuova: non la riguarda
                if (!resolving) handleError(error)
            }
        })
        watchNetwork()
        refreshState()
        AppLog.i("Audio", "Motore radio pronto")
    }

    // ------------------------------------------------------------------ stato

    /**
     * Lo stato da dire a notifica e auto. Fra un tentativo e l'altro ExoPlayer è fermo, ma per chi ascolta la
     * radio sta caricando: dirlo evita che lo schermo dell'auto si svuoti e che Android tolga il primo piano
     * al servizio, che poi dal sottofondo non potrebbe più riprenderselo.
     */
    val publicState: Int
        get() {
            val s = player.playbackState
            if (s != Player.STATE_IDLE && s != Player.STATE_ENDED) return s
            if (errorText != null || primed || player.mediaItemCount == 0) return s
            val waiting = (retry != null || resolving) && player.playWhenReady
            return if (waiting || needsRestart) Player.STATE_BUFFERING else s
        }

    private fun refreshState() {
        state = when {
            errorText != null -> EngineState.ERROR
            currentStation == null -> EngineState.IDLE
            resolving || retry != null -> EngineState.CONNECTING
            else -> when (player.playbackState) {
                Player.STATE_BUFFERING ->
                    if (player.playWhenReady) (if (connectedOnce) EngineState.BUFFERING else EngineState.CONNECTING)
                    else EngineState.PAUSED
                Player.STATE_READY -> if (player.playWhenReady) EngineState.PLAYING else EngineState.PAUSED
                Player.STATE_IDLE ->
                    if (player.playWhenReady && player.mediaItemCount > 0) EngineState.CONNECTING else EngineState.PAUSED
                else -> EngineState.PAUSED
            }
        }
    }

    private fun resetStreamInfo() {
        nowPlaying = ""
        songCover = ""
        coverJob?.cancel()
        codecLabel = ""
        bitrateKbps = 0
        sampleRate = 0
        channels = 0
        declaredRate = 0
        decoded = false
        icyBitrate = 0
        lastRecorded = ""
        connectedOnce = false
    }

    /** Le radio HE-AAC dichiarano metà frequenza (e a volte mono): fa fede ciò che esce dal decoder. */
    private fun onDecodedFormat(rate: Int, ch: Int) {
        if (resolving) return
        decoded = true
        sampleRate = rate
        channels = ch
        refineCodec()
    }

    private fun refineCodec() {
        if (codecLabel == "AAC" && decoded && declaredRate > 0 && sampleRate == declaredRate * 2) codecLabel = "HE-AAC"
    }

    private fun codecName(mime: String?, codecs: String?): String {
        val c = codecs.orEmpty()
        return when {
            mime == MimeTypes.AUDIO_AAC || c.startsWith("mp4a.40") ->
                if (c.contains("mp4a.40.5") || c.contains("mp4a.40.29")) "HE-AAC" else "AAC"
            mime == MimeTypes.AUDIO_MPEG -> "MP3"
            mime == MimeTypes.AUDIO_MPEG_L2 -> "MP2"
            mime == MimeTypes.AUDIO_OPUS -> "Opus"
            mime == MimeTypes.AUDIO_VORBIS -> "Vorbis"
            mime == MimeTypes.AUDIO_FLAC -> "FLAC"
            !mime.isNullOrBlank() -> mime.substringAfter('/').uppercase()
            else -> ""
        }
    }

    // ------------------------------------------------------------------ titolo del brano e cronologia

    private fun onSongTitle(raw: String) {
        val t = raw.replace(Regex("\\s+"), " ").trim()
        val st = currentStation
        if (t.isBlank() || t == "-" || (st != null && t.equals(st.name, ignoreCase = true))) {
            if (nowPlaying.isNotEmpty()) {
                nowPlaying = ""
                songCover = ""
                coverJob?.cancel()
                publish()
            }
            return
        }
        if (t != nowPlaying) {
            nowPlaying = t
            songCover = ""
            if (st != null) findCover(st, t)
        }
        publish()
        if (t.length >= 3 && t != lastRecorded && st != null) {
            lastRecorded = t
            history.add(
                HistoryEntry(
                    ts = System.currentTimeMillis(),
                    title = t,
                    stationName = st.name,
                    stationUuid = st.uuid,
                    favicon = st.favicon,
                )
            )
        }
    }

    private fun findCover(st: Station, song: String) {
        coverJob?.cancel()
        if (!settings.songCovers) return
        coverJob = scope.launch {
            delay(300) // alcune radio mandano due titoli di fila al cambio di brano
            val url = SongCovers.find(song) ?: return@launch
            if (nowPlaying != song || currentStation?.uuid != st.uuid) return@launch
            songCover = url
            history.setCover(song, st.uuid, url)
            publish()
        }
    }

    /** Accende o spegne le copertine: vale subito, anche per il brano in onda. */
    fun applySongCovers() {
        val st = currentStation ?: return
        if (!settings.songCovers) {
            coverJob?.cancel()
            songCover = ""
            publish()
        } else if (nowPlaying.isNotBlank() && songCover.isBlank()) {
            findCover(st, nowPlaying)
        }
    }

    /**
     * Brano, radio e copertina nella notifica, sul Bluetooth e in auto. Media3 dà la precedenza ai dati
     * della voce in riproduzione su quelli mandati dalla radio, quindi il titolo va scritto lì.
     * Cambiano solo i dati: l'indirizzo è lo stesso e l'audio non si interrompe.
     */
    private fun publish() {
        val st = currentStation ?: return
        val item = player.currentMediaItem ?: return
        if (StationItems.uuidOf(item.mediaId) != st.uuid) return
        val meta = StationItems.liveMetadata(item.mediaMetadata, st, nowPlaying, songCover)
        if (meta == item.mediaMetadata) return
        player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(meta).build())
    }

    // ------------------------------------------------------------------ avvio e ripresa

    /** Avvia una radio. [queue] è l'elenco da cui proviene (per precedente/successiva). */
    fun play(station: Station, queue: List<Station> = listOf(station), list: String = "") {
        this.queue = queue
        queueList = list
        startStation(station)
    }

    /**
     * All'avvio l'ultima radio è già nel player, ferma e senza usare la rete: così il tasto play dell'auto,
     * del volante o delle cuffie la fa partire anche se l'app non è mai stata aperta sul telefono.
     */
    private fun prime() {
        val st = currentStation ?: return
        if (st.url.isBlank()) return
        urls = listOf(st.url)
        urlIndex = 0
        primed = true
        player.setMediaItem(StationItems.playItem(st, st.url, queueList))
        needsRestart = true
    }

    /** All'apertura dell'app: l'ultima radio ritrova il suo elenco, così precedente/successiva funzionano subito. */
    fun restoreQueue(favorites: List<Station>) {
        val st = currentStation ?: return
        if (queue.isNotEmpty()) return
        val fav = favorites.any { it.uuid == st.uuid }
        queue = if (fav) favorites else listOf(st)
        queueList = if (fav) StationItems.FAVORITES else ""
        prime()
    }

    /** I preferiti hanno cambiato ordine: se si sta ascoltando da lì, si segue il nuovo. */
    fun reorderQueue(list: List<Station>) {
        if (queue.size == list.size && queue.mapTo(HashSet()) { it.uuid } == list.mapTo(HashSet()) { it.uuid }) queue = list
    }

    /** Ferma ricerca dell'indirizzo e nuovi tentativi. */
    private fun cancelPending() {
        resolveJob?.cancel()
        resolving = false
        retry?.let { main.removeCallbacks(it) }
        retry = null
    }

    private fun startStation(st: Station, isRetry: Boolean = false) {
        cancelPending()
        main.removeCallbacksAndMessages(null)
        currentStation = st
        settings.lastStationJson = st.toJson().toString()
        errorText = null
        needsRestart = false
        if (!isRetry) {
            attempts = 0
            notice = null
        }
        networkErrorAt = 0L
        connectedAt = 0L
        established = false
        pauseStartedAt = 0L
        resetStreamInfo()
        resolving = true
        refreshState()
        // l'indirizzo aggiornato si chiede sempre, ma non si aspetta un server lento: si parte con quello noto
        val fresh = scope.async(Dispatchers.IO) {
            try {
                RadioApi.resolveUrl(st)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                st.url
            }
        }
        resolveJob = scope.launch {
            val url = withTimeoutOrNull(RESOLVE_MS) { fresh.await() }
            resolving = false
            urls = (listOfNotNull(url) + st.url + st.alts).filter { it.isNotBlank() }.distinct()
            urlIndex = 0
            if (urls.isEmpty()) {
                errorText = "Questa radio non ha un indirizzo valido."
                refreshState()
                return@launch
            }
            setItem(st, urls[0])
            if (url == null) {
                val late = fresh.await()
                if (currentStation?.uuid == st.uuid && late.isNotBlank() && late !in urls) urls = urls + late
            }
        }
    }

    private fun setItem(st: Station, url: String, insist: Boolean = false) {
        established = insist
        connectedAt = 0L
        primed = false
        player.setMediaItem(StationItems.playItem(st, url, queueList))
        player.prepare()
        // dal player con le dissolvenze: dopo una pausa il volume è a zero e va riportato su
        controls.play()
        refreshState()
    }

    /** Se la riproduzione è partita da fuori (es. Android Auto), si allinea lo stato dell'app. */
    private fun adoptExternalItem(item: MediaItem?) {
        val st = StationItems.stationFrom(item) ?: return
        val uri = item?.localConfiguration?.uri?.toString()
        val sameStation = st.uuid == currentStation?.uuid
        val sameUrl = uri != null && uri == urls.getOrNull(urlIndex)
        if (sameStation && (sameUrl || uri != null && uri in urls)) {
            // scelta di nuovo in auto mentre era in programma un altro tentativo: basta questa
            retry?.let { main.removeCallbacks(it) }
            retry = null
            return
        }
        // scelta fatta in auto: annulla quello che l'app stava ancora cercando
        cancelPending()
        needsRestart = false
        primed = false
        notice = null
        networkErrorAt = 0L
        currentStation = st
        settings.lastStationJson = st.toJson().toString()
        urls = (listOfNotNull(uri) + st.alts).distinct()
        urlIndex = 0
        errorText = null
        attempts = 0
        established = false
        connectedAt = 0L
        resetStreamInfo()
        // in auto si parte subito con l'indirizzo noto; quello aggiornato arriva dopo e serve di riserva
        scope.launch {
            val late = RadioApi.resolveUrl(st)
            if (currentStation?.uuid == st.uuid && late.isNotBlank() && late !in urls) urls = urls + late
        }
        if (queue.none { it.uuid == st.uuid }) queue = emptyList()
    }

    private fun handleError(error: PlaybackException) {
        val st = currentStation ?: return
        // flusso caduto mentre era in pausa: si riparte solo quando si preme play
        if (!player.playWhenReady) {
            needsRestart = true
            refreshState()
            return
        }
        // prima un altro indirizzo della stessa radio
        if (urlIndex + 1 < urls.size) {
            urlIndex++
            setItem(st, urls[urlIndex])
            return
        }
        recover(st, RetryPolicy.isNetwork(error.errorCode), explain(error))
    }

    /** Nuovi tentativi, ripartendo dalla ricerca dell'indirizzo aggiornato; finiti quelli si mostra [message]. */
    private fun recover(st: Station, network: Boolean, message: String) {
        // se aveva suonato per un po' è un problema nuovo: i tentativi ripartono da capo
        if (connectedAt > 0L && SystemClock.elapsedRealtime() - connectedAt > STEADY_MS) attempts = 0
        connectedAt = 0L
        attempts++
        val wait = RetryPolicy.delayMs(network, attempts)
        if (wait != null) {
            notice = if (online) "Riconnessione…" else "Senza rete, riprendo appena torna"
            AppLog.i("Audio", "Tentativo $attempts fra $wait ms (rete ${if (online) "presente" else "assente"})")
            val r = Runnable {
                retry = null
                if (currentStation?.uuid == st.uuid) startStation(st, isRetry = true)
            }
            retry = r
            main.postDelayed(r, wait)
            refreshState()
            return
        }
        // ci si ferma; se torna la rete entro poco la radio riparte da sola
        if (network) networkErrorAt = SystemClock.elapsedRealtime()
        needsRestart = true
        errorText = message
        refreshState()
    }

    /** Il telefono è di nuovo in rete: si riprova subito, senza aspettare il prossimo tentativo. */
    private fun onNetworkBack() {
        val st = currentStation ?: return
        if (!player.playWhenReady) return
        val recentError = errorText != null && networkErrorAt > 0L &&
            SystemClock.elapsedRealtime() - networkErrorAt < RetryPolicy.RESUME_WINDOW_MS
        // il player aspetta fino a cinque secondi fra un tentativo e l'altro: con la rete di nuovo presente si riparte ora
        val stalled = established && player.playbackState == Player.STATE_BUFFERING
        if (retry != null || recentError || stalled) {
            AppLog.i("Audio", "Rete tornata: ricollego ${st.name}")
            attempts = 0
            notice = "Riconnessione…"
            startStation(st, isRetry = true)
        }
    }

    private fun watchNetwork() {
        try {
            val cm = app.getSystemService(android.net.ConnectivityManager::class.java) ?: return
            online = cm.activeNetwork != null
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    val back = !online || retry != null || networkErrorAt > 0L
                    online = true
                    if (back) onNetworkBack()
                }

                override fun onLost(network: android.net.Network) {
                    online = false
                    if (retry != null || (established && player.playbackState == Player.STATE_BUFFERING)) notice = "Senza rete, riprendo appena torna"
                }
            }, main)
        } catch (e: Throwable) {
            AppLog.w("Audio", "Controllo della rete non disponibile", e)
        }
    }

    private fun explain(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            if (online) "La radio non risponde. Riprova più tardi." else "Sei senza rete. La radio riparte appena torna."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            "La radio non risponde (errore del server)."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            "Formato audio non supportato."
        else -> "Impossibile riprodurre questa radio."
    }

    fun resume() {
        val st = currentStation ?: return
        if (needsRestart || errorText != null || player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED
        ) {
            startStation(st)
        } else {
            controls.play()
        }
    }

    fun togglePlayPause() {
        if (resolving || retry != null) {
            cancelPending()
            needsRestart = true
            player.pause()
            refreshState()
            return
        }
        if (wantsPlay) controls.pause() else resume()
    }

    /** Riprende dopo la riconnessione di cuffie/Bluetooth, solo se la pausa era dovuta allo scollegamento. */
    fun resumeAfterReconnect() {
        if (!pausedByNoisy) return
        pausedByNoisy = false
        main.postDelayed({ if (!wantsPlay) resume() }, 1500)
    }

    /** Audio già scaricato e pronto da ascoltare (millisecondi). */
    fun bufferedMs(): Long = if (resolving || retry != null) 0L else player.totalBufferedDuration.coerceAtLeast(0L)

    /** Cambia il buffer: vale dal prossimo avvio o dal prossimo vuoto di rete. */
    fun setBufferMode(mode: Int) {
        settings.bufferMode = mode
        loadControl.mode = BufferMode.of(mode)
    }

    /** Elenco scelto da Android Auto: serve per passare alla radio precedente/successiva anche in auto. */
    fun setQueueFromAuto(stations: List<Station>, list: String) {
        queue = stations
        queueList = list
    }

    fun next() = step(+1)

    fun previous() = step(-1)

    private fun step(delta: Int) {
        val q = queue
        if (q.size < 2) return
        val i = q.indexOfFirst { it.uuid == currentStation?.uuid }
        if (i < 0) return
        play(q[(i + delta + q.size) % q.size], q, queueList)
    }

    // ------------------------------------------------------------------ volume (volume di sistema)

    // getter (senza campo): usabile già dal blocco init
    private val audioManager: android.media.AudioManager
        get() = app.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager

    private fun syncVolume() {
        val am = audioManager
        maxVolume = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        volume = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        muted = am.isStreamMute(android.media.AudioManager.STREAM_MUSIC)
    }

    fun changeVolume(v: Int) {
        val n = v.coerceIn(0, maxVolume)
        audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, n, 0)
        if (n > 0 && audioManager.isStreamMute(android.media.AudioManager.STREAM_MUSIC)) {
            audioManager.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_UNMUTE, 0)
        }
        syncVolume()
    }

    fun toggleMute() {
        val m = audioManager.isStreamMute(android.media.AudioManager.STREAM_MUSIC)
        audioManager.adjustStreamVolume(
            android.media.AudioManager.STREAM_MUSIC,
            if (m) android.media.AudioManager.ADJUST_UNMUTE else android.media.AudioManager.ADJUST_MUTE, 0
        )
        syncVolume()
    }

    /** Collega il servizio in background (notifica, controlli multimediali, Android Auto). */
    fun connectService() {
        try {
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            controllerFuture = MediaController.Builder(app, token).buildAsync()
        } catch (e: Throwable) {
            AppLog.e("Audio", "Servizio di riproduzione non collegato", e)
        }
    }

    companion object {
        private const val STALE_MS = 20_000L
        /** Attesa massima dell'indirizzo aggiornato prima di partire con quello noto. */
        private const val RESOLVE_MS = 700L
        private const val MAX_RECENT = 12

        /** Ascolto continuo oltre il quale una caduta conta come un problema nuovo. */
        private const val STEADY_MS = 10_000L
    }

    /** Volume multimediale del telefono come fattore lineare (0 dB = 1), per la loudness. */
    private fun updateListenVolume() {
        try {
            val am = app.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            val idx = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val db = if (android.os.Build.VERSION.SDK_INT >= 28) {
                am.getStreamVolumeDb(android.media.AudioManager.STREAM_MUSIC, idx, android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            } else {
                // stima: la scala di Android copre circa 60 dB
                if (idx == 0) -60f else -60f * (1f - idx.toFloat() / max)
            }
            eqProcessor.listenVolume = if (db.isFinite()) Math.pow(10.0, db.coerceIn(-80f, 0f) / 20.0) else 1.0
        } catch (_: Throwable) {
            eqProcessor.listenVolume = 1.0
        }
    }


    // ------------------------------------------------------------------ volume digitale (DVC)

    /** Alza o abbassa il volume digitale di 2 dB; false se il DVC è spento (allora decide Android). */
    fun stepDvc(up: Boolean): Boolean {
        val s = settings.dsp
        if (!s.master || !s.dvc) return false
        val v = (s.dvcDb + if (up) 2f else -2f).coerceIn(DspSettings.DVC_MIN_DB, 0f)
        if (v != s.dvcDb) settings.updateDsp { it.copy(dvcDb = v) }
        return true
    }

}
