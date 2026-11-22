# Disclosure: pre-existing code and third-party material

## Pre-existing code
- This is a new project. The first commit is dated **2026-11-14** (`git log --reverse`, "docs(steering): add steering files, AGENTS.md and kiro-log"). That is inside the Kiroween 2026 build window (Oct 30 to Dec 4 2026).
- No code was copied from an earlier project of ours. The repo starts from steering and specs, then code.
- The idea comes from published research and earlier apps: GridWatch (2014) and DumsorWatch (Accra, 2018). We took the idea only. We copied no code. See `.kiro/steering/gridwatch-lessons.md`.
- `.agents/skills/hallmark/` is a third-party design skill that was added to the repo on 2026-11-16. It is a tool used during the build, not part of the app. Gap for the human: add its source and licence here if you know them.

## Data and licences
| Item | Used for | Licence or terms | Where in repo |
|---|---|---|---|
| GRID3 Nigeria Operational Wards v4.0 (on HDX) | Lagos LGA and ward boundaries | CC BY-SA 4.0, attribution shown in app and site (`docs/adr/0056-lagos-lgas-wards-and-cells.md`) | `tools/places/build_lagos.py`, `core/shared/fixtures/places/` |
| NIPOST digital postcode scheme | The `LA-NN` prefix picks the LGA. Decoded on the phone. The postcode is not stored or sent. We do not call the NIPOST API. | Public scheme, no data copied | `docs/adr/0056-lagos-lgas-wards-and-cells.md` item 4 |
| OpenFreeMap "Liberty" style and tiles | Street map | Free, no key. Map data from OpenStreetMap contributors (ODbL). Attribution shown in the app footer. | `web/public/js/map.js` |
| MapLibre GL JS 6.16.0 (web) and MapLibre Native 13.7.1 (Android) | Map drawing | MapLibre BSD licence, text in `web/public/vendor/maplibre-gl/LICENSE.txt` | `web/package.json`, `android/outage/app/build.gradle.kts` |
| Inter font | Web text | SIL Open Font License 1.1 | `web/public/fonts/LICENSE-inter.txt` |
| Lucide icons | App icons | ISC (stated in `tools/icon/build.mjs`). Gap: add the licence text to the repo if you want it shipped. | `tools/icon/lucide.mjs`, `core/shared/design/icons.json` |
| h3-js | Hexagon maths | Apache 2.0 (library licence, not copied into the repo) | `core/shared/package.json` |
| Firebase Cloud Messaging | Follow push | Google terms, free Spark plan | `web/api/alerts/fcm.ts` |
| Cloudflare Workers | Hosting | Free tier | `web/wrangler.jsonc` |

## Our own licence
MIT, in `LICENSE` at the repo root.

## AI use
The code, tests, specs and docs were written with Kiro agents. A human owner directed the work and made the product decisions. `docs/session-notes.md` records the decisions.

## Data about people
Real phone data is minimal and has no names, numbers or exact locations (`.kiro/steering/privacy.md`). The recorded outage in Judge mode is synthetic unless the screen says "Recorded by N real phones" (string `demo_source_recorded`).
