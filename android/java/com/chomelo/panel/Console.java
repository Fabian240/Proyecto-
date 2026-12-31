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
 * Busca consolas en la red de casa con los mismos saludos que usan sus apps oficiales.
 * Solo pregunta: no las controla. Ninguna informa de su temperatura.
 * PS4 y PS5 dicen estado y juego; Xbox One y Series, si están encendidas; Xbox 360 y Switch
 * no saludan, y solo se sabe si están en la red.
 */
final class Console {
    private static byte[] sony(String version) {
        return ("SRCH * HTTP/1.1\ndevice-discovery-protocol-version:" + version + "\n")
                .getBytes(StandardCharsets.US_ASCII);
    }

    // SmartGlass: tipo 0xDD00, 10 bytes de datos, cliente 3, versiones 0 a 2.
    private static final byte[] XBOX = {(byte) 0xDD, 0, 0, 10, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 2};

    /** Para las pruebas en un computador: suma a los puertos de verdad. */
    static int shift = 0;

    private Console() { }

    static boolean speaks(String type) {
        return !type.equals("x360") && !type.equals("switch");
    }

    /** address: IP de la consola, o vacío para buscar en toda la red. */
    static JSONArray find(String type, String address, int waitMs) throws Exception {
        if (!address.isEmpty() && !address.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            throw new Ssh.Failure("form", "La IP no es válida. Ejemplo: 192.168.1.20");
        }
        switch (type) {
            case "ps4": return find(sony("00020020"), 987 + shift, address, waitMs);
            case "ps5": return find(sony("00030010"), 9302 + shift, address, waitMs);
            case "xone": case "xseries": return find(XBOX, 5050 + shift, address, waitMs);
            default:
                JSONArray one = new JSONArray();
                if (address.isEmpty()) {
                    throw new Ssh.Failure("form", "Esta consola no responde búsquedas. Escribe su IP, o "
                            + "agrégala desde la lista de aparatos de tu wifi.");
                }
                if (Lan.alive(address, 800)) one.put(new JSONObject().put("ip", address).put("on", true));
                return one;
        }
    }

    private static JSONArray find(byte[] hello, int port, String address, int waitMs) throws Exception {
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
                        socket.send(new DatagramPacket(hello, hello.length, target, port));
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
                    JSONObject console = hello == XBOX ? xbox(packet.getData(), packet.getLength())
                            : parse(new String(packet.getData(), 0, packet.getLength(),
                            StandardCharsets.UTF_8));
                    if (console != null && seen.add(ip)) found.put(console.put("ip", ip));
                    if (!address.isEmpty() && found.length() > 0) return found;
                }
                if (found.length() > 0) break;
            }
        }
        return found;
    }

    /** Respuesta 0xDD01: 6 bytes de cabecera, 4 de opciones, 2 de tipo y el nombre. */
    private static JSONObject xbox(byte[] d, int size) throws Exception {
        if (size < 14 || (d[0] & 255) != 0xDD || d[1] != 1) return null;
        JSONObject out = new JSONObject().put("on", true).put("type", "Xbox");
        int length = (d[12] & 255) << 8 | d[13] & 255;
        if (length > 0 && 14 + length <= size) {
            String name = new String(d, 14, length, StandardCharsets.UTF_8);
            out.put("name", name).put("mark", name);
        }
        return out;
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
                case "host-id": out.put("mark", value); break;
                case "host-type": out.put("type", value); break;
                case "system-version": out.put("version", value); break;
                case "running-app-name": out.put("game", value); break;
                case "running-app-titleid": out.put("title", value); break;
                default: break;
            }
        }
        return out;
    }
}
