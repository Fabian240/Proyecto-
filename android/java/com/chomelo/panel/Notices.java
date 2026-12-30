package com.chomelo.panel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/** Notificaciones: servidores, casa, seguimiento y despertador. */
final class Notices {
    static final String SERVERS = "alerts";
    static final String HOME = "home";
    static final String RUNNING = "running";
    static final String ALARM = "alarm";

    private Notices() { }

    static Notification.Builder build(Context context, String channel, String title, String text) {
        int name = channel.equals(SERVERS) ? R.string.alerts
                : channel.equals(HOME) ? R.string.house : channel.equals(ALARM) ? R.string.alarm : R.string.running;
        NotificationChannel kind = new NotificationChannel(channel, context.getString(name), channel.equals(RUNNING)
                ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_HIGH);
        if (channel.equals(ALARM)) kind.setSound(null, null); // el sonido lo pone el despertador
        context.getSystemService(NotificationManager.class).createNotificationChannel(kind);
        return new Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.bell)
                .setColor(context.getColor(R.color.brand))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(PendingIntent.getActivity(context, 0,
                        new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
    }

    static void post(Context context, String channel, String tag, int id, String title, String text) {
        context.getSystemService(NotificationManager.class).notify(tag, id,
                build(context, channel, title, text).setAutoCancel(true).build());
    }

    static void house(Context context, Home.Notice notice) {
        post(context, HOME, notice.title, 0, notice.title, notice.text);
    }
}
