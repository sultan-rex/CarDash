package com.sulthan.cardash;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The fuel page: fill-up list, the numbers worked out from it, and the add-fill-up dialog. */
final class FuelPage {
    private static final double MI_PER_KM = 0.621371;
    private static final double GAL_PER_L = 0.264172;

    private final Activity act;
    private final Prefs prefs;
    private final FuelLog log;
    private final TextView hint, avg, avgUnit, last, best, costPerKm, month, total, range, empty;
    private final ListView list;
    private final HorizonView arc;
    /** Called after a fill-up is added or deleted, so the home mileage can update. */
    private final Runnable onChange;

    FuelPage(Activity act, Prefs prefs, FuelLog log, Runnable onChange) {
        this.act = act;
        this.prefs = prefs;
        this.log = log;
        this.onChange = onChange;
        hint = act.findViewById(R.id.fuel_hint);
        avg = act.findViewById(R.id.fuel_avg);
        avgUnit = act.findViewById(R.id.fuel_avg_unit);
        last = act.findViewById(R.id.fuel_last);
        best = act.findViewById(R.id.fuel_best);
        costPerKm = act.findViewById(R.id.fuel_cost_km);
        month = act.findViewById(R.id.fuel_month);
        total = act.findViewById(R.id.fuel_total);
        range = act.findViewById(R.id.fuel_range);
        empty = act.findViewById(R.id.fuel_empty);
        list = act.findViewById(R.id.fuel_list);
        arc = act.findViewById(R.id.fuel_arc);
        arc.setPlain();
        arc.setSweep(240); // a round gauge suits the narrow column better than the wide horizon
        list.setEmptyView(empty);
        act.findViewById(R.id.fuel_range_box).setOnClickListener(v -> showLevelDialog());
        act.findViewById(R.id.btn_fuel_add).setOnClickListener(v -> showAddDialog(null));
        list.setOnItemClickListener((p, v, pos, id) -> rowMenu((FuelLog.Entry) p.getItemAtPosition(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            confirmDelete((FuelLog.Entry) p.getItemAtPosition(pos));
            return true;
        });
    }

    // ---------------------------------------------------------------- units

    private boolean imperial() { return prefs.mph(); }
    private String distUnit() { return imperial() ? "mi" : "km"; }
    private String volUnit() { return imperial() ? "gal" : "L"; }
    private double dist(double km) { return imperial() ? km * MI_PER_KM : km; }
    private double vol(double l) { return imperial() ? l * GAL_PER_L : l; }
    private double toKm(double d) { return imperial() ? d / MI_PER_KM : d; }
    private double toLitres(double v) { return imperial() ? v / GAL_PER_L : v; }

    /** Kilometres per litre, or miles per US gallon when the speed unit is mph. NaN when unknown. */
    private static double perLitre(double l100, boolean imperial) {
        return Double.isNaN(l100) || l100 <= 0 ? Double.NaN : (imperial ? 235.215 : 100.0) / l100;
    }

    private String consumption(double l100) {
        double v = perLitre(l100, imperial());
        return Double.isNaN(v) ? "--" : String.format(Locale.getDefault(), "%.1f", v);
    }

    private static String unit(boolean imperial) { return imperial ? "mpg" : "km/L"; }

    private String consumptionUnit() { return unit(imperial()); }

    /** Money in Indian rupees, whatever region the tablet is set to (a factory reset left it on US dollars). */
    static String money(double v) {
        if (Double.isNaN(v)) return "--";
        NumberFormat nf = NumberFormat.getNumberInstance(new Locale("en", "IN"));
        nf.setMinimumFractionDigits(2);
        nf.setMaximumFractionDigits(2);
        return "\u20B9" + nf.format(v);
    }

    // ---------------------------------------------------------------- display

    void refresh() {
        FuelLog.Stats s = log.stats();
        double v = perLitre(s.avgL100, imperial());
        avg.setText(s.estimated ? String.format(Locale.getDefault(), "%.0f", v) : consumption(s.avgL100));
        // Further round is better here, so the arc is one colour. Doubled for a very thrifty engine.
        float full = imperial() ? 60 : 30;
        if (v > full * 0.95) full *= 2;
        arc.setRange(full, full / 6);
        arc.setValue(v);
        avgUnit.setText(consumptionUnit() + (s.estimated ? ", estimate" : " average"));
        hint.setText(s.estimated ? "Fill to full twice for exact mileage" : "Tap one to copy or delete");
        last.setText(consumption(s.lastL100));
        best.setText(consumption(s.bestL100));
        costPerKm.setText(Double.isNaN(s.costPerKm) ? "--"
                : money(imperial() ? s.costPerKm / MI_PER_KM : s.costPerKm) + " / " + distUnit());
        month.setText(s.fillUps == 0 ? "--" : money(s.monthCost));
        total.setText(s.fillUps == 0 ? "--" : money(s.totalCost));
        double left = FuelRange.km(act, s.avgL100);
        range.setText(Double.isNaN(left) ? "Set" : String.format(Locale.getDefault(), "%.0f %s", dist(left), distUnit()));
        list.setAdapter(new Rows(log.entries()));
    }

    /**
     * Average fuel mileage for the home screen, in km per litre (miles per gallon in imperial): exact between
     * full-tank fill-ups, else "About ..." from all of them, or "--" while there are too few.
     */
    static String mileage(FuelLog log, boolean imperial) {
        FuelLog.Stats s = log.stats();
        double v = perLitre(s.avgL100, imperial);
        if (Double.isNaN(v)) return "-- " + unit(imperial) + " average";
        return s.estimated ? String.format(Locale.getDefault(), "About %.0f %s", v, unit(imperial))
                : String.format(Locale.getDefault(), "%.1f %s average", v, unit(imperial));
    }

    private final class Rows extends ArrayAdapter<FuelLog.Entry> {
        private final DateFormat date = DateFormat.getDateInstance(DateFormat.MEDIUM);

        Rows(List<FuelLog.Entry> items) { super(act, 0, items); }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            View v = convert != null ? convert
                    : LayoutInflater.from(act).inflate(R.layout.fuel_row, parent, false);
            FuelLog.Entry e = getItem(position);
            ((TextView) v.findViewById(R.id.row_date)).setText(date.format(new Date(e.time)));
            ((TextView) v.findViewById(R.id.row_odo)).setText(String.format(Locale.getDefault(),
                    "%,.0f %s", dist(e.odoKm), distUnit()));
            TextView full = v.findViewById(R.id.row_full);
            full.setText(e.full ? "Full" : "Partial");
            full.setTextColor(GaugeView.color(act, e.full ? R.color.accent : R.color.text_dim));
            ((TextView) v.findViewById(R.id.row_fuel)).setText(String.format(Locale.getDefault(),
                    "%.1f %s", vol(e.litres), volUnit()));
            ((TextView) v.findViewById(R.id.row_cost)).setText(money(e.cost));
            TextView eff = v.findViewById(R.id.row_eff);
            eff.setVisibility(Double.isNaN(e.l100) ? View.GONE : View.VISIBLE); // leaves the room to the rest
            eff.setText(consumption(e.l100) + " " + consumptionUnit());
            return v;
        }
    }

    // ---------------------------------------------------------------- input

    private EditText field(LinearLayout box, String hint, String prefill) {
        // A label above the field: the hint alone disappears once a value is filled in.
        android.widget.TextView label = new android.widget.TextView(act);
        label.setText(hint);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        label.setTextColor(GaugeView.color(act, R.color.accent));
        label.setPadding(0, Math.round(10 * act.getResources().getDisplayMetrics().density), 0, 0);
        box.addView(label);
        EditText f = new EditText(act);
        f.setContentDescription(hint);
        f.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        f.setSingleLine(true);
        if (prefill != null) f.setText(prefill);
        box.addView(f);
        return f;
    }

    /** 15.0 -> "15", 1751.4 -> "1751.4" (for prefilled fields). */
    private static String trim(double v) {
        String t = String.format(Locale.US, "%.2f", v);
        return t.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static double num(EditText f) {
        try {
            return Double.parseDouble(f.getText().toString().trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** Tap on a fill-up: add it again (same fuel, cost and full-tank choice) or delete it. */
    private void rowMenu(FuelLog.Entry e) {
        new AlertDialog.Builder(act, ThemeMode.dialogTheme(act))
                .setTitle(String.format(Locale.getDefault(), "%.1f %s  ·  %s", vol(e.litres), volUnit(), money(e.cost)))
                .setItems(new CharSequence[]{"Add again (copy)", "Delete"}, (dlg, which) -> {
                    if (which == 0) showAddDialog(e);
                    else confirmDelete(e);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** [copy], when given, fills in the fuel, cost and full-tank choice; only the odometer needs typing. */
    private void showAddDialog(FuelLog.Entry copy) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * act.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);

        // A copy starts from the estimated odometer (last reading plus distance driven since).
        double lastOdo = copy != null && !Double.isNaN(Odometer.estimateKm(act)) ? Odometer.estimateKm(act) : log.lastOdometerKm();
        EditText odo = field(box, "Odometer (" + distUnit() + ")",
                Double.isNaN(lastOdo) ? null : String.format(Locale.US, "%.0f", dist(lastOdo)));
        EditText fuel = field(box, "Fuel added (" + volUnit() + ")",
                copy == null ? null : trim(vol(copy.litres)));
        EditText cost = field(box, "Total cost (\u20B9)", copy == null ? null : trim(copy.cost));
        CheckBox full = new CheckBox(act);
        full.setText("Filled the tank to full");
        full.setChecked(copy == null || copy.full);
        box.addView(full);

        AlertDialog d = new AlertDialog.Builder(act, ThemeMode.dialogTheme(act))
                .setTitle(copy == null ? "Add fill-up" : "Add fill-up (copy)")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", null)
                .create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            double o = num(odo), f = num(fuel), c = num(cost);
            if (Double.isNaN(o) || Double.isNaN(f) || Double.isNaN(c) || f <= 0 || o < 0 || c < 0) {
                Toast.makeText(act, "Enter the odometer, fuel and cost", Toast.LENGTH_SHORT).show();
                return;
            }
            FuelLog.Entry e = new FuelLog.Entry();
            e.time = System.currentTimeMillis();
            e.odoKm = toKm(o);
            e.litres = toLitres(f);
            e.cost = c;
            e.full = full.isChecked();
            double l100 = log.stats().avgL100;
            log.add(e);
            FuelRange.filled(act, e, l100);
            refresh();
            onChange.run();
            d.dismiss();
        });
    }

    /** Asks for the tank size (once) and how full the tank is now, the starting point for the range. */
    private void showLevelDialog() {
        double tank = FuelRange.tank(act);
        if (Double.isNaN(tank)) { showTankDialog(); return; }
        if (Double.isNaN(log.stats().avgL100)) {
            Toast.makeText(act, "Add a few fill-ups first, so the mileage is known", Toast.LENGTH_LONG).show();
            return;
        }
        final double[] part = {1, 0.75, 0.5, 0.25, 0.1};
        new AlertDialog.Builder(act, ThemeMode.dialogTheme(act))
                .setTitle("How full is the tank now?")
                .setItems(new CharSequence[]{"Full", "Three quarters", "Half", "One quarter", "On reserve (about a tenth)"}, (d, which) -> {
                    FuelRange.setLevel(act, tank * part[which]);
                    refresh();
                    onChange.run();
                })
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Tank size", (d, w) -> showTankDialog())
                .show();
    }

    private void showTankDialog() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * act.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        double now = FuelRange.tank(act);
        EditText size = field(box, "Tank size (" + volUnit() + "), from the car's manual", Double.isNaN(now) ? null : trim(vol(now)));
        new AlertDialog.Builder(act, ThemeMode.dialogTheme(act))
                .setTitle("Fuel tank")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Next", (d, w) -> {
                    double v = num(size);
                    if (Double.isNaN(v) || v <= 0) return;
                    FuelRange.setTank(act, toLitres(v));
                    showLevelDialog();
                })
                .show();
    }

    private void confirmDelete(FuelLog.Entry e) {
        new AlertDialog.Builder(act, ThemeMode.dialogTheme(act))
                .setTitle("Delete this fill-up?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dlg, w) -> { log.remove(e); refresh(); onChange.run(); })
                .show();
    }
}
