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

    private fun extras(st: Station) = Bundle().apply { putString(EXTRA_STATION, st.toJson().toString()) }

    private fun artwork(st: Station): Uri? {
        val u = com.marco.mlradio.data.Logos.custom[st.uuid]?.takeIf { it.startsWith("http") }
            ?: st.favicon.takeIf { it.startsWith("http") }
            ?: com.marco.mlradio.data.Logos.found[st.uuid]?.takeIf { it.startsWith("http") }
        return u?.let { Uri.parse(it) }
    }

    /** Voce da mostrare negli elenchi di Android Auto (senza indirizzo: lo si ricava al momento del play). */
    fun browseItem(st: Station): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(st.name)
            .setArtist(st.place().ifBlank { "In diretta" })
            // sottotitolo breve, leggibile a colpo d'occhio: regione · genere
            .setSubtitle(
                listOfNotNull(
                    st.state.takeIf { it.isNotBlank() } ?: st.countryLocalName().takeIf { it.isNotBlank() },
                    st.genres(1).firstOrNull()?.replaceFirstChar { it.uppercase() },
                ).joinToString(" · ").ifBlank { "In diretta" }
            )
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setExtras(extras(st))
        artwork(st)?.let { meta.setArtworkUri(it) }
        return MediaItem.Builder().setMediaId(st.uuid).setMediaMetadata(meta.build()).build()
    }

    /** Voce riproducibile: «In diretta» finché la radio non manda un titolo (poi vedi [liveMetadata]). */
    fun playItem(st: Station, url: String): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle("In diretta")
            .setArtist(st.name)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setExtras(extras(st))
        artwork(st)?.let { meta.setArtworkUri(it) }
        val b = MediaItem.Builder().setMediaId(st.uuid).setUri(url).setMediaMetadata(meta.build())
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
            .setArtworkUri(if (cover.isNotBlank()) Uri.parse(cover) else artwork(st))
            .build()
    }

    fun stationFrom(item: MediaItem?): Station? =
        Station.fromJsonString(item?.mediaMetadata?.extras?.getString(EXTRA_STATION))
}
