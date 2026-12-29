package com.chomelo.panel;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/** Órdenes que puede dar la pantalla. No depende de Android, para poder probarlo. */
final class Api {
    /** Dónde se guardan los datos del servidor. */
    interface Store {
        String load();
        void save(String text);
    }

    private static final String DIR = "/opt/chomelo";
    private static final byte[] NOTHING = new byte[0];

    private final Store store;
    private final byte[] bundle;
    private final String version;
    private Ssh ssh;

    /** bundle: los archivos del servidor en .tar.gz; version: su huella. */
    Api(Store store, byte[] bundle, String version) {
        this.store = store;
        this.bundle = bundle;
        this.version = version;
    }

    synchronized String call(String op, String args) {
        JSONObject answer = new JSONObject();
        try {
            try {
                answer.put("data", dispatch(op, new JSONObject(args)));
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

    private Object dispatch(String op, JSONObject args) throws Exception {
        switch (op) {
            case "saved": return saved();
            case "connect": return connect(args);
            case "forget": return forget();
            case "install": return install();
            case "progress": return progress();
            case "panel": return panel(args.getString("command"), args.getJSONObject("data"));
            default: throw new Ssh.Failure("bug", "Operación desconocida");
        }
    }

    private JSONObject config() throws JSONException {
        String text = store.load();
        return text == null ? null : new JSONObject(text);
    }

    private JSONObject saved() throws JSONException {
        JSONObject config = config();
        JSONObject view = new JSONObject();
        if (config != null) view.put("host", config.getString("host")).put("port", config.getInt("port"));
        return view;
    }

    synchronized void close() {
        if (ssh != null) ssh.close();
        ssh = null;
    }

    private Object forget() {
        close();
        store.save(null);
        return JSONObject.NULL;
    }

    /** Sin contraseña en args usa los datos guardados. */
    private JSONObject connect(JSONObject args) throws Exception {
        JSONObject config = config();
        if (args.has("password")) {
            String host = args.getString("host").trim();
            int port = args.getInt("port");
            if (!host.matches("[A-Za-z0-9.:-]{1,253}")) {
                throw new Ssh.Failure("host", "La IP no es válida. Ejemplo: 203.0.113.10");
            }
            if (port < 1 || port > 65535) throw new Ssh.Failure("host", "El puerto no es válido");
            if (args.getString("password").isEmpty()) {
                throw new Ssh.Failure("auth", "Escribe la contraseña de root");
            }
            boolean same = config != null && host.equals(config.getString("host"))
                    && port == config.getInt("port");
            String key = same ? config.optString("key", null) : null;
            config = new JSONObject().put("host", host).put("port", port)
                    .put("password", args.getString("password"));
            if (key != null) config.put("key", key);
        }
        if (config == null) throw new Ssh.Failure("none", "Todavía no hay servidor");
        if (ssh != null) ssh.close();
        ssh = new Ssh(config.getString("host"), config.getInt("port"),
                config.getString("password"), config.optString("key", null));
        ssh.connect();
        // Al reconectar no se reescribe nada: así no se deshace un "olvidar" simultáneo.
        if (args.has("password") || !config.has("key")) {
            store.save(config.put("key", ssh.hostKey()).toString());
        }
        return state();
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
