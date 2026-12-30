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

    static final List<String> LISTS = Arrays.asList("games", "notes", "dates", "costs", "prefs");
    static final List<String> TYPES = Arrays.asList("ps4", "ps5", "xone", "xseries", "x360", "switch");
    private static final int GAP = 40 * 60;      // dos vistazos seguidos son la misma partida
    private static final int PAD_LIFE = 300;     // minutos, hasta aprender la duración real
    private static final int MIN_DAYS = 5;       // días de juego para hablar de costumbres

    private final Store store;
    private final ZoneId zone;
    private JSONObject data;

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
        for (String key : new String[]{"consoles", "sessions", "pings", "speeds", "devices"}) {
            if (!data.has(key)) data.put(key, new JSONArray());
        }
        for (String key : new String[]{"told", "lists"}) {
            if (!data.has(key)) data.put(key, new JSONObject());
        }
        if (!data.has("next")) data.put("next", 1);
    }

    private void save() throws Exception {
        store.save(data.toString());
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
        for (String key : new String[]{"sessions", "pings", "speeds", "devices", "told", "router"}) data.remove(key);
        prepare();
        save();
    }

    synchronized JSONObject view(long now) throws Exception {
        JSONObject view = new JSONObject(data.toString());
        view.remove("told");
        JSONArray consoles = view.getJSONArray("consoles");
        for (int i = 0; i < consoles.length(); i++) {
            JSONObject c = consoles.getJSONObject(i);
            c.put("padLeft", padLeft(c, now));
        }
        return view.put("insights", insights(now)).put("now", now);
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
        save();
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
        save();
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
                                + ". Puede ser una descarga en casa o tu proveedor. Usa «¿Por qué está lento?»."));
            }
        }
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
