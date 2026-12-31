package com.sulthan.cardash;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.andrerinas.openheadunit.host.HostBridge;
import com.andrerinas.openheadunit.host.NextTurn;

import java.util.Locale;

/**
 * Windshield mode: the speed (and the next turn, while the phone navigates) mirrored on black, so the tablet lying flat under the
 * windshield reflects a readable number at night. Tap to change the mirroring; press back (or
 * long-press) to leave.
 */
public class HudActivity extends Activity implements ObdManager.Listener, LocationListener {
    private static final String PREF_MIRROR = "hud_mirror";
    private static final long GPS_FRESH_MS = 3000;

    private Prefs prefs;
    private LinearLayout box;
    private TextView speed, unit, distance, road;
    private TurnView arrow;
    private LinearLayout turnBox;
    private float speedAlonePx, speedBesidePx;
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
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        // Thick strokes and light colours: only a little of the light comes back from the glass.
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        int w = Math.max(dm.widthPixels, dm.heightPixels), h = Math.min(dm.widthPixels, dm.heightPixels);
        speedAlonePx = Math.min(h * 0.68f, w * 0.5f);
        speedBesidePx = Math.min(h * 0.45f, w * 0.27f);
        speed = text(speedAlonePx, 0xFF5CFFE6);
        unit = text(h * 0.1f, 0xFFFFFFFF);
        distance = text(h * 0.16f, 0xFFFFFFFF);
        road = text(h * 0.11f, 0xFFFFFFFF);
        road.setSingleLine(true);
        road.setEllipsize(android.text.TextUtils.TruncateAt.END);
        road.setPadding(h / 20, h / 30, h / 20, 0);
        arrow = new TurnView(this);

        // With a route: the turn on the left, the speed on the right, the road's name below. Without: only the speed.
        turnBox = column();
        turnBox.addView(arrow, new LinearLayout.LayoutParams((int) (h * 0.46f), (int) (h * 0.46f)));
        turnBox.addView(distance);
        LinearLayout speedBox = column();
        speedBox.addView(speed);
        speedBox.addView(unit);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.addView(turnBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(speedBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        box.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(road);
        turnBox.setVisibility(View.GONE);
        road.setVisibility(View.GONE);
        root.addView(box, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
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

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        return l;
    }

    private TextView text(float px, int color) {
        TextView t = new TextView(this);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        return t;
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
        speed.setText(Double.isNaN(kmh) ? "--" : String.format(Locale.US, "%.0f", prefs.speed(kmh)));
        String line = Double.isNaN(kmh) ? "No GPS signal" : prefs.speedUnit();
        if (obdConnected && !Double.isNaN(obd.rpm)) line += String.format(Locale.US, "   %.0f rpm", obd.rpm);
        unit.setText(line);
        renderTurn(HostBridge.isConnected(this) ? HostBridge.nextTurn() : null);
    }

    private void renderTurn(NextTurn t) {
        boolean show = t != null && (t.kind != NextTurn.Kind.UNKNOWN || t.meters >= 0 || !t.road.isEmpty());
        if (show != (turnBox.getVisibility() == View.VISIBLE)) {
            turnBox.setVisibility(show ? View.VISIBLE : View.GONE);
            speed.setTextSize(TypedValue.COMPLEX_UNIT_PX, show ? speedBesidePx : speedAlonePx);
        }
        road.setVisibility(show && !t.road.isEmpty() ? View.VISIBLE : View.GONE);
        if (!show) return;
        arrow.set(t);
        distance.setText(distanceText(t.meters));
        road.setText(t.road);
    }

    /** Rounded like a road sign: tens of metres (or feet) nearby, one decimal further away. */
    private String distanceText(int m) {
        if (m < 5) return ""; // unknown, or there already ("0 m" when a route starts)
        if (prefs.mph()) {
            double miles = m / 1609.344;
            return miles < 0.1 ? Math.round(m * 3.28084 / 10) * 10 + " ft" : String.format(Locale.US, "%.1f mi", miles);
        }
        return m < 995 ? Math.round(m / 10.0) * 10 + " m" : String.format(Locale.US, "%.1f km", m / 1000.0);
    }

    @Override public void onObdData(ObdData data) { obd = data; }
    @Override public void onObdState(ObdManager.State state, String message) { obdConnected = state == ObdManager.State.CONNECTED; }

    @Override
    public void onLocationChanged(Location l) {
        gpsKmh = l.hasSpeed() ? l.getSpeed() * 3.6 : Double.NaN;
        gpsAt = SystemClock.elapsedRealtime();
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { gpsKmh = Double.NaN; }
}
