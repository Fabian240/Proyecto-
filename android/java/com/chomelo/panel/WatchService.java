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
 * Vigía despierta: sigue la casa (cada minuto con la consola encendida, cada cinco si no) y, si se
 * pide, los servidores al instante. Android obliga a mostrar una notificación fija mientras tanto.
 */
public class WatchService extends Service {
    static final String FOLLOW = "follow";
    static final String NO_FOLLOW = "nofollow";
    static final String CHECK = "check";
    static final String INSTANT = "instant";
    static final String NO_INSTANT = "noinstant";
    static volatile boolean running;

    private final Map<Integer, Thread> servers = new HashMap<>();
    private Thread house;
    private Bubble bubble;
    private Flip flip;
    private volatile boolean on;
    private volatile String line = "";

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("watch", MODE_PRIVATE);
    }

    static boolean follow(Context context) {
        return preferences(context).getBoolean(FOLLOW, true);
    }

    /** Retoma lo que estaba encendido. Sin consola ni servidores no hay nada que seguir. */
    static void resume(Context context) {
        try {
            if (instant(context) || follow(context) && Phone.get(context).home.consoles().length() > 0) {
                send(context, CHECK);
            }
        } catch (Exception ignored) {
            // Android no deja empezar ahora: queda la revisión de cada 15 minutos
        }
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
        if (action.equals(FOLLOW)) edit.putBoolean(FOLLOW, true);
        if (action.equals(NO_FOLLOW)) edit.putBoolean(FOLLOW, false);
        if (action.equals(INSTANT)) edit.putBoolean(INSTANT, true);
        if (action.equals(NO_INSTANT)) edit.putBoolean(INSTANT, false);
        edit.apply();
        work();
        return START_STICKY;
    }

    private synchronized void work() {
        boolean follow = follow(this);
        if (follow && house == null) {
            house = new Thread(this::house);
            house.start();
        } else if (follow) {
            synchronized (house) {
                house.notifyAll(); // mirar ya
            }
        } else if (house != null) {
            house.interrupt();
            house = null;
            extras(false);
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
        if (!follow && !instant(this)) {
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
        boolean follow = follow(this);
        Notification.Builder builder = Notices.build(this, Notices.RUNNING,
                !follow ? "Atenta a tus servidores" : line.isEmpty() ? "Vigía cuida tu casa" : title,
                !follow ? "Aviso inmediato encendido" : line.isEmpty() ? "Mirando cómo va todo..." : line)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false);
        if (follow) {
            builder.addAction(action("Pausar o seguir", order("toggle")));
            if (Phone.get(this).local.hasTv()) builder.addAction(action("Silenciar el TV", BootReceiver.tv(this, "mute")));
            builder.addAction(action(on ? "Ya terminé" : "Voy a jugar", open(this, on ? "terminar" : "jugar", 22)));
        }
        return builder.build();
    }

    private static Notification.Action action(String text, PendingIntent intent) {
        return new Notification.Action.Builder(null, text, intent).build();
    }

    /** Botones de música de la notificación, el widget y la burbuja. */
    private PendingIntent order(String what) {
        return music(this, what);
    }

    static PendingIntent music(Context context, String what) {
        return PendingIntent.getBroadcast(context, 20, new Intent(context, BootReceiver.class)
                .setAction("music." + what), PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent open(Context context, String page, int code) {
        return PendingIntent.getActivity(context, code, new Intent(context, MainActivity.class)
                .setAction("go." + page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
    }

    private String title = "";

    /** Mira la casa, avisa y cumple las reglas. */
    private void house() {
        PowerManager.WakeLock awake = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vigia:house");
        awake.setReferenceCounted(false);
        Phone phone = Phone.get(this);
        Thread me = Thread.currentThread();
        try {
            while (!Thread.interrupted()) {
                awake.acquire(90 * 1000L);
                try {
                    look(this, phone);
                    JSONObject c = playing(phone.home);
                    on = c != null;
                    JSONObject scene = phone.home.scene(Local.now());
                    int ping = phone.home.lastPing(Local.now());
                    title = !phone.wifi() ? "Fuera del wifi" : scene.getBoolean("down") ? "Sin internet en casa"
                            : c == null ? "Todo tranquilo en casa" : c.getString("game").isEmpty() ? c.getString("name")
                            : c.getString("game");
                    line = c == null ? phone.wifi() ? ping < 0 ? "Consola en reposo" : "Consola en reposo, ping " + ping + " ms"
                            : "Sigo cuando vuelvas" : Home.span(phone.home.current(c.getInt("id"), Local.now()))
                            + (ping < 0 ? "" : ", ping " + ping + " ms");
                    getSystemService(NotificationManager.class).notify(1, notification());
                    Widgets.update(this);
                    extras(on);
                } catch (InterruptedException e) {
                    break;
                } catch (Exception ignored) {
                    // se intenta otra vez en la próxima vuelta
                }
                if (!on) awake.release(); // sin jugar, el teléfono puede dormir
                synchronized (me) {
                    me.wait(on ? 60_000 : 300_000);
                }
            }
        } catch (InterruptedException ignored) {
            // apagado por la persona
        } finally {
            if (awake.isHeld()) awake.release();
        }
    }

    /** Un vistazo con sus reglas y avisos. También lo usa la revisión de cada 15 minutos. */
    static void look(Context context, Phone phone) throws Exception {
        // La canción se anota para «Tu día» y la banda sonora de cada partida.
        if (phone.spotify.linked() && phone.spotify.stale()) {
            try {
                phone.spotify.look();
            } catch (Exception ignored) {
                // sin Spotify, lo demás sigue
            }
        }
        Acts.run(context, phone.local.step(Music.playing(context)));
        for (Home.Notice notice : phone.home.notices(Local.now())) Notices.house(context, notice);
        try {
            phone.local.run("weather", new JSONObject());
        } catch (Exception ignored) {
            // el paisaje sigue con el cielo despejado
        }
    }

    /** Burbuja y gesto de voltear, solo mientras se juega y si la persona los encendió. */
    private void extras(boolean playing) {
        new android.os.Handler(getMainLooper()).post(() -> {
            JSONObject prefs;
            try {
                prefs = Phone.get(this).home.pref();
            } catch (Exception e) {
                return;
            }
            boolean show = running && playing && prefs.optBoolean("bubble") && android.provider.Settings.canDrawOverlays(this);
            if (show && bubble == null) bubble = new Bubble(this);
            else if (!show && bubble != null) {
                bubble.remove();
                bubble = null;
            }
            boolean turn = running && playing && prefs.optBoolean("gestures");
            if (turn && flip == null) flip = new Flip(this);
            else if (!turn && flip != null) {
                flip.stop();
                flip = null;
            }
        });
    }

    static JSONObject playing(Home home) throws Exception {
        JSONArray all = home.consoles();
        for (int i = 0; i < all.length(); i++) {
            JSONObject c = all.getJSONObject(i);
            if (c.getBoolean("on") && Local.now() - c.getLong("seen") < 2400) return c;
        }
        return null;
    }

    /** La 1.3 podía dejar el teléfono en No molestar: si quedó así, se devuelve como estaba. */
    static void unquiet(Context context) {
        SharedPreferences saved = preferences(context);
        if (!saved.contains("filter")) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager.isNotificationPolicyAccessGranted()) {
            manager.setInterruptionFilter(saved.getInt("filter", NotificationManager.INTERRUPTION_FILTER_ALL));
        }
        saved.edit().remove("filter").remove("gamer").apply();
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
        if (house != null) house.interrupt();
        extras(false);
        stopServers();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
