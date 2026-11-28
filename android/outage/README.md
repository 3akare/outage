# Outage Android app

Native Kotlin app (ADR 0012). This folder holds the app shell (spec `app-shell`): Home, navigation, Settings with Delete my data, theme, icon and string pack. Feature specs plug their screens into it.

## Build and test

From the repository root, in the Kiro Web sandbox:

```
.kiro/scripts/android-sandbox.sh gradle android/outage --console=plain :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

On a normal machine (JDK 17, Android SDK 36): `cd android/outage && ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. CI runs the same in the `app` job of `.github/workflows/android.yml` and uploads `outage-app-debug`.

## Layout

| Package | Content |
|---|---|
| `app.outage.shell` | Pure Kotlin, no Android imports: `Route`, `Router`, `Routes`, `HomeReducer`, `StatusStyle`, `DeleteRegistry`. Plus the SharedPreferences stores and `ShellGraph`. |
| `app.outage.ui` | Compose screens, theme, `FeatureRegistry`, view models. No literal user text: all text is in `res/values/strings.xml`. |
| `app.outage.sensor` | The charging sensor (ADR 0032, ADR 0033): pure state machine and decision table, SQLite outbox, `SensorService` (foreground receiver, primary), `ChargingJobService` (backup), `BootReceiver`. Starts after first run and on app resume. |
| `app.outage.net` | Uploader, the real HTTP transport to `BuildConfig.API_BASE` (register, events, delete) and the sensor outbox adapter that adds the cell. |
| `app.outage.here` | "Where I charge" and the clues (ADR 0063): `HereRecorder` listens to the sensor like the Power Log, reads location once per charging session (opt-in), turns it into the res-8 cell with `CellLocator` and drops the coordinates, samples Wi-Fi and about 12 s of accelerometer after an unplug, and stamps each event in `outage_here.db`. The only package that touches location or the accelerometer. |
| `app.outage.places` | My places (ADR 0065): Home plus up to four more saved cells in `my_places`, their alert bells (`POST /v1/follow`) and their power states from the map source. |
| `app.outage.alarm`, `log` | Small state types and interfaces the shell reads. Features fill them. |

## How a feature plugs in

In `OutageApp.onCreate`, call `graph.features.register(key, titleRes, screen, deleteFn)`. Keys the shell knows: `onboarding`, `log`, `area`, `alarm`, and the Settings items (`followed_area` (shown as "Your places"), `alarm_settings`, `sensor`, `where_charge`, `extra_clues`, `battery`, `notifications`, `self_test`, `language`). Anything not registered shows "Coming soon". Register the server delete with `graph.deletes.registerServer(...)`. Replace `graph.sources` with a real `StatusSources` for Home.

## Deep links

A notification opens a screen with the intent extra `route`: `home`, `log`, `area`, `settings` or `feature:<key>`. Unknown values open Home.

## Dependencies

Only those in `.kiro/approved-dependencies.json`: Compose BOM (2026.06.01), Material 3, foundation, ui, activity-compose 1.12.4, lifecycle 2.10.0, JUnit 4. Newer lines need `compileSdk 37`, which `tech.md` does not allow yet.

## Tests

JUnit 4 on the JVM, names start with the property ID: `AS1` to `AS7`. `AS8` is a device check at the end of `docs/probe-checklist.md`.

## Sensor (sensor-android, station-mode)

The first-run button records consent, asks for notifications (API 33 and up) and starts the sensor. After that each app open makes sure it runs (a visible app may start the foreground service). The receiver in `SensorService` is the primary path; `ChargingJobService` is the backup. Settings has two sensor screens, both in `ui/SensorSetupScreens.kt`:

- **Power sensor**: one switch. Off stops the sensor and it stays off until switched on.
- **Battery setup**: shows whether Outage is exempt from battery optimisation, a button for the system prompt, and the maker's steps from `oem-guide.json`.

The same service runs on every phone (ADR 0032). Unplug at 100%, Doze, maker restrictions and reboot recovery are in the Station section of `docs/probe-checklist.md`. The event `source` field stays on the phone until the Worker schema carries it (ADR 0034).

## Permissions and privacy

Normal permissions only, except two runtime asks: notifications (API 33 and up, first run) and location, only from the opt-in "Where I charge" card in first run or Settings > This phone. Location is `ACCESS_FINE_LOCATION` plus `ACCESS_COARSE_LOCATION` (the person may grant approximate only) and `FOREGROUND_SERVICE_LOCATION`; never `ACCESS_BACKGROUND_LOCATION`. With it on, `SensorService` runs as `specialUse|location` so the one read at plug-in works in the background; on Android 14+ after a boot or sticky restart the location type is refused and events use the home spot until the app is opened. Picking the home spot or a place reads no location. "Extra clues" (Wi-Fi and movement) is on by default and needs no permission. `SensorControllerTest.R12_manifest_privacy_check` and `MaterialShellTest` enforce this. Rules: `.kiro/steering/privacy.md`.

## Map tab

The Map tab keeps its camera, its last map and its picked hex, search and list view while another tab is open (`MapSession` in `ui/MapScreen.kt`, ADR 0066). The fly-down from all of Lagos to the spot runs once per spot. Delete my data clears it.
