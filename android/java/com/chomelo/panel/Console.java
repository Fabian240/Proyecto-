package com.chomelo.panel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Busca consolas PS4 en la red wifi con el mismo saludo que usan las apps de la consola.
 * Solo pregunta: no la controla. La PS4 no informa de su temperatura.
 */
final class Console {
    private static final byte[] HELLO = ("SRCH * HTTP/1.1\n"
            + "device-discovery-protocol-version:00020020\n").getBytes(StandardCharsets.US_ASCII);

    private Console() { }

    /** address: IP de la consola, o vacío para buscar en toda la red. */
    static JSONArray find(String address, int port, int waitMs) throws Exception {
        Set<InetAddress> targets = new LinkedHashSet<>();
        if (address.isEmpty()) {
            targets.add(InetAddress.getByName("255.255.255.255"));
            for (NetworkInterface net : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!net.isUp() || net.isLoopback()) continue;
                for (InterfaceAddress a : net.getInterfaceAddresses()) {
                    if (a.getBroadcast() != null) targets.add(a.getBroadcast());
                }
            }
        } else {
            targets.add(InetAddress.getByName(address));
        }
        JSONArray found = new JSONArray();
        Set<String> seen = new LinkedHashSet<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            for (int round = 0; round < 2; round++) {
                for (InetAddress target : targets) {
                    try {
                        socket.send(new DatagramPacket(HELLO, HELLO.length, target, port));
                    } catch (java.io.IOException ignored) {
                        // esa red no admite difusión; quedan las demás
                    }
                }
                long end = System.nanoTime() + waitMs * 1000000L;
                for (long left; (left = (end - System.nanoTime()) / 1000000L) > 0; ) {
                    DatagramPacket packet = new DatagramPacket(new byte[2048], 2048);
                    socket.setSoTimeout((int) left);
                    try {
                        socket.receive(packet);
                    } catch (SocketTimeoutException e) {
                        break;
                    }
                    String ip = packet.getAddress().getHostAddress();
                    JSONObject console = parse(new String(packet.getData(), 0, packet.getLength(),
                            StandardCharsets.UTF_8));
                    if (console != null && seen.add(ip)) found.put(console.put("ip", ip));
                    if (!address.isEmpty() && found.length() > 0) return found;
                }
                if (found.length() > 0) break;
            }
        }
        return found;
    }

    private static JSONObject parse(String text) throws Exception {
        String[] lines = text.split("\r?\n");
        if (!lines[0].startsWith("HTTP/1.1 ")) return null;
        JSONObject out = new JSONObject();
        // 200 = encendida, 620 = en reposo
        out.put("on", lines[0].startsWith("HTTP/1.1 200"));
        for (String line : lines) {
            int cut = line.indexOf(':');
            if (cut < 0) continue;
            String value = line.substring(cut + 1).trim();
            switch (line.substring(0, cut).trim().toLowerCase()) {
                case "host-name": out.put("name", value); break;
                case "host-type": out.put("type", value); break;
                case "system-version": out.put("version", value); break;
                case "running-app-name": out.put("game", value); break;
                default: break;
            }
        }
        return out;
    }
}
