package com.chomelo.panel;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import org.json.JSONException;
import org.json.JSONObject;

/** Contraseña del perfil y copias de seguridad cifradas con ella. */
final class Secrets {
    private static final int ROUNDS = 210000;

    private Secrets() { }

    private static byte[] derive(String password, byte[] salt, int rounds) throws Exception {
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new PBEKeySpec(password.toCharArray(), salt, rounds, 256))
                .getEncoded();
    }

    private static byte[] random(int size) {
        byte[] bytes = new byte[size];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static String encode(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    private static byte[] decode(JSONObject from, String key) throws JSONException {
        return Base64.getDecoder().decode(from.getString(key));
    }

    /** Huella de la contraseña: sirve para comprobarla, no para recuperarla. */
    static JSONObject hash(String password) throws Exception {
        byte[] salt = random(16);
        return new JSONObject().put("salt", encode(salt)).put("rounds", ROUNDS)
                .put("hash", encode(derive(password, salt, ROUNDS)));
    }

    static String hash(String password, String salt) throws Exception {
        return encode(derive(password, Base64.getDecoder().decode(salt), ROUNDS));
    }

    static boolean matches(String password, JSONObject saved) throws Exception {
        return MessageDigest.isEqual(decode(saved, "hash"),
                derive(password, decode(saved, "salt"), saved.getInt("rounds")));
    }

    static String encrypt(String text, String password) throws Exception {
        byte[] salt = random(16);
        byte[] iv = random(12);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(derive(password, salt, ROUNDS), "AES"),
                new GCMParameterSpec(128, iv));
        return new JSONObject().put("vigia", 1).put("salt", encode(salt)).put("rounds", ROUNDS)
                .put("iv", encode(iv))
                .put("data", encode(cipher.doFinal(text.getBytes(StandardCharsets.UTF_8))))
                .toString();
    }

    static String decrypt(String backup, String password) throws Ssh.Failure {
        JSONObject file;
        byte[] salt;
        byte[] iv;
        byte[] data;
        int rounds;
        try {
            file = new JSONObject(backup);
            salt = decode(file, "salt");
            iv = decode(file, "iv");
            data = decode(file, "data");
            rounds = file.getInt("rounds");
            if (file.getInt("vigia") != 1 || iv.length != 12 || salt.length != 16
                    || rounds < 1 || rounds > 5000000) {
                throw new IllegalArgumentException();
            }
        } catch (JSONException | IllegalArgumentException e) {
            throw new Ssh.Failure("backup", "Ese archivo no es una copia de Vigía");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(derive(password, salt, rounds), "AES"),
                    new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(data), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new Ssh.Failure("backup", "La contraseña no es la de esta copia, o el archivo está dañado");
        }
    }
}
