package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Entiende lo que assets/router.js vio en la página de un MitraStar GPT-2841GX2X2. Solo saca los
 * datos útiles: nunca guarda claves, IP pública, MAC ni números de serie.
 */
final class Router {
    private static final Pattern TIME = Pattern.compile(
            "(\\d+)\\s*(d[ií]as?|days?|horas?|hours?|minutos?|minutes?|segundos?|seconds?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IP = Pattern.compile("(?:\\d{1,3}\\.){3}\\d{1,3}");
    private static final Pattern PLAIN = Pattern.compile("[\\d\\W]*|(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}");
    private static final Pattern STATE = Pattern.compile(
            "(?i).*(wi-?fi|wlan|ethernet|\\blan\\b|dhcp|static|est[aá]tic|activ|connect|conect|ghz|unknown|desconocid).*");

    private Router() { }

    /** Segundos de «3 días: 3 horas: 48 minutos», o -1 si no es una duración. */
    static long seconds(String text) {
        Matcher m = TIME.matcher(text);
        long total = -1;
        while (m.find()) {
            char unit = Character.toLowerCase(m.group(2).charAt(0));
            long size = unit == 'd' ? 86400 : unit == 'h' ? 3600 : unit == 'm' ? 60 : 1;
            total = Math.max(0, total) + Long.parseLong(m.group(1)) * size;
        }
        return total;
    }

    private static int percent(String text) {
        Matcher m = Pattern.compile("(\\d{1,3}) ?%").matcher(text);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** Señal de la fibra en dBm, que el router muestra sin contraseña; NaN si no sale. */
    static double fiber(JSONObject page) {
        Matcher m = Pattern.compile("(-\\d{1,2}(?:[.,]\\d+)?) ?dBm").matcher(page.optString("light"));
        double value = m.find() ? Double.parseDouble(m.group(1).replace(',', '.')) : Double.NaN;
        return value > -45 && value < -3 ? value : Double.NaN;
    }

    /** Estado del router, o null si esa página no lo muestra. */
    static JSONObject status(JSONObject page) throws JSONException {
        JSONObject out = new JSONObject();
        JSONArray ports = new JSONArray();
        Set<String> had = new TreeSet<>();
        JSONArray rows = page.getJSONArray("rows");
        for (int i = 0; i < rows.length(); i++) {
            JSONArray row = rows.getJSONArray(i);
            String name = row.getString(0).toLowerCase();
            StringBuilder rest = new StringBuilder();
            for (int j = 1; j < row.length(); j++) rest.append(row.getString(j)).append(' ');
            if (name.matches("lan ?[1-4]") && row.length() > 2) {
                if (!had.add(name)) continue;
                boolean up = row.getString(1).equalsIgnoreCase("up");
                Matcher speed = Pattern.compile("(\\d+(?:\\.\\d+)?) ?([MG])").matcher(row.getString(2));
                double mbps = up && speed.find()
                        ? Double.parseDouble(speed.group(1)) * (speed.group(2).equals("G") ? 1000 : 1) : 0;
                ports.put(new JSONObject().put("name", name.toUpperCase()).put("up", up).put("mbps", (int) mbps));
                continue;
            }
            // Una fila de fuera puede traer pegada la tabla de dentro: solo valen etiquetas cortas.
            if (name.length() > 60) continue;
            long time = seconds(rest.toString());
            if (time >= 0 && name.matches(".*(tiempo|time|up ?time).*")) {
                if (name.contains("pppoe")) out.put("net", time);
                else if (name.contains("pon")) out.put("fiber", time);
                else if (name.matches(".*(sistema|system).*")) out.put("up", time);
            }
            int used = percent(rest.toString());
            if (used >= 0 && name.contains("cpu")) out.put("cpu", used);
            if (used >= 0 && name.matches(".*memor(y|ia).*")) out.put("memory", used);
        }
        return ports.length() == 0 || !out.has("up") ? null : out.put("ports", ports);
    }

    /** Aparatos del mapa o de la lista, solo de la red de casa. gateway: la dirección del router. */
    static JSONArray devices(JSONObject page, String gateway) throws JSONException {
        JSONArray out = new JSONArray();
        if (!page.optBoolean("map") || gateway.isEmpty()) return out;
        String net = gateway.substring(0, gateway.lastIndexOf('.') + 1);
        Set<String> had = new TreeSet<>();
        JSONArray rows = page.getJSONArray("rows");
        for (int i = 0; i < rows.length(); i++) {
            JSONArray row = rows.getJSONArray(i);
            String ip = "";
            String name = "";
            for (int j = 0; j < row.length(); j++) {
                String cell = row.getString(j).trim();
                if (IP.matcher(cell).matches()) ip = cell;
                else if (name.isEmpty() && cell.length() <= 40 && !PLAIN.matcher(cell).matches()
                        && !STATE.matcher(cell).matches() && seconds(cell) < 0) name = cell;
            }
            // «Dirección IP: 192.168.1.1» no es un aparato, y una etiqueta con dos puntos no es un nombre.
            if (good(ip, net, gateway) && !name.contains(":") && !name.toLowerCase().contains("ip") && had.add(ip)) {
                out.put(new JSONObject().put("ip", ip).put("name", name));
            }
        }
        JSONArray hosts = page.getJSONArray("hosts");
        for (int i = 0; i < hosts.length(); i++) {
            String ip = hosts.getString(i);
            if (good(ip, net, gateway) && had.add(ip)) out.put(new JSONObject().put("ip", ip).put("name", ""));
        }
        return out;
    }

    private static boolean good(String ip, String net, String gateway) {
        return ip.startsWith(net) && !ip.equals(gateway) && !ip.endsWith(".0") && !ip.endsWith(".255");
    }

    /** Convierte los bytes que cuenta el router en Mbps, con lo que pasó en los últimos segundos. */
    static final class Meter {
        private static final long WINDOW = 15_000;
        private static final long WRAP = 1L << 32; // muchos routers cuentan solo hasta 4 GB
        private final java.util.Map<String, java.util.ArrayDeque<long[]>> seen = new java.util.TreeMap<>();

        /** Cada puerto con down y up en Mbps y got en bytes; vacío mientras falta la segunda lectura. */
        JSONArray add(JSONObject page) throws JSONException {
            JSONArray out = new JSONArray();
            JSONArray ports = page.optJSONArray("traffic");
            long at = page.optLong("stamp");
            for (int i = 0; ports != null && i < ports.length(); i++) {
                JSONObject p = ports.getJSONObject(i);
                long down;
                long up;
                try {
                    down = Long.parseLong(p.getString("down"));
                    up = Long.parseLong(p.getString("up"));
                } catch (NumberFormatException e) {
                    continue;
                }
                String name = p.getString("name");
                java.util.ArrayDeque<long[]> all = seen.computeIfAbsent(name, k -> new java.util.ArrayDeque<>());
                long[] last = all.peekLast(); // hora, contadores y total sumado de cada lado
                if (last == null) {
                    all.add(new long[]{at, down, up, 0, 0});
                    continue;
                }
                if (at > last[0]) {
                    long more = grown(last[1], down, at - last[0]);
                    long sent = grown(last[2], up, at - last[0]);
                    if (more < 0 || sent < 0) { // el contador volvió a empezar
                        all.clear();
                        all.add(new long[]{at, down, up, last[3], last[4]});
                        continue;
                    }
                    all.add(new long[]{at, down, up, last[3] + more, last[4] + sent});
                    while (all.size() > 2 && at - all.peekFirst()[0] > WINDOW) all.removeFirst();
                }
                long[] first = all.peekFirst();
                last = all.peekLast();
                double time = last[0] - first[0];
                if (time < 1000) continue;
                out.put(new JSONObject().put("name", name).put("down", (last[3] - first[3]) * 8 / time / 1000)
                        .put("up", (last[4] - first[4]) * 8 / time / 1000).put("got", last[3]));
            }
            return out;
        }

        /** Lo que creció el contador, o -1 si no tiene sentido para un puerto de 1000 Mbps. */
        private static long grown(long before, long now, long millis) {
            long more = now >= before ? now - before : before < WRAP ? now + WRAP - before : -1;
            return more <= millis * 150_000 + 5_000_000 ? more : -1;
        }
    }
}
