package com.marco.mlradio.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Tentativi del player quando il flusso cade.
 *
 * Se la radio stava già suonando si insiste per circa tre minuti senza uscire dallo stato «caricamento»:
 * in auto una galleria non fa comparire una schermata d'errore, e a schermo spento il servizio resta attivo.
 * Se invece la radio non si è mai sentita ci si arrende presto, per provare un altro indirizzo.
 */
@OptIn(UnstableApi::class)
class StreamRetry(private val playing: () -> Boolean) : DefaultLoadErrorHandlingPolicy() {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        if (playing()) KEEP_TRYING else FIRST_TRY

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val e = loadErrorInfo.exception
        // «non trovato» o «vietato» al primo collegamento: riprovare lo stesso indirizzo non serve
        if (!playing() && e is HttpDataSource.InvalidResponseCodeException && isFinal(e.responseCode)) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    companion object {
        private const val KEEP_TRYING = 40
        private const val FIRST_TRY = 2
        fun isFinal(code: Int): Boolean = code in 400..499 && code != 408 && code != 429
    }
}
