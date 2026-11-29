# ADR 0065: My places (Home plus up to four more)

Status: ACCEPTED (2026-11-28). The owner asked for it: "When a user downloads the app, they pick the neighborhood boxes they care about, like their house, their office, or their parents' place, so they can see if those areas have light."

## Context
The app knew one cell: the spot picked in first run (ADR 0056). People also care about other places: work, school, their parents' house. The server already keys follows by install ID and cell, and caps an install at five follows.

## Decision
1. **Home stays the source of truth.** The onboarding record keeps the Home cell. This phone's sensor counts only for Home. A person may save up to **four more places** (Home plus four is the server's cap of five follows).
2. **What is stored.** Each place is `{id, preset or custom name, cell, "Ward, LGA", alerts, synced}`, a small JSON array in the `my_places` SharedPreferences file. No coordinate exists anywhere. Labels are the chips Work, Parents, School and Shop (stored as keys, so they follow the app language) or the person's own words: control characters removed, spaces collapsed, 1 to 24 characters. Reading is forgiving: a bad entry is dropped, so a broken file never stops the app.
3. **Adding** reuses the Home picker (local government, ward, hexagon), then asks "What's this place?". A place may not repeat Home's hexagon or another place's. A one-tap chip on Now (Work, Parents) skips the naming step.
4. **Power on Now** comes from the same `AreaMapSource` the Map tab draws (the Worker's public map, or the labelled simulation in a demo build), with the same rule (`CellStates.effective`). It is loaded in Now's refresh loop, at most once every 55 seconds, and only when places exist. A cell the map does not carry, or one under the 3-phone floor, shows "No data yet / Under 3 phones here". Nothing is made up.
5. **Alerts.** Each place has a bell, on when added. It follows the cell with the existing `POST /v1/follow`, using Home's kinds and quiet hours. Turning it off or removing the place unfollows. A call that fails (offline, not registered yet) leaves the place unsynced, and Now's refresh retries it. A failed unfollow is queued. A place never unfollows the cell Home follows. Builds with no push or no server save places with the bell off and say why.
6. **Delete my data.** It clears `my_places`. The cells of followed places are kept aside in `my_places_delete` and added to the `POST /v1/delete` cell list, because the server keeps follows in the area actor of each cell's parent. The list is cleared once the server confirms the delete.
7. **First run is not changed.** Another change adds a card right after the Home pick in first run, so this feature asks "Add another place?" on Now instead: a card with Work, Parents and Other chips, shown until the person adds a place or closes it.

## Alternatives
1. **Ask the Worker's per-cell endpoint for each place** (as Home does). Rejected: up to four calls a minute, and demo builds would show nothing. The map source covers both modes with one call.
2. **Store labels as text only.** Rejected: "Work" would stay English for a Pidgin user.
3. **An extra step in first run.** Rejected for now: it would clash with the concurrent first-run card, and first run should stay short. Now offers the same one-tap step.
4. **Let the phone count for every place.** Rejected: the phone is only at one place; counting it elsewhere would make up data.

## Consequences
- A new stored-data file (`my_places`) with cells and names only, cleared by Delete my data (privacy.md).
- Now may fetch the public map once a minute while visible when places exist (the Map tab already does the same).
- The Map tab outlines each saved place with its name (MapLibre symbol layer, the style's "Noto Sans Bold" font) and lists matching places first in search.
- Settings "Your spot" becomes "Your places"; the feature key `followed_area` is kept so old links still open it.
