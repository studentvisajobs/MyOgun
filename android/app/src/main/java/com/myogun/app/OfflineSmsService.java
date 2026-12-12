package com.myogun.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class OfflineSmsService {

    private static final long MAX_LOCATION_AGE_MS =
        300000L;

    private OfflineSmsService() {}

    public static boolean supportsSms(Context context) {

        PackageManager manager =
            context.getPackageManager();

        if (android.os.Build.VERSION.SDK_INT >= 33) {

            return manager.hasSystemFeature(
                PackageManager.FEATURE_TELEPHONY_MESSAGING
            );
        }

        return manager.hasSystemFeature(
            PackageManager.FEATURE_TELEPHONY
        );
    }

    public static boolean validPhone(String phone) {

        return phone != null &&
            phone.matches("\\+[1-9]\\d{6,14}");
    }

    private static long locationAge(Location location) {

        if (location == null) {
            return -1;
        }

        return (
            SystemClock.elapsedRealtimeNanos() -
            location.getElapsedRealtimeNanos()
        ) / 1000000L;
    }

    private static boolean usableLocation(
        Location location
    ) {

        if (location == null) {
            return false;
        }

        double latitude = location.getLatitude();

        double longitude = location.getLongitude();

        long age = locationAge(location);

        return Double.isFinite(latitude) &&
            Double.isFinite(longitude) &&
            latitude >= -90 &&
            latitude <= 90 &&
            longitude >= -180 &&
            longitude <= 180 &&
            age >= 0 &&
            age <= MAX_LOCATION_AGE_MS;
    }

    private static String formatTime(long timestamp) {

        SimpleDateFormat format =
            new SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss 'UTC'",
                Locale.US
            );

        format.setTimeZone(
            TimeZone.getTimeZone("UTC")
        );

        return format.format(new Date(timestamp));
    }

    public static String buildMessage(
        Location location,
        boolean cached
    ) {

        StringBuilder message = new StringBuilder();

        message.append("MYOGUN EMERGENCY SOS\n");

        message.append(
            "I may be in danger and need urgent assistance.\n"
        );

        message.append(
            "Please contact me or seek emergency assistance.\n"
        );

        message.append(
            "Alert time: " +
            formatTime(System.currentTimeMillis()) +
            "\n"
        );

        if (usableLocation(location)) {

            String coordinates = String.format(
                Locale.US,
                "%.6f,%.6f",
                location.getLatitude(),
                location.getLongitude()
            );

            boolean lastKnown =
                cached || locationAge(location) > 30000L;

            message.append(
                lastKnown
                    ? "Last known location: "
                    : "Recent GPS location: "
            );

            message.append(coordinates);

            message.append("\n");

            message.append(
                "https://maps.google.com/?q=" +
                coordinates +
                "\n"
            );

            message.append(
                "Location time: " +
                formatTime(location.getTime()) +
                "\n"
            );

            if (location.hasAccuracy()) {

                message.append(
                    "Estimated accuracy: " +
                    Math.round(location.getAccuracy()) +
                    " metres\n"
                );
            }

            if (lastKnown) {

                message.append(
                    "Warning: My current location may have changed.\n"
                );
            }

        } else {

            message.append(
                "GPS location unavailable. Please contact me urgently.\n"
            );
        }

        message.append(
            "Emergency message prepared by MyOgun."
        );

        return message.toString();
    }

    public static void openSmsComposer(
        Context context,
        String phone,
        String message
    ) {

        if (!validPhone(phone)) {

            throw new IllegalArgumentException(
                "Invalid guardian phone number."
            );
        }

        if (message == null ||
                message.trim().isEmpty()) {

            throw new IllegalArgumentException(
                "Emergency message is empty."
            );
        }

        Intent intent = new Intent(
            Intent.ACTION_SENDTO,
            Uri.parse("smsto:" + phone)
        );

        intent.putExtra("sms_body", message);

        if (!(context instanceof android.app.Activity)) {

            intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
            );
        }

        context.startActivity(intent);
    }
}