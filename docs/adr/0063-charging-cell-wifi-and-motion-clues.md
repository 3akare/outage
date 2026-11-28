# ADR 0063: Count the phone where it charges, plus Wi-Fi and movement clues

Status: ACCEPTED (2026-11-28). Ordered by the product owner, explicitly overriding the "no location / no motion sensor" privacy rules: "If you travel from Alapere to VI and plug in there, your phone helps track VI's light, not Alapere's." Partly supersedes ADR 0056 decision 5 (no location permission). This ADR covers the phone side and the wire fields; the Worker side is built in parallel against the same contract.

## Context
Every event was sent with the home spot, stamped at upload time from the current spot (`SensorOutbox`). A phone that charges at the office reported the office's power as home's, and moving the spot later re-labelled events still waiting in the Outbox. Two cheap signals can also raise trust in an unplug: routers without a UPS die with the grid (Wi-Fi drops at the same moment), and a phone unplugged by hand usually moves right after, while one on the table during a cut does not.

## Decision

### Wire contract (event-ingest, all optional, omitted when unknown)
- `UNPLUG` and `BATTERY_FULL` may carry `wifi: 'DROPPED' | 'STAYED' | 'NONE'` and `motion: 'STILL' | 'MOVED'`.
- Every event type may carry `cellSource: 'HERE' | 'SPOT'`. `HERE`: the cell came from a location fix taken this charging session. `SPOT`: the user's home spot.
- `cell` means the cell where the phone was charging when the event happened.

### Where I charge (A)
1. **Read once, at plug-in.** A charging session starts with an ARMED or REPLUG that follows anything but ARMED/REPLUG (heartbeats do not start one). Only then is location read: a last-known fix of at most 2 minutes, otherwise `LocationManager.getCurrentLocation` (API 30+) or `requestSingleUpdate` (26 to 29), fused provider first (API 31+), then network, then GPS, with a 20 s limit. Plug-in time is chosen over power-loss time because the phone is usually in hand and the app often in the foreground, and because the cell must be known before the UNPLUG is sent.
2. **To a cell on the phone.** Kotlin has no H3 library, so `CellLocator` does a point-in-hexagon test over the 4,968 Lagos land cells of the bundled `lagos-geo.json` with a 0.01 degree bucket index. Corners are rounded to 1e-5 degrees, so a point within 5 m of a hexagon edge in a rounding sliver gets that hexagon. The fix is rejected if it is a mock, has no accuracy, or is rougher than 1,500 m (an Android 12+ approximate fix often is). The coordinates are dropped at once; only the cell is kept, as the session cell.
3. **Fixed per event, at event time.** A new package `app.outage.here` listens to the sensor like the Power Log, so `sensor/` stays free of place. `HereRecorder` writes one row per event into `outage_here.db` (`stamp`: seq, cell, source, wifi, motion, waiting bits, hold deadline, boot, session). A session's events get the session cell (`HERE`), otherwise the home spot at event time (`SPOT`). A LABEL takes the cell of the UNPLUG it answers. `SensorOutbox` reads the stamp; an event with no stamp (recorded before this change) still takes the current spot, marked `SPOT`. This also fixes the old bug where changing the spot re-labelled events waiting for upload.
4. **Background access without background location.** `SensorService` declares `specialUse|location` and starts with `SPECIAL_USE | LOCATION` only when the person opted in and a location permission is granted. Android 14+ refuses the location type from the background (boot, sticky restart) with `SecurityException`; the service then runs as `specialUse` only and the session falls back to `SPOT`. Each start from the app (on every resume, through `sensorStarter`) calls `startForeground` again with the right types, which adds the location type back.
5. **Consent UX.** After the spot is picked in first run, one card: "Count my phone where I charge it", with three promises (read once at plug-in; turned into a block, exact location thrown away; never shared). "Allow" opens the system prompt for fine plus coarse; "Just use my home" skips it. Settings, This phone: "Where I charge" shows On / Approximate only / Off / Blocked in system settings, with a link to the app's system settings when blocked or approximate.

### Clues (B and C)
6. **Wi-Fi.** While the service runs, a `NetworkCallback` for `TRANSPORT_WIFI` keeps only connect/lose times for a minute, in memory. For a receiver UNPLUG at t: `DROPPED` if Wi-Fi was lost in [t-5 s, t+15 s] (decided as soon as seen), `NONE` if not on Wi-Fi at t (decided at once), `STAYED` if still on at t+15 s.
7. **Movement.** On a receiver UNPLUG, 12 s of `TYPE_ACCELEROMETER` at `SENSOR_DELAY_NORMAL` (no permission) after skipping the first second (the cable jolt). Gravity is removed as the median magnitude; `MOVED` if the peak deviation is at least 1.5 m/s2 or the RMS deviation at least 0.35 m/s2, else `STILL`. It stops early once clearly moved. Fewer than 10 readings or no accelerometer: no clue.
8. **Only timely events.** Clues are taken only for receiver events. A JOB-sourced UNPLUG or BATTERY_FULL arrives minutes late, so neither clue would mean anything; they go out without clues. (Today BATTERY_FULL is always JOB-sourced.)
9. **Settings.** "Extra clues (Wi-Fi and movement)", on by default. Off: nothing is sampled and nothing is sent, also for clues already collected.

### Settling hold
10. An event whose fix or clues are still coming is held from upload, and so are later events (the Outbox is seq-ordered), at most 15 s after the event. A Wi-Fi clue still open at the deadline is decided at read time, so `STAYED` is not lost to a race. The upload driver is nudged as each part settles and again at the deadline. After a reboot, or if the process died, a waiting event goes out with what it has.

### Data and deletion
11. New on the phone: `outage_here.db` (stamps pruned on ack, session state rows) and `here_prefs` (opt-in, prompt shown, clues). Delete-my-data clears both. `PrefsCredentials` now remembers every cell uploaded under (up to 50) so the server delete names them all.

## Alternatives
- **Read location at power loss.** That is the moment that matters, but the phone is usually not in hand, the cut may also take down the network provider, and the UNPLUG would wait for a fix. Lost: slower and less reliable.
- **Background location permission.** Would work after any restart, but it is a heavier ask, a separate settings trip on Android 11+, and against the spirit of "read once". Lost.
- **Play services fused location.** A new dependency (ADR 0012) and not on every phone. Lost.
- **Stamp at upload time (as before).** Wrong after travel or a spot change. Lost.
- **Hold the UNPLUG until the clues are certain.** Unbounded delay. Lost: alerts must stay within 15 s.

## Consequences
- The privacy rules change (`.kiro/steering/privacy.md`), the manifest now holds fine and coarse location and `FOREGROUND_SERVICE_LOCATION`, and the manifest and source tests enforce: no background location, location and accelerometer only in `here/`.
- After a sticky restart or reboot on Android 14+, sessions use the home spot until the app is opened. On Android 11 to 13 such a restart does not throw but the fix simply fails; same fallback.
- An approximate-only grant mostly falls back to the home spot; Settings says so.
- An unplug with Wi-Fi that stayed up and a phone left still now waits the full 15 s before upload.
