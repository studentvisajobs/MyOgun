package com.myogun.app;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    private static final String ACTION_OFFLINE_SOS =
        "com.myogun.app.OPEN_OFFLINE_SOS";

    private static final String ACTION_RETURN_ONLINE =
        "com.myogun.app.RETURN_ONLINE";

    private final Handler networkHandler =
        new Handler(Looper.getMainLooper());

    private boolean foreground = false;
    private boolean openingOffline = false;
    private boolean reloadRequired = false;
    private boolean emergencyRequested = false;

    private final MyOgunServerMonitor serverMonitor =
        new MyOgunServerMonitor(() -> {
            if (!foreground ||
                    openingOffline ||
                    isFinishing() ||
                    isDestroyed()) {
                return;
            }

            onMyOgunPageFailure();
        });

    private static final long PAGE_LOAD_TIMEOUT_MS = 20000L;

    private boolean pageLoading = false;

    private final Runnable pageLoadTimeout = new Runnable() {
        @Override
        public void run() {
            if (!foreground ||
                    openingOffline ||
                    !pageLoading ||
                    isFinishing() ||
                    isDestroyed()) {
                return;
            }

            cancelPageWatchdog();
            onMyOgunPageFailure();
        }
    };

    void startPageWatchdog() {
        if (openingOffline ||
                isFinishing() ||
                isDestroyed()) {
            return;
        }

        boolean alreadyLoading = pageLoading;
        pageLoading = true;

        if (foreground && !alreadyLoading) {
            networkHandler.removeCallbacks(pageLoadTimeout);
            networkHandler.postDelayed(
                pageLoadTimeout,
                PAGE_LOAD_TIMEOUT_MS
            );
        }
    }

    void cancelPageWatchdog() {
        pageLoading = false;
        networkHandler.removeCallbacks(pageLoadTimeout);
    }

    public static boolean hasInternetConnection(Context context) {
        try {
            ConnectivityManager manager =
                (ConnectivityManager) context.getSystemService(
                    Context.CONNECTIVITY_SERVICE
                );

            if (manager == null) return false;

            Network network = manager.getActiveNetwork();

            if (network == null) return false;

            NetworkCapabilities capabilities =
                manager.getNetworkCapabilities(network);

            return capabilities != null &&
                capabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET
                ) &&
                capabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED
                );

        } catch (Exception error) {
            return false;
        }
    }

    private final Runnable networkCheck = new Runnable() {
        @Override
        public void run() {
            if (!foreground) return;

            evaluateConnection();

            if (foreground && !openingOffline) {
                networkHandler.postDelayed(this, 1500L);
            }
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        pageLoading = true;
        registerPlugin(OfflineGuardianPlugin.class);
        super.onCreate(savedInstanceState);

        if (getBridge() != null) {
            getBridge().setWebViewClient(
                new MyOgunWebViewClient(
                    getBridge(), this
                )
            );
        }
        processIntent(getIntent());
    }

    private void processIntent(Intent intent) {
        if (intent == null) return;

        String action = intent.getAction();

        if (ACTION_OFFLINE_SOS.equals(action)) {
            emergencyRequested = true;
            intent.setAction(Intent.ACTION_MAIN);
        }

        if (ACTION_RETURN_ONLINE.equals(action)) {
            emergencyRequested = false;
            reloadRequired = true;
            intent.setAction(Intent.ACTION_MAIN);
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        foreground = true;
        serverMonitor.start();
        openingOffline = false;

        networkHandler.removeCallbacks(pageLoadTimeout);

        if (pageLoading) {
            networkHandler.postDelayed(
                pageLoadTimeout,
                PAGE_LOAD_TIMEOUT_MS
            );
        }

        networkHandler.removeCallbacks(networkCheck);
        networkHandler.post(networkCheck);
    }

    @Override
    public void onPause() {
        foreground = false;
        networkHandler.removeCallbacks(networkCheck);
        networkHandler.removeCallbacks(pageLoadTimeout);
        serverMonitor.stop();
        super.onPause();
    }

    @Override
    public void onDestroy() {
        foreground = false;
        networkHandler.removeCallbacks(networkCheck);
        cancelPageWatchdog();
        serverMonitor.destroy();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        processIntent(intent);

        if (foreground) {
            networkHandler.removeCallbacks(networkCheck);
            networkHandler.post(networkCheck);
        }
    }

    private void evaluateConnection() {
        if (!foreground || openingOffline) return;

        if (emergencyRequested ||
                !hasInternetConnection(this)) {

            emergencyRequested = false;
            reloadRequired = true;
            openOfflineEmergency();
            return;
        }

        if (reloadRequired &&
                getBridge() != null &&
                getBridge().getWebView() != null) {

            reloadRequired = false;
            cancelPageWatchdog();
            startPageWatchdog();

            getBridge().getWebView().loadUrl(
                "https://www.myogun.com"
            );
        }
    }

    void onMyOgunPageFailure() {
        cancelPageWatchdog();
        if (isFinishing() || isDestroyed()) return;
        if (openingOffline) return;

        emergencyRequested = true;
        reloadRequired = true;

        if (foreground) {
            networkHandler.removeCallbacks(networkCheck);
            networkHandler.post(networkCheck);
        }
    }

    private void openOfflineEmergency() {
        if (openingOffline) return;

        openingOffline = true;
        serverMonitor.stop();
        cancelPageWatchdog();

        Intent intent = new Intent(
            this,
            OfflineEmergencyActivity.class
        );

        intent.addFlags(
            Intent.FLAG_ACTIVITY_CLEAR_TOP |
            Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        startActivity(intent);
    }
}
