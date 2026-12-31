package com.chomelo.panel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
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
 * Abre la página del router y la lee con assets/router.js, por detrás o a la vista. No sale de la
 * dirección del router ni le ofrece nada de la app a su página.
 */
final class RouterPage {
    interface Listener {
        void note(String text);

        /** done, light (solo la señal de la fibra), login, wait, offline, lost, stuck, nolan o pause. */
        void end(String how);

        /** El consumo de cada puerto, cuando goal es live. */
        default void traffic(JSONArray ports) { }
    }

    private static final int EVERY = 1200;
    private static final int LIVE = 500; // unos diez minutos de consumo en vivo
    private static final int TOUR = 40; // vistazos antes de dejar de insistir

    final WebView web;
    private final Activity activity;
    private final Listener listener;
    private final boolean hidden;
    final String goal;
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private String script;
    private String host = "";
    private String password = "";
    private boolean known;   // el certificado es el de siempre
    private boolean busy;
    private boolean ended;
    private boolean light;
    private boolean status;
    private boolean devices;
    private boolean inside; // ya entró con la contraseña
    private final Router.Meter meter = new Router.Meter();
    private boolean counts;
    private int sentAt = -1;
    private int looks;
    private int moves; // páginas que ha pasado sola

    static boolean hasPassword(Context context) {
        return new Vault(context, "router").load() != null;
    }

    static void savePassword(Context context, String password) throws Exception {
        new Vault(context, "router").save(password);
        refused(context, false);
    }

    /** Tras un rechazo no se vuelve a probar sola: a los tres fallos el router se bloquea. */
    static void refused(Context context, boolean yes) {
        context.getSharedPreferences("routerCertificate", Context.MODE_PRIVATE).edit().putBoolean("refused", yes).apply();
    }

    static boolean refused(Context context) {
        return context.getSharedPreferences("routerCertificate", Context.MODE_PRIVATE).getBoolean("refused", false);
    }

    static void forget(Context context) {
        context.getSharedPreferences("router", Context.MODE_PRIVATE).edit().clear().apply();
        context.getSharedPreferences("routerCertificate", Context.MODE_PRIVATE).edit().clear().apply();
    }

    RouterPage(Activity activity, boolean hidden, String goal, Listener listener) {
        this.activity = activity;
        this.hidden = hidden;
        this.goal = goal;
        this.listener = listener;
        web = new WebView(activity);
    }

    void start() {
        host = Phone.get(activity).gateway();
        if (host.isEmpty()) {
            tell("Conéctate al wifi de tu casa.");
            end("offline");
            return;
        }
        try (InputStream in = activity.getAssets().open("router.js")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            script = out.toString("UTF-8").trim();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        String saved = refused(activity) ? null : new Vault(activity, "router").load();
        if (saved != null) password = saved;
        tell("Abriendo tu router...");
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

    private void tell(String text) {
        if (!ended) listener.note(text);
    }

    private void end(String how) {
        if (ended) return;
        ended = true;
        clock.removeCallbacksAndMessages(null);
        listener.end(how);
    }

    void close() {
        ended = true;
        clock.removeCallbacksAndMessages(null);
        worker.shutdown();
        CookieManager.getInstance().removeAllCookies(null);
        web.destroy();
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
            String before = activity.getSharedPreferences("routerCertificate", Context.MODE_PRIVATE).getString("mark", "");
            if (mark.isEmpty()) {
                handler.cancel();
                tell("No pude comprobar la identidad del router.");
            } else if (before.isEmpty() || before.equals(mark)) {
                accept(handler, mark);
            } else if (ended || activity.isFinishing()) {
                handler.cancel();
            } else {
                new AlertDialog.Builder(activity)
                        .setTitle("Este router no parece el de siempre")
                        .setMessage("Pasa si lo cambiaron, si lo actualizaron o si estás en otro wifi. "
                                + "Sigue solo si estás en tu casa.")
                        .setPositiveButton("Es mi router", (d, w) -> accept(handler, mark))
                        .setNegativeButton("Salir", (d, w) -> {
                            handler.cancel();
                            end("lost");
                        })
                        .setCancelable(false).show();
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) {
                tell("Tu router no abrió su página. Si usas una VPN, apágala y prueba otra vez.");
                end("offline");
            }
        }
    }

    private void accept(SslErrorHandler handler, String mark) {
        activity.getSharedPreferences("routerCertificate", Context.MODE_PRIVATE).edit().putString("mark", mark).apply();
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

    /** Descripción de la página para pedir ayuda, sin datos personales. */
    void report(android.webkit.ValueCallback<String> answer) {
        web.evaluateJavascript(script + "('',false,'',true)", answer);
    }

    /** Un vistazo cada poco: si hay algo que leer se anota, y si falta algo se da el paso siguiente. */
    private void look() {
        if (ended) return;
        if (++looks > (hidden ? TOUR : TOUR * 8)) {
            if (!counts || looks > LIVE) {
                end(counts ? "pause" : !inside && light ? "light" : goal.equals("live") ? "nolan" : "stuck");
                return;
            }
        }
        clock.postDelayed(this::look, EVERY);
        if (busy || !ours(Uri.parse(String.valueOf(web.getUrl())))) return;
        // La contraseña solo se entrega al router de siempre, y una sola vez.
        String key = known && sentAt < 0 && web.getProgress() == 100 ? password : "";
        web.evaluateJavascript(script + "(" + JSONObject.quote(key) + "," + (moves < (goal.equals("live") ? 12 : 4)) + ","
                + JSONObject.quote(goal) + ",false)", this::seen);
    }

    private void seen(String answer) {
        if (ended || busy) return;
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
        if (!light && !Double.isNaN(Router.fiber(page))) {
            light = true;
            note(page);
        }
        if (page.optBoolean("wait")) {
            password = "";
            tell("El router pide esperar unos 5 minutos antes de volver a intentar.");
            if (hidden) end("wait");
            return;
        }
        if (page.optBoolean("login")) {
            boolean wrong = !inside && sentAt >= 0 && !page.optBoolean("user") && looks - sentAt >= 7;
            if (wrong) refused(activity, true);
            tell(sentAt < 0 ? "Entra con la contraseña de tu router. Vigía solo va a mirar."
                    : page.optBoolean("user") ? "Ya escribí la contraseña. Completa el resto y entra."
                    : !wrong ? "Entrando..."
                    : "No pude entrar. Escríbela tú: a los 3 fallos el router se bloquea unos minutos.");
            if (hidden && (wrong || page.optBoolean("user"))) end("login");
            else if (hidden && password.isEmpty() && looks > 6) end(light ? "light" : "login");
            return;
        }
        if (page.optBoolean("inside") && sentAt >= 0) {
            inside = true;
            refused(activity, false);
        }
        if (goal.equals("live")) {
            if (page.has("traffic")) {
                try {
                    counts = true;
                    listener.traffic(meter.add(page));
                } catch (Exception ignored) {
                    // una lectura a medias: sirve la próxima
                }
            } else if (!counts) {
                tell("Buscando cuánto pasa por cada puerto...");
            }
            return;
        }
        if (!goal.isEmpty()) {
            tell(goal.equals("guest") ? moves > 0 ? "Enciende la red, ponle nombre y clave, y guarda."
                    : "Abre ☰ y toca «WiFi Invitados»."
                    : moves > 1 ? "Busca «Reiniciar» y confírmalo tú. La casa queda sin internet unos minutos."
                    : "Abre «Configuración avanzada», «Mantenimiento» y «Reiniciar».");
            return;
        }
        note(page);
    }

    private void note(JSONObject page) {
        busy = true;
        final boolean first = !status;
        worker.execute(() -> {
            JSONObject found = null;
            try {
                boolean news = first && Router.status(page) != null || !Double.isNaN(Router.fiber(page))
                        || !devices && Router.devices(page, host).length() > 0;
                if (news) found = (JSONObject) Phone.get(activity).local.run("routerRead", page);
            } catch (Exception ignored) {
                // Se vuelve a intentar en el próximo vistazo.
            }
            final JSONObject done = found;
            clock.post(() -> read(done));
        });
    }

    private void read(JSONObject found) {
        busy = false;
        if (ended) return;
        if (found != null) {
            status |= found.optBoolean("status");
            devices |= found.optInt("devices") > 0;
        }
        if (status && devices) {
            tell("Listo, ya leí todo.");
            end("done");
        } else if (status) {
            tell("Leí el estado. Abre el mapa de red para leer los aparatos, o cierra.");
        } else if (devices) {
            tell("Leí los aparatos. Ahora toca «Status», a la derecha.");
        } else if (sentAt >= 0 || password.isEmpty() && !hidden) {
            tell(looks < TOUR ? "Buscando el estado..."
                    : "Abre ☰, «Configuración avanzada» y luego «Status». Vigía lee solo.");
        }
        if (hidden && status && looks > TOUR - 8) end("done"); // el mapa no salió, pero lo principal sí
    }
}
