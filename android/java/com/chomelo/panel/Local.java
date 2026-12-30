package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/** Órdenes de la pantalla sobre la casa. No depende de Android, para poder probarlo. */
final class Local {
    interface Network {
        boolean wifi();
        String gateway();
        String own();
    }

    static String speedUrl = "https://speed.cloudflare.com/__down?bytes=80000000";
    private final Home home;
    private final Network network;

    Local(Home home, Network network) {
        this.home = home;
        this.network = network;
    }

    static long now() {
        return System.currentTimeMillis() / 1000;
    }

    private void needWifi() throws Ssh.Failure {
        if (!network.wifi()) throw new Ssh.Failure("network", "Conéctate al wifi de tu casa");
    }

    Object run(String op, JSONObject args) throws Exception {
        long now = now();
        switch (op) {
            case "home": break;
            case "find":
                needWifi();
                return Console.find(args.getString("type"), args.optString("ip", ""), 1500);
            case "addConsole": {
                int id = home.addConsole(args.getString("type"), args.getString("name"), args.optString("ip", ""), now);
                look(id);
                break;
            }
            case "editConsole": home.editConsole(args.getInt("id"), args); break;
            case "removeConsole": home.removeConsole(args.getInt("id")); break;
            case "look": needWifi(); consoles(); break;
            case "charged": home.charged(args.getInt("id"), now); break;
            case "drained": home.drained(args.getInt("id")); break;
            case "cleaned": home.cleaned(args.getInt("id"), now); break;
            case "scan": needWifi(); scan(true); break;
            case "device": home.device(args.getString("key"), args); break;
            case "ping": {
                int ms = Lan.ping();
                if (network.wifi()) home.ping(ms, now); // el historial es el del wifi
                return new JSONObject().put("ms", ms);
            }
            case "router": {
                needWifi();
                String gateway = network.gateway();
                return new JSONObject().put("ms", gateway.isEmpty() ? -1 : Lan.router(gateway));
            }
            case "routerRead": {
                // Lo que se vio en la página del router: estado, aparatos o ambos.
                needWifi();
                JSONObject status = Router.status(args);
                JSONArray listed = Router.devices(args, network.gateway());
                if (status != null) {
                    consoles(); // para saber si el cable lento es de verdad o la consola está en reposo
                    home.router(status, now());
                }
                if (listed.length() > 0) merge(listed);
                return new JSONObject().put("status", status != null).put("devices", listed.length());
            }
            case "speed": {
                if (!network.wifi() && !args.optBoolean("data")) {
                    throw new Ssh.Failure("data", "No estás en wifi. La prueba puede gastar hasta 250 MB.");
                }
                double mbps;
                try {
                    mbps = Lan.speed(speedUrl);
                } catch (Exception e) {
                    throw new Ssh.Failure("network", "No pude medir. Revisa tu internet.");
                }
                home.speed(mbps, now);
                return new JSONObject().put("mbps", mbps);
            }
            case "set": home.set(args.getString("key"), args.get("value")); break;
            case "forgetMemory": home.forget(); break;
            default: throw new Ssh.Failure("bug", "Operación desconocida");
        }
        return home.view(now());
    }

    /** sure: el usuario está en casa. En segundo plano solo cuenta si la red se parece. */
    List<String> scan(boolean sure) throws Exception {
        String own = network.own();
        if (own == null) throw new Ssh.Failure("network", "Conéctate al wifi de tu casa");
        JSONArray found = Lan.scan(own, network.gateway());
        if (!sure && !home.familiar(found)) return new java.util.ArrayList<>();
        return home.devices(found, now());
    }

    /** Suma lo que dice el router a lo que respondió en la red: él también ve a los dormidos. */
    private void merge(JSONArray listed) throws Exception {
        String own = network.own();
        if (own == null) return;
        JSONArray found = Lan.scan(own, network.gateway());
        for (int i = 0; i < listed.length(); i++) {
            JSONObject d = listed.getJSONObject(i);
            JSONObject same = null;
            for (int j = 0; j < found.length() && same == null; j++) {
                if (found.getJSONObject(j).getString("ip").equals(d.getString("ip"))) same = found.getJSONObject(j);
            }
            if (same == null) found.put(same = d);
            else if (!same.optString("name").isEmpty() || d.getString("name").isEmpty()) continue;
            if (!d.getString("name").isEmpty()) same.put("name", d.getString("name")).put("routed", true);
        }
        home.devices(found, now());
    }

    void consoles() throws Exception {
        JSONArray all = home.consoles();
        for (int i = 0; i < all.length(); i++) look(all.getJSONObject(i).getInt("id"));
    }

    /** Pregunta a la consola y lo anota. Sin wifi no se anota nada: no estaríamos en casa. */
    private void look(int id) throws Exception {
        if (!network.wifi()) return;
        JSONArray all = home.consoles();
        JSONObject c = null;
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getInt("id") == id) c = all.getJSONObject(i);
        }
        if (c == null) return;
        String type = c.getString("type");
        String mark = c.optString("mark");
        JSONObject answer = pick(Console.find(type, c.getString("ip"), 1200), mark);
        // El router pudo darle otra dirección: se busca en toda la red si solo hay una de ese tipo.
        if (answer == null && !c.getString("ip").isEmpty() && Console.speaks(type)
                && (!mark.isEmpty() || only(all, type))) {
            answer = pick(Console.find(type, "", 1200), mark);
        }
        home.observe(id, answer, now());
    }

    /** La consola que ya conocemos; si aún no se ha visto ninguna, la primera. */
    private static JSONObject pick(JSONArray found, String mark) throws Exception {
        for (int i = 0; i < found.length(); i++) {
            JSONObject f = found.getJSONObject(i);
            if (mark.isEmpty() || !f.has("mark") || f.getString("mark").equals(mark)) return f;
        }
        return null;
    }

    private static boolean only(JSONArray all, String type) throws Exception {
        int count = 0;
        for (int i = 0; i < all.length(); i++) {
            if (all.getJSONObject(i).getString("type").equals(type)) count++;
        }
        return count == 1;
    }
}
