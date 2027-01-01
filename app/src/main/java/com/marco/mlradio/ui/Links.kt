package com.marco.mlradio.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

fun openUrl(ctx: Context, url: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toast.makeText(ctx, "Nessuna app per aprire il link", Toast.LENGTH_SHORT).show()
    }
}

fun spotifySearch(song: String): String = "https://open.spotify.com/search/" + Uri.encode(song)

fun youtubeSearch(song: String): String = "https://www.youtube.com/results?search_query=" + Uri.encode(song)

fun copyText(ctx: Context, text: String) {
    // da Android 13 la conferma «copiato» la mostra già il sistema
    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("MLRadio", text))
}

/** Impedisce che i tocchi su una schermata a tutto schermo arrivino a quella che sta sotto. */
fun Modifier.blockTouches(): Modifier = pointerInput(Unit) { detectTapGestures { } }
