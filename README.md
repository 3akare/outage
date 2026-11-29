# Outage

![The Outage mark](core/shared/design/icon.svg)

**Your phone charger is a power-grid sensor.** When the grid fails in Lagos, every phone charging in that area stops charging in the same second. Outage collects those events, confirms a blackout area by area when enough phones agree, and tells people when power goes and when it comes back. Nobody has to report anything.

Built for the Kiroween 2026 hackathon. Open source (MIT).

## The problem

In Lagos the power goes out many times a day. People shout "Up NEPA!" when it comes back. Today you find out by looking around or asking a neighbour. There is no live, street-level answer to "is the power out only at my place, or in my whole area?". Outage gives that answer, and it needs no new hardware and no typing from anyone. A phone on a charger already knows when the power stops.

**Who it is for:** people in Lagos who want to know if a cut is just their home or the whole area, and who want a loud alarm the moment power returns.

## What the Android app does, and what it reads

- **Home spot.** You pick your local government, ward and block (an H3 hexagon of about 0.74 km2). Picking reads no location ([ADR 0056](docs/adr/0056-lagos-lgas-wards-and-cells.md)).
- **My places.** Home plus up to four more (Work, Parents, School, Shop or your own name), each with its power state and an alert bell on Now, in Settings and on the map ([ADR 0065](docs/adr/0065-my-places.md)).
- **Where I charge (opt-in).** If you turn it on, the phone reads its location once when it starts charging, turns it into the block on the phone and throws the coordinates away. Off, or with no good fix, it counts for your home spot. It asks for fine and coarse location only, never background location ([ADR 0063](docs/adr/0063-charging-cell-wifi-and-motion-clues.md)).
- **Extra clues (on by default, can be turned off).** Right after an unplug the phone may send whether Wi-Fi dropped and whether the phone stayed still (about 12 s of accelerometer, no permission). The server uses them only to weigh the evidence a little; they never change how many phones must agree ([ADR 0064](docs/adr/0064-worker-clues-and-moving-phones.md)).
- **No** microphone, names, phone numbers or emails. One anonymous install ID. Delete my data in Settings removes everything on the phone and the server. The rules: [.kiro/steering/privacy.md](.kiro/steering/privacy.md).

## Try it (no login, no setup)

| What | Link |
|---|---|
| Live site | https://outage-api.bakaredavid007.workers.dev |
| The app in your browser (works on any phone or laptop) | https://outage-api.bakaredavid007.workers.dev/app/simulate |
| Android app (APK, v1.1.0) | https://github.com/3akare/outage/releases/download/v1.1.0/outage-1.1.0.apk ([all releases](https://github.com/3akare/outage/releases/latest)) |
| Step by step for judges | [docs/submission/judge-testing.md](docs/submission/judge-testing.md) |

The browser app runs a simulated Lagos blackout built by the real detection engine. It always says "Simulated". To watch it, open `/app/simulate`, then tap **Replay a blackout here** on the Now tab. You can also open **Settings** and tap **Replay a blackout**.

### Judge mode (Android app)

Judge mode shows how Outage decides there is a blackout, with simulated data and nothing to set up. It needs no account, no permission and no network. There are two ways in:

1. On the first screen after install ("Your charger is a power sensor", with **Choose my area** and **Not now**), tap **Try Judge mode**.
2. Any time later: open the **Settings** tab, find the **About** group, and tap **Try Judge mode**.

Inside Judge mode you get three pages: **Watch a recorded outage**, **Unplug my phone** and **How it works**. On "Unplug my phone", unplug your charger and watch your own phone join the simulated neighbours. No charger or emulator? Tap **Simulate unplug**. Everything in Judge mode is labelled **Simulated**. Tap **Leave Judge mode** to go back.

(Code: `android/outage/app/src/main/kotlin/app/outage/ui/CommonScreens.kt`, `SettingsScreen.kt`, `DemoScreens.kt`. Decision: [docs/adr/0046-judge-mode-in-the-app.md](docs/adr/0046-judge-mode-in-the-app.md).)

## Screenshots

These are existing files in the repo, checked in by the visual test (`web/visual/run.sh`).

| Android app, Now | Android app, History | Web app, blackout confirmed |
|---|---|---|
| ![Android Now](docs/visual/android-now.png) | ![Android History](docs/visual/android-history.png) | ![Web confirmed](docs/visual/simulate-confirmed.png) |

More: [docs/visual/](docs/visual/).

## How we used Kiro

Read [docs/submission/how-kiro-was-used.md](docs/submission/how-kiro-was-used.md). It covers specs, steering, hooks, custom agents, MCP, property-based testing, skills and the Kiro Power, with file paths. The build log is [docs/kiro-log.md](docs/kiro-log.md). All Kiro files are in [.kiro/](.kiro/).

The rest of this file is for developers.

## Where everything is

```
android/
  outage/     The app people install. Kotlin and Jetpack Compose.
  probe/      Throwaway test app that measured how real phones report charging. Kept for the record.
web/          One Cloudflare Worker. The phone and the browser both talk to it.
  api/        The API and the Durable Objects (ingest, areas, alerts, telemetry)
  landing/    Landing page at /
  ui/app/       The stylesheet every page shares
  public/js/    The street map (MapLibre over OpenFreeMap), history maths, the app in the browser
  ui/simulate/  The Android app in your browser at /app/simulate, on a simulated city
  areas/      Public area pages (/areas, /area/<slug>) and the Lagos boundary data they draw
  site/       Helpers every page shares
core/
  detection/  The engine that decides "this is a blackout". Pure TypeScript, no I/O.
  shared/     The wire format between phone and server, test fixtures, design tokens
tools/        sim (builds the replay), field (daily field report), tokens (design tokens), icon (the mark and the Lucide icons)
powers/       A Kiro Power that packages the reusable skills
docs/         Decisions (adr/), build log, status, traceability
.kiro/        Kiro steering, specs, hooks, skills and agents
```

Each folder has its own `README.md` with the detail: `android/outage/README.md`, `android/probe/README.md`, `web/README.md`, `core/detection/README.md`.

## How a blackout travels

1. **Phone** (`android/outage`). The sensor sees the charger stop, queues an event and posts it to `POST /v1/events`.
2. **Ingest** (`web/api/ingest`). Checks the install token, validates the event against `core/shared`, works out the event time and sends it to its area.
3. **Area** (`web/api/area`). One Durable Object per area runs the engine in `core/detection` and decides outages, restores and pushes.
4. **Public index** (`web/api/public-index`). An area is published only when 3 or more phones agree.
5. **Screens**. The website (`web/ui`, `web/areas`) and the phone map read the same `/api/map.json` (`web/api/map`).

## Where to change X

| To change | Edit |
|---|---|
| A screen in the Android app | `android/outage/app/src/main/kotlin/app/outage/ui/` |
| Words in the Android app | `android/outage/app/src/main/res/values/strings.xml` (Pidgin in `values-pcm/`) |
| The landing page | `web/landing/landing.ts` |
| The app in the browser | `web/ui/simulate/simulate.ts`; its blackout comes from `tools/sim` |
| Website styles | `web/ui/app/design.ts` |
| The map | `web/public/js/map.js` (MapLibre GL JS) and `android/outage/app/src/main/kotlin/app/outage/ui/OutageMap.kt` (MapLibre Native), OpenFreeMap street map with a see-through hex layer |
| Which URL goes where | `web/routes.ts` |
| An API the phone calls | `web/api/ingest/handlers.ts` |
| The wire format | `core/shared/src/ingest.ts`, then `android/outage/app/src/main/kotlin/app/outage/net/Wire.kt` |
| A detection threshold | `core/detection/src/params.ts` (needs an ADR first) |
| Colours, type, shapes | `core/shared/design/tokens.json`, then `node tools/tokens/build.mjs` (the system: `docs/design/daylight.md`) |
| The app icon, the mark, icons | `tools/icon/build.mjs`; icons come from Lucide via `tools/icon/lucide.mjs` into `core/shared/design/icons.json`, then `node tools/icon/build.mjs` |
| The list of Lagos areas | `core/shared/fixtures/places/lagos-places.json` (the web catalog is built from it) |

## Commands

| What | Command (repo root) |
|---|---|
| Install | `npm ci` |
| All Node and TypeScript tests | `npm test` |
| Lint and typecheck | `npm run lint`, `npm run typecheck` |
| Worker locally | `cd web && npx wrangler dev` |
| Android app | `cd android/outage && ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` |
| Probe app | `cd android/probe && ./gradlew :app:assembleDebug :app:testDebugUnitTest` |

Deploying the Worker: `docs/deploy.md`.
