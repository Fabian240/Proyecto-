package com.chomelo.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Guarda el perfil y sus servidores cifrados con una clave que no sale del teléfono. */
final class Vault implements Api.Store {
    private static final String ALIAS = "server";
    private final SharedPreferences preferences;

    Vault(Context context) {
        this(context, "vault");
    }

    Vault(Context context, String name) {
        preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    private static SecretKey key() throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        SecretKey key = (SecretKey) keys.getKey(ALIAS, null);
        if (key != null) return key;
        KeyGenerator generator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }

    @Override
    public String load() {
        String text = preferences.getString("data", null);
        if (text == null) return null;
        try {
            byte[] data = Base64.decode(text, Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, data, 0, 12));
            return new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null; // la clave se perdió: hay que crear el perfil otra vez
        }
    }

    @Override
    public void save(String text) throws Exception {
        if (text == null) {
            preferences.edit().clear().apply();
            return;
        }
        // Si algo falla se conserva lo anterior: ahí pueden estar todos los servidores.
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = cipher.getIV();
        byte[] body = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] data = new byte[12 + body.length];
        System.arraycopy(iv, 0, data, 0, 12);
        System.arraycopy(body, 0, data, 12, body.length);
        preferences.edit().putString("data", Base64.encodeToString(data, Base64.NO_WRAP)).apply();
    }
}
