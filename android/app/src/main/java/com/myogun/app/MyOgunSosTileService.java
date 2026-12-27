package com.myogun.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class MyOgunSosTileService extends TileService {

    private static final String ACTION_OFFLINE_SOS =
        "com.myogun.app.OPEN_OFFLINE_SOS";

    @Override
    public void onStartListening() {
        super.onStartListening();

        Tile tile = getQsTile();

        if (tile != null) {
            tile.setLabel("MyOgun SOS");
            tile.setState(Tile.STATE_INACTIVE);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle("Open emergency assistance");
            }

            tile.updateTile();
        }
    }

    @Override
    public void onClick() {
        super.onClick();

        if (isLocked()) {
            unlockAndRun(this::openEmergency);
        } else {
            openEmergency();
        }
    }

    @SuppressWarnings("deprecation")
    private void openEmergency() {

        Intent intent = new Intent(
            this,
            MainActivity.class
        );

        intent.setAction(ACTION_OFFLINE_SOS);

        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK |
            Intent.FLAG_ACTIVITY_CLEAR_TOP |
            Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        if (Build.VERSION.SDK_INT >= 34) {

            PendingIntent pendingIntent =
                PendingIntent.getActivity(
                    this,
                    813,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT |
                    PendingIntent.FLAG_IMMUTABLE
                );

            startActivityAndCollapse(pendingIntent);

        } else {
            startActivityAndCollapse(intent);
        }
    }
}