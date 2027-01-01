@file:OptIn(ExperimentalMaterial3Api::class)

package com.marco.mlradio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marco.mlradio.audio.EngineState
import com.marco.mltheme.Motion

@Composable
fun MainScreen(env: AppEnv) {
    // Un solo gestore del tasto indietro, con priorità: equalizzatore, informazioni, player, esplora.
    BackHandler(enabled = env.showEq || env.showAbout || env.showPlayer || (env.tab == 1 && env.explore.canGoBack) || env.tab != 0) {
        when {
            env.showEq -> env.showEq = false
            env.showAbout -> env.showAbout = false
            env.showPlayer -> env.showPlayer = false
            env.tab == 1 && env.explore.canGoBack -> env.explore.back()
            else -> env.tab = 0
        }
    }

    // Surface: dà a tutti i testi e le icone il colore giusto per il tema chiaro/scuro
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            modifier = hiddenIf(env.showPlayer || env.showEq || env.showAbout),
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                Column {
                    MiniPlayer(env)
                    NavigationBar {
                        val items = listOf(
                            "Preferiti" to Icons.Filled.Favorite,
                            "Esplora" to Icons.Filled.Explore,
                            "Cronologia" to Icons.Filled.History,
                            "Impostazioni" to Icons.Filled.Settings,
                        )
                        items.forEachIndexed { i, (label, icon) ->
                            NavigationBarItem(
                                selected = env.tab == i,
                                onClick = { env.tab = i },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }
                }
            }
        ) { pad ->
            Box(
                Modifier
                    .padding(pad)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .fillMaxSize()
            ) {
                when (env.tab) {
                    0 -> FavoritesScreen(env)
                    1 -> ExploreScreen(env)
                    2 -> HistoryScreen(env)
                    else -> SettingsScreen(env)
                }
            }
        }

        AnimatedVisibility(
            visible = env.showPlayer,
            enter = slideInVertically(tween(Motion.ALL_APPS_OPEN, easing = Motion.EmphasizedDecelerate)) { it },
            exit = slideOutVertically(tween(Motion.SHEET, easing = Motion.StandardAccelerate)) { it },
        ) { Box(hiddenIf(env.showEq)) { PlayerScreen(env) } }
        if (env.showAbout) AboutScreen(env)
        if (env.showEq) {
            Box(Modifier.fillMaxSize().blockTouches()) { EqualizerScreen(env) }
        }
        if (env.addDialog) AddStationDialog(env) { env.addDialog = false }
        env.logoFor?.let { st -> LogoDialog(env, st) { env.logoFor = null } }
        env.webLogoFor?.let { st -> WebLogoScreen(st) { env.webLogoFor = null } }
    }
}
}

/** Una schermata coperta da un'altra non deve essere letta né premuta da TalkBack e simili. */
private fun hiddenIf(covered: Boolean): Modifier = if (covered) Modifier.clearAndSetSemantics { } else Modifier

/** Barra con la radio in ascolto: si tocca (o si trascina in su) per aprire il player. */
@Composable
private fun MiniPlayer(env: AppEnv) {
    val engine = env.engine
    val st = engine.currentStation ?: return
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.secondaryContainer,
        contentColor = cs.onSecondaryContainer,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
            .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> if (dy < -6f) env.showPlayer = true } }
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClickLabel = "Apri il player") { env.showPlayer = true }
    ) {
        Row(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            NowThumb(st, engine.songCover, 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    st.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                val sub = when (engine.state) {
                    EngineState.CONNECTING -> engine.notice ?: "Connessione…"
                    EngineState.BUFFERING -> engine.notice ?: "Caricamento…"
                    EngineState.ERROR -> engine.errorText ?: "Errore"
                    EngineState.PAUSED -> "In pausa"
                    else -> engine.nowPlaying.ifBlank { "In diretta" }
                }
                Text(
                    sub, style = MaterialTheme.typography.bodySmall, color = cs.onSecondaryContainer.copy(alpha = 0.8f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            val busy = engine.state == EngineState.CONNECTING || engine.state == EngineState.BUFFERING
            Box(contentAlignment = Alignment.Center) {
                if (busy) CircularProgressIndicator(Modifier.size(40.dp), strokeWidth = 2.dp)
                IconButton(onClick = { engine.togglePlayPause() }) {
                    Icon(
                        if (engine.wantsPlay) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (engine.wantsPlay) "Pausa" else "Ascolta"
                    )
                }
            }
            if (engine.queue.size > 1) {
                IconButton(onClick = { engine.next() }) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Radio successiva")
                }
            }
        }
    }
}
