package com.sulthan.cardash;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Talks to a Bluetooth ELM327 OBD-II adapter on a background thread and
 * publishes readings to listeners on the main thread.
 */
public final class ObdManager {
    private static final String TAG = "ObdManager";
    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    /** The wait after a failed search doubles from the first to the second of these. */
    private static final long RETRY_MIN_MS = 5_000;
    private static final long RETRY_MAX_MS = 40_000;

    /**
     * Bluetooth and Wi-Fi share one radio on the tablet. Searching for an adapter that is not there
     * stalls a wireless Android Auto session until it times out (15 s without data); even a search cut
     * to 6 s did. So there is no searching while a phone is connected, nor for this long after it
     * drops, because the search also blocks the Bluetooth call that brings the phone back.
     */
    private static final long AFTER_PHONE_MS = 45_000;
    /**
     * Android Auto calling a phone also gets the radio to itself, but only this long at a time: with no
     * phone around it calls for ever, and the adapter must still be found then.
     */
    private static final long CALLING_MAX_MS = 120_000;

    interface PhoneCheck {
        boolean connected();
        boolean calling();
    }

    private static final PhoneCheck NO_PHONE = new PhoneCheck() {
        @Override public boolean connected() { return false; }
        @Override public boolean calling() { return false; }
    };

    public enum State { DISCONNECTED, CONNECTING, CONNECTED }

    public interface Listener {
        void onObdData(ObdData data);
        void onObdState(State state, String message);
    }

    public interface DtcCallback {
        /** codes is null when the request failed; message explains why. */
        void onResult(List<String> codes, String message);
    }

    private static final ObdManager INSTANCE = new ObdManager();
    public static ObdManager get() { return INSTANCE; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ConcurrentLinkedQueue<Job> jobs = new ConcurrentLinkedQueue<>();
    private final ObdData data = new ObdData();

    private volatile State state = State.DISCONNECTED;
    private volatile String stateMessage = "OBD off";
    private volatile Thread worker;
    private volatile boolean running;
    private volatile BluetoothSocket socket;
    private volatile String address;
    private volatile PhoneCheck phone = NO_PHONE;
    /** This search follows a full wait for a calling Android Auto, so calling no longer ends it. */
    private volatile boolean ourTurn;

    private ObdManager() {}

    public State state() { return state; }
    public String stateMessage() { return stateMessage; }
    public synchronized ObdData snapshot() { return data.copy(); }

    public void addListener(Listener l) {
        listeners.add(l);
        l.onObdState(state, stateMessage);
        l.onObdData(snapshot());
    }

    public void removeListener(Listener l) { listeners.remove(l); }

    /** Does nothing when already working with this adapter, so a connection or a wait is not restarted. */
    public synchronized void start(String address, PhoneCheck phone) {
        this.phone = phone;
        Thread w = worker;
        if (running && w != null && w.isAlive() && address != null && address.equals(this.address)) return;
        stop();
        this.address = address;
        running = true;
        Thread t = new Thread(() -> runAdapter(address), "obd");
        worker = t;
        t.start();
    }

    public synchronized void stop() {
        running = false;
        closeSocket();
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        jobs.clear();
        synchronized (this) { clear(data); }
        setState(State.DISCONNECTED, "OBD off");
        publish();
    }

    public void readDtcs(DtcCallback cb) { enqueue(new Job(false, cb)); }
    public void clearDtcs(DtcCallback cb) { enqueue(new Job(true, cb)); }

    private void enqueue(Job job) {
        if (state != State.CONNECTED) {
            main.post(() -> job.cb.onResult(null, "Adapter not connected"));
            return;
        }
        jobs.add(job);
    }

    // ------------------------------------------------------------- adapter

    private void runAdapter(String address) {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        long retry = RETRY_MIN_MS;
        while (alive()) {
            if (bt == null) {
                setState(State.DISCONNECTED, "No Bluetooth");
                return;
            }
            if (!bt.isEnabled()) {
                setState(State.CONNECTING, "Turning on Bluetooth…");
                try { bt.enable(); } catch (SecurityException ignored) {}
                if (!sleep(3000)) return;
                continue;
            }
            if (!waitForAndroidAuto()) return;
            try {
                setState(State.CONNECTING, "Connecting…");
                BluetoothDevice dev = bt.getRemoteDevice(address);
                bt.cancelDiscovery();
                BluetoothSocket s = connect(dev);
                retry = RETRY_MIN_MS;
                Elm elm = new Elm(s.getInputStream(), s.getOutputStream());
                initAdapter(elm);
                setState(State.CONNECTED, "Connected");
                pollLoop(elm);
            } catch (IOException | SecurityException e) {
                Log.w(TAG, "OBD connection failed", e);
                if (!alive()) return; // stopped: the socket may already belong to a newer search
                closeSocket();
                synchronized (this) { clear(data); }
                publish();
                setState(State.DISCONNECTED, "Adapter not found, retrying");
                if (mustYield()) continue; // cut short for Android Auto, so not a failed search
                if (!sleep(retry)) return;
                retry = Math.min(retry * 2, RETRY_MAX_MS);
            }
        }
    }

    /** Returns at once when Android Auto is idle. False when the search has been stopped meanwhile. */
    private boolean waitForAndroidAuto() {
        ourTurn = false;
        if (!phone.connected() && !phone.calling()) return alive();
        setState(State.DISCONNECTED, "Paused for Android Auto");
        long now = SystemClock.elapsedRealtime();
        long busyAt = now, connectedAt = now;
        while (now - busyAt < AFTER_PHONE_MS && now - connectedAt < CALLING_MAX_MS) {
            if (!sleep(250)) return false;
            now = SystemClock.elapsedRealtime();
            if (phone.connected()) busyAt = connectedAt = now;
            else if (phone.calling()) busyAt = now;
        }
        ourTurn = now - connectedAt >= CALLING_MAX_MS;
        return true;
    }

    private boolean mustYield() { return phone.connected() || (phone.calling() && !ourTurn); }

    /** Opens {@link #socket}, giving up as soon as Android Auto needs the radio. */
    private BluetoothSocket connect(BluetoothDevice dev) throws IOException {
        AtomicBoolean done = new AtomicBoolean();
        Thread guard = new Thread(() -> {
            while (!done.get()) {
                if (mustYield()) {
                    BluetoothSocket s = socket;
                    if (!done.get() && s != null) try { s.close(); } catch (IOException ignored) {}
                }
                SystemClock.sleep(250);
            }
        }, "obd-guard");
        guard.setDaemon(true);
        guard.start();
        try {
            try {
                return open(dev.createRfcommSocketToServiceRecord(SPP_UUID));
            } catch (IOException first) {
                if (!alive() || mustYield()) throw first;
                // Many cheap ELM327 clones only accept a raw connection on channel 1.
                closeSocket();
                try {
                    Method m = dev.getClass().getMethod("createRfcommSocket", int.class);
                    return open((BluetoothSocket) m.invoke(dev, 1));
                } catch (Exception e) {
                    throw first;
                }
            }
        } finally {
            done.set(true);
        }
    }

    /** Known as {@link #socket} before it connects, so that stopping also ends a search in progress. */
    private BluetoothSocket open(BluetoothSocket s) throws IOException {
        synchronized (this) {
            if (!alive()) {
                s.close();
                throw new IOException("stopped");
            }
            socket = s;
        }
        s.connect();
        return s;
    }

    private void initAdapter(Elm elm) throws IOException {
        elm.send("ATZ", 3000);   // reset
        elm.send("ATE0", 1000);  // no echo
        elm.send("ATL0", 1000);  // no line feeds
        elm.send("ATS0", 1000);  // no spaces
        elm.send("ATH0", 1000);  // no headers
        elm.send("ATSP0", 1000); // auto-detect protocol
        elm.send("0100", 10000); // forces the protocol search
    }

    /** PIDs read every cycle (fast) and in rotation (slow). */
    private static final String[] FAST = {"0C", "0D"};
    private static final String[] SLOW = {"05", "11", "04", "0F", "RV"};

    /**
     * A PID that fails this many times in a row is set aside, then asked again after a pause:
     * a car whose engine computer is still waking up (ignition on, engine not started) answers
     * NO DATA at first, and giving up for good would leave speed and RPM blank for the whole drive.
     */
    private static final int MAX_MISSES = 3;
    private static final long RETRY_FAST_MS = 5_000;
    private static final long RETRY_SLOW_MS = 30_000;
    private final Map<String, Long> skippedUntil = new HashMap<>();

    private void pollLoop(Elm elm) throws IOException {
        Map<String, Integer> misses = new HashMap<>();
        skippedUntil.clear();
        int slowIdx = 0;
        while (alive()) {
            for (String pid : FAST) readPid(elm, pid, misses);
            readPid(elm, SLOW[slowIdx], misses);
            slowIdx = (slowIdx + 1) % SLOW.length;
            publish();

            Job job;
            while ((job = jobs.poll()) != null) runJob(elm, job);
            if (!sleep(50)) return;
        }
    }

    private void readPid(Elm elm, String pid, Map<String, Integer> misses) throws IOException {
        Integer m = misses.get(pid);
        if (m != null && m >= MAX_MISSES) {
            Long until = skippedUntil.get(pid);
            long now = SystemClock.elapsedRealtime();
            if (until == null) {
                // Just failed for the third time: show "--" rather than an old value, and wait.
                skippedUntil.put(pid, now + (isFast(pid) ? RETRY_FAST_MS : RETRY_SLOW_MS));
                clearPid(pid);
                return;
            }
            if (now < until) return;
            skippedUntil.remove(pid);
            m = MAX_MISSES - 1; // one more try; a failure sets it aside again
            misses.put(pid, m);
        }

        if (pid.equals("RV")) {
            String r = elm.send("ATRV", 1000);
            try {
                double v = Double.parseDouble(r.replaceAll("[^0-9.]", ""));
                synchronized (this) { data.voltage = v; }
                misses.remove(pid); // only a run of failures in a row counts
            } catch (NumberFormatException e) {
                misses.put(pid, m == null ? 1 : m + 1);
            }
            return;
        }

        int[] b = parse(elm.send("01" + pid, 1500), "41" + pid);
        if (b == null || b.length == 0) {
            misses.put(pid, m == null ? 1 : m + 1);
            return;
        }
        misses.remove(pid);
        skippedUntil.remove(pid);
        synchronized (this) {
            switch (pid) {
                case "0C": if (b.length >= 2) data.rpm = (b[0] * 256 + b[1]) / 4.0; break;
                case "0D": data.speedKmh = b[0]; break;
                case "05": data.coolantC = b[0] - 40; break;
                case "11": data.throttlePct = b[0] * 100 / 255.0; break;
                case "04": data.loadPct = b[0] * 100 / 255.0; break;
                case "0F": data.intakeC = b[0] - 40; break;
            }
        }
    }

    private void runJob(Elm elm, Job job) throws IOException {
        if (job.clear) {
            String r = elm.send("04", 5000);
            boolean ok = r.contains("44");
            main.post(() -> job.cb.onResult(ok ? new ArrayList<>() : null,
                    ok ? "Codes cleared" : "The car refused to clear codes (" + r + ")"));
            return;
        }
        String proto = elm.send("ATDPN", 1000).replace("A", "").trim();
        boolean can = proto.matches("[6-9]");
        String r = elm.send("03", 5000);
        List<String> codes = decodeDtcs(r, can);
        main.post(() -> job.cb.onResult(codes, codes == null ? "No response (" + r + ")" : null));
    }

    private static boolean isFast(String pid) {
        for (String f : FAST) if (f.equals(pid)) return true;
        return false;
    }

    private synchronized void clearPid(String pid) {
        switch (pid) {
            case "0C": data.rpm = Double.NaN; break;
            case "0D": data.speedKmh = Double.NaN; break;
            case "05": data.coolantC = Double.NaN; break;
            case "11": data.throttlePct = Double.NaN; break;
            case "04": data.loadPct = Double.NaN; break;
            case "0F": data.intakeC = Double.NaN; break;
            case "RV": data.voltage = Double.NaN; break;
        }
    }

    // ------------------------------------------------------------- parsing

    /** Returns the data bytes following {@code header} (e.g. "410C"), or null. */
    static int[] parse(String resp, String header) {
        if (isError(resp)) return null;
        for (String line : resp.split("[\r\n]+")) {
            String l = line.replaceAll("\\s", "").toUpperCase(Locale.US);
            int i = l.indexOf(header);
            if (i < 0) continue;
            String hex = l.substring(i + header.length());
            int n = hex.length() / 2;
            int[] out = new int[n];
            try {
                for (int k = 0; k < n; k++) out[k] = Integer.parseInt(hex.substring(k * 2, k * 2 + 2), 16);
            } catch (NumberFormatException e) {
                return null;
            }
            return out;
        }
        return null;
    }

    /**
     * Decodes a mode 03 response. Older cars send "43" + up to three codes per line;
     * CAN cars send "43" + a code count, split over numbered frames ("0:", "1:").
     */
    static List<String> decodeDtcs(String resp, boolean can) {
        List<String> codes = new ArrayList<>();
        if (resp.contains("NO DATA")) return codes; // no stored codes
        if (isError(resp)) return null;
        boolean sawHeader = false;
        if (can) {
            StringBuilder sb = new StringBuilder();
            for (String line : resp.split("[\r\n]+")) {
                String l = line.replaceAll("\\s", "").toUpperCase(Locale.US);
                if (l.matches("[0-9A-F]{3}")) continue;  // total byte count line
                sb.append(l.replaceFirst("^[0-9A-F]:", ""));
            }
            String s = sb.toString();
            int p = 0;
            while ((p = s.indexOf("43", p)) >= 0 && p + 4 <= s.length()) {
                sawHeader = true;
                int n;
                try { n = Integer.parseInt(s.substring(p + 2, p + 4), 16); }
                catch (NumberFormatException e) { break; }
                int start = p + 4;
                for (int k = 0; k < n && start + 4 * k + 4 <= s.length(); k++) {
                    addDtc(codes, s.substring(start + 4 * k, start + 4 * k + 4));
                }
                p = start + 4 * n;
            }
        } else {
            for (String line : resp.split("[\r\n]+")) {
                String l = line.replaceAll("\\s", "").toUpperCase(Locale.US);
                int i = l.indexOf("43");
                if (i < 0) continue;
                sawHeader = true;
                String hex = l.substring(i + 2);
                for (int k = 0; k + 4 <= hex.length(); k += 4) addDtc(codes, hex.substring(k, k + 4));
            }
        }
        return sawHeader ? codes : null;
    }

    private static void addDtc(List<String> codes, String raw) {
        if (raw.equals("0000")) return;
        String code = formatDtc(raw);
        if (code != null && !codes.contains(code)) codes.add(code);
    }

    private static String formatDtc(String raw) {
        try {
            int first = Integer.parseInt(raw.substring(0, 1), 16);
            char system = "PCBU".charAt(first >> 2);
            return system + Integer.toString(first & 3) + raw.substring(1);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isError(String r) {
        return r.isEmpty() || r.contains("NO DATA") || r.contains("ERROR") || r.contains("UNABLE")
                || r.contains("STOPPED") || r.contains("?") || r.contains("BUS");
    }

    // ------------------------------------------------------------- helpers

    private static void clear(ObdData d) {
        d.speedKmh = d.rpm = d.coolantC = d.throttlePct = d.loadPct = d.intakeC = d.voltage = Double.NaN;
    }

    /** True only for the current worker; an old worker that hasn't exited yet stays quiet. */
    private boolean alive() {
        return running && Thread.currentThread() == worker;
    }

    private void setState(State s, String msg) {
        if (Thread.currentThread() != Looper.getMainLooper().getThread() && !alive()) return;
        state = s;
        stateMessage = msg;
        main.post(() -> { for (Listener l : listeners) l.onObdState(s, msg); });
    }

    private void publish() {
        if (Thread.currentThread() != Looper.getMainLooper().getThread() && !alive()) return;
        ObdData snap = snapshot();
        main.post(() -> { for (Listener l : listeners) l.onObdData(snap); });
    }

    private void closeSocket() {
        BluetoothSocket s = socket;
        socket = null;
        if (s != null) try { s.close(); } catch (IOException ignored) {}
    }

    private boolean sleep(long ms) {
        try {
            Thread.sleep(ms);
            return alive();
        } catch (InterruptedException e) {
            return false;
        }
    }

    private static final class Job {
        final boolean clear;
        final DtcCallback cb;
        Job(boolean clear, DtcCallback cb) { this.clear = clear; this.cb = cb; }
    }

    /** Minimal ELM327 command/response channel. Responses end with the '>' prompt. */
    private static final class Elm {
        private final InputStream in;
        private final OutputStream out;

        Elm(InputStream in, OutputStream out) {
            this.in = in;
            this.out = out;
        }

        String send(String cmd, long timeoutMs) throws IOException {
            while (in.available() > 0) in.read(); // drop stale bytes
            out.write((cmd + "\r").getBytes("US-ASCII"));
            out.flush();
            StringBuilder sb = new StringBuilder();
            long deadline = SystemClock.elapsedRealtime() + timeoutMs;
            while (SystemClock.elapsedRealtime() < deadline) {
                if (in.available() > 0) {
                    int c = in.read();
                    if (c < 0) throw new IOException("Stream closed");
                    if (c == '>') break;
                    sb.append((char) c);
                } else {
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException e) {
                        throw new IOException("Interrupted");
                    }
                }
            }
            return sb.toString().replace("SEARCHING...", "").replace('\r', '\n').trim();
        }
    }
}
