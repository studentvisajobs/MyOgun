package com.myogun.app;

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

import org.json.JSONArray;
import org.json.JSONObject;

public final class OfflineGuardianStore {

    private static final String KEY_ALIAS =
        "myogun_offline_guardians_v3";

    private static final String STORE_NAME =
        "myogun_secure_guardian_store_v3";

    private static final String RECORD_KEY =
        "encrypted_guardian_record";

    private static final String TRANSFORMATION =
        "AES/GCM/NoPadding";

    private OfflineGuardianStore() {}

    private static SharedPreferences preferences(
        Context context
    ) {
        return context.getSharedPreferences(
            STORE_NAME,
            Context.MODE_PRIVATE
        );
    }

    private static SecretKey getKey(
        boolean create
    ) throws Exception {

        KeyStore keyStore =
            KeyStore.getInstance("AndroidKeyStore");

        keyStore.load(null);

        if (keyStore.containsAlias(KEY_ALIAS)) {
            return (SecretKey) keyStore.getKey(
                KEY_ALIAS,
                null
            );
        }

        if (!create) {
            throw new IllegalStateException(
                "Guardian encryption key unavailable."
            );
        }

        KeyGenerator generator =
            KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
            );

        generator.init(
            new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT |
                KeyProperties.PURPOSE_DECRYPT
            )
            .setKeySize(256)
            .setBlockModes(
                KeyProperties.BLOCK_MODE_GCM
            )
            .setEncryptionPaddings(
                KeyProperties.ENCRYPTION_PADDING_NONE
            )
            .setRandomizedEncryptionRequired(true)
            .build()
        );

        return generator.generateKey();
    }

    public static synchronized void save(
        Context context,
        String userId,
        String sessionFingerprint,
        JSONArray guardians
    ) throws Exception {

        if (userId == null || userId.trim().isEmpty()) {
            throw new IllegalArgumentException(
                "Account identity required."
            );
        }

        if (guardians == null || guardians.length() > 100) {
            throw new IllegalArgumentException(
                "Invalid guardian records."
            );
        }

        if (!OfflineGuardianSession.matches(
                sessionFingerprint,
                OfflineGuardianSession.currentFingerprint())) {

            throw new SecurityException(
                "Guardian session verification failed."
            );
        }

        clearLegacyStorage(context);

        JSONObject record = new JSONObject();

        record.put(
            "sessionFingerprint",
            sessionFingerprint
        );

        record.put("userId", userId);
        record.put("savedAt", System.currentTimeMillis());
        record.put("guardians", guardians);

        byte[] plaintext = record.toString().getBytes(
            StandardCharsets.UTF_8
        );

        if (plaintext.length > 131072) {
            throw new IllegalArgumentException(
                "Guardian record exceeds storage limit."
            );
        }

        Cipher cipher = Cipher.getInstance(
            TRANSFORMATION
        );

        cipher.init(
            Cipher.ENCRYPT_MODE,
            getKey(true)
        );

        byte[] encrypted = cipher.doFinal(plaintext);

        JSONObject envelope = new JSONObject();

        envelope.put("version", 3);

        envelope.put(
            "iv",
            Base64.encodeToString(
                cipher.getIV(),
                Base64.NO_WRAP
            )
        );

        envelope.put(
            "ciphertext",
            Base64.encodeToString(
                encrypted,
                Base64.NO_WRAP
            )
        );

        boolean saved = preferences(context)
            .edit()
            .putString(RECORD_KEY, envelope.toString())
            .commit();

        if (!saved) {
            throw new IllegalStateException(
                "Unable to save encrypted guardian records."
            );
        }
    }

    public static synchronized JSONObject load(
        Context context,
        String expectedUserId
    ) throws Exception {

        if (expectedUserId == null ||
                expectedUserId.trim().isEmpty()) {

            throw new IllegalArgumentException(
                "Account identity required."
            );
        }

        JSONObject record = loadActive(context);

        if (record == null) {
            return null;
        }

        if (!expectedUserId.equals(
                record.getString("userId"))) {

            throw new SecurityException(
                "Guardian account mismatch."
            );
        }

        return record;
    }

    static synchronized JSONObject loadActive(
        Context context
    ) throws Exception {

        String currentFingerprint =
            OfflineGuardianSession.currentFingerprint();

        if (currentFingerprint == null) {
            return null;
        }

        String stored = preferences(context)
            .getString(RECORD_KEY, null);

        if (stored == null) {
            return null;
        }

        JSONObject envelope = new JSONObject(stored);

        if (envelope.getInt("version") != 3) {
            throw new SecurityException(
                "Unverified guardian storage version."
            );
        }

        byte[] iv = Base64.decode(
            envelope.getString("iv"),
            Base64.NO_WRAP
        );

        byte[] encrypted = Base64.decode(
            envelope.getString("ciphertext"),
            Base64.NO_WRAP
        );

        Cipher cipher =
            Cipher.getInstance(TRANSFORMATION);

        cipher.init(
            Cipher.DECRYPT_MODE,
            getKey(false),
            new GCMParameterSpec(128, iv)
        );

        byte[] decrypted =
            cipher.doFinal(encrypted);

        JSONObject record = new JSONObject(
            new String(
                decrypted,
                StandardCharsets.UTF_8
            )
        );

        String savedFingerprint =
            record.optString("sessionFingerprint", "");

        if (!OfflineGuardianSession.matches(
                savedFingerprint,
                OfflineGuardianSession.currentFingerprint()) ||
                !OfflineGuardianSession.matches(
                    savedFingerprint,
                    currentFingerprint)) {

            return null;
        }

        String userId = record.getString("userId");

        long savedAt = record.getLong("savedAt");

        JSONArray guardians =
            record.getJSONArray("guardians");

        if (userId.trim().isEmpty() ||
                userId.length() > 128 ||
                savedAt <= 0 ||
                guardians.length() > 100) {

            throw new SecurityException(
                "Invalid guardian storage record."
            );
        }

        return record;
    }

    public static synchronized long getCacheAge(
        Context context
    ) throws Exception {

        JSONObject record = loadActive(context);

        if (record == null) {
            return -1;
        }

        long age = System.currentTimeMillis() -
            record.getLong("savedAt");

        if (age < 0) {
            throw new SecurityException(
                "Invalid guardian cache timestamp."
            );
        }

        return age;
    }

    private static void clearLegacyStorage(
        Context context
    ) throws Exception {

        KeyStore keyStore =
            KeyStore.getInstance("AndroidKeyStore");

        keyStore.load(null);

        String[] aliases = {
            "myogun_offline_guardians_v1",
            "myogun_offline_guardians_v2"
        };

        for (String alias : aliases) {

            if (keyStore.containsAlias(alias)) {
                keyStore.deleteEntry(alias);
            }
        }

        String[] stores = {
            "myogun_secure_guardian_store",
            "myogun_secure_guardian_store_v2"
        };

        for (String store : stores) {

            boolean cleared =
                context.getSharedPreferences(
                    store,
                    Context.MODE_PRIVATE
                )
                .edit()
                .clear()
                .commit();

            if (!cleared) {

                throw new IllegalStateException(
                    "Legacy guardian cleanup failed."
                );
            }
        }
    }

    public static synchronized void clear(
        Context context
    ) throws Exception {

        clearLegacyStorage(context);

        KeyStore keyStore =
            KeyStore.getInstance("AndroidKeyStore");

        keyStore.load(null);

        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS);
        }

        boolean cleared = preferences(context)
            .edit()
            .remove(RECORD_KEY)
            .commit();

        if (!cleared) {
            throw new IllegalStateException(
                "Unable to clear guardian storage."
            );
        }
    }
}