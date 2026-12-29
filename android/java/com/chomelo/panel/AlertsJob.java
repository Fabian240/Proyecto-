package com.chomelo.panel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/** Con la app cerrada, pregunta cada 15 minutos (el mínimo de Android) si hay alertas. */
public class AlertsJob extends JobService {
    private static final int JOB = 1;
    private static final String CHANNEL = "alerts";
    private volatile Thread thread;

    static void schedule(Context context) {
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        if (jobs.getPendingJob(JOB) != null) return;
        jobs.schedule(new JobInfo.Builder(JOB, new ComponentName(context, AlertsJob.class))
                .setPeriodic(15 * 60 * 1000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build());
    }

    static void cancel(Context context) {
        context.getSystemService(JobScheduler.class).cancel(JOB);
        preferences(context).edit().clear().apply();
        context.getSystemService(NotificationManager.class).cancelAll();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("alerts", MODE_PRIVATE);
    }

    /** Última alerta que ya vio el usuario, en la app o como notificación. */
    static void seen(Context context, long id) {
        preferences(context).edit().putLong("seen", id).apply();
    }

    @Override
    public boolean onStartJob(JobParameters parameters) {
        thread = new Thread(() -> {
            try {
                check();
            } catch (Exception ignored) {
                // sin red o servidor apagado: se reintenta en la próxima vuelta
            }
            jobFinished(parameters, false);
        });
        thread.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters parameters) {
        if (thread != null) thread.interrupt();
        return false;
    }

    private void check() throws Exception {
        long seen = preferences(this).getLong("seen", -1);
        if (seen < 0) return; // todavía no se ha abierto el panel
        Api api = new Api(new Vault(this), new byte[0], "");
        try {
            if (!new JSONObject(api.call("connect", "{}")).getBoolean("ok")) return;
            JSONObject answer = new JSONObject(api.call("panel",
                    "{\"command\":\"events\",\"data\":{\"after\":" + seen + "}}"));
            if (!answer.getBoolean("ok")) return;
            show(answer.getJSONObject("data").getJSONArray("events"));
            seen(this, answer.getJSONObject("data").getLong("last"));
        } finally {
            api.close();
        }
    }

    void show(JSONArray events) throws Exception {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                getString(R.string.alerts), NotificationManager.IMPORTANCE_HIGH));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        int shown = 0;
        for (int i = 0; i < events.length() && shown < 5; i++) {
            JSONObject event = events.getJSONObject(i);
            if (!event.getBoolean("notify")) continue;
            String text = event.getString("text");
            manager.notify(event.getInt("id"), new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.bell)
                    .setColor(getColor(R.color.brand))
                    .setContentTitle(event.getString("name"))
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build());
            shown++;
        }
    }
}
