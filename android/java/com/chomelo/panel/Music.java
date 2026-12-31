package com.chomelo.panel;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.view.KeyEvent;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * La música. Lo que suena en este teléfono se controla con los mismos botones que unos audífonos; con
 * la cuenta de Spotify conectada se ve la canción y se controla también lo que suena en otro aparato.
 */
final class Music {
    static final String SPOTIFY = "com.spotify.music";
    static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static volatile boolean asking;

    private Music() { }

    static boolean playing(Context context) {
        return context.getSystemService(AudioManager.class).isMusicActive();
    }

    /** Responde con lo que ya sabe y, si hace rato no pregunta, pregunta para la próxima vez. */
    static JSONObject state(Context context) throws JSONException {
        Spotify spotify = Phone.get(context).spotify;
        boolean here = playing(context);
        JSONObject out = new JSONObject(spotify.song().toString());
        out.put("here", here).put("playing", here || out.optBoolean("playing")).put("known", out.optBoolean("playing"))
                .put("linked", spotify.linked()).put("expired", spotify.expired())
                .put("saves", spotify.saves()).put("likes", spotify.likes()).put("client", !spotify.client().isEmpty()).put("problem", spotify.problem());
        if (spotify.stale() && !asking) {
            asking = true;
            WORK.execute(() -> {
                try {
                    spotify.look();
                } catch (Exception ignored) {
                    // se queda lo último que se supo
                } finally {
                    asking = false;
                }
            });
        }
        return out;
    }

    /** play, pause, toggle, next, prev, louder, quieter o low. */
    static void order(Context context, String what) {
        Spotify spotify = Phone.get(context).spotify;
        boolean here = playing(context);
        if (what.equals("toggle")) what = here || spotify.song().optBoolean("playing") ? "pause" : "play";
        boolean own = what.equals("louder") || what.equals("quieter") || what.equals("low");
        JSONObject song = spotify.song();
        if (own && !here && spotify.linked() && song.optBoolean("playing") && !song.optString("deviceType").equals("Smartphone")) {
            // Suena en otro aparato: se mueve el volumen de allá, no el de este teléfono.
            int now = song.optInt("volume", -1);
            int to = what.equals("louder") ? now + 10 : what.equals("low") ? now / 2 : now - 10;
            if (song.optBoolean("loud")) WORK.execute(() -> {
                try {
                    spotify.volume(String.valueOf(to));
                } catch (Exception ignored) {
                    // ese aparato no dejó
                }
            });
            return;
        }
        if (own || !spotify.linked() || here && !what.equals("play")) {
            here(context, what);
            try {
                if (what.equals("pause")) spotify.mark(false);
                else if (!own) spotify.mark(true);
            } catch (JSONException ignored) {
                // se corrige en la próxima consulta
            }
            return;
        }
        if (here) return; // ya está sonando
        String order = what;
        WORK.execute(() -> {
            try {
                spotify.order(order);
            } catch (Exception e) {
                here(context, order);
            }
        });
    }

    /** Solo en este teléfono, sin internet. */
    static void here(Context context, String what) {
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
