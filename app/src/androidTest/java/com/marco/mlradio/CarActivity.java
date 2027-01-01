package com.marco.mlradio;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.os.Bundle;
import android.util.Base64;
import android.util.Log;
import android.view.View;

import java.nio.charset.StandardCharsets;

/**
 * I tasti dell'automobile. È un'altra app, come Android Auto: Android dà a MLRadio il permesso di suonare
 * in sottofondo solo quando il comando arriva da fuori, e una prova fatta da dentro non lo vedrebbe.
 * In Java perché nell'app di prova la libreria di Kotlin non c'è.
 */
public class CarActivity extends Activity {
    private static final String TAG = "AutoFinta";
    private MediaBrowser browser;
    private Intent waiting;
    private boolean connecting;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        View v = new View(this);
        v.setBackgroundColor(Color.BLACK);
        setContentView(v);
        onNewIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (browser != null && browser.isConnected()) {
            run(intent);
            return;
        }
        waiting = intent;
        if (connecting) return;
        connecting = true;
        browser = new MediaBrowser(this,
                new ComponentName("com.marco.mlradio", "com.marco.mlradio.audio.PlaybackService"),
                new MediaBrowser.ConnectionCallback() {
                    @Override
                    public void onConnected() {
                        connecting = false;
                        Log.i(TAG, "collegata");
                        run(waiting);
                    }

                    @Override
                    public void onConnectionSuspended() {
                        Log.i(TAG, "collegamento caduto");
                        browser.disconnect();
                    }

                    @Override
                    public void onConnectionFailed() {
                        connecting = false;
                        Log.e(TAG, "MLRadio rifiuta il collegamento");
                    }
                }, null);
        browser.connect();
    }

    private void run(Intent i) {
        String cmd = i.getStringExtra("cmd");
        String b64 = i.getStringExtra("arg");
        String arg = b64 == null ? "" : new String(Base64.decode(b64, Base64.URL_SAFE), StandardCharsets.UTF_8);
        if (cmd == null) return;
        Log.i(TAG, cmd + " " + arg);
        MediaController.TransportControls t = new MediaController(this, browser.getSessionToken()).getTransportControls();
        switch (cmd) {
            case "id": t.playFromMediaId(arg, null); break;
            case "voce": t.playFromSearch(arg, null); break;
            case "play": t.play(); break;
            case "pausa": t.pause(); break;
            case "successiva": t.skipToNext(); break;
            default: Log.e(TAG, "comando sconosciuto: " + cmd);
        }
    }

    @Override
    protected void onDestroy() {
        if (browser != null) browser.disconnect();
        super.onDestroy();
    }
}
