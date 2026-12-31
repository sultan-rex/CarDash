# CarDash

A car dashboard for an old Android tablet (built for the Lenovo Tab 3 TB3-710I, Android 5.1).
OBD-II gauges, a fuel log, and Android Auto built in as a single app.

CarDash has a **day theme** (light) and a **night theme** (dark). By default it follows the clock: night from 7 pm until
6 am, day the rest of the time, switching by itself even while the app is open. The **Theme** button on the
Controls panel shows which is chosen; tap it to pick **Automatic**, **Day** or **Night**.
The same choice is in Settings -> Look. (The Android Auto screen itself keeps its own day/night setting.)

A dock along the bottom opens **Home**, **Gauges**, **Fuel**, **Drives**, **HUD** and **Controls**. You can also swipe between the
first three:

1. **Home:** clock, a large speed card, the Android Auto card (solid teal while a phone is connected), now playing, and three small cards: engine readouts
   with the OBD-II adapter, otherwise today's distance, driving time and the next service. While Google Maps navigates, the
   Android Auto card shows the next turn.
2. **Gauges:** an analog speedometer and the RPM, coolant, throttle, load and battery gauges, the fault-code reader (each
   code with its meaning in plain words, and a clear button), and a strip with today's top speed, this month's top speed,
   today's distance, and **Service** reminders. The dock opens the **HUD** windshield mode and the **Drives** calendar (with an estimated fuel
   use and cost per day once the fuel log knows the mileage, and an *Export* button for spreadsheet CSV files).
3. **Fuel:** a fill-up log with mileage (km/L, or mpg), cost and range left.

**Controls** is a panel with the brightness and volume sliders, Wi-Fi, Bluetooth, Location, Android Auto auto-start, theme,
screen off, the car adapter's state, and Settings.

### Warnings, service, backup and battery

- **Warnings** (Settings → Warnings): a banner across the top of any screen, Android Auto included, with three beeps when the
  engine runs too hot (default above 110 °C), the car battery is low (under 11.8 V, engine off) or not charging (under 12.8 V,
  engine running), or when you go over a chosen speed. Each condition must last a few seconds, and a warning fires once
  until the reading recovers. Engine and battery warnings need the OBD-II adapter; the speed warning also works from GPS.
- **Service:** jobs such as an oil change repeat every so many km and/or months. *Mark as done* records the odometer, which
  also corrects the odometer estimate (last reading typed in plus distance recorded since). A banner shows once a day
  when a job is due.
- **Documents** (Settings → Documents): expiry dates for papers such as insurance, pollution certificate and licence. A banner
  shows once when 30 days are left, then daily from the last week on.
- **Range left:** tap *Range left* on the Fuel page to enter the tank size and how full it is now. The range is an estimate from
  the average mileage and the distance recorded since; a full fill-up resets it. A reminder shows once per tank (default at 50 km).
- **HUD:** a round speed dial, the time and date, today's distance and driving time, average mileage and (with the adapter)
  rpm, bright on black and flipped so they can be read reflected in the windshield. A compass appears once the car moves. While
  Google Maps navigates over Android Auto it shows the next turn, and the distance and time left when the phone sends them.
  Tap to change the flip (top to bottom, left to right, none); back or a long press leaves. It can open by itself at night on a route (Settings → Windshield, off by default).
- **Screen off by itself** (Settings): 1 minute after the last touch when Android Auto is not connected, 10 minutes when it
  is. A playing song, navigation, a moving car and the HUD keep the screen on. Needs the *Screen off* permission.
- **Backup** (Settings → Backup): one file with every CarDash and Android Auto setting, the fuel log, drives and service
  reminders, in the tablet's `CarDash` folder. *Restore from backup* reads it back and restarts the app.
- **Battery saver** (Settings → Battery saver, default 10 minutes): after the car is switched off (charging stops) and the
  tablet is asleep, Wi-Fi, Bluetooth, GPS recording and the OBD connection are switched off; they come back when charging
  starts. It waits while the screen is on.
- **Crash recovery:** a crash is written to a crash log (Settings → Problems, also `CarDash/crash.log`) and the app reopens
  by itself; if Android Auto was connected, it starts the connection again. After four crashes in ten minutes it stops
  restarting. Crashes in native (C++) code are not caught.

## Build and install

Requirements: JDK 21, Android SDK platform 36, build-tools 36.1.0, NDK 29.0.14206865 and CMake 3.22.1
(Android Studio offers to install the last two on first sync).

    ./gradlew assembleDebug
    adb install -r app/build/outputs/apk/debug/app-debug.apk

Set `sdk.dir` in `local.properties` if Android Studio has not already.

Release build: `./gradlew assembleRelease`. To sign it with your own key, put `cardash.signing=/path/to/keystore.properties`
in `local.properties`; that file holds `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Keep both out of git.
Without it the release build uses the debug key. A build signed with a different key cannot be installed over the old one:
Android asks for an uninstall first, which deletes the app's data (back it up first).

## Setup on the tablet

1. **Home screen:** Controls → Settings → *Set as home app* → choose CarDash, "Always".
2. **Now playing:** Settings → *Allow now-playing access* → tick CarDash.
   The two vertical sliders on the Controls panel set the screen brightness (left) and the media volume
   (right); drag up for more. Android will not set this tablet's backlight below 10, so the bottom 30% of the brightness
   slider is a software dimmer instead: a see-through black layer (up to 85%) over the whole screen while the backlight stays
   at its minimum. It is remembered across restarts and never turns the screen fully black.
   The buttons under the sliders: the speaker button mutes (tap again to bring the volume back), and the sun button drops
   the screen to the darkest dimmer level (tap again to bring the previous brightness back). They glow teal while active.
3. **Gauges:** swipe left on the home screen (or tap *Gauges*) for the analog speedometer and engine gauges.
   Buy a Bluetooth ELM327 OBD-II adapter, plug it into the car's OBD port
   (usually under the steering wheel), pair it in Android Bluetooth settings (PIN 1234 or 0000),
   then in CarDash settings turn on *Use OBD-II adapter* and pick it. Until the adapter connects, the RPM,
   coolant and battery readouts show `--` and speed comes from GPS.
4. **Drives:** the app records each day's distance, top speed and time moving in the background (also while Android Auto is on
   screen). Speed comes from the OBD-II adapter when it is connected, otherwise from GPS, so turn on **Location** (GPS) in the
   tablet's settings if you have no adapter. Tap **Drives** in the dock for a month calendar: each driven day shows its
   kilometres, and tapping a day shows distance, top speed, time moving and average speed, with totals for the month.
   Distances use the speed unit setting (km or miles). Turn recording off, or clear the history, in Settings -> Drives.
   **Trips** lists separate trips; one ends after five minutes standing still or when charging stops, and a summary is shown.
   **Chart** compares the last six months. **Find my car** shows the last parking spot as a QR code to scan with a phone
   before leaving the car; it needs a GPS signal when parking. Only the latest spot is kept, on the tablet, and it is left
   out of backups and exports.
5. **Fuel:** swipe to the third page and tap *Add fill-up* each time you refuel (odometer, fuel added, total cost,
   and whether you filled to full). Mileage is worked out full-to-full; with only partial fill-ups an estimate is shown until
   the tank has been filled to full twice. Long-press a fill-up to delete it. Units follow the speed unit setting (km, L, km/L, or mi, gal, mpg).
6. **Start Android Auto from Bluetooth:** **Auto-start** on the Controls panel chooses which phones start
   Android Auto when they connect over Bluetooth: *Off*, *Chosen phones*, or *Any phone*. *Any phone* only matches devices
   Android classes as a phone, so a speaker or headset does not start it. The same choices are in Settings → Android Auto.
   Pair a new phone first; for *Chosen phones*, tick it in Settings.
7. **Wi-Fi and Bluetooth:** their buttons on the Controls panel show their state (teal when connected,
   dim when off). Tap one to pick a saved network or a paired device, or to turn it on or off.
   The pin button is **Location (GPS)**: teal when on, dim when off. Tap it to switch GPS on or off (drive recording and the
   speed readout use it). Android only lets an app do this with a permission that cannot be granted in Settings, so give it
   once over adb after installing: `adb shell pm grant com.sulthan.cardash android.permission.WRITE_SECURE_SETTINGS`.
   Without it the button opens the system Location screen instead. The grant survives app updates but not an uninstall or
   a factory reset.
   **While a phone is connected** CarDash keeps the radio free for Android Auto, because Bluetooth and Wi-Fi share it: it does
   not search for the OBD-II adapter (an adapter that is already connected stays connected), it pauses the cast receiver, and it makes Android
   look for Wi-Fi networks every 5 minutes instead of every 10 seconds. That last part needs the same adb permission as the
   Location button. Everything goes back to normal shortly after the phone leaves.
8. **Switch button:** while a phone is connected, a quarter-circle tab sits in a corner of the screen above everything else.
   It shows a home icon on the Android Auto screen and a car icon elsewhere; tap it to fade between Android Auto and CarDash.
   Both stay running, so switching does not restart the session. Press and drag it to move it; it docks in the nearest corner.
   Turn it off in Settings → Android Auto → *Switch button*.
9. **Start with the car:** power the tablet from a USB port that switches on with the ignition. When charging starts, CarDash
   wakes the screen and opens (Settings → Startup → *Start with the car*; a simple swipe lock screen is dismissed, a PIN is not).
   Leave the tablet asleep rather than switched off: an app cannot power on a tablet that is fully off, and this tablet has no
   setting to boot when a charger is connected.
   Screen: it stays on while charging (CarDash keeps it lit only when plugged in, and Android's *Stay awake while charging*
   is on), and on battery it sleeps after the system screen timeout (1 minute here, Settings -> Display -> Sleep).

**If the tablet's power button is broken** (Lenovo TB3-710I): turn on **Settings → Gesture Features → Double Click Gesture**
to wake the screen with a double tap. The tablet forgets this at a restart, so CarDash turns it on again while the switch is on.

## Android Auto

Android Auto is built in; no separate app is needed
([Open Headunit](https://github.com/andreknieriem/open-headunit) provides the head unit). The **Android Auto** tile is
outlined in teal with a "Connected" line while a phone is connected. Tapping it opens the head unit, where you connect a
phone (USB or wireless), change its settings, or get back to the projection. The first time, it runs a short setup wizard.

### Wireless, started by Bluetooth

When a chosen (or any) phone connects over Bluetooth, the tablet starts Android Auto's wireless mode:

1. Bluetooth connects; the tablet recognises the phone from the auto-start list.
2. The tablet creates a private Wi-Fi Direct network and listens for the phone.
3. It wakes the phone over Bluetooth; the two swap the network's name and password over Bluetooth.
4. The phone joins that network, and video, audio and touch run over Wi-Fi.

So Bluetooth and Wi-Fi both need to be on, on the tablet and on the phone, and the phone needs wireless Android Auto
enabled. The tablet is on its own Wi-Fi Direct network for this, so it will not be on another Wi-Fi network at the same time.

### Over the phone's hotspot

The tablet only has 2.4 GHz Wi-Fi. If wireless mode does not work with a phone, Open Headunit's Wi-Fi mode also works over
the phone's hotspot:

1. On the phone, turn on the **mobile hotspot**, and set it to 2.4 GHz if it has the option.
2. On the phone, enable Android Auto developer mode (Android Auto settings → tap *Version* 10 times),
   then in the ⋮ menu choose **Start head unit server**.
3. Connect the tablet to the phone's hotspot, tap the **Android Auto** tile and pick the Wi-Fi connection mode.
4. In CarDash settings turn on *Auto-start wireless Android Auto* and enter the hotspot name.
   From then on, CarDash opens Android Auto automatically whenever the tablet joins that hotspot.

### USB

Plug the phone into the tablet with an OTG adapter. This needs no Bluetooth or Wi-Fi, and starts automatically when a
phone is plugged in.

### Music on the home screen

The *Now playing* card shows what is playing: your phone's track, artist and artwork while Android Auto is connected
(Open Headunit mirrors them into a media session on the tablet), or an app running on the tablet. Previous, play/pause
and next control whichever it is.

Over Bluetooth alone, a phone's music and track details cannot reach this tablet: its Bluetooth stack ships with the
receiving roles switched off. Android Auto is the way to get them.

## Project layout

- `app/` – the CarDash app (Java).
- `headunit/` – Open Headunit, converted to an Android library (Kotlin and native code).
- `contract/` – Open Headunit's shared intent contract library.

Notable pieces in `app/`: `MainActivity` (home, pages, Controls panel), `PagerView` (swipe pages), `DockView` (the dock), `ControlTile`, `SpeedoView` and
`GaugeView` (gauges), `FuelLog` and `FuelPage` (fuel), `ConnectControls` (Wi-Fi, Bluetooth and auto-start buttons),
`ThemeMode` (day and night), `SwitchOverlayService` and `SwitchButtonView` (the switch button), `TripService`, `DriveLog`, `DrivesActivity` 
`CalendarGridView` and `MonthChartView` (drive recording, calendar and chart), `TripLog` and `TripsUi` (trips and the parked car),
`FuelRange` (range left), `DocLog` and `DocUi` (documents), and `ObdManager` (ELM327 over Bluetooth).

Changes made to the upstream Open Headunit code:

- It builds as a library: no launcher icon, home-screen alias or navigation-app intent filters, native build limited to
  `armeabi-v7a` and `arm64-v8a`, and the upstream "github" flavor sources merged into `main`.
- The Android Auto screen runs in its own task (`taskAffinity` ending `.projection`), so it can be switched to and from
  CarDash without being destroyed.
- *Any phone* Bluetooth auto-start in `AutoStartReceiver` and `Settings`, and the `host/` helpers (`AutoStart`, `HostBridge`)
  that CarDash uses to choose phones, read the connection state and bring the projection forward.
- The phone's now-playing is mirrored into the media session by default.

CarDash's own `AppTheme`, `activity_main` and `ic_play` resources are prefixed `cd_`/`Cd` so they do not override Open
Headunit's.

## Licence

Open Headunit is licensed under the GNU Affero General Public License v3.0 (see `LICENSE` and
`COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt`), so this combined project is distributed under the same
licence. If you give the app to anyone else you must also give them the source. "Android Auto" is a
trademark of Google.
