package com.myogun.app;

import android.webkit.CookieManager;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

final class OfflineGuardianSession {

    private static final String SESSION_URL =
        "https://www.myogun.com/api/guardian/offline-contacts";

    private static final String COOKIE_NAME =
        "myogun_user_id";

    private OfflineGuardianSession() {}

    static String fingerprint(String cookies) {

        if (cookies == null ||
                cookies.trim().isEmpty()) {
            return null;
        }

        try {

            String token = null;

            for (String cookie : cookies.split(";")) {

                String entry = cookie.trim();

                int separator = entry.indexOf('=');

                if (separator <= 0) {
                    continue;
                }

                String name =
                    entry.substring(0, separator).trim();

                if (!COOKIE_NAME.equals(name)) {
                    continue;
                }

                if (token != null) {
                    return null;
                }

                token =
                    entry.substring(separator + 1).trim();
            }

            if (token == null ||
                    token.isEmpty() ||
                    token.length() > 8192) {
                return null;
            }

            MessageDigest digest =
                MessageDigest.getInstance("SHA-256");

            return Base64.encodeToString(
                digest.digest(
                    token.getBytes(StandardCharsets.UTF_8)
                ),
                Base64.NO_WRAP
            );

        } catch (Exception error) {
            return null;
        }
    }

    static String currentFingerprint() {

        try {

            return fingerprint(
                CookieManager.getInstance()
                    .getCookie(SESSION_URL)
            );

        } catch (Exception error) {
            return null;
        }
    }

    static boolean matches(
        String first,
        String second
    ) {

        if (first == null || second == null) {
            return false;
        }

        return MessageDigest.isEqual(
            first.getBytes(StandardCharsets.UTF_8),
            second.getBytes(StandardCharsets.UTF_8)
        );
    }
}