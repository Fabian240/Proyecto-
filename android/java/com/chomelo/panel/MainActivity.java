package com.chomelo.panel;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.res.Configuration;
import android.content.ClipboardManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** La pantalla es assets/index.html; aquí solo se conecta con el teléfono y con Api. */
public class MainActivity extends Activity {
    private static final long LOCK_MS = 60 * 1000;
    private static final int SAVE = 1;
    private static final int OPEN = 2;
    private static final int LISTEN = 3;
    private static final int COPY = 4;
    private static final int PICTURE = 5;
    private static final int SEND = 6;
    private static final int MIC = 7;
    /** Lo que se consulta a cada momento: no hace falta repintar los widgets cada vez. */
    private static final String QUIET = "home:(live|pulse|tv|home|playstation)";

    private final ExecutorService checks = Executors.newFixedThreadPool(3);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService lan = Executors.newFixedThreadPool(2);
    private final ExecutorService beat = Executors.newFixedThreadPool(2);
    private final ExecutorService tv = Executors.newSingleThreadExecutor();
    private final ExecutorService art = Executors.newFixedThreadPool(3);
    private final Ear ear = new Ear();
    private int micFor; // quién espera el permiso del micrófono
    private boolean keys; // los botones de volumen mueven el TV
    private Uri shared; // la foto o el video que llegó por «Compartir»
    private WebView web;
    private Api api;
    private long left; // cuándo se dejó de ver la app
    private int fileRequest;
    private String fileText;
    private FrameLayout page;
    private boolean board;
    private JSONObject pending; // a dónde ir cuando se entre

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            api = new Api(new Vault(this), asset("server.tar.gz"),
                    new String(asset("server.version"), "UTF-8").trim());
            api.with(Phone.get(this).home, Phone.get(this).local);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        // Que el contenido no se vea en la lista de apps recientes.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        web = new WebView(this);
        page = new FrameLayout(this);
        page.addView(web);
        setContentView(page);
        look(getPreferences(MODE_PRIVATE).getString("theme", "dark"));
        take(getIntent());
        WatchService.unquiet(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setTextZoom(Math.min(130, settings.getTextZoom()));
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // Nunca sale de la página de la app.
                return !request.getUrl().toString().startsWith("file:///android_asset/");
            }
        });
        web.addJavascriptInterface(new Bridge(), "Native");
        web.loadUrl("file:///android_asset/index.html");
    }

    /** Color de las barras del teléfono según la apariencia elegida. */
    private void look(String theme) {
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        boolean dark = theme.equals("dark") || theme.equals("auto") && night;
        int page = dark ? 0xFF0C0D0F : 0xFFF7F7F5;
        getWindow().setStatusBarColor(page);
        getWindow().setNavigationBarColor(page);
        web.setBackgroundColor(page);
        this.page.setBackgroundColor(page);
        web.setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (!board) look(getPreferences(MODE_PRIVATE).getString("theme", "dark"));
    }

    private byte[] asset(String name) throws IOException {
        try (InputStream in = getAssets().open(name)) {
            return read(in);
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        for (int n; (n = in.read(buffer)) > 0; ) {
            out.write(buffer, 0, n);
            if (out.size() > 4 << 20) throw new IOException("Archivo demasiado grande");
        }
        return out.toByteArray();
    }

    private static String result(Object data) {
        try {
            return new JSONObject().put("ok", true).put("data", data).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String error(String code, String text) {
        try {
            return new JSONObject().put("ok", false).put("code", code).put("error", text).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean hasFingerprint() {
        if (Build.VERSION.SDK_INT < 29) return false;
        BiometricManager manager = getSystemService(BiometricManager.class);
        return manager != null && manager.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
    }

    @Override
    protected void onStop() {
        super.onStop();
        hush();
        left = SystemClock.elapsedRealtime();
    }

    /** Deja de escuchar. La pantalla vuelve a pedirlo si sigue abierta. */
    private void hush() {
        ear.stop();
        js("window.onHush&&onHush()");
    }

    private void listenRoom(int id) {
        try {
            ear.start((level, tones) -> {
                StringBuilder all = new StringBuilder();
                for (int t : tones) all.append(all.length() == 0 ? "" : ",").append(t);
                runOnUiThread(() -> js("window.onMic&&onMic(" + level + ",[" + all + "])"));
            });
            answer(id, result(JSONObject.NULL));
        } catch (Ssh.Failure e) {
            answer(id, error(e.code, e.getMessage()));
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Mirar el router es seguir dentro de Vigía.
        left = left == 0 ? 0 : Math.max(left, RouterActivity.left);
        if (left > 0 && SystemClock.elapsedRealtime() - left > LOCK_MS) {
            api.lock();
            web.evaluateJavascript("window.onLock&&onLock()", null);
        } else if (left > 0) {
            js("window.onRouter&&onRouter()");
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        final int id = fileRequest;
        if (code == LISTEN) {
            java.util.ArrayList<String> heard = data == null ? null
                    : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            answer(id, heard == null || heard.isEmpty() ? error("cancel", "") : result(heard.get(0)));
            return;
        }
        final String text = fileText;
        fileText = null;
        if (result != RESULT_OK || data == null || data.getData() == null) {
            answer(id, error("cancel", ""));
            return;
        }
        final Uri uri = data.getData();
        if (code == SEND) {
            send(id, uri);
            return;
        }
        worker.execute(() -> {
            try {
                if (code == PICTURE) {
                    Art.put(this, text, uri);
                    answer(id, result(JSONObject.NULL));
                } else if (code == COPY) {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    Copies.set(this, uri.toString(), text);
                    AlertsJob.schedule(this);
                    answer(id, result(JSONObject.NULL));
                } else if (code == SAVE) {
                    if (text == null) throw new IOException("Se perdió la copia");
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        out.write(text.getBytes("UTF-8"));
                    }
                    answer(id, result(JSONObject.NULL));
                } else {
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        answer(id, result(new String(read(in), "UTF-8")));
                    }
                }
            } catch (Exception e) {
                answer(id, error("file", "No pude usar ese archivo"));
            }
        });
    }

    /** Muestra en el TV una foto o un video de la galería. */
    private void send(int id, Uri uri) {
        tv.execute(() -> {
            try {
                Phone phone = Phone.get(this);
                String ip = phone.local.tvAddress();
                String own = phone.own();
                if (ip.isEmpty()) throw new Ssh.Failure("tv", "Primero enlaza tu televisor");
                if (own == null) throw new Ssh.Failure("network", "Conéctate al wifi de tu casa");
                String type = String.valueOf(getContentResolver().getType(uri));
                if (type.startsWith("image/")) {
                    // Convertida: así abre en cualquier TV y va sin los datos de lugar.
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    Art.read(this, uri, 1920).compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out);
                    byte[] bytes = out.toByteArray();
                    Cast.show(ip, own, new Cast.Item() {
                        @Override
                        public String type() {
                            return "image/jpeg";
                        }

                        @Override
                        public long size() {
                            return bytes.length;
                        }

                        @Override
                        public InputStream open(long from) {
                            return new java.io.ByteArrayInputStream(bytes, (int) from, bytes.length - (int) from);
                        }
                    });
                } else if (type.startsWith("video/")) {
                    long size;
                    try (android.content.res.AssetFileDescriptor f = getContentResolver().openAssetFileDescriptor(uri, "r")) {
                        size = f.getLength();
                    }
                    if (size <= 0) throw new Ssh.Failure("file", "Ese video no se puede enviar. Escógelo desde la galería.");
                    Cast.show(ip, own, new Cast.Item() {
                        @Override
                        public String type() {
                            return type;
                        }

                        @Override
                        public long size() {
                            return size;
                        }

                        @Override
                        public InputStream open(long from) throws IOException {
                            InputStream in = getContentResolver().openInputStream(uri);
                            for (long left = from; left > 0; ) {
                                long n = in.skip(left);
                                if (n <= 0) throw new IOException("no se puede adelantar");
                                left -= n;
                            }
                            return in;
                        }
                    });
                } else {
                    throw new Ssh.Failure("file", "Solo puedo enviar fotos y videos");
                }
                answer(id, result(type.startsWith("video/") ? "video" : "foto"));
            } catch (Ssh.Failure e) {
                answer(id, error(e.code, e.getMessage()));
            } catch (Exception e) {
                answer(id, error("file", "No pude abrir ese archivo"));
            }
        });
    }

    /** Con el control a la vista, los botones de volumen del teléfono mueven el del televisor. */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        boolean up = e.getKeyCode() == android.view.KeyEvent.KEYCODE_VOLUME_UP;
        if (!keys || !up && e.getKeyCode() != android.view.KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(e);
        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            tv.execute(() -> {
                try {
                    Phone.get(this).local.tv(up ? "louder" : "quieter", "");
                } catch (Exception failed) {
                    keys = false; // el TV no contesta: los botones vuelven al teléfono
                    runOnUiThread(() -> js("window.onKeys&&onKeys(false)"));
                }
            });
        }
        return true;
    }

    private boolean canNotify() {
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code == MIC) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) listenRoom(micFor);
            else answer(micFor, error("mic", "Sin permiso del micrófono no puedo oír el cuarto. Se activa en los ajustes de la app."));
            return;
        }
        web.evaluateJavascript("onNotify(" + canNotify() + ")", null);
    }

    private void answer(int id, String text) {
        runOnUiThread(() -> {
            if (!isDestroyed()) {
                web.evaluateJavascript(
                        "onNative(" + id + "," + JSONObject.quote(text) + ")", null);
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopLive("pause");
        Phone.get(this).local.watcher = null;
        web.onPause();
        getSystemService(SensorManager.class).unregisterListener(shaking);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        Phone.get(this).local.watcher = state -> runOnUiThread(() -> js("window.onTv&&onTv(" + state + ")"));
        SensorManager sensors = getSystemService(SensorManager.class);
        Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (sensor != null && pref("gestures")) sensors.registerListener(shaking, sensor, SensorManager.SENSOR_DELAY_UI);
        WatchService.resume(this);
        web.evaluateJavascript("window.onNotify&&onNotify(" + canNotify() + ")", null);
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        checks.shutdownNow();
        lan.shutdownNow();
        beat.shutdownNow();
        tv.shutdownNow();
        art.shutdownNow();
        if (isFinishing()) Cast.close();
        if (router != null) router.close();
        web.destroy();
        super.onDestroy();
    }

    // ---------- Router por detrás ----------

    private RouterPage router;
    private String report = "";

    /** Lee el router sin mostrar su página. El resultado llega a onRouterEnd. */
    private void readRouter(String goal) {
        if (router != null && router.goal.equals(goal)) return;
        closeRouter("off");
        router = new RouterPage(this, true, goal, new RouterPage.Listener() {
            @Override
            public void note(String text) {
                js("window.onRouterNote&&onRouterNote(" + JSONObject.quote(text) + ")");
            }

            @Override
            public void traffic(org.json.JSONArray ports) {
                js("window.onTraffic&&onTraffic(" + ports + ")");
            }

            @Override
            public void end(String how) {
                RouterPage done = router;
                if (done == null) return;
                if (how.matches("stuck|login|light|nolan")) {
                    done.report(text -> {
                        report = String.valueOf(text);
                        closeRouter(how);
                    });
                } else {
                    closeRouter(how);
                }
            }
        });
        page.addView(router.web, 0, new FrameLayout.LayoutParams(-1, -1));
        router.start();
    }

    private void closeRouter(String how) {
        if (router == null) return;
        page.removeView(router.web);
        router.close();
        router = null;
        Widgets.update(this);
        js("window.onRouterEnd&&onRouterEnd(" + JSONObject.quote(how) + ")");
    }

    private void stopLive(String how) {
        if (router != null && router.goal.equals("live")) closeRouter(how);
    }

    private void js(String code) {
        if (!isDestroyed()) web.evaluateJavascript(code, null);
    }

    // ---------- Gesto de agitar ----------

    private long[] shakes = new long[3];
    private final SensorEventListener shaking = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            double force = Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
            long now = SystemClock.elapsedRealtime();
            if (force < 23 || now - shakes[2] < 120) return;
            shakes = new long[]{shakes[1], shakes[2], now};
            if (now - shakes[0] < 1100) {
                shakes = new long[3];
                js("window.onShake&&onShake()");
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    private boolean pref(String key) {
        try {
            return Phone.get(this).home.pref().optBoolean(key);
        } catch (JSONException e) {
            return false;
        }
    }

    /** Lo que se pidió desde fuera (un widget, un aviso o «Compartir»), hasta que se entre a la app. */
    private void take(Intent intent) {
        if (intent == null || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        String action = String.valueOf(intent.getAction());
        try {
            if (action.startsWith("go.")) {
                pending = new JSONObject().put("go", action.substring(3));
            } else if (action.equals(Intent.ACTION_SEND) && String.valueOf(intent.getType()).matches("(image|video)/.*")) {
                Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                // Solo lo que otra app comparte: nunca un archivo interno de Vigía.
                if (uri == null || !"content".equals(uri.getScheme())) return;
                shared = uri;
                pending = new JSONObject().put("go", "enviar").put("kind", intent.getType().substring(0, 5));
            } else if (action.equals(Intent.ACTION_SEND) && intent.getStringExtra(Intent.EXTRA_TEXT) != null) {
                String text = intent.getStringExtra(Intent.EXTRA_TEXT);
                String title = intent.getStringExtra(Intent.EXTRA_SUBJECT);
                pending = new JSONObject().put("go", "guardar").put("text", text.substring(0, Math.min(2000, text.length())))
                        .put("title", title == null ? "" : title.substring(0, Math.min(120, title.length())));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        take(intent);
        js("window.onPending&&onPending()");
    }

    private final class Bridge {
        @JavascriptInterface
        public void call(final int id, final String op, final String args) {
            boolean home = op.startsWith("home:");
            (op.equals("check") ? checks : op.equals("home:tv") ? tv : op.matches("home:(live|pulse)") ? beat
                    : home ? lan : worker).execute(() -> {
                String text = api.call(op, args);
                if ((op.equals("connect") || op.equals("add") || op.equals("home:addConsole")
                        || op.equals("home:scan")) && text.contains("\"ok\":true")) {
                    AlertsJob.schedule(MainActivity.this);
                }
                if (home && !op.matches(QUIET)) {
                    Widgets.update(MainActivity.this);
                    if (op.equals("home:set")) Alarm.plan(MainActivity.this);
                    if (op.equals("home:addConsole")) WatchService.resume(MainActivity.this);
                }
                if (op.matches("password|rescue|paper") && text.contains("\"ok\":true")) {
                    try {
                        JSONObject q = new JSONObject(args);
                        if (op.equals("paper")) Copies.refresh(MainActivity.this);
                        else Copies.password(MainActivity.this, q.getString(op.equals("password") ? "new" : "password"));
                    } catch (Exception ignored) {
                        // la copia avisa por su cuenta si no se pudo
                    }
                }
                if (op.equals("wipe")) {
                    AlertsJob.cancel(MainActivity.this);
                    Widgets.clear(MainActivity.this);
                    RouterPage.forget(MainActivity.this);
                    Copies.forget(MainActivity.this);
                    Art.clear(MainActivity.this);
                    BootReceiver.tvOff(MainActivity.this, 0);
                    try {
                        Phone.get(MainActivity.this).spotify.forget();
                    } catch (Exception ignored) {
                        // no había cuenta
                    }
                    Alarm.plan(MainActivity.this);
                }
                answer(id, text);
            });
        }

        @JavascriptInterface
        public void theme(final String theme) {
            runOnUiThread(() -> {
                getPreferences(MODE_PRIVATE).edit().putString("theme", theme).apply();
                look(theme);
            });
        }

        /** Qué está encendido y qué permisos hay. */
        @JavascriptInterface
        public String modes() throws JSONException {
            MainActivity a = MainActivity.this;
            return new JSONObject().put("follow", WatchService.follow(a)).put("instant", WatchService.instant(a))
                    .put("battery", getSystemService(PowerManager.class)
                            .isIgnoringBatteryOptimizations(getPackageName()))
                    .put("wifi", Phone.get(a).wifi())
                    .put("overlay", Settings.canDrawOverlays(a)).put("tv", Phone.get(a).local.hasTv())
                    .put("router", RouterPage.hasPassword(a)).put("refused", RouterPage.refused(a))
                    .put("copy", Copies.last(a)).put("sdk", Build.VERSION.SDK_INT)
                    .put("reading", router != null)
                    .put("tvoff", BootReceiver.tvOff(a)).toString();
        }

        /** Lo que se pidió desde fuera, una sola vez. */
        @JavascriptInterface
        public String pending() {
            JSONObject now = pending;
            pending = null;
            return now == null ? "null" : now.toString();
        }

        /** Tablero: sin barras y con la pantalla encendida. lock: además se queda acostado. */
        @JavascriptInterface
        public void board(final boolean on, final boolean lock) {
            runOnUiThread(() -> {
                board = on;
                setRequestedOrientation(on && lock ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                if (on) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                } else {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    look(getPreferences(MODE_PRIVATE).getString("theme", "dark"));
                }
            });
        }

        /** Que la pantalla no se apague mientras se usa. */
        @JavascriptInterface
        public void awake(final boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else if (!board) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        public void buzz(final int ms) {
            getSystemService(android.os.Vibrator.class).vibrate(android.os.VibrationEffect.createOneShot(
                    Math.max(10, Math.min(ms, 600)), android.os.VibrationEffect.DEFAULT_AMPLITUDE));
        }

        /** Empieza o deja de oír qué tan duro suena el cuarto; los números llegan a onMic. */
        @JavascriptInterface
        public void mic(final int id, final boolean on) {
            runOnUiThread(() -> {
                if (!on) {
                    ear.stop();
                    answer(id, result(JSONObject.NULL));
                } else if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    listenRoom(id);
                } else {
                    micFor = id;
                    requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, MIC);
                }
            });
        }

        /** La carátula o el ícono de esa clave; null si no hay. */
        @JavascriptInterface
        public void art(final int id, final String key) {
            art.execute(() -> {
                try {
                    String data = Art.page(MainActivity.this, key);
                    answer(id, result(data == null ? JSONObject.NULL : data));
                } catch (Exception e) {
                    answer(id, result(JSONObject.NULL));
                }
            });
        }

        /** Juegos de la tienda con ese nombre. */
        @JavascriptInterface
        public void artFind(final int id, final String name) {
            art.execute(() -> {
                try {
                    answer(id, result(Art.find(name)));
                } catch (Ssh.Failure e) {
                    answer(id, error(e.code, e.getMessage()));
                } catch (Exception e) {
                    answer(id, error("bug", "La tienda respondió algo que no entendí"));
                }
            });
        }

        /** Escoge una imagen de la galería y la guarda con esa clave. */
        @JavascriptInterface
        public void artPick(final int id, final String key) {
            if (!key.matches("(own|album):[^\\n]{1,120}")) return;
            runOnUiThread(() -> pick(id, PICTURE, key, "image/*"));
        }

        @JavascriptInterface
        public void artDrop(final String key) {
            if (!key.matches("(own|album):[^\\n]{1,120}")) return;
            art.execute(() -> {
                try {
                    Art.drop(MainActivity.this, key);
                } catch (Exception ignored) {
                    // no estaba
                }
            });
        }

        private void pick(int id, int code, String text, String... types) {
            fileRequest = id;
            fileText = text;
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(types.length == 1 ? types[0] : "*/*").putExtra(Intent.EXTRA_MIME_TYPES, types), code);
        }

        /** Envía al TV lo que llegó por «Compartir» o, si no hay, deja escogerlo. */
        @JavascriptInterface
        public void cast(final int id, final boolean received) {
            runOnUiThread(() -> {
                if (!received) pick(id, SEND, null, "image/*", "video/*");
                else if (shared == null) answer(id, error("file", "Escoge el archivo otra vez"));
                else send(id, shared);
            });
        }

        @JavascriptInterface
        public void castStop(final int id) {
            tv.execute(() -> {
                try {
                    Cast.stop(Phone.get(MainActivity.this).local.tvAddress());
                    answer(id, result(JSONObject.NULL));
                } catch (Ssh.Failure e) {
                    answer(id, error(e.code, e.getMessage()));
                } catch (Exception e) {
                    answer(id, error("tv", "El televisor no contestó"));
                }
            });
        }

        @JavascriptInterface
        public void keys(final boolean on) {
            keys = on;
        }

        /** Apaga el TV en esos minutos; 0 lo cancela. */
        @JavascriptInterface
        public void tvOff(final int minutes) {
            BootReceiver.tvOff(MainActivity.this, Math.max(0, Math.min(minutes, 600)));
        }

        @JavascriptInterface
        public String music() throws JSONException {
            return Music.state(MainActivity.this).toString();
        }

        @JavascriptInterface
        public void musicDo(final String what) {
            runOnUiThread(() -> Music.order(MainActivity.this, what));
        }

        /** lists, start, devices, move, client o forget; responde como call. */
        @JavascriptInterface
        public void spotify(final int id, final String op, final String arg) {
            Music.WORK.execute(() -> {
                try {
                    answer(id, result(Phone.get(MainActivity.this).spotify.run(op, arg)));
                } catch (Ssh.Failure e) {
                    answer(id, error(e.code, e.getMessage()));
                } catch (Exception e) {
                    answer(id, error("bug", "Spotify respondió algo que no entendí"));
                }
            });
        }

        /** Abre el navegador para dar el permiso y avisa a la página cuando vuelve. */
        @JavascriptInterface
        public void spotifyLink() {
            new Thread(() -> {
                Spotify spotify = Phone.get(MainActivity.this).spotify;
                String how = "";
                try {
                    String url = spotify.begin();
                    runOnUiThread(() -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        } catch (ActivityNotFoundException e) {
                            spotify.cancel();
                            js("window.onSpotify&&onSpotify('No encontré un navegador')");
                        }
                    });
                    spotify.await();
                } catch (Ssh.Failure e) {
                    if (e.code.equals("cancel")) return;
                    how = e.getMessage();
                } catch (Exception e) {
                    how = "No se pudo conectar con Spotify";
                }
                String text = JSONObject.quote(how);
                runOnUiThread(() -> js("window.onSpotify&&onSpotify(" + text + ")"));
            }).start();
        }

        @JavascriptInterface
        public void speak(final String text) {
            Voice.say(MainActivity.this, text);
        }

        /** Escucha una frase con el reconocedor del teléfono. */
        @JavascriptInterface
        public void listen(final int id) {
            runOnUiThread(() -> {
                fileRequest = id;
                try {
                    startActivityForResult(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CO")
                            .putExtra(RecognizerIntent.EXTRA_PROMPT, "¿Qué necesitas?"), LISTEN);
                } catch (ActivityNotFoundException e) {
                    answer(id, error("voice", "Este teléfono no tiene reconocimiento de voz. Actualiza la app de Google."));
                }
            });
        }

        /** Abre otra app. Solo estos destinos, nunca una dirección cualquiera. */
        @JavascriptInterface
        public boolean go(final String where, final String what) {
            Intent intent;
            String q = Uri.encode(what);
            switch (where) {
                case "youtube": intent = view("https://www.youtube.com/results?search_query=" + q); break;
                case "store": intent = view("https://store.playstation.com/es-"
                        + (country().isEmpty() ? "co" : country()) + "/search/" + q); break;
                case "playlist":
                    if (!what.matches("https://open\\.spotify\\.com/[\\w/?=&%-]+")) return false;
                    intent = view(what).setPackage(Music.SPOTIFY);
                    break;
                case "link":
                    if (!what.startsWith("https://")) return false;
                    intent = view(what);
                    break;
                case "psn": intent = view("https://status.playstation.com/"); break;
                case "remoteplay":
                    intent = getPackageManager().getLaunchIntentForPackage("com.playstation.remoteplay");
                    if (intent == null) intent = view("market://details?id=com.playstation.remoteplay");
                    break;
                case "wallpaper":
                    intent = new Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                            android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                            new ComponentName(MainActivity.this, Wall.class));
                    break;
                default: return false;
            }
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (ActivityNotFoundException e) {
                return false;
            }
        }

        /** País del teléfono, para abrir su tienda y no otra. */
        private String country() {
            return java.util.Locale.getDefault().getCountry().toLowerCase(java.util.Locale.ROOT);
        }

        private Intent view(String url) {
            return new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        }

        /** Fuerza de la señal del wifi aquí mismo, en dBm. */
        @JavascriptInterface
        public int signal() {
            return getApplicationContext().getSystemService(android.net.wifi.WifiManager.class)
                    .getConnectionInfo().getRssi();
        }

        /** Copia diaria: comprueba la contraseña y deja escoger el archivo. */
        @JavascriptInterface
        public void dailyCopy(final int id, final String password) {
            worker.execute(() -> {
                if (password.isEmpty()) {
                    Copies.forget(MainActivity.this);
                    answer(id, result(JSONObject.NULL));
                    return;
                }
                String text = api.call("backup", "{\"password\":" + JSONObject.quote(password) + "}");
                if (!text.contains("\"ok\":true")) {
                    answer(id, text);
                    return;
                }
                runOnUiThread(() -> {
                    fileRequest = id;
                    fileText = password;
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                            .putExtra(Intent.EXTRA_TITLE, "vigia-diaria.vigia"), COPY);
                });
            });
        }

        @JavascriptInterface
        public void routerRead() {
            runOnUiThread(() -> readRouter(""));
        }

        /** Empieza o para el consumo en vivo; los datos llegan a onTraffic. */
        @JavascriptInterface
        public void routerLive(final boolean on) {
            runOnUiThread(() -> {
                if (on) readRouter("live");
                else stopLive("off");
            });
        }

        /** Texto para pedir ayuda si no se pudo leer. */
        @JavascriptInterface
        public String routerReport() {
            return report;
        }

        /** La página del router a la vista. goal: guest, reboot o vacío. */
        @JavascriptInterface
        public void router(final String goal) {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, RouterActivity.class)
                    .putExtra(RouterActivity.GOAL, goal)));
        }

        /** Guarda la contraseña del router cifrada; vacía la borra. */
        @JavascriptInterface
        public void routerPassword(final int id, final String password) {
            worker.execute(() -> {
                try {
                    if (password.isEmpty()) RouterPage.forget(MainActivity.this);
                    else RouterPage.savePassword(MainActivity.this, password);
                    answer(id, result(JSONObject.NULL));
                } catch (Exception e) {
                    answer(id, error("bug", "No pude guardar la contraseña"));
                }
            });
        }

        @JavascriptInterface
        public void mode(final String action) {
            runOnUiThread(() -> WatchService.send(MainActivity.this, action));
        }

        @JavascriptInterface
        public void allow(final String what) {
            runOnUiThread(() -> {
                Uri me = Uri.parse("package:" + getPackageName());
                startActivity(what.equals("app") ? new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me)
                        : what.equals("overlay") ? new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me)
                        : new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me));
            });
        }

        /** Guarda el resumen como imagen en la galería y abre el menú de compartir. */
        @JavascriptInterface
        public void shareImage(final int id, final String base64) {
            worker.execute(() -> {
                try {
                    if (Build.VERSION.SDK_INT < 29) throw new IOException("Android antiguo");
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, "vigia.png");
                    values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Vigia");
                    Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        out.write(Base64.decode(base64, Base64.DEFAULT));
                    }
                    startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("image/png")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null));
                    answer(id, result(JSONObject.NULL));
                } catch (Exception e) {
                    answer(id, error("file", "No pude crear la imagen en este teléfono"));
                }
            });
        }

        @JavascriptInterface
        public boolean hasFingerprint() {
            return MainActivity.this.hasFingerprint();
        }

        /** Pide la huella para entrar o, con la app ya abierta, para activarla. */
        @JavascriptInterface
        public void fingerprint(final int id, final boolean enable) {
            runOnUiThread(() -> {
                if (!MainActivity.this.hasFingerprint()) {
                    answer(id, error("finger", "Este teléfono no tiene una huella configurada"));
                    return;
                }
                new BiometricPrompt.Builder(MainActivity.this)
                        .setTitle(enable ? "Activar la huella" : "Entrar a Vigía")
                        .setNegativeButton("Usar contraseña", getMainExecutor(),
                                (dialog, which) -> answer(id, error("cancel", "")))
                        .build()
                        .authenticate(new CancellationSignal(), getMainExecutor(),
                                new BiometricPrompt.AuthenticationCallback() {
                            @Override
                            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                                worker.execute(() -> {
                                    try {
                                        api.fingerprint(enable);
                                        answer(id, api.call("session", "{}"));
                                    } catch (Exception e) {
                                        answer(id, error("bug", "No pude guardar el cambio"));
                                    }
                                });
                            }

                            @Override
                            public void onAuthenticationError(int code, CharSequence text) {
                                boolean quiet = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                        || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED;
                                answer(id, error("cancel", quiet ? "" : text.toString()));
                            }
                        });
            });
        }

        @JavascriptInterface
        public void noFingerprint(final int id) {
            worker.execute(() -> {
                try {
                    api.forgetFingerprint();
                    answer(id, api.call("session", "{}"));
                } catch (Exception e) {
                    answer(id, error("bug", "No pude guardar el cambio"));
                }
            });
        }

        @JavascriptInterface
        public void saveFile(final int id, final String name, final String text) {
            runOnUiThread(() -> {
                fileRequest = id;
                fileText = text;
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                        .putExtra(Intent.EXTRA_TITLE, name), SAVE);
            });
        }

        @JavascriptInterface
        public void openFile(final int id) {
            runOnUiThread(() -> {
                fileRequest = id;
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN);
            });
        }

        @JavascriptInterface
        public void seen(final int server, final double id) {
            AlertsJob.seen(MainActivity.this, server, (long) id);
        }

        @JavascriptInterface
        public boolean canNotify() {
            return MainActivity.this.canNotify();
        }

        /** Pide permiso; si ya se negó o es un Android antiguo, abre los ajustes. */
        @JavascriptInterface
        public void askNotify() {
            runOnUiThread(() -> {
                String permission = "android.permission.POST_NOTIFICATIONS";
                boolean asked = getPreferences(MODE_PRIVATE).getBoolean("asked", false);
                if (Build.VERSION.SDK_INT >= 33
                        && (!asked || shouldShowRequestPermissionRationale(permission))) {
                    getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
                    requestPermissions(new String[]{permission}, 1);
                } else {
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                }
            });
        }

        @JavascriptInterface
        public void copy(final String text) {
            runOnUiThread(() -> ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("Datos", text)));
        }

        @JavascriptInterface
        public void share(final String text) {
            runOnUiThread(() -> startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, text), null)));
        }
    }
}
