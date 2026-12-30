package com.chomelo.panel;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Hace lo que piden las reglas de la persona. Un paso que falla no detiene los demás. */
final class Acts {
    private Acts() { }

    static void run(Context context, List<JSONObject> actions) {
        for (JSONObject a : actions) {
            try {
                run(context, a.getString("act"), a.optString("arg"));
            } catch (Exception ignored) {
                // el TV apagado o sin música no debe impedir lo demás
            }
        }
    }

    private static void run(Context context, String act, String arg) throws Exception {
        Phone phone = Phone.get(context);
        switch (act) {
            case "play": case "pause": case "next": case "low": Music.order(context, act); break;
            case "tvon": phone.local.tv("on", ""); break;
            case "tvoff": phone.local.tv("off", ""); break;
            case "say": Voice.say(context, arg); break;
            case "note": Notices.house(context, new Home.Notice("Vigía", arg)); break;
            case "spot": {
                String[] spot = phone.home.spot(Local.now());
                if (spot != null) Notices.house(context, new Home.Notice("Ibas en " + spot[0], spot[1]));
                break;
            }
            case "todos": {
                List<String> left = pending(phone);
                if (!left.isEmpty()) {
                    Notices.house(context, new Home.Notice(left.size() == 1 ? "Tienes un pendiente"
                            : "Tienes " + left.size() + " pendientes", String.join(". ", left)));
                }
                break;
            }
            default: break;
        }
    }

    private static List<String> pending(Phone phone) throws Exception {
        List<String> left = new ArrayList<>();
        JSONArray all = phone.home.view(Local.now()).getJSONObject("lists").optJSONArray("todos");
        for (int i = 0; all != null && i < all.length(); i++) {
            if (!all.getJSONObject(i).optBoolean("done")) left.add(all.getJSONObject(i).getString("title"));
        }
        return left;
    }
}
