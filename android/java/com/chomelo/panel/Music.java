package com.chomelo.panel;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.view.KeyEvent;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Controla la música que ya suena en el teléfono, con los mismos botones que unos audífonos. No pide
 * leer notificaciones, así que sabe si algo suena pero no qué canción es.
 */
final class Music {
    static final String SPOTIFY = "com.spotify.music";

    private Music() { }

    static boolean playing(Context context) {
        return context.getSystemService(AudioManager.class).isMusicActive();
    }

    static JSONObject state(Context context) throws JSONException {
        return new JSONObject().put("playing", playing(context));
    }

    /** play, pause, toggle, next, prev, louder, quieter o low. */
    static void order(Context context, String what) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        switch (what) {
            case "louder": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0); break;
            case "quieter": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0); break;
            case "low": {
                int now = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.min(now, Math.max(1, now / 2)), 0);
                break;
            }
            case "next": key(audio, KeyEvent.KEYCODE_MEDIA_NEXT); break;
            case "prev": key(audio, KeyEvent.KEYCODE_MEDIA_PREVIOUS); break;
            case "pause": key(audio, KeyEvent.KEYCODE_MEDIA_PAUSE); break;
            case "toggle":
                if (playing(context)) key(audio, KeyEvent.KEYCODE_MEDIA_PAUSE);
                else wake(context);
                break;
            case "play":
                if (!playing(context)) wake(context);
                break;
            default: break;
        }
    }

    private static void key(AudioManager audio, int code) {
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    /** Pide a Spotify que siga con lo último, aunque esté cerrado. */
    private static void wake(Context context) {
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            context.sendOrderedBroadcast(new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(SPOTIFY)
                    .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY)), null);
        }
    }
}
