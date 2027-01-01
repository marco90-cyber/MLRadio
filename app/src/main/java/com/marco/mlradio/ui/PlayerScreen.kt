@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.marco.mlradio.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.marco.mlradio.audio.EngineState
import com.marco.mlradio.audio.PlayerEngine
import com.marco.mlradio.data.SongTitle
import com.marco.mlradio.data.Station
import com.marco.mlradio.data.flagEmoji
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private fun statusText(e: PlayerEngine): String = when (e.state) {
    EngineState.IDLE -> "Pronta"
    EngineState.CONNECTING -> e.notice ?: "Connessione…"
    EngineState.BUFFERING -> e.notice ?: "Caricamento…"
    EngineState.PLAYING -> "In onda"
    EngineState.PAUSED -> "In pausa"
    EngineState.ERROR -> "Errore"
}

private fun khz(sr: Int): String =
    if (sr % 1000 == 0) "${sr / 1000}" else String.format(Locale.ITALY, "%.1f", sr / 1000.0)

private fun channelsText(n: Int): String = when (n) {
    0 -> "–"
    1 -> "Mono"
    2 -> "Stereo"
    else -> "$n"
}

/**
 * Player a schermo intero, pensato come il frontale di una radio: logo, scala di sintonia, display con il
 * brano e i dati del flusso, comandi. I colori sono quelli del logo della radio (disattivabile).
 */
@Composable
fun PlayerScreen(env: AppEnv) {
    val engine = env.engine
    val st = engine.currentStation
    val tint = if (env.settings.logoColors) LogoLooks.tintOf(st) else null
    val dark = LocalDarkTheme.current
    val base = MaterialTheme.colorScheme
    val scheme = remember(base, tint, dark) { if (tint == null) base else stationScheme(base, tint, dark) }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            PlayerBody(env, st)
        }
    }
}

@Composable
private fun PlayerBody(env: AppEnv, st: Station?) {
    val engine = env.engine
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val glow by animateColorAsState(lerp(cs.surface, cs.primaryContainer, 0.75f), tween(600), label = "sfondo")
    val ground by animateColorAsState(cs.surface, tween(600), label = "fondo")

    // trascinando verso il basso dall'inizio della pagina il player si abbassa e si chiude
    var pull by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(env.showPlayer) { if (env.showPlayer) pull = 0f }
    val closeAt = with(LocalDensity.current) { 130.dp.toPx() }
    val sheet = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull <= 0f || available.y >= 0f) return Offset.Zero
                val used = maxOf(available.y, -pull)
                pull += used
                return Offset(0f, used)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                pull += available.y
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull <= 0f) return Velocity.Zero
                if (pull > closeAt || available.y > 2200f) env.showPlayer = false
                else animate(pull, 0f, animationSpec = tween(220)) { v, _ -> pull = v }
                return available
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = pull }
            .drawBehind { drawRect(Brush.verticalGradient(0f to glow, 0.62f to ground)) }
            .blockTouches()
            .safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
      // logo, frontale e informazioni scorrono; i comandi restano fermi in basso, sempre a portata di dito
      val scroll = rememberScrollState()
      Column(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .nestedScroll(sheet)
            .drawWithContent {
                drawContent()
                // sfumatura sopra i comandi: fa capire che sotto c'è altro
                if (scroll.canScrollForward) {
                    val h = 36.dp.toPx()
                    drawRect(
                        Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground), startY = size.height - h, endY = size.height),
                        topLeft = Offset(0f, size.height - h)
                    )
                }
            }
            .verticalScroll(scroll),
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        val stations = remember(engine.queue, st?.uuid) {
            val q = engine.queue
            if (q.any { it.uuid == st?.uuid }) q else listOfNotNull(st)
        }
        TopRow(env, st, stations)
        Spacer(Modifier.height(6.dp))
        if (st == null) {
            RadioPlaceholder(200.dp)
            Spacer(Modifier.height(20.dp))
            Text("Nessuna radio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        } else {
            key(stations) { Tuner(env, st, stations) }
        }
        if (st != null) {
            Spacer(Modifier.height(14.dp))
            StationDetails(st) { url -> openUrl(ctx, url) }
        }
        Spacer(Modifier.height(14.dp))
      }
      Spacer(Modifier.height(10.dp))
      Controls(env, st)
      Spacer(Modifier.height(4.dp))
      VolumeRow(engine)
      Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TopRow(env: AppEnv, st: Station?, stations: List<Station>) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { env.showPlayer = false }) {
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Chiudi il player", modifier = Modifier.size(32.dp))
        }
        val i = stations.indexOfFirst { it.uuid == st?.uuid }
        Text(
            if (stations.size > 1 && i >= 0) "Radio ${i + 1} di ${stations.size}" else "In riproduzione",
            modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            IconButton(onClick = { menu = true }, enabled = st != null) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Altro")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Cambia logo") },
                    leadingIcon = { Icon(Icons.Filled.Image, null) },
                    onClick = { menu = false; env.logoFor = st }
                )
                if (st != null && st.homepage.startsWith("http")) {
                    DropdownMenuItem(
                        text = { Text("Apri il sito della radio") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                        onClick = { menu = false; openUrl(ctx, st.homepage) }
                    )
                }
            }
        }
    }
}

/** Loghi da scorrere, nome della radio e frontale con la scala di sintonia: si muovono insieme. */
@Composable
private fun Tuner(env: AppEnv, st: Station, stations: List<Station>) {
    val engine = env.engine
    val index = stations.indexOfFirst { it.uuid == st.uuid }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = index) { stations.size }
    // distingue il dito dell'utente dagli spostamenti comandati (tasti, notifica, auto)
    var byUser by remember { mutableStateOf(false) }
    var onDial by remember { mutableStateOf(false) }

    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) byUser = true }
    }
    // si cambia radio solo quando tutto è fermo: scorrendone dieci se ne avvia una sola
    fun commit() {
        if (!byUser || onDial || pager.isScrollInProgress) return
        byUser = false
        val chosen = stations.getOrNull(pager.currentPage) ?: return
        if (chosen.uuid != engine.currentStation?.uuid) env.play(chosen, stations)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.isScrollInProgress }.collect { moving -> if (!moving) commit() }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect { if (byUser) env.feedback.softTick() }
    }
    LaunchedEffect(index) {
        if (!byUser && pager.currentPage != index) pager.animateScrollToPage(index)
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // sugli schermi bassi il logo si rimpicciolisce per lasciare posto al display
        val tall = LocalConfiguration.current.screenHeightDp.dp
        val art = minOf(maxWidth * 0.56f, tall * 0.26f).coerceIn(130.dp, 300.dp)
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(horizontal = (maxWidth - art) / 2),
            pageSpacing = 18.dp,
            beyondViewportPageCount = 1,
            userScrollEnabled = stations.size > 1,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val s = stations[page]
            Box(
                Modifier
                    .size(art)
                    .graphicsLayer {
                        val far = abs((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                        val k = 1f - 0.2f * far
                        scaleX = k
                        scaleY = k
                        alpha = 1f - 0.45f * far
                    }
                    .clip(logoShape(art))
                    .combinedClickable(
                        // toccando un logo ai lati si passa a quella radio
                        onClick = { if (s.uuid != st.uuid) env.play(s, stations) },
                        onClickLabel = "Ascolta",
                        onLongClick = { env.feedback.tapScreen(); env.logoFor = s },
                        onLongClickLabel = "Cambia logo",
                    )
            ) {
                Artwork(s, if (s.uuid == st.uuid) engine.songCover else "", art)
            }
        }
    }
    Spacer(Modifier.height(18.dp))

    Text(
        st.name, modifier = Modifier.padding(horizontal = 24.dp),
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
    )
    val flag = if (st.countryCode.length == 2) flagEmoji(st.countryCode) + " " else ""
    val place = listOf(flag + st.place(), st.genres(1).firstOrNull()?.replaceFirstChar { it.uppercase() }.orEmpty())
        .filter { it.isNotBlank() }.joinToString(" · ")
    if (place.isNotBlank()) {
        Text(
            place, modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
    Spacer(Modifier.height(16.dp))

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.widthIn(max = PanelMax).fillMaxWidth().padding(horizontal = 16.dp)
    ) {
        Column {
            if (stations.size > 1) {
                TuningDial(stations, pager, onTune = { moving ->
                    onDial = moving
                    if (moving) byUser = true else commit()
                })
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
            Display(env, st)
        }
    }
}

/** Logo grande; quando si trova la copertina del brano prende il suo posto e il logo resta in un angolo. */
@Composable
private fun Artwork(st: Station, cover: String, size: Dp) {
    Box(Modifier.size(size)) {
        if (cover.isBlank()) {
            StationLogo(st, size)
        } else {
            CoverImage(cover, size) { StationLogo(st, size) }
            val badge = size * 0.27f
            val ring = MaterialTheme.colorScheme.surface
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .border(3.dp, ring, logoShape(badge + 6.dp))
                    .padding(3.dp)
            ) { StationLogo(st, badge) }
        }
    }
}

/** Display: stato, brano in onda e dati reali del flusso. */
@Composable
private fun Display(env: AppEnv, st: Station) {
    val engine = env.engine
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val raw = engine.nowPlaying
    val song = remember(raw) { SongTitle.parse(raw) }
    val error = engine.state == EngineState.ERROR

    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            val lit by animateFloatAsState(if (engine.state == EngineState.PLAYING) 1f else 0f, tween(300), label = "spia")
            Box(
                Modifier.size(8.dp).clip(CircleShape)
                    .background(if (error) cs.error else lerp(cs.outline, cs.primary, lit))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                statusText(engine).uppercase(Locale.ITALY),
                style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp,
                color = if (error) cs.error else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(8.dp))
        Box {
            val title = when {
                error -> engine.errorText ?: "Errore"
                raw.isNotBlank() -> song.title
                else -> "In diretta"
            }
            val sub = when {
                error -> "Tocca play per riprovare"
                raw.isNotBlank() -> song.artist
                engine.state == EngineState.PLAYING -> "Il titolo del brano non è trasmesso"
                else -> ""
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = raw.isNotBlank() && !error, onClickLabel = "Cerca o copia il brano") { menu = true }
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (error) {
                    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 3)
                } else Text(
                    title, style = MaterialTheme.typography.titleLarge,
                    fontWeight = if (raw.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (raw.isNotBlank()) cs.onSurface else cs.onSurfaceVariant,
                    maxLines = 1, softWrap = false, modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                )
                // riga sempre presente: il pannello non cambia altezza quando arriva il titolo
                Text(
                    sub, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            SongMenu(raw, menu) { menu = false }
        }
        Spacer(Modifier.height(12.dp))
        StreamData(engine, st)
    }
}

/** Ricerca e copia del brano in onda (le stesse voci della cronologia). */
@Composable
private fun SongMenu(song: String, open: Boolean, close: () -> Unit) {
    val ctx = LocalContext.current
    DropdownMenu(expanded = open, onDismissRequest = close) {
        DropdownMenuItem(
            text = { Text("Cerca su Spotify") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
            onClick = { close(); openUrl(ctx, spotifySearch(song)) }
        )
        DropdownMenuItem(
            text = { Text("Cerca su YouTube") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
            onClick = { close(); openUrl(ctx, youtubeSearch(song)) }
        )
        DropdownMenuItem(
            text = { Text("Copia il titolo") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
            onClick = { close(); copyText(ctx, song) }
        )
    }
}

/** Codec, bitrate, frequenza, canali e buffer, come le cifre di un display. */
@Composable
private fun StreamData(engine: PlayerEngine, st: Station) {
    var buffered by remember { mutableLongStateOf(0L) }
    LaunchedEffect(engine) {
        while (true) {
            buffered = engine.bufferedMs()
            delay(1000)
        }
    }
    val codec = engine.codecLabel.ifBlank { st.codec.takeIf { !it.equals("unknown", true) }?.uppercase().orEmpty() }
    val rate = engine.bitrateKbps.takeIf { it > 0 } ?: st.bitrate
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        Datum(codec.ifBlank { "–" }, "codec", Modifier.weight(1f))
        Datum(if (rate > 0) "$rate" else "–", "kbps", Modifier.weight(1f))
        Datum(if (engine.sampleRate > 0) khz(engine.sampleRate) else "–", "kHz", Modifier.weight(1f))
        Datum(channelsText(engine.channels), "canali", Modifier.weight(1f))
        Datum(if (buffered > 0) "${(buffered / 1000f).roundToInt()} s" else "–", "buffer", Modifier.weight(1f))
    }
}

/** Sui tablet i pannelli non si allargano oltre questa misura. */
private val PanelMax = 600.dp

private val DatumStyle = TextStyle(fontFamily = DialFont, fontSize = 17.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")

@Composable
private fun Datum(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = DatumStyle, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun Controls(env: AppEnv, st: Station?) {
    val engine = env.engine
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        val isFav = st != null && env.favorites.items.any { it.uuid == st.uuid }
        IconButton(onClick = { if (st != null) env.toggleFavorite(st) }, enabled = st != null, modifier = Modifier.size(56.dp)) {
            Icon(
                if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = if (isFav) "Togli dai preferiti" else "Aggiungi ai preferiti",
                tint = if (isFav) cs.primary else cs.onSurfaceVariant, modifier = Modifier.size(26.dp)
            )
        }
        IconButton(onClick = { engine.previous() }, enabled = engine.queue.size > 1, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.SkipPrevious, contentDescription = "Radio precedente", modifier = Modifier.size(36.dp))
        }
        val busy = engine.state == EngineState.CONNECTING || engine.state == EngineState.BUFFERING
        Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(88.dp), strokeWidth = 3.dp)
            FilledIconButton(
                onClick = { engine.togglePlayPause() }, enabled = st != null, modifier = Modifier.size(74.dp)
            ) {
                Icon(
                    if (engine.wantsPlay) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (engine.wantsPlay) "Pausa" else "Ascolta", modifier = Modifier.size(40.dp)
                )
            }
        }
        IconButton(onClick = { engine.next() }, enabled = engine.queue.size > 1, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.SkipNext, contentDescription = "Radio successiva", modifier = Modifier.size(36.dp))
        }
        IconButton(onClick = { env.showEq = true }, modifier = Modifier.size(56.dp)) {
            Icon(
                Icons.Filled.Equalizer, contentDescription = "Equalizzatore",
                tint = if (env.settings.dsp.master) cs.primary else cs.onSurfaceVariant, modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun VolumeRow(engine: PlayerEngine) {
    Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { engine.toggleMute() }) {
            Icon(
                when {
                    engine.muted || engine.volume == 0 -> Icons.AutoMirrored.Filled.VolumeOff
                    engine.volume <= engine.maxVolume / 2 -> Icons.AutoMirrored.Filled.VolumeDown
                    else -> Icons.AutoMirrored.Filled.VolumeUp
                },
                contentDescription = if (engine.muted) "Riattiva l'audio" else "Silenzia"
            )
        }
        Slider(
            value = engine.volume.toFloat(),
            onValueChange = { v -> v.roundToInt().let { if (it != engine.volume) engine.changeVolume(it) } },
            valueRange = 0f..engine.maxVolume.toFloat(),
            modifier = Modifier.weight(1f)
        )
        Text(
            "${(engine.volume * 100f / engine.maxVolume).roundToInt()}%",
            modifier = Modifier.width(48.dp), textAlign = TextAlign.End, style = DatumStyle
        )
    }
}

@Composable
private fun StationDetails(st: Station, open: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.widthIn(max = PanelMax).fillMaxWidth().padding(horizontal = 16.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Informazioni sulla radio", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            DetailRow("Paese", st.countryLocalName().let { n ->
                if (st.countryCode.length == 2) flagEmoji(st.countryCode) + " " + n else n
            })
            DetailRow("Regione", st.state)
            DetailRow("Lingua", st.language.replaceFirstChar { it.uppercase() })
            DetailRow("Generi", st.genres(6).joinToString(", "))
            if (st.homepage.startsWith("http")) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open(st.homepage) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Sito web", modifier = Modifier.width(88.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        st.homepage.removePrefix("https://").removePrefix("http://").trimEnd('/'),
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Text(
                if (st.custom) "Radio aggiunta da te." else "Dati: Radio Browser (radio-browser.info).",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth()) {
        Text(
            label, modifier = Modifier.width(88.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}
