package com.myogun.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class OfflineEmergencyActivity extends Activity {

    private static final int LOCATION_PERMISSION_REQUEST = 701;

    private OfflineLocationService locationService;

    private TextView gpsStatus;
    private TextView smsStatus;

    private android.location.Location emergencyLocation;

    private boolean cachedLocation = false;

    private boolean locationPermissionRequested = false;

    private boolean screenActive = false;

    private Button returnButton;

    private final android.os.Handler recoveryHandler =
        new android.os.Handler(
            android.os.Looper.getMainLooper()
        );

    private final java.util.concurrent.ExecutorService
        recoveryExecutor =
            java.util.concurrent.Executors
                .newSingleThreadExecutor();

    private boolean recoveryInFlight = false;
    private okhttp3.Call activeRecoveryCall;
    private boolean recoveryPending = false;

    private int recoveryGeneration = 0;

    private Runnable recoveryDeadline;

    private void cancelRecovery() {

        if (activeRecoveryCall != null) {
            activeRecoveryCall.cancel();
        }

        recoveryGeneration++;
        recoveryPending = false;

        if (recoveryDeadline != null) {
            recoveryHandler.removeCallbacks(
                recoveryDeadline
            );
            recoveryDeadline = null;
        }

        if (returnButton != null) {
            returnButton.setEnabled(true);
            returnButton.setText("Return to MyOgun");
        }
    }

    private void showRecoveryUnavailable(String message) {

        if (!screenActive ||
                isFinishing() ||
                isDestroyed()) {
            return;
        }

        new AlertDialog.Builder(this)
            .setTitle("Online service unavailable")
            .setMessage(
                message +
                "\n\nYou can continue using emergency SOS, " +
                "GPS and your saved guardians."
            )
            .setPositiveButton(
                "Stay in emergency mode", null
            )
            .show();
    }


    private void acquireEmergencyLocation() {

        if (!screenActive || gpsStatus == null) {
            return;
        }

        emergencyLocation = null;
        cachedLocation = false;

        if (locationService == null) {
            locationService =
                new OfflineLocationService(this);
        }

        if (!locationService.hasPermission()) {

            gpsStatus.setText(
                "GPS: Precise location permission required"
            );

            if (!locationPermissionRequested) {

                locationPermissionRequested = true;

                requestPermissions(
                    new String[] {
                        android.Manifest.permission.ACCESS_FINE_LOCATION,
                        android.Manifest.permission.ACCESS_COARSE_LOCATION
                    },
                    LOCATION_PERMISSION_REQUEST
                );
            }

            return;
        }

        gpsStatus.setText(
            "GPS: Acquiring location..."
        );

        locationService.acquire(
            new OfflineLocationService.Callback() {

                @Override
                public void onLocation(
                    android.location.Location location,
                    boolean cached
                ) {

                    if (!screenActive) {
                        return;
                    }

                    emergencyLocation =
                        new android.location.Location(location);

                    cachedLocation = cached;

                    String coordinates =
                        String.format(
                            java.util.Locale.US,
                            "%.6f, %.6f",
                            location.getLatitude(),
                            location.getLongitude()
                        );

                    String accuracy =
                        location.hasAccuracy()
                            ? Math.round(location.getAccuracy()) + " m"
                            : "Unknown";

                    gpsStatus.setText(
                        (cached
                            ? "GPS: Last known location"
                            : "GPS: Location acquired") +
                        "\n" + coordinates +
                        "\nEstimated accuracy: " + accuracy
                    );
                }

                @Override
                public void onUnavailable(String reason) {

                    if (!screenActive) {
                        return;
                    }

                    emergencyLocation = null;

                    gpsStatus.setText(
                        "GPS: Unavailable\n" + reason
                    );
                }
            }
        );
    }

    @Override
    public void onRequestPermissionsResult(
        int requestCode,
        String[] permissions,
        int[] grantResults
    ) {

        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        );

        if (requestCode == 702) {

            updateSmsPermissionStatus();

            return;
        }

        if (requestCode == LOCATION_PERMISSION_REQUEST) {

            if (locationService != null &&
                    locationService.hasPermission()) {

                acquireEmergencyLocation();

            } else if (gpsStatus != null) {

                gpsStatus.setText(
                    "GPS: Permission not granted"
                );
            }
        }
    }

    @Override
    protected void onResume() {

        super.onResume();

        screenActive = true;
        recoverLatestSmsTransmission();
        updateSmsPermissionStatus();

        acquireEmergencyLocation();
    }

    @Override
    protected void onPause() {

        smsHandler.removeCallbacks(smsStatusPoll);

        screenActive = false;

        if (locationService != null) {
            locationService.cancel();
        }

        emergencyLocation = null;

        cancelRecovery();
        super.onPause();
    }

    @Override
    protected void onDestroy() {

        smsHandler.removeCallbacks(smsStatusPoll);

        screenActive = false;

        if (locationService != null) {
            locationService.cancel();
        }

        cancelRecovery();
        recoveryExecutor.shutdownNow();
        super.onDestroy();
    }


    private int dp(int value) {
        return Math.round(
            value * getResources().getDisplayMetrics().density
        );
    }

    private GradientDrawable background(
        String color, int radius
    ) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(Color.parseColor(color));
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private TextView text(
        String value, int size, String color
    ) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Color.parseColor(color));
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private void addSpace(
        LinearLayout layout, int height
    ) {
        android.view.View space = new android.view.View(this);
        layout.addView(
            space,
            new LinearLayout.LayoutParams(1, dp(height))
        );
    }

    private void activateOfflineSOS() {
        cancelRecovery();

        if (!OfflineSmsService.supportsSms(this)) {

            new AlertDialog.Builder(this)
                .setTitle("SMS unavailable")
                .setMessage(
                    "This device does not report SMS support. " +
                    "No emergency alert has been sent."
                )
                .setPositiveButton("OK", null)
                .show();

            return;
        }

        try {

            org.json.JSONObject record =
                OfflineGuardianStore.loadActive(this);

            if (record == null) {

                showEmergencyError(
                    "No offline guardians configured. " +
                    "Connect to the internet and synchronise " +
                    "your Guardian Circle."
                );

                return;
            }

            org.json.JSONArray guardians =
                record.getJSONArray("guardians");

            long savedAt = record.getLong("savedAt");

            long cacheAge =
                System.currentTimeMillis() - savedAt;

            if (cacheAge < 0) {

                showEmergencyError(
                    "Guardian cache timestamp is invalid."
                );

                return;
            }

            java.util.ArrayList<String> names =
                new java.util.ArrayList<>();

            java.util.ArrayList<String> phones =
                new java.util.ArrayList<>();

            for (int i = 0; i < guardians.length(); i++) {

                org.json.JSONObject guardian =
                    guardians.getJSONObject(i);

                String name =
                    guardian.optString("name", "Guardian");

                String phone =
                    guardian.optString("phone", "");

                if (!OfflineSmsService.validPhone(phone) ||
                        phones.contains(phone)) {

                    continue;
                }

                names.add(name + " (" + phone + ")");

                phones.add(phone);
            }

            if (phones.isEmpty()) {

                showEmergencyError(
                    "No valid guardian phone numbers saved."
                );

                return;
            }

            String warning =
                "Select a saved guardian. " +
                "You must confirm the recipient and send " +
                "the message in your SMS application.";

            if (cacheAge >= 86400000L) {

                warning +=
                    "\n\nWarning: Guardian details may be outdated.";
            }

            final String[] options =
                names.toArray(new String[0]);

            new AlertDialog.Builder(this)
                .setTitle("Emergency SOS")
                .setMessage(warning)
                .setPositiveButton(
                    "Choose guardian",
                    (dialog, which) -> {

                        new AlertDialog.Builder(this)
                            .setTitle("Select guardian")
                            .setItems(
                                options,
                                (selection, index) -> {

                                    prepareGuardianSms(
                                        record,
                                        phones.get(index)
                                    );
                                }
                            )
                            .setNegativeButton("Cancel", null)
                            .show();
                    }
                )
                .setNegativeButton("Cancel", null)
                .show();

        } catch (Exception error) {

            showEmergencyError(
                "Unable to access saved guardian contacts."
            );
        }
    }

    private boolean isGuardianStillAuthorised(
        org.json.JSONObject originalRecord,
        String phone
    ) throws Exception {

        org.json.JSONObject currentRecord =
            OfflineGuardianStore.loadActive(this);

        if (currentRecord == null ||
                !OfflineSmsService.validPhone(phone)) {
            return false;
        }

        if (!originalRecord.getString("userId").equals(
                currentRecord.getString("userId"))) {
            return false;
        }

        if (!OfflineGuardianSession.matches(
                originalRecord.getString("sessionFingerprint"),
                currentRecord.getString("sessionFingerprint"))) {
            return false;
        }

        org.json.JSONArray guardians =
            currentRecord.getJSONArray("guardians");

        for (int i = 0; i < guardians.length(); i++) {

            if (phone.equals(
                    guardians.getJSONObject(i)
                        .optString("phone"))) {

                return true;
            }
        }

        return false;
    }

    private String buildCurrentEmergencyMessage() {

        android.location.Location location = null;

        if (locationService != null &&
                locationService.hasPermission() &&
                emergencyLocation != null) {

            location = new android.location.Location(
                emergencyLocation
            );
        }

        return OfflineSmsService.buildMessage(
            location,
            cachedLocation
        );
    }

    private void prepareGuardianSms(
        org.json.JSONObject originalRecord,
        String phone
    ) {

        try {

            if (!isGuardianStillAuthorised(
                    originalRecord, phone)) {

                showEmergencyError(
                    "Guardian authorisation has changed."
                );

                return;
            }

            new AlertDialog.Builder(this)
                .setTitle("Send emergency SOS")
                .setMessage(
                    "Send an emergency SMS to " +
                    phone +
                    "?\n\nYour available location will be included. " +
                    "Standard SMS charges may apply."
                )
                .setPositiveButton(
                    "Send directly",
                    (dialog, which) ->
                        sendDirectGuardianSms(
                            originalRecord,
                            phone
                        )
                )
                .setNeutralButton(
                    "Manual SMS",
                    (dialog, which) ->
                        openManualGuardianSms(
                            originalRecord,
                            phone
                        )
                )
                .setNegativeButton("Cancel", null)
                .show();

        } catch (Exception error) {

            showEmergencyError(
                "Unable to verify guardian authorisation."
            );
        }
    }

    private void openManualGuardianSms(
        org.json.JSONObject originalRecord,
        String phone
    ) {

        try {

            if (!isGuardianStillAuthorised(
                    originalRecord, phone)) {

                showEmergencyError(
                    "Guardian authorisation has changed."
                );

                return;
            }

            OfflineSmsService.openSmsComposer(
                this,
                phone,
                buildCurrentEmergencyMessage()
            );

            if (smsStatus != null) {

                smsStatus.setText(
                    "SMS prepared. Sending and delivery not verified."
                );
            }

        } catch (Exception error) {

            showEmergencyError(
                "Unable to open the SMS application."
            );
        }
    }

    private void recoverLatestSmsTransmission() {
        activeSmsTransmissionId = null;
        activeSmsSessionFingerprint = null;

        try {
            org.json.JSONObject record =
                OfflineSmsTracker.latestForCurrentSession(this);

            if (record == null) return;

            activeSmsTransmissionId = record.getString("id");
            activeSmsSessionFingerprint =
                record.getString("sessionFingerprint");

            long age = System.currentTimeMillis() -
                record.getLong("createdAt");

            age = age < 0 ? 120000L : Math.min(age, 120000L);

            smsTrackingStartedAt =
                android.os.SystemClock.elapsedRealtime() - age;

        } catch (Exception error) {
            activeSmsTransmissionId = null;
            activeSmsSessionFingerprint = null;
        }
    }

    private boolean hasRecentSmsTransmission() throws Exception {
        org.json.JSONObject record =
            OfflineSmsTracker.latestForCurrentSession(this);

        if (record == null) return false;

        long age = System.currentTimeMillis() -
            record.getLong("createdAt");

        return (age < 0 || age < 120000L) &&
            !"FAILED".equals(record.optString("status"));
    }

    private void sendDirectGuardianSms(
        org.json.JSONObject originalRecord,
        String phone
    ) {
        boolean warn;

        try {
            warn = hasRecentSmsTransmission();
        } catch (Exception error) {
            warn = true;
        }

        if (warn) {
            new AlertDialog.Builder(this)
                .setTitle("Possible duplicate emergency alert")
                .setMessage(
                    "A recent SMS may already have been submitted, " +
                    "or its status could not be verified.\n\n" +
                    "Send again if you still need assistance."
                )
                .setPositiveButton(
                    "Send another SOS",
                    (dialog, which) ->
                        submitDirectGuardianSms(originalRecord, phone)
                )
                .setNegativeButton("Cancel", null)
                .show();
            return;
        }

        submitDirectGuardianSms(originalRecord, phone);
    }

    private void submitDirectGuardianSms(
        org.json.JSONObject originalRecord,
        String phone
    ) {

        try {

            if (!isGuardianStillAuthorised(
                    originalRecord, phone)) {

                showEmergencyError(
                    "Guardian authorisation has changed."
                );

                return;
            }

            if (!OfflineSmsTransport.hasPermission(this)) {

                new AlertDialog.Builder(this)
                    .setTitle("Enable direct emergency SMS")
                    .setMessage(
                        "MyOgun requires SMS permission to send " +
                        "emergency alerts directly to your guardian. " +
                        "After granting permission, activate SOS again."
                    )
                    .setPositiveButton(
                        "Enable",
                        (dialog, which) ->
                            requestPermissions(
                                new String[]{
                                    android.Manifest.permission.SEND_SMS
                                },
                                702
                            )
                    )
                    .setNeutralButton(
                        "Manual SMS",
                        (dialog, which) ->
                            openManualGuardianSms(
                                originalRecord,
                                phone
                            )
                    )
                    .setNegativeButton("Cancel", null)
                    .show();

                return;
            }

            if (!OfflineSmsTransport.isSupported(this)) {

                showEmergencyError(
                    "Direct SMS is unavailable on this device."
                );

                return;
            }

        } catch (Exception error) {

            showEmergencyError(
                "Unable to prepare direct emergency SMS."
            );

            return;
        }

        String transmissionId =
            OfflineSmsTransport.createTransmissionId();

        try {

            int parts = OfflineSmsTransport.send(
                this,
                transmissionId,
                phone,
                buildCurrentEmergencyMessage(),
                originalRecord.getString("sessionFingerprint")
            );

            startSmsStatusTracking(
                transmissionId,
                originalRecord.getString("sessionFingerprint")
            );

        } catch (Exception error) {
            smsHandler.removeCallbacks(smsStatusPoll);

            activeSmsTransmissionId = null;
            activeSmsSessionFingerprint = null;

            try {
                org.json.JSONObject record =
                    OfflineSmsTracker.loadForCurrentSession(
                        this,
                        transmissionId
                    );

                if (record != null) {
                    startSmsStatusTracking(
                        transmissionId,
                        record.getString("sessionFingerprint")
                    );
                }
            } catch (Exception ignored) {}

            if (activeSmsTransmissionId == null && smsStatus != null) {

                smsStatus.setText(
                    "Direct SMS unsuccessful or unconfirmed."
                );
            }

            new AlertDialog.Builder(this)
                .setTitle("SMS transmission unconfirmed")
                .setMessage(
                    "MyOgun could not confirm SMS submission. " +
                    "Check your default SMS SIM, permission " +
                    "and cellular service.\n\n" +
                    "Sending again may create a duplicate alert."
                )
                .setPositiveButton("OK", null)
                .show();
        }
    }

    private String activeSmsTransmissionId;
    private String activeSmsSessionFingerprint;
    private long smsTrackingStartedAt;

    private final android.os.Handler smsHandler =
        new android.os.Handler(
            android.os.Looper.getMainLooper()
        );

    private final Runnable smsStatusPoll =
        () -> refreshSmsTransmissionStatus();

    private void startSmsStatusTracking(
        String transmissionId,
        String sessionFingerprint
    ) {
        activeSmsTransmissionId = transmissionId;
        activeSmsSessionFingerprint = sessionFingerprint;

        smsTrackingStartedAt =
            android.os.SystemClock.elapsedRealtime();

        refreshSmsTransmissionStatus();
    }

    private void refreshSmsTransmissionStatus() {

        smsHandler.removeCallbacks(smsStatusPoll);

        if (!screenActive ||
                smsStatus == null ||
                activeSmsTransmissionId == null) {
            return;
        }

        if (!OfflineGuardianSession.matches(
                activeSmsSessionFingerprint,
                OfflineGuardianSession.currentFingerprint())) {

            activeSmsTransmissionId = null;
            activeSmsSessionFingerprint = null;

            smsStatus.setText("SMS: Session changed.");
            return;
        }

        try {
            org.json.JSONObject record =
                OfflineSmsTracker.loadForCurrentSession(this, activeSmsTransmissionId);

            if (record == null) {
                smsStatus.setText(
                    "SMS: Transmission status unavailable."
                );
                return;
            }

            String status =
                record.optString("status", "UNKNOWN");

            switch (status) {

                case "SENT":
                case "DELIVERED":
                    smsStatus.setText(
                        "SMS: Sent.\nGuardian delivery not confirmed."
                    );
                    return;

                case "FAILED":
                    smsStatus.setText(
                        "SMS: Sending failed."
                    );
                    return;

                case "PARTIAL_FAILURE":
                    smsStatus.setText(
                        "SMS: Some message parts failed."
                    );
                    break;

                case "UNKNOWN":
                    smsStatus.setText(
                        "SMS: Transmission unconfirmed."
                    );
                    break;

                default:
                    smsStatus.setText(
                        "SMS: Sending..."
                    );
            }

            long elapsed =
                android.os.SystemClock.elapsedRealtime() -
                smsTrackingStartedAt;

            if (elapsed >= 120000L) {

                OfflineSmsTracker.markUnknown(
                    this,
                    activeSmsTransmissionId
                );

                if (!"PARTIAL_FAILURE".equals(status)) {
                    smsStatus.setText(
                        "SMS: Sending could not be confirmed."
                    );
                }

                return;
            }

            smsHandler.postDelayed(
                smsStatusPoll,
                1000L
            );

        } catch (Exception error) {
            smsStatus.setText(
                "SMS: Status verification unavailable."
            );
        }
    }

    private void updateSmsPermissionStatus() {

        if (smsStatus == null) {
            return;
        }

        if (activeSmsTransmissionId != null) {
            refreshSmsTransmissionStatus();
            return;
        }

        if (!OfflineSmsTransport.isSupported(this)) {
            smsStatus.setText(
                "SMS: Device support unavailable."
            );
        } else if (OfflineSmsTransport.hasPermission(this)) {
            smsStatus.setText(
                "SMS: Direct transmission enabled."
            );
        } else {
            smsStatus.setText(
                "SMS: Permission required. Manual SMS available."
            );
        }
    }

    private void showEmergencyError(String reason) {

        new AlertDialog.Builder(this)
            .setTitle("Emergency SOS")
            .setMessage(
                reason + "\n\nNo emergency alert has been sent."
            )
            .setPositiveButton("OK", null)
            .show();
    }

    private String guardianAvailability() {

        try {
            org.json.JSONObject record =
                OfflineGuardianStore.loadActive(this);

            if (record == null) {
                return "Guardian contacts: Not configured";
            }

            int count = record
                .getJSONArray("guardians")
                .length();

            if (count == 0) {
                return "No authorised guardians saved";
            }

            long age = System.currentTimeMillis() -
                record.getLong("savedAt");

            if (age < 0) {
                return "Guardian cache timestamp invalid";
            }

            long minutes = age / 60000L;
            long hours = minutes / 60L;
            long days = hours / 24L;

            String updated;

            if (minutes < 1) {
                updated = "Just now";
            } else if (minutes < 60) {
                updated = minutes + " minute(s) ago";
            } else if (hours < 24) {
                updated = hours + " hour(s) ago";
            } else {
                updated = days + " day(s) ago";
            }

            String message =
                "Saved guardians: " + count +
                "\nLast synchronised: " + updated;

            if (hours >= 24) {
                message +=
                    "\nWarning: Guardian details may be outdated.";
            }

            return message;

        } catch (Exception error) {

            return "Guardian storage unavailable";
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(
            Color.parseColor("#101B17")
        );

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(24), dp(24), dp(24), dp(24));

        scroll.addView(root);

        ViewCompat.setOnApplyWindowInsetsListener(
            root,
            (view, insets) -> {
                androidx.core.graphics.Insets bars =
                    insets.getInsets(
                        WindowInsetsCompat.Type.systemBars()
                    );

                view.setPadding(
                    dp(24) + bars.left,
                    dp(24) + bars.top,
                    dp(24) + bars.right,
                    dp(24) + bars.bottom
                );

                return insets;
            }
        );

        TextView brand = text("MyOgun", 34, "#4ADE80");
        brand.setTypeface(null, Typeface.BOLD);
        root.addView(brand);

        addSpace(root, 24);

        TextView heading = text(
            "Offline Emergency", 24, "#FFFFFF"
        );
        heading.setTypeface(null, Typeface.BOLD);
        root.addView(heading);

        addSpace(root, 8);

        root.addView(text(
            "Native emergency interface",
            15,
            "#FBBF24"
        ));

        addSpace(root, 32);

        Button sos = new Button(this);
        sos.setText("SOS");
        sos.setTextSize(36);
        sos.setTypeface(null, Typeface.BOLD);
        sos.setTextColor(Color.WHITE);
        sos.setContentDescription("Activate emergency SOS");
        sos.setBackground(background("#DC2626", 100));

        root.addView(
            sos,
            new LinearLayout.LayoutParams(dp(180), dp(180))
        );

        sos.setOnClickListener(view -> activateOfflineSOS());

        addSpace(root, 12);

        root.addView(text(
            "Activate emergency",
            16,
            "#FFFFFF"
        ));

        addSpace(root, 28);

        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setPadding(dp(16), dp(16), dp(16), dp(16));
        status.setBackground(background("#1B2C24", 16));

        status.addView(text(
            guardianAvailability(),
            15,
            "#FBBF24"
        ));

        addSpace(status, 14);

        gpsStatus = text(
            "GPS: Waiting for location",
            15,
            "#FBBF24"
        );

        status.addView(gpsStatus);

        gpsStatus.setOnClickListener(view -> {

            locationPermissionRequested = false;

            acquireEmergencyLocation();
        });

        addSpace(status, 14);

        smsStatus = text(
            OfflineSmsService.supportsSms(this)
                ? "SMS: Supported by device"
                : "SMS: Device support unavailable",
            15,
            "#FBBF24"
        );

        status.addView(smsStatus);

        root.addView(
            status,
            new LinearLayout.LayoutParams(-1, -2)
        );

        addSpace(root, 24);

        returnButton = new Button(this);
        Button back = returnButton;
        back.setText("Return to MyOgun");
        back.setAllCaps(false);
        back.setTextColor(Color.WHITE);
        back.setBackground(background("#244C36", 12));
        back.setOnClickListener(view -> returnToMyOgun());

        root.addView(
            back,
            new LinearLayout.LayoutParams(-1, dp(52))
        );

        addSpace(root, 20);

        root.addView(text(
            "Protect your life with a simple app.",
            13,
            "#9CA3AF"
        ));

        setContentView(scroll);
    }

    private void returnToMyOgun() {

        if (!screenActive ||
                isFinishing() ||
                isDestroyed() ||
                recoveryPending) {
            return;
        }

        if (!MainActivity.hasInternetConnection(this)) {

            showRecoveryUnavailable(
                "Internet access is currently unavailable."
            );

            return;
        }

        if (recoveryInFlight) {

            showRecoveryUnavailable(
                "A previous server check is still completing. " +
                "Please try again shortly."
            );

            return;
        }

        recoveryPending = true;
        recoveryInFlight = true;

        final int generation = ++recoveryGeneration;

        final okhttp3.Call call =
            MyOgunServerHealth.createCall();

        activeRecoveryCall = call;

        if (returnButton != null) {
            returnButton.setEnabled(false);
            returnButton.setText("Checking MyOgun...");
        }

        recoveryDeadline = () -> {

            if (generation != recoveryGeneration ||
                    !recoveryPending) {
                return;
            }

            cancelRecovery();

            showRecoveryUnavailable(
                "MyOgun did not respond in time."
            );
        };

        recoveryHandler.postDelayed(
            recoveryDeadline,
            15000L
        );

        recoveryExecutor.execute(() -> {

            MyOgunServerHealth.Result result =
                MyOgunServerHealth.check(call);

            recoveryHandler.post(() -> {

                if (activeRecoveryCall != call) {
                    return;
                }

                activeRecoveryCall = null;
                recoveryInFlight = false;

                if (generation != recoveryGeneration ||
                        !recoveryPending ||
                        !screenActive ||
                        isFinishing() ||
                        isDestroyed()) {
                    return;
                }

                cancelRecovery();

                if (result !=
                        MyOgunServerHealth.Result.HEALTHY ||
                        !MainActivity.hasInternetConnection(this)) {

                    showRecoveryUnavailable(
                        "MyOgun online services are not ready."
                    );

                    return;
                }

                openOnlineMyOgun();
            });
        });
    }

    private void openOnlineMyOgun() {

        android.content.Intent intent =
            new android.content.Intent(
                this,
                MainActivity.class
            );

        intent.setAction("com.myogun.app.RETURN_ONLINE");

        intent.addFlags(
            android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP |
            android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        startActivity(intent);
        finish();
    }

    @Override

    public void onBackPressed() {
        returnToMyOgun();
    }
}