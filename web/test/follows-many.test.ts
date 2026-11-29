// ADR 0064: one install follows several saved places (Home, Work, Parents...). Rows are keyed by (installId, cell) in the
// area actor of each cell's res-7 parent; at most MAX_FOLLOWS_PER_INSTALL cells per install per actor; delete-my-data
// with several cells clears every shard (alerts-and-light-alarm R6, R8.5, R10.2; event-ingest R12).
import { MAX_FOLLOWS_PER_INSTALL, parseDeleteRequest, res7Parent } from '@outage/shared';
import { cellToChildren, latLngToCell } from 'h3-js';
import fc from 'fast-check';
import { describe, expect, it } from 'vitest';
import { AlertsCore } from '../api/alerts/core.ts';
import { handleRequest } from '../api/ingest/handlers.ts';
import { MemAlertsStore } from './alerts-memory-store.ts';
import { CELL, ID, makeWorld, NOW, post, tokenFor, wire } from './helpers.ts';
import { NUM_RUNS } from './runs.ts';

const followBody = (cell: string, over: Record<string, unknown> = {}) => ({
  installId: ID,
  cell,
  fcmToken: 'y'.repeat(40),
  kinds: ['CONFIRMED', 'RESTORED'],
  quietStartMin: null,
  quietEndMin: null,
  tzOffsetMin: 60,
  ...over,
});
/** Places in different res-7 parents across Lagos (home, work, parents, church, market, school). */
const PLACES = [CELL, latLngToCell(6.6, 3.35, 8), latLngToCell(6.45, 3.6, 8), latLngToCell(6.55, 3.25, 8), latLngToCell(6.7, 3.45, 8), latLngToCell(6.43, 3.42, 8)];
/** Seven cells in one parent. */
const SAME_PARENT = cellToChildren(res7Parent(CELL), 8);

describe('ADR 0064 several follows per install', () => {
  it('the per-install cap is 5', () => {
    expect(MAX_FOLLOWS_PER_INSTALL).toBe(5);
    expect(new Set(PLACES.map(res7Parent)).size).toBe(PLACES.length);
  });

  it('AlertsCore: up to the cap new cells are stored, the next one is refused, and re-following a held cell always works', () => {
    fc.assert(
      fc.property(fc.uniqueArray(fc.constantFrom(...SAME_PARENT), { minLength: 1, maxLength: 7 }), fc.nat({ max: 6 }), (cells, again) => {
        const store = new MemAlertsStore();
        const core = new AlertsCore(store);
        const results = cells.map((c) => core.follow(followBody(c) as never, NOW));
        results.forEach((r, i) => {
          expect(r).toBe(i < MAX_FOLLOWS_PER_INSTALL ? 'following' : 'limit');
        });
        const held = cells.slice(0, MAX_FOLLOWS_PER_INSTALL);
        expect(store.followedCells(ID).sort()).toEqual([...held].sort());
        // A token refresh of a held cell replaces its row, even at the cap.
        const c = held[again % held.length];
        expect(core.follow(followBody(c, { fcmToken: 'z'.repeat(40) }) as never, NOW + 1)).toBe('following');
        expect(store.followedCells(ID).length).toBe(held.length);
        expect(store.subscriptionsForCell(c).find((s) => s.installId === ID)?.fcmToken).toBe('z'.repeat(40));
        // Another install is not affected by this one's cap.
        expect(core.follow(followBody(cells[0], { installId: 'aaaaaaaaaaaaaaaaaaaaaaaaaa' }) as never, NOW)).toBe('following');
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('AlertsCore: unfollowing a place frees a slot', () => {
    const store = new MemAlertsStore();
    const core = new AlertsCore(store);
    for (const c of SAME_PARENT.slice(0, 5)) core.follow(followBody(c) as never, NOW);
    expect(core.follow(followBody(SAME_PARENT[5]) as never, NOW)).toBe('limit');
    core.unfollow(ID, SAME_PARENT[0]);
    expect(core.follow(followBody(SAME_PARENT[5]) as never, NOW)).toBe('following');
  });

  it('POST /v1/follow: places in different parents each land in their own shard; the sixth in one shard is 409 follow_limit', async () => {
    const world = makeWorld();
    const token = await tokenFor();
    for (const cell of PLACES) {
      const res = await handleRequest(await post('/v1/follow', followBody(cell), token), world.deps);
      expect(res.status).toBe(200);
      expect(world.alertsOf(res7Parent(cell)).followedCells(ID)).toEqual([cell]);
    }
    for (const cell of SAME_PARENT.filter((c) => c !== CELL).slice(0, 4)) {
      expect((await handleRequest(await post('/v1/follow', followBody(cell), token), world.deps)).status).toBe(200);
    }
    const sixth = SAME_PARENT.filter((c) => c !== CELL)[4];
    const res = await handleRequest(await post('/v1/follow', followBody(sixth), token), world.deps);
    expect(res.status).toBe(409);
    expect(await res.json()).toEqual({ error: 'follow_limit' });
    expect(world.alertsOf(res7Parent(CELL)).followedCells(ID)).toHaveLength(5);
    // Refreshing a held place still works at the cap.
    expect((await handleRequest(await post('/v1/follow', followBody(CELL, { kinds: ['RESTORED'] }), token), world.deps)).status).toBe(200);
  });

  it('R12 delete-my-data: one request with several cells clears follows, queues and events in every shard', async () => {
    const world = makeWorld();
    const token = await tokenFor();
    for (const cell of PLACES) await handleRequest(await post('/v1/follow', followBody(cell), token), world.deps);
    // The phone also charged in two of those places (home and work), so rows exist there too.
    await handleRequest(await post('/v1/events', { installId: ID, events: [wire({ seq: 1, cell: PLACES[0] }), wire({ seq: 2, cell: PLACES[1] })] }, token), world.deps);
    expect(parseDeleteRequest({ installId: ID, cells: PLACES }, world.deps.cfg.MAX_DELETE_CELLS).ok).toBe(true);
    const res = await handleRequest(await post('/v1/delete', { installId: ID, cells: PLACES }, token), world.deps);
    expect(res.status).toBe(200);
    const body = (await res.json()) as { areas: number; rows: number };
    expect(body.areas).toBe(PLACES.length);
    for (const cell of PLACES) {
      expect(world.alertsOf(res7Parent(cell)).followedCells(ID)).toEqual([]);
      expect([...world.area(res7Parent(cell)).store.detection.keys()].filter((k) => k.startsWith(ID))).toEqual([]);
    }
  });

  it('R12 delete-my-data: a delete may list up to MAX_DELETE_CELLS cells, enough for every followed and charged place', () => {
    const world = makeWorld();
    const max = world.deps.cfg.MAX_DELETE_CELLS;
    expect(max).toBeGreaterThanOrEqual(MAX_FOLLOWS_PER_INSTALL * 4);
    const many = SAME_PARENT.concat(PLACES);
    expect(parseDeleteRequest({ installId: ID, cells: many }, max)).toEqual({ ok: true, installId: ID, cells: many });
  });
});
