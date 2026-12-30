// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.annotation.TargetApi;
import android.content.Context;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Blocking single-account storage. On pre-Marshmallow devices the caller keeps the session in RAM. */
final class SessionVault {
    private SessionVault() {}

    static synchronized String load(Context c) {
        if (Build.VERSION.SDK_INT < 23) return null;
        try {
            return Api23.load(c);
        } catch (FileNotFoundException absent) {
            return null;
        } catch (Exception | LinkageError unavailable) {
            // An invalidated key or an unauthenticated record must never restore a session.
            clear(c);
            return null;
        }
    }

    static synchronized boolean save(Context c, String opaque) {
        if (Build.VERSION.SDK_INT < 23) return false;
        try {
            if (opaque != null && !opaque.isEmpty() && Api23.save(c, opaque)) return true;
        } catch (Exception | LinkageError unavailable) {
            // Never write a plaintext fallback or log a provider error containing session data.
        }
        // A failed account switch must not resurrect the previous account on restart.
        clear(c);
        return false;
    }

    static synchronized void clear(Context c) {
        if (Build.VERSION.SDK_INT < 23) return;
        // Attempt both operations even if the disk or keystore is unavailable.
        try { Api23.deleteKey(); } catch (Exception | LinkageError ignored) {}
        try { Api23.deleteFile(c); } catch (Exception | LinkageError ignored) {}
    }

    @TargetApi(23)
    private static final class Api23 {
        private static final String STORE = "AndroidKeyStore";
        private static final String ALIAS = "io.github.netodia.session.v1";
        private static final String CIPHER = "AES/GCM/NoPadding";
        private static final int IV_BYTES = 12, TAG_BYTES = 16, MAX_BYTES = 128 * 1024;

        private static AtomicFile file(Context c) throws IOException {
            File dir = c.getNoBackupFilesDir();
            if (dir == null) throw new IOException();
            return new AtomicFile(new File(dir, "session.v1"));
        }

        private static KeyStore store() throws GeneralSecurityException, IOException {
            KeyStore ks = KeyStore.getInstance(STORE);
            ks.load(null);
            return ks;
        }

        private static SecretKey key(boolean create) throws GeneralSecurityException, IOException {
            SecretKey current = (SecretKey) store().getKey(ALIAS, null);
            if (current != null) return current;
            if (!create) throw new GeneralSecurityException();
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            return generator.generateKey();
        }

        // Layout: provider-generated IV, ciphertext, authentication tag.
        private static byte[] read(AtomicFile file) throws IOException {
            try (FileInputStream input = file.openRead()) {
                long size = input.getChannel().size();
                if (size <= IV_BYTES + TAG_BYTES || size > MAX_BYTES + IV_BYTES + TAG_BYTES) {
                    throw new IOException();
                }
                byte[] data = new byte[(int) size];
                new DataInputStream(input).readFully(data);
                return data;
            }
        }

        static String load(Context c) throws IOException, GeneralSecurityException {
            byte[] record = read(file(c));
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, key(false),
                    new GCMParameterSpec(TAG_BYTES * 8, record, 0, IV_BYTES));
            byte[] clear = cipher.doFinal(record, IV_BYTES, record.length - IV_BYTES);
            try {
                return new String(clear, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
        }

        static boolean save(Context c, String opaque) throws IOException, GeneralSecurityException {
            if (opaque.length() > MAX_BYTES) return false;
            AtomicFile target = file(c);
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, key(true)); // Keystore supplies a fresh random IV.
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != IV_BYTES) return false;
            byte[] clear = opaque.getBytes(StandardCharsets.UTF_8);
            byte[] encrypted;
            try {
                if (clear.length > MAX_BYTES) return false;
                encrypted = cipher.doFinal(clear);
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
            byte[] record = Arrays.copyOf(iv, IV_BYTES + encrypted.length);
            System.arraycopy(encrypted, 0, record, IV_BYTES, encrypted.length);
            FileOutputStream out = target.startWrite();
            try {
                out.write(record);
                target.finishWrite(out);
            } catch (IOException | RuntimeException e) {
                target.failWrite(out);
                throw e;
            }
            return Arrays.equals(record, read(target));
        }

        static void deleteKey() throws GeneralSecurityException, IOException {
            store().deleteEntry(ALIAS);
        }

        static void deleteFile(Context c) throws IOException {
            file(c).delete();
        }
    }
}
