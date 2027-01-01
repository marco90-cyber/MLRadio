package com.marco.mlradio.audio

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import com.marco.mlradio.MLRadioApp
import com.marco.mlradio.MainActivity
import com.marco.mlradio.R
import com.marco.mlradio.data.Logos
import com.marco.mlradio.data.Station
import com.marco.mlradio.util.AppLog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Servizio in background: notifica con controlli, riproduzione a schermo spento e Android Auto
 * (il catalogo che si sfoglia in auto è in [AutoLibrary]).
 */
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as MLRadioApp
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaLibrarySession.Builder(this, RadioPlayer(app), AutoLibrary(app))
            .setSessionActivity(openApp)
            .build()
        // il tasto «Metti nei preferiti» cambia aspetto a seconda della radio in ascolto
        app.appScope.launch {
            snapshotFlow {
                val st = app.engine.currentStation
                st?.uuid to (st != null && app.favorites.items.any { it.uuid == st.uuid })
            }.distinctUntilChanged().collect { (id, fav) ->
                session?.setCustomLayout(if (id == null) emptyList() else listOf(favButton(fav)))
            }
        }
        // le schede di Android Auto si aggiornano subito quando cambiano le radio o i loro loghi
        fun follow(id: String, list: () -> List<Station>) {
            app.appScope.launch {
                snapshotFlow { list().map { it.uuid to Logos.urlFor(it) } }.distinctUntilChanged().drop(1).collect {
                    session?.notifyChildrenChanged(id, it.size, null)
                }
            }
        }
        follow(AutoLibrary.FAVORITES) { app.favorites.items }
        follow(AutoLibrary.RECENT) { app.recent.items }
        follow(AutoLibrary.CUSTOM) { app.custom.items }
        follow(AutoLibrary.EXPLORE) { app.custom.items.take(1) } // «Le mie radio» compare con la prima radio aggiunta
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }

    /**
     * Il player visto da notifica e Android Auto: «precedente/successiva» passano alla radio
     * precedente/successiva dell'elenco da cui si è partiti (preferiti, paese, regione...).
     */
    private class RadioPlayer(private val app: MLRadioApp) : ForwardingPlayer(app.engine.controls) {
        private val extra = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_PLAY_PAUSE,
            ).build()

        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon().addAll(extra).build()

        override fun isCommandAvailable(command: Int): Boolean =
            extra.contains(command) || super.isCommandAvailable(command)

        override fun hasNextMediaItem(): Boolean = app.engine.queue.size > 1
        override fun hasPreviousMediaItem(): Boolean = app.engine.queue.size > 1

        // se la radio scelta non è ancora partita (pausa durante il collegamento) va avviata, non ripresa
        override fun play() {
            if (app.engine.needsRestart) app.engine.resume() else super.play()
            if (!super.getPlayWhenReady() && !app.engine.wantsPlay) AppLog.w("Audio", "Android non ha concesso l'audio")
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (playWhenReady) play() else super.setPlayWhenReady(false)
        }

        override fun prepare() {
            // play() la avvia da capo: prepararla prima aprirebbe due collegamenti
            if (!app.engine.needsRestart) super.prepare()
        }

        // in auto il messaggio dell'app in italiano al posto di «Source error», e niente durante i tentativi
        override fun getPlayerError(): PlaybackException? {
            val e = super.getPlayerError() ?: return null
            val text = app.engine.errorText ?: return null
            return PlaybackException(text, e, e.errorCode)
        }

        override fun seekToNext() = app.engine.next()
        override fun seekToNextMediaItem() = app.engine.next()
        override fun seekToPrevious() = app.engine.previous()
        override fun seekToPreviousMediaItem() = app.engine.previous()
    }

    companion object {
        fun favButton(isFav: Boolean): CommandButton =
            CommandButton.Builder()
                .setDisplayName(if (isFav) "Togli dai preferiti" else "Metti nei preferiti")
                .setIconResId(if (isFav) R.drawable.ic_fav_on else R.drawable.ic_fav_off)
                .setSessionCommand(
                    SessionCommand(if (isFav) AutoLibrary.CMD_FAV_REMOVE else AutoLibrary.CMD_FAV_ADD, Bundle.EMPTY)
                )
                .setEnabled(true)
                .build()
    }
}
