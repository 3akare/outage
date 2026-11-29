---
inclusion: always
---

# Privacy rules

- Never store or send exact location. Store only the H3 cell (res 8) and an optional postcode prefix.
- The home spot is picked by LGA and ward, with no location (ADR 0056).
- "Where I charge" (ADR 0063) is opt-in, behind a card, never a cold prompt. Exact location is read only when the phone starts charging (plug-in or power back), once, through the sensor's foreground service. It is turned into a Lagos res-8 cell on the phone and discarded: no coordinate is kept in memory past that lookup, stored, logged or uploaded. Never `ACCESS_BACKGROUND_LOCATION`. No fix, a fix outside Lagos land, a mock fix or a fix rougher than 1.5 km: the home spot is used.
- The accelerometer is used only for about 12 s right after an unplug, and reduced on the phone to `STILL` or `MOVED`. No samples are stored.
- Wi-Fi is reduced to `DROPPED`, `STAYED` or `NONE` around an unplug. Only connect/lose times are kept in memory for a minute; never a network name, BSSID or address.
- No microphone. No activity recognition, no body sensors.
- One anonymous install ID per install. No phone numbers, names, emails or advertising IDs.
- Never show a boundary or marker that reveals one sensor's location.
- Share cards carry no location.
- Delete-my-data must work: one call removes everything tied to an install ID on the server and on the phone (including the charging-cell side table and these choices).
- Blanket approval 2026-11-15: record stored-data changes in an ADR. Rules above stay; the product owner changed the location and motion rules on 2026-11-28 (ADR 0063).
