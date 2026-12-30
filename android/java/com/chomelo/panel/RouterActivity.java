package com.chomelo.panel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Muestra la página del router y la lee con assets/router.js. La persona ve todo lo que pasa y
 * puede seguir a mano. No sale de la dirección del router ni le ofrece nada de la app a su página.
 */
public class RouterActivity extends Activity {
    static long left; // última vez que se vio, para que la app no se bloquee por estar aquí
    private static final int EVERY = 1200;
    private static final int TOUR = 40; // vistazos antes de dejar de insistir

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WebView web;
    private TextView note;
    private String script;
    private String host;
    private String password = "";
    private boolean known;   // el certificado es el de siempre
    private boolean busy;
    private boolean status;
    private boolean devices;
    private int sentAt = -1;
    private int looks;
    private int moves; // páginas que ha pasado sola

    static boolean hasPassword(Context context) {
        return new Vault(context, "router").load() != null;
    }

    static void savePassword(Context context, String password) throws Exception {
        new Vault(context, "router").save(password);
    }

    static void forget(Context context) {
        context.getSharedPreferences("router", MODE_PRIVATE).edit().clear().apply();
        context.getSharedPreferences("routerCertificate", MODE_PRIVATE).edit().clear().apply();
    }

    private int dp(int size) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, size,
                getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        getWindow().setStatusBarColor(0xFF121514);
        getWindow().setNavigationBarColor(0xFF121514);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(8), dp(8), dp(8));
        bar.setBackgroundColor(0xFF121514);
        note = new TextView(this);
        note.setTextColor(0xFFF1F4F2);
        note.setTextSize(15);
        bar.addView(note, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = new Button(this, null, android.R.attr.borderlessButtonStyle);
        close.setText("Cerrar");
        close.setAllCaps(false);
        close.setTextColor(0xFF56BDB7);
        close.setOnClickListener(v -> finish());
        bar.addView(close);
        web = new WebView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(bar);
        page.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);

        host = Phone.get(this).gateway();
        if (host.isEmpty()) {
            note.setText("Conéctate al wifi de tu casa.");
            return;
        }
        try (InputStream in = getAssets().open("router.js")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            script = out.toString("UTF-8").trim();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        String saved = new Vault(this, "router").load();
        if (saved != null) password = saved;
        note.setText("Abriendo tu router...");
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        web.setWebChromeClient(new WebChromeClient()); // para que se vean los avisos de la página
        web.setWebViewClient(new Guard());
        web.clearSslPreferences(); // que siempre pregunte por el certificado
        web.loadUrl("https://" + host + ":8000/");
        clock.postDelayed(this::look, EVERY);
    }

    private boolean ours(Uri uri) {
        return uri != null && host.equals(uri.getHost());
    }

    private final class Guard extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return !ours(request.getUrl());
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            String scheme = String.valueOf(request.getUrl().getScheme());
            if (ours(request.getUrl()) || scheme.equals("data") || scheme.equals("blob")) return null;
            return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
        }

        /** El router firma su propio certificado: se recuerda el primero y se avisa si cambia. */
        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            if (!ours(Uri.parse(error.getUrl()))) {
                handler.cancel();
                return;
            }
            String mark = mark(error.getCertificate());
            String before = getSharedPreferences("routerCertificate", MODE_PRIVATE).getString("mark", "");
            if (mark.isEmpty()) {
                handler.cancel();
                note.setText("No pude comprobar la identidad del router.");
            } else if (before.isEmpty() || before.equals(mark)) {
                accept(handler, mark);
            } else if (isFinishing()) {
                handler.cancel();
            } else {
                new AlertDialog.Builder(RouterActivity.this)
                        .setTitle("Este router no parece el de siempre")
                        .setMessage("Pasa si lo cambiaron, si lo actualizaron o si estás en otro wifi. "
                                + "Sigue solo si estás en tu casa.")
                        .setPositiveButton("Es mi router", (d, w) -> accept(handler, mark))
                        .setNegativeButton("Salir", (d, w) -> {
                            handler.cancel();
                            finish();
                        })
                        .setCancelable(false).show();
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) {
                clock.removeCallbacksAndMessages(null);
                note.setText("Tu router no abrió su página. Si usas una VPN, apágala y prueba otra vez.");
            }
        }
    }

    private void accept(SslErrorHandler handler, String mark) {
        getSharedPreferences("routerCertificate", MODE_PRIVATE).edit().putString("mark", mark).apply();
        known = true;
        handler.proceed();
    }

    static String mark(SslCertificate certificate) {
        byte[] raw = certificate == null ? null
                : SslCertificate.saveState(certificate).getByteArray("x509-certificate");
        if (raw == null) return "";
        try {
            StringBuilder text = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(raw)) text.append(String.format("%02x", b));
            return text.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Un vistazo cada poco: si hay algo que leer se anota, y si falta algo se da el paso siguiente. */
    private void look() {
        if (isFinishing() || status && devices) return;
        if (++looks > TOUR * 8) return;
        clock.postDelayed(this::look, EVERY);
        if (busy || !ours(Uri.parse(String.valueOf(web.getUrl())))) return;
        // La contraseña solo se entrega al router de siempre, y una sola vez.
        String key = known && sentAt < 0 && web.getProgress() == 100 ? password : "";
        web.evaluateJavascript(script + "(" + JSONObject.quote(key) + "," + (moves < 4) + ")", this::seen);
    }

    private void seen(String answer) {
        if (isFinishing() || busy) return;
        JSONObject page;
        try {
            Object text = new JSONTokener(String.valueOf(answer)).nextValue();
            if (!(text instanceof String)) return;
            page = new JSONObject((String) text);
        } catch (Exception e) {
            return;
        }
        if (!page.optString("moved").isEmpty()) moves++;
        if (page.optBoolean("sent")) sentAt = looks;
        if (page.optBoolean("wait")) {
            password = "";
            note.setText("El router pide esperar unos 5 minutos antes de volver a intentar.");
            return;
        }
        if (page.optBoolean("login")) {
            note.setText(sentAt < 0 ? "Entra con la contraseña de tu router. Vigía solo va a mirar."
                    : page.optBoolean("user") ? "Ya escribí la contraseña. Completa el resto y entra."
                    : looks - sentAt < 6 ? "Entrando..."
                    : "No pude entrar. Escríbela tú: a los 3 fallos el router se bloquea unos minutos.");
            return;
        }
        busy = true;
        final boolean first = !status;
        worker.execute(() -> {
            JSONObject found = null;
            try {
                boolean news = first && Router.status(page) != null
                        || !devices && Router.devices(page, host).length() > 0;
                if (news) found = (JSONObject) Phone.get(this).local.run("routerRead", page);
            } catch (Exception ignored) {
                // Se vuelve a intentar en el próximo vistazo.
            }
            final JSONObject done = found;
            clock.post(() -> read(done));
        });
    }

    private void read(JSONObject found) {
        busy = false;
        if (isFinishing()) return;
        if (found != null) {
            status |= found.optBoolean("status");
            devices |= found.optInt("devices") > 0;
            Widgets.update(this);
        }
        if (status && devices) {
            note.setText("Listo, ya leí todo.");
            clock.postDelayed(this::finish, 1200);
        } else if (status) {
            note.setText("Leí el estado. Abre el mapa de red para leer los aparatos, o cierra.");
        } else if (devices) {
            note.setText("Leí los aparatos. Ahora toca «Status», a la derecha.");
        } else {
            note.setText(looks < TOUR ? "Buscando el estado..."
                    : "Abre ☰, «Configuración avanzada» y luego «Status». Vigía lee solo.");
        }
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        left = SystemClock.elapsedRealtime();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish(); // no dejar el router abierto detrás
    }

    @Override
    protected void onDestroy() {
        clock.removeCallbacksAndMessages(null);
        worker.shutdown();
        CookieManager.getInstance().removeAllCookies(null);
        web.destroy();
        super.onDestroy();
    }
}
