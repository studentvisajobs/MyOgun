package com.myogun.app;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.core.content.ContextCompat;

public final class OfflineLocationService {

    private static final long TIMEOUT_MS = 20000L;
    private static final long MAX_CACHED_AGE_MS = 300000L;

    public interface Callback {
        void onLocation(Location location, boolean cached);
        void onUnavailable(String reason);
    }

    private final Context context;
    private final LocationManager manager;
    private final Handler handler =
        new Handler(Looper.getMainLooper());

    private LocationListener listener;
    private Runnable timeout;
    private long generation = 0;

    public OfflineLocationService(Context context) {
        this.context = context.getApplicationContext();
        this.manager = (LocationManager)
            this.context.getSystemService(
                Context.LOCATION_SERVICE
            );
    }

    public boolean hasPermission() {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean isGpsEnabled() {
        try {
            return manager != null &&
                manager.isProviderEnabled(
                    LocationManager.GPS_PROVIDER
                );
        } catch (Exception error) {
            return false;
        }
    }

    private boolean validLocation(Location location) {
        if (location == null) return false;

        double lat = location.getLatitude();
        double lon = location.getLongitude();

        return Double.isFinite(lat) &&
            Double.isFinite(lon) &&
            lat >= -90 && lat <= 90 &&
            lon >= -180 && lon <= 180;
    }

    private Location recentCachedLocation() {
        if (!hasPermission() || manager == null) {
            return null;
        }

        try {
            Location location =
                manager.getLastKnownLocation(
                    LocationManager.GPS_PROVIDER
                );

            if (!validLocation(location)) return null;

            long age = SystemClock.elapsedRealtimeNanos() -
                location.getElapsedRealtimeNanos();

            if (age < 0 ||
                age / 1000000L > MAX_CACHED_AGE_MS) {
                return null;
            }

            return new Location(location);

        } catch (Exception error) {
            return null;
        }
    }

    private void requireMainThread() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            throw new IllegalStateException(
                "GPS lifecycle requires the main thread."
            );
        }
    }

    public void acquire(Callback callback) {

        requireMainThread();
        cancel();

        final long request = generation;

        if (!hasPermission()) {
            callback.onUnavailable(
                "Precise location permission required."
            );
            return;
        }

        if (!isGpsEnabled()) {
            finishWithFallback(request, callback);
            return;
        }

        listener = new LocationListener() {

            @Override
            public void onLocationChanged(Location location) {

                if (request != generation ||
                    !validLocation(location)) {
                    return;
                }

                if (!hasPermission()) {
                    finishWithFallback(request, callback);
                    return;
                }

                long age =
                    SystemClock.elapsedRealtimeNanos() -
                    location.getElapsedRealtimeNanos();

                if (age >= 0 && age / 1000000L <= 30000L) {
                    Location result = new Location(location);
                    cancel();
                    callback.onLocation(result, false);
                }
            }

            @Override
            public void onProviderDisabled(String provider) {
                finishWithFallback(request, callback);
            }

            @Override
            public void onProviderEnabled(String provider) {}

            @Override
            public void onStatusChanged(
                String provider,
                int status,
                Bundle extras
            ) {}
        };

        timeout = () ->
            finishWithFallback(request, callback);

        try {
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                0f,
                listener,
                Looper.getMainLooper()
            );

            handler.postDelayed(timeout, TIMEOUT_MS);

        } catch (Exception error) {
            finishWithFallback(request, callback);
        }
    }

    private void finishWithFallback(
        long request,
        Callback callback
    ) {
        if (request != generation) return;

        cancel();

        Location cached = recentCachedLocation();

        if (cached != null) {
            callback.onLocation(cached, true);
        } else {
            callback.onUnavailable(
                "GPS location currently unavailable."
            );
        }
    }

    public void cancel() {

        requireMainThread();

        generation++;

        if (timeout != null) {
            handler.removeCallbacks(timeout);
            timeout = null;
        }

        if (listener != null && manager != null) {
            try {
                manager.removeUpdates(listener);
            } catch (Exception ignored) {}

            listener = null;
        }
    }
}