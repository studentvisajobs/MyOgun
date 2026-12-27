package com.myogun.app;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Call;

public final class MyOgunServerMonitor {

    private static final long INITIAL_DELAY_MS = 5000L;
    private static final long NORMAL_INTERVAL_MS = 30000L;
    private static final long RETRY_INTERVAL_MS = 5000L;
    private static final long CHECK_DEADLINE_MS = 15000L;

    private static final int FAILURE_THRESHOLD = 2;

    public interface Listener {
        void onServerUnavailable();
    }

    private final Handler handler =
        new Handler(Looper.getMainLooper());

    private final ExecutorService executor =
        Executors.newSingleThreadExecutor();

    private final Listener listener;

    private boolean running = false;
    private boolean destroyed = false;
    private boolean inFlight = false;

    private int generation = 0;
    private int failures = 0;

    private long checkStartedAt = 0L;

    private Call activeCall;
    private Runnable deadline;

    private final Runnable scheduledCheck =
        this::beginCheck;

    public MyOgunServerMonitor(Listener listener) {
        this.listener = listener;
    }

    public void start() {

        if (destroyed || running) return;

        running = true;
        generation++;
        failures = 0;

        schedule(INITIAL_DELAY_MS);
    }

    public void stop() {

        running = false;
        generation++;
        failures = 0;

        handler.removeCallbacks(scheduledCheck);

        clearDeadline();

        if (activeCall != null) {
            activeCall.cancel();
        }

        // Keep inFlight true until the worker actually exits.
        // Cancellation alone does not prove termination.
    }

    public void destroy() {

        stop();

        destroyed = true;

        executor.shutdownNow();
    }

    private void clearDeadline() {

        if (deadline != null) {
            handler.removeCallbacks(deadline);
            deadline = null;
        }
    }

    private void schedule(long delay) {

        handler.removeCallbacks(scheduledCheck);

        if (running && !destroyed) {
            handler.postDelayed(
                scheduledCheck,
                delay
            );
        }
    }

    private void reportUnavailable() {

        if (!running || destroyed) return;

        stop();

        listener.onServerUnavailable();
    }

    private void beginCheck() {

        if (!running || destroyed) return;

        if (inFlight) {

            long elapsed =
                SystemClock.elapsedRealtime() -
                checkStartedAt;

            if (elapsed >= CHECK_DEADLINE_MS) {

                reportUnavailable();

                return;
            }

            schedule(
                Math.min(
                    RETRY_INTERVAL_MS,
                    CHECK_DEADLINE_MS - elapsed
                )
            );

            return;
        }

        final Call call =
            MyOgunServerHealth.createCall();

        final int checkGeneration = generation;

        activeCall = call;
        inFlight = true;

        checkStartedAt =
            SystemClock.elapsedRealtime();

        deadline = () -> {

            if (!running ||
                    destroyed ||
                    checkGeneration != generation ||
                    activeCall != call) {

                return;
            }

            reportUnavailable();
        };

        handler.postDelayed(
            deadline,
            CHECK_DEADLINE_MS
        );

        executor.execute(() -> {

            MyOgunServerHealth.Result result =
                MyOgunServerHealth.check(call);

            handler.post(() -> {

                if (activeCall != call) {
                    return;
                }

                activeCall = null;
                inFlight = false;
                checkStartedAt = 0L;

                clearDeadline();

                if (destroyed || !running) {
                    return;
                }

                if (checkGeneration != generation) {

                    schedule(RETRY_INTERVAL_MS);

                    return;
                }

                handleResult(result);
            });
        });
    }

    private void handleResult(
            MyOgunServerHealth.Result result) {

        if (result ==
                MyOgunServerHealth.Result.HEALTHY) {

            failures = 0;

            schedule(NORMAL_INTERVAL_MS);

            return;
        }

        failures++;

        if (failures >= FAILURE_THRESHOLD) {

            reportUnavailable();

            return;
        }

        schedule(RETRY_INTERVAL_MS);
    }
}