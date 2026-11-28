// ADR 0064: phones whose charging cell changes between events (home, then work), and the phone clues on their way
// from the Worker edge to the engine. Area-cells R3, R5 (property A10), detection-engine R18, ADR 0007 privacy.
import { DEFAULT_PARAMS } from '@outage/detection';
import { type EventsResponse, res7Parent } from '@outage/shared';
import { cellToChildren, latLngToCell } from 'h3-js';
import fc from 'fast-check';
import { describe, expect, it } from 'vitest';
import type { AreaEvent } from '../api/area/core.ts';
import { recentlyArmedCount } from '../api/area/members.ts';
import { type AreaConfig, type AreaState, emptyAreaState, MOVED_AWAY, reduce } from '../api/area/reducer.ts';
import { cellKey, parentKey } from '../api/area/scope.ts';
import { handleRequest, movesInRequest } from '../api/ingest/handlers.ts';
import type { IngestedItem } from '../api/ingest/ports.ts';
import { ID, makeWorld, NOW, post, tokenFor, wire, CELL } from './helpers.ts';
import { NUM_RUNS } from './runs.ts';

const CELLS = ['c1', 'c2', 'c3', 'c4', 'c5', 'c6', 'c7'];
const cfg: AreaConfig = {
  params: DEFAULT_PARAMS,
  stateFlushMs: 60_000,
  deferStateOnly: false,
  neighborsOf: () => [],
  childrenOf: () => CELLS,
  parentOf: (c) => (CELLS.includes(c) ? 'p1' : 'p2'),
};
const T0 = 1_700_000_000_000;
const MIN = 60_000;
const HOUR = 60 * MIN;

type Extra = { wifi?: 'DROPPED' | 'STAYED' | 'NONE'; motion?: 'STILL' | 'MOVED' };
const item = (installId: string, seq: number, type: 'ARMED' | 'UNPLUG' | 'REPLUG' | 'DISARMED' | 'BATTERY_FULL', cell: string, t: number, extra: Extra = {}): IngestedItem => ({
  installId,
  seq,
  type,
  cell,
  eventTimeMs: t,
  confidence: 'HIGH',
  schedulingDelayMs: null,
  ...extra,
});
const feed = (s: AreaState, items: IngestedItem[], nowMs: number) => reduce(s, { type: 'EVENTS', nowMs, items }, cfg);
const engineEvents = (s: AreaState, key: string, id: string) => s.engines[key]?.state.installs[id]?.events ?? [];
const lastDecision = (s: AreaState, key: string) => s.engines[key]?.state.decisions.at(-1);

/** Home cell c1 with four phones, work cell c2 with two, and `m`, who charged at home and then at work. */
function commute(): AreaState {
  let s = emptyAreaState('p1');
  const home = ['a0', 'a1', 'a2', 'a3'];
  s = feed(s, home.map((id, i) => item(id, 1, 'ARMED', 'c1', T0 - 10 * MIN + i * 1000)), T0 - 9 * MIN).state;
  s = feed(s, ['o0', 'o1'].map((id, i) => item(id, 1, 'ARMED', 'c2', T0 - 10 * MIN + i * 1000)), T0 - 9 * MIN).state;
  s = feed(s, [item('m', 1, 'ARMED', 'c1', T0 - 3 * HOUR)], T0 - 3 * HOUR).state;
  s = feed(s, [item('m', 2, 'UNPLUG', 'c1', T0 - 2 * HOUR - 5 * MIN)], T0 - 2 * HOUR).state; // leaves home
  s = feed(s, [item('m', 3, 'ARMED', 'c2', T0 - 2 * HOUR)], T0 - 2 * HOUR).state; // plugs in at work
  return s;
}

describe('ADR 0064 moving phones inside one parent', () => {
  it('A10_move_closes_old_cell: an UNPLUG at the work cell counts in the work window, and the phone is counted once', () => {
    let s = commute();
    expect(s.members.m.cell).toBe('c2');
    const r = feed(
      s,
      [
        item('a0', 2, 'UNPLUG', 'c1', T0),
        item('a1', 2, 'UNPLUG', 'c1', T0 + 200),
        item('m', 4, 'UNPLUG', 'c2', T0 + 400, { motion: 'STILL' }),
        item('o0', 2, 'UNPLUG', 'c2', T0 + 600),
        item('o1', 2, 'UNPLUG', 'c2', T0 + 800),
      ],
      T0 + MIN,
    );
    s = r.state;
    const work = lastDecision(s, cellKey('c2'))?.explanation;
    expect(work?.k).toBe(3); // m, o0, o1: the work cell's window has m's drop
    expect(work?.n).toBe(3); // m is armed at work
    expect(work?.evidence).toBe(3.25); // m's STILL clue reached the work cell's engine
    const home = lastDecision(s, cellKey('c1'))?.explanation;
    expect(home?.k).toBe(2);
    expect(home?.n).toBe(4); // m left home: not 5
    const parent = s.engines[parentKey('p1')].state.decisions;
    expect(parent.length).toBeGreaterThan(0);
    for (const d of parent) {
      expect(d.explanation.n).toBe(7); // 4 + 2 + m once
      expect(d.explanation.k).toBeLessThanOrEqual(5);
    }
    expect(engineEvents(s, cellKey('c1'), 'm').some((e) => e[0] === 4)).toBe(false); // the work unplug never reached home
    const members = new Map(Object.entries(s.members));
    expect(recentlyArmedCount(members, 'c1', T0 + MIN)).toBe(4);
    expect(recentlyArmedCount(members, 'c2', T0 + MIN)).toBe(3);
  });

  it('A10_move_closes_old_cell: ARMED in a new cell moves membership and closes the old interval with a MOVED disarm', () => {
    let s = emptyAreaState('p1');
    s = feed(s, [item('m', 1, 'ARMED', 'c1', T0)], T0).state;
    const r = feed(s, [item('m', 2, 'ARMED', 'c3', T0 + HOUR)], T0 + HOUR);
    s = r.state;
    expect(Object.keys(s.members)).toEqual(['m']);
    expect(s.members.m.cell).toBe('c3');
    const disarm = s.log.find((e) => e.type === 'DISARMED' && e.installId === 'm');
    expect(disarm).toMatchObject({ cell: 'c1', eventTimeMs: T0 + HOUR, movedTo: 'c3', seq: 2 });
    expect(engineEvents(s, cellKey('c1'), 'm').map((e) => e[1])).toEqual([0, 1]); // ARMED then DISARMED
    expect(engineEvents(s, cellKey('c3'), 'm').map((e) => e[1])).toEqual([0]);
    // The parent pools both cells: the synthetic disarm of a move inside it never reaches it, so m stays armed there.
    expect(engineEvents(s, parentKey('p1'), 'm').map((e) => e[1])).toEqual([0, 0]);
    expect(r.out.removals).toEqual([]);
  });

  it('A10_move_closes_old_cell: an UNPLUG at a new cell with no ARMED there (cell source changed mid-session) closes home and counts at work', () => {
    let s = emptyAreaState('p1');
    s = feed(s, [item('m', 1, 'ARMED', 'c1', T0 - HOUR)], T0 - HOUR).state;
    s = feed(s, [item('m', 2, 'UNPLUG', 'c2', T0)], T0).state;
    expect(s.members.m.cell).toBe('c2');
    expect(engineEvents(s, cellKey('c1'), 'm').map((e) => [e[1], e[2]])).toEqual([
      [0, T0 - HOUR],
      [1, T0],
    ]);
    expect(engineEvents(s, cellKey('c2'), 'm').map((e) => e[1])).toEqual([2]);
  });

  it('ADR 0064: a REPLUG at work after an UNPLUG at home is not restore evidence where home is in scope', () => {
    let s = commute();
    // Home outage: a0..a3 and m (back home in the evening) drop; then m plugs in at work while home is still dark.
    s = feed(s, [item('m', 4, 'ARMED', 'c1', T0 - HOUR)], T0 - HOUR).state;
    s = feed(s, ['a0', 'a1', 'a2', 'a3', 'm'].map((id, i) => item(id, id === 'm' ? 5 : 2, 'UNPLUG', 'c1', T0 + i * 300)), T0 + MIN).state;
    s = feed(s, [item('m', 6, 'REPLUG', 'c2', T0 + 20 * MIN)], T0 + 20 * MIN).state;
    expect(s.log.find((e) => e.seq === 6 && e.type === 'REPLUG')?.movedFrom).toBe('c1');
    const typeOf = (key: string) => engineEvents(s, key, 'm').find((e) => e[0] === 6)?.[1];
    expect(typeOf(parentKey('p1'))).toBe(0); // ARMED in the parent, which holds home
    expect(typeOf(cellKey('c2'))).toBe(4); // a REPLUG at work, where m never dropped
    expect(typeOf(cellKey('c1'))).toBe(1); // home only sees the synthetic MOVED disarm
    expect(lastDecision(s, parentKey('p1'))?.status).toBe('OPEN');
  });

  it('A10 property: whatever the order of cells, an install is a member of exactly one cell and armed in at most one cell engine at a time', () => {
    const stepArb = fc.array(
      fc.record({ cell: fc.constantFrom('c1', 'c2', 'c3'), type: fc.constantFrom('ARMED', 'UNPLUG', 'REPLUG', 'BATTERY_FULL' as const), gapMin: fc.integer({ min: 1, max: 120 }) }),
      { minLength: 1, maxLength: 12 },
    );
    fc.assert(
      fc.property(stepArb, (steps) => {
        let s = emptyAreaState('p1');
        let t = T0;
        steps.forEach((st, i) => {
          t += st.gapMin * MIN;
          s = feed(s, [item('m', i + 1, st.type, st.cell, t)], t).state;
        });
        expect(Object.keys(s.members)).toEqual(['m']);
        // Replay each cell engine's stored events for m: at the end at most one cell may still be open (armed).
        let open = 0;
        for (const c of ['c1', 'c2', 'c3']) {
          let armed = false;
          for (const e of engineEvents(s, cellKey(c), 'm')) armed = e[1] === 0 || e[1] === 4 ? true : e[1] === 1 || e[1] === 2 ? false : armed;
          if (armed) open++;
        }
        expect(open).toBeLessThanOrEqual(1);
      }),
      { numRuns: NUM_RUNS },
    );
  });
});

describe('ADR 0064 moving phones across parents (R5.3)', () => {
  it('R5.3 a removal with the newer seq forgets the member and closes its armed interval in every old scope', () => {
    let s = emptyAreaState('p1');
    s = feed(s, ['a', 'b', 'm'].map((id, i) => item(id, 1, 'ARMED', 'c1', T0 + i)), T0).state;
    const r = reduce(s, { type: 'REMOVE', nowMs: T0 + HOUR, request: { installId: 'm', oldCell: 'c1', timeMs: T0 + HOUR, seq: 7 } }, cfg);
    s = r.state;
    expect(s.members.m).toBeUndefined();
    expect(s.log.at(-1)).toMatchObject({ installId: 'm', seq: 7, type: 'DISARMED', cell: 'c1', movedTo: MOVED_AWAY });
    expect(engineEvents(s, cellKey('c1'), 'm').map((e) => e[1])).toEqual([0, 1]);
    expect(engineEvents(s, parentKey('p1'), 'm').map((e) => e[1])).toEqual([0, 1]);
  });

  it('R5.3 a stale removal (the install came back since) changes nothing', () => {
    let s = emptyAreaState('p1');
    s = feed(s, [item('m', 1, 'ARMED', 'c1', T0)], T0).state;
    s = feed(s, [item('m', 9, 'ARMED', 'c1', T0 + 2 * HOUR)], T0 + 2 * HOUR).state;
    const r = reduce(s, { type: 'REMOVE', nowMs: T0 + 2 * HOUR, request: { installId: 'm', oldCell: 'c1', timeMs: T0 + HOUR, seq: 5 } }, cfg);
    expect(r.state.members.m).toEqual(s.members.m);
    expect(r.state.log).toEqual(s.log);
  });

  it('R5.3 movesInRequest: every parent but the newest event\'s gets one removal at the newest time and seq', () => {
    const evArb = fc.record({ parent: fc.constantFrom('P', 'Q', 'R'), cell: fc.constantFrom('x', 'y'), t: fc.integer({ min: 0, max: 50 }), type: fc.constantFrom('ARMED', 'UNPLUG', 'REPORT' as const) });
    fc.assert(
      fc.property(fc.array(evArb, { minLength: 1, maxLength: 10 }), (evs) => {
        const groups = new Map<string, { events: AreaEvent[] }>();
        evs.forEach((e, i) => {
          const g = groups.get(e.parent) ?? { events: [] };
          g.events.push({ installId: ID, seq: i, type: e.type, cell: `${e.parent}${e.cell}`, eventTimeMs: e.t, confidence: 'HIGH', schedulingDelayMs: null });
          groups.set(e.parent, g);
        });
        const moves = movesInRequest(groups);
        const members = [...groups].flatMap(([p, g]) => g.events.filter((e) => e.type !== 'REPORT').map((e) => ({ p, e })));
        if (members.length === 0) {
          expect(moves.size).toBe(0);
          return;
        }
        const newest = members.reduce((a, b) => (b.e.eventTimeMs > a.e.eventTimeMs || (b.e.eventTimeMs === a.e.eventTimeMs && b.e.cell > a.e.cell) ? b : a));
        const parents = new Set(members.map((x) => x.p));
        expect(moves.size).toBe(parents.size - 1);
        expect(moves.has(newest.p)).toBe(false);
        for (const [p, r] of moves) {
          expect(r).toMatchObject({ installId: ID, timeMs: newest.e.eventTimeMs, seq: newest.e.seq });
          expect(r.oldCell.startsWith(p)).toBe(true);
        }
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R5.3 the Worker sends the removal to the older parent with that parent\'s events', async () => {
    const home = CELL;
    const work = latLngToCell(6.60, 3.35, 8);
    expect(res7Parent(work)).not.toBe(res7Parent(home));
    const world = makeWorld();
    const events = [wire({ seq: 1, type: 'ARMED', cell: home, elapsedMs: 3 * HOUR }), wire({ seq: 2, type: 'ARMED', cell: work, elapsedMs: HOUR, cellSource: 'HERE' })];
    const res = await handleRequest(await post('/v1/events', { installId: ID, events }, await tokenFor()), world.deps);
    expect(res.status).toBe(200);
    const byParent = new Map(world.areaCalls.map((c) => [c.parent, c.input]));
    expect(byParent.get(res7Parent(home))?.removals).toEqual([{ installId: ID, oldCell: home, timeMs: NOW - HOUR, seq: 2 }]);
    expect(byParent.get(res7Parent(work))?.removals).toBeUndefined();
    // One parent only: no removal key at all (unchanged input for single-area uploads).
    const single = makeWorld();
    await handleRequest(await post('/v1/events', { installId: ID, events: [wire({ seq: 3 })] }, await tokenFor()), single.deps);
    expect('removals' in single.areaCalls[0].input).toBe(false);
  });
});

describe('ADR 0064 clues from the Worker edge to the engine', () => {
  it('R18 wifi and motion are forwarded only when sent; cellSource never leaves the Worker', async () => {
    const world = makeWorld();
    const events = [
      wire({ seq: 1, wifi: 'DROPPED', motion: 'STILL', cellSource: 'HERE' }),
      wire({ seq: 2, type: 'BATTERY_FULL', wifi: 'STAYED', cellSource: 'SPOT' }),
      wire({ seq: 3 }),
      wire({ seq: 4, type: 'ARMED', cellSource: 'SPOT' }),
    ];
    const body = (await (await handleRequest(await post('/v1/events', { installId: ID, events }, await tokenFor()), world.deps)).json()) as EventsResponse;
    expect(body.results.map((r) => r.status)).toEqual(['accepted', 'accepted', 'accepted', 'accepted']);
    const passed = world.areaCalls[0].input.events;
    expect(passed.map((e) => [e.wifi, e.motion])).toEqual([
      ['DROPPED', 'STILL'],
      ['STAYED', undefined],
      [undefined, undefined],
      [undefined, undefined],
    ]);
    for (const e of passed) expect('cellSource' in e).toBe(false);
    expect('wifi' in passed[2] || 'motion' in passed[2]).toBe(false);
  });

  it('R18 an unknown clue value is a permanent BAD_FIELD and the rest of the batch is unaffected', async () => {
    const world = makeWorld();
    const events = [wire({ seq: 1 }), { ...wire({ seq: 2 }), wifi: 'LOST' }, { ...wire({ seq: 3, type: 'REPLUG' }), motion: 'STILL' }];
    const body = (await (await handleRequest(await post('/v1/events', { installId: ID, events }, await tokenFor()), world.deps)).json()) as EventsResponse;
    expect(body.results).toEqual([
      { seq: 1, status: 'accepted' },
      { seq: 2, status: 'rejected', code: 'BAD_FIELD', permanent: true },
      { seq: 3, status: 'rejected', code: 'UNKNOWN_FIELD', permanent: true },
    ]);
  });

  it('ADR 0007 clues reach the engine state but never a view, a published batch, a notice or a field record', () => {
    const cells = cellToChildren(res7Parent(CELL), 8);
    const pcfg: AreaConfig = { ...cfg, childrenOf: () => cells, parentOf: (c) => res7Parent(c) };
    let s = emptyAreaState(res7Parent(CELL));
    const who = ['a', 'b', 'c', 'd', 'e'];
    s = reduce(s, { type: 'EVENTS', nowMs: T0, items: who.map((id, i) => item(id, 1, 'ARMED', cells[0], T0 - 10 * MIN + i)) }, pcfg).state;
    const r = reduce(
      s,
      { type: 'EVENTS', nowMs: T0 + MIN, items: who.slice(0, 3).map((id, i) => item(id, 2, 'UNPLUG', cells[0], T0 + i * 300, { wifi: 'DROPPED', motion: 'STILL' })) },
      pcfg,
    );
    const stored = r.state.engines[cellKey(cells[0])].state.installs.a.events.find((e) => e[0] === 2);
    expect(stored?.[5]).toBe(1 + 4 * 1); // DROPPED + 4 x STILL
    expect(r.state.log.find((e) => e.installId === 'a' && e.seq === 2)).toMatchObject({ wifi: 'DROPPED', motion: 'STILL' });
    expect(r.out.views.some((v) => v.view !== null)).toBe(true);
    const publicOut = JSON.stringify({ views: r.out.views, publish: r.out.publish, notices: r.out.notices, fieldRecords: r.out.fieldRecords, pushes: r.out.pushes });
    expect(publicOut).not.toMatch(/wifi|motion|DROPPED|STILL|cellSource|evidence/);
    // Delete my data removes the clues with the events (R12.1).
    const d = reduce(r.state, { type: 'DELETE', nowMs: T0 + 2 * MIN, installId: 'a' }, pcfg).state;
    expect(JSON.stringify(d.log)).not.toContain('"a"');
    expect(d.engines[cellKey(cells[0])].state.installs.a).toBeUndefined();
  });
});
