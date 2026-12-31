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

    static JSONArray flow(Router.Meter m, long at, long down, long up) throws Exception {
        return m.add(new JSONObject("{'stamp':" + at + ",'traffic':[{'name':'LAN1','down':'" + down + "','up':'" + up + "'}]}"));
    }

    static void meter() throws Exception {
        Router.Meter m = new Router.Meter();
        long t = 1_800_000_000_000L;
        long base = (1L << 32) - 10_000_000;
        check(flow(m, t, base, 100).length() == 0, "consumo: con una lectura no hay velocidad");
        JSONObject p = flow(m, t + 2000, base + 5_000_000, 250_100).getJSONObject(0);
        check(Math.abs(p.getDouble("down") - 20) < .01 && Math.abs(p.getDouble("up") - 1) < .01, "consumo: Mbps " + p);
        p = flow(m, t + 4000, 0, 500_100).getJSONObject(0);
        check(Math.abs(p.getDouble("down") - 20) < .01 && p.getLong("got") == 10_000_000, "consumo: el contador da la vuelta a los 4 GB " + p);
        check(flow(m, t + 4000, 0, 500_100).length() == 1, "consumo: la misma lectura no cambia nada");
        check(flow(m, t + 6000, 900_000_000_000L, 1).length() == 0, "consumo: descarta un salto imposible");
        for (int i = 1; i <= 20; i++) p = flow(m, t + 6000 + i * 2000L, 900_000_000_000L, 1).getJSONObject(0);
        check(p.getDouble("down") == 0 && p.getLong("got") == 10_000_000, "consumo: vuelve a cero al parar " + p);
        check(m.add(new JSONObject()).length() == 0, "consumo: página sin tabla");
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

    static JSONObject seen(boolean home, int ping, boolean music) throws Exception {
        return new JSONObject().put("home", home).put("ping", ping).put("music", music);
    }

    static String names(List<JSONObject> actions) throws Exception {
        StringBuilder all = new StringBuilder();
        for (JSONObject a : actions) all.append(a.getString("act")).append(' ');
        return all.toString().trim();
    }

    static void rules() throws Exception {
        Home h = fresh();
        long t = at(0, 20, 0);
        int id = h.addConsole("ps4", "PS4", "", t);
        h.set("rules", new JSONArray("[{'when':'on','do':[{'act':'music'},{'act':'spot'}]},{'when':'off','do':[{'act':'pause'}]},"
                + "{'when':'played','value':60,'do':[{'act':'quieter'}]},{'when':'down','do':[{'act':'say','arg':'x'}]},"
                + "{'when':'up','do':[{'act':'tv'}]},{'when':'home','do':[{'act':'todos'}]},{'when':'time','value':'21:30','do':[{'act':'hora'}]},"
                + "{'when':'on','paused':true,'do':[{'act':'nunca'}]}]"));
        check(h.step(seen(true, 60, false), t).isEmpty(), "reglas: el primer vistazo no dispara nada");
        h.observe(id, on("RDR2"), t + 300);
        check(names(h.step(seen(true, 60, true), t + 300)).equals("music spot"), "reglas: al prender la consola");
        check(h.step(seen(true, 60, true), t + 360).isEmpty(), "reglas: no se repite");
        StringBuilder all = new StringBuilder();
        for (int m = 7; m <= 100; m++) {
            h.observe(id, on("RDR2"), t + m * 60);
            all.append(names(h.step(seen(true, m == 20 ? -1 : 60, true), t + m * 60))).append(' ');
        }
        check(all.toString().trim().replaceAll(" +", " ").equals("quieter hora"), "reglas: a la hora de juego y a su hora, una vez: " + all.toString().trim().replaceAll(" +", " "));
        check(h.view(t).getJSONArray("drops").length() == 0, "cortes: un fallo suelto no cuenta");
        check(names(h.step(seen(true, -1, false), t + 6060)).isEmpty() && names(h.step(seen(true, -1, false), t + 6120)).equals("say"), "cortes: avisa al segundo fallo");
        check(h.scene(t + 6120).getBoolean("down"), "paisaje: tormenta sin internet");
        check(names(h.step(seen(true, 50, false), t + 6300)).equals("tv"), "cortes: avisa al volver");
        JSONArray d = h.view(t).getJSONArray("drops");
        check(d.length() == 1 && d.getJSONArray(0).getLong(0) == t + 6060 && d.getJSONArray(0).getLong(1) == t + 6300, "cortes: con inicio y fin " + d);
        h.observe(id, new JSONObject().put("on", false), t + 6400);
        check(names(h.step(seen(true, 50, false), t + 6400)).equals("pause"), "reglas: al apagar");
        h.step(seen(false, -1, false), t + 6700);
        check(h.step(seen(true, 50, false), t + 6800).isEmpty(), "llegar: salir un momento no cuenta");
        h.step(seen(false, -1, false), t + 6900);
        h.step(seen(false, -1, false), t + 9000);
        check(names(h.step(seen(true, 50, false), t + 9300)).equals("todos"), "llegar: después de estar fuera");
        check(h.view(t).getJSONArray("drops").length() == 1, "cortes: fuera de casa no se anotan");
        check(h.view(t).getJSONObject("habits").getJSONArray("music").length() == 1, "costumbres: música por día");
        JSONObject scene = h.scene(t + 9300);
        check(!scene.getBoolean("on") && scene.getJSONArray("world").getJSONArray(0).getString(0).equals("RDR2"), "paisaje: el juego deja su lugar");
        check(again().step(seen(true, 50, false), t + 9360).isEmpty(), "reglas: siguen tras cerrar la app");
    }

    static String titles(Home h, long now) throws Exception {
        StringBuilder all = new StringBuilder();
        for (Home.Notice n : h.notices(now)) all.append(n.title).append(": ").append(n.text).append(" | ");
        return all.toString();
    }

    static void life() throws Exception {
        java.time.LocalDate jan30 = java.time.LocalDate.of(2027, 1, 30);
        check(Home.until(31, jan30) == 1 && Home.until(30, jan30) == 0 && Home.until(29, jan30) == 29 && Home.until(5, jan30) == 6, "pagos: fin de mes");
        Home h = fresh();
        h.set("bills", new JSONArray("[{'title':'Internet','day':1},{'title':'Celular','day':1,'paid':'2026-06'},{'title':'PS Plus','day':4}]"));
        h.set("todos", new JSONArray("[{'title':'llamar','date':'2026-06-01'},{'title':'hecho','date':'2026-06-01','done':true},{'title':'sin fecha','date':''}]"));
        h.set("plays", new JSONArray("[{'who':'Juan','game':'WWII','at':" + at(0, 9, 20) + "}]"));
        h.set("capsules", new JSONArray("[{'at':5,'date':'2026-06-01','text':'hola'},{'at':6,'date':'2026-06-02','text':'no'}]"));
        h.set("prefs", new JSONObject("{'morning':true,'plus':true}"));
        String all = titles(h, at(0, 9, 0));
        check(all.contains("Pagar Internet: Vence hoy.") && all.contains("Pagar PS Plus: Vence en 3 días.") && !all.contains("Celular"), "avisos: pagos " + all);
        check(all.contains("Hoy tienes 3 cosas: pagar Internet. llamar. WWII con Juan."), "avisos: resumen de la mañana");
        check(all.contains("WWII con Juan: Es en 20 minutos") && all.contains("cápsula"), "avisos: partida y cápsula");
        check(titles(h, at(0, 9, 5)).isEmpty(), "avisos: una sola vez");
        check(titles(h, at(1, 13, 0)).contains("Cambian los juegos de PS Plus"), "avisos: primer martes");
        Home f = fresh();
        for (int i = 0; i < 6; i++) f.fiber(i < 5 ? -21.5 : -25.6, at(0, 8 + i, 0));
        check(titles(f, at(0, 13, 5)).contains("Está en -25,6 dBm y lo normal era -21,5"), "avisos: fibra débil");
        check(Router.fiber(new JSONObject("{'light':'Rx óptica: -20.50 dBm'}")) == -20.50 && Double.isNaN(Router.fiber(new JSONObject())), "router: señal de la fibra");
        check(Weather.sky(0).equals("clear") && Weather.sky(3).equals("cloud") && Weather.sky(61).equals("rain") && Weather.sky(95).equals("storm"), "clima: cielos");
    }

    static JSONArray cuts(Home h, long t) throws Exception {
        return h.view(t).getJSONObject("router").getJSONArray("cuts");
    }

    public static void main(String[] a) throws Exception {
        router();
        meter();
        rules();
        life();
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
        h = fresh();
        h.set("wish", new JSONArray().put(new JSONObject().put("name", "FIFA")));
        check(!titles(h.notices(at(3, 18, 0))).contains("¿Bajó"), "ofertas solo los viernes");
        check(titles(h.notices(at(4, 18, 0))).contains("¿Bajó") && h.notices(at(4, 19, 0)).isEmpty(), "ofertas el viernes, una vez");
        ZoneId zone = ZoneId.of("America/Bogota");
        JSONObject bell = new JSONObject().put("time", "06:30").put("on", true);
        check(Home.alarm(bell, at(3, 6, 0), zone) == at(3, 6, 30) && Home.alarm(bell, at(3, 6, 30), zone) == at(4, 6, 30), "despertador de hoy o mañana");
        bell.put("days", new JSONArray().put(1));
        check(Home.alarm(bell, at(3, 6, 0), zone) == at(7, 6, 30), "despertador solo lunes");
        check(Home.alarm(bell.put("on", false), at(3, 6, 0), zone) == 0 && Home.alarm(null, 1, zone) == 0, "despertador apagado");
        h.ping(33, at(3, 9, 0));
        check(h.lastPing(at(3, 9, 20)) == 33 && h.lastPing(at(3, 9, 40)) == -1, "último ping, si es reciente");
        id = h.addConsole("ps4", "PS4", "", at(3, 9, 0));
        h.set("spots", new JSONObject().put("FIFA", new JSONObject().put("text", "final")));
        play(h, id, "FIFA", at(3, 10, 0), at(3, 10, 5));
        check(h.spot(at(3, 10, 5))[1].equals("final") && h.spot(at(3, 12, 0)) == null, "dónde quedé en el juego de ahora");
        byte[] dns = new byte[]{0, 0, (byte) 132, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, '5', 0, 0, 12, 0, 1, 0, 0, 0, 9, 0, 12, 4, 't', 'e', 'l', 'e', 5, 'l', 'o', 'c', 'a', 'l', 0};
        check(Lan.pointer(dns).equals("tele"), "nombre por mDNS");
        Home v = fresh();
        id = v.addConsole("ps4", "PS4", "", at(1, 18, 0));
        for (long z = at(1, 18, 0); z <= at(1, 19, 0); z += 5) v.observe(id, on("FIFA").put("title", "CUSA12345"), z);
        check(v.view(at(1, 19, 0)).getJSONArray("sessions").length() == 1 && v.view(1).getJSONObject("titles").getString("FIFA").equals("CUSA12345"), "mirar cada 5 segundos no parte la partida y guarda el código del juego");
        v.tv("com.netflix.ninja", 12, at(1, 18, 0));
        v.tv("com.netflix.ninja", 14, at(1, 18, 5));
        v.tv("com.google.android.youtube.tv", 14, at(1, 18, 9));
        v.tv("com.google.android.youtube.tv", 15, at(1, 23, 0));
        JSONArray tape = v.view(1).getJSONArray("tv");
        check(tape.length() == 3 && tape.getJSONArray(0).getLong(1) - tape.getJSONArray(0).getLong(0) == 300 && tape.getJSONArray(0).getInt(3) == 14
                && tape.getJSONArray(1).getLong(0) == at(1, 18, 5) && tape.getJSONArray(2).getLong(0) == at(1, 23, 0), "tramos del televisor: " + tape);
        JSONObject song = new JSONObject().put("uri", "spotify:track:a").put("title", "Una").put("artist", "Ana").put("cover", "");
        v.song(song, 60, at(1, 18, 10));
        v.song(song, 120, at(1, 18, 11));
        v.song(new JSONObject(song.toString()).put("uri", "spotify:track:b"), 900, at(1, 18, 13));
        JSONArray songs = v.view(1).getJSONArray("songs");
        check(songs.length() == 2 && songs.getJSONObject(0).getLong("s") == at(1, 18, 9) && songs.getJSONObject(0).getLong("e") == at(1, 18, 11)
                && songs.getJSONObject(1).getLong("s") == at(1, 18, 11), "tramos de canciones sin pisarse: " + songs);
        JSONObject live = v.now(at(1, 19, 0));
        check(live.getJSONObject("songs").getInt("count") == 2 && live.getJSONObject("tv").getJSONArray("tail").length() == 3 && !live.has("pings"), "lo que cambia en vivo, sin mandar todo");
        int before = v.view(1).getJSONArray("pings").length();
        for (int i = 0; i < 90; i += 2) v.pulse(20, at(1, 19, 0) + i);
        check(v.view(1).getJSONArray("pings").length() - before == 2, "el ping en vivo se guarda una vez por minuto");
        v.router(new JSONObject("{\"ports\":[{\"name\":\"LAN1\",\"up\":true,\"mbps\":1000}]}"), at(1, 19, 0));
        v.router(new JSONObject("{\"ports\":[{\"name\":\"LAN1\",\"up\":true,\"mbps\":100}]}"), at(1, 19, 5));
        v.router(new JSONObject("{\"ports\":[{\"name\":\"LAN1\",\"up\":true,\"mbps\":100}]}"), at(1, 23, 0));
        check(v.view(1).getJSONArray("cable").length() == 2 && titles(v.notices(at(1, 19, 6))).contains("El cable de la consola va a 100 Mbps"), "historial del cable, solo con la consola encendida");
        v.set("covers", new JSONArray("[{\"game\":\"FIFA\",\"key\":\"title:CUSA12345\"}]"));
        v.forget();
        check(v.view(1).getJSONArray("songs").length() == 0 && v.view(1).getJSONObject("lists").has("covers"), "olvidar borra lo visto y deja las carátulas");
        JSONObject psn = new JSONObject("{\"countries\":[{\"countryCode\":\"CO\",\"status\":[],\"services\":[{\"serviceName\":\"Juego en línea\",\"status\":[{}]},{\"serviceName\":\"Tienda\",\"status\":[]}]},{\"countryCode\":\"MX\",\"services\":[]}]}");
        check(Lan.notice(psn, "CO").equals("Juego en línea") && Lan.notice(psn, "mx").isEmpty(), "avisos de PlayStation por país");
        java.lang.System.exit(System.exitCode);
    }
}
