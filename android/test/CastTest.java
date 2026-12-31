package com.chomelo.panel;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import org.json.JSONObject;

/** Envío de fotos y videos contra un TV de mentira: java -ea com.chomelo.panel.CastTest */
public class CastTest {
    static int bad;
    static volatile String mode = "";
    static volatile String url = "";
    static volatile String type = "";
    static volatile String part = "";
    static volatile String whole = "";
    static volatile boolean stopped;

    static void check(boolean ok, String name) {
        if (!ok) bad++;
        System.out.println((ok ? "OK    " : "FALLO ") + name);
    }

    static String get(String address, String range) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        if (range != null) c.setRequestProperty("Range", range);
        int code = c.getResponseCode();
        if (code >= 400) return "" + code;
        try (InputStream in = c.getInputStream()) {
            return code + " " + c.getContentType() + " " + new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static byte[] piece(int id, String text) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        out.write(id << 3 | 2);
        for (int n = b.length; ; n >>>= 7) {
            out.write(n > 127 ? n & 127 | 128 : n);
            if (n <= 127) break;
        }
        out.write(b);
        return out.toByteArray();
    }

    static void say(DataOutputStream out, String json) throws Exception {
        java.io.ByteArrayOutputStream m = new java.io.ByteArrayOutputStream();
        m.write(new byte[]{8, 0});
        m.write(piece(2, "receiver-0"));
        m.write(piece(3, "*"));
        m.write(piece(4, "urn:x-cast:com.google.cast.receiver"));
        m.write(new byte[]{40, 0});
        m.write(piece(6, json.replace('\'', '"')));
        out.writeInt(m.size());
        out.write(m.toByteArray());
        out.flush();
    }

    static void tv(SSLSocket s) {
        try (SSLSocket socket = s) {
            DataInputStream in = new DataInputStream(s.getInputStream());
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            String app = "{'type':'RECEIVER_STATUS','status':{'applications':[{'appId':'CC1AD845','sessionId':'s1','transportId':'t1'}]}}";
            while (true) {
                byte[] all = new byte[in.readInt()];
                in.readFully(all);
                String raw = new String(all, StandardCharsets.UTF_8);
                JSONObject m = new JSONObject(raw.substring(raw.indexOf('{')));
                switch (m.getString("type")) {
                    case "LAUNCH":
                        say(out, "{'type':'PING'}");
                        say(out, "{'type':'RECEIVER_STATUS','status':{}}");
                        say(out, mode.equals("no abre") ? "{'type':'LAUNCH_ERROR'}" : app);
                        break;
                    case "GET_STATUS": say(out, app); break;
                    case "LOAD": {
                        if (!raw.contains("t1") || !m.getString("sessionId").equals("s1")) throw new Exception("destino");
                        JSONObject media = m.getJSONObject("media");
                        url = media.getString("contentId");
                        type = media.getString("contentType") + " " + media.getString("streamType");
                        whole = get(url, null);
                        part = get(url, "bytes=2-4");
                        say(out, mode.equals("no sirve") ? "{'type':'LOAD_FAILED'}" : "{'type':'MEDIA_STATUS','status':[]}");
                        break;
                    }
                    case "STOP": stopped = true; say(out, "{'type':'RECEIVER_STATUS','status':{}}"); break;
                    default: break;
                }
            }
        } catch (Exception ignored) {
            // el teléfono se despidió
        }
    }

    static Cast.Item item(String kind, String text) {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        return new Cast.Item() {
            public String type() { return kind; }
            public long size() { return b.length; }
            public InputStream open(long from) { return new ByteArrayInputStream(b, (int) from, b.length - (int) from); }
        };
    }

    static String fails() {
        try {
            Cast.show("127.0.0.1", "127.0.0.1", item("image/jpeg", "x"));
            return "";
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        JSONObject who = Tv.identity("127.0.0.1");
        KeyStore keys = KeyStore.getInstance(KeyStore.getDefaultType());
        keys.load(null, null);
        keys.setKeyEntry("tv", KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(who.getString("key")))),
                new char[0], new Certificate[]{CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(Base64.getDecoder().decode(who.getString("cert"))))});
        KeyManagerFactory own = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        own.init(keys, new char[0]);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(own.getKeyManagers(), null, null);
        SSLServerSocket server = (SSLServerSocket) context.getServerSocketFactory().createServerSocket(0);
        Cast.port = server.getLocalPort();
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    SSLSocket s = (SSLSocket) server.accept();
                    new Thread(() -> tv(s)).start();
                }
            } catch (java.io.IOException ignored) {
                // fin
            }
        });
        t.setDaemon(true);
        t.start();

        Cast.show("127.0.0.1", "127.0.0.1", item("image/jpeg", "una foto"));
        check(type.equals("image/jpeg NONE") && whole.equals("200 image/jpeg una foto"), "foto en el TV");
        check(part.equals("206 image/jpeg a f"), "un pedazo, como piden los videos");
        String first = url;
        check(get(first.replaceAll("/[0-9a-f]+$", "/otro"), null).equals("404"), "sin la clave no entrega nada");
        Cast.show("127.0.0.1", "127.0.0.1", item("video/mp4", "un video"));
        check(type.equals("video/mp4 BUFFERED") && whole.endsWith("un video") && get(first, null).equals("404"), "video, y la dirección vieja ya no sirve");
        check(get(url, "bytes=99-").equals("416"), "pedazo que no existe");
        Cast.stop("127.0.0.1");
        boolean closed = false;
        try { get(url, null); } catch (java.io.IOException e) { closed = true; }
        check(stopped && closed, "quitar lo que se ve y cerrar la puerta");
        mode = "no abre";
        check(fails().contains("no quiso abrir"), "si el TV no abre el visor, lo dice");
        mode = "no sirve";
        check(fails().contains("no pudo abrir ese archivo"), "si el archivo no sirve, lo dice");
        server.close();
        t.join(3000);
        check(fails().contains("Google Cast"), "si no contesta, dice qué revisar");
        Cast.close();
        System.exit(bad == 0 ? 0 : 1);
    }
}
