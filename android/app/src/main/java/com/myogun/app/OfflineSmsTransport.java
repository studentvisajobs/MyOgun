package com.myogun.app;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.telephony.SmsManager;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.UUID;

public final class OfflineSmsTransport {

    public static final String ACTION_SENT =
        "com.myogun.app.OFFLINE_SMS_SENT";

    public static final String ACTION_DELIVERED =
        "com.myogun.app.OFFLINE_SMS_DELIVERED";

    private OfflineSmsTransport() {}

    public static boolean hasPermission(Context context) {

        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isSupported(Context context) {

        return OfflineSmsService.supportsSms(context);
    }

    public static String createTransmissionId() {

        return UUID.randomUUID().toString();
    }

    @SuppressWarnings("deprecation")
    private static SmsManager getSmsManager(
        Context context
    ) {

        int subscriptionId =
            android.telephony.SubscriptionManager
                .getDefaultSmsSubscriptionId();

        if (!android.telephony.SubscriptionManager
                .isValidSubscriptionId(subscriptionId)) {

            throw new IllegalStateException(
                "No default SMS SIM configured."
            );
        }

        if (android.os.Build.VERSION.SDK_INT >= 31) {

            SmsManager manager =
                context.getSystemService(
                    SmsManager.class
                );

            if (manager == null) {
                return null;
            }

            return manager.createForSubscriptionId(
                subscriptionId
            );
        }

        return SmsManager
            .getSmsManagerForSubscriptionId(
                subscriptionId
            );
    }

    private static PendingIntent createCallback(
        Context context,
        String action,
        String transmissionId,
        int part,
        int totalParts
    ) {

        Intent intent = new Intent(context, OfflineSmsReceiver.class);
        intent.setAction(action);

        intent.setPackage(
            context.getPackageName()
        );

        intent.setData(
            android.net.Uri.parse(
                "myogun://sms/" +
                transmissionId + "/" +
                action + "/" + part
            )
        );

        intent.putExtra(
            "transmissionId",
            transmissionId
        );

        intent.putExtra("part", part);

        intent.putExtra(
            "totalParts",
            totalParts
        );

        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE |
            PendingIntent.FLAG_ONE_SHOT
        );
    }

    public static int send(
        Context context,
        String transmissionId,
        String phone,
        String message,
        String expectedSessionFingerprint
    ) {

        if (!OfflineGuardianSession.matches(
                expectedSessionFingerprint,
                OfflineGuardianSession.currentFingerprint())) {

            throw new SecurityException(
                "Emergency session has changed."
            );
        }

        if (!hasPermission(context)) {

            throw new SecurityException(
                "SMS permission required."
            );
        }

        if (!isSupported(context)) {

            throw new IllegalStateException(
                "SMS unsupported by this device."
            );
        }

        if (!OfflineSmsService.validPhone(phone)) {

            throw new IllegalArgumentException(
                "Invalid guardian phone number."
            );
        }

        if (message == null ||
                message.trim().isEmpty() ||
                message.length() > 1500) {

            throw new IllegalArgumentException(
                "Invalid emergency message."
            );
        }

        if (transmissionId == null ||
                !transmissionId.matches(
                    "[a-fA-F0-9-]{36}"
                )) {

            throw new IllegalArgumentException(
                "Invalid transmission identity."
            );
        }

        SmsManager manager =
            getSmsManager(context);

        if (manager == null) {

            throw new IllegalStateException(
                "SMS manager unavailable."
            );
        }

        ArrayList<String> parts =
            manager.divideMessage(message);

        if (parts.isEmpty() ||
                parts.size() > 20) {

            throw new IllegalArgumentException(
                "Invalid SMS message length."
            );
        }

        try {

            OfflineSmsTracker.begin(
                context,
                transmissionId,
                parts.size()
            );

        } catch (Exception error) {

            throw new IllegalStateException(
                "Unable to initialise SMS tracking.",
                error
            );
        }

        ArrayList<PendingIntent> sent =
            new ArrayList<>();

        ArrayList<PendingIntent> delivered =
            new ArrayList<>();

        for (int i = 0; i < parts.size(); i++) {

            sent.add(
                createCallback(
                    context,
                    ACTION_SENT,
                    transmissionId,
                    i,
                    parts.size()
                )
            );

            delivered.add(
                createCallback(
                    context,
                    ACTION_DELIVERED,
                    transmissionId,
                    i,
                    parts.size()
                )
            );
        }



        try {

            if (!OfflineGuardianSession.matches(
                    expectedSessionFingerprint,
                    OfflineGuardianSession.currentFingerprint())) {

                throw new SecurityException(
                    "Emergency session changed before SMS submission."
                );
            }

            if (parts.size() == 1) {

                manager.sendTextMessage(
                    phone,
                    null,
                    parts.get(0),
                    sent.get(0),
                    delivered.get(0)
                );

            } else {

                manager.sendMultipartTextMessage(
                    phone,
                    null,
                    parts,
                    sent,
                    delivered
                );
            }

        } catch (RuntimeException error) {

            try {

                OfflineSmsTracker.markUnknown(
                    context,
                    transmissionId
                );

            } catch (Exception ignored) {}

            // Preserve callbacks for potentially submitted SMS parts.

            throw error;
        }

        return parts.size();
    }
}