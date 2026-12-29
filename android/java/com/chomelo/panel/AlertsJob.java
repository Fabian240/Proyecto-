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

    /** Última alerta de ese servidor que ya vio el usuario, en la app o como notificación. */
    static void seen(Context context, int server, long id) {
        preferences(context).edit().putLong("seen" + server, id).putInt("down" + server, 0).apply();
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
        Api api = new Api(new Vault(this), new byte[0], "");
        api.openForAlerts();
        try {
            JSONArray servers = new JSONObject(api.call("servers", "{}")).getJSONArray("data");
            for (int i = 0; i < servers.length() && !Thread.interrupted(); i++) {
                check(api, servers.getJSONObject(i), servers.length() > 1);
            }
        } finally {
            api.close();
        }
    }

    private void check(Api api, JSONObject server, boolean several) throws Exception {
        int id = server.getInt("id");
        long seen = preferences(this).getLong("seen" + id, -1);
        if (seen < 0) return; // todavía no se ha abierto su panel
        JSONObject connected = new JSONObject(api.call("connect", "{\"id\":" + id + "}"));
        if (!connected.getBoolean("ok")) {
            if (connected.getString("code").equals("network")) down(id, server.getString("name"));
            return;
        }
        preferences(this).edit().putInt("down" + id, 0).apply();
        JSONObject answer = new JSONObject(api.call("panel", "{\"server\":" + id
                + ",\"command\":\"events\",\"data\":{\"after\":" + seen + "}}"));
        if (!answer.getBoolean("ok")) return;
        show(id, several ? " en " + server.getString("name") : "",
                answer.getJSONObject("data").getJSONArray("events"));
        seen(this, id, answer.getJSONObject("data").getLong("last"));
    }

    /** Avisa una sola vez, a la segunda revisión seguida sin respuesta. */
    void down(int server, String name) {
        int times = preferences(this).getInt("down" + server, 0) + 1;
        preferences(this).edit().putInt("down" + server, times).apply();
        if (times == 2) notify(server, 0, name, "El servidor no responde. Revisa si está encendido.");
    }

    void show(int server, String where, JSONArray events) throws Exception {
        int shown = 0;
        for (int i = 0; i < events.length() && shown < 5; i++) {
            JSONObject event = events.getJSONObject(i);
            if (!event.getBoolean("notify")) continue;
            notify(server, event.getInt("id"), event.getString("name") + where, event.getString("text"));
            shown++;
        }
    }

    private void notify(int server, int id, String title, String text) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                getString(R.string.alerts), NotificationManager.IMPORTANCE_HIGH));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        manager.notify("server" + server, id, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.bell)
                .setColor(getColor(R.color.brand))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }
}
