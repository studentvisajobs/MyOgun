package com.myogun.app;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    private static final String ACTION_OFFLINE_SOS =
        "com.myogun.app.OPEN_OFFLINE_SOS";

    private boolean hasInternetConnection() {

        ConnectivityManager manager =
            (ConnectivityManager)
                getSystemService(Context.CONNECTIVITY_SERVICE);

        if (manager == null) {
            return false;
        }

        Network network = manager.getActiveNetwork();

        if (network == null) {
            return false;
        }

        NetworkCapabilities capabilities =
            manager.getNetworkCapabilities(network);

        return capabilities != null &&
            capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET
            ) &&
            capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED
            );
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {

        registerPlugin(OfflineGuardianPlugin.class);

        super.onCreate(savedInstanceState);

        if (savedInstanceState == null) {

            if (isEmergencyIntent(getIntent()) ||
                    !hasInternetConnection()) {

                openOfflineEmergency();
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {

        super.onNewIntent(intent);

        setIntent(intent);

        if (isEmergencyIntent(intent)) {
            openOfflineEmergency();
        }
    }

    private boolean isEmergencyIntent(Intent intent) {

        return intent != null &&
            ACTION_OFFLINE_SOS.equals(intent.getAction());
    }

    private void openOfflineEmergency() {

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