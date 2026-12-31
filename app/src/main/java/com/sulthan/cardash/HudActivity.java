package com.sulthan.cardash;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.andrerinas.openheadunit.host.HostBridge;
import com.andrerinas.openheadunit.host.NextTurn;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Windshield mode: a speed dial, the time and date and a few readings (and the next turn, while the phone navigates) mirrored on black, so the tablet lying flat under the
 * windshield reflects a readable number at night. Tap to change the mirroring; press back (or
 * long-press) to leave.
 */
public class HudActivity extends Activity implements ObdManager.Listener, LocationListener {
    private static final String PREF_MIRROR = "hud_mirror";
    private static final long GPS_FRESH_MS = 3000;

    private Prefs prefs;
    private FrameLayout box;
    private HudView view;
    private double l100 = Double.NaN;
    private TurnView arrow;
    private static volatile boolean showing;

    /** The windshield screen is in front, so nothing else should be drawn over it. */
    static boolean isShowing() { return showing; }

    /** 0 = flipped top to bottom, 1 = flipped left to right, 2 = normal. */
    private int mirror;
    private ObdData obd = new ObdData();
    private boolean obdConnected;
    private double gpsKmh = Double.NaN;
    private long gpsAt;
    private LocationManager lm;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render();
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = new Prefs(this);
        mirror = android.preference.PreferenceManager.getDefaultSharedPreferences(this).getInt(PREF_MIRROR, 0);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        box = new FrameLayout(this);
        view = new HudView(this);
        box.addView(view);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        float u = Math.min(dm.widthPixels, dm.heightPixels) / 600f;
        arrow = new TurnView(this);
        arrow.setColor(HudView.GREEN);
        arrow.setVisibility(View.GONE);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(Math.round(HudView.ARROW_SIZE * u), Math.round(HudView.ARROW_SIZE * u));
        at.leftMargin = Math.round(HudView.ARROW_X * u);
        at.topMargin = Math.round(HudView.ARROW_Y * u);
        box.addView(arrow, at);
        root.addView(box);
        setContentView(root);

        root.setOnClickListener(v -> {
            mirror = (mirror + 1) % 3;
            android.preference.PreferenceManager.getDefaultSharedPreferences(this).edit().putInt(PREF_MIRROR, mirror).apply();
            applyMirror();
            Toast.makeText(this, mirror == 0 ? "Flipped top to bottom" : mirror == 1 ? "Flipped left to right" : "Normal",
                    Toast.LENGTH_SHORT).show();
        });
        root.setOnLongClickListener(v -> { finish(); return true; });
        applyMirror();
        Toast.makeText(this, "Tap to change the mirroring. Press back or hold to leave.", Toast.LENGTH_SHORT).show();
    }

    /**
     * The glass reverses the image along the line from tablet to windshield. With the tablet's top
     * edge toward the windshield that is top to bottom; with its top edge toward the driver it reads
     * as left to right. Tapping cycles through both and normal.
     */
    private void applyMirror() {
        box.setScaleY(mirror == 0 ? -1f : 1f);
        box.setScaleX(mirror == 1 ? -1f : 1f);
    }

    @Override
    protected void onStart() {
        super.onStart();
        l100 = new FuelLog(this).stats().avgL100;
        ObdManager.get().addListener(this);
        lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0, this);
        } catch (RuntimeException ignored) { }
        ui.post(refresh);
    }

    @Override
    protected void onResume() {
        super.onResume();
        showing = true;
        SwitchOverlayService.sync(this); // takes the corner button away at once
    }

    @Override
    protected void onPause() {
        showing = false;
        SwitchOverlayService.sync(this);
        super.onPause();
    }

    @Override
    protected void onStop() {
        ui.removeCallbacks(refresh);
        ObdManager.get().removeListener(this);
        try { lm.removeUpdates(this); } catch (RuntimeException ignored) { }
        super.onStop();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) MainActivity.hideSystemBars(this);
    }

    private void render() {
        double kmh = obdConnected && !Double.isNaN(obd.speedKmh) ? obd.speedKmh
                : SystemClock.elapsedRealtime() - gpsAt <= GPS_FRESH_MS ? gpsKmh : Double.NaN;
        view.speed = Double.isNaN(kmh) ? Double.NaN : prefs.speed(kmh);
        view.scale = prefs.mph() ? 100 : 160;
        view.unit = Double.isNaN(kmh) ? "No GPS" : prefs.speedUnit();
        NextTurn t = HostBridge.isConnected(this) ? HostBridge.nextTurn() : null;
        if (!TurnView.known(t)) t = null;
        view.route = t != null;
        arrow.setVisibility(t != null ? View.VISIBLE : View.GONE);
        if (t != null) {
            arrow.set(t);
            view.distance = TurnView.distance(t.meters, prefs.mph());
            view.road = t.road;
        }
        view.readings = readings(t);
        view.invalidate();
    }

    /** What is left of the route, or today's driving without one; then the engine speed and the average mileage. */
    private HudView.Reading[] readings(NextTurn t) {
        List<HudView.Reading> out = new ArrayList<>();
        if (t != null) {
            if (t.destinationMeters >= 0) out.add(new HudView.Reading(R.drawable.ic_location, distance(t.destinationMeters / 1000.0)));
            if (t.destinationSeconds >= 0) out.add(new HudView.Reading(HudView.CLOCK_ICON, duration(t.destinationSeconds)));
        }
        if (out.isEmpty()) {
            DriveLog.Day day = DriveLog.get(this).day(DriveLog.key(System.currentTimeMillis()));
            out.add(new HudView.Reading(R.drawable.ic_car, distance(day == null ? 0 : day.km)));
            out.add(new HudView.Reading(HudView.CLOCK_ICON, duration(day == null ? 0 : (long) day.movingSec)));
        }
        if (obdConnected && !Double.isNaN(obd.rpm)) {
            out.add(new HudView.Reading(R.drawable.ic_speed, String.format(Locale.US, "%.0f", obd.rpm)));
        }
        if (l100 > 0) { // not when unknown (NaN)
            out.add(new HudView.Reading(R.drawable.ic_fuel, prefs.mph() ? String.format(Locale.US, "%.0f mpg", 235.215 / l100)
                    : String.format(Locale.US, "%.0f km/L", 100 / l100)));
        }
        return out.toArray(new HudView.Reading[0]);
    }

    private String distance(double km) {
        double v = prefs.dist(km);
        return String.format(Locale.US, v < 9.95 ? "%.1f %s" : "%.0f %s", v, prefs.distUnit());
    }

    private static String duration(long sec) {
        long m = Math.round(sec / 60.0);
        return m < 60 ? m + " min" : String.format(Locale.US, "%dh %02d", m / 60, m % 60);
    }

    @Override public void onObdData(ObdData data) { obd = data; }
    @Override public void onObdState(ObdManager.State state, String message) { obdConnected = state == ObdManager.State.CONNECTED; }

    @Override
    public void onLocationChanged(Location l) {
        gpsKmh = l.hasSpeed() ? l.getSpeed() * 3.6 : Double.NaN;
        gpsAt = SystemClock.elapsedRealtime();
        // Standing still the direction is noise; the last one stays.
        if (l.hasBearing() && gpsKmh > 5) view.heading = l.getBearing();
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { gpsKmh = Double.NaN; }
}
