package com.marco.mlradio.audio

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.toArgb
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.marco.mlradio.MLRadioApp
import com.marco.mlradio.data.Logos
import com.marco.mlradio.data.Station
import com.marco.mlradio.data.TrimTransformation
import com.marco.mlradio.ui.LogoLook
import com.marco.mlradio.ui.LogoLooks
import com.marco.mlradio.ui.nameHue
import com.marco.mlradio.ui.stationInitials
import com.marco.mlradio.ui.toneOf
import com.marco.mlradio.util.AppLog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/**
 * Loghi delle radio per Android Auto, che accetta solo immagini locali (content://) e non indirizzi web.
 * Ogni radio ha una tessera quadrata come nell'app: logo sul suo sfondo, o iniziali se il logo non c'è.
 * Chi chiede un'immagine indica solo l'identificativo di una radio: l'indirizzo da scaricare lo decide l'app.
 */
class LogoProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Sola lettura")
        val ctx = context ?: throw FileNotFoundException()
        val app = ctx.applicationContext as? MLRadioApp ?: throw FileNotFoundException()
        val id = uri.pathSegments.getOrNull(0) ?: throw FileNotFoundException()
        val st = try {
            app.directory.find(id)
        } catch (_: UninitializedPropertyAccessException) {
            null // richiesta arrivata mentre l'app si sta ancora avviando
        } ?: throw FileNotFoundException("Radio sconosciuta")

        val dir = File(ctx.cacheDir, "loghi_auto").apply { mkdirs() }
        val f = File(dir, name(st))
        if (!f.exists()) {
            val url = Logos.urlFor(st)
            val logo = url?.let { load(app, it) }
            val tile = if (logo != null) tile(logo) else initials(st.name)
            val tmp = File.createTempFile("logo", ".tmp", dir)
            tmp.outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (url != null && logo == null) {
                // logo non scaricato (rete assente?): iniziali per ora, la prossima volta si riprova
                return ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).also { tmp.delete() }
            }
            if (!tmp.renameTo(f)) tmp.delete()
            trim(dir)
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun load(app: MLRadioApp, url: String): BitmapDrawable? = try {
        runBlocking {
            withTimeoutOrNull(LOAD_MS) {
                val req = ImageRequest.Builder(app).data(url).size(SIDE).allowHardware(false)
                    .transformations(TrimTransformation()).build()
                (app.imageLoader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable
            }
        }
    } catch (e: Exception) {
        AppLog.d("Auto", "Logo non caricato: ${e.message}")
        null
    }

    private fun tile(d: BitmapDrawable): Bitmap {
        val look = LogoLooks.of(d)
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(if (look.tile == 0) LogoLook.WHITE else look.tile)
        val src = d.bitmap
        val room = SIDE - if (look.bleed) 0 else SIDE / 6
        val k = room / maxOf(src.width, src.height).toFloat()
        val w = src.width * k
        val h = src.height * k
        val box = RectF((SIDE - w) / 2, (SIDE - h) / 2, (SIDE + w) / 2, (SIDE + h) / 2)
        c.drawBitmap(src, null, box, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun initials(name: String): Bitmap {
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(toneOf(nameHue(name), 0.5f, 40).toArgb())
        val text = stationInitials(name)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = SIDE * when (text.length) { 1, 2 -> 0.42f; 3 -> 0.34f; else -> 0.27f }
        }
        c.drawText(text, SIDE / 2f, SIDE / 2f - (p.ascent() + p.descent()) / 2f, p)
        return out
    }

    private fun trim(dir: File) {
        val all = dir.listFiles() ?: return
        if (all.size > MAX_FILES) all.sortedBy { it.lastModified() }.take(all.size - MAX_FILES + 50).forEach { it.delete() }
    }

    override fun getType(uri: Uri): String = "image/png"
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        private const val AUTHORITY = "com.marco.mlradio.logos"
        private const val SIDE = 320
        private const val LOAD_MS = 6_000L
        private const val MAX_FILES = 600

        /** Cambia quando cambia il logo, così l'auto non mostra quello vecchio. */
        private fun version(st: Station): String = (Logos.urlFor(st) ?: st.name).hashCode().toUInt().toString(36)

        private fun name(st: Station): String =
            MessageDigest.getInstance("SHA-1").digest((st.uuid + version(st)).toByteArray())
                .joinToString("") { "%02x".format(it) } + ".png"

        fun uriFor(st: Station): Uri =
            Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(st.uuid).appendPath(version(st)).build()
    }
}
