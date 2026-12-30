package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/** Órdenes de la pantalla sobre la casa. No depende de Android, para poder probarlo. */
final class Local {
    interface Network {
        boolean wifi();
        String gateway();
        String own();
    }

    /** Lugar cifrado para el enlace con el TV. */
    interface Safe {
        String load();
        void save(String text) throws Exception;
    }

    static String speedUrl = "https://speed.cloudflare.com/__down?bytes=80000000";
    private final Home home;
    private final Network network;
    private final Safe safe;
    private Tv tv;
    /** Recibe el estado del TV en cuanto cambia. */
    volatile java.util.function.Consumer<JSONObject> watcher;
    private Tv.Pairing pairing;

    Local(Home home, Network network, Safe safe) {
        this.safe = safe;
        this.home = home;
        this.network = network;
    }

    static long now() {
        return System.currentTimeMillis() / 1000;
    }

    private void needWifi() throws Ssh.Failure {
        if (!network.wifi()) throw new Ssh.Failure("network", "Conéctate al wifi de tu casa");
    }

    Object run(String op, JSONObject args) throws Exception {
        long now = now();
        switch (op) {
            case "home": break;
            case "find":
                needWifi();
                return Console.find(args.getString("type"), args.optString("ip", ""), 1500);
            case "addConsole": {
                int id = home.addConsole(args.getString("type"), args.getString("name"), args.optString("ip", ""), now);
                look(id);
                break;
            }
            case "editConsole": home.editConsole(args.getInt("id"), args); break;
            case "removeConsole": home.removeConsole(args.getInt("id")); break;
            case "look": needWifi(); consoles(); break;
            case "live": needWifi(); consoles(); return home.now(now());
            case "pulse": {
                int ms = Lan.ping();
                if (network.wifi()) home.pulse(ms, now);
                return new JSONObject().put("ms", ms);
            }
            case "playstation": return Lan.playstation(args.optString("country", "CO"));
            case "charged": home.charged(args.getInt("id"), now); break;
            case "drained": home.drained(args.getInt("id")); break;
            case "cleaned": home.cleaned(args.getInt("id"), now); break;
            case "scan": needWifi(); scan(true); break;
            case "device": home.device(args.getString("key"), args); break;
            case "ping": {
                int ms = Lan.ping();
                if (network.wifi()) home.ping(ms, now); // el historial es el del wifi
                return new JSONObject().put("ms", ms);
            }
            case "router": {
                needWifi();
                String gateway = network.gateway();
                return new JSONObject().put("ms", gateway.isEmpty() ? -1 : Lan.router(gateway));
            }
            case "routerRead": {
                // Lo que se vio en la página del router: estado, aparatos o ambos.
                needWifi();
                JSONObject status = Router.status(args);
                JSONArray listed = Router.devices(args, network.gateway());
                double light = Router.fiber(args);
                if (!Double.isNaN(light)) home.fiber(light, now);
                if (status != null) {
                    consoles(); // para saber si el cable lento es de verdad o la consola está en reposo
                    home.router(status, now());
                }
                if (listed.length() > 0) merge(listed);
                return new JSONObject().put("status", status != null).put("devices", listed.length())
                        .put("fiber", !Double.isNaN(light));
            }
            case "speed": {
                if (!network.wifi() && !args.optBoolean("data")) {
                    throw new Ssh.Failure("data", "No estás en wifi. La prueba puede gastar hasta 250 MB.");
                }
                double mbps;
                try {
                    mbps = Lan.speed(speedUrl);
                } catch (Exception e) {
                    throw new Ssh.Failure("network", "No pude medir. Revisa tu internet.");
                }
                home.speed(mbps, now);
                return new JSONObject().put("mbps", mbps);
            }
            case "weather": {
                String city = home.pref().optString("city").trim();
                JSONObject old = home.weather();
                boolean same = old != null && city.equals(old.optString("city"));
                if (city.isEmpty()) home.weather(null);
                else if (!same || now - old.optLong("at") > 1800) home.weather(Weather.now(city, old, now));
                break;
            }
            case "tvs": needWifi(); return tvs();
            case "tvpair": {
                needWifi();
                String ip = args.getString("ip");
                if (!ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) throw new Ssh.Failure("form", "La IP no es válida");
                synchronized (safe) {
                    if (pairing != null) pairing.cancel();
                    pairing = null;
                    pairing = Tv.pair(ip);
                }
                return JSONObject.NULL;
            }
            case "tvcode": {
                synchronized (safe) {
                    if (pairing == null) throw new Ssh.Failure("form", "Empieza el enlace otra vez");
                    safe.save(pairing.finish(args.getString("code")).toString());
                    pairing = null;
                    if (tv != null) tv.close();
                    tv = null;
                }
                return JSONObject.NULL;
            }
            case "tvforget":
                synchronized (safe) {
                    safe.save(null);
                    if (tv != null) tv.close();
                    tv = null;
                }
                return JSONObject.NULL;
            case "tv": return tv(args.getString("do"), args.optString("arg"));
            case "set": home.set(args.getString("key"), args.get("value")); break;
            case "forgetMemory": home.forget(); break;
            default: throw new Ssh.Failure("bug", "Operación desconocida");
        }
        return home.view(now());
    }

    boolean hasTv() {
        return safe.load() != null;
    }

    /** Televisores de la red que aceptan este control: [{ip, name}]. */
    private JSONArray tvs() throws Exception {
        String own = network.own();
        if (own == null) throw new Ssh.Failure("network", "Conéctate al wifi de tu casa");
        String base = own.substring(0, own.lastIndexOf('.') + 1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(64);
        try {
            java.util.Map<String, java.util.concurrent.Future<Boolean>> all = new java.util.LinkedHashMap<>();
            for (int i = 1; i < 255; i++) {
                String ip = base + i;
                all.put(ip, pool.submit(() -> Tv.speaks(ip)));
            }
            JSONArray devices = home.view(now()).getJSONArray("devices");
            JSONArray found = new JSONArray();
            for (java.util.Map.Entry<String, java.util.concurrent.Future<Boolean>> e : all.entrySet()) {
                if (!e.getValue().get()) continue;
                String name = "";
                for (int i = 0; i < devices.length(); i++) {
                    JSONObject d = devices.getJSONObject(i);
                    if (d.getString("ip").equals(e.getKey())) {
                        name = d.getString("label").isEmpty() ? d.getString("name") : d.getString("label");
                    }
                }
                found.put(new JSONObject().put("ip", e.getKey()).put("name", name));
            }
            return found;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Teclas de Android que se pueden mandar, por su nombre en la pantalla. */
    private static int key(String name) throws Ssh.Failure {
        switch (name) {
            case "home": return 3;
            case "back": return 4;
            case "up": return 19;
            case "down": return 20;
            case "left": return 21;
            case "right": return 22;
            case "ok": return 23;
            case "louder": return 24;
            case "quieter": return 25;
            case "power": return 26;
            case "enter": return 66;
            case "erase": return 67;
            case "play": return 85;
            case "mute": return 164;
            case "input": return 178;
            case "hdmi1": return 243;
            case "hdmi2": return 244;
            case "hdmi3": return 245;
            case "hdmi4": return 246;
            default: throw new Ssh.Failure("bug", "Botón desconocido");
        }
    }

    Object tv(String action, String arg) throws Exception {
        needWifi();
        Tv tv;
        synchronized (safe) {
            if (this.tv == null) {
                String saved = safe.load();
                if (saved == null) throw new Ssh.Failure("tv", "Primero enlaza tu televisor");
                Tv fresh = new Tv(new JSONObject(saved));
                fresh.changed = () -> note(fresh);
                this.tv = fresh;
            }
            tv = this.tv;
        }
        switch (action) {
            case "state": {
                JSONObject state = tv.state();
                if (state.getBoolean("on")) home.tv(state.getString("app"), state.getInt("volume"), now());
                return state;
            }
            case "hdmi": {
                // La entrada que la persona confirmó para su consola.
                String saved = home.pref().optString("hdmi");
                if (saved.isEmpty()) throw new Ssh.Failure("form", "Primero busca la PS4 en Control");
                return tv(saved.startsWith("content:") ? "source" : saved, saved);
            }
            case "on": tv.power(true); break;
            case "off": tv.power(false); break;
            case "write": tv.write(arg); break;
            case "source": {
                // Cada fabricante le pone otro nombre a sus entradas HDMI; solo se aceptan entradas.
                if (!arg.matches("content://android\\.media\\.tv/passthrough/[A-Za-z0-9.%_]{5,120}")) {
                    throw new Ssh.Failure("bug", "Entrada no válida");
                }
                tv.app(arg);
                break;
            }
            case "app": {
                boolean name = arg.matches("[A-Za-z]\\w*(\\.\\w+)+");
                if (!name && !arg.startsWith("https://")) throw new Ssh.Failure("bug", "Enlace no válido");
                tv.app(name ? "market://launch?id=" + arg : arg);
                break;
            }
            default: tv.key(key(action));
        }
        return JSONObject.NULL;
    }

    private void note(Tv tv) {
        try {
            JSONObject state = tv.peek();
            if (state.getBoolean("on")) home.tv(state.getString("app"), state.getInt("volume"), now());
            java.util.function.Consumer<JSONObject> watcher = this.watcher;
            if (watcher != null) watcher.accept(state);
        } catch (Exception ignored) {
            // la próxima consulta lo corrige
        }
    }

    /** Dirección del TV enlazado, o vacío. */
    String tvAddress() throws Exception {
        String saved = safe.load();
        return saved == null ? "" : new JSONObject(saved).getString("ip");
    }

    /** Un vistazo completo a la casa. Devuelve las acciones que tocan según las reglas. */
    List<JSONObject> step(boolean music) throws Exception {
        JSONObject seen = new JSONObject().put("music", music).put("home", false);
        if (network.wifi()) {
            consoles();
            int ms = Lan.ping();
            boolean here = atHome();
            seen.put("home", here).put("ping", ms);
            if (here) home.ping(ms, now());
            if (here && hasTv()) {
                try {
                    tv("state", "");
                } catch (Exception ignored) {
                    // apagado del todo: no hay nada que anotar
                }
            }
        }
        return home.step(seen, now());
    }

    /** Estamos en casa si responde alguna consola o el TV conocido, aunque estén en reposo. */
    private boolean atHome() throws Exception {
        JSONArray all = home.consoles();
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).optBoolean("answered")) return true;
        }
        String saved = safe.load();
        if (saved != null && Tv.speaks(new JSONObject(saved).getString("ip"))) return true;
        String own = network.own();
        return own != null && home.familiar(Lan.known(own, home.view(now()).getJSONArray("devices")));
    }

    /** sure: el usuario está en casa. En segundo plano solo cuenta si la red se parece. */
    List<String> scan(boolean sure) throws Exception {
        String own = network.own();
        if (own == null) throw new Ssh.Failure("network", "Conéctate al wifi de tu casa");
        JSONArray found = Lan.scan(own, network.gateway());
        if (!sure && !home.familiar(found)) return new java.util.ArrayList<>();
        return home.devices(found, now());
    }

    /** Suma lo que dice el router a lo que respondió en la red: él también ve a los dormidos. */
    private void merge(JSONArray listed) throws Exception {
        String own = network.own();
        if (own == null) return;
        JSONArray found = Lan.scan(own, network.gateway());
        for (int i = 0; i < listed.length(); i++) {
            JSONObject d = listed.getJSONObject(i);
            JSONObject same = null;
            for (int j = 0; j < found.length() && same == null; j++) {
                if (found.getJSONObject(j).getString("ip").equals(d.getString("ip"))) same = found.getJSONObject(j);
            }
            if (same == null) found.put(same = d);
            else if (!same.optString("name").isEmpty() || d.getString("name").isEmpty()) continue;
            if (!d.getString("name").isEmpty()) same.put("name", d.getString("name")).put("routed", true);
        }
        home.devices(found, now());
    }

    void consoles() throws Exception {
        JSONArray all = home.consoles();
        for (int i = 0; i < all.length(); i++) look(all.getJSONObject(i).getInt("id"));
    }

    /** Pregunta a la consola y lo anota. Sin wifi no se anota nada: no estaríamos en casa. */
    private void look(int id) throws Exception {
        if (!network.wifi()) return;
        JSONArray all = home.consoles();
        JSONObject c = null;
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getInt("id") == id) c = all.getJSONObject(i);
        }
        if (c == null) return;
        String type = c.getString("type");
        String mark = c.optString("mark");
        JSONObject answer = pick(Console.find(type, c.getString("ip"), 1200), mark);
        // El router pudo darle otra dirección: se busca en toda la red si solo hay una de ese tipo.
        if (answer == null && !c.getString("ip").isEmpty() && Console.speaks(type)
                && (!mark.isEmpty() || only(all, type))) {
            answer = pick(Console.find(type, "", 1200), mark);
        }
        home.observe(id, answer, now());
    }

    /** La consola que ya conocemos; si aún no se ha visto ninguna, la primera. */
    private static JSONObject pick(JSONArray found, String mark) throws Exception {
        for (int i = 0; i < found.length(); i++) {
            JSONObject f = found.getJSONObject(i);
            if (mark.isEmpty() || !f.has("mark") || f.getString("mark").equals(mark)) return f;
        }
        return null;
    }

    private static boolean only(JSONArray all, String type) throws Exception {
        int count = 0;
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getString("type").equals(type)) count++;
        }
        return count == 1;
    }
}
