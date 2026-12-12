package com.myogun.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class OfflineSmsReceiver
        extends BroadcastReceiver {

    @Override
    public void onReceive(
        Context context,
        Intent intent
    ) {

        if (intent == null) {
            return;
        }

        String action = intent.getAction();

        boolean delivery =
            OfflineSmsTransport.ACTION_DELIVERED
                .equals(action);

        boolean sending =
            OfflineSmsTransport.ACTION_SENT
                .equals(action);

        if (!delivery && !sending) {
            return;
        }

        String transmissionId =
            intent.getStringExtra("transmissionId");

        int part =
            intent.getIntExtra("part", -1);

        int totalParts =
            intent.getIntExtra("totalParts", -1);

        if (transmissionId == null ||
                !transmissionId.matches(
                    "[a-fA-F0-9-]{36}"
                ) ||
                totalParts < 1 ||
                totalParts > 20 ||
                part < 0 ||
                part >= totalParts) {

            return;
        }

        try {

            org.json.JSONObject record =
                OfflineSmsTracker.load(
                    context,
                    transmissionId
                );

            if (record == null ||
                    record.getInt("totalParts") !=
                        totalParts) {

                return;
            }

            if (delivery) {

                // A callback alone does not establish
                // successful delivery.

                // Keep delivery unconfirmed until
                // carrier-specific report validation
                // has been tested on physical devices.

                return;
            }

            OfflineSmsTracker.recordResult(
                context,
                transmissionId,
                part,
                false,
                getResultCode()
            );

        } catch (Exception error) {

            android.util.Log.w(
                "MyOgunSms",
                "Unable to record SMS callback."
            );
        }
    }
}