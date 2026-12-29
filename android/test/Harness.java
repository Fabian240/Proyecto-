package com.chomelo.panel;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.JSONObject;

/** Sirve la misma Api que usa la app, para probar la pantalla en un navegador de escritorio. */
public class Harness {
    public static void main(String[] a) throws Exception {
        Path dir = Paths.get(a[0]);
        String[] saved = {a.length > 2 ? a[2] : null};
        Api api = new Api(new Api.Store() {
            public String load() { return saved[0]; }
            public void save(String text) { saved[0] = text; }
        }, Files.readAllBytes(dir.resolve("server.tar.gz")),
                Files.readString(dir.resolve("server.version")).trim());
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", Integer.parseInt(a[1])), 0);
        http.createContext("/", x -> {
            JSONObject q = new JSONObject(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] r;
            try {
                if (q.getString("op").equals("finger")) api.fingerprint(q.getString("args").equals("true"));
                if (q.getString("op").equals("nofinger")) api.forgetFingerprint();
                if (q.getString("op").endsWith("finger")) q.put("op", "session").put("args", "{}");
                r = (q.getString("op").equals("ps4")
                        ? new JSONObject().put("ok", true).put("data", Console.find(q.getString("args"), 9987, 400)).toString()
                        : api.call(q.getString("op"), q.getString("args"))).getBytes(StandardCharsets.UTF_8);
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
}
