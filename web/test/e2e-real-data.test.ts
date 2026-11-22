// End to end, real-data path: the real Worker and its Durable Objects run locally in the Workers runtime (no network, no account).
// Many fake phones in several Lagos wards register and post sensor events through the same API the Android app uses
// (POST /v1/register, /v1/events, /v1/follow). The test then reads the public answers the app reads (GET /api/map.json,
// /api/v1/public/area/:slug, /api/v1/public/cell/:cell/outages) and checks them. See docs/e2e-real-data.md.
//
// Recording: with RECORD_E2E_FIXTURES=1 the real responses are saved under core/shared/fixtures/e2e/. The Android JVM tests
// (app/outage/e2e/RealDataPathTest.kt) read those files through the app's own parser, repository and ViewModel code, so
// if the server changes shape the recording changes and the Android tests show it.
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import lagosPlaces from '@outage/shared/fixtures/places/lagos-places.json' with { type: 'json' };
import { createTestHarness } from 'wrangler';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { CATALOG } from '../areas/catalog/index.ts';

const server = createTestHarness({
  workers: [{ configPath: './wrangler.jsonc', secrets: { INSTALL_TOKEN_SECRET: 'e2e-secret' }, vars: { STATE_FLUSH_MS: '200' } }],
});

beforeAll(async () => {
  await server.listen();
}, 120_000);
afterAll(async () => {
  await server.close();
});

const MIN = 60_000;
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));
const ward = (slug: string) => {
  const w = lagosPlaces.wards.find((x) => x.slug === slug);
  if (!w) throw new Error(`no ward ${slug}`);
  return w;
};

// Wards in five different local governments, so several area actors (res-7 parents) take part.
const OPEBI = ward('ikeja-opebi'); // outage confirmed, still on
const ADENIRAN = ward('surulere-adeniran-ogunsanya'); // outage confirmed, then power back
const APAPA = ward('apapa-apapa'); // phones watching, power never cut
const PAPA_AJAO = ward('mushin-papa-ajao'); // one phone of six loses power
const APELEHIN = ward('shomolu-apelehin'); // only two phones: under the three-phone floor
const NEVER = ward('ikeja-alausa'); // no phone at all

type Phone = { installId: string; token: string; cell: string; seq: number };
let ipCounter = 0;
let recordedRegister = false;

async function newPhone(cell: string): Promise<Phone> {
  // The register limit is per source address; the app's phones come from different addresses, so each fake phone gets one.
  const ip = `10.7.${Math.floor(ipCounter / 250)}.${(ipCounter % 250) + 1}`;
  ipCounter += 1;
  const res = await server.fetch('/v1/register', { method: 'POST', body: '{}', headers: { 'cf-connecting-ip': ip } });
  expect(res.status).toBe(200);
  const reg = (await res.json()) as { installId: string; token: string };
  if (!recordedRegister) {
    recordedRegister = true;
    record('register-response.json', { installId: reg.installId, token: 'recorded-token-not-a-secret' });
  }
  return { installId: reg.installId, token: reg.token, cell, seq: 0 };
}

type Ev = { type: 'ARMED' | 'UNPLUG' | 'REPLUG'; agoMs: number };
async function send(p: Phone, events: Ev[]): Promise<void> {
  const wire = events.map((e) => ({
    installId: p.installId,
    seq: ++p.seq,
    type: e.type,
    elapsedMs: e.agoMs,
    cell: p.cell,
    confidence: 'HIGH',
    timeQuality: 'OK',
  }));
  const res = await server.fetch('/v1/events', {
    method: 'POST',
    headers: { authorization: `Bearer ${p.token}`, 'content-type': 'application/json' },
    body: JSON.stringify({ installId: p.installId, events: wire }),
  });
  expect(res.status).toBe(200);
  const body = (await res.json()) as { results: { status: string; code?: string }[] };
  expect(body.results.map((r) => r.status)).toEqual(wire.map(() => 'accepted'));
  if (!recordedEvents) {
    recordedEvents = true;
    record('events-response.json', body);
  }
}
let recordedEvents = false;

const phones = (cell: string, n: number) => Promise.all(Array.from({ length: n }, () => newPhone(cell)));

let bust = 0;
const get = async (path: string) => {
  // The page cache keys on the whole URL, so a changing query value always reads the live index.
  const sep = path.includes('?') ? '&' : '?';
  const res = await server.fetch(`${path}${sep}n=${++bust}`);
  return res;
};

type MapCell = { id: string; area: string; state: string; sinceMs: number | null; restoredMs: number | null; ring: number[][]; history30d: unknown[] };
type MapBody = { city: string; simulated: boolean; areas: { slug: string; cells: string[] }[]; cells: MapCell[] };
const mapJson = async () => (await (await get('/api/map.json?city=lagos')).json()) as MapBody;
const stateOf = (m: MapBody, cell: string) => m.cells.find((c) => c.id === cell)?.state;

async function waitFor<T>(read: () => Promise<T>, ok: (v: T) => boolean, what: string): Promise<T> {
  let last: T | undefined;
  for (let i = 0; i < 60; i++) {
    last = await read();
    if (ok(last)) return last;
    await sleep(300);
  }
  throw new Error(`timed out waiting for ${what}`);
}

const FIXTURE_DIR = join(dirname(fileURLToPath(import.meta.url)), '../../core/shared/fixtures/e2e');
const record = (name: string, body: unknown) => {
  if (process.env.RECORD_E2E_FIXTURES !== '1') return;
  mkdirSync(FIXTURE_DIR, { recursive: true });
  writeFileSync(join(FIXTURE_DIR, name), `${JSON.stringify(body, null, 2)}\n`);
};

describe('real-data path: fake phones in several Lagos wards, the Worker, and the answers the app reads', () => {
  let opebiPhones: Phone[] = [];
  let adeniranPhones: Phone[] = [];
  const t0 = Date.now();

  beforeAll(async () => {
    opebiPhones = await phones(OPEBI.anchor, 6);
    adeniranPhones = await phones(ADENIRAN.anchor, 5);
    const apapa = await phones(APAPA.anchor, 4);
    const papa = await phones(PAPA_AJAO.anchor, 6);
    const apelehin = await phones(APELEHIN.anchor, 2);
    // Everyone has been watching for 30 minutes.
    for (const p of [...opebiPhones, ...adeniranPhones, ...apapa, ...papa, ...apelehin]) await send(p, [{ type: 'ARMED', agoMs: 30 * MIN }]);
    // Opebi loses power 5 minutes ago and stays out.
    for (const p of opebiPhones) await send(p, [{ type: 'UNPLUG', agoMs: 5 * MIN }]);
    // Adeniran lost power 20 minutes ago and got it back 8 minutes ago.
    for (const p of adeniranPhones) await send(p, [{ type: 'UNPLUG', agoMs: 20 * MIN }]);
    for (const p of adeniranPhones) await send(p, [{ type: 'REPLUG', agoMs: 8 * MIN }]);
    // Papa-Ajao: one phone loses power.
    await send(papa[0], [{ type: 'UNPLUG', agoMs: 5 * MIN }]);
    // Apelehin: both phones lose power, but two phones are under the floor.
    for (const p of apelehin) await send(p, [{ type: 'UNPLUG', agoMs: 5 * MIN }]);
  }, 120_000);

  it('the map lists all 4,968 land cells and 20 local governments, with the real states', async () => {
    const m = await waitFor(mapJson, (v) => stateOf(v, OPEBI.anchor) === 'CONFIRMED', 'Opebi to be confirmed');
    expect(m.city).toBe('lagos');
    expect(m.simulated).toBe(false);
    expect(m.areas).toHaveLength(20);
    expect(m.cells).toHaveLength(4968);
    // The map holds exactly the land cells the app's bundled places file knows, so every spot a person can pick is on it.
    const mapIds = new Set(m.cells.map((c) => c.id));
    expect(mapIds).toEqual(new Set(lagosPlaces.lgas.flatMap((l) => l.cells)));
    for (const w of lagosPlaces.wards) {
      expect(mapIds.has(w.anchor) || w.cells.length === 0).toBe(true);
      for (const c of w.cells) expect(mapIds.has(c)).toBe(true);
    }
    expect(m.cells.every((c) => c.ring.length === 6)).toBe(true);
    expect(stateOf(m, OPEBI.anchor)).toBe('CONFIRMED');
    expect(stateOf(m, ADENIRAN.anchor)).toBe('RESTORED');
    expect(stateOf(m, APAPA.anchor)).toBe('NORMAL');
    expect(stateOf(m, APELEHIN.anchor)).toBe('NO_DATA');
    expect(stateOf(m, NEVER.anchor)).toBe('NO_DATA');
    // Cells owned by an LGA, by LGA slug (not a ward slug and not an old nine-area id).
    const lgaSlugs = new Set(m.areas.map((a) => a.slug));
    expect(m.cells.every((c) => lgaSlugs.has(c.area))).toBe(true);
    expect(m.cells.find((c) => c.id === OPEBI.anchor)?.area).toBe('ikeja');
    const opebi = m.cells.find((c) => c.id === OPEBI.anchor);
    expect(opebi?.sinceMs).toBeGreaterThan(t0 - 10 * MIN);
    expect(opebi?.sinceMs).toBeLessThan(Date.now());
    const back = m.cells.find((c) => c.id === ADENIRAN.anchor);
    expect(back?.restoredMs).toBeGreaterThan(t0 - 10 * MIN);
    // No-data cells carry no times and no history (ADR 0007).
    const none = m.cells.find((c) => c.id === NEVER.anchor);
    expect(none).toMatchObject({ sinceMs: null, restoredMs: null, history30d: [] });
    // Not a count and not a phone in sight.
    const text = JSON.stringify(m);
    for (const p of [...opebiPhones, ...adeniranPhones]) expect(text).not.toContain(p.installId);

    // The full map is about 1.5 MB. The fixture keeps every cell of five small local governments, which holds every ward above.
    const keep = new Set(['ikeja', 'surulere', 'apapa', 'mushin', 'shomolu']);
    record('map.json', { ...m, cells: m.cells.filter((c) => keep.has(c.area)) });
  }, 120_000);

  it('the area and cell endpoints answer for the user\'s ward and cell', async () => {
    const ikeja = (await (await get('/api/v1/public/area/ikeja')).json()) as { slug: string; state: string | null; sinceMs: number | null };
    expect(ikeja.slug).toBe('ikeja');
    expect(ikeja.state).toBe('CONFIRMED');
    const opebi = (await (await get(`/api/v1/public/area/${OPEBI.slug}`)).json()) as { name: string; state: string | null };
    expect(opebi.name).toBe('Opebi, Ikeja');
    expect(opebi.state).toBe('CONFIRMED');
    const cell = (await (await get(`/api/v1/public/cell/${OPEBI.anchor}/outages?days=30`)).json()) as {
      cell: string;
      state: string | null;
      sinceMs: number | null;
      outages: { startMs: number; endMs: number | null; level: string }[];
    };
    expect(cell.state).toBe('CONFIRMED');
    expect(cell.outages).toHaveLength(1);
    expect(cell.outages[0].endMs).toBeNull();
    const back = (await (await get(`/api/v1/public/cell/${ADENIRAN.anchor}/outages?days=30`)).json()) as typeof cell;
    expect(back.state).toBe('RESTORED');
    expect(back.outages).toHaveLength(1);
    expect(back.outages[0].endMs).not.toBeNull();
    const on = (await (await get(`/api/v1/public/cell/${APAPA.anchor}/outages?days=30`)).json()) as typeof cell;
    expect(on.state).toBe('NORMAL');
    expect(on.outages).toEqual([]);
    const floor = (await (await get(`/api/v1/public/cell/${APELEHIN.anchor}/outages?days=30`)).json()) as typeof cell;
    expect(floor.state).toBeNull();
    expect(floor.outages).toEqual([]);
    const nothing = (await (await get(`/api/v1/public/cell/${NEVER.anchor}/outages?days=30`)).json()) as typeof cell;
    expect(nothing.state).toBeNull();
    // Every ward slug the app can store is a slug the server knows.
    for (const w of lagosPlaces.wards) expect(CATALOG.areas.some((a) => a.slug === w.slug)).toBe(true);

    record('cell-confirmed.json', cell);
    record('cell-restored.json', back);
    record('cell-normal.json', on);
    record('cell-no-data.json', nothing);
    record('area-ikeja.json', ikeja);
    record('area-opebi.json', opebi);
  }, 60_000);

  it('a restored cell is shown again after more phones lose and regain power, and a second outage is a second history row', async () => {
    for (const p of adeniranPhones) await send(p, [{ type: 'UNPLUG', agoMs: 2 * MIN }]);
    const m = await waitFor(mapJson, (v) => stateOf(v, ADENIRAN.anchor) === 'CONFIRMED', 'Adeniran to be out again');
    expect(stateOf(m, ADENIRAN.anchor)).toBe('CONFIRMED');
    for (const p of adeniranPhones) await send(p, [{ type: 'REPLUG', agoMs: 1_000 }]);
    const m2 = await waitFor(mapJson, (v) => stateOf(v, ADENIRAN.anchor) === 'RESTORED', 'Adeniran to be back');
    expect(m2.cells.find((c) => c.id === ADENIRAN.anchor)?.history30d).toHaveLength(2);
  }, 60_000);

  it('follow, unfollow and delete work with the same bodies the app sends', async () => {
    const p = opebiPhones[0];
    const follow = {
      installId: p.installId,
      cell: OPEBI.anchor,
      fcmToken: `${'a'.repeat(30)}:${'b'.repeat(40)}`,
      kinds: ['CONFIRMED', 'RESTORED'],
      quietStartMin: null,
      quietEndMin: null,
      tzOffsetMin: 60,
    };
    const auth = { authorization: `Bearer ${p.token}`, 'content-type': 'application/json' };
    expect((await server.fetch('/v1/follow', { method: 'POST', headers: auth, body: JSON.stringify(follow) })).status).toBe(200);
    record('follow-request.json', { ...follow, installId: 'kg4yq7mxwb2ndpr3tfhj5vcsaz' });
    expect(
      (await server.fetch('/v1/unfollow', { method: 'POST', headers: auth, body: JSON.stringify({ installId: p.installId, cell: OPEBI.anchor }) })).status,
    ).toBe(200);
    const del = await server.fetch('/v1/delete', { method: 'POST', headers: auth, body: JSON.stringify({ installId: p.installId, cells: [OPEBI.anchor] }) });
    expect(del.status).toBe(200);
    expect(((await del.json()) as { deleted: boolean }).deleted).toBe(true);
    // The deleted phone can no longer post.
    const again = await server.fetch('/v1/events', { method: 'POST', headers: auth, body: JSON.stringify({ installId: p.installId, events: [] }) });
    expect(again.status).toBe(401);
  }, 60_000);
});
