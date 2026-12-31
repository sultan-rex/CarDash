package com.sulthan.cardash;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/**
 * Keeps the Lenovo tablet's own "double-click to wake" working, for a power button that does not.
 *
 * The switch is in Settings, Gesture Features. The tablet remembers it but does not tell the touch
 * panel again after a restart, so the panel ignores taps while asleep until the switch is moved.
 * This sends the message the Settings page itself sends. Other devices have nothing that listens.
 */
final class DoubleTapWake {
    private DoubleTapWake() {}

    /** Does nothing unless the switch in Settings is on. */
    static void apply(Context ctx) {
        try {
            if (Settings.System.getInt(ctx.getContentResolver(), "keylock_gestures_doubleclick", 0) != 1) return;
            ctx.sendBroadcast(new Intent("android.intent.action.GESTURE_ENABLE")
                    .putExtra("procName", "/proc/gesture_enable_double")
                    .putExtra("flag", "1"));
        } catch (RuntimeException ignored) {
            // Never worth a crash: the charger still wakes the tablet.
        }
    }
}
