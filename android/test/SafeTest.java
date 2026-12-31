package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONObject;

/** Código de recuperación y caja fuerte: java -ea com.chomelo.panel.SafeTest */
public class SafeTest {
    static int bad;

    static final class Phone {
        final String[] disk = {null};
        final Api api = new Api(new Api.Store() {
            public String load() { return disk[0]; }
            public void save(String text) { disk[0] = text; }
        }, new byte[0], "");

        JSONObject call(String op, Object... pairs) throws Exception {
            JSONObject args = new JSONObject();
            for (int i = 0; i < pairs.length; i += 2) args.put((String) pairs[i], pairs[i + 1]);
            return new JSONObject(api.call(op, args.toString()));
        }
    }

    static void check(boolean ok, String name) {
        if (!ok) bad++;
        System.out.println((ok ? "OK    " : "FALLO ") + name);
    }

    static boolean ok(JSONObject answer) throws Exception {
        return answer.getBoolean("ok");
    }

    public static void main(String[] args) throws Exception {
        Phone p = new Phone();
        String first = "clave-de-antes", second = "clave-segunda", third = "clave-tercera";
        p.call("create", "name", "Ana", "password", first);
        check(!p.call("session").getJSONObject("data").getBoolean("paper"), "al principio no hay código");
        check(!ok(p.call("paper", "password", "otra-cosa-mala")), "crear el código pide la contraseña");
        String old = (String) new JSONObject(p.api.call("backup", new JSONObject().put("password", first).toString())).get("data");
        String gone = p.call("paper", "password", first).getJSONObject("data").getString("code");
        String code = p.call("paper", "password", first).getJSONObject("data").getString("code");
        check(code.length() == 23 && !p.disk[0].contains(code) && !p.disk[0].contains(Cloud.clean(code)), "el código no queda escrito");
        check(p.call("session").getJSONObject("data").getBoolean("paper"), "y se sabe que existe");

        check(p.call("box").getString("code").equals("box"), "la caja empieza cerrada");
        check(!ok(p.call("boxopen", "password", "otra-cosa-mala")) && !ok(p.call("boxsave", "name", "x", "secret", "y")), "sin contraseña no abre ni guarda");
        check(ok(p.call("boxopen", "password", first)), "abre con la contraseña");
        check(!ok(p.call("boxsave", "name", " ", "secret", "y")) && !ok(p.call("boxsave", "name", "x", "secret", " ")), "no guarda vacíos");
        p.call("boxsave", "name", "PSN", "secret", "aaa-111");
        JSONArray all = p.call("boxsave", "name", "IMEI", "secret", "bbb-222").getJSONArray("data");
        check(all.length() == 2 && all.getJSONObject(0).getString("name").equals("IMEI"), "guarda en la caja");
        all = p.call("boxdrop", "id", all.getJSONObject(0).getString("id")).getJSONArray("data");
        check(all.length() == 1 && all.getJSONObject(0).getString("secret").equals("aaa-111"), "borra de la caja");
        p.call("boxclose");
        check(!ok(p.call("box")), "se cierra");
        p.call("boxopen", "password", first);
        p.call("lock");
        p.call("unlock", "password", first);
        check(!ok(p.call("box")), "al bloquear también se cierra");
        String copy = p.call("backup", "password", first).getString("data");
        check(!copy.contains("aaa-111") && !copy.contains(Cloud.clean(code)), "la copia va cifrada");

        p.call("lock");
        check(!ok(p.call("rescue", "code", gone, "password", second)), "el código anterior ya no sirve");
        check(!ok(p.call("rescue", "code", "corto", "password", second)) && !ok(p.call("rescue", "code", code, "password", "123")), "revisa el código y la contraseña nueva");
        check(ok(p.call("rescue", "code", " " + code.toLowerCase().replace("-", " "), "password", second)), "con el código se pone otra contraseña");
        p.call("lock");
        check(!ok(p.call("unlock", "password", first)) && ok(p.call("unlock", "password", second)), "la de antes deja de servir");
        p.call("lock");
        for (int i = 0; i < 5; i++) p.call("rescue", "code", gone, "password", second);
        check(p.call("rescue", "code", code, "password", second).getString("code").equals("wait"), "tras cinco fallos hay que esperar");

        Phone q = new Phone();
        check(!ok(q.call("restorecode", "text", copy, "code", gone, "password", third)), "otro código no abre la copia");
        check(q.call("restorecode", "text", old, "code", code, "password", third).getString("error").contains("antes de crear"), "una copia vieja lo dice");
        check(!ok(q.call("restorecode", "text", "hola", "code", code, "password", third)), "un archivo cualquiera no");
        check(ok(q.call("restorecode", "text", copy, "code", code, "password", third)), "en otro teléfono el código abre la copia");
        q.call("lock");
        check(ok(q.call("unlock", "password", third)) && q.call("boxopen", "password", third).getJSONArray("data").getJSONObject(0).getString("secret").equals("aaa-111"), "con la caja y la contraseña nueva");
        check(q.call("session").getJSONObject("data").getBoolean("paper"), "y el código sigue sirviendo");
        Phone r = new Phone();
        check(ok(r.call("restore", "text", copy, "password", first)), "la copia también abre con su contraseña");
        if (bad > 0) throw new AssertionError(bad + " fallos");
    }
}
