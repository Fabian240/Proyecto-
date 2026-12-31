package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * La cuenta de Spotify de la persona, con la API oficial. Entra por el navegador (PKCE), así que
 * Vigía nunca ve la contraseña ni necesita el secreto. El permiso se guarda cifrado en el teléfono.
 */
final class Spotify {
    static String accounts = "https://accounts.spotify.com";
    static String api = "https://api.spotify.com/v1";
    static String covers = "https://[a-z0-9.-]+\\.(scdn\\.co|spotifycdn\\.com)/.+";
    static int port = 8765;
    private static final String SCOPE =
            "user-read-playback-state user-modify-playback-state playlist-read-private"
            + " user-read-currently-playing playlist-modify-private user-library-read user-library-modify";
    private static final int PATIENCE = 5 * 60; // segundos para entrar en el navegador

    private final Local.Safe safe;
    private final String client;
    private final Object tokens = new Object();
    private String memory;
    private ServerSocket door;
    private String verifier;
    private String state;
    private volatile long quietUntil; // Spotify pidió esperar
    private volatile String reason = "";
    private volatile long due;
    private volatile long near; // hasta cuándo está abierta la pantalla de la música
    /** Recibe cada canción que se ve sonando y los segundos que lleva. */
    volatile java.util.function.BiConsumer<JSONObject, Long> heard = (song, progress) -> { };
    private volatile JSONObject song = new JSONObject();
    private String artOf = "";
    private String art = "";

    Spotify(Local.Safe safe, String client) {
        this.safe = safe;
        this.client = client.trim();
    }

    // ---------- Permiso ----------

    /** Una copia de lo guardado. Se descifra una sola vez: la pantalla pregunta a cada rato. */
    private JSONObject saved() {
        synchronized (tokens) {
            try {
                if (memory == null) memory = String.valueOf(safe.load());
                return memory.equals("null") ? new JSONObject() : new JSONObject(memory);
            } catch (JSONException e) {
                return new JSONObject();
            }
        }
    }

    private void write(JSONObject all) throws Exception {
        synchronized (tokens) {
            safe.save(all == null ? null : all.toString());
            memory = String.valueOf(all);
        }
    }

    String client() {
        String own = saved().optString("client");
        return own.isEmpty() ? client : own;
    }

    void client(String id) throws Exception {
        if (!id.matches("[0-9a-f]{32}")) {
            throw new Ssh.Failure("form", "El ID de cliente tiene 32 letras y números");
        }
        write(new JSONObject().put("client", id));
    }

    boolean linked() {
        return saved().has("refresh");
    }

    /** Las cuentas conectadas antes de la 1.5 no dieron permiso para crear playlists. */
    boolean saves() {
        return saved().optString("scope").contains("playlist-modify-private");
    }

    /** Lo mismo con el corazón, desde la 1.5.2. */
    boolean likes() {
        return saved().optString("scope").contains("user-library-modify");
    }

    /** El permiso dura seis meses y Spotify no deja alargarlo. */
    boolean expired() {
        return saved().optBoolean("expired");
    }

    void forget() throws Exception {
        synchronized (tokens) {
            String own = saved().optString("client");
            write(own.isEmpty() ? null : new JSONObject().put("client", own));
            clear();
        }
    }

    private void clear() {
        song = new JSONObject();
        due = 0;
        quietUntil = 0;
        reason = "";
    }

    private String back() {
        return "http://127.0.0.1:" + port + "/callback";
    }

    /** Prepara la entrada y devuelve la dirección para el navegador. Luego hay que llamar a await. */
    synchronized String begin() throws Exception {
        if (client().isEmpty()) throw new Ssh.Failure("form", "Falta el ID de cliente");
        cancel();
        ServerSocket opened = null;
        for (int tries = 0; opened == null; tries++) {
            ServerSocket fresh = new ServerSocket();
            try {
                fresh.setReuseAddress(true);
                fresh.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), port), 5);
                opened = fresh;
            } catch (IOException e) {
                fresh.close();
                // La puerta del intento anterior puede tardar un momento en soltarse.
                if (tries == 20) throw new Ssh.Failure("network", "Otra app está usando la puerta " + port + ". Reinicia el teléfono y prueba otra vez.");
                Thread.sleep(100);
            }
        }
        door = opened;
        verifier = random();
        state = random();
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        return accounts + "/authorize?response_type=code&code_challenge_method=S256&client_id=" + client()
                + "&code_challenge=" + challenge + "&state=" + state + "&scope=" + encode(SCOPE)
                + "&redirect_uri=" + encode(back());
    }

    synchronized void cancel() {
        try {
            if (door != null) door.close();
        } catch (IOException ignored) {
            // ya estaba cerrada
        }
        door = null;
    }

    /** Espera a que el navegador vuelva. Solo escucha dentro del teléfono y solo acepta su propia respuesta. */
    void await() throws Exception {
        ServerSocket opened;
        String secret;
        String expected;
        synchronized (this) {
            opened = door;
            secret = verifier;
            expected = state;
        }
        if (opened == null) throw new Ssh.Failure("cancel", "");
        long end = System.nanoTime() + PATIENCE * 1_000_000_000L;
        try {
            while (true) {
                long left = (end - System.nanoTime()) / 1_000_000;
                if (left <= 0) throw new Ssh.Failure("spotify", "Se acabó el tiempo para entrar. Prueba otra vez.");
                opened.setSoTimeout((int) left);
                try (Socket s = opened.accept()) {
                    s.setSoTimeout(3000);
                    String line = new BufferedReader(new InputStreamReader(s.getInputStream(),
                            StandardCharsets.US_ASCII), 8192).readLine();
                    if (line == null || !line.startsWith("GET /callback?")) {
                        page(s, "404 Not Found", "Nada por aquí");
                        continue;
                    }
                    String query = line.substring(14, Math.max(14, line.lastIndexOf(' ')));
                    if (!expected.equals(value(query, "state"))) {
                        page(s, "400 Bad Request", "Esta respuesta no es de Vigía");
                        continue;
                    }
                    String code = value(query, "code");
                    if (code.isEmpty()) {
                        page(s, "200 OK", "No se conectó. Vuelve a Vigía.");
                        throw new Ssh.Failure("spotify", "No diste el permiso en Spotify");
                    }
                    try {
                        keep(token("grant_type=authorization_code&code=" + encode(code) + "&redirect_uri="
                                + encode(back()) + "&code_verifier=" + secret), true);
                    } catch (Ssh.Failure e) {
                        page(s, "200 OK", "No se conectó. Vuelve a Vigía.");
                        throw e;
                    }
                    page(s, "200 OK", "¡Listo! Ya puedes volver a Vigía.");
                    clear();
                    return;
                } catch (SocketTimeoutException ignored) {
                    // una conexión muda del navegador, o se acabó el tiempo
                } catch (IOException e) {
                    if (opened.isClosed()) throw new Ssh.Failure("cancel", "");
                }
            }
        } finally {
            synchronized (this) {
                if (door == opened) cancel();
            }
        }
    }

    private static void page(Socket s, String status, String text) throws IOException {
        byte[] body = ("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                + "<title>Vigía</title><body style='background:#0c0d0f;color:#f3f4f6;font:600 24px sans-serif;"
                + "padding:30vh 28px;text-align:center'>" + text).getBytes(StandardCharsets.UTF_8);
        s.getOutputStream().write(("HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        s.getOutputStream().write(body);
        s.getOutputStream().flush();
    }

    private static String value(String query, String name) throws IOException {
        for (String part : query.split("&")) {
            if (part.startsWith(name + "=")) return URLDecoder.decode(part.substring(name.length() + 1), "UTF-8");
        }
        return "";
    }

    private static String random() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String encode(String text) throws IOException {
        return URLEncoder.encode(text, "UTF-8");
    }

    private JSONObject token(String form) throws Exception {
        Answer a = http("POST", accounts + "/api/token", form + "&client_id=" + client(),
                "application/x-www-form-urlencoded", null);
        if (a.code == 200) return a.json();
        String error = a.json().optString("error");
        if (error.equals("invalid_grant")) throw new Ssh.Failure("expired", "Spotify pide que conectes la cuenta otra vez");
        if (error.equals("invalid_client")) throw new Ssh.Failure("spotify", "Spotify no reconoce el ID de cliente");
        throw new Ssh.Failure("spotify", "Spotify no aceptó la conexión (" + a.code + ")");
    }

    private void keep(JSONObject t, boolean first) throws Exception {
        synchronized (tokens) {
            JSONObject all = saved().put("access", t.getString("access_token"))
                    .put("until", Local.now() + t.optInt("expires_in", 3600) - 60);
            if (!t.optString("refresh_token").isEmpty()) all.put("refresh", t.getString("refresh_token"));
            if (first) all.put("since", Local.now());
            if (!t.optString("scope").isEmpty()) all.put("scope", t.getString("scope"));
            all.remove("expired");
            write(all);
        }
    }

    private String access(boolean renew) throws Exception {
        synchronized (tokens) {
            JSONObject all = saved();
            if (!all.has("refresh")) throw new Ssh.Failure("spotify", "Conecta tu cuenta de Spotify");
            if (!renew && all.optLong("until") > Local.now()) return all.getString("access");
            try {
                keep(token("grant_type=refresh_token&refresh_token=" + encode(all.getString("refresh"))), false);
            } catch (Ssh.Failure e) {
                if (e.code.equals("expired")) {
                    all.remove("refresh");
                    all.remove("access");
                    write(all.put("expired", true));
                    song = new JSONObject();
                }
                throw e;
            }
            return saved().getString("access");
        }
    }

    // ---------- Peticiones ----------

    private static final class Answer {
        int code;
        byte[] body = new byte[0];
        String wait;

        JSONObject json() {
            try {
                return new JSONObject(new String(body, StandardCharsets.UTF_8));
            } catch (JSONException e) {
                return new JSONObject();
            }
        }
    }

    private static Answer http(String method, String url, String body, String type, String access) throws Exception {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(false);
            if (access != null) c.setRequestProperty("Authorization", "Bearer " + access);
            if (!method.equals("GET")) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                c.setFixedLengthStreamingMode(bytes.length);
                c.getOutputStream().write(bytes);
            }
            Answer a = new Answer();
            a.code = c.getResponseCode();
            a.wait = c.getHeaderField("Retry-After");
            try (InputStream in = a.code < 400 ? c.getInputStream() : c.getErrorStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int n; in != null && out.size() < 2 << 20 && (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                a.body = out.toByteArray();
            }
            return a;
        } catch (IOException e) {
            throw new Ssh.Failure("network", "No pude hablar con Spotify. Revisa tu internet.");
        }
    }

    private JSONObject call(String method, String path, JSONObject body) throws Exception {
        try {
            return new JSONObject(text(method, path, body));
        } catch (JSONException e) {
            return new JSONObject(); // las órdenes no responden nada
        }
    }

    private String text(String method, String path, JSONObject body) throws Exception {
        if (quietUntil > Local.now()) throw new Ssh.Failure("wait", reason);
        String text = body == null ? "" : body.toString();
        Answer a = http(method, api + path, text, "application/json", access(false));
        if (a.code == 401) a = http(method, api + path, text, "application/json", access(true));
        if (a.code < 300) return new String(a.body, StandardCharsets.UTF_8);
        JSONObject all = a.json();
        JSONObject error = all.optJSONObject("error");
        String why = (error == null ? all : error).toString();
        if (a.code == 429) {
            boolean quota = why.contains("QUOTA_EXCEEDED");
            long wait = quota ? 3600 : 30;
            if (a.wait != null && a.wait.matches("\\d{1,7}")) wait = Math.max(1, Long.parseLong(a.wait));
            reason = quota ? "Spotify llegó a su límite de consultas. Los botones siguen funcionando."
                    : "Spotify pidió esperar un momento";
            quietUntil = Local.now() + wait;
            throw new Ssh.Failure("wait", reason);
        }
        if (a.code == 404) throw new Ssh.Failure("device", "No hay ningún aparato con Spotify abierto");
        if (a.code == 403) {
            String low = why.toLowerCase(java.util.Locale.ROOT);
            throw new Ssh.Failure("spotify", low.contains("premium") ? "Spotify dice que esta cuenta no tiene Premium"
                    : low.contains("regist") ? "Agrega tu correo en «Gestión de usuarios», en la página de Spotify"
                    : "Spotify no permitió hacer eso ahora");
        }
        throw new Ssh.Failure("spotify", "Spotify respondió con un error (" + a.code + ")");
    }

    // ---------- Lo que suena ----------

    /** Lo último que se supo, sin preguntar. */
    JSONObject song() {
        return song;
    }

    boolean stale() {
        return linked() && Local.now() >= due && quietUntil <= Local.now();
    }

    String problem() {
        return quietUntil > Local.now() ? reason : "";
    }

    /** Con la música en pantalla se pregunta más seguido, para ver pronto lo que se cambia en la consola. */
    void watch() {
        long now = Local.now();
        if (near <= now) due = Math.min(due, now);
        near = now + 12;
    }

    private long next(int calm) {
        long now = Local.now();
        return now + (near > now ? 4 : calm);
    }

    /** Pregunta qué suena. Se repite cada 20 s (4 con la música en pantalla) o al acabar la canción. */
    synchronized void look() throws Exception {
        due = next(20);
        JSONObject p = call("GET", "/me/player?additional_types=track,episode", null);
        JSONObject item = p.optJSONObject("item");
        JSONObject out = new JSONObject();
        if (item != null) {
            boolean on = p.optBoolean("is_playing");
            StringBuilder who = new StringBuilder();
            JSONArray artists = item.optJSONArray("artists");
            for (int i = 0; artists != null && i < artists.length(); i++) {
                who.append(i == 0 ? "" : ", ").append(artists.getJSONObject(i).optString("name"));
            }
            JSONObject album = item.optJSONObject("album");
            JSONObject show = item.optJSONObject("show");
            JSONObject device = p.optJSONObject("device");
            JSONObject links = item.optJSONObject("external_urls");
            out.put("title", item.optString("name"))
                    .put("artist", who.length() > 0 ? who.toString() : show == null ? "" : show.optString("name"))
                    .put("uri", item.optString("uri")).put("progress", p.optLong("progress_ms"))
                    .put("length", item.optLong("duration_ms")).put("at", System.currentTimeMillis())
                    .put("cover", picture(album != null ? album.optJSONArray("images") : item.optJSONArray("images")))
                    .put("playing", on).put("device", device == null ? "" : device.optString("name"))
                    .put("url", links == null ? "" : links.optString("spotify"))
                    .put("shuffle", p.optBoolean("shuffle_state")).put("repeat", p.optString("repeat_state", "off"))
                    .put("deviceType", device == null ? "" : device.optString("type"))
                    .put("volume", device == null || device.isNull("volume_percent") ? -1 : device.optInt("volume_percent"))
                    .put("loud", device != null && !device.isNull("volume_percent") && device.optBoolean("supports_volume", true))
                    .put("art", cover(album != null ? album.optJSONArray("images") : item.optJSONArray("images")));
            long left = (item.optLong("duration_ms") - p.optLong("progress_ms")) / 1000 + 1;
            if (on && left > 0) due = Math.min(due, Local.now() + left);
            if (!on) due = next(40);
            if (on) heard.accept(out, p.optLong("progress_ms") / 1000);
        } else {
            due = next(40);
        }
        song = out;
    }

    /** La dirección de la portada más pequeña que se vea bien. */
    private static String picture(JSONArray images) {
        String best = "";
        int size = Integer.MAX_VALUE;
        for (int i = 0; images != null && i < images.length(); i++) {
            JSONObject one = images.optJSONObject(i);
            int width = one == null ? 0 : one.optInt("width", 640);
            if (one != null && (best.isEmpty() || width >= 200 && width < size)) {
                best = one.optString("url");
                size = width;
            }
        }
        return best.matches(covers) ? best : "";
    }

    private String cover(JSONArray images) {
        String best = picture(images);
        if (best.isEmpty()) return "";
        if (best.equals(artOf)) return art;
        try {
            Answer a = http("GET", best, "", "", null);
            if (a.code != 200 || a.body.length > 400_000) return "";
            art = Base64.getEncoder().encodeToString(a.body);
            artOf = best;
            return art;
        } catch (Exception e) {
            return "";
        }
    }

    /** play, pause, next o prev, en el aparato que esté sonando. */
    void order(String what) throws Exception {
        switch (what) {
            case "play": start(null); break;
            case "pause": call("PUT", "/me/player/pause", null); break;
            case "next": call("POST", "/me/player/next", null); break;
            case "prev": call("POST", "/me/player/previous", null); break;
            default: return;
        }
        if (what.equals("play") || what.equals("pause")) mark(what.equals("play"));
        due = Local.now() + 1;
    }

    /** Lo que se acaba de pedir, mientras Spotify lo confirma. */
    void mark(boolean playing) throws JSONException {
        if (song.has("title")) {
            long at = System.currentTimeMillis();
            long progress = song.optLong("progress") + (song.optBoolean("playing") ? at - song.optLong("at", at) : 0);
            song = new JSONObject(song.toString()).put("playing", playing).put("progress", progress).put("at", at);
        }
        due = Local.now() + 1;
    }

    /** Pone una playlist, o sigue con lo último. Si nada está activo, usa este teléfono. */
    void start(String playlist) throws Exception {
        String uri = playlist == null ? "" : uri(playlist);
        JSONObject body = uri.isEmpty() ? new JSONObject() : uri.contains(":track:")
                ? new JSONObject().put("uris", new JSONArray().put(uri)) : new JSONObject().put("context_uri", uri);
        try {
            call("PUT", "/me/player/play", body);
        } catch (Ssh.Failure e) {
            if (!e.code.equals("device")) throw e;
            // Nada está sonando: el último aparato que se escogió y, si no aparece, este teléfono.
            JSONArray all = devices();
            String mine = saved().optString("player");
            JSONObject best = null;
            for (int i = 0; i < all.length(); i++) {
                JSONObject d = all.getJSONObject(i);
                if (d.getString("name").equals(mine) || best == null && d.getString("type").equals("Smartphone")) best = d;
            }
            if (best == null) throw e;
            call("PUT", "/me/player/play?device_id=" + encode(best.getString("id")), body);
        }
        due = Local.now() + 1;
    }

    /** De «https://open.spotify.com/intl-es/playlist/ID» o «spotify:playlist:ID». */
    static String uri(String playlist) throws Ssh.Failure {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(?:https://open\\.spotify\\.com/(?:intl-[a-z-]+/)?|spotify:)(playlist|album|artist|track)[/:]([A-Za-z0-9]{10,40})(?:\\?.*)?")
                .matcher(playlist);
        if (!m.matches()) throw new Ssh.Failure("form", "Ese enlace no es una playlist de Spotify");
        return "spotify:" + m.group(1) + ":" + m.group(2);
    }

    JSONArray playlists() throws Exception {
        JSONArray items = call("GET", "/me/playlists?limit=50", null).optJSONArray("items");
        JSONArray out = new JSONArray();
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject p = items.optJSONObject(i);
            if (p == null) continue;
            JSONObject inside = p.optJSONObject("items") == null ? p.optJSONObject("tracks") : p.optJSONObject("items");
            out.put(new JSONObject().put("name", p.optString("name")).put("uri", p.optString("uri"))
                    .put("cover", picture(p.optJSONArray("images"))).put("count", inside == null ? 0 : inside.optInt("total")));
        }
        return out;
    }

    JSONArray devices() throws Exception {
        JSONArray items = call("GET", "/me/player/devices", null).optJSONArray("devices");
        JSONArray out = new JSONArray();
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject d = items.getJSONObject(i);
            if (d.isNull("id") || d.optBoolean("is_restricted")) continue;
            out.put(new JSONObject().put("id", d.getString("id")).put("name", d.optString("name"))
                    .put("type", d.optString("type")).put("active", d.optBoolean("is_active")));
        }
        return out;
    }

    void move(String device) throws Exception {
        call("PUT", "/me/player", new JSONObject().put("device_ids", new JSONArray().put(device)).put("play", true));
        JSONArray all = devices();
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getString("id").equals(device)) remember(all.getJSONObject(i).getString("name"));
        }
        due = Local.now() + 2;
    }

    /** El aparato escogido: ahí vuelve a sonar cuando no hay nada puesto. */
    private void remember(String name) throws Exception {
        synchronized (tokens) {
            JSONObject all = saved();
            if (!all.optString("player").equals(name)) write(all.put("player", name));
        }
    }

    /** La consola entre los aparatos de Spotify. */
    private JSONObject console() throws Exception {
        JSONArray all = devices();
        for (int i = 0; i < all.length(); i++) {
            JSONObject d = all.getJSONObject(i);
            if (d.getString("type").equals("GameConsole") || d.getString("name").matches("(?i).*(playstation|ps ?[45]|xbox).*")) return d;
        }
        throw new Ssh.Failure("console", "No veo la PS4 en Spotify. Abre Spotify en la consola y toca otra vez.");
    }

    /** Pone algo: {uri} o {uris}, y console para que sea en la consola. */
    void play(JSONObject wanted) throws Exception {
        JSONArray uris = songs(wanted.optJSONArray("uris"));
        String uri = wanted.optString("uri");
        if (!wanted.optBoolean("console") && uris.length() == 0) {
            start(uri.isEmpty() ? null : uri);
            return;
        }
        JSONObject body = new JSONObject();
        if (uris.length() > 0) body.put("uris", uris);
        else if (!uri.isEmpty() && uri(uri).contains(":track:")) body.put("uris", new JSONArray().put(uri(uri)));
        else if (!uri.isEmpty()) body.put("context_uri", uri(uri));
        String where = "";
        if (wanted.optBoolean("console")) {
            JSONObject d = console();
            where = "?device_id=" + encode(d.getString("id"));
            remember(d.getString("name"));
        }
        call("PUT", "/me/player/play" + where, body);
        due = Local.now() + 2;
    }

    private static JSONArray songs(JSONArray asked) throws JSONException {
        JSONArray uris = new JSONArray();
        for (int i = 0; asked != null && i < asked.length() && uris.length() < 100; i++) {
            if (asked.getString(i).matches("spotify:(track|episode):[A-Za-z0-9]{10,40}")) uris.put(asked.getString(i));
        }
        return uris;
    }

    /** Pasa la música a la consola sin cambiar de canción. */
    void toConsole() throws Exception {
        move(console().getString("id"));
    }

    void seek(String ms) throws Exception {
        long at = Math.max(0, number(ms));
        call("PUT", "/me/player/seek?position_ms=" + at, null);
        if (song.has("title")) song = new JSONObject(song.toString()).put("progress", at).put("at", System.currentTimeMillis());
        due = Local.now() + 2;
    }

    void volume(String percent) throws Exception {
        long to = Math.max(0, Math.min(100, number(percent)));
        call("PUT", "/me/player/volume?volume_percent=" + to, null);
        if (song.has("title")) song = new JSONObject(song.toString()).put("volume", to);
        due = Local.now() + 3;
    }

    private static long number(String text) throws Ssh.Failure {
        if (!text.matches("-?\\d{1,9}")) throw new Ssh.Failure("form", "Ese número no sirve");
        return Long.parseLong(text);
    }

    void shuffle(boolean on) throws Exception {
        call("PUT", "/me/player/shuffle?state=" + on, null);
        song = new JSONObject(song.toString()).put("shuffle", on);
        due = Local.now() + 2;
    }

    void repeat(String how) throws Exception {
        if (!how.matches("track|context|off")) throw new Ssh.Failure("form", "Orden desconocida");
        call("PUT", "/me/player/repeat?state=" + how, null);
        song = new JSONObject(song.toString()).put("repeat", how);
        due = Local.now() + 2;
    }

    private void needLikes() throws Ssh.Failure {
        if (!likes()) throw new Ssh.Failure("scope", "Conecta Spotify otra vez para usar tus Me gusta");
    }

    boolean liked(String track) throws Exception {
        needLikes();
        Object answer = new org.json.JSONTokener(text("GET", "/me/library/contains?uris=" + encode(uri(track)), null)).nextValue();
        return answer instanceof JSONArray && ((JSONArray) answer).optBoolean(0);
    }

    void like(String track, boolean on) throws Exception {
        needLikes();
        call(on ? "PUT" : "DELETE", "/me/library?uris=" + encode(uri(track)), null);
    }

    /** Las canciones de una playlist, o «likes»: [{title, artist, uri, cover, length}]. */
    JSONArray tracks(String playlist) throws Exception {
        String path;
        if (playlist.equals("likes")) {
            needLikes();
            path = "/me/tracks?limit=50&offset=";
        } else {
            String uri = uri(playlist);
            if (!uri.startsWith("spotify:playlist:")) throw new Ssh.Failure("form", "Eso no es una playlist");
            path = "/playlists/" + uri.substring(17) + "/items?limit=50&offset=";
        }
        JSONArray out = new JSONArray();
        for (int from = 0; from < 200; from += 50) {
            JSONObject page;
            try {
                page = call("GET", path + from, null);
            } catch (Ssh.Failure e) {
                if (from > 0) break; // con lo que ya llegó alcanza
                if (e.code.equals("spotify") || e.code.equals("device")) {
                    throw new Ssh.Failure("spotify", "Spotify solo deja leer las playlists que hiciste tú. Escoge otra.");
                }
                throw e;
            }
            JSONArray items = page.optJSONArray("items");
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject one = items.optJSONObject(i);
                JSONObject t = one == null ? null : one.optJSONObject("item") != null ? one.optJSONObject("item") : one.optJSONObject("track");
                if (t != null && t.optString("uri").startsWith("spotify:track:") && t.optLong("duration_ms") > 0) {
                    out.put(track(t).put("length", t.getLong("duration_ms")));
                }
            }
            if (items == null || items.length() < 50) break;
        }
        return out;
    }

    /** Lo que sigue: [{title, artist, uri, cover}]. */
    JSONArray queue() throws Exception {
        JSONArray items = call("GET", "/me/player/queue", null).optJSONArray("queue");
        JSONArray out = new JSONArray();
        String before = "";
        for (int i = 0; items != null && i < items.length() && out.length() < 8; i++) {
            JSONObject one = items.optJSONObject(i);
            // Con una sola canción en repetición, Spotify devuelve la misma muchas veces.
            if (one == null || one.optString("uri").equals(before)) continue;
            before = one.optString("uri");
            out.put(track(one));
        }
        return out;
    }

    private static JSONObject track(JSONObject item) throws JSONException {
        JSONObject album = item.optJSONObject("album");
        StringBuilder who = new StringBuilder();
        JSONArray artists = item.optJSONArray("artists");
        for (int i = 0; artists != null && i < artists.length(); i++) {
            who.append(i == 0 ? "" : ", ").append(artists.getJSONObject(i).optString("name"));
        }
        return new JSONObject().put("title", item.optString("name")).put("artist", who.toString())
                .put("uri", item.optString("uri"))
                .put("cover", picture(album != null ? album.optJSONArray("images") : item.optJSONArray("images")));
    }

    /** {artists, tracks} con ese nombre. */
    JSONObject search(String text) throws Exception {
        JSONObject found = call("GET", "/search?type=artist,track&limit=5&q=" + encode(text), null);
        JSONObject out = new JSONObject();
        for (String kind : new String[]{"artists", "tracks"}) {
            JSONObject page = found.optJSONObject(kind);
            JSONArray items = page == null ? null : page.optJSONArray("items");
            JSONArray some = new JSONArray();
            for (int i = 0; items != null && i < items.length() && i < 5; i++) {
                if (items.optJSONObject(i) != null) some.put(track(items.getJSONObject(i)));
            }
            out.put(kind, some);
        }
        return out;
    }

    /** Pone al final de la cola una canción. */
    void later(String track) throws Exception {
        call("POST", "/me/player/queue?uri=" + encode(uri(track)), null);
    }

    /** Crea una playlist privada con esas canciones: {name, uris}. Devuelve su enlace. */
    String keep(JSONObject wanted) throws Exception {
        if (!saves()) throw new Ssh.Failure("scope", "Conecta Spotify otra vez para dejar que Vigía cree playlists");
        JSONArray uris = songs(wanted.getJSONArray("uris"));
        if (uris.length() == 0) throw new Ssh.Failure("form", "No hay canciones para guardar");
        String name = wanted.getString("name");
        JSONObject made = call("POST", "/me/playlists", new JSONObject()
                .put("name", name.substring(0, Math.min(90, name.length()))).put("public", false)
                .put("description", "Hecha con Vigía"));
        call("POST", "/playlists/" + encode(made.getString("id")) + "/items", new JSONObject().put("uris", uris));
        JSONObject links = made.optJSONObject("external_urls");
        return links == null ? "" : links.optString("spotify");
    }

    /** Lo que pide la pantalla. */
    Object run(String op, String arg) throws Exception {
        switch (op) {
            case "lists": return playlists();
            case "start": start(arg); return JSONObject.NULL;
            case "queue": return queue();
            case "watch": watch(); return JSONObject.NULL;
            case "order": order(arg); return JSONObject.NULL;
            case "play": play(new JSONObject(arg)); return JSONObject.NULL;
            case "console": toConsole(); return JSONObject.NULL;
            case "seek": seek(arg); return JSONObject.NULL;
            case "volume": volume(arg); return JSONObject.NULL;
            case "shuffle": shuffle(arg.equals("on")); return JSONObject.NULL;
            case "repeat": repeat(arg); return JSONObject.NULL;
            case "liked": return liked(arg);
            case "like": like(arg, true); return JSONObject.NULL;
            case "unlike": like(arg, false); return JSONObject.NULL;
            case "tracks": return tracks(arg);
            case "search": return search(arg);
            case "later": later(arg); return JSONObject.NULL;
            case "keep": return keep(new JSONObject(arg));
            case "devices": return devices();
            case "move": move(arg); return JSONObject.NULL;
            case "client": client(arg); return JSONObject.NULL;
            case "forget": forget(); return JSONObject.NULL;
            default: throw new Ssh.Failure("form", "Orden desconocida");
        }
    }
}
