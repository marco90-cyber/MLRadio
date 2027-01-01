package com.marco.mlradio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class DiskCacheTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun keepsFreshAnswersAndRefreshesOldOnes() {
        val c = DiskCache(tmp.newFolder())
        val t = 1_800_000_000_000L
        assertEquals("uno", c.get("k", 1000, t) { "uno" })
        assertEquals("uno", c.get("k", 1000, t + 900) { "due" })
        assertEquals("due", c.get("k", 1000, t + 5000) { "due" })
        assertEquals("altro", c.get("k2", 1000, t) { "altro" })
    }

    @Test
    fun withoutNetworkAnOldCopyIsBetterThanNothing() {
        val c = DiskCache(tmp.newFolder())
        val t = 1_800_000_000_000L
        c.get("k", 1000, t) { "ieri" }
        assertEquals("ieri", c.get("k", 1000, t + 90_000_000) { throw IOException("senza rete") })
        assertThrows(IOException::class.java) { c.get("mai vista", 1000, t) { throw IOException("senza rete") } }
    }

    @Test
    fun sameRequestTogetherDownloadsOnce() {
        val c = DiskCache(tmp.newFolder())
        val n = AtomicInteger()
        val go = CountDownLatch(1)
        val all = List(8) { thread { go.await(); c.get("k", 60_000) { n.incrementAndGet(); Thread.sleep(50); "x" } } }
        go.countDown()
        all.forEach { it.join() }
        assertEquals(1, n.get())
    }

    @Test
    fun doesNotGrowForever() {
        val dir = tmp.newFolder()
        val c = DiskCache(dir, maxFiles = 5)
        repeat(20) { c.get("k$it", 1000, 1_800_000_000_000L + it * 1000L) { "x" } }
        assertTrue(dir.listFiles()!!.size <= 5)
    }
}
