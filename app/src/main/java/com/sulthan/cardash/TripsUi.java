package com.sulthan.cardash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.location.Location;
import android.os.PowerManager;
import android.preference.PreferenceManager;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.andrerinas.openheadunit.utils.QrCodeGenerator;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Trips: the banner at the end of one, the lists, and where the car was parked. */
final class TripsUi {
    private static final String PREF_TRIPS = "trip_log";
    /** "lat;lon;accuracyMetres;timeMs". Only the last place is kept, and it stays out of backups and exports. */
    static final String PREF_PARKED = "parked_at";
    private static TripLog log;

    private TripsUi() {}

    static synchronized TripLog log(Context ctx) {
        if (log == null) {
            SharedPreferences sp = sp(ctx.getApplicationContext());
            log = new TripLog(new TripLog.Store() {
                @Override public String read() { return sp.getString(PREF_TRIPS, ""); }
                @Override public void write(String text) { sp.edit().putString(PREF_TRIPS, text).apply(); }
            });
        }
        return log;
    }

    // ---------------------------------------------------------------- summary

    /** The banner after a trip; not when the screen is already off, as it would light it again. */
    static void ended(Context ctx, TripLog.Trip t) {
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        if (pm == null || !pm.isInteractive()) return;
        if (System.currentTimeMillis() - t.end > 2 * TripLog.PARKED_MS) return; // left over from before a restart
        Prefs prefs = new Prefs(ctx);
        AlertOverlay.get(ctx).show("TRIP", "Trip finished: " + distance(prefs, t.km), figures(ctx, prefs, t), AlertOverlay.TEAL, false, 20_000);
    }

    private static String figures(Context ctx, Prefs prefs, TripLog.Trip t) {
        String s = String.format(Locale.US, "%s driving  ·  average %.0f, top %.0f %s", minutes(t.movingSec),
                prefs.speed(t.avgKmh()), prefs.speed(t.topKmh), prefs.speedUnit());
        String cost = fuelFor(new FuelLog(ctx).stats(), prefs, t.km);
        return cost == null ? s : s + "\nFuel about " + cost;
    }

    /** Fuel and its cost for a distance at the average mileage, or null while that is not known. */
    static String fuelFor(FuelLog.Stats f, Prefs prefs, double km) {
        if (f == null || Double.isNaN(f.avgL100) || km <= 0.05) return null;
        double litres = km * f.avgL100 / 100.0;
        String vol = prefs.mph() ? String.format(Locale.US, "%.1f gal", litres * 0.264172) : String.format(Locale.US, "%.1f L", litres);
        return Double.isNaN(f.avgPricePerLitre) ? vol : vol + "  ·  " + FuelPage.money(litres * f.avgPricePerLitre);
    }

    private static String distance(Prefs prefs, double km) {
        return String.format(Locale.US, "%.1f %s", prefs.dist(km), prefs.distUnit());
    }

    private static String minutes(double sec) {
        long m = Math.round(sec / 60);
        return m < 60 ? m + " min" : String.format(Locale.US, "%d h %02d min", m / 60, m % 60);
    }

    // ---------------------------------------------------------------- lists

    /** The trips of one day, or the latest of all days when [dayKey] is null. */
    static void show(Activity act, String dayKey, String title) {
        Prefs prefs = new Prefs(act);
        List<TripLog.Trip> trips = log(act).list(dayKey);
        AlertDialog.Builder b = new AlertDialog.Builder(act, ThemeMode.dialogTheme(act)).setTitle(title).setPositiveButton("Close", null);
        if (dayKey != null) b.setNeutralButton("All trips", (d, w) -> show(act, null, "Latest trips"));
        if (trips.isEmpty()) {
            b.setMessage(dayKey == null ? "No trips recorded yet. A trip is added when you park." : "No separate trips recorded on this day.").show();
            return;
        }
        DateFormat clock = android.text.format.DateFormat.getTimeFormat(act);
        DateFormat date = DateFormat.getDateInstance(DateFormat.MEDIUM);
        CharSequence[] rows = new CharSequence[Math.min(50, trips.size())];
        for (int i = 0; i < rows.length; i++) {
            TripLog.Trip t = trips.get(i);
            rows[i] = (dayKey == null ? date.format(new Date(t.start)) + ", " : "") + clock.format(new Date(t.start)) + " to "
                    + clock.format(new Date(t.end)) + "   ·   " + distance(prefs, t.km) + "\n" + figures(act, prefs, t).replace("\nFuel about ", "  ·  ");
        }
        b.setItems(rows, null).show();
    }

    // ---------------------------------------------------------------- parked car

    static void park(Context ctx, Location l) {
        sp(ctx).edit().putString(PREF_PARKED, String.format(Locale.US, "%.6f;%.6f;%.0f;%d", l.getLatitude(), l.getLongitude(),
                l.hasAccuracy() ? l.getAccuracy() : 0, System.currentTimeMillis())).apply();
    }

    static void showParked(Activity act) {
        String[] p = sp(act).getString(PREF_PARKED, "").split(";");
        AlertDialog.Builder b = new AlertDialog.Builder(act, ThemeMode.dialogTheme(act)).setTitle("Find my car")
                .setPositiveButton("Close", null)
                .setNeutralButton("Save this spot now", (d, w) -> {
                    Location l = TripService.lastFix();
                    if (l == null) {
                        new AlertDialog.Builder(act, ThemeMode.dialogTheme(act)).setTitle("No GPS position")
                                .setMessage("The tablet does not know where it is yet. Try again with a clear view of the sky.")
                                .setPositiveButton("OK", null).show();
                        return;
                    }
                    park(act, l);
                    showParked(act);
                });
        Bitmap qr = p.length == 4 ? QrCodeGenerator.INSTANCE.generateQrCode(
                "https://www.google.com/maps/search/?api=1&query=" + p[0] + "," + p[1], 300) : null;
        if (qr == null) {
            b.setMessage("No parking spot saved yet. It is saved by itself when a trip ends, if the tablet has a GPS signal.").show();
            return;
        }
        float d = act.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(act);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(Math.round(24 * d), Math.round(12 * d), Math.round(24 * d), 0);
        ImageView iv = new ImageView(act);
        iv.setImageBitmap(qr);
        box.addView(iv, new LinearLayout.LayoutParams(Math.round(280 * d), Math.round(280 * d)));
        TextView t = new TextView(act);
        String when = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(Long.parseLong(p[3])));
        t.setText("Scan this with your phone before you leave the car. It opens the spot in Google Maps.\n\nParked " + when
                + (p[2].equals("0") ? "" : "\nWithin about " + p[2] + " m"));
        t.setTextSize(19);
        t.setTextColor(GaugeView.color(act, R.color.text));
        t.setPadding(Math.round(24 * d), 0, 0, 0);
        box.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        b.setView(box).show();
    }

    private static SharedPreferences sp(Context ctx) { return PreferenceManager.getDefaultSharedPreferences(ctx); }
}
