package com.chomelo.panel;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Copia del perfil en un servidor propio. Va cifrada con una llave al azar, y esa llave viaja
 * dos veces: cerrada con la contraseña y cerrada con el código de papel.
 */
final class Cloud {
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    /** Solo las pruebas aceptan direcciones sin cifrar. */
    static String scheme = "https";

    private Cloud() { }

    static String paper() {
        SecureRandom random = new SecureRandom();
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            if (i > 0 && i % 5 == 0) code.append('-');
            code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
        }
        return code.toString();
    }

    static String clean(String paper) {
        return paper.toUpperCase().replaceAll("[^A-Z0-9]", "");
    }

    /** Lo que se recuerda en el teléfono para poder actualizar la copia. */
    static JSONObject setup(int server, String password, String paper) throws Exception {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        String text = Base64.getEncoder().encodeToString(key);
        return seal(new JSONObject().put("server", server).put("key", text)
                .put("byCode", Secrets.encrypt(text, clean(paper))), password);
    }

    static JSONObject seal(JSONObject cloud, String password) throws Exception {
        JSONObject hash = Secrets.hash(password);
        return cloud.put("salt", hash.getString("salt")).put("token", hex(hash.getString("hash")))
                .put("byPassword", Secrets.encrypt(cloud.getString("key"), password)).put("dirty", true);
    }

    private static String hex(String base64) {
        StringBuilder out = new StringBuilder();
        for (byte b : Base64.getDecoder().decode(base64)) out.append(String.format("%02x", b));
        return out.toString();
    }

    static String token(String password, String salt) throws Exception {
        return hex(Secrets.hash(password, salt));
    }

    static JSONObject post(String url, String action, JSONObject data) throws Exception {
        if (!url.matches(scheme + "://[A-Za-z0-9.-]+(:\\d+)?/vigia/")) {
            throw new Ssh.Failure("form", "El enlace no es válido. Ejemplo: https://203-0-113-10.sslip.io/vigia/");
        }
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url + "api/" + action).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(40000);
            c.setInstanceFollowRedirects(false);
            c.setDoOutput(true);
            c.setRequestProperty("X-Vigia", "1");
            c.setRequestProperty("Content-Type", "application/json");
            c.getOutputStream().write(data.toString().getBytes(StandardCharsets.UTF_8));
            InputStream in = c.getResponseCode() < 400 ? c.getInputStream() : c.getErrorStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; in != null && (n = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, n);
                if (out.size() > 4 << 20) throw new IOException("respuesta enorme");
            }
            JSONObject answer = new JSONObject(out.toString("UTF-8"));
            if (!answer.getBoolean("ok")) throw new Ssh.Failure("server", answer.getString("error"));
            return answer.getJSONObject("data");
        } catch (IOException | org.json.JSONException e) {
            throw new Ssh.Failure("network", "No pude entrar a tu nube. Revisa el enlace y tu internet.");
        }
    }
}
