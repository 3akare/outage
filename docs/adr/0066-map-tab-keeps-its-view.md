# ADR 0066: The phone's Map tab keeps its view across tab switches

Status: ACCEPTED (2026-11-28). Asked for by the human: "When you zoom in to your current location and then you switch to another place, when you come back, it reloads again... I want it to be at least keeping the state while it's switching through page." Built in commit 0acae95. Amends the app-map-insights spec (R1, R4).

## Context
Leaving the Map tab disposed the `MapView`, the loaded map and the camera. Coming back showed "Loading" over all of Lagos, then replayed the opening fly-down to the spot, so a person who had zoomed in lost their place on every tab switch. The picked hexagon, the search text and the list/map choice were also lost.

## Decision
1. **`MapSession` (in `ui/MapScreen.kt`)** keeps, for the life of the process, the last loaded map result, its clock and the camera (`SavedCamera`: latitude, longitude, zoom, bearing), saved each time the camera settles. Data only: no views or context are held.
2. **Reopen where the person left it.** The tab first shows the kept map at the kept camera, then refreshes in the background. A failed refresh does not replace a loaded map.
3. **The opening flight runs once per spot.** It runs on the first visit, or when the spot changes (`MapSession.playIntro`), not on every visit.
4. **The Shell keeps the tab's `rememberSaveable` state** with a `SaveableStateHolder` keyed "map": the picked hexagon, the search text and the list view survive a tab switch.
5. **Delete my data clears it.** The `map_cache` delete step also calls `MapSession.clear()`.

## Alternatives
- **Keep the `MapView` alive off screen.** Holds a GL surface and memory while another tab is open. Lost: heavier for the same result.
- **Persist the camera to disk.** A new stored-data file for little gain; a fresh start opening on all of Lagos and the spot is fine. Lost.

## Consequences
- Process death still starts the tab fresh (opening flight included). That is intended.
- The kept camera is a view position only, held in memory, never stored or sent; nothing new is stored on disk.
- Test: `app/src/test/kotlin/app/outage/ui/MapSessionTest.kt`.
