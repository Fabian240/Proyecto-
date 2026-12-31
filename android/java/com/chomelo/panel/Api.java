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
    private volatile long boxUntil; // hasta cuándo se puede ver la caja fuerte
    private static final long BOX_MS = 2 * 60 * 1000;
    private Home home;
    private Local local;

    /** Lo de la casa. Sin esto (en segundo plano) solo se manejan servidores. */
    Api with(Home home, Local local) {
        this.home = home;
        this.local = local;
        return this;
    }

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
                answer.put("data", op.equals("check") ? check(data.getInt("id"))
                        : op.startsWith("home:") ? local(op.substring(5), data) : locked(op, data));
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

    private Object local(String op, JSONObject args) throws Exception {
        if (!unlocked) throw new Ssh.Failure("locked", "Vigía está bloqueada");
        return local.run(op, args);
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
            case "cloudopen": return cloudOpen(args);
            case "recover": return recover(args);
            case "recovered": return recovered(args);
            case "rescue": return rescue(args.getString("code"), args.getString("password"));
            case "restorecode": return restoreCode(args.getString("text"), args.getString("code"), args.getString("password"));
            default: break;
        }
        if (!unlocked) throw new Ssh.Failure("locked", "Vigía está bloqueada");
        switch (op) {
            case "lock": lock(); return JSONObject.NULL;
            case "password": return password(args.getString("old"), args.getString("new"));
            case "backup": return backup(args.getString("password"));
            case "paper": return paper(args.getString("password"));
            case "boxopen": verify(args.getString("password")); boxUntil = System.currentTimeMillis() + BOX_MS; return box();
            case "box": return box();
            case "boxsave": return boxSave(args);
            case "boxdrop": return boxDrop(args.getString("id"));
            case "boxclose": boxUntil = 0; return JSONObject.NULL;
            case "servers": return servers();
            case "add": return add(args);
            case "rename": return rename(args.getInt("id"), args.getString("name"));
            case "remove": return remove(args.getInt("id"));
            case "connect": {
                JSONObject state = connect(find(config(), args.getInt("id")));
                if (state.getString("state").equals("ready")) sync(false);
                return state;
            }
            case "install": return install();
            case "progress": return progress();
            case "usekey": return useKey(args.getInt("server"));
            case "onlykey": return onlyKey(args.getInt("server"), args.getBoolean("on"));
            case "exportusers":
                verify(args.getString("password"));
                need(args.getInt("server"));
                return Secrets.encrypt(panel("export", new JSONObject()).toString(), args.getString("password"));
            case "importusers":
                need(args.getInt("server"));
                return panel("import", new JSONObject(
                        Secrets.decrypt(args.getString("text"), args.getString("password"))));
            case "cloudon": return cloudOn(args.getInt("server"), args.getString("password"));
            case "cloudoff": return cloudOff(args.getInt("server"));
            case "cloudsync": return sync(true);
            case "panel":
                // Evita que una orden tardía caiga en otro servidor.
                need(args.getInt("server"));
                return panel(args.getString("command"), args.getJSONObject("data"));
            default: throw new Ssh.Failure("bug", "Operación desconocida");
        }
    }

    private void need(int server) throws Ssh.Failure {
        if (server == 0 || server != current) throw new Ssh.Failure("none", "Sin conexión");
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
                .put("cloud", config.has("cloud") && !config.getJSONObject("cloud").optString("url").isEmpty())
                .put("cloudServer", config.has("cloud") ? config.getJSONObject("cloud").getInt("server") : 0)
                .put("paper", config.has("paper"))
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

    private static void turn(JSONObject config) throws Ssh.Failure {
        long wait = Math.min(config.optLong("until") - System.currentTimeMillis(), 3600000L);
        if (wait > 0) {
            throw new Ssh.Failure("wait", "Demasiados intentos. Espera " + (wait / 1000 + 1) + " segundos.");
        }
    }

    private Ssh.Failure missed(JSONObject config, String why) throws Exception {
        int fails = config.optInt("fails") + 1;
        config.put("fails", fails);
        if (fails >= 5) {
            config.put("until", System.currentTimeMillis() + Math.min(3600000L, 30000L << Math.min(fails - 5, 7)));
        }
        store.save(config.toString());
        return new Ssh.Failure("password", why);
    }

    /** Tras cinco fallos hay que esperar, cada vez más. */
    private JSONObject verify(String password) throws Exception {
        JSONObject config = config();
        JSONObject profile = config.optJSONObject("profile");
        if (profile == null) throw new Ssh.Failure("new", "Todavía no hay perfil");
        turn(config);
        if (!Secrets.matches(password, profile)) throw missed(config, "Contraseña incorrecta");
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
        else if (config.optBoolean("finger")) {
            // Con la app ya abierta, la huella es para ver la caja fuerte.
            if (unlocked) boxUntil = System.currentTimeMillis() + BOX_MS;
            unlocked = true;
        }
    }

    synchronized void forgetFingerprint() throws Exception {
        if (unlocked) store.save(config().put("finger", false).toString());
    }

    /** Sin esperar turno, para no frenar la pantalla. */
    void lock() {
        unlocked = false;
        boxUntil = 0;
    }

    /** Para las revisiones en segundo plano, que no muestran nada del perfil. */
    void openForAlerts() {
        unlocked = true;
    }

    private Object password(String old, String fresh) throws Exception {
        JSONObject config = verify(old);
        String name = config.getJSONObject("profile").getString("name");
        config.put("profile", profile(name, fresh));
        if (config.has("cloud")) Cloud.seal(config.getJSONObject("cloud"), fresh);
        store.save(config.toString());
        return config.has("cloud") ? sync(true) : JSONObject.NULL;
    }

    private String backup(String password) throws Exception {
        JSONObject config = verify(password);
        JSONObject file = new JSONObject(Secrets.encrypt(contents(config), password));
        JSONObject paper = config.optJSONObject("paper");
        if (paper != null) {
            // La contraseña de esta copia, guardada bajo el código de papel.
            file.put("rescue", new JSONObject().put("byCode", paper.getString("byCode"))
                    .put("password", Secrets.encrypt(password, paper.getString("key"))));
        }
        return file.toString();
    }

    // ---------- Código de recuperación ----------

    /** Hace un código nuevo, que se muestra una sola vez. El anterior deja de servir en este teléfono. */
    private JSONObject paper(String password) throws Exception {
        JSONObject config = verify(password);
        String code = Cloud.paper();
        String key = Cloud.paper() + Cloud.paper();
        config.put("paper", Secrets.hash(Cloud.clean(code)).put("key", key).put("byCode", Secrets.encrypt(key, Cloud.clean(code))));
        store.save(config.toString());
        return new JSONObject().put("code", code);
    }

    private static String code(String text) throws Ssh.Failure {
        String code = Cloud.clean(text);
        if (code.length() != 20) throw new Ssh.Failure("form", "El código tiene 20 letras y números");
        return code;
    }

    /** En este teléfono: el código deja poner otra contraseña. */
    private JSONObject rescue(String text, String password) throws Exception {
        JSONObject config = config();
        JSONObject paper = config.optJSONObject("paper");
        if (!config.has("profile") || paper == null) throw new Ssh.Failure("form", "Este perfil no tiene código de recuperación");
        strong(password);
        String code = code(text);
        turn(config);
        if (!Secrets.matches(code, paper)) throw missed(config, "Ese código no es correcto");
        config.put("profile", profile(config.getJSONObject("profile").getString("name"), password));
        config.remove("fails");
        config.remove("until");
        if (config.has("cloud")) {
            Cloud.seal(config.getJSONObject("cloud"), password);
            config.getJSONObject("cloud").put("dirty", true);
        }
        store.save(config.toString());
        unlocked = true;
        return session();
    }

    /** En un teléfono nuevo: el código abre una copia sin saber su contraseña. */
    private JSONObject restoreCode(String text, String typed, String password) throws Exception {
        if (config().has("profile")) throw new Ssh.Failure("locked", "Ya hay un perfil en este teléfono");
        strong(password);
        String code = code(typed);
        JSONObject rescue;
        try {
            rescue = new JSONObject(text).optJSONObject("rescue");
        } catch (JSONException e) {
            throw new Ssh.Failure("backup", "Ese archivo no es una copia de Vigía");
        }
        if (rescue == null) throw new Ssh.Failure("backup", "Esta copia se guardó antes de crear el código. Se abre con su contraseña.");
        String key;
        try {
            key = Secrets.decrypt(rescue.getString("byCode"), code);
        } catch (Ssh.Failure e) {
            throw new Ssh.Failure("backup", "El código no es el de esta copia");
        }
        return load(new JSONObject(Secrets.decrypt(text, Secrets.decrypt(rescue.getString("password"), key))), password);
    }

    // ---------- Caja fuerte ----------

    private JSONArray box() throws Exception {
        if (System.currentTimeMillis() > boxUntil) throw new Ssh.Failure("box", "La caja fuerte está cerrada");
        boxUntil = System.currentTimeMillis() + BOX_MS;
        JSONArray all = config().optJSONArray("box");
        return all == null ? new JSONArray() : all;
    }

    private JSONArray boxSave(JSONObject item) throws Exception {
        JSONArray all = box();
        String name = item.getString("name").trim();
        String secret = item.getString("secret").trim();
        if (name.isEmpty() || name.length() > 60) throw new Ssh.Failure("form", "Escribe un nombre");
        if (secret.isEmpty() || secret.length() > 2000) throw new Ssh.Failure("form", "Escribe lo que quieres guardar");
        if (all.length() >= 200) throw new Ssh.Failure("form", "La caja está llena");
        JSONArray next = new JSONArray().put(new JSONObject().put("id", Cloud.paper()).put("name", name)
                .put("secret", secret).put("at", System.currentTimeMillis() / 1000));
        for (int i = 0; i < all.length(); i++) next.put(all.get(i));
        store.save(config().put("box", next).toString());
        return next;
    }

    private JSONArray boxDrop(String id) throws Exception {
        JSONArray all = box();
        JSONArray next = new JSONArray();
        for (int i = 0; i < all.length(); i++) if (!all.getJSONObject(i).getString("id").equals(id)) next.put(all.get(i));
        store.save(config().put("box", next).toString());
        return next;
    }

    /** Todo lo que se lleva una copia: servidores y lo de la casa. */
    private String contents(JSONObject config) throws JSONException {
        JSONObject all = new JSONObject().put("name", config.getJSONObject("profile").getString("name"))
                .put("servers", config.getJSONArray("servers")).put("next", config.getInt("next"));
        JSONObject cloud = config.optJSONObject("cloud");
        if (cloud != null) {
            // Para que el teléfono nuevo siga actualizando la misma nube.
            JSONObject copy = new JSONObject();
            for (String k : new String[]{"server", "key", "byCode", "url"}) copy.put(k, cloud.opt(k));
            all.put("cloud", copy);
        }
        for (String k : new String[]{"paper", "box"}) if (config.has(k)) all.put(k, config.get(k));
        if (home != null) all.put("home", new JSONObject(home.export()));
        return all.toString();
    }

    private JSONObject restore(String text, String password) throws Exception {
        if (config().has("profile")) throw new Ssh.Failure("locked", "Ya hay un perfil en este teléfono");
        return load(new JSONObject(Secrets.decrypt(text, password)), password);
    }

    private JSONObject load(JSONObject config, String password) throws Exception {
        config.put("profile", profile(config.getString("name"), password)).remove("name");
        if (config.has("cloud")) Cloud.seal(config.getJSONObject("cloud"), password);
        JSONObject house = (JSONObject) config.remove("home");
        if (home != null && house != null) home.restore(house.toString());
        store.save(config.toString());
        unlocked = true;
        return session();
    }

    // ---------- Nube ----------

    /** Activa la nube en el servidor conectado. Devuelve el código de papel, que no se guarda. */
    private JSONObject cloudOn(int server, String password) throws Exception {
        JSONObject config = verify(password);
        need(server);
        String paper = Cloud.paper();
        config.put("cloud", Cloud.setup(server, password, paper));
        JSONObject state = push(config);
        store.save(config.toString());
        return state.put("paper", paper);
    }

    private JSONObject push(JSONObject config) throws Exception {
        JSONObject cloud = config.getJSONObject("cloud");
        JSONObject state = (JSONObject) panel("cloudsave", new JSONObject()
                .put("user", config.getJSONObject("profile").getString("name"))
                .put("salt", cloud.getString("salt")).put("token", cloud.getString("token"))
                .put("byPassword", cloud.getString("byPassword")).put("byCode", cloud.getString("byCode"))
                .put("blob", Secrets.encrypt(contents(config), cloud.getString("key"))));
        cloud.put("dirty", false).put("at", System.currentTimeMillis()).put("url", state.getString("url"));
        return state;
    }

    /** Actualiza la copia si toca. Si el servidor no responde, se intentará al volver a entrar. */
    private JSONObject sync(boolean now) throws Exception {
        JSONObject config = config();
        JSONObject cloud = config.optJSONObject("cloud");
        if (cloud == null) return new JSONObject().put("synced", false);
        boolean old = System.currentTimeMillis() - cloud.optLong("at") > 12 * 3600000L;
        if (!now && !old && !cloud.optBoolean("dirty")) return new JSONObject().put("synced", true);
        try {
            if (current != cloud.getInt("server")) {
                if (!now) return new JSONObject().put("synced", false);
                connect(find(config, cloud.getInt("server")));
            }
            push(config);
        } catch (Ssh.Failure e) {
            store.save(config.put("cloud", cloud.put("dirty", true)).toString());
            return new JSONObject().put("synced", false).put("error", e.getMessage());
        }
        store.save(config.toString());
        return new JSONObject().put("synced", true);
    }

    private Object cloudOff(int server) throws Exception {
        need(server);
        Object state = panel("cloudoff", new JSONObject());
        JSONObject config = config();
        config.remove("cloud");
        store.save(config.toString());
        return state;
    }

    /** En un teléfono nuevo: trae el perfil con el enlace, el usuario y la contraseña. */
    private JSONObject cloudOpen(JSONObject args) throws Exception {
        if (config().has("profile")) throw new Ssh.Failure("locked", "Ya hay un perfil en este teléfono");
        String url = args.getString("url").trim();
        String password = args.getString("password");
        JSONObject ask = new JSONObject().put("user", args.getString("user").trim());
        String salt = Cloud.post(url, "salt", ask).getString("salt");
        JSONObject found = Cloud.post(url, "profile", ask.put("token", Cloud.token(password, salt)));
        String key = Secrets.decrypt(found.getString("byPassword"), password);
        return load(new JSONObject(Secrets.decrypt(found.getString("blob"), key)), password);
    }

    private JSONObject recover(JSONObject args) throws Exception {
        JSONObject config = config();
        String url = args.getString("url").trim();
        String user = args.getString("user").trim();
        if (config.has("profile")) {
            // Con un perfil en el teléfono solo vale su propia nube, no la que escriba cualquiera.
            JSONObject cloud = config.optJSONObject("cloud");
            url = cloud == null ? "" : cloud.optString("url");
            user = config.getJSONObject("profile").getString("name");
            if (url.isEmpty()) throw new Ssh.Failure("form", "Este perfil no tiene la nube activada");
        }
        return Cloud.post(url, "recover", new JSONObject().put("user", user));
    }

    /** Código del correo y código de papel: hacen falta los dos. */
    private JSONObject recovered(JSONObject args) throws Exception {
        JSONObject config = config();
        boolean here = config.has("profile");
        strong(args.getString("password"));
        String paper = Cloud.clean(args.getString("paper"));
        if (paper.length() != 20) throw new Ssh.Failure("form", "El código de papel tiene 20 letras y números");
        String url = here ? config.getJSONObject("cloud").getString("url") : args.getString("url").trim();
        JSONObject found = pending != null ? pending
                : Cloud.post(url, "recovered", new JSONObject().put("code", args.getString("code")));
        pending = found; // el del correo sirve una vez; si falla el de papel no hay que pedir otro
        String key;
        try {
            key = Secrets.decrypt(found.getString("byCode"), paper);
        } catch (Ssh.Failure e) {
            throw new Ssh.Failure("password", "El código de papel no es correcto");
        }
        pending = null;
        String password = args.getString("password");
        if (!here) return load(new JSONObject(Secrets.decrypt(found.getString("blob"), key)), password);
        JSONObject cloud = config.getJSONObject("cloud");
        if (!key.equals(cloud.getString("key"))) throw new Ssh.Failure("password", "Esa nube no es de este perfil");
        config.put("profile", profile(config.getJSONObject("profile").getString("name"), password));
        config.remove("fails");
        config.remove("until");
        Cloud.seal(cloud, password);
        store.save(config.toString());
        unlocked = true;
        sync(true);
        return session();
    }

    private JSONObject pending;

    private Object wipe() throws Exception {
        close();
        store.save(null);
        if (home != null) home.clear();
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
                    .put("host", s.getString("host")).put("port", s.getInt("port"))
                    .put("key", s.has("identity")).put("only", s.optBoolean("only")));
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
        if (config.has("cloud") && config.getJSONObject("cloud").getInt("server") == id) config.remove("cloud");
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

    /** Entra desde ahora con una llave que solo tiene este teléfono (y sus copias cifradas). */
    private Object useKey(int id) throws Exception {
        need(id);
        String[] pair = Ssh.newKey();
        panel("key", new JSONObject().put("key", pair[1]));
        JSONObject config = config();
        JSONObject server = find(config, id).put("identity", pair[0]);
        proof(server);
        store.save(config.toString());
        connect(server);
        return JSONObject.NULL;
    }

    /** Comprueba que la llave abre por sí sola, sin la contraseña. */
    private static void proof(JSONObject server) throws Exception {
        Ssh probe = new Ssh(server.getString("host"), server.getInt("port"), "-",
                server.optString("key", null), server.getString("identity"));
        try {
            probe.connect();
        } catch (Ssh.Failure e) {
            throw new Ssh.Failure(e.code, "La llave no funcionó; todo quedó como estaba. " + e.getMessage());
        } finally {
            probe.close();
        }
    }

    private Object onlyKey(int id, boolean on) throws Exception {
        need(id);
        JSONObject config = config();
        JSONObject server = find(config, id);
        if (!server.has("identity")) throw new Ssh.Failure("form", "Primero activa la entrada con llave");
        panel("onlykey", new JSONObject().put("on", on));
        try {
            if (on) proof(server);
        } catch (Ssh.Failure e) {
            panel("onlykey", new JSONObject().put("on", false)); // la conexión actual sigue abierta
            throw e;
        }
        server.put("only", on);
        store.save(config.toString());
        return JSONObject.NULL;
    }

    synchronized void close() {
        if (ssh != null) ssh.close();
        ssh = null;
        current = 0;
    }

    private JSONObject connect(JSONObject server) throws Exception {
        close();
        ssh = new Ssh(server.getString("host"), server.getInt("port"),
                server.getString("password"), server.optString("key", null),
                server.optString("identity", null));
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
                data.toString().getBytes(StandardCharsets.UTF_8), command.equals("wait") ? 300 : 90);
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
