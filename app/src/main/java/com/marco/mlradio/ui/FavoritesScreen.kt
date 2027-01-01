@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.marco.mlradio.ui

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.marco.mlradio.data.Station
import kotlinx.coroutines.launch

@Composable
fun FavoritesScreen(env: AppEnv) {
    val favs = env.favorites.items
    val recent = env.recent.items
    val s = env.settings
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Preferiti") },
            actions = {
                if (favs.isNotEmpty()) {
                    IconButton(onClick = { s.favoritesGrid = !s.favoritesGrid }) {
                        Icon(
                            if (s.favoritesGrid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                            contentDescription = if (s.favoritesGrid) "Mostra in elenco" else "Mostra come tasti memoria"
                        )
                    }
                }
                IconButton(onClick = { env.addDialog = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "Aggiungi una radio")
                }
            }
        )
        when {
            favs.isEmpty() -> {
                if (recent.isNotEmpty()) RecentRow(env, recent, 16.dp)
                EmptyState(
                    icon = Icons.Filled.FavoriteBorder,
                    title = "Nessun preferito",
                    text = "Cerca una radio in Esplora e tocca il cuore per aggiungerla qui. " +
                        "Puoi anche aggiungere una radio con il suo indirizzo (tasto +).",
                    action = "Esplora le radio" to { env.tab = 1 }
                )
            }
            s.favoritesGrid -> MemoryKeys(env, favs, recent)
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (recent.isNotEmpty()) {
                    item(key = "recent") { RecentRow(env, recent, 16.dp) }
                    item(key = "title") { SectionTitle("I tuoi preferiti") }
                }
                items(favs, key = { "f-" + it.uuid }) { st -> StationItem(env, st, favs) }
            }
        }
    }
}

/** Ultime radio ascoltate, la più recente per prima. */
@Composable
private fun RecentRow(env: AppEnv, recent: List<Station>, side: Dp) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Ascoltate di recente", modifier = Modifier.padding(start = side, end = side, top = 4.dp, bottom = 10.dp),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(recent, key = { it.uuid }) { st ->
                Column(
                    Modifier
                        .width(68.dp)
                        .clip(RecentShape)
                        .clickable(onClickLabel = "Ascolta") { env.playRecent(st) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    StationLogo(st, 64.dp)
                    Text(
                        st.name, modifier = Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private const val KEY = "f-"
private val RecentShape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
private val KeyShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 6.dp)

/** Spostamento di un tasto memoria: tiene l'ordine provvisorio finché non si lascia il dito. */
private class KeyDrag(val grid: LazyGridState) {
    var id by mutableStateOf<String?>(null)
    var order by mutableStateOf<List<Station>>(emptyList())
    private var start = Offset.Zero
    private var total by mutableStateOf(Offset.Zero)

    /** Tasto appena lasciato e quanto gli manca per tornare al suo posto. */
    private var dropped by mutableStateOf<String?>(null)
    private var rest by mutableStateOf(Offset.Zero)

    private fun cell(uuid: String): LazyGridItemInfo? =
        grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == KEY + uuid }

    private fun at(c: LazyGridItemInfo) = Offset(c.offset.x.toFloat(), c.offset.y.toFloat())

    fun begin(st: Station, list: List<Station>) {
        val c = cell(st.uuid) ?: return
        order = list
        start = at(c)
        total = Offset.Zero
        id = st.uuid
    }

    fun move(d: Offset) {
        if (id == null) return
        total += d
        reorder()
    }

    /** Scambia i posti quando il centro del tasto entra in un'altra cella. */
    fun reorder() {
        val me = id ?: return
        val c = cell(me) ?: return
        val x = start.x + total.x + c.size.width / 2f
        val y = start.y + total.y + c.size.height / 2f
        val over = grid.layoutInfo.visibleItemsInfo.firstOrNull { o ->
            val k = o.key
            k is String && k.startsWith(KEY) && k != KEY + me &&
                x >= o.offset.x && x < o.offset.x + o.size.width && y >= o.offset.y && y < o.offset.y + o.size.height
        } ?: return
        val from = order.indexOfFirst { it.uuid == me }
        val to = order.indexOfFirst { KEY + it.uuid == over.key }
        if (from < 0 || to < 0) return
        // la griglia tiene ferma la prima cella visibile: se è coinvolta nello scambio non deve inseguirla
        if (over.index == grid.firstVisibleItemIndex || c.index == grid.firstVisibleItemIndex) {
            grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        }
        order = order.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Scostamento da disegnare: il tasto resta sotto il dito anche quando la griglia si riordina o scorre. */
    fun shift(uuid: String): Offset {
        if (uuid != id) return if (uuid == dropped) rest else Offset.Zero
        val c = cell(uuid) ?: return Offset.Zero
        return start + total - at(c)
    }

    /** Spinta della griglia quando il tasto è vicino ai bordi (pixel per fotogramma). */
    fun push(zone: Float): Float {
        val c = cell(id ?: return 0f) ?: return 0f
        val top = start.y + total.y
        val bottom = top + c.size.height
        val info = grid.layoutInfo
        return when {
            top < info.viewportStartOffset + zone / 3 -> -zone / 6
            bottom > info.viewportEndOffset - zone / 3 -> zone / 6
            else -> 0f
        }
    }

    val travelled: Float get() = total.getDistance()

    /** Fine dello spostamento: [land] porta il tasto nella sua cella con un piccolo movimento. */
    fun end() {
        val me = id ?: return
        rest = shift(me)
        dropped = me
        id = null
        total = Offset.Zero
    }

    suspend fun land() {
        if (rest == Offset.Zero) return
        animate(Offset.VectorConverter, rest, Offset.Zero) { v, _ -> rest = v }
    }
}

/** Preferiti come i tasti memoria di un'autoradio: numerati, grandi, da riordinare trascinandoli. */
@Composable
private fun MemoryKeys(env: AppEnv, favs: List<Station>, recent: List<Station>) {
    val grid = rememberLazyGridState()
    val drag = remember(grid) { KeyDrag(grid) }
    val zone = with(LocalDensity.current) { 72.dp.toPx() }
    val shown = if (drag.id != null) drag.order else favs

    // vicino ai bordi la griglia scorre, così si può portare un tasto anche fuori dalla parte visibile
    LaunchedEffect(drag.id) {
        while (drag.id != null) {
            withFrameNanos { }
            val push = drag.push(zone)
            if (push != 0f) {
                grid.scrollBy(push)
                drag.reorder()
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 14.dp
        val room = maxWidth - 32.dp
        val columns = ((room + gap) / (104.dp + gap)).toInt().coerceAtLeast(3)
        val cell = (room - gap * (columns - 1)) / columns
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (recent.isNotEmpty()) {
                item(key = "recent", span = { GridItemSpan(maxLineSpan) }) {
                    // arriva fino ai bordi dello schermo anche dentro i margini della griglia
                    Box(
                        Modifier.layout { measurable, c ->
                            val out = 16.dp.roundToPx()
                            val w = c.maxWidth + out * 2
                            val p = measurable.measure(c.copy(minWidth = w, maxWidth = w))
                            layout(c.maxWidth, p.height) { p.place(-out, 0) }
                        }
                    ) { RecentRow(env, recent, 16.dp) }
                }
                item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "I tuoi preferiti", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            itemsIndexed(shown, key = { _, st -> KEY + st.uuid }) { i, st ->
                val moving = drag.id == st.uuid
                MemoryKey(
                    env, st, i, cell, drag,
                    if (moving) Modifier.zIndex(1f) else Modifier.animateItem()
                )
            }
            if (favs.size > 1) {
                item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Tieni premuto un tasto e trascinalo per cambiare l'ordine.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryKey(
    env: AppEnv, st: Station, index: Int, size: Dp, drag: KeyDrag, modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val moving = drag.id == st.uuid
    val lift by animateFloatAsState(if (moving) 1.08f else 1f, label = "tasto")
    val playing = env.engine.currentStation?.uuid == st.uuid && env.engine.wantsPlay
    var menu by remember { mutableStateOf(false) }
    val slop = with(LocalDensity.current) { 10.dp.toPx() }
    val scope = rememberCoroutineScope()

    Box(
        modifier.graphicsLayer {
            val d = drag.shift(st.uuid)
            translationX = d.x
            translationY = d.y
            alpha = if (st.online) 1f else 0.5f
            // gli angoli servono all'effetto del tocco; il tasto sollevato invece può uscire dalla cella
            shape = KeyShape
            clip = drag.id != st.uuid
        }
    ) {
        Column(
            Modifier
                .width(size)
                .clickable(onClickLabel = "Ascolta") { env.play(st, env.favorites.items) }
                .pointerInput(st.uuid) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            env.feedback.detent()
                            drag.begin(st, env.favorites.items)
                        },
                        onDragEnd = {
                            if (drag.travelled < slop) menu = true else env.reorderFavorites(drag.order)
                            drag.end()
                            scope.launch { drag.land() }
                        },
                        onDragCancel = {
                            drag.end()
                            scope.launch { drag.land() }
                        },
                        onDrag = { change, d ->
                            change.consume()
                            drag.move(d)
                        },
                    )
                }
                // dentro al riconoscimento del gesto: l'ingrandimento non altera la misura dello spostamento
                .graphicsLayer {
                    scaleX = lift
                    scaleY = lift
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StationLogo(
                st, size,
                // anello staccato dal logo: si vede anche quando il logo ha lo stesso colore
                if (playing) Modifier.border(3.dp, cs.primary, logoShape(size)).border(6.dp, cs.surface, logoShape(size))
                else Modifier
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${index + 1}", style = MaterialTheme.typography.labelMedium.copy(fontFamily = DialFont),
                    color = if (playing) cs.primary else cs.onSurfaceVariant
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    st.name, style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (playing) FontWeight.Bold else FontWeight.Medium,
                    color = if (playing) cs.primary else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (index > 0) {
                DropdownMenuItem(
                    text = { Text("Sposta al primo posto") }, leadingIcon = { Icon(Icons.Filled.VerticalAlignTop, null) },
                    onClick = { menu = false; env.reorderFavorites(listOf(st) + env.favorites.items.filter { it.uuid != st.uuid }) }
                )
            }
            DropdownMenuItem(
                text = { Text("Cambia logo") }, leadingIcon = { Icon(Icons.Filled.Image, null) },
                onClick = { menu = false; env.logoFor = st }
            )
            DropdownMenuItem(
                text = { Text("Togli dai preferiti") }, leadingIcon = { Icon(Icons.Filled.HeartBroken, null) },
                onClick = { menu = false; env.favorites.remove(st.uuid) }
            )
        }
    }
}
