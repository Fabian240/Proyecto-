package com.chomelo.panel;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Control de un televisor con Google TV o Android TV, con el mismo sistema que usa la app de Google:
 * el TV muestra un código una vez y desde ahí reconoce a este teléfono por su certificado.
 */
final class Tv {
    static int pairPort = 6467;
    static int remotePort = 6466;
    private static final int FEATURES = 1 | 2 | 4 | 32 | 64 | 512; // ping, teclas, texto, encendido, volumen, apps
    private static final long IDLE_MS = 60_000;

    private final String ip;
    private final PrivateKey key;
    private final X509Certificate certificate;
    private final byte[] expected; // huella del TV con el que se enlazó
    private SSLSocket socket;
    private volatile boolean started;
    private volatile boolean on;
    private volatile String app = "";
    private volatile int volume = -1;
    private volatile int loudest;
    private volatile boolean muted;
    private volatile int counter;
    private volatile int field;
    private volatile long used;
    /** Se llama cuando cambia la app, el volumen o el encendido. */
    volatile Runnable changed = () -> { };

    /** saved: {ip, key, cert, tv}, como lo dejó el enlace. */
    Tv(JSONObject saved) throws Exception {
        ip = saved.getString("ip");
        key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(bytes(saved.getString("key"))));
        certificate = read(bytes(saved.getString("cert")));
        expected = saved.has("tv") ? bytes(saved.getString("tv")) : null;
    }

    private static byte[] bytes(String text) {
        return Base64.getDecoder().decode(text);
    }

    private static String text(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    private static X509Certificate read(byte[] der) throws Exception {
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
    }

    // ---------- Identidad de este teléfono ----------

    /** Clave y certificado nuevos para presentarse a un TV. */
    static JSONObject identity(String ip) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        return new JSONObject().put("ip", ip).put("key", text(pair.getPrivate().getEncoded()))
                .put("cert", text(certificate(pair)));
    }

    /** Certificado X.509 mínimo firmado por la propia clave. */
    private static byte[] certificate(KeyPair pair) throws Exception {
        byte[] algorithm = der(0x30, join(new byte[]{6, 9, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7,
                0x0d, 1, 1, 11}, new byte[]{5, 0})); // sha256WithRSA
        byte[] name = der(0x30, der(0x31, der(0x30, join(new byte[]{6, 3, 0x55, 4, 3},
                der(0x0c, "Vigia".getBytes(StandardCharsets.US_ASCII))))));
        byte[] dates = der(0x30, join(der(0x17, "240101000000Z".getBytes(StandardCharsets.US_ASCII)),
                der(0x17, "490101000000Z".getBytes(StandardCharsets.US_ASCII))));
        byte[] body = der(0x30, join(der(0xa0, der(2, new byte[]{2})),
                der(2, new BigInteger(63, new SecureRandom()).add(BigInteger.ONE).toByteArray()),
                algorithm, name, dates, name, pair.getPublic().getEncoded()));
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(pair.getPrivate());
        signer.update(body);
        return der(0x30, join(body, algorithm, der(3, join(new byte[]{0}, signer.sign()))));
    }

    private static byte[] der(int tag, byte[] value) {
        byte[] size = value.length < 128 ? new byte[]{(byte) value.length}
                : value.length < 256 ? new byte[]{(byte) 0x81, (byte) value.length}
                : new byte[]{(byte) 0x82, (byte) (value.length >> 8), (byte) value.length};
        return join(new byte[]{(byte) tag}, size, value);
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }

    // ---------- Mensajes ----------

    private static byte[] number(long value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while ((value & ~0x7FL) != 0) {
            out.write((int) (value & 0x7F | 0x80));
            value >>>= 7;
        }
        out.write((int) value);
        return out.toByteArray();
    }

    private static byte[] field(int id, long value) {
        return join(number((long) id << 3), number(value));
    }

    private static byte[] field(int id, byte[] value) {
        return join(number((long) id << 3 | 2), number(value.length), value);
    }

    private static byte[] field(int id, String value) {
        return field(id, value.getBytes(StandardCharsets.UTF_8));
    }

    /** Lee un mensaje: campo pedido como bytes o número, o null si no viene. */
    private static final class Message {
        private final byte[] data;

        Message(byte[] data) {
            this.data = data;
        }

        Object get(int id) throws IOException {
            int[] at = {0};
            Object last = null;
            while (at[0] < data.length) {
                long tag = number(at);
                Object value;
                switch ((int) (tag & 7)) {
                    case 0: value = number(at); break;
                    case 1: value = skip(at, 8); break;
                    case 2: value = skip(at, (int) number(at)); break;
                    case 5: value = skip(at, 4); break;
                    default: throw new IOException("mensaje desconocido");
                }
                if (tag >> 3 == id) last = value;
            }
            return last;
        }

        private byte[] skip(int[] at, int size) throws IOException {
            if (size < 0 || at[0] + size > data.length) throw new IOException("mensaje cortado");
            at[0] += size;
            return Arrays.copyOfRange(data, at[0] - size, at[0]);
        }

        private long number(int[] at) throws IOException {
            long value = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (at[0] >= data.length) throw new IOException("mensaje cortado");
                byte b = data[at[0]++];
                value |= (long) (b & 0x7F) << shift;
                if (b >= 0) return value;
            }
            throw new IOException("número demasiado largo");
        }

        Message inside(int id) throws IOException {
            Object value = get(id);
            return value instanceof byte[] ? new Message((byte[]) value) : null;
        }

        int number(int id) throws IOException {
            Object value = get(id);
            return value instanceof Long ? ((Long) value).intValue() : 0;
        }

        String text(int id) throws IOException {
            Object value = get(id);
            return value instanceof byte[] ? new String((byte[]) value, StandardCharsets.UTF_8) : "";
        }
    }

    private static Message receive(InputStream in) throws IOException {
        int size = 0;
        for (int shift = 0; ; shift += 7) {
            int b = in.read();
            if (b < 0 || shift > 21) throw new IOException("El televisor cortó la conexión");
            size |= (b & 0x7F) << shift;
            if (b < 128) break;
        }
        byte[] data = new byte[size];
        for (int at = 0, n; at < size; at += n) {
            n = in.read(data, at, size - at);
            if (n < 0) throw new IOException("El televisor cortó la conexión");
        }
        return new Message(data);
    }

    private static void send(SSLSocket socket, byte[] message) throws IOException {
        synchronized (socket) {
            socket.getOutputStream().write(join(number(message.length), message));
            socket.getOutputStream().flush();
        }
    }

    // ---------- Conexión ----------

    private SSLSocket connect(int port) throws Exception {
        KeyStore keys = KeyStore.getInstance(KeyStore.getDefaultType());
        keys.load(null, null);
        keys.setKeyEntry("vigia", key, new char[0], new X509Certificate[]{certificate});
        KeyManagerFactory own = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        own.init(keys, new char[0]);
        SSLContext context = SSLContext.getInstance("TLS");
        // El TV usa un certificado propio. Se acepta al enlazar (lo confirma el código) y después
        // solo vale ese mismo.
        context.init(own.getKeyManagers(), new TrustManager[]{new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String type) { }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String type)
                    throws java.security.cert.CertificateException {
                if (expected != null && !Arrays.equals(expected, print(chain[0]))) {
                    throw new java.security.cert.CertificateException("otro televisor");
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }}, null);
        Socket plain = new Socket();
        try {
            plain.connect(new InetSocketAddress(ip, port), 2500);
            plain.setTcpNoDelay(true);
            plain.setSoTimeout(12_000);
            SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket(plain, ip, port, true);
            socket.startHandshake();
            return socket;
        } catch (IOException e) {
            plain.close();
            throw e;
        }
    }

    private static byte[] print(X509Certificate certificate) throws java.security.cert.CertificateException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new java.security.cert.CertificateException(e);
        }
    }

    // ---------- Enlace con el código del TV ----------

    /** Un enlace a medias: el TV ya muestra su código. */
    static final class Pairing {
        private final JSONObject saved;
        private final Tv tv;
        private final SSLSocket socket;

        private Pairing(JSONObject saved, Tv tv, SSLSocket socket) {
            this.saved = saved;
            this.tv = tv;
            this.socket = socket;
        }

        /** Devuelve los datos para guardar. */
        JSONObject finish(String code) throws Exception {
            code = code.trim().toUpperCase();
            if (!code.matches("[0-9A-F]{6}")) {
                throw new Ssh.Failure("form", "Son 6 letras o números, como salen en el televisor");
            }
            try {
                X509Certificate server = (X509Certificate) socket.getSession().getPeerCertificates()[0];
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                for (X509Certificate c : new X509Certificate[]{tv.certificate, server}) {
                    RSAPublicKey k = (RSAPublicKey) c.getPublicKey();
                    digest.update(plain(k.getModulus()));
                    digest.update(plain(k.getPublicExponent()));
                }
                int value = Integer.parseInt(code, 16);
                digest.update(new byte[]{(byte) (value >> 8), (byte) value});
                byte[] secret = digest.digest();
                // Los dos primeros comprueban el resto, así se detecta un error sin gastar el intento.
                if ((secret[0] & 255) != value >> 16) {
                    throw new Ssh.Failure("form", "Ese no es el código que muestra el televisor");
                }
                Tv.send(socket, join(HEAD, field(40, field(1, secret))));
                Message answer = receive(socket.getInputStream());
                if (answer.number(2) != 200 || answer.inside(41) == null) {
                    throw new Ssh.Failure("form", "El televisor no aceptó el código. Empieza otra vez.");
                }
                socket.setSoTimeout(500); // para no esperar la despedida del TV
                socket.close();
                return new JSONObject(saved.toString()).put("tv", text(print(server)));
            } catch (IOException e) {
                throw new Ssh.Failure("network", "El televisor cerró el enlace. Empieza otra vez.");
            }
        }

        void cancel() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // ya estaba cerrado
            }
        }

        private static byte[] plain(BigInteger n) {
            byte[] raw = n.toByteArray();
            return raw[0] == 0 ? Arrays.copyOfRange(raw, 1, raw.length) : raw;
        }
    }

    private static final byte[] HEAD = join(field(1, 2), field(2, 200));

    static boolean speaks(String ip) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, remotePort), 700);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Pide al TV que muestre su código. */
    static Pairing pair(String ip) throws Exception {
        JSONObject saved = identity(ip);
        Tv tv = new Tv(saved);
        SSLSocket socket = null;
        try {
            socket = tv.connect(pairPort);
            byte[] encoding = join(field(1, 3), field(2, 6)); // hexadecimal, 6 signos
            send(socket, join(HEAD, field(10, join(field(1, "atvremote"), field(2, "Vigía")))));
            expect(socket, 11);
            send(socket, join(HEAD, field(20, join(field(1, encoding), field(3, 1)))));
            expect(socket, 20);
            send(socket, join(HEAD, field(30, join(field(1, encoding), field(2, 1)))));
            expect(socket, 31);
            socket.setSoTimeout(30_000);
            return new Pairing(saved, tv, socket);
        } catch (IOException e) {
            if (socket != null) socket.close();
            throw new Ssh.Failure("network", "Ese televisor no aceptó el enlace. Comprueba que esté encendido "
                    + "y que tenga Google TV o Android TV.");
        }
    }

    private static void expect(SSLSocket socket, int id) throws IOException {
        Message m = receive(socket.getInputStream());
        if (m.number(2) != 200 || m.get(id) == null) throw new IOException("respuesta inesperada");
    }

    // ---------- Órdenes ----------

    private synchronized SSLSocket open() throws Exception {
        used = System.nanoTime();
        if (socket != null && !socket.isClosed() && started) return socket;
        close();
        started = false;
        SSLSocket fresh;
        try {
            fresh = connect(remotePort);
        } catch (IOException e) {
            Throwable cause = e;
            while (cause != null && !String.valueOf(cause.getMessage()).contains("otro televisor")) cause = cause.getCause();
            throw new Ssh.Failure(cause == null ? "network" : "tv", cause == null
                    ? "El televisor no responde. Si está apagado del todo, préndelo con su control."
                    : "Ese no es el televisor que enlazaste. Enlázalo otra vez.");
        }
        socket = fresh;
        Thread reader = new Thread(() -> listen(fresh), "tv");
        reader.setDaemon(true);
        reader.start();
        for (long end = System.nanoTime() + 4_000_000_000L; !started && !fresh.isClosed() && System.nanoTime() < end; ) {
            wait(100);
        }
        if (!started) {
            close();
            throw new Ssh.Failure("tv", "El televisor ya no reconoce este celular. Enlázalo otra vez.");
        }
        return fresh;
    }

    private void listen(SSLSocket socket) {
        try {
            InputStream in = socket.getInputStream();
            while (true) {
                Message m = receive(in);
                Message part;
                if ((part = m.inside(1)) != null) {
                    send(socket, field(1, join(field(1, FEATURES & (part.number(1) == 0 ? ~0 : part.number(1))),
                            field(2, join(field(3, 1), field(4, "1"), field(5, "atvremote"), field(6, "1.0.0"))))));
                } else if (m.inside(2) != null) {
                    send(socket, field(2, field(1, FEATURES)));
                } else if ((part = m.inside(8)) != null) {
                    if (System.nanoTime() - used > IDLE_MS * 1_000_000L) break;
                    send(socket, field(9, field(1, part.number(1))));
                } else if ((part = m.inside(20)) != null) {
                    Message info = part.inside(1);
                    if (info != null) {
                        app = info.text(12);
                        counter = info.number(1);
                        changed.run();
                    }
                    if (part.inside(2) != null) field = part.inside(2).number(1);
                } else if ((part = m.inside(22)) != null) {
                    if (part.inside(2) != null) field = part.inside(2).number(1);
                } else if ((part = m.inside(50)) != null) {
                    loudest = part.number(6);
                    volume = part.number(7);
                    muted = part.number(8) == 1;
                    changed.run();
                } else if ((part = m.inside(40)) != null) {
                    on = part.number(1) == 1;
                    synchronized (this) {
                        started = true;
                        notifyAll();
                    }
                    changed.run();
                }
            }
        } catch (IOException ignored) {
            // el TV se apagó o cerró la conexión
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // ya cerrado
        }
        synchronized (this) {
            notifyAll();
        }
    }

    private interface Order {
        void run(SSLSocket socket) throws IOException;
    }

    /** Si la conexión guardada murió sin avisar, se abre otra una sola vez. */
    private void order(Order order) throws Exception {
        try {
            order.run(open());
        } catch (IOException e) {
            close();
            order.run(open());
        }
    }

    void key(int code) throws Exception {
        order(s -> send(s, field(10, join(field(1, code), field(2, 3)))));
    }

    void app(String link) throws Exception {
        order(s -> send(s, field(90, field(1, link))));
    }

    /** Escribe en el cuadro de texto que esté abierto en el TV. */
    void write(String text) throws Exception {
        order(s -> send(s, field(21, join(field(1, counter), field(2, field), field(3, join(field(1, 1),
                field(2, join(field(1, text.length()), field(2, text.length()), field(3, text)))))))));
    }

    /** Lo prende o apaga solo si hace falta: la tecla de encendido alterna. */
    void power(boolean wanted) throws Exception {
        open();
        if (on != wanted) {
            key(26);
            on = wanted;
        }
    }

    JSONObject state() throws Exception {
        open();
        return peek();
    }

    /** Lo último que dijo el TV, sin preguntar. */
    JSONObject peek() throws org.json.JSONException {
        return new JSONObject().put("on", on).put("app", app).put("volume", volume).put("max", loudest)
                .put("muted", muted);
    }

    synchronized void close() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
            // ya cerrado
        }
        socket = null;
    }
}
