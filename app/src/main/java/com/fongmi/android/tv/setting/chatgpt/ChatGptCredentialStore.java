package com.fongmi.android.tv.setting.chatgpt;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.ProviderException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class ChatGptCredentialStore {

    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS = "chatgpt-subtitle-accounts";
    private static final int IV_SIZE = 12;
    private final AtomicFile file;
    private final String alias;

    ChatGptCredentialStore(File location) {
        this(location, ALIAS);
    }

    ChatGptCredentialStore(File location, String alias) {
        file = new AtomicFile(location);
        this.alias = alias;
    }

    String read() throws IOException {
        try {
            byte[] bytes = file.readFully();
            if (bytes.length <= IV_SIZE) throw new IOException("Invalid ChatGPT credentials");
            Cipher cipher = cipher();
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, bytes, 0, IV_SIZE));
            return new String(cipher.doFinal(bytes, IV_SIZE, bytes.length - IV_SIZE), StandardCharsets.UTF_8);
        } catch (FileNotFoundException e) {
            return "";
        } catch (GeneralSecurityException | ProviderException e) {
            throw new IOException("ChatGPT credentials unavailable", e);
        }
    }

    void write(String data) throws IOException {
        byte[] bytes = encrypt(data);
        FileOutputStream output = file.startWrite();
        try {
            output.write(bytes);
            file.finishWrite(output);
        } catch (IOException | RuntimeException e) {
            file.failWrite(output);
            throw e;
        }
    }

    private byte[] encrypt(String data) throws IOException {
        try {
            Cipher cipher = cipher();
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            if (iv.length != IV_SIZE) throw new GeneralSecurityException();
            byte[] encrypted = cipher.doFinal(data.getBytes(StandardCharsets.UTF_8));
            byte[] bytes = Arrays.copyOf(iv, iv.length + encrypted.length);
            System.arraycopy(encrypted, 0, bytes, iv.length, encrypted.length);
            return bytes;
        } catch (GeneralSecurityException | ProviderException e) {
            throw new IOException("Unable to save ChatGPT credentials", e);
        }
    }

    private static Cipher cipher() throws GeneralSecurityException {
        return Cipher.getInstance("AES/GCM/NoPadding");
    }

    private SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore keys = KeyStore.getInstance(KEYSTORE);
        keys.load(null);
        if (keys.getKey(alias, null) instanceof SecretKey key) return key;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return generator.generateKey();
    }
}
