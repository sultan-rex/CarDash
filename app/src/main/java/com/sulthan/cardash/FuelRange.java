package com.sulthan.cardash;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import java.util.Locale;

/**
 * How far the fuel in the tank still goes: a known level (a full tank, or one the driver picked), less the fuel used
 * at the average mileage over the distance recorded since. Needs the tank size, a level and an average.
 */
final class FuelRange {
    static final String PREF_TANK = "tank_litres", PREF_LOW = "fuel_low_km";
    /** "litres;dayKey;km already driven that day;time" */
    private static final String PREF_LEVEL = "fuel_level";
    private static final String PREF_TOLD = "fuel_low_told";

    private FuelRange() {}

    /** Litres left after [km] at [l100], never below empty. */
    static double left(double litres, double km, double l100) {
        return Math.max(0, litres - Math.max(0, km) * l100 / 100);
    }

    static double tank(Context ctx) {
        try {
            double v = Double.parseDouble(sp(ctx).getString(PREF_TANK, "").trim().replace(',', '.'));
            return v > 0 ? v : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    static void setTank(Context ctx, double litres) {
        sp(ctx).edit().putString(PREF_TANK, String.format(Locale.US, "%.1f", litres)).apply();
    }

    static void setLevel(Context ctx, double litres) {
        long now = System.currentTimeMillis();
        String day = DriveLog.key(now);
        sp(ctx).edit().putString(PREF_LEVEL, String.format(Locale.US, "%.2f;%s;%.3f;%d", litres, day,
                DriveLog.get(ctx).kmFrom(day), now)).remove(PREF_TOLD).apply();
    }

    /** Litres in the tank now, or NaN when not known. */
    static double litresLeft(Context ctx, double l100) {
        String[] p = sp(ctx).getString(PREF_LEVEL, "").split(";");
        if (p.length != 4 || Double.isNaN(l100)) return Double.NaN;
        try {
            return left(Double.parseDouble(p[0]), DriveLog.get(ctx).kmFrom(p[1]) - Double.parseDouble(p[2]), l100);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** Kilometres left, or NaN when not known. */
    static double km(Context ctx, double l100) {
        return Double.isNaN(l100) || l100 <= 0 ? Double.NaN : litresLeft(ctx, l100) / l100 * 100;
    }

    /** A fill-up was written down: a full tank sets the level, a partial one adds to it. */
    static void filled(Context ctx, FuelLog.Entry e, double l100) {
        double tank = tank(ctx);
        if (Double.isNaN(tank)) return;
        double before = litresLeft(ctx, l100);
        if (e.full) setLevel(ctx, tank);
        else if (!Double.isNaN(before)) setLevel(ctx, Math.min(tank, before + e.litres));
    }

    /** One banner per tank when the range drops below the chosen distance. */
    static void warnIfLow(Context ctx) {
        SharedPreferences sp = sp(ctx);
        int low;
        try { low = Integer.parseInt(sp.getString(PREF_LOW, "50")); } catch (NumberFormatException e) { return; }
        if (low <= 0 || sp.getBoolean(PREF_TOLD, false)) return;
        double km = km(ctx, new FuelLog(ctx).stats().avgL100);
        if (Double.isNaN(km) || km > low) return;
        sp.edit().putBoolean(PREF_TOLD, true).apply();
        Prefs prefs = new Prefs(ctx);
        AlertOverlay.get(ctx).show("FUEL", "Fuel is getting low", String.format(Locale.US,
                "About %.0f %s left, estimated from your fill-ups.", prefs.dist(km), prefs.distUnit()), AlertOverlay.AMBER, true, 15_000);
    }

    private static SharedPreferences sp(Context ctx) { return PreferenceManager.getDefaultSharedPreferences(ctx); }
}
