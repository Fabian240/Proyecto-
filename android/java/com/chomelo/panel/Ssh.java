package com.chomelo.panel;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.KeyPair;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;

/** Conexión SSH como root con el servidor. No depende de Android. */
final class Ssh {
    static final class Failure extends Exception {
        final String code;

        Failure(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    static final class Result {
        int exit;
        String out;
        String err;
    }

    private static final int MAX_OUTPUT = 4 * 1024 * 1024;

    private final String host;
    private final int port;
    private final String password;
    /** Clave que identifica al servidor. Null la primera vez: se acepta y se recuerda. */
    private String hostKey;
    private Session session;

    /** Llave privada para entrar sin contraseña, o null. */
    private final String identity;

    Ssh(String host, int port, String password, String hostKey, String identity) {
        this.identity = identity;
        this.host = host;
        this.port = port;
        this.password = password;
        this.hostKey = hostKey;
    }

    String hostKey() {
        return hostKey;
    }

    void connect() throws Failure {
        if (session != null && session.isConnected()) return;
        try {
            JSch jsch = new JSch();
            jsch.setHostKeyRepository(new Pin());
            session = jsch.getSession("root", host, port);
            session.setPassword(password.getBytes(StandardCharsets.UTF_8));
            session.setConfig("StrictHostKeyChecking", "yes");
            session.setConfig("PreferredAuthentications",
                    identity == null ? "password" : "publickey,password");
            if (identity != null) {
                jsch.addIdentity("vigia", identity.getBytes(StandardCharsets.UTF_8), null, null);
                session.setConfig("PubkeyAcceptedAlgorithms", "ecdsa-sha2-nistp256");
            }
            // Solo algoritmos que todos los Android traen de serie.
            session.setConfig("kex",
                    "ecdh-sha2-nistp256,ecdh-sha2-nistp384,diffie-hellman-group14-sha256");
            session.setConfig("server_host_key",
                    "ecdsa-sha2-nistp256,rsa-sha2-512,rsa-sha2-256");
            session.setServerAliveInterval(15000);
            session.setServerAliveCountMax(2);
            session.connect(15000);
        } catch (JSchException e) {
            close();
            throw explain(e);
        }
    }

    /** Crea un par de llaves: {privada, pública}. La privada no sale del teléfono. */
    static String[] newKey() throws Exception {
        KeyPair pair = KeyPair.genKeyPair(new JSch(), KeyPair.ECDSA, 256);
        ByteArrayOutputStream secret = new ByteArrayOutputStream();
        ByteArrayOutputStream open = new ByteArrayOutputStream();
        pair.writePrivateKey(secret);
        pair.writePublicKey(open, "vigia");
        String[] parts = open.toString("UTF-8").trim().split(" ");
        return new String[]{secret.toString("UTF-8"), parts[0] + " " + parts[1]};
    }

    void close() {
        if (session != null) session.disconnect();
        session = null;
    }

    /** Ejecuta una orden. Solo reintenta si la orden aún no pudo llegar al servidor. */
    Result run(String command, byte[] input, int timeoutMs) throws Failure {
        ChannelExec channel;
        try {
            connect();
            channel = open(command, input);
        } catch (JSchException e) {
            close();
            connect();
            try {
                channel = open(command, input);
            } catch (JSchException again) {
                close();
                throw explain(again);
            }
        }
        try {
            ByteArrayOutputStream err = new ByteArrayOutputStream();
            channel.setErrStream(err);
            InputStream in = channel.getInputStream();
            channel.connect(15000);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            long deadline = System.nanoTime() + timeoutMs * 1000000L;
            while (true) {
                while (in.available() > 0) {
                    int n = in.read(buffer);
                    if (n < 0) break;
                    out.write(buffer, 0, n);
                    if (out.size() > MAX_OUTPUT) throw new IOException("respuesta enorme");
                }
                if (channel.isClosed() && in.available() == 0) break;
                if (System.nanoTime() > deadline) {
                    throw new Failure("timeout",
                            "El servidor tardó demasiado. Actualiza para ver si el cambio se hizo.");
                }
                Thread.sleep(25);
            }
            Result result = new Result();
            result.exit = channel.getExitStatus();
            result.out = out.toString("UTF-8");
            result.err = err.toString("UTF-8");
            if (result.exit < 0) throw new IOException("sin respuesta");
            return result;
        } catch (JSchException | IOException e) {
            close();
            throw new Failure("network",
                    "Se cortó la conexión. Actualiza para ver si el cambio se hizo.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure("network", "Operación cancelada");
        } finally {
            channel.disconnect();
        }
    }

    private ChannelExec open(String command, byte[] input) throws JSchException {
        ChannelExec channel = (ChannelExec) session.openChannel("exec");
        channel.setCommand(command);
        channel.setInputStream(new ByteArrayInputStream(input));
        return channel;
    }

    private static Failure explain(JSchException e) {
        String text = String.valueOf(e.getMessage());
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof UnknownHostException) {
                return new Failure("host", "No encuentro esa dirección. Revisa la IP y tu internet.");
            }
            if (t instanceof NoRouteToHostException) {
                return new Failure("network", "No hay conexión con el servidor. Revisa tu internet.");
            }
            if (t instanceof ConnectException && text.contains("refused")) {
                return new Failure("network",
                        "El servidor rechaza la conexión. Si lo acabas de crear, espera un minuto.");
            }
            if (t instanceof SocketTimeoutException || text.contains("timeout")) {
                return new Failure("network",
                        "El servidor no responde. Revisa la IP y que el droplet esté encendido.");
            }
        }
        if (text.startsWith("Auth ") || text.contains("Too many authentication")) {
            return new Failure("auth", "Contraseña de root incorrecta, o el droplet se creó "
                    + "solo con llave SSH y no acepta contraseña.");
        }
        if (text.contains("HostKey")) {
            return new Failure("hostkey", "Este servidor no es el mismo de antes. Si creaste otro "
                    + "droplet con la misma IP, quítalo de tu perfil y agrégalo otra vez. "
                    + "Si no, no sigas: alguien podría estar suplantándolo.");
        }
        return new Failure("network", "No se pudo conectar: " + text);
    }

    private final class Pin implements HostKeyRepository {
        @Override
        public int check(String name, byte[] key) {
            String seen = new BigInteger(1, key).toString(16);
            if (hostKey == null) hostKey = seen;
            return hostKey.equals(seen) ? OK : CHANGED;
        }

        @Override public void add(HostKey key, UserInfo ui) { }
        @Override public void remove(String name, String type) { }
        @Override public void remove(String name, String type, byte[] key) { }
        @Override public String getKnownHostsRepositoryID() { return "app"; }
        @Override public HostKey[] getHostKey() { return new HostKey[0]; }
        @Override public HostKey[] getHostKey(String name, String type) { return new HostKey[0]; }
    }
}
