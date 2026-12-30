package com.chomelo.panel;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.ZoneId;
import javax.net.ssl.*;
import org.json.JSONObject;

/**
 * Sirve la misma Api que usa la app, para probar la pantalla en un navegador de escritorio:
 * Harness CARPETA PUERTO [perfil.json] [casa.json]. Las consolas de mentira escuchan 9000
 * puertos más arriba que las de verdad.
 */
public class Harness {
    public static void main(String[] a) throws Exception {
        Path dir = Paths.get(a[0]);
        String[] saved = {a.length > 2 && !a[2].isEmpty() ? a[2] : null};
        String[] house = {a.length > 3 ? Files.readString(Paths.get(a[3])) : null};
        Console.shift = 9000;
        Local.speedUrl = System.getProperty("speed", "http://127.0.0.1:1/");
        trustEveryone(); // el servidor de práctica no puede tener un certificado de verdad
        Home home = new Home(new Home.Store() {
            public String load() { return house[0]; }
            public void save(String text) { house[0] = text; }
        }, ZoneId.of("America/Bogota"));
        Local local = new Local(home, new Local.Network() {
            public boolean wifi() { return !Files.exists(dir.resolve("nowifi")); }
            public String gateway() { try { String o = own(); return o.substring(0, o.lastIndexOf('.')) + ".1"; } catch (Exception e) { return ""; } }
            public String own() { try { return Lan.own(); } catch (Exception e) { return null; } }
        }, new Local.Safe() {
            private String text;
            public String load() { return text; }
            public void save(String t) { text = t; }
        });
        Tv.pairPort = 16467;
        Tv.remotePort = 16466;
        Weather.places = System.getProperty("places", "http://127.0.0.1:1/");
        Weather.forecast = System.getProperty("forecast", "http://127.0.0.1:1/");
        Api api = new Api(new Api.Store() {
            public String load() { return saved[0]; }
            public void save(String text) { saved[0] = text; }
        }, Files.readAllBytes(dir.resolve("server.tar.gz")),
                Files.readString(dir.resolve("server.version")).trim()).with(home, local);
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", Integer.parseInt(a[1])), 0);
        http.createContext("/", x -> {
            JSONObject q = new JSONObject(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] r;
            try {
                if (q.getString("op").equals("finger")) api.fingerprint(q.getString("args").equals("true"));
                if (q.getString("op").equals("nofinger")) api.forgetFingerprint();
                if (q.getString("op").endsWith("finger")) q.put("op", "session").put("args", "{}");
                r = api.call(q.getString("op"), q.getString("args")).getBytes(StandardCharsets.UTF_8);
            } catch (Exception e) {
                throw new java.io.IOException(e);
            }
            x.sendResponseHeaders(200, r.length);
            x.getResponseBody().write(r);
            x.close();
        });
        http.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(6));
        http.start();
    }

    private static void trustEveryone() throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[]{new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String t) { }
            public void checkServerTrusted(X509Certificate[] c, String t) { }
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        }}, new SecureRandom());
        HttpsURLConnection.setDefaultSSLSocketFactory(context.getSocketFactory());
        HttpsURLConnection.setDefaultHostnameVerifier((h, s) -> true);
    }
}
