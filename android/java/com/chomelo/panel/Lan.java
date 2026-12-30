package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Mira la red de la casa y mide el internet. Solo pregunta; no cambia nada en otros aparatos. */
final class Lan {
    private static final int[] PORTS = {80, 443, 8008, 62078};
    private static final Pattern TV = Pattern.compile("(?i)samsung|lg elec|sony|roku|hisense|tcl|philips|"
            + "panasonic|sharp|vizio|kalley|challenger|google|chromecast|android tv");

    private Lan() { }

    /** IP propia en la red de casa, o null. */
    static String own() throws IOException {
        for (NetworkInterface net : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!net.isUp() || net.isLoopback() || net.isPointToPoint()) continue;
            for (InterfaceAddress a : net.getInterfaceAddresses()) {
                if (a.getAddress() instanceof Inet4Address && a.getAddress().isSiteLocalAddress()) {
                    return a.getAddress().getHostAddress();
                }
            }
        }
        return null;
    }

    static boolean alive(String ip, int ms) {
        try {
            if (InetAddress.getByName(ip).isReachable(ms)) return true;
        } catch (IOException ignored) {
            // sin permiso para ping: se prueba con los puertos
        }
        for (int port : PORTS) {
            if (touch(ip, port, ms) >= 0) return true;
        }
        return false;
    }

    /** Milisegundos hasta que responde, aunque sea para rechazar; -1 si no hay nadie. */
    static double touch(String ip, int port, int ms) {
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, port), ms);
        } catch (ConnectException e) {
            String text = String.valueOf(e.getMessage()).toLowerCase();
            if (!text.contains("refused")) return -1;
        } catch (IOException e) {
            return -1;
        }
        return (System.nanoTime() - start) / 1e6;
    }

    /** Aparatos de la red: [{ip, name, maker, model, kind}]. Tarda unos 6 segundos. */
    static JSONArray scan(String own, String gateway) throws Exception {
        String base = own.substring(0, own.lastIndexOf('.') + 1);
        ExecutorService pool = Executors.newFixedThreadPool(64);
        try {
            Future<Map<String, JSONObject>> described = pool.submit(() -> ssdp(2500));
            List<Future<JSONArray>> consoles = new ArrayList<>();
            for (String type : new String[]{"ps4", "ps5", "xone"}) {
                consoles.add(pool.submit(() -> Console.find(type, "", 1500)));
            }
            Map<String, Future<Boolean>> hosts = new HashMap<>();
            for (int i = 1; i < 255; i++) {
                String ip = base + i;
                hosts.put(ip, pool.submit(() -> ip.equals(own) || alive(ip, 350)));
            }
            Map<String, JSONObject> found = new java.util.TreeMap<>((a, b) ->
                    Integer.compare(last(a), last(b)));
            for (Map.Entry<String, JSONObject> e : described.get().entrySet()) {
                if (e.getKey().startsWith(base)) found.put(e.getKey(), e.getValue());
            }
            for (Map.Entry<String, Future<Boolean>> e : hosts.entrySet()) {
                if (e.getValue().get() && !found.containsKey(e.getKey())) {
                    found.put(e.getKey(), new JSONObject());
                }
            }
            for (Future<JSONArray> f : consoles) {
                JSONArray some = f.get();
                for (int i = 0; i < some.length(); i++) {
                    JSONObject c = some.getJSONObject(i);
                    if (!c.getString("ip").startsWith(base)) continue;
                    found.put(c.getString("ip"), new JSONObject().put("kind", "console")
                            .put("name", c.optString("name", "Consola")).put("model", c.optString("type")));
                }
            }
            Map<String, Future<String>> names = new HashMap<>();
            for (Map.Entry<String, JSONObject> e : found.entrySet()) {
                if (!e.getValue().has("name")) names.put(e.getKey(), pool.submit(() -> mdns(e.getKey())));
            }
            JSONArray list = new JSONArray();
            for (Map.Entry<String, JSONObject> e : found.entrySet()) {
                String ip = e.getKey();
                JSONObject d = e.getValue().put("ip", ip);
                if (names.containsKey(ip)) d.put("name", names.get(ip).get());
                if (ip.equals(own)) d.put("name", "Este celular").put("kind", "phone");
                else if (ip.equals(gateway)) d.put("name", "Router").put("kind", "router");
                else if (!d.has("kind")) d.put("kind", kind(d));
                list.put(d);
            }
            return list;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Direcciones de PlayStation: tienda, cuentas y entrada a la red. */
    static String[] sony = {"https://store.playstation.com/", "https://ca.account.sony.com/",
            "https://auth.api.sonyentertainmentnetwork.com/"};
    static String sonyStatus = "https://status.playstation.com/data/statuses/region/SCEA.json";

    /** {answered, of, notice}: cuántos servicios contestan y qué avisa su página de estado, si se deja leer. */
    static JSONObject playstation(String country) throws Exception {
        int answered = 0;
        for (String url : sony) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(6000);
                c.setInstanceFollowRedirects(false);
                if (c.getResponseCode() < 500) answered++;
                c.disconnect();
            } catch (IOException ignored) {
                // ese no contestó
            }
        }
        JSONObject out = new JSONObject().put("answered", answered).put("of", sony.length);
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(sonyStatus).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(6000);
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int n; all.size() < 4 << 20 && (n = in.read(buffer)) > 0; ) all.write(buffer, 0, n);
            }
            out.put("notice", notice(new JSONObject(all.toString("UTF-8")), country));
        } catch (IOException | org.json.JSONException ignored) {
            // no se deja leer: la pantalla ofrece abrirla
        }
        return out;
    }

    /** Servicios con problemas en ese país según PlayStation, o vacío si todo va bien. */
    static String notice(JSONObject page, String country) throws Exception {
        JSONArray all = page.getJSONArray("countries");
        for (int i = 0; i < all.length(); i++) {
            JSONObject one = all.getJSONObject(i);
            if (!one.optString("countryCode").equalsIgnoreCase(country)) continue;
            java.util.Set<String> bad = new java.util.LinkedHashSet<>();
            if (one.optJSONArray("status") != null && one.getJSONArray("status").length() > 0) bad.add("PlayStation Network");
            JSONArray services = one.optJSONArray("services");
            for (int j = 0; services != null && j < services.length(); j++) {
                JSONArray status = services.getJSONObject(j).optJSONArray("status");
                if (status != null && status.length() > 0) bad.add(services.getJSONObject(j).optString("serviceName", "Un servicio"));
            }
            return String.join(", ", bad);
        }
        throw new org.json.JSONException("sin ese país");
    }

    /** Pregunta rápida: cuáles de los aparatos con nombre propio siguen en su sitio y se llaman igual. */
    static JSONArray known(String own, JSONArray devices) throws Exception {
        JSONArray found = new JSONArray();
        String base = own.substring(0, own.lastIndexOf('.') + 1);
        for (int i = 0, tried = 0; i < devices.length() && tried < 6 && found.length() == 0; i++) {
            JSONObject d = devices.getJSONObject(i);
            String name = d.getString("name");
            if (name.isEmpty() || name.equals("Este celular") || d.getString("kind").equals("router")
                    || !d.getString("ip").startsWith(base)) continue;
            tried++;
            if (alive(d.getString("ip"), 300) && name.equals(mdns(d.getString("ip")))) {
                found.put(new JSONObject().put("ip", d.getString("ip")).put("name", name));
            }
        }
        return found;
    }

    private static int last(String ip) {
        return Integer.parseInt(ip.substring(ip.lastIndexOf('.') + 1));
    }

    private static String kind(JSONObject d) {
        String text = d.optString("name") + " " + d.optString("maker") + " " + d.optString("model");
        if (Pattern.compile("(?i)iphone|ipad|android|galaxy|redmi|tecno|motorola|phone").matcher(text).find()
                && !text.toLowerCase().contains("tv")) return "phone";
        if (Pattern.compile("(?i)macbook|laptop|desktop|-pc|imac").matcher(text).find()) return "computer";
        return TV.matcher(text).find() ? "tv" : "";
    }

    /** Televisores y otros aparatos que se presentan solos (UPnP), con marca y modelo. */
    private static Map<String, JSONObject> ssdp(int waitMs) throws Exception {
        Map<String, JSONObject> found = new HashMap<>();
        Map<String, String> places = new HashMap<>();
        byte[] hello = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\n"
                + "MX: 1\r\nST: upnp:rootdevice\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        try (DatagramSocket socket = new DatagramSocket()) {
            InetAddress group = InetAddress.getByName("239.255.255.250");
            for (int i = 0; i < 2; i++) {
                try {
                    socket.send(new DatagramPacket(hello, hello.length, group, 1900));
                } catch (IOException e) {
                    return found;
                }
            }
            long end = System.nanoTime() + waitMs * 1000000L;
            for (long left; (left = (end - System.nanoTime()) / 1000000L) > 0; ) {
                DatagramPacket packet = new DatagramPacket(new byte[4096], 4096);
                socket.setSoTimeout((int) left);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException e) {
                    break;
                }
                Matcher m = Pattern.compile("(?im)^location:\\s*(\\S+)").matcher(
                        new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8));
                if (m.find() && places.size() < 40) places.put(packet.getAddress().getHostAddress(), m.group(1));
            }
        }
        for (Map.Entry<String, String> e : places.entrySet()) {
            JSONObject d = new JSONObject();
            try {
                String xml = page(e.getKey(), e.getValue());
                for (String[] tag : new String[][]{{"friendlyName", "name"}, {"manufacturer", "maker"}, {"modelName", "model"}}) {
                    Matcher m = Pattern.compile("<" + tag[0] + ">([^<]{1,80})</").matcher(xml);
                    if (m.find()) d.put(tag[1], m.group(1).trim().replace("&amp;", "&").replace("&quot;", "\""));
                }
            } catch (IOException | IllegalArgumentException ignored) {
                // no dio detalles; al menos se sabe que está
            }
            found.put(e.getKey(), d);
        }
        return found;
    }

    /** Lee la ficha de un aparato, solo si está en el propio aparato que respondió. */
    private static String page(String ip, String location) throws IOException {
        URI uri = URI.create(location);
        if (!ip.equals(uri.getHost()) || !"http".equals(uri.getScheme())) throw new IOException("otra dirección");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, uri.getPort() < 0 ? 80 : uri.getPort()), 1000);
            socket.setSoTimeout(1500);
            socket.getOutputStream().write(("GET " + uri.getRawPath() + " HTTP/1.0\r\nHost: " + uri.getAuthority()
                    + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            InputStream in = socket.getInputStream();
            for (int n; out.size() < 65536 && (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }

    /** Pregunta al aparato su nombre (mDNS). Muchos no contestan. */
    private static String mdns(String ip) {
        String[] parts = ip.split("\\.");
        ByteArrayOutputStream q = new ByteArrayOutputStream();
        q.write(new byte[]{0, 1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0}, 0, 12);
        for (String label : new String[]{parts[3], parts[2], parts[1], parts[0], "in-addr", "arpa"}) {
            q.write(label.length());
            q.write(label.getBytes(StandardCharsets.US_ASCII), 0, label.length());
        }
        q.write(new byte[]{0, 0, 12, 0, 1}, 0, 5);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(700);
            byte[] ask = q.toByteArray();
            socket.send(new DatagramPacket(ask, ask.length, InetAddress.getByName(ip), 5353));
            DatagramPacket packet = new DatagramPacket(new byte[1500], 1500);
            socket.receive(packet);
            return pointer(Arrays.copyOf(packet.getData(), packet.getLength()));
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** Primer nombre PTR de una respuesta DNS, sin ".local". */
    static String pointer(byte[] d) {
        int at = 12;
        int questions = (d[4] & 255) << 8 | d[5] & 255;
        for (int i = 0; i < questions; i++) at = skip(d, at) + 4;
        int answers = (d[6] & 255) << 8 | d[7] & 255;
        for (int i = 0; i < answers; i++) {
            at = skip(d, at);
            int type = (d[at] & 255) << 8 | d[at + 1] & 255;
            int size = (d[at + 8] & 255) << 8 | d[at + 9] & 255;
            at += 10;
            if (type == 12) {
                int length = d[at] & 255;
                if (length > 63) return "";
                return new String(d, at + 1, length, StandardCharsets.UTF_8);
            }
            at += size;
        }
        return "";
    }

    private static int skip(byte[] d, int at) {
        while (true) {
            int n = d[at] & 255;
            if (n == 0) return at + 1;
            if (n >= 192) return at + 2;
            at += n + 1;
        }
    }

    /** Ping del internet: mediana de cinco conexiones cortas; -1 sin internet. */
    static int ping() {
        for (String ip : new String[]{"1.1.1.1", "8.8.8.8"}) {
            int ms = median(ip, 443, 5, 1500);
            if (ms >= 0) return ms;
        }
        return -1;
    }

    static int router(String gateway) {
        for (int port : new int[]{80, 443, 53}) {
            int ms = median(gateway, port, 4, 700);
            if (ms >= 0) return ms;
        }
        return -1;
    }

    static int median(String ip, int port, int times, int ms) {
        List<Double> all = new ArrayList<>();
        for (int i = 0; i < times; i++) {
            double t = touch(ip, port, ms);
            if (t >= 0) all.add(t);
            else if (i == 0) return -1;
        }
        Collections.sort(all);
        return (int) Math.max(1, Math.round(all.get(all.size() / 2)));
    }

    /** Megas por segundo de bajada. Gasta como máximo unos 250 MB y 6 segundos. */
    static double speed(String url) throws Exception {
        final long limit = 250_000_000L;
        final long start = System.nanoTime();
        final AtomicLong total = new AtomicLong();
        final AtomicLong early = new AtomicLong();
        final AtomicLong last = new AtomicLong(start);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Void>> jobs = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                jobs.add(() -> {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(5000);
                    c.setReadTimeout(5000);
                    byte[] buffer = new byte[65536];
                    try (InputStream in = c.getInputStream()) {
                        for (int n; (n = in.read(buffer)) > 0; ) {
                            long now = System.nanoTime();
                            // El primer segundo no cuenta: la conexión todavía está acelerando.
                            if (now - start < 1_000_000_000L) early.addAndGet(n);
                            last.set(now);
                            if (total.addAndGet(n) > limit || now - start > 6_000_000_000L) break;
                        }
                    } finally {
                        c.disconnect();
                    }
                    return null;
                });
            }
            for (Future<Void> f : pool.invokeAll(jobs)) f.get();
        } finally {
            pool.shutdownNow();
        }
        double seconds = (last.get() - start) / 1e9;
        double mbps = seconds > 2 ? (total.get() - early.get()) * 8 / 1e6 / (seconds - 1)
                : total.get() * 8 / 1e6 / Math.max(seconds, 0.05);
        return Math.round(mbps * 10) / 10.0;
    }
}
