# BatteryTwin — Predictive Battery Intelligence

> Built for **SpectoV National Hackathon 2026 · Track: App Development · Challenge SNH-AD-03 (BatteryTwin)**

Phones tell you *"battery is low"*. BatteryTwin answers the question that matters:

> **"Can my phone finish what I'm about to do before I can charge it again — and if not, what's the cheapest way to make it?"**

BatteryTwin is an Android app that builds an on-device **digital twin** of your battery. It continuously mirrors the physical battery
(current, voltage, temperature, coulomb counter) and its context (screen, brightness, network, foreground app, camera, microphone, calls),
learns how much power *your* phone draws for each kind of activity and when *you* usually charge, and uses that model to simulate the future.

## What it does

| Expected output (from the problem statement) | How BatteryTwin does it |
|---|---|
| Energy consumption monitoring | Foreground service samples `BatteryManager` current/voltage/temperature/charge counter every 30–300 s plus screen, brightness, network, foreground app (UsageStats), camera-in-use (`CameraManager.AvailabilityCallback`), mic recording and call state. Power = V × I, with a self-calibrated sensor scale. |
| Workload prediction | A multi-signal classifier labels every sample with an activity (navigation, camera, video recording, streaming, gaming, calls, hotspot, standby…). Per-activity power is learned from telemetry and blended with a component-level reference model. |
| Battery forecasting | Monte-Carlo simulation (300–400 futures) gives the median and 80 % band of battery level minute by minute, and the time the battery runs out. |
| Future-task simulation | The user describes a plan ("Navigation + video recording for 90 min, starting in 1 h"), including activities that run **at the same time**, network, brightness and outside temperature. The twin returns the **probability of finishing every task above a reserve before the next charging opportunity**. |
| Charging opportunities | Plug-in events are learned as an hour-of-day / hour-of-week Poisson process; the twin predicts when the next charge is likely (or the user sets it). |
| Adaptive resource management | An optimizer picks the set of behaviour changes with the lowest user-experience cost that lifts the success probability above the user's target. "Auto" actions are applied by the app (screen brightness, screen timeout, priority-only notifications, pausing account sync) and **restored when the mission ends**; "guided" actions open the right system setting (battery saver, 60 Hz, dark theme, 4G, GPS mode, 720p…). |
| Comparison against conventional battery management | Every plan is simulated three ways: *no action*, *conventional* (Android-style battery saver kicking in at 20 %) and *BatteryTwin*. A backtest replays recorded history and compares the twin's 60-minute forecast error with the conventional rate-extrapolation estimate. Completed missions record predicted vs. actual end level. |

## Screens

- **Twin**: live battery ring, power draw, temperature, detected context, 24-hour forecast with uncertainty band, next likely charge, model state.
- **Plan**: build a workload (templates included), set conditions, charger time, confidence target and reserve. Simulate to get the verdict, a three-way comparison table and chart, and the recommended policy with the % battery each change saves.
- **Mission**: once started, the actual battery curve is drawn over the twin's forecast with live drift. If you fall more than 4 points behind, a notification fires and you can re-plan the remaining tasks from the current level. When you end the mission, all changed settings are restored.
- **Insights**: forecast accuracy backtest (twin vs. conventional), measured power per activity vs. the reference phone, battery used per app, charging-habit histogram, last-24-hour level.
- **Settings**: sampling interval, capacity override, permissions, CSV export of raw telemetry, erase data.

## How the twin works

```
 ┌──────────── Physical phone ─────────────┐        ┌──────────────── Digital twin (on-device) ───────────────┐
 │ BatteryManager  (I, V, T, charge ctr)   │        │  Calibration                                              │
 │ PowerManager / Settings (screen, bright)│ sample │   • sensor scale  = energy from level drop / ∫V·I dt      │
 │ ConnectivityManager (Wi-Fi / cellular)  │───────▶│   • per-activity power (blended with reference prior)     │
 │ UsageStats (foreground app + category)  │  Room  │   • background power, coefficient of variation           │
 │ CameraManager / AudioManager            │   DB   │  Charge predictor (hour-of-week Poisson process)          │
 └─────────────────────────────────────────┘        │  Monte-Carlo simulator (log-normal power, capacity noise) │
            ▲                                       │  Greedy policy optimizer (gain / UX cost)                 │
            │ apply / restore settings              │  Backtester (twin vs. rate extrapolation)                 │
            └────────────── PolicyExecutor ◀────────┴───────────────────────────────────────────────────────────┘
```

**Power model.** Each activity is split into hardware components (display, CPU, GPU, GPS, camera, media codec, cellular, Wi-Fi, audio,
standby) with reference draws for a typical phone. Brightness scales the display share, the network type scales the radio share, and heat
adds overhead. Concurrent activities share the hardware they have in common (the screen is counted once, processors partially add up).
Policies act on the specific components they affect, so dimming the screen saves a lot on Reading and almost nothing during a voice call.

**Calibration.** The twin replaces the reference values with what this phone actually draws:
`learned = (n·observed + k·prior)/(n + k)`, with `k = 20` samples. Activities the user hasn't done yet inherit the overall device factor.
Because OEMs disagree on current units and accuracy, the sensor is rescaled using long discharge windows where the energy implied by the level drop is known.

**Simulation.** Each run draws how much hungrier or leaner than average each activity will be this time (log-normal, spread = learned
coefficient of variation) and how much of the nominal capacity is really usable (cold reduces it), then integrates power minute by minute
until the charger. Success = never dropping below the reserve during any task.

**Optimizer.** Greedy search over the applicable actions, scoring `(Δ success probability + small Δ end level) / UX cost` with common
random numbers, until the user's confidence target is met.

## Privacy

There is no network permission, account or analytics. Every sample stays in the app's private database and can be exported or erased from Settings.

## Tech stack

- Kotlin 2.1, Jetpack Compose (Material 3), Navigation Compose
- Room (telemetry, charging sessions, missions), DataStore (settings)
- Android framework APIs: `BatteryManager`, `PowerManager`, `UsageStatsManager`, `CameraManager`, `AudioManager`, `ConnectivityManager`,
  `NotificationManager` (DND policy), `Settings.System`, `ContentResolver` sync, foreground service (`specialUse`)
- Pure-Kotlin engine (`engine/`) with JUnit tests: power model, calibration, Monte-Carlo simulator, optimizer, charge predictor, backtester
- No third-party SDKs and no backend. Everything runs on the device.

## Build & run

Requirements: Android Studio (Ladybug or newer) with JDK 17, Android SDK 35. Phone running Android 8.0+.

```bash
./gradlew :app:assembleDebug          # APK in app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest      # engine unit tests
```

On first launch, tap **Start the twin**, then allow *Notifications* and *Usage access* (Settings → Permissions). To let missions change
settings automatically, also allow *Modify system settings* and *Do Not Disturb access*. The twin starts forecasting right away from its
reference model and becomes phone-specific as telemetry accumulates. A few hours of normal use is enough for the backtest to appear.

## Project structure

```
app/src/main/java/com/ankit/batterytwin/
├── engine/      PowerModel, Calibration, Simulator, Optimizer, ChargePredictor, Backtester   (pure Kotlin, unit-tested)
├── monitor/     BatteryReader (sensors + context classifier), TwinMonitorService, BootReceiver
├── policy/      PolicyExecutor (apply / restore device settings)
├── data/        Room entities & DAOs, SettingsStore, TwinRepository, MissionManager
└── ui/          Compose screens (Twin, Plan, Mission, Insights, Settings, Onboarding), charts, ViewModel
```

## Limitations

- Android doesn't expose per-component power to apps, so component shares come from the reference model and only their total is calibrated.
- Some phones report coarse or no instantaneous current. The twin then relies more on level-drop calibration and the reference model.
- Guided actions (battery saver, refresh rate, network mode) can't be toggled by a normal app on stock Android, so the twin opens the setting instead.
