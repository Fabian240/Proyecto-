package com.chomelo.panel;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.res.Configuration;
import android.content.ClipboardManager;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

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

    private final ExecutorService checks = Executors.newFixedThreadPool(3);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService lan = Executors.newFixedThreadPool(2);
    private WebView web;
    private Api api;
    private long left; // cuándo se dejó de ver la app
    private int fileRequest;
    private String fileText;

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
        look(getPreferences(MODE_PRIVATE).getString("theme", "dark"));
        setContentView(web);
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
        int page = dark ? 0xFF121514 : 0xFFF4F5F4;
        getWindow().setStatusBarColor(page);
        getWindow().setNavigationBarColor(page);
        web.setBackgroundColor(page);
        web.setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        look(getPreferences(MODE_PRIVATE).getString("theme", "dark"));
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
        left = SystemClock.elapsedRealtime();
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
            web.evaluateJavascript("window.onRouter&&onRouter()", null);
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        final int id = fileRequest;
        final String text = fileText;
        fileText = null;
        if (result != RESULT_OK || data == null || data.getData() == null) {
            answer(id, error("cancel", ""));
            return;
        }
        final Uri uri = data.getData();
        worker.execute(() -> {
            try {
                if (code == SAVE) {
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

    private boolean canNotify() {
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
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
        web.onPause();
        stopTag();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.evaluateJavascript("window.onNotify&&onNotify(" + canNotify() + ")", null);
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        checks.shutdownNow();
        lan.shutdownNow();
        web.destroy();
        super.onDestroy();
    }

    private NfcAdapter reader;

    private void stopTag() {
        if (reader != null) reader.disableReaderMode(this);
        reader = null;
    }

    /** Graba la etiqueta que se acerque para que encienda el Modo Gamer. */
    private void writeTag(int id) {
        NfcAdapter adapter = NfcAdapter.getDefaultAdapter(this);
        if (adapter == null || !adapter.isEnabled()) {
            answer(id, error("nfc", adapter == null ? "Este teléfono no tiene NFC" : "Enciende el NFC en los ajustes"));
            return;
        }
        NdefMessage message = new NdefMessage(NdefRecord.createUri("vigia://gamer"),
                NdefRecord.createApplicationRecord(getPackageName()));
        reader = adapter;
        adapter.enableReaderMode(this, tag -> {
            String text;
            try {
                Ndef ndef = Ndef.get(tag);
                if (ndef != null) {
                    ndef.connect();
                    if (!ndef.isWritable()) throw new IOException("protegida");
                    ndef.writeNdefMessage(message);
                    ndef.close();
                } else {
                    NdefFormatable blank = NdefFormatable.get(tag);
                    if (blank == null) throw new IOException("no compatible");
                    blank.connect();
                    blank.format(message);
                    blank.close();
                }
                text = result(JSONObject.NULL);
            } catch (Exception e) {
                text = error("nfc", "No pude grabarla. Prueba otra vez, o con otra etiqueta que no esté protegida.");
            }
            answer(id, text);
            runOnUiThread(this::stopTag);
        }, NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B | NfcAdapter.FLAG_READER_NFC_F
                | NfcAdapter.FLAG_READER_NFC_V, null);
    }

    private final class Bridge {
        @JavascriptInterface
        public void call(final int id, final String op, final String args) {
            boolean home = op.startsWith("home:");
            (op.equals("check") ? checks : home ? lan : worker).execute(() -> {
                String text = api.call(op, args);
                if ((op.equals("connect") || op.equals("add") || op.equals("home:addConsole")
                        || op.equals("home:scan")) && text.contains("\"ok\":true")) {
                    AlertsJob.schedule(MainActivity.this);
                }
                if (home) Widgets.update(MainActivity.this);
                if (op.equals("wipe")) {
                    AlertsJob.cancel(MainActivity.this);
                    Widgets.clear(MainActivity.this);
                    RouterActivity.forget(MainActivity.this);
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
            NfcAdapter nfc = NfcAdapter.getDefaultAdapter(a);
            return new JSONObject().put("gamer", WatchService.gamer(a)).put("instant", WatchService.instant(a))
                    .put("quiet", getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted())
                    .put("battery", getSystemService(PowerManager.class)
                            .isIgnoringBatteryOptimizations(getPackageName()))
                    .put("wifi", Phone.get(a).wifi()).put("nfc", nfc != null)
                    .put("router", RouterActivity.hasPassword(a)).toString();
        }

        /** Abre la página del router para leerla. */
        @JavascriptInterface
        public void router() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, RouterActivity.class)));
        }

        /** Guarda la contraseña del router cifrada; vacía la borra. */
        @JavascriptInterface
        public void routerPassword(final int id, final String password) {
            worker.execute(() -> {
                try {
                    if (password.isEmpty()) RouterActivity.forget(MainActivity.this);
                    else RouterActivity.savePassword(MainActivity.this, password);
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
            runOnUiThread(() -> startActivity(what.equals("quiet")
                    ? new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    : new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName()))));
        }

        @JavascriptInterface
        public void tag(final int id) {
            runOnUiThread(() -> writeTag(id));
        }

        @JavascriptInterface
        public void noTag() {
            runOnUiThread(MainActivity.this::stopTag);
        }

        /** Guarda el resumen como imagen en la galería y abre el menú de compartir. */
        @JavascriptInterface
        public void shareImage(final int id, final String base64) {
            worker.execute(() -> {
                try {
                    if (Build.VERSION.SDK_INT < 29) throw new IOException("Android antiguo");
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, "vigia-semana.png");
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
