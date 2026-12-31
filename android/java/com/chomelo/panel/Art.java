package com.chomelo.panel;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Carátulas e íconos. Cada una se pide una vez a su fuente oficial (PlayStation, Google Play o Spotify)
 * y queda en el teléfono; las que pone la persona salen de su galería.
 */
final class Art {
    private static final String STORE = "https://store.playstation.com/store/api/chihiro/00_09_000/";
    private static final int SIZE = 512;
    private static final Map<String, Long> missing = new ConcurrentHashMap<>();

    private Art() { }

    private static File file(Context context, String key) throws Exception {
        File dir = new File(context.getFilesDir(), "art");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("sin espacio");
        StringBuilder name = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(key.getBytes("UTF-8"))) name.append(String.format("%02x", b));
        // Las canciones son muchas y se vuelven a pedir; lo demás se conserva.
        return new File(dir, (key.startsWith("song:") ? "s-" : "k-") + name.substring(0, 40));
    }

    /** La imagen lista para la pantalla, o null si no hay. */
    static String page(Context context, String key) throws Exception {
        File file = file(context, key);
        if (!file.exists()) {
            Long last = missing.get(key);
            if (last != null && Local.now() - last < 600) return null;
            Bitmap picture = null;
            for (String shop : key.startsWith("title:") || key.startsWith("product:") ? SHOPS : new String[]{""}) {
                String url = address(key, shop);
                if (url != null) picture = fetch(url);
                if (picture != null) break;
            }
            if (picture == null) {
                missing.put(key, Local.now());
                return null;
            }
            store(file, picture, SIZE);
            if (key.startsWith("song:")) trim(file.getParentFile());
        }
        byte[] bytes = Files.readAllBytes(file.toPath());
        return "data:image/" + (bytes[0] == (byte) 0x89 ? "png" : "jpeg") + ";base64," + Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    /** La imagen guardada, para los widgets; null si no se ha bajado. */
    static Bitmap saved(Context context, String key) {
        try {
            return BitmapFactory.decodeFile(file(context, key).getPath());
        } catch (Exception e) {
            return null;
        }
    }

    /** Tiendas donde se pregunta, en orden. El idioma del teléfono no sirve: «español de Estados Unidos» no tiene tienda. */
    private static final String[] SHOPS = {"CO/es", "US/en"};

    private static String address(String key, String shop) throws Exception {
        String id = key.substring(key.indexOf(':') + 1);
        if (key.startsWith("title:") && id.matches("[A-Z]{4}\\d{5}(_\\d\\d)?")) {
            return STORE + "titlecontainer/" + shop + "/999/" + (id.length() == 9 ? id + "_00" : id)
                    + "/image?w=" + SIZE + "&h=" + SIZE;
        }
        if (key.startsWith("product:") && id.matches("[A-Z0-9]{6}-[A-Z]{4}\\d{5}_\\d\\d-[A-Z0-9]{16}")) {
            return STORE + "container/" + shop + "/999/" + id + "/image?w=" + SIZE + "&h=" + SIZE;
        }
        if (key.startsWith("app:") && id.matches("[A-Za-z]\\w*(\\.\\w+)+")) {
            return icon(text("https://play.google.com/store/apps/details?hl=es&id=" + id));
        }
        return key.startsWith("song:") && id.matches(Spotify.covers) ? id : null;
    }

    /** El ícono que publica la página de una app en Google Play. */
    static String icon(String page) {
        Matcher m = Pattern.compile("property=\"og:image\" content=\"(https://play-lh\\.googleusercontent\\.com/[^\"=]+)").matcher(page);
        return m.find() ? m.group(1) + "=s256" : null;
    }

    /** Juegos de la tienda con ese nombre: [{name, key}]. */
    static JSONArray find(String name) throws Exception {
        try {
            JSONArray found = new JSONArray();
            // Los signos confunden al buscador, y el subtítulo cambia de un país a otro.
            for (String words : new String[]{plain(name), plain(name.replaceAll(":.*", ""))}) {
                for (int i = 0; i < SHOPS.length && found.length() == 0 && !words.isEmpty(); i++) {
                    found = games(new JSONObject(text(STORE + "tumbler/" + SHOPS[i] + "/999/"
                            + URLEncoder.encode(words, "UTF-8").replace("+", "%20") + "?suggested_size=8&mode=game")));
                }
            }
            return found;
        } catch (IOException | org.json.JSONException e) {
            throw new Ssh.Failure("network", "La tienda de PlayStation no contestó. Prueba en un rato.");
        }
    }

    private static String plain(String name) {
        return name.replaceAll("[™®©]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static JSONArray games(JSONObject answer) throws Exception {
        JSONArray links = answer.getJSONArray("links");
        JSONArray out = new JSONArray();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < links.length() && out.length() < 9; i++) {
            JSONObject g = links.getJSONObject(i);
            if (!g.optString("top_category").equals("downloadable_game") || !seen.add(g.getString("id"))) continue;
            out.put(new JSONObject().put("name", g.getString("name").trim()).put("key", "product:" + g.getString("id")));
        }
        return out;
    }

    private static byte[] bytes(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        // Sin nada que identifique a la persona ni a su teléfono.
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        if (c.getResponseCode() != 200) throw new IOException("respuesta " + c.getResponseCode());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, n);
                if (out.size() > 8 << 20) throw new IOException("demasiado grande");
            }
        }
        return out.toByteArray();
    }

    private static String text(String url) throws IOException {
        return new String(bytes(url), "UTF-8");
    }

    private static Bitmap fetch(String url) {
        try {
            byte[] all = bytes(url);
            return BitmapFactory.decodeByteArray(all, 0, all.length);
        } catch (IOException e) {
            return null;
        }
    }

    private static Bitmap fit(Bitmap b, int size) {
        int large = Math.max(b.getWidth(), b.getHeight());
        return large <= size ? b : Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * size / large),
                Math.max(1, b.getHeight() * size / large), true);
    }

    private static void store(File file, Bitmap picture, int size) throws IOException {
        File part = new File(file.getPath() + ".part");
        try (FileOutputStream out = new FileOutputStream(part)) {
            fit(picture, size).compress(picture.hasAlpha() ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 86, out);
        }
        if (!part.renameTo(file)) throw new IOException("no se pudo guardar");
    }

    /** Deja las 300 carátulas de canciones más recientes. */
    private static void trim(File dir) {
        File[] all = dir.listFiles((d, n) -> n.startsWith("s-"));
        if (all == null || all.length < 340) return;
        java.util.Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = 300; i < all.length; i++) all[i].delete();
    }

    /** Una foto de la galería, ya derecha y sin sus datos de lugar. */
    static Bitmap read(Context context, Uri uri, int size) throws IOException {
        Bitmap b;
        if (Build.VERSION.SDK_INT >= 28) {
            b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), uri), (d, info, source) -> {
                int large = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                if (large > size) {
                    d.setTargetSize(Math.max(1, info.getSize().getWidth() * size / large),
                            Math.max(1, info.getSize().getHeight() * size / large));
                }
                d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        } else {
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                b = BitmapFactory.decodeStream(in);
            }
        }
        if (b == null) throw new IOException("esa imagen no se deja abrir");
        return fit(b, size);
    }

    /** Guarda una imagen de la persona con ese nombre; las del álbum llevan además una pequeña. */
    static void put(Context context, String key, Uri uri) throws Exception {
        boolean album = key.startsWith("album:");
        Bitmap picture = read(context, uri, album ? 1280 : SIZE);
        picture.setHasAlpha(false);
        store(file(context, key), picture, 1280);
        if (album) store(file(context, "thumb:" + key.substring(6)), picture, 320);
        missing.remove(key);
    }

    static void drop(Context context, String key) throws Exception {
        file(context, key).delete();
        if (key.startsWith("album:")) file(context, "thumb:" + key.substring(6)).delete();
    }

    static void clear(Context context) {
        File[] all = new File(context.getFilesDir(), "art").listFiles();
        for (int i = 0; all != null && i < all.length; i++) all[i].delete();
        missing.clear();
    }
}
