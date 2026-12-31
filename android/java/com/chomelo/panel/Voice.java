package com.chomelo.panel;

import android.content.Context;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/** La voz de Vigía: la que trae el teléfono. */
final class Voice {
    private static TextToSpeech engine;
    private static boolean ready;
    private static String waiting;

    private Voice() { }

    static synchronized void say(Context context, String text) {
        if (ready) {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vigia");
            return;
        }
        waiting = text;
        if (engine == null) engine = new TextToSpeech(context.getApplicationContext(), Voice::started);
    }

    private static synchronized void started(int status) {
        if (status != TextToSpeech.SUCCESS) {
            engine = null;
            return;
        }
        if (engine.setLanguage(new Locale("es", "CO")) < 0) engine.setLanguage(new Locale("es"));
        ready = true;
        if (waiting != null) engine.speak(waiting, TextToSpeech.QUEUE_FLUSH, null, "vigia");
        waiting = null;
    }
}
