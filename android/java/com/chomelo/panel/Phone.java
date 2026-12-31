package com.chomelo.panel;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;

/** Lo de la casa, único para la pantalla, los widgets y los trabajos en segundo plano. */
final class Phone implements Local.Network {
    private static Phone one;

    final Home home;
    final Local local;
    final Spotify spotify;
    private final ConnectivityManager networks;

    static synchronized Phone get(Context context) {
        if (one == null) one = new Phone(context.getApplicationContext());
        return one;
    }

    private Phone(Context context) {
        networks = context.getSystemService(ConnectivityManager.class);
        AtomicFile file = new AtomicFile(new File(context.getFilesDir(), "home.json"));
        home = new Home(new Home.Store() {
            @Override
            public String load() {
                try {
                    return new String(file.readFully(), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    return null;
                }
            }

            @Override
            public void save(String text) throws IOException {
                if (text == null) {
                    file.delete();
                    return;
                }
                FileOutputStream out = file.startWrite();
                try {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                    file.finishWrite(out);
                } catch (IOException e) {
                    file.failWrite(out);
                    throw e;
                }
            }
        }, ZoneId.systemDefault());
        local = new Local(home, this, safe(context, "tv"));
        spotify = new Spotify(safe(context, "spotify"), client(context));
        spotify.heard = (song, progress) -> {
            try {
                home.song(song, progress, Local.now());
            } catch (Exception ignored) {
                // la canción se ve igual, solo no queda anotada
            }
        };
    }

    private static Local.Safe safe(Context context, String name) {
        Vault vault = new Vault(context, name);
        return new Local.Safe() {
            @Override
            public String load() {
                return vault.load();
            }

            @Override
            public void save(String text) throws Exception {
                vault.save(text);
            }
        };
    }

    /** El ID de la app de Spotify que se puso al compilar; vacío si no había. */
    private static String client(Context context) {
        try (java.io.InputStream in = context.getAssets().open("spotify.txt")) {
            byte[] text = new byte[64];
            int n = in.read(text);
            return n <= 0 ? "" : new String(text, 0, n, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /** Con una VPN encendida la red activa es la VPN: se busca el wifi por su nombre. */
    private LinkProperties link() {
        for (Network network : networks.getAllNetworks()) {
            NetworkCapabilities can = networks.getNetworkCapabilities(network);
            if (can != null && !can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    && (can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || can.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) {
                return networks.getLinkProperties(network);
            }
        }
        return null;
    }

    @Override
    public boolean wifi() {
        return link() != null;
    }

    @Override
    public String gateway() {
        LinkProperties link = link();
        if (link != null) {
            for (RouteInfo route : link.getRoutes()) {
                if (route.isDefaultRoute() && route.getGateway() instanceof Inet4Address) {
                    return route.getGateway().getHostAddress();
                }
            }
        }
        return "";
    }

    @Override
    public String own() {
        LinkProperties link = link();
        if (link != null) {
            for (LinkAddress a : link.getLinkAddresses()) {
                if (a.getAddress() instanceof Inet4Address) return a.getAddress().getHostAddress();
            }
        }
        return null;
    }
}
