package com.marco.mlradio.audio

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {

    @Test
    fun networkErrorsInsistLongerAndSlowDown() {
        val waits = (1..20).mapNotNull { RetryPolicy.delayMs(network = true, attempt = it) }
        assertTrue(waits.size in 6..10)
        assertEquals(waits.sorted(), waits)
        assertTrue("circa due minuti in tutto", waits.sum() in 60_000..180_000)
    }

    @Test
    fun otherErrorsStopSoon() {
        assertEquals(2_000L, RetryPolicy.delayMs(network = false, attempt = 1))
        assertNull(RetryPolicy.delayMs(network = false, attempt = 3))
        assertNull(RetryPolicy.delayMs(network = true, attempt = 0))
    }

    @Test
    fun tellsNetworkErrorsFromBrokenStations() {
        assertTrue(RetryPolicy.isNetwork(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertFalse(RetryPolicy.isNetwork(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(RetryPolicy.isNetwork(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
    }

    @Test
    fun bufferModesAreOrdered() {
        val all = BufferMode.entries
        assertEquals(all.sortedBy { it.startMs }, all.toList())
        assertEquals(all.sortedBy { it.restartMs }, all.toList())
        assertEquals(BufferMode.BALANCED, BufferMode.of(1))
        assertEquals(BufferMode.BALANCED, BufferMode.of(9))
    }
}
