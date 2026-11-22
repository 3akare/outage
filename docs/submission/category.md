# Which Kiroween category?

Categories on the official Kiroween 2026 page (kiroween.devpost.com): Resurrection, Frankenstein, Skeleton Crew, Costume Contest.

## Recommendation: Frankenstein

Frankenstein means stitching together things that do not normally go together into one working whole. Outage joins parts that were never meant to meet. Each part below was checked in the code.

| Part | Where it is in the repo |
|---|---|
| Phone charger state used as a grid sensor | `android/outage/app/src/main/kotlin/app/outage/sensor/` |
| Crowd sensing: many phones must agree before a blackout is public | `core/detection/src/`, 3 phones to publish (`core/detection/README.md`) |
| H3 hexagons (resolution 8) as the map unit | `core/shared/src/h3.ts`, `h3-js` in `core/shared/package.json`, Kotlin side in `android/outage/app/src/main/kotlin/app/outage/places/Places.kt` |
| Lagos LGA and ward boundaries from GRID3 Nigeria "Operational Wards v4.0", hosted on the Humanitarian Data Exchange (HDX) | `tools/places/build_lagos.py`, `docs/adr/0056-lagos-lgas-wards-and-cells.md` |
| NIPOST digital postcode decoded on the phone to pick an LGA | `docs/adr/0056-lagos-lgas-wards-and-cells.md` item 4 |
| Cloudflare Workers and Durable Objects (one per area) | `web/wrangler.jsonc` (`AREA`, `REGISTRY`, `PUBLIC_INDEX`, `TELEMETRY`) |
| MapLibre (web 6.16.0, Android 13.7.1) over OpenFreeMap tiles | `web/package.json`, `android/outage/app/build.gradle.kts`, `web/public/js/map.js` |
| Firebase Cloud Messaging for follow pushes | `web/api/alerts/fcm.ts`, `android/outage/app/build.gradle.kts`, `docs/adr/0036-firebase-messaging-on-the-phone.md` |

Note on wording: the boundary data is from GRID3, published on HDX. It is not a United Nations dataset, so do not call it "UN HDX" in the submission.

## The other three

| Category | Fit | Why not first choice |
|---|---|---|
| Resurrection | Medium. The idea comes from GridWatch (2014) and DumsorWatch (Accra, 2018), phone apps that detected outages from charging and faded away. `.kiro/steering/gridwatch-lessons.md` has the facts. | We rebuilt the idea fresh and share no code with them. The story is true but it is prior art, not a revived project. It also invites the rule about pre-existing code, which does not apply here. Good as a secondary angle in the video. |
| Skeleton Crew | Weak. Skeleton Crew asks for a small, flexible base that can serve many uses. Outage is one product. | It is a single-purpose system. |
| Costume Contest | Weak. This category is about a polished app with a spooky UI. | Outage has a daylight design (`docs/design/daylight.md`) and no Halloween theme. |

## Risk and how to handle it

Judges may ask if the parts truly differ. They do: radio-free hardware signal, a statistics engine, civic boundary data, a postcode system, edge compute, and map rendering all meet in one flow (`README.md`, "How a blackout travels"). Say that in the first 30 seconds of the video.

If you prefer Resurrection, the honest version is: "We resurrected the GridWatch idea". Do not claim code reuse.

Gap for the human: confirm the exact category wording and any theme rules on the live Devpost page before you submit.
