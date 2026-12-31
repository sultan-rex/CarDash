package com.sulthan.cardash;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import com.andrerinas.openheadunit.host.HostBridge;

/**
 * Switches the screen off by itself when nobody needs it, also while charging: soon when no phone
 * runs Android Auto, and after a longer time without activity when one does. A touch, a playing
 * song, navigation and a moving car all count as activity. The windshield (HUD) and cast screens
 * are left alone, as they are meant to be watched without touching them.
 */
final class IdleScreen {
    private static final String TAG = "IdleScreen";
    static final String PREF_CONNECTED = "idle_off_connected";
    static final String PREF_ALONE = "idle_off_alone";
    /** By name: its base class is not on this module's compile path. */
    private static final String PROJECTION = "com.andrerinas.openheadunit.aap.AapProjectionActivity";
    private static final long TICK_MS = 5_000;
    private static final long WAKE_MS = 10_000;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static Context app;
    private static long activeAt;
    private static boolean wasConnected;
    /** The screen is off because of us, so a connecting phone may light it again. */
    private static boolean offByUs;
    private static int watched;
    private static View touchWatch;

    private IdleScreen() {}

    /** Called once, when the process starts. */
    static void install(Context ctx) {
        app = ctx;
        activeAt = SystemClock.elapsedRealtime();
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                ui.removeCallbacks(tick);
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) return;
                offByUs = false;
                activeAt = SystemClock.elapsedRealtime();
                ui.postDelayed(tick, TICK_MS);
            }
        }, f);
        if (ctx instanceof Application) ((Application) ctx).registerActivityLifecycleCallbacks(new Screens());
        ui.postDelayed(tick, TICK_MS);
    }

    /** A phone connected or left. Lights a screen that went off by itself, if the car is on. */
    @SuppressWarnings("deprecation") // The wake-up flags are the way to light the screen on Android 5.
    static void onPhone(boolean connected) {
        activeAt = SystemClock.elapsedRealtime();
        if (!connected || !offByUs || app == null || !BatterySaver.plugged(app)) return;
        offByUs = false;
        PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        if (pm != null) pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP
                | PowerManager.ON_AFTER_RELEASE, "cardash:phone").acquire(WAKE_MS);
    }

    private static final Runnable tick = new Runnable() {
        @Override
        public void run() {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm == null || !pm.isInteractive()) return; // SCREEN_ON starts it again
            ui.postDelayed(this, TICK_MS);
            watchTouches();
            long now = SystemClock.elapsedRealtime();
            boolean connected = HostBridge.isConnected(app);
            if (connected != wasConnected) {
                wasConnected = connected;
                activeAt = now;
            }
            openHudAtNight(connected);
            int minutes = minutes(app, connected ? PREF_CONNECTED : PREF_ALONE, connected ? "10" : "1");
            // Without the touch watcher a person using the tablet would look like nobody.
            if (minutes <= 0 || touchWatch == null || watched > 0 || TripService.movingNow()
                    || (connected && HostBridge.isNavigating()) || playing(connected)) {
                activeAt = now;
                return;
            }
            if (now - activeAt >= minutes * 60_000L) turnOff(connected);
        }
    };

    static final String PREF_NIGHT_HUD = "hud_auto_night";
    /** Opened (or not wanted) for the route that is running, so leaving the HUD is respected. */
    private static boolean hudDone;

    /** Once per route, when the car sets off after dark; before that the driver is still using the map. */
    private static void openHudAtNight(boolean connected) {
        if (!connected || !HostBridge.isNavigating()) { hudDone = false; return; }
        if (hudDone || !TripService.movingNow()) return;
        hudDone = true;
        if (!PreferenceManager.getDefaultSharedPreferences(app).getBoolean(PREF_NIGHT_HUD, false) || HudActivity.isShowing()
                || !ThemeMode.isNight(ThemeMode.AUTO, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))) return;
        app.startActivity(new Intent(app, HudActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static void turnOff(boolean connected) {
        activeAt = SystemClock.elapsedRealtime(); // a refused lock is tried again only after a full wait
        if (!ScreenOff.adminActive(app)) {
            ScreenOff.blackout(app);
            return;
        }
        Log.i(TAG, connected ? "no activity: screen off" : "no Android Auto: screen off");
        ScreenOff.wake(app); // no black layer left behind for the next wake-up
        offByUs = true;
        ScreenOff.lock(app);
    }

    /** Android Auto reports its own songs as a media session; other sound only counts without a phone. */
    private static boolean playing(boolean connected) {
        try {
            MediaSessionManager sessions = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
            for (MediaController mc : sessions.getActiveSessions(new ComponentName(app, MediaListenerService.class))) {
                PlaybackState s = mc.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) return true;
            }
            if (connected) return false;
        } catch (RuntimeException e) {
            // No now-playing access: fall back to whether anything makes a sound.
        }
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        return am != null && am.isMusicActive();
    }

    /** An invisible one-pixel window that hears about touches anywhere, but never takes them. */
    @SuppressLint("ClickableViewAccessibility")
    private static void watchTouches() {
        if (touchWatch != null || (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(app))) return;
        View v = new View(app);
        v.setOnTouchListener((x, e) -> {
            if (e.getAction() == MotionEvent.ACTION_OUTSIDE) activeAt = SystemClock.elapsedRealtime();
            return false;
        });
        @SuppressWarnings("deprecation")
        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        try {
            ((WindowManager) app.getSystemService(Context.WINDOW_SERVICE)).addView(v, new WindowManager.LayoutParams(
                    1, 1, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT));
            touchWatch = v;
        } catch (RuntimeException e) {
            Log.w(TAG, "cannot watch touches: " + e.getMessage());
        }
    }

    private static int minutes(Context ctx, String key, String def) {
        try {
            return Integer.parseInt(PreferenceManager.getDefaultSharedPreferences(ctx).getString(key, def));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static final class Screens implements Application.ActivityLifecycleCallbacks {
        private static boolean watchedOnly(Activity a) {
            return a instanceof HudActivity || a instanceof CastPlayerActivity;
        }

        @Override
        @SuppressWarnings("deprecation") // The replacements came long after Android 5.
        public void onActivityCreated(Activity a, Bundle b) {
            // Waking up during a session goes straight back to Android Auto, past a swipe lock (never a PIN).
            KeyguardManager km = (KeyguardManager) a.getSystemService(Context.KEYGUARD_SERVICE);
            if (PROJECTION.equals(a.getClass().getName()) && km != null && !km.isKeyguardSecure()) {
                a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
            }
        }
        @Override public void onActivityResumed(Activity a) { if (watchedOnly(a)) watched++; }
        @Override public void onActivityPaused(Activity a) { if (watchedOnly(a)) watched--; }
        @Override public void onActivityStarted(Activity a) { }
        @Override public void onActivityStopped(Activity a) { }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
        @Override public void onActivityDestroyed(Activity a) { }
    }
}
