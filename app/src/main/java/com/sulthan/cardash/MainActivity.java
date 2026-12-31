package com.sulthan.cardash;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements ObdManager.Listener {
    private static final String[] MUSIC_APPS = {
            "com.spotify.music", "com.google.android.apps.youtube.music", "com.google.android.music", "com.android.music"};
    private Prefs prefs;
    private TextView statSpeed, statSpeedLabel, statRpm, statCoolant, statVolt, obdStatus;
    private ImageView obdDot, npArt;
    private TextView npTitle, npArtist;
    private ImageButton npPlay;
    private PagerView pager;
    private DockView dock;
    private View controls; // the Controls panel, built the first time it is opened
    private ControlTile btnTheme, obdTile;
    private boolean appliedNight;
    private VerticalSliderView slVolume, slBrightness;
    private ImageButton btnMute, btnDim;
    private android.media.AudioManager audio;
    private boolean slidersBusy; // a finger is on a slider, so do not fight it with a refresh
    private TextView sTopDay, sTopMonth, sKmDay, sService;
    private View aaTile;
    private ImageView aaIcon;
    private TextView aaTitle, aaStatus, phoneStatus;
    private ImageView aaArrow, phoneDot;
    private Boolean aaShown; // what the tile currently shows; null until first drawn
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable aaPoll = new Runnable() {
        @Override public void run() {
            if (pager != null && pager.isScrolling()) { ui.postDelayed(this, 300); return; } // never relayout mid-swipe
            if (ThemeMode.night(MainActivity.this) != appliedNight) { recreate(); return; } // 7 pm or 6 am passed
            if (showing(DockView.HOME)) { updateAaTile(); updateTripStats(false); }
            if (showing(DockView.GAUGES)) updateDriveStats();
            if (controlsOpen()) syncSliders();
            ui.postDelayed(this, 1500);
        }
    };
    private FuelLog fuelLog;
    private FuelPage fuel; // null until the Fuel page has been built
    private boolean fuelStale;
    private TextView homeMileage;
    private TextView[] statLabels;
    private TurnView aaTurn;
    private ImageView dtcIcon; // null until the Gauges page has been built
    private TextView dtcLabel;
    /** Stored fault codes when last read, or -1 when not read. Kept while the screen is rebuilt. */
    private static int dtcCount = -1;
    private static boolean dtcAsked;
    private ConnectControls connect;
    private SpeedoView speedo;
    private HorizonView horizon;
    private GaugeView gRpm, gCoolant, gThrottle, gLoad, gVolt;

    private double gpsSpeedKmh = Double.NaN;
    private ObdData lastObd = new ObdData();
    private boolean obdConnected;
    private ObdManager.State obdState = ObdManager.State.DISCONNECTED;
    private String obdMessage = "";

    private MediaSessionManager sessions;
    private MediaController controller;
    private boolean mediaAccess;

    private boolean launchedForHotspot;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // A car dashboard: show over a simple (no PIN) lock screen when it wakes. Staying lit is only
        // while charging (see applyKeepAwake); on battery the screen times out as usual.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        setContentView(R.layout.cd_activity_main);
        prefs = new Prefs(this);

        statSpeed = findViewById(R.id.stat_speed);
        statSpeedLabel = findViewById(R.id.stat_speed_label);
        statRpm = findViewById(R.id.stat_rpm);
        statCoolant = findViewById(R.id.stat_coolant);
        statVolt = findViewById(R.id.stat_volt);
        obdStatus = findViewById(R.id.obd_status);
        obdDot = findViewById(R.id.obd_dot);
        npArt = findViewById(R.id.np_art);
        npTitle = findViewById(R.id.np_title);
        npArtist = findViewById(R.id.np_artist);
        npPlay = findViewById(R.id.np_play);

        appliedNight = ThemeMode.night(this);
        aaTile = findViewById(R.id.tile_aa);
        aaIcon = findViewById(R.id.tile_aa_icon);
        aaTitle = findViewById(R.id.tile_aa_title);
        aaStatus = findViewById(R.id.tile_aa_status);
        aaArrow = findViewById(R.id.tile_aa_arrow);
        phoneDot = findViewById(R.id.phone_dot);
        phoneStatus = findViewById(R.id.phone_status);
        aaTile.setOnClickListener(v -> openAndroidAuto());
        horizon = findViewById(R.id.horizon);
        horizon.setSweep(270);
        horizon.setTicks(false);
        dock = findViewById(R.id.dock);
        dock.setOnPick(this::pick);
        pager = findViewById(R.id.pager);
        pager.setOnPageChange(new PagerView.OnPageChange() {
            @Override public void onPage(int page) {
                if (!controlsOpen()) dock.select(page);
                refreshPage(page);
            }
            @Override public void onDragStart() {
                refreshPage(pager.page() - 1);
                refreshPage(pager.page() + 1);
            }
        });
        findViewById(R.id.speed_card).setOnClickListener(v -> pick(DockView.GAUGES));
        aaTurn = findViewById(R.id.tile_aa_turn);
        statLabels = new TextView[]{findViewById(R.id.stat_1_label), findViewById(R.id.stat_2_label), findViewById(R.id.stat_3_label)};
        findViewById(R.id.stat_1).setOnClickListener(v -> pick(obdConnected ? DockView.GAUGES : DockView.DRIVES));
        findViewById(R.id.stat_2).setOnClickListener(v -> pick(obdConnected ? DockView.GAUGES : DockView.DRIVES));
        findViewById(R.id.stat_3).setOnClickListener(v -> { if (obdConnected) pick(DockView.GAUGES); else ServiceUi.show(this); });
        fuelLog = new FuelLog(this);
        homeMileage = findViewById(R.id.home_mileage);
        homeMileage.setOnClickListener(v -> pick(DockView.FUEL)); // tap: the fill-up page
        findViewById(R.id.now_playing).setOnClickListener(v -> { if (!mediaAccess) openMediaAccessSettings(this); });

        findViewById(R.id.np_prev).setOnClickListener(v -> { if (controller != null) controller.getTransportControls().skipToPrevious(); });
        findViewById(R.id.np_next).setOnClickListener(v -> { if (controller != null) controller.getTransportControls().skipToNext(); });
        npPlay.setOnClickListener(v -> togglePlay());

        sessions = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        registerReceiver(wifiReceiver, new IntentFilter(WifiManager.NETWORK_STATE_CHANGED_ACTION));
        requestRuntimePermissions();
        CrashGuard.recover(this, getIntent());
        dock.select(DockView.HOME);
        if (savedInstanceState != null) { // rebuilt, for example because day turned to night
            int page = savedInstanceState.getInt(STATE_PAGE, 0);
            if (page != 0) {
                buildPage(page);
                pager.setPage(page);
                dock.select(page);
            }
            if (savedInstanceState.getBoolean(STATE_CONTROLS)) openControls();
        }
        handleOpen(getIntent());
        ui.postDelayed(buildRest, 700);
    }

    // ---------------------------------------------------------------- pages and dock

    private static final String STATE_PAGE = "page", STATE_CONTROLS = "controls";
    private static final String EXTRA_OPEN = "open_dock_item";

    /** Home is built first; the other pages follow once it is on screen, one at a time while nothing else is going on. */
    private final Runnable buildRest = () -> android.os.Looper.myQueue().addIdleHandler(() -> {
        if (isFinishing() || isDestroyed()) return false;
        if (pager.isScrolling()) return true;
        if (speedo == null) { buildPage(DockView.GAUGES); return true; }
        if (fuel == null) buildPage(DockView.FUEL);
        return false;
    });

    /** Opens a dock item from another screen of the app. */
    static void open(Activity from, int item) {
        from.startActivity(new Intent(from, MainActivity.class).putExtra(EXTRA_OPEN, item)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        from.finish();
    }

    private void handleOpen(Intent intent) {
        if (intent == null || !intent.hasExtra(EXTRA_OPEN)) return;
        int item = intent.getIntExtra(EXTRA_OPEN, DockView.HOME);
        intent.removeExtra(EXTRA_OPEN); // once only, not again when the screen is rebuilt
        pick(item);
    }

    private void pick(int item) {
        if (item == DockView.DRIVES) { startActivity(new Intent(this, DrivesActivity.class)); return; }
        if (item == DockView.HUD) { startActivity(new Intent(this, HudActivity.class)); return; }
        if (item == DockView.CONTROLS) {
            if (controlsOpen()) closeControls(); else openControls();
            return;
        }
        boolean covered = controlsOpen();
        buildPage(item);
        if (covered) pager.setPage(item); else pager.goTo(item);
        closeControls();
        refreshPage(item);
    }

    /** Whether a page can be seen now; its neighbours can too while the pages are being dragged. */
    private boolean showing(int page) {
        return !controlsOpen() && (pager.page() == page || pager.isScrolling());
    }

    private void buildPage(int page) {
        if (page == DockView.GAUGES && speedo == null) buildGauges();
        if (page == DockView.FUEL && fuel == null) {
            getLayoutInflater().inflate(R.layout.page_fuel, (android.view.ViewGroup) findViewById(R.id.page_fuel));
            fuel = new FuelPage(this, prefs, fuelLog, this::showMileage);
            fuelStale = true;
        }
    }

    private void buildGauges() {
        getLayoutInflater().inflate(R.layout.page_gauges, (android.view.ViewGroup) findViewById(R.id.page_gauges));
        speedo = findViewById(R.id.g_speedo);
        gRpm = findViewById(R.id.g_rpm);
        gCoolant = findViewById(R.id.g_coolant);
        gThrottle = findViewById(R.id.g_throttle);
        gLoad = findViewById(R.id.g_load);
        gVolt = findViewById(R.id.g_volt);
        sTopDay = findViewById(R.id.s_top_day);
        sTopMonth = findViewById(R.id.s_top_month);
        sKmDay = findViewById(R.id.s_km_day);
        sService = findViewById(R.id.s_service);
        findViewById(R.id.btn_service).setOnClickListener(v -> ServiceUi.show(this));
        findViewById(R.id.btn_dtc).setOnClickListener(v -> readCodes());
        dtcIcon = findViewById(R.id.dtc_icon);
        dtcLabel = findViewById(R.id.dtc_label);
        applyGaugeUnits();
    }

    private void applyGaugeUnits() {
        if (speedo == null) return;
        if (prefs.mph()) speedo.setRange(160, 20, "mph"); else speedo.setRange(240, 20, "km/h");
        if (prefs.fahrenheit()) gCoolant.setRange(100, 266, 221, "°F");
        else gCoolant.setRange(40, 130, 105, "°C");
    }

    /** Brings a page up to date just before it is seen; hidden pages are left alone. */
    private void refreshPage(int page) {
        if (page < DockView.HOME || page > DockView.FUEL) return;
        buildPage(page);
        if (page == DockView.HOME) {
            renderHome();
            updateTripStats(true);
            updateAaTile();
        } else if (page == DockView.GAUGES) {
            renderGauges();
            updateDriveStats();
            showDtcCount();
            // The Service button reads "Service", or the job's name in amber when one is due or close.
            String svc = ServiceUi.summary(this);
            boolean urgent = svc.endsWith(" due") || svc.endsWith(" soon");
            setIfChanged(sService, urgent ? svc : "Service");
            sService.setTextColor(urgent ? ArcStyle.AMBER : GaugeView.color(this, R.color.text));
        } else if (fuelStale) {
            fuelStale = false;
            fuel.refresh();
        }
    }

    private void showMileage() {
        String text = FuelPage.mileage(fuelLog, prefs.mph());
        double left = FuelRange.km(this, fuelLog.stats().avgL100);
        if (!Double.isNaN(left)) text += String.format(Locale.US, "  ·  %.0f %s left", prefs.dist(left), prefs.distUnit());
        setIfChanged(homeMileage, text);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(STATE_PAGE, pager.page());
        out.putBoolean(STATE_CONTROLS, controlsOpen());
    }

    // ---------------------------------------------------------------- Controls panel

    private boolean controlsOpen() { return controls != null && controls.getVisibility() == View.VISIBLE; }

    private void openControls() {
        if (controls == null) {
            controls = ((android.view.ViewStub) findViewById(R.id.controls_stub)).inflate();
            btnTheme = findViewById(R.id.btn_theme);
            btnTheme.setOnClickListener(v -> showThemeDialog());
            obdTile = findViewById(R.id.btn_obd);
            obdTile.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
            findViewById(R.id.btn_screen_off).setOnClickListener(v -> ScreenOff.press(this));
            findViewById(R.id.btn_settings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
            connect = new ConnectControls(this);
            setupSliders();
        }
        controls.setVisibility(View.VISIBLE);
        dock.select(DockView.CONTROLS);
        updateThemeButton();
        showObdTile();
        startControls();
    }

    private void closeControls() {
        if (!controlsOpen()) return;
        controls.setVisibility(View.GONE);
        stopControls();
        dock.select(pager.page());
        refreshPage(pager.page());
    }

    /** The panel listens for Wi-Fi, Bluetooth and volume changes only while it is open and on screen. */
    private void startControls() {
        if (controlsLive || !controlsOpen()) return;
        controlsLive = true;
        connect.start();
        registerReceiver(volumeReceiver, new IntentFilter("android.media.VOLUME_CHANGED_ACTION"));
        syncSliders();
    }

    private void stopControls() {
        if (!controlsLive) return;
        controlsLive = false;
        connect.stop();
        try { unregisterReceiver(volumeReceiver); } catch (IllegalArgumentException ignored) { }
    }

    private boolean controlsLive;

    private void showObdTile() {
        if (obdTile == null) return;
        obdTile.set(obdState == ObdManager.State.CONNECTED ? ControlTile.ACTIVE : ControlTile.OFF, obdMessage);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        CrashGuard.recover(this, intent);
        handleOpen(intent);
    }

    private final BroadcastReceiver plugReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent intent) { applyKeepAwake(); }
    };

    /** Keeps the screen on while the charger is connected; on battery it sleeps after the timeout. */
    private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent intent) { syncSliders(); }
    };

    /** Lowest brightness the slider can set, so the screen can never be turned fully black. */
    /**
     * The brightness slider's lower part (0 to DIM_ZONE percent) is the software dimmer, with the backlight held at
     * its minimum; above it the real backlight rises from its minimum to its maximum.
     */
    private static final int DIM_ZONE = 30;
    /** The backlight range Android allows on this tablet (10 to 237); filled in from the system when possible. */
    private int sysMin = 10, sysMax = 255;

    @SuppressWarnings("JavaReflectionMemberAccess")
    private void readBrightnessRange() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            int min = (Integer) android.os.PowerManager.class.getMethod("getMinimumScreenBrightnessSetting").invoke(pm);
            int max = (Integer) android.os.PowerManager.class.getMethod("getMaximumScreenBrightnessSetting").invoke(pm);
            if (min >= 0 && max > min) { sysMin = min; sysMax = max; }
        } catch (Exception ignored) { /* keep the defaults */ }
    }

    /** Slider position 0-100 from what the screen is doing now. */
    private int brightnessPercent() {
        int dark = DimService.darkness(this);
        if (dark > 0) return Math.round(DIM_ZONE * (1f - dark / (float) DimService.MAX_DARKNESS));
        int b = currentBrightness();
        int p = DIM_ZONE + (b - sysMin) * (100 - DIM_ZONE) / Math.max(1, sysMax - sysMin);
        return Math.max(DIM_ZONE, Math.min(100, p));
    }

    private void setBrightnessPercent(int p) {
        if (p < DIM_ZONE) {
            setBacklight(sysMin);
            DimService.setDarkness(this, Math.round(DimService.MAX_DARKNESS * (1f - p / (float) DIM_ZONE)));
        } else {
            DimService.setDarkness(this, 0);
            setBacklight(sysMin + (p - DIM_ZONE) * (sysMax - sysMin) / (100 - DIM_ZONE));
        }
    }

    private void setupSliders() {
        readBrightnessRange();
        audio = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        slVolume = findViewById(R.id.sl_volume);
        slBrightness = findViewById(R.id.sl_brightness);
        slVolume.setMax(audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
        slBrightness.setMax(100);
        btnMute = findViewById(R.id.btn_mute);
        btnDim = findViewById(R.id.btn_dim);
        btnMute.setOnClickListener(v -> toggleMute());
        btnDim.setOnClickListener(v -> toggleDim());
        slVolume.setOnTouchState(touching -> slidersBusy = touching);
        slBrightness.setOnTouchState(touching -> slidersBusy = touching);
        slVolume.setOnChange((p, fromUser) -> {
            if (fromUser) audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, p, 0);
        });
        slBrightness.setOnChange((p, fromUser) -> {
            if (fromUser) setBrightnessPercent(p);
        });
    }

    private static final String PREV_VOLUME = "prev_volume", PREV_BRIGHTNESS = "prev_brightness_pct";

    private int currentBrightness() {
        return android.provider.Settings.System.getInt(getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS, 128);
    }

    /** Mutes by dropping the media volume to zero, remembering the level; tapping again brings it back. */
    private void toggleMute() {
        int stream = android.media.AudioManager.STREAM_MUSIC;
        int now = audio.getStreamVolume(stream);
        android.content.SharedPreferences sp = android.preference.PreferenceManager.getDefaultSharedPreferences(this);
        if (now == 0) {
            int back = sp.getInt(PREV_VOLUME, 0);
            if (back <= 0) back = Math.max(1, audio.getStreamMaxVolume(stream) / 2);
            audio.setStreamVolume(stream, back, 0);
        } else {
            sp.edit().putInt(PREV_VOLUME, now).apply();
            audio.setStreamVolume(stream, 0, 0);
        }
        slidersBusy = false;
        syncSliders();
    }

    /** Goes to the darkest level, remembering where the slider was; tapping again brings it back. */
    private void toggleDim() {
        int now = brightnessPercent();
        android.content.SharedPreferences sp = android.preference.PreferenceManager.getDefaultSharedPreferences(this);
        if (now <= 0) {
            int back = sp.getInt(PREV_BRIGHTNESS, 0);
            setBrightnessPercent(back > 0 ? back : 60);
        } else {
            sp.edit().putInt(PREV_BRIGHTNESS, now).apply();
            setBrightnessPercent(0);
        }
        slidersBusy = false;
        syncSliders();
    }

    /** Teal icons while muted or dimmed, so it is clear why the sound or screen is off. */
    private void updateSliderButtons(boolean muted, boolean dimmed) {
        int accent = GaugeView.color(this, R.color.accent), dim = GaugeView.color(this, R.color.text_dim);
        btnMute.setImageResource(muted ? R.drawable.ic_volume_off : R.drawable.ic_volume);
        btnMute.setImageTintList(android.content.res.ColorStateList.valueOf(muted ? accent : dim));
        btnDim.setImageTintList(android.content.res.ColorStateList.valueOf(dimmed ? accent : dim));
    }

    /** Shows the current volume and brightness, unless a finger is on a slider. */
    private void syncSliders() {
        if (slidersBusy || slVolume == null) return;
        int vol = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        slVolume.setProgress(vol);
        int bp = brightnessPercent();
        slBrightness.setProgress(bp);
        updateSliderButtons(vol == 0, bp <= 0);
    }

    @SuppressWarnings("deprecation")
    private void setBacklight(int value) {
        boolean canWrite = android.os.Build.VERSION.SDK_INT < 23 || android.provider.Settings.System.canWrite(this);
        if (canWrite) {
            try {
                android.provider.Settings.System.putInt(getContentResolver(),
                        android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                        android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                android.provider.Settings.System.putInt(getContentResolver(),
                        android.provider.Settings.System.SCREEN_BRIGHTNESS, value);
                return;
            } catch (SecurityException ignored) { }
        }
        // Without permission to change the system setting, dim only this screen.
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = value / 255f;
        getWindow().setAttributes(lp);
    }

    private void applyKeepAwake() {
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        boolean plugged = battery != null && battery.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0;
        if (plugged) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter plug = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        plug.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(plugReceiver, plug);
        applyKeepAwake();
        startControls();
        ObdService.sync(this);
        SwitchOverlayService.sync(this);
        DimService.sync(this);
        TripService.sync(this);
        CastService.sync(this);
        ObdManager.get().addListener(this);
        startGps();
        connectMedia();
        if (prefs.mph()) horizon.setRange(100, 20); else horizon.setRange(160, 40);
        applyGaugeUnits();
        fuelStale = true; // the units may have changed in Settings
        showMileage();
        if (!controlsOpen()) refreshPage(pager.page());
        if (!ServiceUi.remindIfDue(this)) DocUi.remindIfDue(this);
        ui.post(aaPoll);
    }

    @Override
    protected void onStop() {
        ObdManager.get().removeListener(this);
        stopControls();
        try { unregisterReceiver(plugReceiver); } catch (IllegalArgumentException ignored) { }
        ui.removeCallbacks(aaPoll);
        stopGps();
        disconnectMedia();
        BatterySaver.arm(this); // on battery, going to sleep: start the saver's countdown
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(wifiReceiver);
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // As a home screen the only "back" is out of Controls, then to the first page.
        if (controlsOpen()) closeControls();
        else if (pager.page() != 0) pager.goTo(0);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars(this);
    }

    static void hideSystemBars(Activity a) {
        a.getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void requestRuntimePermissions() {
        if (Build.VERSION.SDK_INT < 23) return; // granted at install time
        String[] perms = Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
        requestPermissions(perms, 1);
    }

    // ---------------------------------------------------------------- OBD + GPS

    @Override
    public void onObdData(ObdData data) {
        lastObd = data;
        render();
    }

    @Override
    public void onObdState(ObdManager.State state, String message) {
        obdConnected = state == ObdManager.State.CONNECTED;
        obdState = state;
        obdMessage = message == null ? "" : message;
        checkDtcs();
        updateTripStats(true);
        showObdTile();
        showObdState(obdDot, obdStatus, state, message);
        render();
    }

    static void showObdState(ImageView dot, TextView label, ObdManager.State state, String message) {
        Context ctx = dot.getContext();
        int c;
        switch (state) {
            case CONNECTED: c = GaugeView.color(ctx, R.color.ok); break;
            case CONNECTING: c = 0xFFFFC857; break;
            default: c = GaugeView.color(ctx, R.color.text_dim);
        }
        dot.setColorFilter(c);
        label.setText(message);
    }

    /** New readings: only the pages that can be seen are redrawn. */
    private void render() {
        if (showing(DockView.HOME)) renderHome();
        if (showing(DockView.GAUGES) && speedo != null) renderGauges();
    }

    private boolean speedFromObd() { return obdConnected && !Double.isNaN(lastObd.speedKmh); }

    /** OBD speed is more accurate; GPS is used until the adapter is connected (or if it reports none). */
    private double speedShown() {
        double kmh = speedFromObd() ? lastObd.speedKmh : gpsSpeedKmh;
        return Double.isNaN(kmh) ? kmh : prefs.speed(kmh);
    }

    /** The unit, with where the speed comes from, so it is clear when the adapter's speed is missing. */
    private String unitLine() {
        String source = speedFromObd() ? "OBD" : Double.isNaN(gpsSpeedKmh) ? "" : "GPS";
        return source.isEmpty() ? prefs.speedUnit() : prefs.speedUnit() + " · " + source;
    }

    private void renderHome() {
        double speed = speedShown();
        setIfChanged(statSpeedLabel, unitLine());
        setIfChanged(statSpeed, fmt(speed, 0));
        horizon.setValue(speed);
        if (!obdConnected) return; // the cards show today's drive instead, see updateTripStats
        ObdData d = lastObd;
        setIfChanged(statRpm, fmt(d.rpm, 0));
        setIfChanged(statCoolant, Double.isNaN(d.coolantC) ? "--" : fmt(prefs.temp(d.coolantC), 0) + "°");
        setIfChanged(statVolt, fmt(d.voltage, 1));
    }

    private long serviceAt;

    /** The three small cards: engine readings with the adapter, else today's distance, time on the move and next service. */
    private void updateTripStats(boolean now) {
        int text = GaugeView.color(this, R.color.text);
        if (obdConnected) {
            setIfChanged(statLabels[0], "rpm");
            setIfChanged(statLabels[1], "coolant");
            setIfChanged(statLabels[2], "volts");
            statVolt.setTextColor(text);
            serviceAt = 0;
            return;
        }
        DriveLog.Day today = DriveLog.get(this).today(System.currentTimeMillis());
        long min = today == null ? 0 : Math.round(today.movingSec / 60);
        setIfChanged(statRpm, String.format(Locale.US, "%.1f %s", prefs.dist(today == null ? 0 : today.km), prefs.distUnit()));
        setIfChanged(statLabels[0], "today");
        setIfChanged(statCoolant, min < 60 ? min + " min" : String.format(Locale.US, "%d:%02d h", min / 60, min % 60));
        setIfChanged(statLabels[1], "driving");
        long t = android.os.SystemClock.elapsedRealtime();
        if (!now && serviceAt != 0 && t - serviceAt < 10_000) return; // reads the stored lists, so not at every tick
        serviceAt = t;
        showMileage(); // the range shrinks as the car drives
        String[] next = ServiceUi.next(this, prefs);
        setIfChanged(statVolt, next[0]);
        setIfChanged(statLabels[2], next[1]);
        statVolt.setTextColor(next.length > 2 ? ArcStyle.AMBER : text);
    }

    private void renderGauges() {
        speedo.setUnit(unitLine());
        speedo.setValue(speedShown());
        ObdData d = obdConnected ? lastObd : new ObdData();
        gRpm.setValue(d.rpm);
        gCoolant.setValue(Double.isNaN(d.coolantC) ? d.coolantC : prefs.temp(d.coolantC));
        gThrottle.setValue(d.throttlePct);
        gLoad.setValue(d.loadPct);
        gVolt.setValue(d.voltage);
    }

    // ---------------------------------------------------------------- fault codes

    /** Asks once per connection, so the button can say whether there is anything to look at. */
    private void checkDtcs() {
        if (!obdConnected) { dtcAsked = false; return; }
        if (dtcAsked) return;
        dtcAsked = true;
        ObdManager.get().readDtcs((codes, message) -> gotDtcs(codes));
    }

    private void gotDtcs(List<String> codes) {
        dtcCount = codes == null ? -1 : codes.size();
        showDtcCount();
    }

    /** Grey until there is a fault, red with the number of codes when there is one. */
    private void showDtcCount() {
        if (dtcIcon == null) return;
        dtcIcon.setImageTintList(ColorStateList.valueOf(GaugeView.color(this, dtcCount > 0 ? R.color.warn : R.color.text_dim)));
        setIfChanged(dtcLabel, dtcCount > 0 ? dtcCount + (dtcCount == 1 ? " fault code" : " fault codes")
                : dtcCount == 0 ? "No faults" : "Fault codes");
    }

    private void readCodes() {
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("Fault codes")
                .setMessage("Asking the engine computer…")
                .show();
        ObdManager.get().readDtcs((codes, message) -> {
            progress.dismiss();
            if (codes != null) gotDtcs(codes); // a failed read says nothing new about faults
            if (isFinishing()) return;
            if (codes == null) {
                new AlertDialog.Builder(this).setTitle("Couldn't read codes").setMessage(message)
                        .setPositiveButton("OK", null).show();
                return;
            }
            AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Fault codes");
            if (codes.isEmpty()) {
                b.setMessage("No stored fault codes.").setPositiveButton("OK", null);
            } else {
                StringBuilder sb = new StringBuilder();
                for (String code : codes) sb.append(code).append("   ").append(DtcInfo.describe(code)).append("\n\n");
                sb.append("These are the general meanings. A repair manual for your car model gives the exact cause.");
                b.setMessage(sb.toString())
                        .setPositiveButton("OK", null)
                        .setNegativeButton("Clear codes", (dlg, w) -> confirmClear());
            }
            b.show();
        });
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle("Clear fault codes?")
                .setMessage("This turns off the check-engine light and resets emissions readiness. "
                        + "Only do it with the engine off and ignition on, after the problem is fixed.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (dlg, w) -> ObdManager.get().clearDtcs(this::showClearResult))
                .show();
    }

    private void showClearResult(List<String> codes, String message) {
        if (codes != null) gotDtcs(codes); // cleared: an empty list
        if (isFinishing()) return;
        new AlertDialog.Builder(this).setTitle("Fault codes").setMessage(message)
                .setPositiveButton("OK", null).show();
    }

    static String fmt(double v, int decimals) {
        return Double.isNaN(v) ? "--" : String.format(Locale.US, "%." + decimals + "f", v);
    }

    private final LocationListener gpsListener = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            gpsSpeedKmh = l.hasSpeed() ? l.getSpeed() * 3.6 : Double.NaN;
            render();
        }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) { gpsSpeedKmh = Double.NaN; render(); }
    };

    private void startGps() {
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, gpsListener);
        } catch (SecurityException | IllegalArgumentException ignored) {
            // No permission or no GPS: the speed tile just shows "--" until OBD connects.
        }
    }

    private void stopGps() {
        ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(gpsListener);
    }

    // ---------------------------------------------------------------- media

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = this::pickController;

    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { renderMedia(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { renderMedia(); }
        @Override public void onSessionDestroyed() { connectMedia(); }
    };

    private void connectMedia() {
        ComponentName listener = new ComponentName(this, MediaListenerService.class);
        try {
            List<MediaController> list = sessions.getActiveSessions(listener);
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener);
            mediaAccess = true;
            pickController(list);
        } catch (SecurityException e) {
            mediaAccess = false;
            setController(null);
        }
    }

    private void disconnectMedia() {
        if (mediaAccess) sessions.removeOnActiveSessionsChangedListener(sessionsChanged);
        setController(null);
    }

    /**
     * Prefers whatever is playing, then a session that has a real track title. The idle
     * "Android Auto, Connected" placeholder from the embedded head unit only wins as a last resort.
     */
    private void pickController(List<MediaController> list) {
        MediaController pick = null;
        int best = -1;
        if (list != null) {
            for (MediaController mc : list) {
                PlaybackState s = mc.getPlaybackState();
                MediaMetadata md = mc.getMetadata();
                String title = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
                boolean placeholder = "Android Auto".equals(title);
                int score = 0;
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) score += 4;
                if (title != null && !title.isEmpty() && !placeholder) score += 2;
                if (s != null && s.getState() != PlaybackState.STATE_NONE) score += 1;
                if (score > best) { best = score; pick = mc; }
            }
        }
        setController(pick);
    }

    private void setController(MediaController mc) {
        if (controller != null) controller.unregisterCallback(mediaCallback);
        controller = mc;
        if (controller != null) controller.registerCallback(mediaCallback);
        renderMedia();
    }

    private boolean isPlaying() {
        PlaybackState s = controller == null ? null : controller.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    private void togglePlay() {
        if (controller == null) { openMusic(); return; }
        if (isPlaying()) controller.getTransportControls().pause();
        else controller.getTransportControls().play();
    }

    private void renderMedia() {
        MediaMetadata md = controller == null ? null : controller.getMetadata();
        // The embedded head unit's idle session reads "Android Auto / Connected"; that is not a track.
        if (md != null && "Android Auto".equals(md.getString(MediaMetadata.METADATA_KEY_TITLE))) md = null;
        if (!mediaAccess) {
            npTitle.setText("Show music here");
            npArtist.setText("Tap to allow access");
        } else if (md == null) {
            npTitle.setText("Nothing playing");
            npArtist.setText("");
        } else {
            npTitle.setText(nonNull(md.getString(MediaMetadata.METADATA_KEY_TITLE)));
            npArtist.setText(nonNull(md.getString(MediaMetadata.METADATA_KEY_ARTIST)));
        }
        Bitmap art = md == null ? null : md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null && md != null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art != null) {
            npArt.setImageTintList(null);
            npArt.setPadding(0, 0, 0, 0); // album art fills the square
            npArt.setImageBitmap(art);
        } else {
            int pad = Math.round(24 * getResources().getDisplayMetrics().density);
            npArt.setPadding(pad, pad, pad, pad); // a small note in the middle of the square
            npArt.setImageResource(R.drawable.ic_music);
            npArt.setImageTintList(ColorStateList.valueOf(GaugeView.color(this, R.color.text_dim)));
        }
        npPlay.setImageResource(isPlaying() ? R.drawable.ic_pause : R.drawable.cd_ic_play);
    }

    private static String nonNull(String s) { return s == null ? "" : s; }

    static void openMediaAccessSettings(Context ctx) {
        try {
            ctx.startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(ctx, "Open Settings > Sound & notification > Notification access", Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- launching apps

    private boolean launchPackage(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        startActivity(i);
        return true;
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeMode.wrap(base));
    }

    /** Sun by day, moon at night; teal when the theme was chosen by hand instead of following the clock. */
    private void updateThemeButton() {
        String mode = ThemeMode.mode(this);
        btnTheme.setIcon(appliedNight ? R.drawable.ic_moon : R.drawable.ic_sun);
        btnTheme.set(ThemeMode.AUTO.equals(mode) ? ControlTile.ON : ControlTile.ACTIVE,
                ThemeMode.AUTO.equals(mode) ? "Automatic" : ThemeMode.DAY.equals(mode) ? "Day" : "Night");
    }

    private void showThemeDialog() {
        final String[] values = {ThemeMode.AUTO, ThemeMode.DAY, ThemeMode.NIGHT};
        String[] labels = {"Automatic (night 7 pm to 6 am)", "Day", "Night"};
        String now = ThemeMode.mode(this);
        int checked = ThemeMode.DAY.equals(now) ? 1 : ThemeMode.NIGHT.equals(now) ? 2 : 0;
        new AlertDialog.Builder(this, ThemeMode.dialogTheme(this))
                .setTitle("Theme")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    ThemeMode.setMode(this, values[which]);
                    d.dismiss();
                    if (ThemeMode.night(this) != appliedNight) recreate(); else updateThemeButton();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    /** Today's and this month's top speed, and today's distance, from the drive recorder. */
    /** setText relays out the page even for identical text, so skip it when nothing changed. */
    private static void setIfChanged(TextView v, String text) {
        if (!text.contentEquals(v.getText())) v.setText(text);
    }

    private void updateDriveStats() {
        if (sTopDay == null) return;
        DriveLog log = DriveLog.get(this);
        java.util.Calendar now = java.util.Calendar.getInstance();
        DriveLog.Day today = log.today(now.getTimeInMillis());
        double topDay = today == null ? 0 : today.topKmh;
        double topMonth = log.monthTop(now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH));
        double kmDay = today == null ? 0 : today.km;
        setIfChanged(sTopDay, topDay > 0 ? String.format(java.util.Locale.getDefault(), "%.0f %s", prefs.speed(topDay), prefs.speedUnit()) : "--");
        setIfChanged(sTopMonth, topMonth > 0 ? String.format(java.util.Locale.getDefault(), "%.0f %s", prefs.speed(topMonth), prefs.speedUnit()) : "--");
        setIfChanged(sKmDay, String.format(java.util.Locale.getDefault(), "%.1f %s", prefs.dist(kmDay), prefs.distUnit()));
    }

    /** The Android Auto card: solid teal while a phone is connected, with the next turn while it navigates. */
    private void updateAaTile() {
        boolean on = com.andrerinas.openheadunit.host.HostBridge.isConnected(this);
        com.andrerinas.openheadunit.host.NextTurn t = on ? com.andrerinas.openheadunit.host.HostBridge.nextTurn() : null;
        boolean turn = TurnView.known(t);
        String title = "Android Auto", status = on ? "Connected, tap to open" : "No phone connected";
        if (turn) {
            String far = TurnView.distance(t.meters, prefs.mph());
            title = !far.isEmpty() ? far : !t.road.isEmpty() ? t.road : "Navigating";
            status = far.isEmpty() || t.road.isEmpty() ? "Tap for the map" : t.road;
            aaTurn.set(t);
        }
        boolean arrow = turn && t.kind != com.andrerinas.openheadunit.host.NextTurn.Kind.UNKNOWN;
        aaTurn.setVisibility(arrow ? View.VISIBLE : View.GONE);
        aaIcon.setVisibility(arrow ? View.GONE : View.VISIBLE);
        setIfChanged(aaTitle, title);
        setIfChanged(aaStatus, status);
        if (aaShown != null && aaShown == on) return;
        aaShown = on;
        int fg = GaugeView.color(this, on ? R.color.on_accent : R.color.text);
        int dim = GaugeView.color(this, on ? R.color.on_accent : R.color.text_dim);
        aaTile.setBackgroundResource(on ? R.drawable.tile_accent : R.drawable.tile_bg);
        aaIcon.setImageTintList(ColorStateList.valueOf(on ? fg : GaugeView.color(this, R.color.accent)));
        aaTurn.setColor(fg);
        aaTitle.setTextColor(fg);
        aaStatus.setTextColor(dim);
        aaArrow.setImageTintList(ColorStateList.valueOf(dim));
        phoneDot.setColorFilter(GaugeView.color(this, on ? R.color.ok : R.color.text_dim));
        phoneStatus.setText(on ? "Phone" : "No phone");
    }

    private void openAndroidAuto() {
        startActivity(new Intent(this, com.andrerinas.openheadunit.main.MainActivity.class));
    }

    private void openMusic() {
        // Prefer whichever app is currently playing.
        if (controller != null && launchPackage(controller.getPackageName())) return;
        try {
            startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        } catch (ActivityNotFoundException ignored) {}
        for (String pkg : MUSIC_APPS) if (launchPackage(pkg)) return;
        Toast.makeText(this, "No music app found", Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- wireless Android Auto

    /**
     * Open Headunit's Wi-Fi mode connects to the phone over its hotspot. When the tablet
     * joins the configured hotspot we open Open Headunit once for that connection.
     */
    private final BroadcastReceiver wifiReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            NetworkInfo info = intent.getParcelableExtra(WifiManager.EXTRA_NETWORK_INFO);
            if (info == null) return;
            if (!info.isConnected()) {
                launchedForHotspot = false;
                return;
            }
            if (launchedForHotspot || !prefs.aaAutoLaunch() || prefs.aaSsid().isEmpty()) return;
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            String ssid = wm.getConnectionInfo().getSSID();
            if (ssid == null) return;
            ssid = ssid.replace("\"", "");
            if (ssid.equalsIgnoreCase(prefs.aaSsid())) {
                launchedForHotspot = true;
                openAndroidAuto();
            }
        }
    };
}
