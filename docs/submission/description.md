# Devpost text description

Copy this into the Devpost "Project description" box. Every feature below exists in the repo today.

## Outage: your phone charger is a power-grid sensor

### The problem
In Lagos the power goes out many times a day. People shout "Up NEPA!" when it returns. Nobody can tell, in the moment, whether the cut is only at their home or across the whole area.

### What Outage does
When the grid fails, every phone that is charging nearby stops charging in the same second. Outage reads that signal. If enough phones in one area agree, Outage confirms a blackout. When they start charging again, it confirms the power is back. Nobody has to report anything.

### What is in the app (Android)
- **Power sensor.** A background sensor sees the charger unplug or lose power and queues an event (`android/outage/app/src/main/kotlin/app/outage/sensor/`).
- **Now, Map, History, Settings tabs** (`ui/Shell.kt`). Now answers "is my power on?". The Map shows Lagos as hexagons. History is your own power log.
- **Pick your spot.** Choose one of the 20 Lagos local governments and one of 376 wards, or type a NIPOST digital postcode. No GPS needed (`docs/adr/0056-lagos-lgas-wards-and-cells.md`).
- **Light Alarm.** A full-screen alarm that rings when power comes back (`.kiro/specs/alerts-and-light-alarm/`).
- **Follow an area and get a push** when its power goes or returns. Push uses Firebase Cloud Messaging. It is off in a build that has no Firebase config file, and the app says so (`docs/deploy.md` section 6).
- **Judge mode.** A simulated blackout with nothing to set up. Open it from the first screen or from Settings, About, "Try Judge mode".
- **Charger test, battery setup guide per phone maker, Delete my data, Pidgin language option** in Settings.

### What is on the web
- **Landing page** at `/`, **the app in your browser** at `/app/simulate` (a simulated Lagos blackout built by the real detection engine, always labelled "Simulated"), area pages at `/areas`, an `/install` page and `/privacy`.
- One Cloudflare Worker serves the site and the API. One Durable Object per area runs the detection engine (`web/wrangler.jsonc`, `web/api/`).

### How it decides there is a blackout
The detection engine (`core/detection/`) asks: how many phones in this area stopped charging within a short window, compared with how often that happens by luck? Three phones agreeing makes an area public. It is plain TypeScript with no I/O, so it is easy to test. It has 12 properties tested with fast-check (`docs/traceability.md`).

### Privacy
No exact location, no phone number, no name. The phone sends a hexagon id, a random anonymous install ID and event times, plus, after an unplug, whether Wi-Fi dropped and whether the phone moved (one word each). The home spot is picked with no location read; the opt-in "Where I charge" reads location once at plug-in and keeps only the hexagon (ADR 0063). "Delete my data" removes the phone's data on the phone and on the server (`.kiro/steering/privacy.md`).

### Built with Kiro
Specs, steering, hooks, custom agents, MCP, a Kiro Power, skills and property tests. Details with file paths: `docs/submission/how-kiro-was-used.md`.

### Honest limits
- The charging-sensor idea was measured on real Samsung phones with the probe app (`docs/probe/2026-11-15-samsung-a.md`, `docs/probe/2026-11-15-samsung-b.md`). Tecno and Infinix phones are not tested.
- The crowd data is thin. The simulated city and the replay are labelled as simulated everywhere.
- Android only for the sensor. The website is for everyone.
