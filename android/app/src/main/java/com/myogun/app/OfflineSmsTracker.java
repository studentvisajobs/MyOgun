package com.myogun.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

public final class OfflineSmsTracker {

    private static final String STORE =
        "myogun_sms_transmission_status";

    private OfflineSmsTracker() {}

    private static SharedPreferences preferences(
        Context context
    ) {

        return context.getSharedPreferences(
            STORE,
            Context.MODE_PRIVATE
        );
    }

    private static void validateId(String id) {

        if (id == null ||
                !id.matches("[a-fA-F0-9-]{36}")) {

            throw new IllegalArgumentException(
                "Invalid transmission identity."
            );
        }
    }

    private static void save(
        Context context,
        String id,
        JSONObject record
    ) throws Exception {

        boolean saved = preferences(context)
            .edit()
            .putString(id, record.toString())
            .commit();

        if (!saved) {

            throw new IllegalStateException(
                "Unable to save SMS status."
            );
        }
    }

    public static synchronized void begin(
        Context context,
        String id,
        int totalParts
    ) throws Exception {

        validateId(id);

        if (totalParts < 1 || totalParts > 20) {

            throw new IllegalArgumentException(
                "Invalid SMS part count."
            );
        }

        if (preferences(context).contains(id)) {

            throw new IllegalStateException(
                "Transmission already exists."
            );
        }

                String sessionFingerprint =
            OfflineGuardianSession.currentFingerprint();

        if (sessionFingerprint == null) {

            throw new SecurityException(
                "Authenticated emergency session required."
            );
        }

        JSONObject record = new JSONObject();

        record.put(
            "sessionFingerprint",
            sessionFingerprint
        );

        JSONArray sent = new JSONArray();

        JSONArray delivered = new JSONArray();

        for (int i = 0; i < totalParts; i++) {

            sent.put("PENDING");

            delivered.put("PENDING");
        }

        record.put("id", id);

        record.put("createdAt",
            System.currentTimeMillis());

        record.put("updatedAt",
            System.currentTimeMillis());

        record.put("totalParts", totalParts);

        record.put("sent", sent);

        record.put("delivered", delivered);

        record.put("status", "SUBMITTING");

        save(context, id, record);
    }

    public static synchronized void recordResult(
        Context context,
        String id,
        int part,
        boolean delivery,
        int resultCode
    ) throws Exception {

        validateId(id);

        String stored = preferences(context)
            .getString(id, null);

        if (stored == null) {
            return;
        }

        JSONObject record =
            new JSONObject(stored);

        int totalParts =
            record.getInt("totalParts");

        if (part < 0 || part >= totalParts) {
            return;
        }

        JSONArray sent =
            record.getJSONArray("sent");

        JSONArray delivered =
            record.getJSONArray("delivered");

        JSONArray target =
            delivery ? delivered : sent;

        if (!"PENDING".equals(
                target.getString(part))) {
            return;
        }

        target.put(
            part,
            resultCode == Activity.RESULT_OK
                ? "SUCCESS"
                : "FAILED"
        );

        int sentCount = 0;

        int failedCount = 0;

        int deliveredCount = 0;

        for (int i = 0; i < totalParts; i++) {

            if ("SUCCESS".equals(sent.getString(i))) {
                sentCount++;
            }

            if ("FAILED".equals(sent.getString(i))) {
                failedCount++;
            }

            if ("SUCCESS".equals(
                    delivered.getString(i))) {

                deliveredCount++;
            }
        }

        String status;

        if (failedCount == totalParts) {

            status = "FAILED";

        } else if (failedCount > 0) {

            status = "PARTIAL_FAILURE";

        } else if (sentCount == totalParts &&
                deliveredCount == totalParts) {

            status = "DELIVERED";

        } else if (sentCount == totalParts) {

            status = "SENT";

        } else {

            status = "SENDING";
        }

        record.put("status", status);

        record.put(
            "updatedAt",
            System.currentTimeMillis()
        );

        save(context, id, record);
    }

    static synchronized JSONObject load(
        Context context,
        String id
    ) throws Exception {

        validateId(id);

        String stored = preferences(context)
            .getString(id, null);

        return stored == null
            ? null
            : new JSONObject(stored);
    }

    static synchronized JSONObject loadForCurrentSession(
        Context context,
        String id
    ) throws Exception {

        JSONObject record = load(context, id);

        if (record == null) {
            return null;
        }

        if (!OfflineGuardianSession.matches(
                record.optString("sessionFingerprint", null),
                OfflineGuardianSession.currentFingerprint())) {

            return null;
        }

        return record;
    }

    static synchronized JSONObject latestForCurrentSession(
        Context context
    ) throws Exception {

        String fingerprint =
            OfflineGuardianSession.currentFingerprint();

        if (fingerprint == null) {
            return null;
        }

        JSONObject latest = null;

        for (Object value :
                preferences(context).getAll().values()) {

            if (!(value instanceof String)) {
                continue;
            }

            try {

                JSONObject record =
                    new JSONObject((String) value);

                if (!OfflineGuardianSession.matches(
                        fingerprint,
                        record.optString(
                            "sessionFingerprint",
                            null
                        ))) {

                    continue;
                }

                if (latest == null ||
                        record.getLong("createdAt") >
                            latest.getLong("createdAt")) {

                    latest = record;
                }

            } catch (Exception ignored) {}
        }

        return latest;
    }

    public static synchronized void markUnknown(
        Context context,
        String id
    ) throws Exception {

        JSONObject record = load(context, id);

        if (record == null) {
            return;
        }

        String status =
            record.optString("status");

        if ("SUBMITTING".equals(status) ||
                "SENDING".equals(status)) {

            record.put("status", "UNKNOWN");

            record.put(
                "updatedAt",
                System.currentTimeMillis()
            );

            save(context, id, record);
        }
    }
}