package com.chomelo.panel;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Random;

/**
 * El paisaje de Vigía: el cielo sigue la hora, la torre se enciende con la consola, llega la
 * tormenta sin internet y cada juego deja un lugar en las colinas. Todo son dibujos propios.
 */
final class Scene {
    private static final int GROUND = 0xFF120E17;
    /** Hora, cinco colores del cielo de arriba abajo y tres de las colinas de atrás adelante. */
    private static final int[][] HOURS = {
            {0, 0xFF0B0D1E, 0xFF14183A, 0xFF23264F, 0xFF383362, 0xFF4B3F70, 0xFF2C2A54, 0xFF211E43, 0xFF191631},
            {4, 0xFF0B0D1E, 0xFF14183A, 0xFF23264F, 0xFF383362, 0xFF4B3F70, 0xFF2C2A54, 0xFF211E43, 0xFF191631},
            {6, 0xFF16223F, 0xFF2F4A72, 0xFF6A6F92, 0xFFB79AA0, 0xFFEEB49A, 0xFF6D6D8F, 0xFF3F4A6C, 0xFF222A45},
            {9, 0xFF173F63, 0xFF2B6488, 0xFF4F8BA5, 0xFF8BB5B8, 0xFFC9CFAE, 0xFF6B979A, 0xFF3F6E70, 0xFF24484C},
            {15, 0xFF173F63, 0xFF2B6488, 0xFF4F8BA5, 0xFF8BB5B8, 0xFFD6CFA6, 0xFF6B979A, 0xFF3F6E70, 0xFF24484C},
            {18, 0xFF1A1028, 0xFF4A1C3C, 0xFFB23C35, 0xFFF08A4B, 0xFFF9B56B, 0xFFA23A38, 0xFF642434, 0xFF35172A},
            {20, 0xFF120F26, 0xFF241A40, 0xFF43285A, 0xFF6B3C66, 0xFF8C5468, 0xFF46305C, 0xFF2D2145, 0xFF1E1831},
            {22, 0xFF0B0D1E, 0xFF14183A, 0xFF23264F, 0xFF383362, 0xFF4B3F70, 0xFF2C2A54, 0xFF211E43, 0xFF191631},
            {24, 0xFF0B0D1E, 0xFF14183A, 0xFF23264F, 0xFF383362, 0xFF4B3F70, 0xFF2C2A54, 0xFF211E43, 0xFF191631}};
    private static final int[] STORM = {0, 0xFF0C0D14, 0xFF171922, 0xFF242731, 0xFF343843, 0xFF454A55,
            0xFF2B2F39, 0xFF20232C, 0xFF181A22};
    private static final int[] CLOUDY = {0, 0xFF1A2530, 0xFF2C3A46, 0xFF43535E, 0xFF62717A, 0xFF7F8A8D,
            0xFF4B5A62, 0xFF344149, 0xFF222B33};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int[] colors = new int[9];
    private boolean on;
    private boolean down;
    private String sky = "clear";
    private String[] names = new String[0];
    private long[] minutes = new long[0];
    private int goals;

    void set(JSONObject state) {
        on = state.optBoolean("on");
        down = state.optBoolean("down");
        sky = state.optString("sky", "clear");
        goals = state.optInt("goals");
        JSONArray world = state.optJSONArray("world");
        int count = world == null ? 0 : world.length();
        String[] some = new String[count];
        long[] times = new long[count];
        for (int i = 0; i < count; i++) {
            some[i] = world.optJSONArray(i).optString(0);
            times[i] = world.optJSONArray(i).optLong(1);
        }
        names = some;
        minutes = times;
    }

    private static int mix(int a, int b, float part) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int x = a >>> shift & 255;
            int y = b >>> shift & 255;
            out |= Math.round(x + (y - x) * part) << shift;
        }
        return out;
    }

    private static int fade(int color, float alpha) {
        return color & 0xFFFFFF | Math.round((color >>> 24) * Math.max(0, Math.min(1, alpha))) << 24;
    }

    private void palette(float hour) {
        int i = 0;
        while (i < HOURS.length - 2 && hour >= HOURS[i + 1][0]) i++;
        float part = (hour - HOURS[i][0]) / (HOURS[i + 1][0] - HOURS[i][0]);
        for (int k = 1; k < 9; k++) {
            int color = mix(HOURS[i][k], HOURS[i + 1][k], part);
            if (down || sky.equals("storm")) color = mix(color, STORM[k], 0.85f);
            else if (!sky.equals("clear")) color = mix(color, CLOUDY[k], hour < 5 || hour > 20 ? 0.35f : 0.65f);
            colors[k] = color;
        }
    }

    /** Color más alto del cielo a esa hora. */
    int top(float hour) {
        palette(hour);
        return colors[1];
    }

    private void fill(int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    private void stroke(int color, float width) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
    }

    private static float hill(int layer, float x, float u) {
        double k = x / u;
        double a = 1.7 + layer * 2.3;
        return (float) (.55 * Math.sin(k / (95 - layer * 8) + a) + .3 * Math.sin(k / 37 + a * 1.9)
                + .15 * Math.sin(k / 13 + a * 2));
    }

    /**
     * hour: de 0 a 24. time: segundos, para el movimiento. horizon: a qué altura empieza la tierra.
     */
    void draw(Canvas c, int w, int h, float hour, double time, float horizon) {
        palette(hour);
        boolean storm = down || sky.equals("storm");
        float u = Math.min(w / 400f, h / 420f); // unidad: un paisaje de 400 de ancho
        float ground = h * horizon;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        paint.setShader(new LinearGradient(0, 0, 0, ground + 30 * u, new int[]{colors[1], colors[2], colors[3],
                colors[4], colors[5]}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);

        boolean night = hour < 5.5f || hour > 18.8f;
        if (night && !storm) {
            Random r = new Random(11);
            int count = Math.round(w / u / 5);
            for (int i = 0; i < count; i++) {
                float x = r.nextFloat() * w;
                float y = r.nextFloat() * ground * .75f;
                double shine = .28 + .2 * Math.sin(time * (.4 + r.nextFloat()) + i);
                fill(fade(0xFFFFFFFF, (float) shine * (sky.equals("clear") ? 1 : .35f)));
                c.drawCircle(x, y, (.6f + r.nextFloat()) * u, paint);
            }
        }
        light(c, w, u, ground, hour, night, storm);
        if (!sky.equals("clear") || storm) clouds(c, w, u, ground, time);
        if (storm) {
            double t = time % 11; // un relámpago suave cada once segundos
            if (t < .5) {
                fill(fade(0xFFDDE4FF, (float) (.22 * (1 - t / .5))));
                c.drawRect(0, 0, w, ground, paint);
            }
        }
        for (int layer = 0; layer < 4; layer++) {
            float base = ground + (layer * 40 + (layer == 3 ? 24 : 0)) * u;
            float amp = (32 - layer * 4) * u;
            int color = layer == 3 ? GROUND : colors[6 + layer];
            path.rewind();
            path.moveTo(0, h);
            for (float x = 0; x < w + 5 * u; x += 5 * u) path.lineTo(x, base - amp * hill(layer, x, u));
            path.lineTo(w, h);
            path.close();
            if (layer == 1 || layer == 2) world(c, w, u, layer, base, amp, color, night || storm);
            if (layer == 2) tower(c, w, u, base, amp, color, hour, time, night, storm);
            fill(color);
            c.drawPath(path, paint);
            if (layer == 2) keeper(c, w, u, base, amp, hour, time, storm);
        }
        if (sky.equals("rain") || storm) {
            stroke(0x40CFE0F5, 1.2f * u);
            Random r = new Random(5);
            for (int i = 0; i < 70; i++) {
                float speed = 260 + r.nextFloat() * 160;
                float x = r.nextFloat() * (w + 60 * u);
                float y = (float) ((r.nextFloat() * h + time * speed * u) % (ground + 110 * u));
                c.drawLine(x, y, x - 4 * u, y + 15 * u, paint);
            }
        }
    }

    private void light(Canvas c, int w, float u, float ground, float hour, boolean night, boolean storm) {
        if (storm) return;
        // El sol cruza de 5:30 a 18:48; la luna, la noche entera.
        float part = night ? ((hour + 24 - 18.8f) % 24) / 10.7f : (hour - 5.5f) / 13.3f;
        float x = w * (w > 440 * u ? .58f + .32f * part : .12f + .76f * part); // apaisado, a la izquierda va el texto
        float y = ground - (float) Math.sin(Math.PI * part) * Math.min(ground * .62f, 260 * u) + 4 * u;
        float r = (night ? 20 : 34) * u;
        int color = night ? 0xFFF6EAD2 : mix(0xFFFFCF8F, 0xFFFFF0CC, (float) Math.sin(Math.PI * part));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        paint.setShader(new RadialGradient(x, y, r * 4, fade(color, night ? .16f : .34f), fade(color, 0), Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r * 4, paint);
        fill(fade(color, sky.equals("clear") ? 1 : .55f));
        if (night) {
            path.rewind();
            path.addCircle(x, y, r, Path.Direction.CW);
            Path bite = new Path();
            bite.addCircle(x - r * .42f, y - r * .18f, r * .9f, Path.Direction.CW);
            path.op(bite, Path.Op.DIFFERENCE);
            c.drawPath(path, paint);
        } else {
            c.drawCircle(x, y, r, paint);
        }
    }

    private void clouds(Canvas c, int w, float u, float ground, double time) {
        Random r = new Random(3);
        for (int i = 0; i < 6; i++) {
            float size = (34 + r.nextFloat() * 30) * u;
            float speed = (3 + r.nextFloat() * 4) * u;
            float x = (float) ((r.nextFloat() * w + time * speed) % (w + size * 5)) - size * 2.5f;
            float y = ground * (.12f + .5f * r.nextFloat());
            fill(fade(mix(colors[4], 0xFFFFFFFF, down ? 0 : .12f), .5f));
            path.rewind();
            path.addCircle(x, y, size * .62f, Path.Direction.CW);
            path.addCircle(x + size * .7f, y - size * .28f, size * .78f, Path.Direction.CW);
            path.addCircle(x + size * 1.5f, y, size * .6f, Path.Direction.CW);
            path.addRoundRect(x - size * .6f, y - size * .1f, x + size * 2.1f, y + size * .6f, size * .35f,
                    size * .35f, Path.Direction.CW);
            c.drawPath(path, paint);
        }
    }

    // ---------- La torre y el farero ----------

    private float towerX(int w) {
        return w * .19f;
    }

    private void tower(Canvas c, int w, float u, float base, float amp, int color, float hour, double time,
                       boolean night, boolean storm) {
        float x = towerX(w);
        float y = base - amp * hill(2, x, u) + 6 * u;
        boolean lit = on && !down;
        float top = y - 76 * u;
        if (lit) {
            // El haz gira despacio, como un faro de verdad.
            float turn = (float) Math.sin(time * .35);
            float reach = 330 * u * turn;
            float spread = (18 + 26 * Math.abs(turn)) * u;
            path.rewind();
            path.moveTo(x, top + 8 * u);
            path.lineTo(x + reach, top - 40 * u - spread);
            path.lineTo(x + reach, top - 40 * u + spread);
            path.close();
            Path beam = new Path(path);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            paint.setShader(new RadialGradient(x, top, 330 * u, night || storm ? 0x4DFFD9A0 : 0x33FFD9A0, 0x00FFD9A0,
                    Shader.TileMode.CLAMP));
            c.drawPath(beam, paint);
        }
        int body = mix(color, 0xFF000000, .12f);
        fill(body);
        path.rewind();
        path.moveTo(x - 15 * u, y + 30 * u);
        path.lineTo(x - 9 * u, y - 52 * u);
        path.lineTo(x + 9 * u, y - 52 * u);
        path.lineTo(x + 15 * u, y + 30 * u);
        path.close();
        Path shape = new Path(path);
        c.drawPath(shape, paint);
        c.drawRect(x - 15 * u, y - 57 * u, x + 15 * u, y - 52 * u, paint);
        c.drawRect(x - 9 * u, y - 75 * u, x + 9 * u, y - 57 * u, paint);
        path.rewind();
        path.moveTo(x - 14 * u, y - 74 * u);
        path.lineTo(x, y - 88 * u);
        path.lineTo(x + 14 * u, y - 74 * u);
        path.close();
        c.drawPath(new Path(path), paint);
        int glass = lit ? 0xFFFFD9A0 : down ? 0xFF2A2C36 : fade(0xFFFFD9A0, .3f);
        if (lit) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            paint.setShader(new RadialGradient(x, y - 66 * u, 42 * u, 0x66FFD9A0, 0x00FFD9A0, Shader.TileMode.CLAMP));
            c.drawCircle(x, y - 66 * u, 42 * u, paint);
        }
        fill(glass);
        c.drawRect(x - 6 * u, y - 71 * u, x + 6 * u, y - 61 * u, paint);
        boolean awake = on || hour >= 6 && hour < 23;
        fill(!down && awake && night ? 0xFFFFC277 : mix(body, 0xFFFFFFFF, .12f));
        c.drawRoundRect(x - 3 * u, y - 34 * u, x + 3 * u, y - 25 * u, 2 * u, 2 * u, paint);
        for (int i = 0; i < Math.min(5, goals); i++) { // una bandera por cada reto cumplido
            float fx = x + (22 + i * 7) * u;
            float fy = base - amp * hill(2, fx, u);
            stroke(mix(color, 0xFFFFFFFF, .35f), 1.2f * u);
            c.drawLine(fx, fy + 3 * u, fx, fy - 13 * u, paint);
            fill(0xFFFFB473);
            path.rewind();
            path.moveTo(fx, fy - 13 * u);
            path.lineTo(fx + 7 * u, fy - 10 * u);
            path.lineTo(fx, fy - 7 * u);
            path.close();
            c.drawPath(new Path(path), paint);
        }
        // La colina se dibuja después: hay que dejar su silueta como estaba.
        path.rewind();
        path.moveTo(0, c.getHeight());
        for (float k = 0; k < w + 5 * u; k += 5 * u) path.lineTo(k, base - amp * hill(2, k, u));
        path.lineTo(w, c.getHeight());
        path.close();
    }

    private void keeper(Canvas c, int w, float u, float base, float amp, float hour, double time, boolean storm) {
        int coat = 0xFFE07A4A;
        int skin = 0xFFF0C9A0;
        float home = towerX(w) + 30 * u + Math.min(5, goals) * 7 * u;
        if (down) { // sale con su linterna a revisar
            float x = home + (float) (12 + 14 * Math.sin(time * .4)) * u;
            float y = base - amp * hill(2, x, u);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            paint.setShader(new RadialGradient(x + 9 * u, y - 9 * u, 34 * u, 0x88FFD9A0, 0x00FFD9A0, Shader.TileMode.CLAMP));
            c.drawCircle(x + 9 * u, y - 9 * u, 34 * u, paint);
            person(c, x, y, u, coat, skin, false);
            stroke(coat, 2.4f * u);
            c.drawLine(x + 2 * u, y - 12 * u, x + 8 * u, y - 11 * u, paint);
            fill(0xFFFFE3B5);
            c.drawCircle(x + 9 * u, y - 9 * u, 2.4f * u, paint);
        } else if (on) { // sentado jugando, con la luz de la pantalla en la cara
            float x = home;
            float y = base - amp * hill(2, x, u);
            float glow = (float) (.34 + .08 * Math.sin(time * 2.1));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            paint.setShader(new RadialGradient(x + 15 * u, y - 9 * u, 26 * u, fade(0xFF8FC7FF, glow), 0x008FC7FF, Shader.TileMode.CLAMP));
            c.drawCircle(x + 15 * u, y - 9 * u, 26 * u, paint);
            person(c, x, y, u, coat, skin, true);
            fill(0xFF1B1822);
            c.drawRoundRect(x + 15 * u, y - 15 * u, x + 18 * u, y, u, u, paint);
            fill(0xFFB9DCFF);
            c.drawRect(x + 14 * u, y - 14 * u, x + 15.4f * u, y - 3 * u, paint);
        } else if (hour >= 6 && hour < 23 && !storm) {
            float x = home + (float) (16 * Math.sin(time * .12)) * u;
            person(c, x, base - amp * hill(2, x, u), u, coat, skin, false);
        } else if (hour < 6 || hour >= 23) { // dormido en la torre
            paint.setTextSize(11 * u);
            for (int i = 0; i < 3; i++) {
                double step = (time * .35 + i / 3.0) % 1;
                fill(fade(0xFFF6EFE9, (float) (.75 * Math.sin(Math.PI * step))));
                float x = towerX(w) + (13 + (float) step * 16) * u;
                c.drawText("z", x, base - amp * hill(2, towerX(w), u) - (24 + (float) step * 26) * u, paint);
            }
        }
    }

    private void person(Canvas c, float x, float y, float u, int coat, int skin, boolean sitting) {
        float low = sitting ? 6 : 0;
        stroke(0xFF2A2433, 2.4f * u);
        if (sitting) {
            c.drawLine(x, y - 3 * u, x + 7 * u, y - 4 * u, paint);
            c.drawLine(x + 7 * u, y - 4 * u, x + 7 * u, y, paint);
        } else {
            c.drawLine(x - 1.8f * u, y - 6 * u, x - 2 * u, y, paint);
            c.drawLine(x + 1.8f * u, y - 6 * u, x + 2 * u, y, paint);
        }
        fill(coat);
        c.drawRoundRect(x - 4 * u, y - (17 - low) * u, x + 4 * u, y - (5 - low / 2) * u, 3 * u, 3 * u, paint);
        fill(skin);
        c.drawCircle(x, y - (20.5f - low) * u, 3.4f * u, paint);
        fill(0xFF3B5B78);
        c.drawRoundRect(x - 4 * u, y - (25.5f - low) * u, x + 4 * u, y - (21.4f - low) * u, 2 * u, 2 * u, paint);
        c.drawRect(x + 2 * u, y - (22.6f - low) * u, x + 6 * u, y - (21.4f - low) * u, paint);
        if (sitting) {
            stroke(coat, 2.2f * u);
            c.drawLine(x + u, y - 8 * u, x + 7 * u, y - 7 * u, paint);
        }
    }

    // ---------- Los lugares de los juegos ----------

    private static final String[][] PLACES = {{"red dead|horizon|far cry|assassin|days gone", "camp"},
            {"uncharted|tomb|god of war|shadow of|last of us", "ruins"},
            {"watch|grand theft|gta|spider|cyberpunk|sleeping|infamous", "city"},
            {"duty|battlefield|warzone|rainbow|counter|fortnite|apex|metal gear", "bunker"},
            {"fifa|football|futbol|fútbol|efootball|pes |rocket league|nba|fc 2|ufl", "stadium"},
            {"witcher|elden|souls|skyrim|bloodborne|medi", "castle"},
            {"sea of|black flag|subnautica|ark", "ship"}};
    private static final String[] KINDS = {"camp", "ruins", "city", "castle", "ship", "tree"};

    static String place(String game) {
        String name = game.toLowerCase();
        for (String[] p : PLACES) {
            for (String word : p[0].split("\\|")) if (name.contains(word)) return p[1];
        }
        return KINDS[Math.abs(name.hashCode() % KINDS.length)];
    }

    private void world(Canvas c, int w, float u, int layer, float base, float amp, int color, boolean lights) {
        Path hill = new Path(path);
        float[] spots = {.52f, .82f, .68f, .4f, .93f, .6f};
        for (int i = 0; i < names.length; i++) {
            if (i % 2 == layer % 2) continue; // la mitad en cada colina
            float x = w * spots[i];
            float y = Float.MAX_VALUE; // sobre el punto más alto bajo el lugar, para que no quede enterrado
            for (int k = -14; k <= 14; k += 7) y = Math.min(y, base - amp * hill(layer, x + k * u, u) + 4 * u);
            // Crece con las horas: de una hora a cien.
            float size = (float) (.95 + .5 * Math.min(1, Math.log10(1 + minutes[i] / 60.0) / 2)) * u;
            thing(c, place(names[i]), x, y, size, mix(color, 0xFFFFFFFF, .07f), lights);
        }
        path.set(hill);
    }

    private void box(Canvas c, float l, float t, float r, float b) {
        c.drawRect(l, t, r, b, paint);
    }

    private void thing(Canvas c, String kind, float x, float y, float s, int color, boolean lights) {
        int lamp = lights ? 0xFFFFC277 : mix(color, 0xFF000000, .3f);
        path.rewind();
        fill(color);
        switch (kind) {
            case "camp":
                path.moveTo(x - 16 * s, y);
                path.lineTo(x - 3 * s, y - 20 * s);
                path.lineTo(x + 10 * s, y);
                path.close();
                c.drawPath(path, paint);
                fill(mix(color, 0xFF000000, .35f));
                path.rewind();
                path.moveTo(x - 7 * s, y);
                path.lineTo(x - 3 * s, y - 12 * s);
                path.lineTo(x + s, y);
                path.close();
                c.drawPath(path, paint);
                fill(0xFFFF9A4D);
                path.rewind();
                path.moveTo(x + 15 * s, y);
                path.quadTo(x + 14 * s, y - 5 * s, x + 18 * s, y - 10 * s);
                path.quadTo(x + 22 * s, y - 5 * s, x + 21 * s, y);
                path.close();
                c.drawPath(path, paint);
                break;
            case "ruins":
                for (int i = 0; i < 4; i++) {
                    float height = new float[]{26, 18, 26, 11}[i];
                    box(c, x + (i * 11 - 20) * s, y - height * s, x + (i * 11 - 15) * s, y);
                }
                box(c, x - 23 * s, y - 31 * s, x - 6 * s, y - 26 * s);
                box(c, x - 24 * s, y - 3 * s, x + 22 * s, y + s);
                break;
            case "city":
                for (int i = 0; i < 5; i++) {
                    float height = new float[]{24, 40, 30, 46, 20}[i];
                    fill(mix(color, 0xFF000000, i % 2 * .15f));
                    box(c, x + (i * 10 - 25) * s, y - height * s, x + (i * 10 - 16) * s, y + 2 * s);
                    fill(lamp);
                    for (int k = 0; k < height / 10 - 1; k++) {
                        if ((i + k) % 3 != 0) box(c, x + (i * 10 - 22) * s, y - (height - 5 - k * 9) * s, x + (i * 10 - 19) * s, y - (height - 9 - k * 9) * s);
                    }
                }
                break;
            case "bunker":
                c.drawRoundRect(x - 20 * s, y - 13 * s, x + 16 * s, y + 5 * s, 9 * s, 9 * s, paint);
                fill(lamp);
                box(c, x - 13 * s, y - 8 * s, x + s, y - 5 * s);
                stroke(color, 1.6f * s);
                c.drawLine(x + 10 * s, y - 10 * s, x + 10 * s, y - 34 * s, paint);
                fill(0xFFD9604A);
                box(c, x + 10 * s, y - 34 * s, x + 23 * s, y - 26 * s);
                break;
            case "stadium":
                path.moveTo(x - 28 * s, y);
                path.lineTo(x - 24 * s, y - 15 * s);
                path.quadTo(x, y - 7 * s, x + 24 * s, y - 15 * s);
                path.lineTo(x + 28 * s, y);
                path.close();
                c.drawPath(path, paint);
                for (int side = -1; side <= 1; side += 2) {
                    stroke(color, 1.6f * s);
                    c.drawLine(x + side * 25 * s, y, x + side * 25 * s, y - 32 * s, paint);
                    fill(lights ? 0xFFFFF3D6 : mix(color, 0xFFFFFFFF, .3f));
                    box(c, x + (side * 25 - 5) * s, y - 36 * s, x + (side * 25 + 5) * s, y - 31 * s);
                }
                break;
            case "castle":
                box(c, x - 18 * s, y - 17 * s, x + 18 * s, y);
                for (int i = -1; i <= 1; i++) {
                    float height = i == 0 ? 34 : 25;
                    box(c, x + (i * 16 - 6) * s, y - height * s, x + (i * 16 + 6) * s, y);
                    path.rewind();
                    path.moveTo(x + (i * 16 - 8) * s, y - height * s);
                    path.lineTo(x + i * 16 * s, y - (height + 11) * s);
                    path.lineTo(x + (i * 16 + 8) * s, y - height * s);
                    path.close();
                    c.drawPath(path, paint);
                }
                fill(lamp);
                box(c, x - 2 * s, y - 28 * s, x + 2 * s, y - 22 * s);
                break;
            case "ship":
                path.moveTo(x - 24 * s, y - 9 * s);
                path.lineTo(x + 24 * s, y - 9 * s);
                path.lineTo(x + 16 * s, y + 3 * s);
                path.lineTo(x - 17 * s, y + 3 * s);
                path.close();
                c.drawPath(path, paint);
                stroke(color, 2 * s);
                c.drawLine(x, y - 9 * s, x, y - 41 * s, paint);
                fill(mix(color, 0xFFFFFFFF, .25f));
                path.rewind();
                path.moveTo(x + 2 * s, y - 39 * s);
                path.quadTo(x + 22 * s, y - 27 * s, x + 2 * s, y - 13 * s);
                path.close();
                c.drawPath(path, paint);
                break;
            default:
                for (int i = 0; i < 3; i++) {
                    float dx = (i * 14 - 14) * s;
                    float height = (i == 1 ? 34 : 25) * s;
                    path.rewind();
                    path.moveTo(x + dx - 8 * s, y);
                    path.lineTo(x + dx, y - height);
                    path.lineTo(x + dx + 8 * s, y);
                    path.close();
                    c.drawPath(path, paint);
                }
        }
    }
}
