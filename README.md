# MLRadio

App Android per ascoltare le radio di tutto il mondo.

<p>
<img src="docs/screenshots/1.jpg" width="200" alt="Player con la copertina del brano, tema scuro">
<img src="docs/screenshots/2.jpg" width="200" alt="Player con i colori del logo, tema chiaro">
<img src="docs/screenshots/3.jpg" width="200" alt="Preferiti come tasti memoria">
<img src="docs/screenshots/4.jpg" width="200" alt="Ricerca diretta in Esplora">
</p>

<sub>Le radio nelle schermate sono inventate.</sub>

- Radio di tutto il mondo da [Radio Browser](https://www.radio-browser.info): le radio compaiono mentre scrivi il nome; oppure scegli il paese, poi (se disponibile) la regione, il genere e l'ordine.
- Preferiti come i tasti memoria di un'autoradio: griglia numerata da riordinare trascinando (o elenco), con le ultime radio ascoltate in cima.
- Player come il frontale di una radio: loghi da scorrere e scala di sintonia con la lancetta per cambiare radio, display con artista, titolo, codec, bitrate, frequenza, canali e buffer. I colori sono quelli del logo (disattivabile).
- Copertina del brano in onda (Deezer e iTunes, disattivabile) nel player, nella notifica, in auto e nella cronologia.
- Cronologia dei brani, radio personalizzate con indirizzo del flusso.
- Buffer a scelta (avvio rapido, bilanciato, stabile) e riconnessione automatica quando torna la rete.
- Equalizzatore di [MLEqualizer](https://github.com/marco90-cyber/Mleq): Parametrico (16 filtri), AutoEQ (oltre 8800 cuffie incluse) e grafico a 3, 5, 7, 10, 15 o 31 bande nella pagina, preamp, toni come Poweramp (frequenza e Q), Analog Bass, Hi-Res Air, Clarity, Surround+ e stereo, DBFB, loudness legata al volume, headroom automatico, filtro anti-DC, saturazione morbida e limiter true-peak, volume digitale (DVC, come Poweramp: i rinforzi non abbassano il suono) e dissolvenze anti-click su play e pausa; curva fissabile in alto; preset AutoEQ/Poweramp.
- Aggiornamenti dentro l'app: all'avvio una finestra avvisa se c'è una versione nuova.
- Material You, tema chiaro/scuro automatico. Android Auto.
- Pausa durante le chiamate e quando si scollegano le cuffie, ripresa al ricollegamento Bluetooth.

Requisiti: Android 13 (API 33) o successivo.

## Build

L'APK viene compilato da GitHub Actions a ogni push e pubblicato nelle [Releases](../../releases), ma solo dopo una prova su un Android vero (emulatore): l'app ascolta una radio finta che manda i titoli e si usa toccando lo schermo (`DeviceTest`, `tools/prova_su_android.sh`). Le novità della versione si scrivono in `NOVITA.md`.

Nel messaggio del commit, `[bozza]` compila senza pubblicare e `[schermate]` prova i gesti (`GesturesTest`) e disegna le schermate dell'app (`ScreenshotTest`).

Aggiornamento obbligatorio: in `update.json` si scrive in `minVersion` il numero della versione minima (0 = nessun obbligo) e in `message` il motivo.

## Android Auto

Serve abilitare «Origini sconosciute» nelle impostazioni sviluppatore di Android Auto (l'app non è su Play Store).

- **Preferiti**, **Recenti**, il paese del telefono (per esempio **Italia**, con le più ascoltate, l'elenco A-Z, le regioni e i generi) ed **Esplora** con tutti gli altri paesi.
- Ricerca con la tastiera dell'auto e a voce; play sull'ultima radio anche ad app chiusa.
- Loghi preparati dall'app (`LogoProvider`), elenchi tenuti sul telefono (`DiskCache`) per consumare meno dati.

Il catalogo è in `AutoLibrary`. A ogni compilazione `tools/prova_su_android.sh` lo prova su un emulatore con un'automobile finta, che è un'altra app (`CarActivity`).

## Licenza

GPL-3.0-or-later. Vedi `LICENSE` e `NOTICE`.
