package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Muestra una foto o un video del teléfono en el TV, con el sistema de «Transmitir» de Google. El
 * archivo no sale de la casa: el teléfono se lo entrega solo al televisor, por el wifi.
 */
final class Cast {
    /** Lo que se está mostrando. */
    interface Item {
        String type();
        long size();
        InputStream open(long from) throws IOException;
    }

    static int port = 8009;
    private static final String PLAYER = "CC1AD845"; // el reproductor básico de Google
    private static final String SPACE = "urn:x-cast:com.google.cast.";

    private static ServerSocket door;
    private static volatile Item item;
    private static volatile String token = "";
    private static volatile String guest = "";

    private Cast() { }

    // ---------- El archivo ----------

    /** Abre la puerta para ese TV y devuelve la dirección del archivo. */
    private static synchronized String serve(Item next, String own, String tv) throws IOException {
        byte[] secret = new byte[16];
        new SecureRandom().nextBytes(secret);
        StringBuilder text = new StringBuilder();
        for (byte b : secret) text.append(String.format("%02x", b));
        item = next;
        guest = tv;
        token = text.toString();
        if (door == null || door.isClosed()) {
            ServerSocket opened = new ServerSocket();
            opened.bind(new InetSocketAddress(own, 0), 10);
            door = opened;
            ExecutorService pool = Executors.newFixedThreadPool(4);
            Thread thread = new Thread(() -> {
                try {
                    while (true) {
                        Socket s = opened.accept();
                        pool.execute(() -> give(s));
                    }
                } catch (IOException e) {
                    pool.shutdownNow();
                }
            }, "cast");
            thread.setDaemon(true);
            thread.start();
        }
        return "http://" + own + ":" + door.getLocalPort() + "/" + token;
    }

    /** Deja de entregar el archivo. */
    static synchronized void close() {
        try {
            if (door != null) door.close();
        } catch (IOException ignored) {
            // ya estaba cerrada
        }
        door = null;
        item = null;
        token = "";
    }

    private static void give(Socket s) {
        try (Socket socket = s) {
            socket.setSoTimeout(20_000);
            StringBuilder head = new StringBuilder();
            InputStream in = socket.getInputStream();
            for (int b; head.indexOf("\r\n\r\n") < 0 && head.length() < 8192 && (b = in.read()) >= 0; ) head.append((char) b);
            Item now = item;
            String first = head.substring(0, Math.max(0, head.indexOf("\r\n")));
            OutputStream out = socket.getOutputStream();
            boolean only = first.startsWith("HEAD ");
            if (now == null || token.isEmpty() || !socket.getInetAddress().getHostAddress().equals(guest)
                    || !first.startsWith((only ? "HEAD /" : "GET /") + token + " ")) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            long size = now.size();
            long from = 0;
            long to = size - 1;
            // Los videos se piden por pedazos, para poder adelantarlos.
            Matcher m = Pattern.compile("(?im)^range: *bytes=(\\d{1,15})-(\\d{0,15})").matcher(head);
            boolean part = m.find();
            if (part) {
                from = Long.parseLong(m.group(1));
                if (!m.group(2).isEmpty()) to = Math.min(to, Long.parseLong(m.group(2)));
                if (from > to) {
                    out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + size
                            + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    return;
                }
            }
            out.write(("HTTP/1.1 " + (part ? "206 Partial Content" : "200 OK") + "\r\nContent-Type: " + now.type()
                    + "\r\nContent-Length: " + (to - from + 1) + "\r\nAccept-Ranges: bytes\r\nAccess-Control-Allow-Origin: *\r\n"
                    + (part ? "Content-Range: bytes " + from + "-" + to + "/" + size + "\r\n" : "")
                    + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            if (only) return;
            try (InputStream file = now.open(from)) {
                byte[] buffer = new byte[65536];
                for (long left = to - from + 1; left > 0; ) {
                    int n = file.read(buffer, 0, (int) Math.min(buffer.length, left));
                    if (n < 0) break;
                    out.write(buffer, 0, n);
                    left -= n;
                }
            }
            out.flush();
        } catch (IOException | RuntimeException ignored) {
            // el TV dejó de pedir
        }
    }

    // ---------- La orden ----------

    private static byte[] number(long value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (value > 127) {
            out.write((int) (value & 127 | 128));
            value >>>= 7;
        }
        out.write((int) value);
        return out.toByteArray();
    }

    private static void send(OutputStream out, String to, String space, JSONObject text) throws IOException {
        ByteArrayOutputStream m = new ByteArrayOutputStream();
        m.write(new byte[]{8, 0}); // versión 0
        String[] parts = {"sender-vigia", to, SPACE + space, null, text.toString()};
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] == null) {
                m.write(new byte[]{5 << 3, 0}); // el contenido es texto
                continue;
            }
            byte[] bytes = parts[i].getBytes(StandardCharsets.UTF_8);
            m.write(i + 2 << 3 | 2);
            m.write(number(bytes.length));
            m.write(bytes);
        }
        byte[] all = m.toByteArray();
        out.write(new byte[]{(byte) (all.length >> 24), (byte) (all.length >> 16), (byte) (all.length >> 8), (byte) all.length});
        out.write(all);
        out.flush();
    }

    /** El texto del próximo mensaje. */
    private static JSONObject read(DataInputStream in) throws IOException {
        int size = in.readInt();
        if (size < 0 || size > 1 << 20) throw new IOException("mensaje raro");
        byte[] all = new byte[size];
        in.readFully(all);
        int[] at = {0};
        while (at[0] < size) {
            int tag = (int) number(all, at);
            if ((tag & 7) == 0) {
                number(all, at);
                continue;
            }
            int length = (int) number(all, at);
            if ((tag & 7) != 2 || length < 0 || at[0] + length > size) throw new IOException("mensaje raro");
            if (tag >> 3 == 6) {
                try {
                    return new JSONObject(new String(all, at[0], length, StandardCharsets.UTF_8));
                } catch (org.json.JSONException e) {
                    throw new IOException(e);
                }
            }
            at[0] += length;
        }
        return new JSONObject();
    }

    private static long number(byte[] all, int[] at) throws IOException {
        long value = 0;
        for (int shift = 0; shift < 64 && at[0] < all.length; shift += 7) {
            byte b = all[at[0]++];
            value |= (long) (b & 127) << shift;
            if (b >= 0) return value;
        }
        throw new IOException("mensaje cortado");
    }

    /** Muestra el archivo en el TV. Termina cuando el TV dice que ya lo abrió. */
    static void show(String tv, String own, Item next) throws Exception {
        String url = serve(next, own, tv);
        talk(tv, true, (out, session, transport) -> send(out, transport, "media", new JSONObject().put("type", "LOAD")
                .put("requestId", 3).put("sessionId", session).put("autoplay", true)
                .put("media", new JSONObject().put("contentId", url).put("contentType", next.type())
                        .put("streamType", next.type().startsWith("image/") ? "NONE" : "BUFFERED"))));
    }

    /** Quita lo que se estaba mostrando. */
    static void stop(String tv) throws Exception {
        close();
        talk(tv, false, (out, session, transport) -> send(out, "receiver-0", "receiver", new JSONObject().put("type", "STOP")
                .put("requestId", 3).put("sessionId", session)));
    }

    private interface Order {
        void run(OutputStream out, String session, String transport) throws Exception;
    }

    private static void talk(String tv, boolean launch, Order order) throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        // El TV se identifica con un certificado propio que no se puede comprobar; solo se le ofrece
        // el archivo que la persona escogió.
        context.init(null, new TrustManager[]{new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String type) { }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String type) { }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }}, null);
        try (Socket plain = new Socket()) {
            plain.connect(new InetSocketAddress(tv, port), 3000);
            plain.setSoTimeout(15_000);
            try (SSLSocket s = (SSLSocket) context.getSocketFactory().createSocket(plain, tv, port, true)) {
                OutputStream out = s.getOutputStream();
                DataInputStream in = new DataInputStream(s.getInputStream());
                send(out, "receiver-0", "tp.connection", new JSONObject().put("type", "CONNECT"));
                send(out, "receiver-0", "receiver", launch
                        ? new JSONObject().put("type", "LAUNCH").put("appId", PLAYER).put("requestId", 1)
                        : new JSONObject().put("type", "GET_STATUS").put("requestId", 1));
                boolean asked = false;
                for (long end = System.nanoTime() + 25_000_000_000L; System.nanoTime() < end; ) {
                    JSONObject m = read(in);
                    switch (m.optString("type", m.optString("responseType"))) {
                        case "PING": send(out, "receiver-0", "tp.heartbeat", new JSONObject().put("type", "PONG")); break;
                        case "RECEIVER_STATUS": {
                            JSONObject app = player(m);
                            if (app == null) {
                                if (!launch) return; // ya no había nada
                                break;
                            }
                            if (asked) {
                                if (!launch) return;
                                break;
                            }
                            asked = true;
                            String transport = app.getString("transportId");
                            send(out, transport, "tp.connection", new JSONObject().put("type", "CONNECT"));
                            order.run(out, app.getString("sessionId"), transport);
                            break;
                        }
                        case "MEDIA_STATUS": if (launch && asked) return; break;
                        case "LAUNCH_ERROR": throw new Ssh.Failure("tv", "El televisor no quiso abrir el visor");
                        case "LOAD_FAILED": case "LOAD_CANCELLED": case "INVALID_REQUEST":
                            throw new Ssh.Failure("tv", "El televisor no pudo abrir ese archivo");
                        default: break;
                    }
                }
                throw new Ssh.Failure("tv", "El televisor se demoró demasiado");
            }
        } catch (IOException e) {
            throw new Ssh.Failure("network", "El televisor no recibió el archivo. Comprueba que esté encendido "
                    + "y que tenga activado Transmitir (Google Cast).");
        }
    }

    private static JSONObject player(JSONObject message) throws Exception {
        JSONObject status = message.optJSONObject("status");
        JSONArray apps = status == null ? null : status.optJSONArray("applications");
        for (int i = 0; apps != null && i < apps.length(); i++) {
            if (apps.getJSONObject(i).optString("appId").equals(PLAYER) && apps.getJSONObject(i).has("transportId")) {
                return apps.getJSONObject(i);
            }
        }
        return null;
    }
}
