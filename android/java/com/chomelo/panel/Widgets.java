package com.chomelo.panel;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Los widgets. Todos leen lo mismo y se actualizan juntos. */
public abstract class Widgets extends AppWidgetProvider {
    public static class Console extends Widgets { }
    public static class Ping extends Widgets { }
    public static class Medium extends Widgets { }
    public static class Large extends Widgets { }
    public static class Remote extends Widgets { }

    private static final Class<?>[] ALL = {Console.class, Ping.class, Medium.class, Large.class, Remote.class};
    private static final int[] LAYOUTS = {R.layout.widget_console, R.layout.widget_ping,
            R.layout.widget_medium, R.layout.widget_large, R.layout.widget_remote};
    private static final String REFRESH = "com.chomelo.panel.REFRESH";
    private static final int GOOD = 0xFF1FA97A;
    private static final int WARN = 0xFFD9803A;
    private static final int BAD = 0xFFFF7A6B;
    private static final int DIM = 0xFFA2A7AF;

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        AlertsJob.schedule(context);
        update(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!REFRESH.equals(intent.getAction())) {
            super.onReceive(context, intent);
            return;
        }
        PendingResult pending = goAsync();
        new Thread(() -> {
            Phone phone = Phone.get(context);
            try {
                if (phone.wifi()) {
                    phone.local.consoles();
                    phone.home.ping(Lan.ping(), Local.now());
                }
            } catch (Exception ignored) {
                // se muestra lo último que se supo
            } finally {
                update(context);
                pending.finish();
            }
        }).start();
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences("widgets", Context.MODE_PRIVATE);
    }

    /** Resumen del primer servidor; status null si no respondió. */
    static void server(Context context, String name, JSONObject status) throws Exception {
        JSONObject out = new JSONObject().put("name", name).put("up", status != null);
        if (status != null) {
            long today = 0;
            int online = 0;
            JSONArray users = status.getJSONArray("users");
            for (int i = 0; i < users.length(); i++) {
                today += users.getJSONObject(i).getLong("today");
                online += users.getJSONObject(i).getInt("online");
            }
            out.put("text", online + (online == 1 ? " conectado, " : " conectados, ")
                    + String.format(new Locale("es"), "%.1f GB hoy", today / 1e9));
        }
        saved(context).edit().putString("server", out.toString()).apply();
    }

    static void clear(Context context) {
        saved(context).edit().clear().apply();
        update(context);
    }

    static void update(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        for (int i = 0; i < ALL.length; i++) {
            ComponentName name = new ComponentName(context, ALL[i]);
            int[] ids = manager.getAppWidgetIds(name);
            if (ids == null || ids.length == 0) continue;
            try {
                manager.updateAppWidget(name, draw(context, i));
            } catch (Exception ignored) {
                // un dato dañado no debe tumbar la app
            }
        }
    }

    static RemoteViews draw(Context context, int kind) throws Exception {
        RemoteViews v = new RemoteViews(context.getPackageName(), LAYOUTS[kind]);
        if (kind == 4) {
            remote(context, v);
            return v;
        }
        JSONObject all = Phone.get(context).home.view(Local.now());
        v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        v.setOnClickPendingIntent(R.id.refresh, PendingIntent.getBroadcast(context, 1,
                new Intent(context, Console.class).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE));
        long at = 0;
        if (kind != 1) at = console(context, v, all, kind);
        if (kind == 1 || kind == 3) at = Math.max(at, ping(v, all, kind));
        if (kind >= 2) {
            boolean on = WatchService.playing(Phone.get(context).home) != null;
            v.setTextViewText(R.id.start, on ? "Ya terminé" : "Voy a jugar");
            v.setOnClickPendingIntent(R.id.start, WatchService.open(context, on ? "terminar" : "jugar", 22));
            v.setOnClickPendingIntent(R.id.pause, WatchService.music(context, "toggle"));
            v.setOnClickPendingIntent(R.id.next, WatchService.music(context, "next"));
        }
        if (kind == 3) house(context, v, all);
        // Cuenta sola desde la última lectura: nunca dice "ahora" con un dato viejo.
        v.setViewVisibility(R.id.ago, at == 0 ? View.INVISIBLE : View.VISIBLE);
        v.setChronometer(R.id.ago, SystemClock.elapsedRealtime() - (Local.now() - at) * 1000, "hace %s", at > 0);
        return v;
    }

    private static long console(Context context, RemoteViews v, JSONObject all, int kind) throws Exception {
        JSONArray consoles = all.getJSONArray("consoles");
        JSONObject c = null;
        for (int i = 0; i < consoles.length(); i++) {
            JSONObject x = consoles.getJSONObject(i);
            if (c == null || x.getBoolean("on") && !c.getBoolean("on")) c = x;
        }
        if (kind >= 2) v.setViewVisibility(R.id.picture, View.GONE);
        if (c == null) {
            v.setTextViewText(R.id.name, "Vigía");
            v.setTextViewText(R.id.state, "");
            v.setTextViewText(R.id.game, "Agrega tu consola");
            if (kind >= 2) v.setTextViewText(R.id.time, "Toca para abrir la app");
            return 0;
        }
        boolean on = c.getBoolean("on");
        int id = c.getInt("id");
        long now = all.getLong("now");
        long day = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond();
        long today = 0;
        JSONArray sessions = all.getJSONArray("sessions");
        for (int i = 0; i < sessions.length(); i++) {
            JSONObject s = sessions.getJSONObject(i);
            if (s.getInt("c") == id) today += Math.max(0, s.getLong("e") - Math.max(day, s.getLong("s")));
        }
        String played = "Hoy: " + Home.span(today / 60);
        v.setTextViewText(R.id.name, c.getString("name"));
        v.setTextViewText(R.id.state, on ? "● Encendida" : c.optBoolean("answered") ? "En reposo" : "No responde");
        v.setTextColor(R.id.state, on ? GOOD : DIM);
        String game = c.getString("game");
        v.setTextViewText(R.id.game, !on ? played : !game.isEmpty() ? game
                : c.getString("type").startsWith("ps") ? "Menú principal" : "Jugando");
        if (kind >= 2) {
            Bitmap cover = picture(context, all, game);
            if (cover != null) v.setImageViewBitmap(R.id.picture, cover);
            v.setViewVisibility(R.id.picture, cover == null ? View.GONE : View.VISIBLE);
        }
        if (kind >= 2) v.setTextViewText(R.id.time, on ? played + ", aproximado" : "Sin jugar ahora");
        return Math.min(now, c.getLong("seen"));
    }

    /** El control del TV: cada botón manda una sola orden. */
    private static void remote(Context context, RemoteViews v) throws Exception {
        boolean tv = Phone.get(context).local.hasTv();
        v.setViewVisibility(R.id.keys, tv ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.none, tv ? View.GONE : View.VISIBLE);
        v.setOnClickPendingIntent(R.id.root, WatchService.open(context, "control", 24));
        Object[][] keys = {{R.id.power, "power"}, {R.id.quieter, "quieter"}, {R.id.louder, "louder"}, {R.id.mute, "mute"},
                {R.id.back, "back"}, {R.id.home, "home"}, {R.id.pause, "play"}, {R.id.ps, "hdmi"}};
        for (Object[] key : keys) v.setOnClickPendingIntent((Integer) key[0], BootReceiver.tv(context, (String) key[1]));
        if (Phone.get(context).home.pref().optString("hdmi").isEmpty()) {
            v.setOnClickPendingIntent(R.id.ps, WatchService.open(context, "fuente", 25));
        }
    }

    private static long ping(RemoteViews v, JSONObject all, int kind) throws Exception {
        JSONArray pings = all.getJSONArray("pings");
        if (pings.length() == 0) {
            v.setTextViewText(R.id.ping, "--");
            if (kind == 1) v.setTextViewText(R.id.rate, "");
            return 0;
        }
        JSONArray last = pings.getJSONArray(pings.length() - 1);
        int ms = last.getInt(1);
        v.setTextViewText(R.id.ping, ms < 0 ? "--" : String.valueOf(ms));
        if (kind == 1) {
            v.setTextViewText(R.id.rate, ms < 0 ? "Sin internet" : ms <= 60 ? "Bueno" : ms <= 100 ? "Regular" : "Alto");
            v.setTextColor(R.id.rate, ms < 0 || ms > 100 ? BAD : ms <= 60 ? GOOD : WARN);
            v.setImageViewBitmap(R.id.line, line(pings));
        }
        return last.getLong(0);
    }

    private static void house(Context context, RemoteViews v, JSONObject all) throws Exception {
        JSONArray speeds = all.getJSONArray("speeds");
        v.setTextViewText(R.id.speed, speeds.length() == 0 ? "Velocidad sin medir"
                : "Última medida: " + Math.round(speeds.getJSONArray(speeds.length() - 1).getDouble(1)) + " Mbps");
        JSONArray devices = all.getJSONArray("devices");
        int here = 0;
        int fresh = 0;
        long scanned = all.optLong("scanned");
        for (int i = 0; i < devices.length(); i++) {
            JSONObject d = devices.getJSONObject(i);
            if (d.getLong("last") < scanned) continue;
            here++;
            if (!d.getBoolean("known")) fresh++;
        }
        v.setTextViewText(R.id.devices, scanned == 0 ? "Wifi sin revisar"
                : here + (here == 1 ? " aparato en tu wifi" : " aparatos en tu wifi"));
        v.setTextViewText(R.id.fresh, fresh == 0 ? "" : fresh + (fresh == 1 ? " nuevo" : " nuevos"));
        String text = saved(context).getString("server", null);
        v.setViewVisibility(R.id.server, text == null ? View.GONE : View.VISIBLE);
        if (text != null) {
            JSONObject s = new JSONObject(text);
            v.setTextViewText(R.id.server_name, s.getString("name"));
            v.setTextViewText(R.id.server_text, s.getBoolean("up") ? s.getString("text") : "No responde");
            v.setTextColor(R.id.server_text, s.getBoolean("up") ? DIM : BAD);
        }
    }

    /** La carátula del juego si ya se bajó; en null se ve solo el fondo. */
    private static Bitmap picture(Context context, JSONObject all, String game) throws Exception {
        if (game.isEmpty()) return null;
        JSONArray covers = all.getJSONObject("lists").optJSONArray("covers");
        String key = "";
        for (int i = 0; covers != null && i < covers.length(); i++) {
            if (covers.getJSONObject(i).optString("game").equalsIgnoreCase(game)) key = covers.getJSONObject(i).optString("key");
        }
        String title = all.getJSONObject("titles").optString(game);
        if (key.isEmpty() && !title.isEmpty()) key = "title:" + title;
        return key.isEmpty() ? null : Art.saved(context, key);
    }

    /** Dibujo de los últimos 24 pings. */
    private static Bitmap line(JSONArray pings) throws Exception {
        int width = 420;
        int height = 110;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        int from = Math.max(0, pings.length() - 24);
        double top = 60;
        for (int i = from; i < pings.length(); i++) top = Math.max(top, pings.getJSONArray(i).getDouble(1));
        Path path = new Path();
        float x = 0;
        float y = 0;
        int count = pings.length() - from;
        for (int i = 0; i < count; i++) {
            x = count == 1 ? width - 14 : 4 + i * (width - 18f) / (count - 1);
            y = (float) (height - 12 - Math.max(0, pings.getJSONArray(from + i).getDouble(1)) / top * (height - 26));
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFFB07AE8);
        Path area = new Path(path);
        area.lineTo(x, height);
        area.lineTo(4, height);
        area.close();
        paint.setAlpha(36);
        canvas.drawPath(area, paint);
        paint.setAlpha(255);
        canvas.drawCircle(x, y, 9, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(5);
        paint.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(path, paint);
        return bitmap;
    }
}
