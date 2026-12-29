package com.chomelo.panel;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Mientras se juega, o con el aviso inmediato encendido, Vigía sigue despierta. Android obliga
 * a mostrar una notificación fija mientras tanto.
 */
public class WatchService extends Service {
    static final String GAMER = "gamer";
    static final String END = "end";
    static final String INSTANT = "instant";
    static final String NO_INSTANT = "noinstant";
    private static final long LONGEST = 8 * 3600;
    static volatile boolean running;

    private final Map<Integer, Thread> servers = new HashMap<>();
    private Thread gamer;
    private volatile String line = "";

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("watch", MODE_PRIVATE);
    }

    static boolean gamer(Context context) {
        return running && preferences(context).getBoolean(GAMER, false);
    }

    static boolean instant(Context context) {
        return preferences(context).getBoolean(INSTANT, false);
    }

    static void send(Context context, String action) {
        context.startForegroundService(new Intent(context, WatchService.class).setAction(action));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int start) {
        // Siempre primero: Android cierra la app si el aviso fijo tarda en salir.
        startForeground(1, notification());
        String action = intent == null || intent.getAction() == null ? "" : intent.getAction();
        SharedPreferences.Editor edit = preferences(this).edit();
        if (action.equals(GAMER)) {
            edit.putBoolean(GAMER, true).putLong("since", Local.now());
            quiet(true);
        }
        if (action.equals(END)) {
            edit.putBoolean(GAMER, false);
            quiet(false);
        }
        if (action.equals(INSTANT)) edit.putBoolean(INSTANT, true);
        if (action.equals(NO_INSTANT)) edit.putBoolean(INSTANT, false);
        edit.apply();
        work();
        return START_STICKY;
    }

    private synchronized void work() {
        boolean play = preferences(this).getBoolean(GAMER, false);
        if (play && gamer == null) {
            gamer = new Thread(this::play);
            gamer.start();
        } else if (!play && gamer != null) {
            gamer.interrupt();
            gamer = null;
        }
        if (instant(this)) {
            try {
                Api api = new Api(new Vault(this), new byte[0], "");
                api.openForAlerts();
                JSONArray all = new JSONObject(api.call("servers", "{}")).getJSONArray("data");
                for (int i = 0; i < all.length(); i++) {
                    JSONObject server = all.getJSONObject(i);
                    if (servers.containsKey(server.getInt("id"))) continue;
                    boolean several = all.length() > 1;
                    boolean main = i == 0;
                    Thread thread = new Thread(() -> listen(server, several, main));
                    servers.put(server.getInt("id"), thread);
                    thread.start();
                }
            } catch (Exception ignored) {
                // sin perfil todavía
            }
        } else {
            stopServers();
        }
        Widgets.update(this);
        if (!play && !instant(this)) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        } else {
            getSystemService(NotificationManager.class).notify(1, notification());
        }
    }

    private void stopServers() {
        for (Thread thread : servers.values()) thread.interrupt();
        servers.clear();
    }

    private Notification notification() {
        boolean play = preferences(this).getBoolean(GAMER, false);
        Notification.Builder builder = Notices.build(this, Notices.RUNNING,
                play ? "Modo Gamer activo" : "Aviso inmediato encendido",
                play ? line.isEmpty() ? "Mirando tu consola..." : line : "Atenta a tus servidores")
                .setOngoing(true).setOnlyAlertOnce(true);
        if (play) {
            builder.addAction(new Notification.Action.Builder(null, "Terminar", PendingIntent.getService(this, 2,
                    new Intent(this, WatchService.class).setAction(END), PendingIntent.FLAG_IMMUTABLE)).build());
        }
        return builder.build();
    }

    /** Cada minuto: consola, ping, metas y batería. Termina solo si la consola se apaga. */
    private void play() {
        PowerManager.WakeLock awake = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vigia:gamer");
        awake.setReferenceCounted(false);
        Phone phone = Phone.get(this);
        long start = Local.now();
        long on = start;
        boolean seen = false;
        try {
            while (!Thread.interrupted()) {
                awake.acquire(3 * 60 * 1000L);
                try {
                    if (phone.wifi()) {
                        phone.local.consoles();
                        int ping = Lan.ping();
                        phone.home.ping(ping, Local.now());
                        JSONObject c = playing(phone.home);
                        if (c != null) {
                            seen = true;
                            on = Local.now();
                            long minutes = phone.home.current(c.getInt("id"), on);
                            line = (c.getString("game").isEmpty() ? c.getString("name") : c.getString("game"))
                                    + ", " + Home.span(minutes) + (ping < 0 ? ", sin internet" : ", ping " + ping + " ms");
                        } else {
                            line = "Tu consola no está encendida";
                        }
                        for (Home.Notice notice : phone.home.notices(Local.now())) Notices.house(this, notice);
                        getSystemService(NotificationManager.class).notify(1, notification());
                        Widgets.update(this);
                    }
                } catch (InterruptedException e) {
                    break;
                } catch (Exception ignored) {
                    // se intenta otra vez en un minuto
                }
                long now = Local.now();
                // Diez minutos apagada después de jugar, o media hora sin encenderla nunca.
                if (now - on > (seen ? 600 : 1800) || now - start > LONGEST) {
                    send(this, END);
                    break;
                }
                Thread.sleep(60000);
            }
        } catch (InterruptedException ignored) {
            // terminado por el usuario
        } finally {
            awake.release();
        }
    }

    static JSONObject playing(Home home) throws Exception {
        JSONArray all = home.consoles();
        for (int i = 0; i < all.length(); i++) {
            JSONObject c = all.getJSONObject(i);
            if (c.getBoolean("on") && Local.now() - c.getLong("seen") < 2400) return c;
        }
        return null;
    }

    /** Silencia el teléfono si se dio permiso, y al terminar lo deja como estaba. */
    private void quiet(boolean on) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (!manager.isNotificationPolicyAccessGranted()) return;
        SharedPreferences saved = preferences(this);
        if (on && !saved.contains("filter")) {
            saved.edit().putInt("filter", manager.getCurrentInterruptionFilter()).apply();
            manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
        } else if (!on && saved.contains("filter")) {
            manager.setInterruptionFilter(saved.getInt("filter", NotificationManager.INTERRUPTION_FILTER_ALL));
            saved.edit().remove("filter").apply();
        }
    }

    /** Deja una pregunta abierta en el servidor, que contesta en cuanto pasa algo. */
    private void listen(JSONObject server, boolean several, boolean main) {
        Api api = new Api(new Vault(this), new byte[0], "");
        api.openForAlerts();
        int failures = 0;
        try {
            int id = server.getInt("id");
            while (!Thread.interrupted()) {
                long seen = AlertsJob.lastSeen(this, id);
                boolean good = false;
                if (seen >= 0) {
                    AlertsJob.check(this, api, server, several, main);
                    JSONObject answer = new JSONObject(api.call("panel", "{\"server\":" + id
                            + ",\"command\":\"wait\",\"data\":{\"after\":" + AlertsJob.lastSeen(this, id) + "}}"));
                    good = answer.getBoolean("ok");
                    if (good) {
                        AlertsJob.news(this, id, several ? " en " + server.getString("name") : "",
                                answer.getJSONObject("data"));
                    }
                }
                failures = good ? 0 : failures + 1;
                Thread.sleep(good ? 1000 : Math.min(15, failures) * 60000L);
            }
        } catch (Exception ignored) {
            // apagado
        } finally {
            api.close();
        }
    }

    @Override
    public synchronized void onDestroy() {
        running = false;
        if (gamer != null) gamer.interrupt();
        stopServers();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
