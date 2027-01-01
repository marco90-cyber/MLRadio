package com.marco.mlradio.audio

import androidx.media3.common.PlaybackException

/** Quando e quante volte riprovare se il flusso cade. */
object RetryPolicy {
    private val NETWORK_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000, 30_000, 30_000, 30_000)
    private const val OTHER_MS = 2_000L
    private const val OTHER_MAX = 2

    /** Se la rete torna entro questo tempo dall'errore la radio riparte da sola. */
    const val RESUME_WINDOW_MS = 10 * 60_000L

    /** Errori di rete: passano da soli (galleria, cambio fra Wi-Fi e dati mobili), conviene insistere. */
    fun isNetwork(code: Int): Boolean = when (code) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT,
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> true
        else -> false
    }

    /** Attesa prima del tentativo numero [attempt] (da 1); null = basta riprovare, si mostra l'errore. */
    fun delayMs(network: Boolean, attempt: Int): Long? = when {
        attempt < 1 -> null
        network -> NETWORK_MS.getOrNull(attempt - 1)
        attempt <= OTHER_MAX -> OTHER_MS
        else -> null
    }
}
