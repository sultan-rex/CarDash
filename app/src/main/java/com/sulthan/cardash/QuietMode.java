package com.sulthan.cardash;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.util.Log;

import com.andrerinas.openheadunit.host.HostBridge;

/**
 * Keeps the tablet's radio free while a phone runs Android Auto: the cast receiver stops, and Android
 * looks for Wi-Fi networks every five minutes instead of every ten seconds (each look takes the radio
 * off the channel Android Auto uses). Both go back to normal a little after the phone leaves.
 * The search for the OBD-II adapter pauses by itself, see {@link ObdManager}.
 */
final class QuietMode {
    private static final String TAG = "QuietMode";
    /** Android's own setting: how often to scan while a Wi-Fi Direct group is up. */
    private static final String SCAN_SETTING = "wifi_scan_interval_p2p_connected_ms";
    private static final long SCAN_MS = 300_000;
    /** The value to put back ("" = it was not set). Kept on disk so a crash or a flat battery cannot lose it. */
    static final String PREF_SCAN_WAS = "quiet_scan_was";
    /** A session that drops usually comes straight back, so do not undo everything at once. */
    private static final long RESTORE_DELAY_MS = 30_000;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static volatile boolean active;

    private QuietMode() {}

    static boolean isActive() { return active; }

    /** Called once, when the process starts; no phone can be connected yet. */
    static void install(Context app) {
        ui.post(() -> restoreScan(app)); // left over if the app was killed during a session
        Runnable leave = () -> set(app, false);
        HostBridge.setConnectionListener(connected -> {
            IdleScreen.onPhone(connected);
            ui.removeCallbacks(leave);
            if (connected) set(app, true);
            else if (active) ui.postDelayed(leave, RESTORE_DELAY_MS);
        });
    }

    private static void set(Context app, boolean on) {
        if (active == on) return;
        active = on;
        Log.i(TAG, on ? "phone connected: pausing casting and Wi-Fi scans" : "phone gone: back to normal");
        if (on) slowScan(app);
        else restoreScan(app);
        CastService.sync(app);
    }

    private static void slowScan(Context app) {
        SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(app);
        try {
            if (!sp.contains(PREF_SCAN_WAS)) {
                String was = Settings.Global.getString(app.getContentResolver(), SCAN_SETTING);
                sp.edit().putString(PREF_SCAN_WAS, was == null ? "" : was).commit();
            }
            Settings.Global.putString(app.getContentResolver(), SCAN_SETTING, String.valueOf(SCAN_MS));
        } catch (RuntimeException e) {
            // Needs WRITE_SECURE_SETTINGS, granted over adb (see the README). Without it scans stay as they are.
            sp.edit().remove(PREF_SCAN_WAS).apply();
            Log.w(TAG, "could not slow Wi-Fi scans: " + e.getMessage());
        }
    }

    private static void restoreScan(Context app) {
        SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(app);
        String was = sp.getString(PREF_SCAN_WAS, null);
        if (was == null || active) return;
        try {
            Settings.Global.putString(app.getContentResolver(), SCAN_SETTING, was.isEmpty() ? null : was);
            sp.edit().remove(PREF_SCAN_WAS).apply();
        } catch (RuntimeException e) {
            Log.w(TAG, "could not restore Wi-Fi scans: " + e.getMessage());
        }
    }
}
