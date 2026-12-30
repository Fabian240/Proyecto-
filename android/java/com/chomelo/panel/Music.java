package com.chomelo.panel;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.util.Base64;
import android.view.KeyEvent;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * Controla la música que ya suena en el teléfono, con Spotify de primero. Android pide el permiso
 * de notificaciones para dejar ver el reproductor; Vigía no lee ni guarda ninguna notificación.
 */
public class Music extends NotificationListenerService {
    static final String SPOTIFY = "com.spotify.music";
    private static String artFor = "";
    private static String art = "";

    static boolean allowed(Context context) {
        String all = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        return all != null && all.contains(new ComponentName(context, Music.class).flattenToString());
    }

    private static MediaController player(Context context) {
        if (!allowed(context)) return null;
        try {
            List<MediaController> all = context.getSystemService(MediaSessionManager.class)
                    .getActiveSessions(new ComponentName(context, Music.class));
            MediaController best = null;
            for (MediaController m : all) {
                if (m.getPackageName().equals(SPOTIFY)) return m;
                if (best == null) best = m;
            }
            return best;
        } catch (SecurityException e) {
            return null;
        }
    }

    private static boolean plays(MediaController m) {
        PlaybackState s = m == null ? null : m.getPlaybackState();
        return s != null && (s.getState() == PlaybackState.STATE_PLAYING || s.getState() == PlaybackState.STATE_BUFFERING);
    }

    static boolean playing(Context context) {
        return plays(player(context));
    }

    static JSONObject state(Context context) throws JSONException {
        JSONObject out = new JSONObject().put("allowed", allowed(context));
        MediaController m = player(context);
        MediaMetadata song = m == null ? null : m.getMetadata();
        if (song == null) return out;
        String title = String.valueOf(song.getText(MediaMetadata.METADATA_KEY_TITLE));
        String artist = song.getString(MediaMetadata.METADATA_KEY_ARTIST);
        out.put("title", title.equals("null") ? "" : title).put("artist", artist == null ? "" : artist)
                .put("playing", plays(m)).put("spotify", m.getPackageName().equals(SPOTIFY));
        synchronized (Music.class) {
            String key = title + artist;
            if (!key.equals(artFor)) {
                Bitmap cover = song.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (cover == null) cover = song.getBitmap(MediaMetadata.METADATA_KEY_ART);
                art = "";
                if (cover != null) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    Bitmap.createScaledBitmap(cover, 240, 240, true).compress(Bitmap.CompressFormat.JPEG, 80, bytes);
                    art = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
                    artFor = key;
                }
            }
            out.put("art", art);
        }
        return out;
    }

    /** play, pause, toggle, next, prev, louder o quieter. */
    static void order(Context context, String what) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        MediaController m = player(context);
        switch (what) {
            case "louder": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0); return;
            case "quieter": audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0); return;
            case "low": {
                int now = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.min(now, Math.max(1, now / 2)), 0);
                return;
            }
            default: break;
        }
        boolean play = what.equals("play") || what.equals("toggle") && !plays(m);
        if (m == null) {
            if (what.equals("pause")) key(audio, KeyEvent.KEYCODE_MEDIA_PAUSE);
            else if (play) wake(context);
            else key(audio, what.equals("next") ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS);
            return;
        }
        MediaController.TransportControls c = m.getTransportControls();
        if (what.equals("next")) c.skipToNext();
        else if (what.equals("prev")) c.skipToPrevious();
        else if (play) c.play();
        else c.pause();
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
