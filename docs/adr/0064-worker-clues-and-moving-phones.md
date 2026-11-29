# ADR 0064: Worker side of phone clues, moving phones and several follows

Status: ACCEPTED (2026-11-28, product owner order). The phone side is ADR 0063. Parameter values below are new
detection thresholds approved with this order; changing any of them needs the human (steering `detection.md`).

## Context
The product owner ordered new phone signals:

- `UNPLUG` and `BATTERY_FULL` may carry `wifi: DROPPED | STAYED | NONE` and `motion: STILL | MOVED`.
- Every event type (`ARMED`, `UNPLUG`, `BATTERY_FULL`, `REPLUG`, `DISARMED`, `LABEL`, `REPORT`) may carry
  `cellSource: HERE | SPOT`. HERE is the phone's location this charging session, SPOT the user's chosen home spot.
- `cell` now means the cell where the phone was charging, so one install's events can change cell, and res-7 parent,
  from one event to the next (a phone that charges at home, then at work).
- The app lets a person save several places (Home, Work, Parents...) and follow each.

His words on the clues: "We do not use this to block a report. We just use it as a small clue: if the phone stayed
completely still, we trust that report a little bit more", and Wi-Fi `DROPPED` "gives us extra proof".

## Decision

### 1. Wire and ingest (event-ingest R1.1, R1.6)
- The strict validator accepts the three fields only with exact enum values. A value outside the enum (including
  `null`, another case, a number) is `BAD_FIELD` (permanent), the existing code for a known field with a bad shape.
  `wifi` or `motion` on any type other than `UNPLUG` and `BATTERY_FULL` is `UNKNOWN_FIELD`, as any other stray key.
- Old clients (fields absent) validate to exactly the same event as before.
- Fixtures: `event-unplug-clues.json`, `event-unplug-moved.json`, `event-battery-full-clues.json`,
  `event-armed-cellsource.json`, `event-label-cellsource.json`, `event-report-cellsource.json` (valid, round-trip) and
  `events-clue-rejects.json` (20 reject cases with their codes). The existing fixtures are unchanged, so the phone's
  JUnit contract test keeps passing.
- `toAreaEvent` forwards `wifi` and `motion` (only when sent) through `AreaEvent` -> `IngestedEvent` -> the area
  reducer's logged event -> `EngineEvent`. `cellSource` stops at the Worker edge, like `stopReason` and `plugType`: it
  is validated, counted nowhere, stored nowhere. The SQL detection rows do not get clue columns (they are the audit
  trail of what was accepted, not engine input).

### 2. The trust rule (detection-engine R18)
Each drop gets a multiplier from its clues:

```
trust(drop) = clamp( motion x wifi , floor, ceiling )
motion: STILL 1.25 | MOVED 0.8 | absent 1
wifi:   DROPPED 1.5 | STAYED 1.0 | NONE 1.0 | absent 1
floor 0.8, ceiling 1.5
```

So STILL 1.25, MOVED 0.8, DROPPED 1.5, STILL+DROPPED 1.875 -> 1.5 (capped), MOVED+DROPPED 1.2, STAYED/NONE 1.0.

The window keeps its integer `k` (distinct eligible installs that dropped) and adds `evidence` = the sum of the trust of
each counted install's drop (the earliest one in the window, the one that counts it in `k`). The p-value is
`P(X >= evidence | Poisson mu)`, computed as the regularized lower incomplete gamma `P(evidence, mu)`
(`tailReal` in `core/detection/src/tail.ts`). It equals the old Poisson upper tail at every integer and decreases
continuously in `evidence`. Everything else is unchanged:

- the level gates still use the integer `k`: `POSSIBLE` needs k >= 2, `CONFIRMED` needs k >= 3 and n >= 3. One
  phone can never reach a level, two can never confirm, whatever the clues;
- `n`, `lambda`, `mu`, weights and eligibility never read a clue. A `MOVED` drop of an eligible install stays eligible
  and counts in `k`; it only lowers that drop's share of `evidence`, never below 0.8;
- hints (R7) still use `maxK`, the integer.

Params live in `params.ts` as `trust: { still, moved, wifiDropped, wifiStayed, wifiNone, floor, ceiling }`. Validation
keeps the adjustment small and pointing the right way: `still` and `wifiDropped` in [1, 2], `moved`, `wifiStayed`,
`wifiNone` in [0.5, 1], `floor` in [0.5, 1], `ceiling` in [1, 2]. The detection audit's approved list includes them.

Clues absent means old behaviour exactly: an event without clues is stored as the same five-element tuple, the sum of
1s is exactly `k`, and the p-value then takes the old integer code path, so decisions, explanations and state are
bit-identical (tested). A clue is stored on an `UNPLUG` as one integer code (wifi + 4 x motion) appended to the tuple,
so old states load unchanged and `STATE_VERSION` stays 1. Clues on `BATTERY_FULL` are accepted and ignored by the
engine. The explanation gains `evidence` only when it differs from `k`, so R13.3 still holds: p and the level recompute
from the explanation alone.

Worked example (prior lambda 1/1800 per second, 5 armed, W = 90 s, mu = 0.25), three drops: plain p = 0.0022
(`POSSIBLE`); all three `STILL`, evidence 3.75, p = 0.00027 (`CONFIRMED`); all three `MOVED`, evidence 2.4,
`POSSIBLE` and only from the third drop.

### 3. The window stays 90 s
`windowMs` stays 90 000 ms, deliberately. A phone whose plug report is late (the receiver missed it and the JobScheduler
backup job reports it, with `schedulingDelayMs` of tens of seconds) has its drop time pulled back by the event-time
formula, but the report itself can still land up to about a minute after the others. A 30 s window would drop those
phones from the window that their neighbours opened, which lowers `k` exactly when the grid fails. The clues do not
replace the window: they adjust a drop's weight inside it.

### 4. Moving phones (area-cells R3, R5)
Verified, and fixed where it was not right:

- **Inside one parent** (already in place, now tested): the first newer event in another cell moves membership, and when
  the install was armed a synthetic `DISARMED` (reason MOVED, the new event's seq) closes the armed interval in the old
  cell. An `UNPLUG` at the work cell is counted in the work cell's window; the home window's `n` no longer counts the
  phone; the parent scope counts it once. `ARMED` in a new cell moves membership.
- **New: a `REPLUG` that moved the install** (unplugged at home, plugged in at work) is fed as `ARMED`, not `REPLUG`, to
  every scope that also holds the cell it left (the parent, a linked group). Plugging in at work is not evidence that
  home has power again. The work cell still sees a `REPLUG`.
- **New: across parents inside one request.** An upload can hold events from two parents (a backlog sent after
  charging at home then at work). The Worker (`movesInRequest`) finds the request's newest non-report event and, with
  each older parent's own events, sends that parent a removal `{installId, oldCell, timeMs, seq}`. The old actor applies
  it after the events: it forgets the membership (only if the install is still recorded in that cell and not newer)
  and, new, adds a synthetic `DISARMED` with that seq to close the armed interval in every old scope. The seq is safe:
  the event itself went to the other parent, so no old scope holds it.

### 5. Several follows (alerts-and-light-alarm R6)
Subscriptions were already keyed by `(installId, cell)` in the actor of the cell's parent, so several places work.
Added `MAX_FOLLOWS_PER_INSTALL = 5` (`core/shared/src/follow.ts`): the actor refuses a new cell beyond 5 for that
install (`POST /v1/follow` answers HTTP 409 `{"error":"follow_limit"}`); re-following a held cell (token refresh,
new quiet hours) always succeeds. Delete-my-data already takes `cells[]` (up to `MAX_DELETE_CELLS` = 100) and calls
every parent once, which clears subscriptions, queue and sent memory there; tested with six places in six parents.

### Privacy
No clue, `cellSource`, `evidence` or per-install value reaches a public view, `map.json`, a neighbour notice, a push or
a field record: those are built from whitelists (ADR 0007), and a test checks the reducer's outputs for the strings.

## Alternatives
- Change k itself (weighted k): rejected. A STILL+DROPPED pair would count as 3 phones and could confirm on two phones.
- Lower a MOVED drop's eligibility weight `u0 / (u0 + u)`: rejected. It could push an eligible phone under the cut, and
  the owner said a clue must never block a report.
- Bayesian likelihood ratios on posterior odds: rejected for now. There is no field data to set the ratios, and the
  engine's levels are p-value thresholds (ADR 0005); a multiplier on evidence fits them with one small function.
- A registry of each install's last parent, so a move across parents in different requests is also seen: rejected for
  now. It would put a location (res-7 parent) per install in a central object that today holds no personal data
  (ADR 0003 addendum). See Consequences.
- A global follow cap across shards: rejected; it needs a central count of follows per install. The per-shard cap plus
  the existing follow rate limit (60 per hour) bound storage per actor and per install.

## Consequences
- With clues, p-values (and so levels) can move by a bounded amount in either direction; the explanation records
  `evidence` whenever they did.
- `replay.json` records `params.trust` (DM2); its frames are unchanged.
- **Residual risk:** a move to another parent seen in a *later* request is still not reported to the old parent (the
  new actor never knew the install). Usually harmless: the phone's `UNPLUG` at home closes its armed interval there
  before it leaves, so `k` and `n` are not double counted. What remains: the old actor keeps the install as a member
  (recently armed for 24 h, and its `armed` flag until 7 days of silence), which can keep a cell publishable or allow
  `CONFIRMED` at cell precision with one phone fewer than shown; and if the session's cell changes mid-session across
  parents (SPOT then HERE) in separate uploads, the old engine keeps the install armed until `staleArmedMs`. A future
  fix: the phone sends its previous charging cell on the first event of a new session.
- The follow cap is per shard: an install could hold 5 follows in each of several parents. The phone keeps its own list
  at 5.
- `wifi`/`motion` on `ARMED`, `REPLUG`, `DISARMED`, `LABEL` or `REPORT` is a permanent reject. A phone build that sends
  them there would lose those events; the shared reject fixtures exist so the phone's contract test catches it.
