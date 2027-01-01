package com.marco.mlradio.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

/** Quanto audio accumulare prima di partire ([startMs]) e prima di riprendere dopo un vuoto ([restartMs]). */
enum class BufferMode(val startMs: Int, val restartMs: Int) {
    FAST(700, 1500),
    BALANCED(2500, 5000),
    STABLE(7000, 12000);

    companion object {
        fun of(i: Int): BufferMode = entries.getOrElse(i) { BALANCED }
    }
}

/** Buffer regolabile mentre la radio suona: la scelta vale dal prossimo avvio o dal prossimo vuoto di rete. */
@OptIn(UnstableApi::class)
class RadioLoadControl : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    60_000,
    120_000,
    BufferMode.BALANCED.startMs,
    BufferMode.BALANCED.restartMs,
    DefaultLoadControl.DEFAULT_TARGET_BUFFER_BYTES,
    DefaultLoadControl.DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS,
    DefaultLoadControl.DEFAULT_BACK_BUFFER_DURATION_MS,
    DefaultLoadControl.DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME,
) {
    @Volatile
    var mode: BufferMode = BufferMode.BALANCED

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val m = mode
        var needUs = (if (parameters.rebuffering) m.restartMs else m.startMs) * 1000L
        // nelle dirette HLS non si può accumulare più di quanto il server tiene da parte
        if (parameters.targetLiveOffsetUs != C.TIME_UNSET) needUs = minOf(parameters.targetLiveOffsetUs / 2, needUs)
        return parameters.bufferedDurationUs >= needUs
    }
}
