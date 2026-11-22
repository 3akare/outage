# ADR 0062: The phone map opens on the Lagos core

Status: ACCEPTED (2026-11-24, owner request: "zoomed on Lagos as default" on a phone).

## Context
Lagos State is about 1.7 degrees wide and 0.35 tall. Fitted to a 390 px wide phone it was a thin strip of blocks (about 8% of the map height) with Ogun State above it and sea below. The old rule in `web/visual/check.mjs` only asked that the whole state fill 80% of the width, so the strip passed.

## Decision
- `web/public/js/map.js` exports `CORE_BOUNDS` ([[3.18, 6.4], [3.62, 6.72]]: Ikeja, Mainland, Island, Lekki, Ikorodu, Ajegunle, Alimosho) and `NARROW_PX` (600).
- A map whose container is 600 px wide or less opens on `CORE_BOUNDS`, both at creation and in `showLagos`. Wider maps still fit all of Lagos.
- Nothing is locked: `minZoom` is still 7 and there are no `maxBounds`, so Badagry, Epe and Ibeju-Lekki are reached by panning or by searching an LGA.
- The same code serves `/app/simulate` (Map tab) and the landing hero, so both change together.
- `web/visual/check.mjs`: on a phone the core must fill at least 80% of the map width on the Map tab. On a wide screen the whole state must still do so.

## Result
At 390 px the core spans about 95% of the map width (zoom 9.2). Before, the whole state spanned 96% at zoom 7.3 but as a strip.

## Alternatives
- Lock the map to the core with `maxBounds`: rejected, Badagry, Epe and Ibeju-Lekki would be unreachable.
- Keep fitting the whole state and raise `minZoom`: rejected, the state is a thin strip on a phone whatever the zoom.
- A separate phone map: rejected, one code path serves the app and the landing hero.

## Consequences
- On a phone, the far west, east and north of the state start off screen and need a pan or an LGA search.
- Phone visual check thresholds changed, so a map that shows only a strip now fails.
- The landing hero changes with the app, since both share `map.js`.

## Also in this change
`/install` leaves out the "Version:" line when no version is configured, and shows the SHA-256 note only when a SHA-256 is shown.
