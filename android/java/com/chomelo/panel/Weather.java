package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** Clima de la ciudad que escribe la persona, de open-meteo.com. Solo se envía esa ciudad. */
final class Weather {
    static String places = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=es&name=";
    static String forecast = "https://api.open-meteo.com/v1/forecast?current=temperature_2m,weather_code";

    private Weather() { }

    /** old: el anterior, para no buscar la ciudad otra vez. */
    static JSONObject now(String city, JSONObject old, long now) throws Exception {
        JSONObject out = old != null && city.equals(old.optString("city")) && old.has("lat")
                ? new JSONObject(old.toString()) : find(city);
        JSONObject current = get(forecast + "&latitude=" + out.getDouble("lat") + "&longitude="
                + out.getDouble("lon")).getJSONObject("current");
        return out.put("at", now).put("temp", current.getDouble("temperature_2m"))
                .put("sky", sky(current.getInt("weather_code")));
    }

    private static JSONObject find(String city) throws Exception {
        JSONArray found = get(places + URLEncoder.encode(city, "UTF-8")).optJSONArray("results");
        if (found == null || found.length() == 0) throw new Ssh.Failure("form", "No encontré esa ciudad");
        JSONObject f = found.getJSONObject(0);
        // Con dos decimales basta para el clima y no señala la casa de nadie.
        return new JSONObject().put("city", city).put("place", f.getString("name"))
                .put("lat", Math.round(f.getDouble("latitude") * 100) / 100.0)
                .put("lon", Math.round(f.getDouble("longitude") * 100) / 100.0);
    }

    /** Códigos de la Organización Meteorológica Mundial. */
    static String sky(int code) {
        return code >= 95 ? "storm" : code >= 51 && code != 85 && code != 86 ? "rain" : code >= 3 ? "cloud" : "clear";
    }

    private static JSONObject get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(6000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; out.size() < 65536 && (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return new JSONObject(out.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }
}
