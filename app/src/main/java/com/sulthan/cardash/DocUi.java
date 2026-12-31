package com.sulthan.cardash;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.text.InputType;
import android.widget.EditText;

import java.text.DateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The documents list (dialogs) and its reminder banner. */
final class DocUi {
    private static final String PREF = "documents", PREF_TOLD = "documents_told";
    static final String PREF_DAY = "documents_told_day";

    private DocUi() {}

    private static List<DocLog.Doc> docs(Context ctx) { return DocLog.parse(sp(ctx).getString(PREF, null)); }

    private static void save(Context ctx, List<DocLog.Doc> docs) { sp(ctx).edit().putString(PREF, DocLog.format(docs)).apply(); }

    /** The document that runs out first within a month, or null. */
    static DocLog.Doc soonest(Context ctx) {
        DocLog.Doc best = null;
        for (DocLog.Doc d : docs(ctx)) {
            if (d.expiry == 0 || DocLog.daysLeft(d.expiry, System.currentTimeMillis()) > DocLog.SOON_DAYS) continue;
            if (best == null || d.expiry < best.expiry) best = d;
        }
        return best;
    }

    /** Once when a month is left, then every day in the last week and after it has run out. */
    static void remindIfDue(Context ctx) {
        SharedPreferences sp = sp(ctx);
        long now = System.currentTimeMillis();
        String today = DriveLog.key(now);
        if (today.equals(sp.getString(PREF_DAY, ""))) return;
        Set<String> told = new HashSet<>(sp.getStringSet(PREF_TOLD, new HashSet<>()));
        StringBuilder text = new StringBuilder();
        for (DocLog.Doc d : docs(ctx)) {
            if (d.expiry == 0) continue;
            int left = DocLog.daysLeft(d.expiry, now);
            boolean first = left <= DocLog.SOON_DAYS && told.add(d.name + "@" + d.expiry);
            if (!first && left > DocLog.URGENT_DAYS) continue;
            if (text.length() > 0) text.append("\n");
            text.append(d.name).append(": ").append(DocLog.describe(d, now).toLowerCase(java.util.Locale.ROOT));
        }
        if (text.length() == 0) return;
        sp.edit().putString(PREF_DAY, today).putStringSet(PREF_TOLD, told).apply();
        AlertOverlay.get(ctx).show("DOCS", "Renew soon", text.toString(), AlertOverlay.AMBER, false, 12_000);
    }

    static void show(Activity act) {
        List<DocLog.Doc> docs = docs(act);
        long now = System.currentTimeMillis();
        CharSequence[] rows = new CharSequence[docs.size()];
        for (int i = 0; i < rows.length; i++) {
            DocLog.Doc d = docs.get(i);
            String date = d.expiry == 0 ? "" : "   ·   " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(d.expiry));
            rows[i] = d.name + date + "\n" + DocLog.describe(d, now);
        }
        new AlertDialog.Builder(act, ThemeMode.dialogTheme(act))
                .setTitle("Documents")
                .setItems(rows, (dlg, which) -> menu(act, docs, docs.get(which)))
                .setPositiveButton("Close", null)
                .setNeutralButton("Add document", (dlg, w) -> add(act, docs))
                .show();
    }

    private static void menu(Activity act, List<DocLog.Doc> docs, DocLog.Doc d) {
        if (d.expiry == 0) { pickDate(act, docs, d); return; }
        new AlertDialog.Builder(act, ThemeMode.dialogTheme(act))
                .setTitle(d.name)
                .setItems(new CharSequence[]{"Change expiry date", "Delete"}, (dlg, which) -> {
                    if (which == 0) { pickDate(act, docs, d); return; }
                    docs.remove(d);
                    save(act, docs);
                    show(act);
                })
                .setNegativeButton("Back", (dlg, w) -> show(act))
                .show();
    }

    private static void pickDate(Activity act, List<DocLog.Doc> docs, DocLog.Doc d) {
        Calendar c = Calendar.getInstance();
        if (d.expiry != 0) c.setTimeInMillis(d.expiry);
        DatePickerDialog p = new DatePickerDialog(act, ThemeMode.dialogTheme(act), (v, y, m, day) -> {
            Calendar pick = Calendar.getInstance();
            pick.set(y, m, day, 12, 0, 0);
            d.expiry = pick.getTimeInMillis();
            if (!docs.contains(d)) docs.add(d);
            save(act, docs);
            show(act);
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        p.setTitle(d.name + " expires on");
        p.show();
    }

    private static void add(Activity act, List<DocLog.Doc> docs) {
        EditText name = new EditText(act);
        name.setSingleLine(true);
        name.setHint("For example Road tax");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        int p = Math.round(24 * act.getResources().getDisplayMetrics().density);
        android.widget.FrameLayout box = new android.widget.FrameLayout(act);
        box.setPadding(p, p / 2, p, 0);
        box.addView(name);
        new AlertDialog.Builder(act, ThemeMode.dialogTheme(act))
                .setTitle("Add a document")
                .setView(box)
                .setNegativeButton("Cancel", (d, w) -> show(act))
                .setPositiveButton("Next", (d, w) -> pickDate(act, docs, new DocLog.Doc(ServiceLog.clean(name.getText().toString()), 0)))
                .show();
    }

    private static SharedPreferences sp(Context ctx) { return PreferenceManager.getDefaultSharedPreferences(ctx); }
}
