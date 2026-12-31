package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Lo que Vigía sabe de la casa: consolas, diario, internet y aparatos. Solo se guarda en el
 * teléfono. Aprende con cuentas sencillas (medianas y costumbres), y se puede borrar entero.
 */
final class Home {
    interface Store {
        String load();
        void save(String text) throws Exception;
    }

    static final List<String> LISTS = Arrays.asList("games", "notes", "dates", "costs", "prefs",
            "spots", "todos", "bills", "orders", "friends", "plays", "rules", "wish", "capsules", "goals",
            "places", "inbox", "covers", "album", "stuck", "nets");
    static final List<String> TYPES = Arrays.asList("ps4", "ps5", "xone", "xseries", "x360", "switch");
    private static final int GAP = 40 * 60;      // dos vistazos seguidos son la misma partida
    private static final int PAD_LIFE = 300;     // minutos, hasta aprender la duración real
    private static final int MIN_DAYS = 5;       // días de juego para hablar de costumbres

    private final Store store;
    private final ZoneId zone;
    private static final int TAPE = 12 * 60;    // vistazos del TV y la música que se unen
    private JSONObject data;
    private final java.util.Map<String, Object[]> written = new java.util.HashMap<>();

    Home(Store store, ZoneId zone) {
        this.store = store;
        this.zone = zone;
        try {
            String text = store.load();
            data = text == null ? new JSONObject() : new JSONObject(text);
            prepare();
        } catch (JSONException e) {
            data = new JSONObject();
            try {
                prepare();
            } catch (JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    private void prepare() throws JSONException {
        for (String key : new String[]{"consoles", "sessions", "pings", "speeds", "devices", "drops", "fiber",
                "songs", "tv", "cable"}) {
            if (!data.has(key)) data.put(key, new JSONArray());
        }
        for (String key : new String[]{"told", "lists", "habits", "titles"}) {
            if (!data.has(key)) data.put(key, new JSONObject());
        }
        if (!data.has("next")) data.put("next", 1);
    }

    private void save() throws Exception {
        store.save(data.toString());
    }

    /** Lo que se mira cada pocos segundos se escribe si cambió o si pasó un minuto: cuida la memoria. */
    private void save(String what, String now, long at) throws Exception {
        Object[] last = written.get(what);
        if (last != null && last[0].equals(now) && Math.abs(at - (Long) last[1]) < 60) return;
        written.put(what, new Object[]{now, at});
        save();
    }

    synchronized String export() {
        return data.toString();
    }

    synchronized void restore(String text) throws Exception {
        data = new JSONObject(text);
        prepare();
        save();
    }

    synchronized void clear() throws Exception {
        data = new JSONObject();
        prepare();
        store.save(null);
    }

    /** Borra lo aprendido, pero conserva consolas y listas. */
    synchronized void forget() throws Exception {
        for (String key : new String[]{"sessions", "pings", "speeds", "devices", "told", "router", "drops", "fiber",
                "habits", "snap", "failing", "songs", "tv", "cable", "titles"}) data.remove(key);
        prepare();
        save();
    }

    synchronized JSONObject view(long now) throws Exception {
        JSONObject view = new JSONObject(data.toString());
        for (String key : new String[]{"told", "snap"}) view.remove(key);
        JSONArray consoles = view.getJSONArray("consoles");
        for (int i = 0; i < consoles.length(); i++) {
            JSONObject c = consoles.getJSONObject(i);
            c.put("padLeft", padLeft(c, now));
        }
        return view.put("insights", insights(now)).put("now", now).put("scene", scene(now));
    }

    /** Solo lo que cambia a cada momento, para la pantalla en vivo. */
    synchronized JSONObject now(long now) throws Exception {
        JSONArray all = consoles();
        for (int i = 0; i < all.length(); i++) all.getJSONObject(i).put("padLeft", padLeft(all.getJSONObject(i), now));
        JSONObject out = new JSONObject().put("consoles", all).put("now", now).put("scene", scene(now));
        for (String key : new String[]{"sessions", "songs", "tv"}) {
            JSONArray list = data.getJSONArray(key);
            JSONArray tail = new JSONArray();
            for (int i = Math.max(0, list.length() - 6); i < list.length(); i++) tail.put(list.get(i));
            out.put(key, new JSONObject().put("count", list.length()).put("tail", tail));
        }
        return out;
    }

    /** Anota que el TV está encendido y en qué app. Tramos de [desde, hasta, app, volumen]. */
    synchronized void tv(String app, int volume, long now) throws Exception {
        JSONArray all = data.getJSONArray("tv");
        JSONArray last = all.length() == 0 ? null : all.getJSONArray(all.length() - 1);
        boolean near = last != null && now >= last.getLong(1) && now - last.getLong(1) <= TAPE;
        if (near && last.getString(2).equals(app)) {
            last.put(1, now).put(3, volume);
        } else {
            all.put(new JSONArray().put(near ? last.getLong(1) : now).put(now).put(app).put(volume));
            while (all.length() > 1500) all.remove(0);
        }
        save("tv", app, now);
    }

    /** Anota la canción que suena. progress: segundos que lleva, para saber cuándo empezó. */
    synchronized void song(JSONObject song, long progress, long now) throws Exception {
        String uri = song.optString("uri");
        if (uri.isEmpty()) return;
        JSONArray all = data.getJSONArray("songs");
        JSONObject last = all.length() == 0 ? null : all.getJSONObject(all.length() - 1);
        if (last != null && last.getString("u").equals(uri) && now >= last.getLong("e") && now - last.getLong("e") <= TAPE) {
            last.put("e", now);
        } else {
            long start = Math.min(now, Math.max(now - Math.max(0, progress), last == null ? 0 : last.getLong("e")));
            all.put(new JSONObject().put("s", start).put("e", now).put("u", uri).put("t", song.optString("title"))
                    .put("a", song.optString("artist")).put("c", song.optString("cover")));
            while (all.length() > 1500) all.remove(0);
        }
        save("song", uri, now);
    }

    // ---------- Consolas ----------

    synchronized JSONArray consoles() throws JSONException {
        return new JSONArray(data.getJSONArray("consoles").toString());
    }

    private JSONObject console(int id) throws Exception {
        JSONArray all = data.getJSONArray("consoles");
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getInt("id") == id) return all.getJSONObject(i);
        }
        throw new Ssh.Failure("none", "Esa consola ya no está en la lista");
    }

    synchronized int addConsole(String type, String name, String ip, long now) throws Exception {
        if (!TYPES.contains(type)) throw new Ssh.Failure("form", "Escoge qué consola es");
        if (name.trim().isEmpty() || name.length() > 40) throw new Ssh.Failure("form", "Escribe un nombre");
        int id = data.getInt("next");
        data.put("next", id + 1).getJSONArray("consoles").put(new JSONObject()
                .put("id", id).put("type", type).put("name", name.trim()).put("ip", ip)
                .put("on", false).put("game", "").put("seen", 0)
                .put("cleaned", now).put("cleanEvery", 90).put("goal", 0)
                .put("padFrom", 0).put("padLife", PAD_LIFE));
        save();
        return id;
    }

    synchronized void editConsole(int id, JSONObject changes) throws Exception {
        JSONObject c = console(id);
        if (changes.has("name")) {
            String name = changes.getString("name").trim();
            if (name.isEmpty() || name.length() > 40) throw new Ssh.Failure("form", "Escribe un nombre");
            c.put("name", name);
        }
        if (changes.has("ip")) c.put("ip", changes.getString("ip"));
        if (changes.has("goal")) c.put("goal", Math.max(0, Math.min(1440, changes.getInt("goal"))));
        if (changes.has("cleanEvery")) {
            c.put("cleanEvery", Math.max(0, Math.min(730, changes.getInt("cleanEvery"))));
        }
        save();
    }

    synchronized void removeConsole(int id) throws Exception {
        console(id);
        data.put("consoles", without(data.getJSONArray("consoles"), "id", id));
        data.put("sessions", without(data.getJSONArray("sessions"), "c", id));
        save();
    }

    private static JSONArray without(JSONArray all, String key, int value) throws JSONException {
        JSONArray left = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getInt(key) != value) left.put(all.getJSONObject(i));
        }
        return left;
    }

    /** answer: lo que respondió la consola, o null si no contestó. */
    synchronized void observe(int id, JSONObject answer, long now) throws Exception {
        JSONObject c = console(id);
        boolean on = answer != null && answer.optBoolean("on");
        String game = on ? answer.optString("game", "") : "";
        c.put("on", on).put("game", game).put("seen", now).put("answered", answer != null);
        if (answer != null) {
            c.put("last", now);
            if (answer.has("mark")) c.put("mark", answer.getString("mark"));
            if (answer.has("ip")) c.put("ip", answer.getString("ip"));
            if (answer.has("version")) c.put("version", answer.getString("version"));
        }
        // El código del juego sirve para pedir su carátula oficial.
        if (!game.isEmpty() && answer.optString("title").matches("[A-Z]{4}\\d{5}(_\\d\\d)?")) {
            data.getJSONObject("titles").put(game, answer.getString("title"));
        }
        if (on) {
            JSONArray sessions = data.getJSONArray("sessions");
            JSONObject last = null;
            for (int i = sessions.length() - 1; i >= 0 && last == null; i--) {
                if (sessions.getJSONObject(i).getInt("c") == id) last = sessions.getJSONObject(i);
            }
            boolean near = last != null && now - last.getLong("e") <= GAP;
            if (near && last.getString("g").equals(game)) {
                last.put("e", now);
            } else {
                // Al cambiar de juego, el rato entre los dos vistazos cuenta para el nuevo.
                sessions.put(new JSONObject().put("c", id).put("g", game)
                        .put("s", near ? last.getLong("e") : now).put("e", now));
                while (sessions.length() > 3000) sessions.remove(0);
            }
        }
        save("console" + id, on + game + (answer != null), now);
    }

    /** Minutos de consola encendida desde un momento. */
    private long played(int id, long from) throws JSONException {
        long seconds = 0;
        JSONArray sessions = data.getJSONArray("sessions");
        for (int i = 0; i < sessions.length(); i++) {
            JSONObject s = sessions.getJSONObject(i);
            if (s.getInt("c") == id) seconds += Math.max(0, s.getLong("e") - Math.max(from, s.getLong("s")));
        }
        return seconds / 60;
    }

    /** Minutos de juego seguidos en la partida de ahora, sin contar cambios de juego. */
    synchronized long current(int id, long now) throws Exception {
        JSONArray sessions = data.getJSONArray("sessions");
        long start = -1;
        for (int i = sessions.length() - 1; i >= 0; i--) {
            JSONObject s = sessions.getJSONObject(i);
            if (s.getInt("c") != id) continue;
            if (start < 0 ? now - s.getLong("e") > GAP : s.getLong("e") < start) break;
            start = s.getLong("s");
        }
        return start < 0 ? 0 : (now - start) / 60;
    }

    private Object padLeft(JSONObject c, long now) throws JSONException {
        long from = c.getLong("padFrom");
        return from == 0 ? JSONObject.NULL
                : (Object) Math.max(0, c.getInt("padLife") - played(c.getInt("id"), from));
    }

    synchronized void charged(int id, long now) throws Exception {
        console(id).put("padFrom", now);
        save();
    }

    /** El control se descargó: así se aprende cuánto dura de verdad. */
    synchronized void drained(int id) throws Exception {
        JSONObject c = console(id);
        if (c.getLong("padFrom") == 0) throw new Ssh.Failure("form", "Primero toca «Ya lo cargué»");
        long used = played(id, c.getLong("padFrom"));
        if (used < 30) throw new Ssh.Failure("form", "Todavía no vi suficiente juego para aprender");
        c.put("padLife", c.optBoolean("padLearned") ? (c.getInt("padLife") + used) / 2 : used);
        c.put("padLearned", true).put("padFrom", 0);
        save();
    }

    synchronized void cleaned(int id, long now) throws Exception {
        console(id).put("cleaned", now);
        save();
    }

    // ---------- Internet y aparatos ----------

    synchronized void ping(int ms, long now) throws Exception {
        sample("pings", ms, now, 2500);
    }

    /** El ping en vivo se mide a cada momento, pero solo se guarda uno por minuto. */
    synchronized void pulse(int ms, long now) throws Exception {
        JSONArray all = data.getJSONArray("pings");
        if (all.length() == 0 || now - all.getJSONArray(all.length() - 1).getLong(0) >= 60) ping(ms, now);
    }

    synchronized void speed(double mbps, long now) throws Exception {
        sample("speeds", mbps, now, 300);
    }

    private void sample(String key, double value, long now, int keep) throws Exception {
        JSONArray all = data.getJSONArray(key).put(new JSONArray().put(now).put(value));
        while (all.length() > keep) all.remove(0);
        save();
    }

    /** Une lo encontrado con lo conocido. Devuelve los nombres de los aparatos nuevos. */
    synchronized List<String> devices(JSONArray found, long now) throws Exception {
        JSONArray all = data.getJSONArray("devices");
        if (found.length() == 0) return new ArrayList<>();
        boolean first = all.length() == 0; // la primera vez todo es nuevo: no se avisa
        List<String> fresh = new ArrayList<>();
        for (int i = 0; i < found.length(); i++) {
            JSONObject f = found.getJSONObject(i);
            String name = f.optString("name", "");
            String ip = f.getString("ip");
            String key = name.isEmpty() ? ip : name + "|" + f.optString("model", "");
            JSONObject d = null;
            for (int j = 0; j < all.length() && d == null; j++) {
                JSONObject x = all.getJSONObject(j);
                // Si antes no decía su nombre y ahora sí, sigue siendo el mismo.
                if (x.getString("key").equals(key)
                        || x.getString("key").equals(ip) && x.getString("ip").equals(ip)
                        && now - x.getLong("last") < 86400) d = x;
                // El nombre lo dijo el router y el aparato no lo repite: sigue siendo él.
                else if (name.isEmpty() && x.optBoolean("routed") && x.getString("ip").equals(ip)
                        && now - x.getLong("last") < 86400) d = x;
            }
            if (d != null && name.isEmpty() && d.optBoolean("routed")) {
                name = d.getString("name");
                key = d.getString("key");
            }
            if (d == null) {
                d = new JSONObject().put("first", now).put("known", first).put("label", "");
                all.put(d);
                if (!first) fresh.add(name.isEmpty() ? ip : name);
            }
            d.put("key", key).put("ip", ip).put("name", name).put("last", now)
                    .put("routed", f.optBoolean("routed", d.optBoolean("routed")))
                    .put("kind", f.optString("kind", d.optString("kind", "")))
                    .put("maker", f.optString("maker", d.optString("maker", "")))
                    .put("model", f.optString("model", d.optString("model", "")));
        }
        data.put("scanned", now);
        while (all.length() > 200) all.remove(0);
        save();
        return fresh;
    }

    /**
     * Anota el estado del router. Con el tiempo que lleva conectado se sabe si el internet se cayó
     * desde la última lectura, y si fue el router, la fibra o la empresa.
     */
    synchronized void router(JSONObject status, long now) throws Exception {
        JSONObject r = data.optJSONObject("router");
        if (r == null) r = new JSONObject().put("cuts", new JSONArray());
        JSONArray cuts = r.getJSONArray("cuts");
        if (r.has("net") && status.has("net") && later(r, status, "net", now)) {
            cuts.put(new JSONArray().put(now - status.getLong("net")).put(
                    later(r, status, "up", now) ? "router" : later(r, status, "fiber", now) ? "fiber" : "company"));
            while (cuts.length() > 50) cuts.remove(0);
        }
        data.put("router", new JSONObject(status.toString()).put("cuts", cuts).put("at", now)
                .put("from", r.optLong("from", now)));
        // Con la consola en reposo el cable va lento y es normal: solo se anota encendida.
        int mbps = wire(status.optJSONArray("ports"));
        if (mbps > 0 && lit(now) != null) {
            JSONArray cable = data.getJSONArray("cable");
            if (cable.length() == 0 || cable.getJSONArray(cable.length() - 1).getInt(1) != mbps
                    || now - cable.getJSONArray(cable.length() - 1).getLong(0) > 6 * 3600) {
                cable.put(new JSONArray().put(now).put(mbps));
                while (cable.length() > 200) cable.remove(0);
            }
        }
        save();
    }

    /** Velocidad del único cable conectado; 0 si hay varios o ninguno, porque no se sabe cuál es. */
    private static int wire(JSONArray ports) throws JSONException {
        int up = 0;
        int mbps = 0;
        for (int i = 0; ports != null && i < ports.length(); i++) {
            if (!ports.getJSONObject(i).optBoolean("up")) continue;
            up++;
            mbps = ports.getJSONObject(i).optInt("mbps");
        }
        return up == 1 ? mbps : 0;
    }

    /** Si ese contador volvió a empezar: ahora arranca más tarde que en la lectura anterior. */
    private static boolean later(JSONObject old, JSONObject fresh, String key, long now) throws JSONException {
        return old.has(key) && fresh.has(key)
                && now - fresh.getLong(key) > old.getLong("at") - old.getLong(key) + 300;
    }

    /** Si lo encontrado se parece a la casa. Evita confundirla con el wifi de otro sitio. */
    synchronized boolean familiar(JSONArray found) throws JSONException {
        JSONArray all = data.getJSONArray("devices");
        int named = 0;
        int same = 0;
        boolean names = false;
        for (int i = 0; i < all.length(); i++) {
            JSONObject d = all.getJSONObject(i);
            String kind = d.getString("kind");
            if (kind.equals("router") || d.getString("name").equals("Este celular")) continue;
            names |= !d.getString("name").isEmpty();
            for (int j = 0; j < found.length(); j++) {
                JSONObject f = found.getJSONObject(j);
                if (!f.optString("name").isEmpty() && f.optString("name").equals(d.getString("name"))) named++;
                else if (f.getString("ip").equals(d.getString("ip"))) same++;
            }
        }
        return names ? named > 0 : same > 1;
    }

    synchronized long scanned() {
        return data.optLong("scanned");
    }

    synchronized void device(String key, JSONObject changes) throws Exception {
        JSONArray all = data.getJSONArray("devices");
        for (int i = 0; i < all.length(); i++) {
            JSONObject d = all.getJSONObject(i);
            if (!d.getString("key").equals(key)) continue;
            if (changes.optBoolean("remove")) {
                all.remove(i);
            } else {
                d.put("known", true);
                String label = changes.optString("label", d.getString("label")).trim();
                d.put("label", label.substring(0, Math.min(40, label.length())));
            }
            save();
            return;
        }
        throw new Ssh.Failure("none", "Ese aparato ya no está en la lista");
    }

    // ---------- Listas del usuario ----------

    synchronized void set(String key, Object value) throws Exception {
        if (!LISTS.contains(key) || value.toString().length() > 200000) {
            throw new Ssh.Failure("form", "Es demasiado largo para guardarlo");
        }
        data.getJSONObject("lists").put(key, value);
        save();
    }

    // ---------- Lo que va pasando ----------

    /** Señal de la fibra que dice el router, en dBm. */
    synchronized void fiber(double dbm, long now) throws Exception {
        JSONArray all = data.getJSONArray("fiber");
        if (all.length() > 0 && now - all.getJSONArray(all.length() - 1).getLong(0) < 1800) return;
        sample("fiber", dbm, now, 400);
    }

    synchronized void weather(JSONObject weather) throws Exception {
        data.put("weather", weather);
        save();
    }

    synchronized JSONObject weather() {
        return data.optJSONObject("weather");
    }

    synchronized JSONObject pref() throws JSONException {
        JSONObject prefs = data.getJSONObject("lists").optJSONObject("prefs");
        return prefs == null ? new JSONObject() : new JSONObject(prefs.toString());
    }

    private JSONObject lit(long now) throws JSONException {
        JSONArray all = data.getJSONArray("consoles");
        for (int i = 0; i < all.length(); i++) {
            JSONObject c = all.getJSONObject(i);
            if (c.getBoolean("on") && now - c.getLong("seen") < GAP) return c;
        }
        return null;
    }

    /**
     * Compara este momento con el anterior y devuelve las acciones de las reglas que se cumplen.
     * seen: {home, ping (si se midió), music}. Anota de paso los cortes y las costumbres.
     */
    synchronized List<JSONObject> step(JSONObject seen, long now) throws Exception {
        JSONObject old = data.optJSONObject("snap");
        JSONObject c = lit(now);
        boolean home = seen.optBoolean("home");
        JSONObject snap = new JSONObject().put("on", c != null).put("at", now)
                .put("home", home || old != null && old.optBoolean("home") && now - old.optLong("left", now) < 900)
                .put("left", home ? now : old == null ? 0 : old.optLong("left"))
                .put("down", old != null && old.optBoolean("down"));
        if (home && seen.has("ping")) {
            boolean fails = seen.getInt("ping") < 0;
            if (fails && !data.has("failing")) data.put("failing", now);
            else if (fails) snap.put("down", true); // a la segunda vez seguida es un corte de verdad
            else {
                if (snap.getBoolean("down")) {
                    JSONArray drops = data.getJSONArray("drops").put(
                            new JSONArray().put(data.optLong("failing", now)).put(now));
                    while (drops.length() > 200) drops.remove(0);
                }
                data.remove("failing");
                snap.put("down", false);
            }
        }
        if (c != null && seen.optBoolean("music")) {
            JSONArray days = data.getJSONObject("habits").optJSONArray("music");
            if (days == null) days = new JSONArray();
            if (days.length() == 0 || days.getLong(days.length() - 1) != day(now)) days.put(day(now));
            while (days.length() > 30) days.remove(0);
            data.getJSONObject("habits").put("music", days);
        }
        data.put("snap", snap);
        List<JSONObject> actions = new ArrayList<>();
        if (old != null) {
            List<String> events = new ArrayList<>();
            if (snap.getBoolean("on") != old.getBoolean("on")) events.add(snap.getBoolean("on") ? "on" : "off");
            if (snap.getBoolean("down") != old.getBoolean("down")) events.add(snap.getBoolean("down") ? "down" : "up");
            if (snap.getBoolean("home") && !old.getBoolean("home")) events.add("home");
            JSONArray rules = data.getJSONObject("lists").optJSONArray("rules");
            for (int i = 0; rules != null && i < rules.length(); i++) {
                JSONObject rule = rules.getJSONObject(i);
                if (!rule.optBoolean("paused") && matches(rule, events, c, old.getLong("at"), now)) {
                    JSONArray todo = rule.getJSONArray("do");
                    for (int j = 0; j < todo.length(); j++) actions.add(todo.getJSONObject(j));
                }
            }
        }
        save();
        return actions;
    }

    private boolean matches(JSONObject rule, List<String> events, JSONObject c, long before, long now)
            throws Exception {
        String when = rule.getString("when");
        if (when.equals("played")) {
            if (c == null) return false;
            long minutes = current(c.getInt("id"), now);
            long limit = Math.max(1, rule.optInt("value", 180));
            // Una vez por partida: solo al cruzar el límite.
            return minutes >= limit && minutes - (now - before) / 60 < limit;
        }
        if (when.equals("time")) {
            String[] parts = rule.optString("value").split(":");
            if (parts.length != 2) return false;
            long due = at(now).toLocalDate().atTime(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]))
                    .atZone(zone).toEpochSecond();
            return before < due && due <= now && now - due < 3600;
        }
        return events.contains(when);
    }

    /** Último ping de la última media hora, o -1. */
    synchronized int lastPing(long now) throws JSONException {
        JSONArray all = data.getJSONArray("pings");
        if (all.length() == 0 || now - all.getJSONArray(all.length() - 1).getLong(0) > 1800) return -1;
        return all.getJSONArray(all.length() - 1).getInt(1);
    }

    /** Juego de ahora y dónde quedó la persona, o null si no lo anotó. */
    synchronized String[] spot(long now) throws Exception {
        JSONObject c = lit(now);
        JSONObject spots = data.getJSONObject("lists").optJSONObject("spots");
        if (c == null || spots == null || !spots.has(c.getString("game"))) return null;
        return new String[]{c.getString("game"), spots.getJSONObject(c.getString("game")).getString("text")};
    }

    /** Próxima vez que suena el despertador, en segundos; 0 si está apagado. */
    static long alarm(JSONObject alarm, long now, ZoneId zone) {
        String[] parts = alarm == null ? new String[0] : alarm.optString("time").split(":");
        JSONArray days = alarm == null ? null : alarm.optJSONArray("days"); // 1 es lunes; vacío, todos
        if (parts.length != 2 || !alarm.optBoolean("on")) return 0;
        LocalDate today = Instant.ofEpochSecond(now).atZone(zone).toLocalDate();
        for (int i = 0; i < 8; i++) {
            LocalDate day = today.plusDays(i);
            boolean rings = days == null || days.length() == 0;
            for (int k = 0; days != null && k < days.length(); k++) rings |= days.optInt(k) == day.getDayOfWeek().getValue();
            long at = day.atTime(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])).atZone(zone).toEpochSecond();
            if (rings && at > now) return at;
        }
        return 0;
    }

    /** Lo que pinta el paisaje. */
    synchronized JSONObject scene(long now) throws Exception {
        java.util.Map<String, Long> played = new java.util.HashMap<>();
        JSONArray sessions = data.getJSONArray("sessions");
        for (int i = 0; i < sessions.length(); i++) {
            JSONObject s = sessions.getJSONObject(i);
            if (!s.getString("g").isEmpty()) played.merge(s.getString("g"), s.getLong("e") - s.getLong("s"), Long::sum);
        }
        List<java.util.Map.Entry<String, Long>> best = new ArrayList<>(played.entrySet());
        best.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        JSONArray world = new JSONArray();
        for (int i = 0; i < Math.min(6, best.size()); i++) {
            world.put(new JSONArray().put(best.get(i).getKey()).put(best.get(i).getValue() / 60));
        }
        JSONArray goals = data.getJSONObject("lists").optJSONArray("goals");
        int done = 0;
        for (int i = 0; goals != null && i < goals.length(); i++) done += goals.getJSONObject(i).optBoolean("done") ? 1 : 0;
        JSONObject weather = data.optJSONObject("weather");
        JSONObject snap = data.optJSONObject("snap");
        boolean fresh = weather != null && now - weather.optLong("at") < 3 * 3600;
        return new JSONObject().put("on", lit(now) != null)
                .put("down", snap != null && snap.optBoolean("down") && now - snap.getLong("at") < GAP)
                .put("sky", fresh ? weather.optString("sky", "clear") : "clear")
                .put("world", world).put("goals", done);
    }

    // ---------- Memoria ----------

    static final class Notice {
        final String title;
        final String text;

        Notice(String title, String text) {
            this.title = title;
            this.text = text.replace(" m..", " m."); // "10:00 p. m." ya trae su punto
        }
    }

    private ZonedDateTime at(long seconds) {
        return Instant.ofEpochSecond(seconds).atZone(zone);
    }

    /** Minuto del día contando desde las 6 de la mañana, para que la madrugada vaya al final. */
    private int minute(long seconds) {
        ZonedDateTime t = at(seconds);
        return (t.getHour() * 60 + t.getMinute() + 1440 - 360) % 1440;
    }

    /** El día de juego termina a las 6 de la mañana. */
    private long day(long seconds) {
        return at(seconds - 6 * 3600).toLocalDate().toEpochDay();
    }

    private static double middle(List<Double> values, double where) {
        Collections.sort(values);
        return values.get((int) Math.min(values.size() - 1, Math.floor(values.size() * where)));
    }

    private List<Double> pings(long from, int hour) throws JSONException {
        List<Double> found = new ArrayList<>();
        JSONArray all = data.getJSONArray("pings");
        for (int i = 0; i < all.length(); i++) {
            JSONArray p = all.getJSONArray(i);
            if (p.getLong(0) >= from && p.getDouble(1) >= 0
                    && (hour < 0 || at(p.getLong(0)).getHour() / 2 == hour)) found.add(p.getDouble(1));
        }
        return found;
    }

    /** Última hora habitual de juego de cada día, en minutos desde las 6; -1 si falta historia. */
    private int bedtime(long now) throws JSONException {
        java.util.TreeMap<Long, Double> ends = new java.util.TreeMap<>();
        JSONArray sessions = data.getJSONArray("sessions");
        for (int i = 0; i < sessions.length(); i++) {
            JSONObject s = sessions.getJSONObject(i);
            long day = day(s.getLong("e"));
            if (s.getLong("e") > now - 42 * 86400 && day < day(now)) {
                ends.merge(day, (double) minute(s.getLong("e")), Math::max);
            }
        }
        return ends.size() < MIN_DAYS ? -1 : (int) middle(new ArrayList<>(ends.values()), 0.8);
    }

    private String clock(int minutes) {
        int m = (minutes + 360) % 1440;
        int h = m / 60;
        return (h % 12 == 0 ? 12 : h % 12) + ":" + String.format("%02d", m % 60) + (h < 12 ? " a. m." : " p. m.");
    }

    static String span(long minutes) {
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
    }

    /** Lo aprendido, cada cosa con qué pasa, por qué y qué hacer. */
    private JSONArray insights(long now) throws Exception {
        JSONArray list = new JSONArray();
        int bed = bedtime(now);
        if (bed >= 0) {
            list.put(card("Sueles terminar de jugar cerca de las " + clock(bed),
                    "Es lo que vi en tus últimos días de juego.",
                    "Si una noche la consola sigue encendida mucho después, te aviso."));
        }
        java.util.TreeMap<Long, Long> week = new java.util.TreeMap<>();
        JSONArray sessions = data.getJSONArray("sessions");
        for (int i = 0; i < sessions.length(); i++) {
            JSONObject s = sessions.getJSONObject(i);
            week.merge((day(now) - day(s.getLong("s"))) / 7, s.getLong("e") - s.getLong("s"), Long::sum);
        }
        long current = week.getOrDefault(0L, 0L) / 60;
        long before = week.getOrDefault(1L, 0L) / 60;
        if (before >= 60 && (current > before * 1.5 || current < before * 0.5)) {
            list.put(card((current > before ? "Más" : "Menos") + " juego que la semana pasada",
                    "Llevas " + span(current) + " en 7 días; la anterior fueron " + span(before) + ".",
                    current > before ? "Si quieres un tope, pon una meta en la consola." : "Nada que hacer."));
        }
        List<Double> all = pings(now - 14 * 86400, -1);
        if (all.size() >= 30) {
            double usual = middle(all, 0.5);
            int best = -1;
            int worst = -1;
            double low = Double.MAX_VALUE;
            double high = 0;
            for (int block = 0; block < 12; block++) {
                List<Double> some = pings(now - 14 * 86400, block);
                if (some.size() < 4) continue;
                double value = middle(some, 0.5);
                if (value < low) { low = value; best = block; }
                if (value > high) { high = value; worst = block; }
            }
            list.put(card("Tu ping normal es de " + Math.round(usual) + " ms",
                    "Es el valor de la mitad de " + all.size() + " mediciones desde este celular.",
                    "Por debajo de 60 ms se juega bien en línea; por encima de 100 se nota."));
            if (best >= 0 && best != worst && high > low * 1.3) {
                list.put(card("Tu mejor hora para jugar en línea: de " + hours(best),
                        "Ahí el ping baja a " + Math.round(low) + " ms. De " + hours(worst) + " sube a "
                                + Math.round(high) + " ms.",
                        "Deja las partidas importantes para tu mejor hora."));
            }
        }
        JSONArray consoles = data.getJSONArray("consoles");
        for (int i = 0; i < consoles.length(); i++) {
            JSONObject c = consoles.getJSONObject(i);
            if (c.optBoolean("padLearned")) {
                list.put(card("El control de " + c.getString("name") + " dura unas " + span(c.getInt("padLife")),
                        "Lo calculé con el tiempo de juego entre una carga y otra.",
                        "Si cada vez dura menos, la batería se está gastando."));
            }
        }
        return list;
    }

    private String hours(int block) {
        return clock((block * 120 + 1440 - 360) % 1440) + " a " + clock((block * 120 + 120 + 1440 - 360) % 1440);
    }

    private static JSONObject card(String title, String why, String todo) throws JSONException {
        return new JSONObject().put("title", title).put("why", why).put("todo", todo);
    }

    /** Una vez por día de juego para cada cosa. */
    private boolean tell(String key, long now) throws JSONException {
        JSONObject told = data.getJSONObject("told");
        if (told.optLong(key, -1) == day(now)) return false;
        told.put(key, day(now));
        return true;
    }

    private JSONArray list(String key) throws JSONException {
        JSONArray found = data.getJSONObject("lists").optJSONArray(key);
        return found == null ? new JSONArray() : found;
    }

    /** Días hasta el próximo pago de un recibo mensual. */
    static long until(int day, LocalDate today) {
        LocalDate due = today.withDayOfMonth(Math.min(day, today.lengthOfMonth()));
        if (due.isBefore(today)) {
            LocalDate next = today.plusMonths(1).withDayOfMonth(1);
            due = next.withDayOfMonth(Math.min(day, next.lengthOfMonth()));
        }
        return due.toEpochDay() - today.toEpochDay();
    }

    /** Pagos, pendientes, partidas, cápsulas y el resumen de la mañana. */
    private void life(List<Notice> out, long now) throws Exception {
        ZonedDateTime time = at(now);
        LocalDate date = time.toLocalDate();
        long today = date.toEpochDay();
        JSONObject prefs = pref();
        List<String> morning = new ArrayList<>();
        JSONArray bills = list("bills");
        for (int i = 0; i < bills.length(); i++) {
            JSONObject b = bills.getJSONObject(i);
            long left = until(b.getInt("day"), date);
            String month = date.plusDays(left).toString().substring(0, 7);
            if (month.equals(b.optString("paid"))) continue;
            if (left == 0) morning.add("pagar " + b.getString("title"));
            if ((left == 3 || left <= 1) && time.getHour() >= 8 && tell("bill" + b.getString("title") + left, now)) {
                out.add(new Notice("Pagar " + b.getString("title"),
                        left == 0 ? "Vence hoy." : left == 1 ? "Vence mañana." : "Vence en 3 días."));
            }
        }
        JSONArray todos = list("todos");
        for (int i = 0; i < todos.length(); i++) {
            JSONObject t = todos.getJSONObject(i);
            if (t.optBoolean("done") || t.optString("date").isEmpty()) continue;
            if (LocalDate.parse(t.getString("date")).toEpochDay() <= today) morning.add(t.getString("title"));
        }
        JSONArray plays = list("plays");
        for (int i = 0; i < plays.length(); i++) {
            JSONObject p = plays.getJSONObject(i);
            long left = p.getLong("at") - now;
            if (left > 0 && at(p.getLong("at")).toLocalDate().equals(date)) {
                morning.add(p.getString("game") + " con " + p.getString("who"));
            }
            if (left > 0 && left <= 1800 && tell("play" + p.getLong("at"), now)) {
                out.add(new Notice(p.getString("game") + " con " + p.getString("who"),
                        "Es en " + Math.max(1, left / 60) + " minutos. Prende la consola y revisa el internet."));
            }
        }
        JSONArray capsules = list("capsules");
        for (int i = 0; i < capsules.length(); i++) {
            JSONObject c = capsules.getJSONObject(i);
            if (!c.optBoolean("open") && LocalDate.parse(c.getString("date")).toEpochDay() <= today
                    && tell("capsule" + c.getLong("at"), now)) {
                out.add(new Notice("Se abrió una cápsula del tiempo", "La guardaste hace tiempo para hoy. Ábrela en Vigía."));
            }
        }
        if (list("wish").length() > 0 && time.getDayOfWeek() == java.time.DayOfWeek.FRIDAY && time.getHour() >= 17
                && tell("wish", now)) {
            out.add(new Notice("¿Bajó algún juego que quieres?", "Revisa si bajaron de precio: en Ofertas abres cada uno con un toque."));
        }
        if (prefs.optBoolean("plus")) {
            // Los juegos de PS Plus cambian el primer martes de cada mes.
            LocalDate first = date.with(java.time.temporal.TemporalAdjusters.firstInMonth(java.time.DayOfWeek.TUESDAY));
            LocalDate next = date.isBefore(first) ? first
                    : date.plusMonths(1).with(java.time.temporal.TemporalAdjusters.firstInMonth(java.time.DayOfWeek.TUESDAY));
            if (date.equals(first) && time.getHour() >= 12 && tell("plusnew", now)) {
                out.add(new Notice("Cambian los juegos de PS Plus", "Hoy suelen salir los nuevos. Reclámalos aunque no los juegues ya."));
            } else if (next.toEpochDay() - today == 2 && time.getHour() >= 10 && tell("plusend", now)) {
                out.add(new Notice("Últimos días de los juegos de PS Plus",
                        "El martes suelen cambiar. Si te falta alguno de este mes, reclámalo."));
            }
        }
        if (prefs.optBoolean("morning") && time.getHour() >= 6 && time.getHour() < 12 && !morning.isEmpty()
                && tell("morning", now)) {
            out.add(new Notice(morning.size() == 1 ? "Hoy tienes una cosa" : "Hoy tienes " + morning.size() + " cosas",
                    String.join(". ", morning) + "."));
        }
        JSONArray fiber = data.getJSONArray("fiber");
        if (fiber.length() > 0) {
            JSONArray last = fiber.getJSONArray(fiber.length() - 1);
            List<Double> all = new ArrayList<>();
            for (int i = 0; i < fiber.length(); i++) all.add(fiber.getJSONArray(i).getDouble(1));
            double usual = middle(all, 0.5);
            boolean weak = last.getDouble(1) < -27 || fiber.length() >= 5 && last.getDouble(1) < usual - 3;
            if (weak && now - last.getLong(0) < 86400 && tell("fiber", now)) {
                out.add(new Notice("La señal de tu fibra bajó", String.format(new java.util.Locale("es"),
                        "Está en %.1f dBm y lo normal era %.1f. Revisa que el cable delgado no esté doblado. "
                                + "Si sigue así, repórtalo a tu empresa.", last.getDouble(1), usual)));
            }
        }
        int worst = worstBlock(now);
        int minute = time.getHour() * 60 + time.getMinute();
        if (worst >= 0 && lit(now) != null && worst * 120 - minute > 0 && worst * 120 - minute <= 60 && tell("worst", now)) {
            out.add(new Notice("En un rato sube tu ping", "Casi siempre se pone lento de " + hours(worst)
                    + ". Si vas a jugar en línea, aprovecha ahora."));
        }
    }

    /** Bloque de dos horas en que el internet casi siempre va peor, o -1 si no se nota. */
    private int worstBlock(long now) throws JSONException {
        List<Double> all = pings(now - 14 * 86400, -1);
        if (all.size() < 60) return -1;
        double usual = middle(all, 0.5);
        int worst = -1;
        double high = usual * 1.4;
        for (int block = 0; block < 12; block++) {
            List<Double> some = pings(now - 14 * 86400, block);
            if (some.size() < 8) continue;
            double value = middle(some, 0.5);
            if (value > high) { high = value; worst = block; }
        }
        return worst;
    }

    /** Avisos que tocan ahora. */
    synchronized List<Notice> notices(long now) throws Exception {
        List<Notice> list = new ArrayList<>();
        int bed = bedtime(now);
        JSONArray consoles = data.getJSONArray("consoles");
        for (int i = 0; i < consoles.length(); i++) {
            JSONObject c = consoles.getJSONObject(i);
            int id = c.getInt("id");
            String name = c.getString("name");
            boolean on = c.getBoolean("on") && now - c.getLong("seen") < GAP;
            long today = played(id, at(now - 6 * 3600).toLocalDate().atStartOfDay(zone).toEpochSecond() + 6 * 3600);
            if (on && c.getInt("goal") > 0 && today >= c.getInt("goal") && tell("goal" + id, now)) {
                list.add(new Notice("Llegaste a tu meta de juego",
                        "Hoy van " + span(today) + " en " + name + ". Tu meta es " + span(c.getInt("goal"))
                                + ". Buen momento para guardar y descansar."));
            }
            int minute = minute(now);
            boolean late = bed >= 0 ? minute > Math.max(bed + 60, 17 * 60) : minute > 20 * 60;
            if (on && late && tell("late" + id, now)) {
                list.add(new Notice(name + " sigue encendida",
                        "Son las " + clock(minute) + (bed >= 0 ? " y sueles terminar cerca de las " + clock(bed) : "")
                                + ". Si nadie está jugando, ponla en reposo."));
            }
            Object left = padLeft(c, now);
            if (on && left != JSONObject.NULL && ((Number) left).longValue() <= 60 && tell("pad" + id, now)) {
                list.add(new Notice("Al control le queda poca batería",
                        "Calculo " + span(((Number) left).longValue()) + " de juego en " + name
                                + ". Conéctalo ahora y sigue jugando con el cable."));
            }
            int every = c.getInt("cleanEvery");
            if (every > 0 && now - c.getLong("cleaned") > every * 86400L
                    && day(now) % 7 == 0 && tell("clean" + id, now)) {
                list.add(new Notice("Toca limpiar " + name,
                        "Pasaron " + (now - c.getLong("cleaned")) / 86400 + " días. El polvo la calienta: "
                                + "límpiala apagada y desconectada, sin abrirla."));
            }
        }
        // Cada dos meses, mirar el espacio: con menos de un 10 % libre las consolas van lentas.
        if (consoles.length() > 0 && day(now) % 60 == 0 && tell("space", now)) {
            list.add(new Notice("Mira el espacio libre de tu consola",
                    "Borra juegos que ya no uses y pasa las capturas a una memoria USB. "
                            + "Con el disco casi lleno, todo carga más despacio."));
        }
        JSONArray pings = data.getJSONArray("pings");
        List<Double> usual = pings(now - 14 * 86400, -1);
        if (usual.size() >= 30 && pings.length() >= 3) {
            double normal = middle(usual, 0.5);
            boolean slow = true;
            for (int i = pings.length() - 3; i < pings.length(); i++) {
                JSONArray p = pings.getJSONArray(i);
                slow &= p.getDouble(1) > Math.max(normal * 2, normal + 40) && now - p.getLong(0) < 2 * 3600;
            }
            if (slow && tell("ping", now)) {
                list.add(new Notice("Tu internet está más lento de lo normal",
                        "El ping está en " + Math.round(pings.getJSONArray(pings.length() - 1).getDouble(1))
                                + " ms y lo normal son " + Math.round(normal)
                                + ". Puede ser una descarga en casa o tu proveedor. Usa «Arregla mi internet»."));
            }
        }
        JSONArray cable = data.getJSONArray("cable");
        if (cable.length() > 0) {
            JSONArray last = cable.getJSONArray(cable.length() - 1);
            if (last.getInt(1) <= 100 && now - last.getLong(0) < 3600 && lit(now) != null && tell("cable", now)) {
                list.add(new Notice("El cable de la consola va a " + last.getInt(1) + " Mbps",
                        "Debería ir a 1000. En Internet te muestro cómo arreglarlo paso a paso."));
            }
        }
        life(list, now);
        JSONArray dates = data.getJSONObject("lists").optJSONArray("dates");
        long today = at(now).toLocalDate().toEpochDay();
        for (int i = 0; dates != null && i < dates.length(); i++) {
            JSONObject d = dates.getJSONObject(i);
            long left;
            try {
                left = LocalDate.parse(d.getString("date")).toEpochDay() - today;
            } catch (RuntimeException e) {
                continue;
            }
            if ((left == 0 || left == 1 || left == 3) && tell("date" + d.getString("title") + left, now)) {
                list.add(new Notice(d.getString("title"),
                        left == 0 ? "Es hoy." : left == 1 ? "Es mañana." : "Faltan 3 días."));
            }
        }
        if (!list.isEmpty()) save();
        return list;
    }
}
