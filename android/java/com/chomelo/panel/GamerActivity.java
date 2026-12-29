package com.chomelo.panel;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

/** Sin pantalla: enciende o apaga el Modo Gamer desde el widget, el botón rápido o la etiqueta NFC. */
public class GamerActivity extends Activity {
    static final String TOGGLE = "com.chomelo.panel.TOGGLE";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // La etiqueta siempre enciende; los botones alternan.
        boolean end = TOGGLE.equals(getIntent().getAction()) && WatchService.gamer(this);
        WatchService.send(this, end ? WatchService.END : WatchService.GAMER);
        Toast.makeText(this, end ? "Modo Gamer terminado" : "Modo Gamer activado", Toast.LENGTH_SHORT).show();
        finish();
    }
}
