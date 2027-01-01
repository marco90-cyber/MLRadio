package com.marco.mlradio.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.marco.mlradio.MLRadioApp
import com.marco.mlradio.audio.PlayerEngine
import com.marco.mlradio.audio.StationItems
import com.marco.mlradio.data.HistoryStore
import com.marco.mlradio.data.Settings
import com.marco.mlradio.data.Station
import com.marco.mlradio.data.StationStore
import com.marco.mlradio.feedback.Haptics

/** Stato condiviso dell'interfaccia (vive quanto l'app, quindi resta anche se l'Activity viene ricreata). */
class AppEnv(val app: MLRadioApp) {
    val settings: Settings get() = app.settings
    val engine: PlayerEngine get() = app.engine
    val feedback: Haptics get() = app.haptics
    val favorites: StationStore get() = app.favorites
    val custom: StationStore get() = app.custom
    val recent: StationStore get() = app.recent
    val history: HistoryStore get() = app.history

    /** 0 Preferiti, 1 Esplora, 2 Cronologia, 3 Impostazioni */
    private var tabState by mutableIntStateOf(0)
    var tab: Int
        get() = tabState
        set(v) {
            if (v != tabState) {
                val names = listOf("Preferiti", "Esplora", "Cronologia", "Impostazioni")
                com.marco.mlradio.util.AppLog.i("UI", "Scheda: ${names.getOrElse(v) { v.toString() }}")
            }
            tabState = v
        }
    var showPlayer by mutableStateOf(false)
    var showEq by mutableStateOf(false)
    var showAbout by mutableStateOf(false)
    var addDialog by mutableStateOf(false)

    /** Radio di cui si sta cambiando il logo (finestra «Cambia logo»). */
    var logoFor by mutableStateOf<Station?>(null)

    /** Radio per cui si cerca il logo sul web (pagina di ricerca immagini). */
    var webLogoFor by mutableStateOf<Station?>(null)

    val explore = ExploreState(this)

    /** Curva calcolata dal motore nativo per l'equalizzatore. */
    val preview by lazy { com.marco.mlradio.audio.DspPreview() }

    fun play(st: Station, queue: List<Station>) {
        app.directory.remember(queue)
        // in auto la scheda Preferiti evidenzia la radio in ascolto anche se è partita dal telefono
        engine.play(st, queue, if (queue == favorites.items) StationItems.FAVORITES else "")
    }

    /** Da «Ascoltate di recente»: se è un preferito la scala di sintonia è quella dei preferiti. */
    fun playRecent(st: Station) {
        val favs = favorites.items
        // i preferiti hanno l'indirizzo aggiornato a ogni avvio, le recenti quello dell'ultimo ascolto
        val fav = favs.firstOrNull { it.uuid == st.uuid }
        if (fav != null) play(fav, favs) else play(st, recent.items)
    }

    /** Salva il nuovo ordine dei preferiti, anche per i tasti precedente/successiva. */
    fun reorderFavorites(list: List<Station>) {
        val now = favorites.items
        // se nel frattempo i preferiti sono cambiati (es. dall'auto) non si perde nulla
        val order = list.withIndex().associate { it.value.uuid to it.index }
        favorites.replaceAll(now.sortedBy { order[it.uuid] ?: Int.MAX_VALUE })
        engine.reorderQueue(favorites.items)
    }

    fun toggleFavorite(st: Station) {
        favorites.toggle(st)
    }
}
