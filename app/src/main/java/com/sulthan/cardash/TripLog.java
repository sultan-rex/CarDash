package com.sulthan.cardash;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Separate trips, fed with the same once-a-second speeds as {@link DriveLog}. A trip starts when the car moves and
 * ends when it has stood still for five minutes or is switched off; moving again within five minutes of that carries
 * the same trip on (a stall, a quick stop). Stored as text, one trip per line, oldest first:
 * "startMs;endMs;km;topKmh;movingSec". A trip still running is the last line, with "*" in front.
 */
final class TripLog {
    interface Store {
        String read();
        void write(String text);
    }

    static final class Trip {
        long start, end; // end = the last time the car moved
        double km, topKmh, movingSec;

        double avgKmh() { return movingSec > 0 ? km / (movingSec / 3600.0) : 0; }
    }

    static final long PARKED_MS = 5 * 60_000L;
    /** Shorter than this is moving the car about, not a trip. */
    static final double MIN_KM = 0.3;
    private static final int KEEP = 500;
    private static final long SAVE_EVERY_MS = 30_000;

    private final Store store;
    private final List<Trip> trips = new ArrayList<>();
    private Trip running;
    private long lastSave;

    TripLog(Store store) {
        this.store = store;
        load();
    }

    /** One speed reading (NaN = unknown). Returns the trip that has just ended, or null. */
    synchronized Trip add(long now, double kmh, double dtSec) {
        Trip ended = running != null && now - running.end >= PARKED_MS ? finish() : null;
        boolean moving = kmh >= DriveLog.MOVING_KMH && kmh <= DriveLog.MAX_KMH;
        if (!moving) return ended;
        if (running == null) {
            Trip last = trips.isEmpty() ? null : trips.get(trips.size() - 1);
            if (last != null && now >= last.end && now - last.end < PARKED_MS) {
                running = last;
                trips.remove(trips.size() - 1);
            } else {
                running = new Trip();
                running.start = now;
            }
        }
        running.end = now;
        running.topKmh = Math.max(running.topKmh, kmh);
        if (dtSec > 0 && dtSec <= DriveLog.MAX_GAP_SEC) {
            running.km += kmh * dtSec / 3600.0;
            running.movingSec += dtSec;
        }
        if (now - lastSave >= SAVE_EVERY_MS) save(now);
        return ended;
    }

    /** Ends the running trip now. Returns it, or null when there is none or it was too short to keep. */
    synchronized Trip finish() {
        Trip t = running;
        running = null;
        if (t == null) return null;
        boolean keep = t.km >= MIN_KM;
        if (keep) trips.add(t);
        while (trips.size() > KEEP) trips.remove(0);
        save(t.end);
        return keep ? t : null;
    }

    synchronized boolean isRunning() { return running != null; }

    /** Newest first; [dayKey] limits it to the trips that started that day, null gives all. */
    synchronized List<Trip> list(String dayKey) {
        List<Trip> out = new ArrayList<>();
        if (running != null && running.km >= MIN_KM && (dayKey == null || DriveLog.key(running.start).equals(dayKey))) out.add(running);
        for (int i = trips.size() - 1; i >= 0; i--) {
            Trip t = trips.get(i);
            if (dayKey == null || DriveLog.key(t.start).equals(dayKey)) out.add(t);
        }
        return out;
    }

    synchronized void clear() {
        trips.clear();
        running = null;
        save(0);
    }

    synchronized void flush() { save(lastSave); }

    private void save(long now) {
        StringBuilder sb = new StringBuilder();
        for (Trip t : trips) line(sb, t);
        if (running != null) line(sb.append('*'), running);
        store.write(sb.toString());
        lastSave = now;
    }

    private static void line(StringBuilder sb, Trip t) {
        sb.append(String.format(Locale.US, "%d;%d;%.3f;%.1f;%.0f\n", t.start, t.end, t.km, t.topKmh, t.movingSec));
    }

    private void load() {
        String text = store.read();
        if (text == null) return;
        for (String l : text.split("\n")) {
            boolean run = l.startsWith("*");
            String[] p = (run ? l.substring(1) : l).split(";");
            if (p.length != 5) continue;
            try {
                Trip t = new Trip();
                t.start = Long.parseLong(p[0]);
                t.end = Long.parseLong(p[1]);
                t.km = Double.parseDouble(p[2]);
                t.topKmh = Double.parseDouble(p[3]);
                t.movingSec = Double.parseDouble(p[4]);
                if (run) running = t; else trips.add(t);
            } catch (NumberFormatException ignored) { }
        }
    }
}
