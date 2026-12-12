package com.myogun.app;

import android.webkit.CookieManager;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.net.URL;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

import org.json.JSONArray;
import org.json.JSONObject;

@CapacitorPlugin(name = "OfflineGuardian")
public class OfflineGuardianPlugin extends Plugin {

    private static final String API_URL =
        "https://www.myogun.com/api/guardian/offline-contacts";

    private static final int MAX_RESPONSE_BYTES = 262144;

    private final Object storageLock = new Object();

    private long generation = 0;

    @PluginMethod
    public void saveContacts(PluginCall call) {

        final long requestGeneration;

        synchronized (storageLock) {
            requestGeneration = ++generation;
        }

        final String cookies =
            CookieManager.getInstance().getCookie(API_URL);

        final String sessionFingerprint =
            OfflineGuardianSession.fingerprint(cookies);

        if (sessionFingerprint == null) {

            try {

                synchronized (storageLock) {

                    if (requestGeneration == generation) {

                        OfflineGuardianStore.clear(
                            getContext()
                        );
                    }
                }

            } catch (Exception error) {

                call.reject(
                    "Guardian session cleanup failed."
                );

                return;
            }

            call.reject("Authenticated session required.");
            return;
        }

        new Thread(() -> {

            HttpsURLConnection connection = null;

            try {
                connection = (HttpsURLConnection)
                    new URL(API_URL).openConnection();

                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);

                connection.setRequestProperty(
                    "Cookie", cookies
                );

                connection.setRequestProperty(
                    "Accept", "application/json"
                );

                connection.setRequestProperty(
                    "Cache-Control", "no-store"
                );

                int status = connection.getResponseCode();

                if (status == 401 || status == 403) {

                    synchronized (storageLock) {
                        if (requestGeneration == generation) {
                            OfflineGuardianStore.clear(
                                getContext()
                            );
                        }
                    }

                    call.reject("Guardian session expired.");
                    return;
                }

                if (status != 200) {
                    call.reject("Guardian server unavailable.");
                    return;
                }

                ByteArrayOutputStream output =
                    new ByteArrayOutputStream();

                try (InputStream input =
                        connection.getInputStream()) {

                    byte[] buffer = new byte[4096];
                    int length;

                    while ((length = input.read(buffer)) != -1) {

                        if (output.size() + length >
                                MAX_RESPONSE_BYTES) {

                            throw new SecurityException(
                                "Guardian response too large."
                            );
                        }

                        output.write(buffer, 0, length);
                    }
                }

                JSONObject data = new JSONObject(
                    new String(
                        output.toByteArray(),
                        StandardCharsets.UTF_8
                    )
                );

                if (!data.optBoolean("success", false)) {
                    throw new SecurityException(
                        "Invalid guardian response."
                    );
                }

                String userId = data.getString("userId");

                JSONArray contacts =
                    data.getJSONArray("contacts");

                if (userId.trim().isEmpty() ||
                        userId.length() > 128 ||
                        contacts.length() > 100) {

                    throw new SecurityException(
                        "Invalid guardian account."
                    );
                }

                JSONArray validated = new JSONArray();

                for (int i = 0; i < contacts.length(); i++) {

                    JSONObject contact =
                        contacts.getJSONObject(i);

                    String id = contact.getString("id");
                    String name = contact.getString("name");
                    String phone = contact.getString("phone");

                    if (id.trim().isEmpty() ||
                            id.length() > 128 ||
                            name.length() > 200 ||
                            !phone.matches("\\+[1-9]\\d{6,14}")) {

                        throw new SecurityException(
                            "Invalid guardian contact."
                        );
                    }

                    JSONObject clean = new JSONObject();

                    clean.put("id", id);
                    clean.put("name", name);
                    clean.put("phone", phone);

                    validated.put(clean);
                }

                synchronized (storageLock) {

                    if (requestGeneration != generation) {
                        call.reject(
                            "Guardian synchronisation cancelled."
                        );
                        return;
                    }

                    String currentCookies =
                        CookieManager.getInstance()
                            .getCookie(API_URL);

                    if (!OfflineGuardianSession.matches(sessionFingerprint, OfflineGuardianSession.fingerprint(currentCookies))) {
                        call.reject(
                            "Account session changed."
                        );
                        return;
                    }

                    OfflineGuardianStore.save(
                        getContext(),
                        userId,
                        sessionFingerprint,
                        validated
                    );
                }

                JSObject result = new JSObject();

                result.put("success", true);
                result.put("count", validated.length());

                call.resolve(result);

            } catch (Exception error) {

                call.reject(
                    "Unable to synchronise authorised guardians."
                );

            } finally {

                if (connection != null) {
                    connection.disconnect();
                }
            }

        }).start();
    }

    @PluginMethod
    public void getStatus(PluginCall call) {

        String userId = call.getString("userId");

        if (userId == null ||
                userId.trim().isEmpty()) {

            call.reject("Account identity required.");
            return;
        }

        try {
            synchronized (storageLock) {

                JSONObject record =
                    OfflineGuardianStore.load(
                        getContext(),
                        userId
                    );

                JSObject result = new JSObject();

                result.put("configured", record != null);

                if (record != null) {

                    result.put(
                        "count",
                        record.getJSONArray("guardians").length()
                    );

                    result.put(
                        "savedAt",
                        record.getLong("savedAt")
                    );
                }

                call.resolve(result);
            }

        } catch (Exception error) {

            call.reject(
                "Unable to verify offline guardian storage."
            );
        }
    }

    @PluginMethod
    public void clearContacts(PluginCall call) {

        try {
            synchronized (storageLock) {

                generation++;

                OfflineGuardianStore.clear(getContext());
            }

            JSObject result = new JSObject();

            result.put("success", true);

            call.resolve(result);

        } catch (Exception error) {

            call.reject(
                "Unable to clear offline guardian contacts."
            );
        }
    }
}