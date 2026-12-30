package com.chomelo.panel;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONObject;

import java.time.ZoneId;

/** El despertador: suena aunque Spotify o el internet fallen. */
public class Alarm extends Service {
    static final String STOP = "stop";
    static final String LATER = "later";
    private static final long LONGEST = 10 * 60 * 1000;
    static volatile boolean ringing;

    private final Handler clock = new Handler(Looper.getMainLooper());
    private MediaPlayer sound;
    private boolean music;
    private PowerManager.WakeLock awake;

    /** Programa la próxima vez, o la quita si está apagado. */
    static void plan(Context context) {
        try {
            JSONObject alarm = Phone.get(context).home.pref().optJSONObject("alarm");
            set(context, Home.alarm(alarm, Local.now(), ZoneId.systemDefault()));
        } catch (Exception ignored) {
            // sin hora válida no hay despertador
        }
    }

    private static void set(Context context, long at) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent ring = PendingIntent.getForegroundService(context, 9, new Intent(context, Alarm.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        alarms.cancel(ring);
        if (at == 0) return;
        alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(at * 1000, PendingIntent.getActivity(context, 10,
                new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)), ring);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int start) {
        startForeground(3, notification());
        String action = intent == null ? STOP : String.valueOf(intent.getAction());
        if (action.equals(STOP) || action.equals(LATER)) {
            if (music) Music.order(this, "pause");
            plan(this);
            if (action.equals(LATER)) set(this, Local.now() + 300);
            finish();
        } else if (!ringing) {
            ringing = true;
            awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vigia:alarm");
            awake.acquire(LONGEST + 5000);
            ring();
            clock.postDelayed(() -> {
                plan(this);
                finish();
            }, LONGEST);
        }
        return START_NOT_STICKY;
    }

    private void ring() {
        JSONObject alarm = null;
        try {
            alarm = Phone.get(this).home.pref().optJSONObject("alarm");
        } catch (Exception ignored) {
            // suena con el tono
        }
        if (alarm != null && alarm.optBoolean("music") && Music.allowed(this)) {
            music = true;
            Music.order(this, "play");
            clock.postDelayed(this::check, 9000);
        } else {
            tone();
        }
    }

    /** Si la música no arrancó o se cortó, entra el tono. */
    private void check() {
        if (!Music.playing(this)) tone();
        else clock.postDelayed(this::check, 20000);
    }

    private void tone() {
        if (sound != null) return;
        for (int type : new int[]{RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION}) {
            Uri uri = RingtoneManager.getActualDefaultRingtoneUri(this, type);
            if (uri == null) continue;
            MediaPlayer player = new MediaPlayer();
            try {
                player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                player.setDataSource(this, uri);
                player.setLooping(true);
                player.prepare();
                player.start();
                sound = player;
                louder(player, .15f);
                return;
            } catch (Exception e) {
                player.release();
            }
        }
    }

    private void louder(MediaPlayer player, float volume) {
        if (sound != player) return;
        player.setVolume(volume, volume);
        if (volume < 1) clock.postDelayed(() -> louder(player, Math.min(1, volume + .06f)), 1500);
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 11, new Intent(this, AlarmActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        return Notices.build(this, Notices.ALARM, "Buenos días", "Toca para apagar el despertador")
                .setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setContentIntent(open)
                .setFullScreenIntent(open, true)
                .addAction(new Notification.Action.Builder(null, "Ya desperté", order(this, STOP)).build())
                .addAction(new Notification.Action.Builder(null, "5 minutos más", order(this, LATER)).build()).build();
    }

    static PendingIntent order(Context context, String action) {
        return PendingIntent.getService(context, 12, new Intent(context, Alarm.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE);
    }

    private void finish() {
        ringing = false;
        clock.removeCallbacksAndMessages(null);
        if (sound != null) sound.release();
        sound = null;
        if (awake != null && awake.isHeld()) awake.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        getSystemService(NotificationManager.class).cancel(3);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        ringing = false;
        clock.removeCallbacksAndMessages(null);
        if (sound != null) sound.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
