package com.chomelo.panel;

import android.app.NotificationManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/** Con la app cerrada, mira la casa y los servidores cada 15 minutos, el mínimo de Android. */
public class AlertsJob extends JobService {
    private static final int JOB = 1;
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
        WatchService.preferences(context).edit().clear().apply();
        context.stopService(new android.content.Intent(context, WatchService.class));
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
        try {
            house();
        } catch (Exception ignored) {
            // un fallo en casa no impide mirar los servidores
        }
        Copies.daily(this);
        // Con el aviso inmediato encendido, los servidores ya los vigila WatchService.
        if (WatchService.instant(this) && WatchService.running) return;
        Api api = new Api(new Vault(this), new byte[0], "");
        api.openForAlerts();
        try {
            JSONArray servers = new JSONObject(api.call("servers", "{}")).getJSONArray("data");
            for (int i = 0; i < servers.length() && !Thread.interrupted(); i++) {
                check(this, api, servers.getJSONObject(i), servers.length() > 1, i == 0);
            }
        } finally {
            api.close();
            Widgets.update(this);
        }
    }

    /** Consola, ping, aparatos nuevos y recordatorios. Solo en el wifi. */
    private void house() throws Exception {
        Phone phone = Phone.get(this);
        try {
            // Con el seguimiento encendido, esto ya lo hace WatchService.
            if (!WatchService.running || !WatchService.follow(this)) {
                WatchService.look(this, phone);
                WatchService.resume(this);
            }
            if (phone.wifi()) {
                long last = phone.home.scanned();
                if (last > 0 && Local.now() - last > 3000) {
                    List<String> fresh = phone.local.scan(false);
                    if (!fresh.isEmpty()) {
                        Notices.post(this, Notices.HOME, "device", 0, fresh.size() == 1
                                        ? "Aparato nuevo en tu wifi" : fresh.size() + " aparatos nuevos en tu wifi",
                                String.join(", ", fresh) + ". Ábrelo en Vigía para decir si lo conoces. "
                                        + "Si no es de la casa, cambia la clave del wifi.");
                    }
                }
            }
        } finally {
            Widgets.update(this);
        }
    }

    static void check(Context context, Api api, JSONObject server, boolean several, boolean main)
            throws Exception {
        int id = server.getInt("id");
        long seen = preferences(context).getLong("seen" + id, -1);
        if (seen < 0) return; // todavía no se ha abierto su panel
        JSONObject connected = new JSONObject(api.call("connect", "{\"id\":" + id + "}"));
        if (!connected.getBoolean("ok")) {
            if (connected.getString("code").equals("network")) {
                down(context, id, server.getString("name"));
                if (main) Widgets.server(context, server.getString("name"), null);
            }
            return;
        }
        preferences(context).edit().putInt("down" + id, 0).apply();
        JSONObject answer = new JSONObject(api.call("panel", "{\"server\":" + id
                + ",\"command\":\"events\",\"data\":{\"after\":" + seen + "}}"));
        if (!answer.getBoolean("ok")) return;
        news(context, id, several ? " en " + server.getString("name") : "", answer.getJSONObject("data"));
        if (main) {
            JSONObject status = new JSONObject(api.call("panel", "{\"server\":" + id
                    + ",\"command\":\"status\",\"data\":{}}"));
            if (status.getBoolean("ok")) {
                Widgets.server(context, server.getString("name"), status.getJSONObject("data"));
            }
        }
    }

    /** Muestra lo nuevo y lo da por visto. */
    static void news(Context context, int server, String where, JSONObject found) throws Exception {
        show(context, server, where, found.getJSONArray("events"));
        seen(context, server, found.getLong("last"));
    }

    static long lastSeen(Context context, int server) {
        return preferences(context).getLong("seen" + server, -1);
    }

    /** Avisa una sola vez, a la segunda revisión seguida sin respuesta. */
    static void down(Context context, int server, String name) {
        int times = preferences(context).getInt("down" + server, 0) + 1;
        preferences(context).edit().putInt("down" + server, times).apply();
        if (times == 2) {
            Notices.post(context, Notices.SERVERS, "server" + server, 0, name + " no responde",
                    "Dos revisiones seguidas sin respuesta. Mira en tu proveedor si está encendido.");
        }
    }

    static void show(Context context, int server, String where, JSONArray events) throws Exception {
        int shown = 0;
        for (int i = 0; i < events.length() && shown < 5; i++) {
            JSONObject event = events.getJSONObject(i);
            if (!event.getBoolean("notify")) continue;
            Notices.post(context, Notices.SERVERS, "server" + server, event.getInt("id"),
                    event.getString("name") + where, event.getString("text"));
            shown++;
        }
    }
}
