package com.chomelo.panel;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** La pantalla es assets/index.html; aquí solo se conecta con el teléfono y con Api. */
public class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService lan = Executors.newSingleThreadExecutor();
    private WebView web;
    private Api api;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            api = new Api(new Vault(this), asset("server.tar.gz"),
                    new String(asset("server.version"), "UTF-8").trim());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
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
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toByteArray();
        }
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
        lan.shutdownNow();
        web.destroy();
        super.onDestroy();
    }

    private final class Bridge {
        @JavascriptInterface
        public void call(final int id, final String op, final String args) {
            worker.execute(() -> {
                String text = api.call(op, args);
                if (op.equals("connect") && text.contains("\"ok\":true")) {
                    AlertsJob.schedule(MainActivity.this);
                }
                if (op.equals("forget")) AlertsJob.cancel(MainActivity.this);
                answer(id, text);
            });
        }

        @JavascriptInterface
        public void findConsole(final int id, final String address) {
            lan.execute(() -> {
                JSONObject result = new JSONObject();
                try {
                    try {
                        result.put("data", Console.find(address, 987, 1500)).put("ok", true);
                    } catch (Exception e) {
                        result.put("ok", false).put("code", "network")
                                .put("error", "No pude buscar. Revisa que estés en el wifi de tu casa.");
                    }
                } catch (JSONException e) {
                    throw new IllegalStateException(e);
                }
                answer(id, result.toString());
            });
        }

        @JavascriptInterface
        public void seen(final double id) {
            AlertsJob.seen(MainActivity.this, (long) id);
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
