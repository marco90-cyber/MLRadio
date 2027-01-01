package com.marco.mlradio.ui

import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marco.mlradio.data.Station
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Carattere stretto per la scala e i dati del flusso, come le cifre stampate sui frontali delle radio. */
val DialFont: FontFamily by lazy { FontFamily(Typeface.create("sans-serif-condensed-medium", Typeface.NORMAL)) }

private val Step = 104.dp
private const val MINOR = 8

/**
 * Scala di sintonia: ogni radio dell'elenco ha la sua tacca, la lancetta al centro resta ferma e la scala
 * le scorre sotto insieme ai loghi. Si può trascinare (più veloce dei loghi) o toccare una tacca.
 * [onTune] riceve true quando il dito inizia a muoverla e false quando si è fermata.
 */
@Composable
fun TuningDial(
    stations: List<Station>,
    pager: PagerState,
    onTune: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val tune by rememberUpdatedState(onTune)
    val stepPx = with(LocalDensity.current) { Step.toPx() }
    val labels = remember(stations) { stations.map { stationInitials(it.name) } }
    val measurer = rememberTextMeasurer(cacheSize = 48)
    val style = TextStyle(fontFamily = DialFont, fontSize = 20.sp)
    val cs = MaterialTheme.colorScheme
    val needle = cs.primary
    val strong = cs.onSurface
    val soft = cs.onSurfaceVariant
    val last = stations.lastIndex
    // solo l'ultimo trascinamento può dichiarare la scala ferma
    val turn = remember { intArrayOf(0) }

    fun settleOn(page: Int) {
        val mine = ++turn[0]
        tune(true)
        scope.launch {
            try {
                pager.animateScrollToPage(page.coerceIn(0, last.coerceAtLeast(0)))
            } finally {
                if (turn[0] == mine) tune(false)
            }
        }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(84.dp)
            .clearAndSetSemantics {
                contentDescription = "Scala di sintonia: radio ${pager.currentPage + 1} di ${stations.size}"
            }
            .pointerInput(stations) {
                detectTapGestures { o ->
                    settleOn(pager.currentPage + ((o.x - size.width / 2f) / stepPx).roundToInt())
                }
            }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { d ->
                    val info = pager.layoutInfo
                    pager.dispatchRawDelta(-d * (info.pageSize + info.pageSpacing) / stepPx)
                },
                onDragStarted = {
                    turn[0]++
                    tune(true)
                    pager.stopScroll()
                },
                onDragStopped = { velocity ->
                    val now = pager.currentPage + pager.currentPageOffsetFraction
                    settleOn((now - velocity * 0.18f / stepPx).roundToInt())
                },
            )
    ) {
        // la posizione si legge qui, in fase di disegno: scorrendo non si ricompone nulla
        val pos = pager.currentPage + pager.currentPageOffsetFraction
        val mid = size.width / 2f
        val base = size.height - 10.dp.toPx()
        val reach = mid / stepPx
        val from = floor((pos - reach) * MINOR).toInt().coerceAtLeast(0)
        val to = floor((pos + reach) * MINOR).toInt().coerceAtMost(last * MINOR)
        for (i in from..to) {
            val far = i.toFloat() / MINOR - pos
            val x = mid + far * stepPx
            val edge = 1f - (abs(far) / reach).coerceIn(0f, 1f)
            val fade = (edge * 2.2f).coerceIn(0f, 1f)
            val major = i % MINOR == 0
            val h = when {
                major -> 24.dp
                i % (MINOR / 2) == 0 -> 15.dp
                else -> 9.dp
            }.toPx()
            drawLine(
                color = (if (major) strong else soft).copy(alpha = fade * if (major) 0.9f else 0.45f),
                start = Offset(x, base - h),
                end = Offset(x, base),
                strokeWidth = (if (major) 2.dp else 1.dp).toPx(),
                cap = StrokeCap.Round,
            )
            if (major) {
                val near = 1f - abs(far).coerceIn(0f, 1f)
                val text = measurer.measure(labels[i / MINOR], style, maxLines = 1, softWrap = false)
                val y = 12.dp.toPx()
                scale(0.78f + 0.30f * near, pivot = Offset(x, y + text.size.height / 2f)) {
                    drawText(text, lerp(soft, needle, near), Offset(x - text.size.width / 2f, y), alpha = fade)
                }
            }
        }
        // lancetta
        val w = 4.dp.toPx()
        drawRoundRect(
            needle,
            topLeft = Offset(mid - w / 2f, base - 32.dp.toPx()),
            size = Size(w, 38.dp.toPx()),
            cornerRadius = CornerRadius(w / 2f),
        )
    }
}
