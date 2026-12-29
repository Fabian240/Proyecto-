package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/** Órdenes que puede dar la pantalla. No depende de Android, para poder probarlo. */
final class Api {
    /** Dónde se guardan el perfil y sus servidores. */
    interface Store {
        String load();
        void save(String text) throws Exception;
    }

    private static final String DIR = "/opt/chomelo";
    private static final byte[] NOTHING = new byte[0];

    private final Store store;
    private final byte[] bundle;
    private final String version;
    private Ssh ssh;
    private int current; // servidor al que está conectado ssh
    private volatile boolean unlocked;

    /** bundle: los archivos del servidor en .tar.gz; version: su huella. */
    Api(Store store, byte[] bundle, String version) {
        this.store = store;
        this.bundle = bundle;
        this.version = version;
    }

    String call(String op, String args) {
        JSONObject answer = new JSONObject();
        try {
            try {
                JSONObject data = new JSONObject(args);
                // "check" usa su propia conexión: no debe esperar ni frenar a las demás.
                answer.put("data", op.equals("check") ? check(data.getInt("id")) : locked(op, data));
                answer.put("ok", true);
            } catch (Ssh.Failure e) {
                answer.put("ok", false).put("code", e.code).put("error", e.getMessage());
            } catch (Exception e) {
                answer.put("ok", false).put("code", "bug").put("error", "Error de la app: " + e);
            }
        } catch (JSONException e) {
            return "{\"ok\":false,\"code\":\"bug\",\"error\":\"Error de la app\"}";
        }
        return answer.toString();
    }

    private synchronized Object locked(String op, JSONObject args) throws Exception {
        return dispatch(op, args);
    }

    private Object dispatch(String op, JSONObject args) throws Exception {
        switch (op) {
            case "session": return session();
            case "create": return create(args.getString("name"), args.getString("password"));
            case "unlock": return unlock(args.getString("password"));
            case "restore": return restore(args.getString("text"), args.getString("password"));
            case "wipe": return wipe();
            default: break;
        }
        if (!unlocked) throw new Ssh.Failure("locked", "Vigía está bloqueada");
        switch (op) {
            case "lock": lock(); return JSONObject.NULL;
            case "password": return password(args.getString("old"), args.getString("new"));
            case "backup": return backup(args.getString("password"));
            case "servers": return servers();
            case "add": return add(args);
            case "rename": return rename(args.getInt("id"), args.getString("name"));
            case "remove": return remove(args.getInt("id"));
            case "connect": return connect(find(config(), args.getInt("id")));
            case "install": return install();
            case "progress": return progress();
            case "panel":
                // Evita que una orden tardía caiga en otro servidor.
                if (args.getInt("server") != current) throw new Ssh.Failure("none", "Sin conexión");
                return panel(args.getString("command"), args.getJSONObject("data"));
            default: throw new Ssh.Failure("bug", "Operación desconocida");
        }
    }

    // ---------- Perfil ----------

    /** {profile, finger, servers: [{id, name, host, port, password, key}], next} */
    private JSONObject config() throws JSONException {
        String text = store.load();
        if (text == null) return new JSONObject().put("servers", new JSONArray()).put("next", 1);
        JSONObject config = new JSONObject(text);
        if (config.has("servers")) return config;
        // Hasta la 1.1 se guardaba un solo servidor, sin perfil.
        config.put("id", 1).put("name", "Mi servidor");
        return new JSONObject().put("servers", new JSONArray().put(config)).put("next", 2);
    }

    private JSONObject session() throws JSONException {
        JSONObject config = config();
        JSONObject profile = config.optJSONObject("profile");
        return new JSONObject()
                .put("state", profile == null ? "new" : unlocked ? "open" : "locked")
                .put("name", profile == null ? "" : profile.getString("name"))
                .put("finger", config.optBoolean("finger"));
    }

    private static JSONObject profile(String name, String password) throws Exception {
        name = name.trim();
        if (name.isEmpty() || name.length() > 40) throw new Ssh.Failure("form", "Escribe tu usuario");
        return Secrets.hash(strong(password)).put("name", name);
    }

    private static String strong(String password) throws Ssh.Failure {
        if (password.length() < 8) {
            throw new Ssh.Failure("form", "La contraseña debe tener al menos 8 caracteres");
        }
        return password;
    }

    private JSONObject create(String name, String password) throws Exception {
        JSONObject config = config();
        if (config.has("profile")) throw new Ssh.Failure("locked", "Ya hay un perfil en este teléfono");
        store.save(config.put("profile", profile(name, password)).toString());
        unlocked = true;
        return session();
    }

    private JSONObject unlock(String password) throws Exception {
        verify(password);
        unlocked = true;
        return session();
    }

    /** Tras cinco fallos hay que esperar, cada vez más. */
    private JSONObject verify(String password) throws Exception {
        JSONObject config = config();
        JSONObject profile = config.optJSONObject("profile");
        if (profile == null) throw new Ssh.Failure("new", "Todavía no hay perfil");
        long now = System.currentTimeMillis();
        long wait = Math.min(config.optLong("until") - now, 3600000L);
        if (wait > 0) {
            throw new Ssh.Failure("wait", "Demasiados intentos. Espera " + (wait / 1000 + 1) + " segundos.");
        }
        if (!Secrets.matches(password, profile)) {
            int fails = config.optInt("fails") + 1;
            config.put("fails", fails);
            if (fails >= 5) {
                config.put("until", now + Math.min(3600000L, 30000L << Math.min(fails - 5, 7)));
            }
            store.save(config.toString());
            throw new Ssh.Failure("password", "Contraseña incorrecta");
        }
        if (config.optInt("fails") > 0) {
            config.remove("fails");
            config.remove("until");
            store.save(config.toString());
        }
        return config;
    }

    /** Solo se llama después de que Android confirme la huella. */
    synchronized void fingerprint(boolean enable) throws Exception {
        JSONObject config = config();
        if (enable && unlocked) store.save(config.put("finger", true).toString());
        else if (config.optBoolean("finger")) unlocked = true;
    }

    synchronized void forgetFingerprint() throws Exception {
        if (unlocked) store.save(config().put("finger", false).toString());
    }

    /** Sin esperar turno, para no frenar la pantalla. */
    void lock() {
        unlocked = false;
    }

    /** Para las revisiones en segundo plano, que no muestran nada del perfil. */
    void openForAlerts() {
        unlocked = true;
    }

    private Object password(String old, String fresh) throws Exception {
        JSONObject config = verify(old);
        String name = config.getJSONObject("profile").getString("name");
        store.save(config.put("profile", profile(name, fresh)).toString());
        return JSONObject.NULL;
    }

    private String backup(String password) throws Exception {
        JSONObject config = verify(password);
        return Secrets.encrypt(new JSONObject().put("name", config.getJSONObject("profile").getString("name"))
                .put("servers", config.getJSONArray("servers")).put("next", config.getInt("next"))
                .toString(), password);
    }

    private JSONObject restore(String text, String password) throws Exception {
        if (config().has("profile")) throw new Ssh.Failure("locked", "Ya hay un perfil en este teléfono");
        JSONObject config = new JSONObject(Secrets.decrypt(text, password));
        config.put("profile", profile(config.getString("name"), password)).remove("name");
        store.save(config.toString());
        unlocked = true;
        return session();
    }

    private Object wipe() throws Exception {
        close();
        store.save(null);
        unlocked = false;
        return JSONObject.NULL;
    }

    // ---------- Servidores ----------

    private JSONArray servers() throws JSONException {
        JSONArray view = new JSONArray();
        JSONArray all = config().getJSONArray("servers");
        for (int i = 0; i < all.length(); i++) {
            JSONObject s = all.getJSONObject(i);
            view.put(new JSONObject().put("id", s.getInt("id")).put("name", s.getString("name"))
                    .put("host", s.getString("host")).put("port", s.getInt("port")));
        }
        return view;
    }

    private static JSONObject find(JSONObject config, int id) throws Exception {
        JSONArray all = config.getJSONArray("servers");
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getInt("id") == id) return all.getJSONObject(i);
        }
        throw new Ssh.Failure("none", "Ese servidor ya no está en tu perfil");
    }

    private static String title(String name, String host) throws Ssh.Failure {
        name = name.trim();
        if (name.length() > 40) throw new Ssh.Failure("form", "El nombre es demasiado largo");
        return name.isEmpty() ? host : name;
    }

    /** Solo se guarda si la conexión funciona. Si ya estaba, se actualiza su contraseña. */
    private JSONObject add(JSONObject args) throws Exception {
        String host = args.getString("host").trim();
        int port = args.getInt("port");
        if (!host.matches("[A-Za-z0-9.:-]{1,253}")) {
            throw new Ssh.Failure("host", "La IP no es válida. Ejemplo: 203.0.113.10");
        }
        if (port < 1 || port > 65535) throw new Ssh.Failure("host", "El puerto no es válido");
        if (args.getString("password").isEmpty()) {
            throw new Ssh.Failure("auth", "Escribe la contraseña del servidor");
        }
        JSONObject config = config();
        JSONArray all = config.getJSONArray("servers");
        JSONObject server = null;
        for (int i = 0; i < all.length(); i++) {
            JSONObject s = all.getJSONObject(i);
            if (s.getString("host").equalsIgnoreCase(host) && s.getInt("port") == port) server = s;
        }
        boolean known = server != null;
        if (!known) {
            server = new JSONObject().put("id", config.getInt("next")).put("host", host).put("port", port);
        }
        String name = args.getString("name");
        if (!known || !name.trim().isEmpty()) server.put("name", title(name, host));
        server.put("password", args.getString("password"));
        JSONObject state = connect(server);
        if (!known) config.put("next", config.getInt("next") + 1).put("servers", all.put(server));
        store.save(config.toString());
        return state;
    }

    private Object rename(int id, String name) throws Exception {
        JSONObject config = config();
        JSONObject server = find(config, id);
        server.put("name", title(name, server.getString("host")));
        store.save(config.toString());
        return JSONObject.NULL;
    }

    private Object remove(int id) throws Exception {
        if (id == current) close();
        JSONObject config = config();
        find(config, id);
        JSONArray left = new JSONArray();
        JSONArray all = config.getJSONArray("servers");
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getInt("id") != id) left.put(all.getJSONObject(i));
        }
        store.save(config.put("servers", left).toString());
        return JSONObject.NULL;
    }

    /** Estado de un servidor de la lista, con una conexión aparte. */
    private JSONObject check(int id) throws Exception {
        if (!unlocked) throw new Ssh.Failure("locked", "Vigía está bloqueada");
        Api probe = new Api(store, bundle, version);
        try {
            JSONObject state = probe.connect(find(config(), id));
            if (state.getString("state").equals("ready")) {
                state.put("status", probe.panel("status", new JSONObject()));
            }
            return state;
        } finally {
            probe.close();
        }
    }

    synchronized void close() {
        if (ssh != null) ssh.close();
        ssh = null;
        current = 0;
    }

    private JSONObject connect(JSONObject server) throws Exception {
        close();
        ssh = new Ssh(server.getString("host"), server.getInt("port"),
                server.getString("password"), server.optString("key", null));
        ssh.connect();
        server.put("key", ssh.hostKey());
        JSONObject state = state().put("id", server.getInt("id"));
        current = server.getInt("id");
        return state;
    }

    private Ssh.Result run(String command, byte[] input, int seconds) throws Ssh.Failure {
        if (ssh == null) throw new Ssh.Failure("none", "Sin conexión");
        Ssh.Result result = ssh.run(command, input, seconds * 1000);
        if ((result.out + result.err).toLowerCase().contains("password change required")) {
            throw new Ssh.Failure("auth", "El servidor pide cambiar la contraseña de root. Hazlo "
                    + "desde la consola web de tu proveedor y usa aquí la nueva.");
        }
        return result;
    }

    private JSONObject state() throws Exception {
        Ssh.Result r = run("id -u; . /etc/os-release; echo \"$PRETTY_NAME\"; echo \"${ID_LIKE:-} $ID\";"
                + " cat " + DIR + "/VERSION 2>/dev/null || echo -", NOTHING, 20);
        String[] lines = r.out.split("\n");
        if (lines.length < 4) throw new Ssh.Failure("system", "No reconozco el sistema del servidor");
        if (!lines[0].trim().equals("0")) throw new Ssh.Failure("system", "Hay que entrar como root");
        if (!lines[2].contains("debian")) {
            throw new Ssh.Failure("system", "El servidor usa " + lines[1]
                    + ". Crea el droplet con Ubuntu 24.04.");
        }
        String installed = lines[3].trim();
        String state = progress().getString("state");
        if (!state.equals("running")) {
            state = installed.equals("-") ? "missing"
                    : installed.equals(version) ? "ready" : "outdated";
        }
        return new JSONObject().put("state", state).put("system", lines[1]);
    }

    /** Copia los archivos y arranca la instalación suelta: sigue aunque se corte el teléfono. */
    private Object install() throws Exception {
        if (progress().getString("state").equals("running")) return JSONObject.NULL;
        check(run("mkdir -p " + DIR + " && chmod 700 " + DIR + " && tar -xzf - -C " + DIR,
                bundle, 120));
        check(run("cd " + DIR + " && echo running > install.state && printf %s " + version
                + " > VERSION.new && (nohup setsid flock -o install.lock bash -c '"
                + "if ./install.sh; then mv VERSION.new VERSION; echo done > install.state;"
                + " else echo failed > install.state; fi' > install.log 2>&1 < /dev/null &)"
                + " && sleep 1", NOTHING, 30));
        return JSONObject.NULL;
    }

    private JSONObject progress() throws Exception {
        // Si dice "running" pero nadie tiene el cerrojo, se interrumpió (p. ej. un reinicio).
        Ssh.Result r = run("cd " + DIR + " 2>/dev/null || { echo none; exit 0; };"
                + " s=$(cat install.state 2>/dev/null || echo none);"
                + " if [ \"$s\" = running ] && flock -n install.lock true; then"
                + " s=$(cat install.state); [ \"$s\" = running ] && s=failed; fi;"
                + " echo \"$s\"; tail -n 40 install.log 2>/dev/null; true", NOTHING, 20);
        int cut = r.out.indexOf('\n');
        if (cut < 0) throw new Ssh.Failure("server", "Respuesta inesperada del servidor");
        return new JSONObject().put("state", r.out.substring(0, cut).trim())
                .put("log", r.out.substring(cut + 1));
    }

    private Object panel(String command, JSONObject data) throws Exception {
        if (!command.matches("[a-z]+")) throw new Ssh.Failure("bug", "Orden no válida");
        Ssh.Result r = run("python3 " + DIR + "/panel.py " + command,
                data.toString().getBytes(StandardCharsets.UTF_8), 60);
        check(r);
        JSONObject answer = new JSONObject(r.out.trim());
        if (!answer.getBoolean("ok")) throw new Ssh.Failure("server", answer.getString("error"));
        return answer.get("data");
    }

    private static void check(Ssh.Result r) throws Ssh.Failure {
        if (r.exit != 0) {
            String text = r.err.trim();
            throw new Ssh.Failure("server", "El servidor respondió con un error: "
                    + text.substring(Math.max(0, text.length() - 300)));
        }
    }
}
