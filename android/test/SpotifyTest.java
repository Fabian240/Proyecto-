package com.chomelo.panel;

import com.sun.net.httpserver.HttpServer;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.json.JSONObject;

/** Pruebas de Spotify contra un servidor de mentira: java -ea com.chomelo.panel.SpotifyTest */
public class SpotifyTest {
    static final List<String> asked = new ArrayList<>();
    static volatile String challenge = "";
    static volatile String mode = "";
    static volatile int renewed;
    static int bad;

    static void check(boolean ok, String name) {
        if (!ok) bad++;
        System.out.println((ok ? "OK    " : "FALLO ") + name);
    }

    static String fails(Spotify s, String op, String arg) {
        try {
            s.run(op, arg);
            return "";
        } catch (Ssh.Failure e) {
            return e.code + ": " + e.getMessage();
        } catch (Exception e) {
            return "otro " + e;
        }
    }

    static String last() {
        synchronized (asked) { return asked.get(asked.size() - 1); }
    }

    static int visit(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        return c.getResponseCode();
    }

    static String tune(int n) {
        return "{'name':'T" + n + "','uri':'spotify:track:ccccccccccc" + n + "','duration_ms':180000,'artists':[{'name':'Ana'}]}";
    }

    static String part(String url, String name) {
        String rest = url.substring(url.indexOf(name + "=") + name.length() + 1);
        return rest.contains("&") ? rest.substring(0, rest.indexOf('&')) : rest;
    }

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/", x -> {
            String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String path = x.getRequestURI().toString();
            String key = String.valueOf(x.getRequestHeaders().getFirst("Authorization"));
            synchronized (asked) { asked.add(x.getRequestMethod() + " " + path + " " + body); }
            int code = 200;
            String out = "";
            if (path.equals("/api/token")) {
                if (body.contains("authorization_code")) {
                    try {
                        String made = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256")
                                .digest(part(body, "code_verifier").getBytes(StandardCharsets.US_ASCII)));
                        code = made.equals(challenge) && part(body, "code").equals("bueno") ? 200 : 400;
                    } catch (Exception e) { code = 500; }
                    out = code == 200 ? "{'access_token':'uno','refresh_token':'r1','expires_in':3600}" : "{'error':'invalid_grant'}";
                } else if (mode.equals("vencido")) {
                    code = 400; out = "{'error':'invalid_grant'}";
                } else {
                    renewed++; out = "{'access_token':'dos','expires_in':3600}";
                }
            } else if (path.equals("/cover.jpg")) out = "foto";
            else if (mode.equals("viejo") && key.equals("Bearer uno")) { code = 401; out = "{'error':{'status':401}}"; }
            else if (mode.equals("cuota")) { code = 429; out = "{'error':{'status':429,'reason':'QUOTA_EXCEEDED'}}"; }
            else if (mode.equals("sin permiso")) { code = 403; out = "{'error':{'message':'the user may not be registered'}}"; }
            else if (path.startsWith("/v1/me/player/play") && mode.equals("dormido") && !path.contains("device_id")) { code = 404; out = "{'error':{'reason':'NO_ACTIVE_DEVICE'}}"; }
            else if (path.startsWith("/v1/me/player?")) {
                if (mode.equals("nada")) code = 204;
                else out = "{'is_playing':true,'progress_ms':170000,'shuffle_state':true,'repeat_state':'track','device':{'name':'PS4','type':'GameConsole','volume_percent':40,'supports_volume':" + !mode.equals("mudo") + "},'item':{'name':'Tema <b>','duration_ms':175000,'artists':[{'name':'Ana'},{'name':'Luis'}],"
                        + "'external_urls':{'spotify':'https://open.spotify.com/track/x'},'album':{'images':[{'url':'" + base + "/grande.jpg','width':640},{'url':'" + base + "/cover.jpg','width':300},{'url':'" + base + "/mini.jpg','width':64}]}}}";
            } else if (path.endsWith("/devices") && mode.equals("sin consola")) out = "{'devices':[{'id':'cel 1','name':'Pova','type':'Smartphone','is_active':false}]}";
            else if (path.contains("/me/library/contains")) out = path.contains("aaaaaaaaaaaa") ? "[true]" : "[false]";
            else if (path.contains("/playlists/ajena")) { code = 403; out = "{'error':{'message':'Forbidden'}}"; }
            else if (path.contains("/me/tracks?")) out = "{'items':[{'track':" + tune(1) + "}]}";
            else if (path.contains("/items?") && x.getRequestMethod().equals("GET")) {
                StringBuilder all = new StringBuilder("{'items':[");
                int n = path.contains("offset=0") ? 50 : 1;
                for (int i = 0; i < n; i++) all.append(i == 0 ? "" : ",").append("{'item':").append(tune(i)).append("}");
                out = all.append("]}").toString();
            } else if (path.endsWith("/devices")) out = "{'devices':[{'id':'t v','name':'PS4','type':'GameConsole','is_active':true},{'id':'cel 1','name':'Pova','type':'Smartphone','is_active':false},{'id':null,'name':'x','type':'TV'}]}";
            else if (path.endsWith("/me/player/queue")) out = "{'queue':[{'name':'Una','uri':'spotify:track:aaaaaaaaaaaa','artists':[{'name':'Ana'}],'album':{'images':[]}},{'name':'Una','uri':'spotify:track:aaaaaaaaaaaa'},{'name':'Dos','uri':'spotify:track:bbbbbbbbbbbb'}]}";
            else if (path.startsWith("/v1/search")) out = "{'artists':{'items':[{'name':'Ana','uri':'spotify:artist:aaaaaaaaaaaa','images':[]}]},'tracks':{'items':[null,{'name':'Dos','uri':'spotify:track:bbbbbbbbbbbb'}]}}";
            else if (x.getRequestMethod().equals("POST") && path.endsWith("/me/playlists")) out = "{'id':'nueva1','external_urls':{'spotify':'https://open.spotify.com/playlist/nueva1'}}";
            else if (path.contains("/me/playlists")) out = "{'items':[{'name':'Para jugar','uri':'spotify:playlist:0123456789abcdef','images':[{'url':'" + base + "/cover.jpg','width':300}],'items':{'total':51}},null]}";
            else code = 204;
            byte[] bytes = (out.startsWith("{") || out.startsWith("[") ? out.replace('\'', '"') : out).getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(code, code == 204 ? -1 : bytes.length);
            if (code != 204) x.getResponseBody().write(bytes);
            x.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        Spotify.accounts = base;
        Spotify.api = base + "/v1";
        Spotify.covers = base + "/cover.jpg";
        Spotify.port = 18765;
        String[] disk = {null};
        Local.Safe safe = new Local.Safe() {
            public String load() { return disk[0]; }
            public void save(String text) { disk[0] = text; }
        };
        String id = "0123456789abcdef0123456789abcdef";
        Spotify s = new Spotify(safe, "");
        check(s.client().isEmpty() && fails(s, "client", "corto").startsWith("form"), "sin ID, lo pide y lo revisa");
        s.run("client", id);
        check(new Spotify(safe, "otro").client().equals(id), "recuerda el ID pegado");

        String[] how = {null};
        String url = s.begin();
        challenge = part(url, "code_challenge");
        check(url.contains("code_challenge_method=S256") && url.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A18765%2Fcallback") && !url.contains("secret"), "dirección de entrada");
        Thread waiting = new Thread(() -> { try { s.await(); how[0] = "bien"; } catch (Exception e) { how[0] = e.getMessage(); } });
        waiting.start();
        Socket mute = new Socket("127.0.0.1", 18765); // Chrome abre conexiones de más
        String local = "http://127.0.0.1:18765";
        check(visit(local + "/favicon.ico") == 404, "ignora lo que no es la respuesta");
        check(visit(local + "/callback?code=bueno&state=falso") == 400 && how[0] == null && !s.linked(), "no acepta la respuesta de otro");
        check(visit(local + "/callback?code=bueno&state=" + part(url, "state")) == 200, "vuelve del navegador");
        waiting.join(5000);
        mute.close();
        check("bien".equals(how[0]) && s.linked() && new Spotify(safe, "").linked(), "conectado y guardado");
        boolean closed = false;
        try { new Socket("127.0.0.1", 18765).close(); } catch (java.io.IOException e) { closed = true; }
        check(closed, "cierra la puerta al terminar");

        check(s.stale(), "falta preguntar qué suena");
        s.look();
        check(s.song().getString("title").equals("Tema <b>") && s.song().getString("artist").equals("Ana, Luis") && s.song().getString("device").equals("PS4") && s.song().getBoolean("playing"), "canción, artistas y aparato");
        check(new String(Base64.getDecoder().decode(s.song().getString("art"))).equals("foto"), "carátula mediana");
        check(!s.stale(), "no pregunta de más");
        s.look();
        long arts = asked.stream().filter(a -> a.contains("/cover.jpg")).count();
        check(arts == 1, "la carátula se baja una vez");
        s.order("pause");
        check(asked.get(asked.size() - 1).startsWith("PUT /v1/me/player/pause") && !s.song().getBoolean("playing"), "pausar");
        s.order("next");
        check(asked.get(asked.size() - 1).startsWith("POST /v1/me/player/next"), "siguiente");
        check(s.playlists().length() == 1 && s.devices().length() == 2, "playlists y aparatos");
        s.start("https://open.spotify.com/intl-es/playlist/0123456789abcdef?si=1");
        check(asked.get(asked.size() - 1).contains("spotify:playlist:0123456789abcdef"), "pone una playlist");
        check(fails(s, "start", "https://malo.com/playlist/0123456789abcdef").startsWith("form"), "enlace que no es de Spotify");
        check(s.queue().length() == 2 && s.queue().getJSONObject(0).getString("artist").equals("Ana"), "lo que sigue, sin repetir");
        JSONObject found = s.search("ana");
        check(found.getJSONArray("artists").length() == 1 && found.getJSONArray("tracks").getJSONObject(0).getString("title").equals("Dos"), "buscar");
        s.run("later", "spotify:track:bbbbbbbbbbbb");
        check(asked.get(asked.size() - 1).startsWith("POST /v1/me/player/queue?uri=spotify"), "a la cola");
        s.start("spotify:track:bbbbbbbbbbbb");
        check(asked.get(asked.size() - 1).contains("uris"), "pone una canción");
        String wish = "{\"name\":\"Uncharted 4\",\"uris\":[\"spotify:track:aaaaaaaaaaaa\",\"malo\"]}";
        boolean allowed = s.saves();
        disk[0] = new JSONObject(disk[0]).put("scope", "user-read-playback-state").toString();
        check(allowed ? fails(new Spotify(safe, ""), "keep", wish).startsWith("scope") : fails(s, "keep", wish).startsWith("scope"), "sin el permiso nuevo pide conectar otra vez");
        disk[0] = new JSONObject(disk[0]).put("scope", "playlist-modify-private user-read-playback-state").toString();
        check(new Spotify(safe, "").run("keep", wish).equals("https://open.spotify.com/playlist/nueva1") && asked.get(asked.size() - 1).startsWith("POST /v1/playlists/nueva1/items")
                && !asked.get(asked.size() - 1).contains("malo"), "guarda la banda sonora como playlist");
        mode = "dormido";
        s.start(null);
        check(asked.get(asked.size() - 1).startsWith("PUT /v1/me/player/play?device_id=cel+1"), "sin aparato activo usa este teléfono");
        s.move("t v");
        check(asked.stream().anyMatch(a -> a.contains("\"device_ids\":[\"t v\"]")), "pasa la música de aparato");
        s.start(null);
        check(last().startsWith("PUT /v1/me/player/play?device_id=t+v"), "sin nada sonando vuelve al último aparato escogido");
        check(new Spotify(safe, "").linked() && disk[0].contains("\"r1\""), "recordar el aparato no toca la llave");
        s.run("play", "{\"console\":true,\"uris\":[\"spotify:track:aaaaaaaaaaaa\",\"malo\",\"spotify:track:bbbbbbbbbbbb\"]}");
        check(last().startsWith("PUT /v1/me/player/play?device_id=t+v") && last().contains("aaaaaaaaaaaa") && last().contains("bbbbbbbbbbbb") && !last().contains("malo"), "una lista en la PS4");
        s.run("play", "{\"console\":true,\"uri\":\"spotify:playlist:0123456789abcdef\"}");
        check(last().contains("device_id=t+v") && last().contains("context_uri"), "una playlist en la PS4");
        s.run("console", "");
        check(asked.stream().filter(a -> a.contains("device_ids")).count() == 2, "pasa la música a la PS4");
        mode = "sin consola";
        check(fails(s, "play", "{\"console\":true}").startsWith("console") && fails(s, "console", "").contains("Abre Spotify"), "sin la PS4 abierta lo dice");
        mode = "";
        s.look();
        check(s.song().getBoolean("loud") && s.song().getInt("volume") == 40 && s.song().getBoolean("shuffle") && s.song().getString("repeat").equals("track") && s.song().getString("deviceType").equals("GameConsole"), "volumen y modos del aparato");
        s.run("volume", "130");
        check(last().startsWith("PUT /v1/me/player/volume?volume_percent=100") && s.song().getInt("volume") == 100, "volumen, sin pasarse");
        check(fails(s, "volume", "x").startsWith("form"), "volumen que no es número");
        s.run("seek", "-5");
        check(last().startsWith("PUT /v1/me/player/seek?position_ms=0") && s.song().getLong("progress") == 0, "adelantar");
        s.run("shuffle", "on");
        check(last().startsWith("PUT /v1/me/player/shuffle?state=true"), "aleatorio");
        s.run("repeat", "off");
        check(last().startsWith("PUT /v1/me/player/repeat?state=off") && fails(s, "repeat", "x").startsWith("form"), "repetir");
        check(fails(s, "like", "spotify:track:aaaaaaaaaaaa").startsWith("scope") && fails(s, "tracks", "likes").startsWith("scope"), "sin el permiso nuevo no toca los Me gusta");
        check(((org.json.JSONArray) s.run("tracks", "spotify:playlist:0123456789abcdef")).length() == 51, "canciones de una playlist, en varias páginas");
        check(fails(s, "tracks", "spotify:playlist:ajena0123456789").contains("hiciste tú"), "playlist que Spotify no deja leer");
        check(s.playlists().getJSONObject(0).getString("cover").endsWith("cover.jpg") && s.playlists().getJSONObject(0).getInt("count") == 51, "playlists con carátula");
        disk[0] = new JSONObject(disk[0]).put("scope", "user-library-modify user-library-read").toString();
        Spotify fan = new Spotify(safe, "");
        check(fan.likes() && fan.run("liked", "spotify:track:aaaaaaaaaaaa").equals(true) && fan.run("liked", "spotify:track:bbbbbbbbbbbb").equals(false), "sabe si te gusta");
        fan.run("like", "spotify:track:aaaaaaaaaaaa");
        check(last().startsWith("PUT /v1/me/library?uris=spotify%3Atrack%3Aaaaaaaaaaaaa"), "me gusta");
        fan.run("unlike", "spotify:track:aaaaaaaaaaaa");
        check(last().startsWith("DELETE /v1/me/library?uris="), "ya no me gusta");
        check(((org.json.JSONArray) fan.run("tracks", "likes")).getJSONObject(0).getLong("length") == 180000, "tus Me gusta");
        mode = "mudo";
        s.look();
        check(!s.song().getBoolean("loud"), "aparato que no deja cambiar el volumen");
        mode = "";
        mode = "nada";
        s.look();
        check(!s.song().has("title"), "nada sonando");
        mode = "viejo";
        s.look();
        check(renewed == 1 && s.song().has("title") && disk[0].contains("\"r1\""), "renueva el permiso y conserva la llave");
        mode = "sin permiso";
        check(fails(s, "lists", "").contains("Gestión de usuarios"), "explica si falta autorizar la cuenta");
        mode = "cuota";
        check(fails(s, "lists", "").startsWith("wait"), "límite de consultas");
        int before = asked.size();
        check(fails(s, "lists", "").startsWith("wait") && asked.size() == before && !s.stale() && !s.problem().isEmpty(), "y deja de preguntar");
        mode = "vencido";
        disk[0] = new JSONObject(disk[0]).put("until", 1).toString();
        Spotify later = new Spotify(safe, "");
        check(fails(later, "lists", "").startsWith("expired") && !later.linked() && later.expired() && later.client().equals(id), "a los seis meses pide conectar otra vez");
        later.forget();
        check(!later.expired() && later.client().equals(id) && !disk[0].contains("r1"), "desconectar borra el permiso");

        url = later.begin();
        Thread no = new Thread(() -> { try { later.await(); how[0] = "bien"; } catch (Exception e) { how[0] = e.getMessage(); } });
        no.start();
        visit(local + "/callback?error=access_denied&state=" + part(url, "state"));
        no.join(5000);
        check(how[0].contains("No diste el permiso"), "decir que no");
        later.begin();
        Thread again = new Thread(() -> { try { later.await(); how[0] = "bien"; } catch (Ssh.Failure e) { how[0] = e.code; } catch (Exception e) { how[0] = "" + e; } });
        again.start();
        Thread.sleep(200);
        later.begin();
        again.join(3000);
        check("cancel".equals(how[0]), "empezar otra vez cancela la anterior");
        later.cancel();
        System.exit(bad == 0 ? 0 : 1);
    }
}
