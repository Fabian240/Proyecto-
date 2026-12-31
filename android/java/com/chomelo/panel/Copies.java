package com.chomelo.panel;

import android.content.Context;
import android.net.Uri;

import org.json.JSONObject;

import java.io.OutputStream;

/** Copia cifrada diaria en el archivo que escogió la persona (puede estar en su Google Drive). */
final class Copies {
    private Copies() { }

    private static Vault vault(Context context) {
        return new Vault(context, "copies");
    }

    static void set(Context context, String uri, String password) throws Exception {
        vault(context).save(new JSONObject().put("uri", uri).put("password", password).toString());
        write(context);
    }

    /** Tras cambiar la contraseña del perfil: sin esto, la copia de cada día fallaría. */
    static void password(Context context, String fresh) throws Exception {
        String text = vault(context).load();
        if (text != null) set(context, new JSONObject(text).getString("uri"), fresh);
    }

    /** Copia ya, si está encendida: para que un código nuevo quede también en el archivo. */
    static void refresh(Context context) throws Exception {
        if (last(context) != -1) write(context);
    }

    static void forget(Context context) {
        context.getSharedPreferences("copies", Context.MODE_PRIVATE).edit().clear().apply();
    }

    /** Segundos de la última copia, 0 si aún no hay, -1 si está apagada, -2 si la última falló. */
    static long last(Context context) {
        if (vault(context).load() == null) return -1;
        return context.getSharedPreferences("copies", Context.MODE_PRIVATE).getLong("at", 0);
    }

    static void daily(Context context) {
        long at = last(context);
        if (at == -1 || at > 0 && Local.now() - at < 86400) return;
        try {
            write(context);
        } catch (Exception e) {
            context.getSharedPreferences("copies", Context.MODE_PRIVATE).edit().putLong("at", -2).apply();
        }
    }

    private static void write(Context context) throws Exception {
        JSONObject saved = new JSONObject(vault(context).load());
        Phone phone = Phone.get(context);
        Api api = new Api(new Vault(context), new byte[0], "").with(phone.home, phone.local);
        api.openForAlerts();
        JSONObject answer = new JSONObject(api.call("backup",
                new JSONObject().put("password", saved.getString("password")).toString()));
        if (!answer.getBoolean("ok")) throw new Ssh.Failure("form", answer.getString("error"));
        try (OutputStream out = context.getContentResolver().openOutputStream(Uri.parse(saved.getString("uri")), "wt")) {
            out.write(answer.getString("data").getBytes("UTF-8"));
        }
        context.getSharedPreferences("copies", Context.MODE_PRIVATE).edit().putLong("at", Local.now()).apply();
    }
}
