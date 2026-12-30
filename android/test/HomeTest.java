package com.chomelo.panel;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Pruebas de la memoria, sin Android: java -ea com.chomelo.panel.HomeTest */
public class HomeTest {
    static final ZoneId ZONE = ZoneId.of("America/Bogota");
    static String[] saved = {null};

    static Home fresh() {
        saved[0] = null;
        return again();
    }

    static Home again() {
        return new Home(new Home.Store() {
            public String load() { return saved[0]; }
            public void save(String text) { saved[0] = text; }
        }, ZONE);
    }

    static long at(int day, int hour, int minute) {
        return ZonedDateTime.of(2026, 6, 1, hour, minute, 0, 0, ZONE).plusDays(day).toEpochSecond();
    }

    static void check(boolean ok, String what) {
        System.out.println((ok ? "OK    " : "FALLO ") + what);
        if (!ok) System.exitCode = 1;
    }

    static class System {
        static int exitCode;
        static java.io.PrintStream out = java.lang.System.out;
    }

    static JSONObject on(String game) throws Exception {
        return new JSONObject().put("on", true).put("game", game).put("ip", "192.168.1.9");
    }

    static void play(Home h, int id, String game, long from, long to) throws Exception {
        for (long t = from; t <= to; t += 900) h.observe(id, on(game), t);
    }

    static JSONObject device(String ip, String name) throws Exception {
        return new JSONObject().put("ip", ip).put("name", name);
    }

    static String titles(List<Home.Notice> list) {
        StringBuilder all = new StringBuilder();
        for (Home.Notice n : list) all.append(n.title).append(": ").append(n.text).append('|');
        return all.toString();
    }

    static JSONObject page(String rows, String hosts) throws Exception {
        return new JSONObject().put("map", true).put("rows", new JSONArray(rows)).put("hosts", new JSONArray(hosts));
    }

    static JSONObject status(String up, String fiber, String net) throws Exception {
        return Router.status(page("[['Dirección IP :','203.0.113.9'],['- Encapsulación:','PPPoE'],"
                + "['Tiempo de actividad del sistema:','" + up + "'],['tiempo de actividad del enlace Pon:','" + fiber
                + "'],['tiempo de actividad del enlace PPPoE:','" + net + "'],['- Uso de CPU:','8%'],"
                + "['- Uso de la memoria:','52%'],['Interfaz','Estado','Velocidad y Dúplex'],['LAN1','NoLink','N/A'],"
                + "['LAN4','Up','100M/Full'],['2.4G WLAN','Active','286M']]", "[]"));
    }

    static void router() throws Exception {
        JSONObject s = status("3 días: 3 horas: 48 minutos", "3 days: 3 hours: 47 minutes: 43 seconds",
                "3 days: 3 hours: 47 minutes: 37 seconds");
        check(s.getLong("up") == 272880 && s.getLong("net") == 272857 && s.getLong("fiber") == 272863, "router: tiempos");
        check(s.getInt("cpu") == 8 && s.getInt("memory") == 52, "router: carga");
        JSONObject p = s.getJSONArray("ports").getJSONObject(1);
        check(s.getJSONArray("ports").length() == 2 && p.getBoolean("up") && p.getInt("mbps") == 100, "router: puertos");
        check(!s.toString().contains("203.0.113"), "router: no guarda la IP pública");
        check(Router.status(page("[['Nombre Wifi','CASA']]", "[]")) == null, "router: otra página no es el estado");
        JSONArray d = Router.devices(page("[['1','Redmi-12','192.168.1.35','AA:BB:CC:DD:EE:FF','WiFi'],"
                + "['Dirección IP :','192.168.1.1'],['- Dirección IP','192.168.1.77'],['DNS primario:','200.21.200.10']]",
                "['192.168.1.35','192.168.1.40','152.203.1.1','192.168.1.1','255.255.255.0']"), "192.168.1.1");
        check(d.length() == 2 && d.getJSONObject(0).getString("name").equals("Redmi-12")
                && d.getJSONObject(1).getString("ip").equals("192.168.1.40"), "router: aparatos " + d);

        Home h = fresh();
        long t = at(0, 10, 0);
        h.router(status("1 days", "1 days", "1 days"), t);
        h.router(status("1 days: 2 hours", "1 days: 2 hours", "1 days: 2 hours"), t + 7200);
        check(cuts(h, t).length() == 0, "router: sin cortes falsos");
        h.router(status("1 days: 4 hours", "1 days: 4 hours", "30 minutes"), t + 14400);
        h.router(status("1 days: 6 hours", "10 minutes", "9 minutes"), t + 21600);
        h.router(status("5 minutes", "4 minutes", "3 minutes"), t + 28800);
        JSONArray c = cuts(h, t);
        check(c.length() == 3 && c.getJSONArray(0).getString(1).equals("company")
                && c.getJSONArray(1).getString(1).equals("fiber") && c.getJSONArray(2).getString(1).equals("router")
                && c.getJSONArray(0).getLong(0) == t + 14400 - 1800, "router: distingue cada corte " + c);
        check(cuts(again(), t).length() == 3, "router: se conserva al cerrar");

        h = fresh();
        h.devices(new JSONArray("[{'ip':'192.168.1.9','name':'TV'},{'ip':'192.168.1.35'}]"), t);
        h.devices(new JSONArray("[{'ip':'192.168.1.35','name':'Redmi-12','routed':true}]"), t + 60);
        List<String> fresh = h.devices(new JSONArray("[{'ip':'192.168.1.35'}]"), t + 120);
        JSONArray all = h.view(t + 120).getJSONArray("devices");
        check(fresh.isEmpty() && all.length() == 2 && all.getJSONObject(1).getString("name").equals("Redmi-12"),
                "router: el nombre no duplica el aparato");
        h.forget();
        check(!h.view(t).has("router"), "router: se borra con la memoria");
    }

    static JSONArray cuts(Home h, long t) throws Exception {
        return h.view(t).getJSONObject("router").getJSONArray("cuts");
    }

    public static void main(String[] a) throws Exception {
        router();
        Home h = fresh();
        int id = h.addConsole("ps4", "Sala", "", at(0, 12, 0));
        play(h, id, "Rocket League", at(0, 18, 0), at(0, 19, 0));
        h.observe(id, on("Minecraft"), at(0, 19, 15));
        h.observe(id, on("Minecraft"), at(0, 19, 30));
        JSONArray s = h.view(at(0, 19, 30)).getJSONArray("sessions");
        check(s.length() == 2 && s.getJSONObject(0).getLong("e") - s.getJSONObject(0).getLong("s") == 3600
                && s.getJSONObject(1).getLong("s") == at(0, 19, 0), "el cambio de juego reparte bien el tiempo");
        check(h.current(id, at(0, 19, 30)) == 90, "partida seguida: " + h.current(id, at(0, 19, 30)));
        h.observe(id, null, at(0, 20, 0));
        h.observe(id, on("Minecraft"), at(0, 23, 0));
        check(h.view(at(0, 23, 0)).getJSONArray("sessions").length() == 3 && h.current(id, at(0, 23, 0)) == 0, "un rato largo empieza otra partida");

        h = fresh();
        id = h.addConsole("ps4", "Sala", "", at(0, 12, 0));
        for (int d = 0; d < 7; d++) play(h, id, "FIFA", at(d, 20, 0), at(d, 22, 0));
        check(h.view(at(7, 12, 0)).getJSONArray("insights").toString().contains("10:00 p. m."), "aprende a qué hora termina");
        h.observe(id, on("FIFA"), at(7, 22, 30));
        check(h.notices(at(7, 22, 30)).isEmpty(), "media hora más no es raro");
        h.observe(id, on("FIFA"), at(8, 1, 0));
        String t = titles(h.notices(at(8, 1, 0)));
        check(t.contains("sigue encendida") && t.contains("1:00 a. m."), "avisa de madrugada: " + t);
        check(h.notices(at(8, 1, 15)).isEmpty(), "una sola vez por noche");

        h.editConsole(id, new JSONObject().put("goal", 60));
        play(h, id, "FIFA", at(9, 15, 0), at(9, 15, 45));
        check(h.notices(at(9, 15, 45)).isEmpty(), "meta sin llegar");
        play(h, id, "FIFA", at(9, 16, 0), at(9, 16, 15));
        check(titles(h.notices(at(9, 16, 15))).contains("meta de juego"), "meta cumplida");

        h.charged(id, at(10, 10, 0));
        play(h, id, "FIFA", at(10, 10, 0), at(10, 14, 30));
        check(titles(h.notices(at(10, 14, 30))).contains("30 min de juego"), "batería del control baja");
        h.drained(id);
        check(h.view(at(10, 15, 0)).getJSONArray("consoles").getJSONObject(0).getInt("padLife") == 270, "aprende cuánto dura el control");

        for (int d = 0; d < 6; d++) for (int k = 0; k < 24; k++) h.ping(k / 2 == 10 ? 80 : k / 2 == 4 ? 12 : 20, at(d, k, 5));
        String all = h.view(at(6, 0, 0)).getJSONArray("insights").toString();
        check(all.contains("ping normal es de 20 ms") && all.contains("8:00 a. m. a 10:00 a. m."), "mejor hora");
        h.set("prefs", new JSONObject().put("theme", "dark"));
        for (int k = 0; k < 3; k++) h.ping(150, at(6, 9, k * 15));
        check(titles(h.notices(at(6, 9, 30))).contains("más lento de lo normal"), "ping raro");
        check(h.notices(at(6, 9, 45)).isEmpty(), "ping raro una vez al día");

        h = fresh();
        JSONArray first = new JSONArray().put(device("192.168.1.1", "Router").put("kind", "router")).put(device("192.168.1.5", "tele")).put(device("192.168.1.6", ""));
        check(h.devices(first, at(0, 9, 0)).isEmpty(), "la primera vez no avisa");
        JSONArray second = new JSONArray(first.toString()).put(device("192.168.1.7", "Galaxy"));
        second.getJSONObject(1).put("ip", "192.168.1.50");
        second.getJSONObject(2).put("name", "PC-papa");
        check(h.familiar(second) && h.devices(second, at(0, 10, 0)).toString().equals("[Galaxy]"), "solo avisa del nuevo, aunque otro cambie de IP o diga su nombre");
        check(!h.familiar(new JSONArray().put(device("192.168.1.5", "otra")).put(device("192.168.1.1", "Router"))), "otro wifi no cuenta");
        h.set("dates", new JSONArray().put(new JSONObject().put("title", "PS Plus").put("date", "2026-06-05")));
        check(titles(h.notices(at(1, 9, 0))).contains("Faltan 3 días") && h.notices(at(2, 9, 0)).isEmpty() && titles(h.notices(at(3, 9, 0))).contains("mañana"), "fechas");
        String copy = h.export();
        Home other = fresh();
        other.restore(copy);
        check(again().view(at(3, 9, 0)).getJSONArray("devices").length() == 4, "copia y vuelta al disco");
        other.forget();
        check(other.view(1).getJSONArray("devices").length() == 0 && other.view(1).getJSONObject("lists").has("dates"), "olvidar conserva las listas");
        try { other.set("consoles", 1); check(false, "lista prohibida"); } catch (Ssh.Failure e) { check(true, "lista prohibida"); }
        saved[0] = "{dañado";
        check(again().view(1).getJSONArray("consoles").length() == 0, "archivo dañado no rompe la app");
        byte[] dns = new byte[]{0, 0, (byte) 132, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, '5', 0, 0, 12, 0, 1, 0, 0, 0, 9, 0, 12, 4, 't', 'e', 'l', 'e', 5, 'l', 'o', 'c', 'a', 'l', 0};
        check(Lan.pointer(dns).equals("tele"), "nombre por mDNS");
        java.lang.System.exit(System.exitCode);
    }
}
