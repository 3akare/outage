# ADR 0060: A live city and Insights on the website

Status: ACCEPTED (2026-11-23, owner blanket permission).

## Context
The website showed a fixed made-up snapshot of Lagos. Nothing moved until a visitor picked a place and pressed simulate. The owner wants the site to look like 50,000 or more people are using Outage across Lagos: every block with a real state, colours changing on their own, and realistic Insights, with no click.

## Decision
- `web/public/js/city.js` simulates about 94,000 phones over all 4,968 blocks in the browser. It is a pure function of the clock and a fixed seed, so every visitor sees the same Lagos at the same minute and the Worker carries no extra traffic.
- Phones per block follow how crowded a local government is (Mushin, Surulere dense; Epe, Ibeju-Lekki thin, at least 6 per block).
- Blocks in the same local government and 3 km square share a feeder (462 feeders). A feeder drops as a whole. Each feeder has its own habit, outages cluster in the evening and early morning, and about one day in five a fault takes a share of a local government.
- Each block's phones notice 1 to 7 minutes apart. Outage's rules apply: 1 or 2 phones is Maybe, 3 or more is Out, then Back for 20 to 32 minutes, then On. Every block always has one of those four states, never "no data".
- The map repaints only blocks that changed, through MapLibre feature-state (`map.js`), every 4 seconds. No GeoJSON rebuild. The landing hero map runs the same city.
- Live counter on the map, the Now tab and the landing hero: phones watching, blocks out, phones without power. Now also lists "Happening now".
- The welcome dialog is removed. On a phone the page opens on the Map tab. Picking a place shows its live state. "Replay a blackout here" runs the recorded replay on those blocks only, then hands them back to the live city after 6 seconds.
- Insights tab (Now, Map, Insights, Settings) and a "Last 30 days" card on each area sheet. The city generates 30 days of history from the same outages, so the 7-day rule is met. Words follow the phone's History screen: Light Score (share of watched time with power, same rule as `Stats.scoreOf`), Day N of 7, Last 30 days, Longest outages, "Power most often goes off around ...". It shows hours of power per day, outages, longest, time between cuts, a 24-hour chart, recent outages with blocks affected, and rankings of local governments or wards. Times use Lagos time.

## Alternatives
- A web worker: not needed. A full pass over 4,968 blocks takes a few milliseconds.
- Server-side simulation: rejected, it would put the load on the Worker.
- Android: not ported in this change. A Kotlin port of `city.js` plus a map that repaints every few seconds is its own piece of work and could not be seen here (no emulator). Android demo mode still uses `lagos-states.json`. A later change should port `city.js` to Kotlin using the same seed and hash, and check it against test vectors from `web-city.test.ts`.

## Consequences
- `/js/city.js` and `/js/insights.js` join the service worker cache list and the visual check's allowed list.
- The old "last 30 days" numbers stay out. The new ones come from the live city and are labelled Simulated.
