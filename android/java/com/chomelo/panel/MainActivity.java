package com.chomelo.panel;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.provider.Settings;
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
    private final ExecutorService lan = Executors.newSingleThreadExecutor();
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
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        // Que el contenido no se vea en la lista de apps recientes.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        web = new WebView(this);
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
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
        if (left > 0 && SystemClock.elapsedRealtime() - left > LOCK_MS) {
            api.lock();
            web.evaluateJavascript("window.onLock&&onLock()", null);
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

    private final class Bridge {
        @JavascriptInterface
        public void call(final int id, final String op, final String args) {
            (op.equals("check") ? checks : worker).execute(() -> {
                String text = api.call(op, args);
                if ((op.equals("connect") || op.equals("add")) && text.contains("\"ok\":true")) {
                    AlertsJob.schedule(MainActivity.this);
                }
                if (op.equals("wipe")) AlertsJob.cancel(MainActivity.this);
                answer(id, text);
            });
        }

        @JavascriptInterface
        public void findConsole(final int id, final String address) {
            lan.execute(() -> {
                try {
                    answer(id, result(Console.find(address, 987, 1500)));
                } catch (Exception e) {
                    answer(id, error("network", "No pude buscar. Revisa que estés en el wifi de tu casa."));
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
