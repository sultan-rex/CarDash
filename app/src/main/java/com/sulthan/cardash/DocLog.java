package com.sulthan.cardash;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Papers that run out: insurance, pollution certificate, licence. One text line each: "name|expiryMs" (0 = not set). */
final class DocLog {
    static final class Doc {
        String name;
        long expiry;

        Doc(String name, long expiry) { this.name = name; this.expiry = expiry; }
    }

    static final int SOON_DAYS = 30, URGENT_DAYS = 7;

    private DocLog() {}

    static List<Doc> parse(String text) {
        List<Doc> out = new ArrayList<>();
        if (text == null) {
            for (String n : new String[]{"Insurance", "Pollution certificate (PUC)", "Driving licence"}) out.add(new Doc(n, 0));
            return out;
        }
        for (String line : text.split("\n")) {
            int bar = line.lastIndexOf('|');
            if (bar <= 0) continue;
            try { out.add(new Doc(line.substring(0, bar), Long.parseLong(line.substring(bar + 1)))); } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    static String format(List<Doc> docs) {
        StringBuilder sb = new StringBuilder();
        for (Doc d : docs) sb.append(ServiceLog.clean(d.name)).append('|').append(d.expiry).append('\n');
        return sb.toString();
    }

    /** Whole calendar days until the expiry date: 0 on the day itself, negative once it has passed. */
    static int daysLeft(long expiry, long now) {
        return (int) Math.round((midnight(expiry) - midnight(now)) / 86_400_000.0);
    }

    private static long midnight(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static String describe(Doc d, long now) {
        if (d.expiry == 0) return "Tap to set the expiry date";
        int n = daysLeft(d.expiry, now);
        return n < 0 ? "Expired" : n == 0 ? "Expires today" : n == 1 ? "1 day left" : n + " days left";
    }
}
