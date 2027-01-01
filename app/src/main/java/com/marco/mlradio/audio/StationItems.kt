package com.marco.mlradio.audio

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.marco.mlradio.data.SongTitle
import com.marco.mlradio.data.Station

/** Conversione fra radio e MediaItem di Media3 (notifica, Android Auto). */
object StationItems {
    const val EXTRA_STATION = "mlradio_station"

    /** Scheda Preferiti di Android Auto. */
    const val FAVORITES = "mlradio_favorites"

    /**
     * Identificativo di una radio dentro un elenco. Ricorda da quale elenco è stata scelta, così in auto
     * «successiva» resta lì (la stessa radio può comparire nei preferiti, nelle recenti e in un paese).
     */
    fun mediaId(list: String, uuid: String): String = if (list.isEmpty()) uuid else "$list#$uuid"

    fun uuidOf(mediaId: String): String = mediaId.substringAfterLast('#')

    fun listIdOf(mediaId: String): String = mediaId.substringBeforeLast('#', "")

    private fun extras(st: Station) = Bundle().apply { putString(EXTRA_STATION, st.toJson().toString()) }

    /**
     * Voce da mostrare negli elenchi di Android Auto. Il più leggera possibile: un elenco intero deve stare in
     * 256 KB, oltre i quali viene tagliato senza avvisare. Indirizzo e dettagli si ritrovano dall'identificativo.
     */
    fun browseItem(st: Station, list: String): MediaItem {
        // sottotitolo breve, leggibile a colpo d'occhio: regione · genere
        val sub = listOfNotNull(
            st.state.takeIf { it.isNotBlank() } ?: st.countryLocalName().takeIf { it.isNotBlank() },
            st.genres(1).firstOrNull()?.replaceFirstChar { it.uppercase() },
        ).joinToString(" · ").ifBlank { "In diretta" }
        val meta = MediaMetadata.Builder()
            .setTitle(st.name.take(60))
            .setSubtitle(sub.take(60))
            .setArtworkUri(LogoProvider.uriFor(st))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
        return MediaItem.Builder().setMediaId(mediaId(list, st.uuid)).setMediaMetadata(meta).build()
    }

    /** Voce riproducibile: «In diretta» finché la radio non manda un titolo (poi vedi [liveMetadata]). */
    fun playItem(st: Station, url: String, list: String = ""): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle("In diretta")
            .setArtist(st.name)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setArtworkUri(LogoProvider.uriFor(st))
            .setExtras(extras(st))
        val b = MediaItem.Builder().setMediaId(mediaId(list, st.uuid)).setUri(url).setMediaMetadata(meta.build())
        if (st.hls || url.contains(".m3u8", ignoreCase = true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        return b.build()
    }

    /** Dati da mostrare fuori dall'app mentre si ascolta: brano, artista · radio, copertina o logo. */
    fun liveMetadata(base: MediaMetadata, st: Station, song: String, cover: String): MediaMetadata {
        val s = SongTitle.parse(song)
        return base.buildUpon()
            .setTitle(s.title.ifBlank { "In diretta" })
            .setArtist(if (s.artist.isBlank()) st.name else s.artist + " · " + st.name)
            .setStation(st.name)
            .setArtworkUri(if (cover.isNotBlank()) Uri.parse(cover) else LogoProvider.uriFor(st))
            .build()
    }

    fun stationFrom(item: MediaItem?): Station? =
        Station.fromJsonString(item?.mediaMetadata?.extras?.getString(EXTRA_STATION))
}
