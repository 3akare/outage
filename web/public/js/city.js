// The live city (ADR 0060): about 60,000 simulated phones spread over all 4,968 Lagos blocks, a made-up power grid behind
// them, and the power state every block would show at any minute. Pure functions of the clock and a fixed seed, no DOM and
// no network, so every visitor sees the same Lagos at the same moment and Vitest can check it (web/test/web-city.test.ts).
//
// The grid: blocks that sit near each other in the same local government share a feeder (a cable from a substation).
// A feeder loses power as a whole. Each feeder has its own habit (some are bad), outages start mostly in the evening and
// the early morning, and now and then a fault takes a share of a whole local government at once.
//
// The phones: each block holds a number of phones that follows how crowded the area is (dense in Mushin and Surulere,
// thin in Epe and Ibeju-Lekki). When a feeder drops, the phones in each block notice a few minutes apart. Outage's rules
// then apply, as in the app: one or two phones is "Maybe", three or more agreeing is "Out", and after the power returns
// the block shows "Back" for about half an hour before "On".

const SEED = 61;
const TZ = 60; // Lagos is UTC+1 all year, no daylight saving
const DAY = 1440;
export const HISTORY_DAYS = 30;
const BUCKET = 0.03; // degrees: blocks in the same 3 km square and local government share a feeder
const MIN_CONFIRM = 3; // phones that must agree in a block before it shows "Out"

/** Phones per block in each local government: how crowded it is, not how big. Epe and Ibeju-Lekki are thin on purpose. */
export const DENSITY = {
  mushin: 95,
  surulere: 90,
  'ajeromi-ifelodun': 80,
  shomolu: 80,
  agege: 75,
  'lagos-island': 75,
  'lagos-mainland': 72,
  ikeja: 66,
  'oshodi-isolo': 60,
  'ifako-ijaiye': 56,
  apapa: 50,
  kosofe: 48,
  alimosho: 62,
  'eti-osa': 30,
  'amuwo-odofin': 22,
  ojo: 17,
  ikorodu: 14,
  badagry: 8,
  epe: 5,
  'ibeju-lekki': 5,
};
/** How shaky each local government's grid is, 0 steady to 1 shaky. A made-up pattern: the business districts are steadier. */
const SHAKY = { ikeja: 0.12, 'lagos-island': 0.1, 'eti-osa': 0.25, apapa: 0.2, 'lagos-mainland': 0.3, surulere: 0.35, 'ajeromi-ifelodun': 0.95, ikorodu: 0.8, epe: 0.85, badagry: 0.85, shomolu: 0.75, alimosho: 0.7, kosofe: 0.6 };
const MIN_PHONES = 6; // so even the thinnest block can reach three agreeing phones

/** A number in [0, 1) from up to five whole numbers. Same inputs, same number, on every device. */
export function hash(a, b = 0, c = 0, d = 0, e = 0) {
  let x = (0x9e3779b9 ^ Math.imul(SEED, 0x85ebca6b)) >>> 0;
  for (const v of [a, b, c, d, e]) {
    x = (x ^ ((v | 0) + 0x7f4a7c15 + (x << 6) + (x >>> 2))) >>> 0;
    x = Math.imul(x ^ (x >>> 15), 0x85ebca6b);
    x ^= x >>> 13;
    x = Math.imul(x, 0xc2b2ae35);
    x ^= x >>> 16;
  }
  return (x >>> 0) / 4294967296;
}

/** The local day number (days since 1970 in Lagos time) of a minute count since 1970 UTC. */
export const dayOf = (min) => Math.floor((min + TZ) / DAY);
/** The first minute of a local day, as minutes since 1970 UTC. */
export const dayStart = (day) => day * DAY - TZ;

/** The share of phones that are on a charger (and so watching) at a local hour: most at night. */
export function chargingShare(min) {
  const h = (((min + TZ) % DAY) + DAY) % DAY / 60;
  return 0.62 + 0.2 * Math.cos(((h - 3) / 24) * 2 * Math.PI);
}

/** Builds the city from `places` (places.js). Cells keep the order of places.cells. */
export function buildCity(places) {
  const cells = places.cells;
  const n = cells.length;
  const lgaSlugs = places.lgas.map((l) => l.slug);
  const lgaIndex = Object.fromEntries(lgaSlugs.map((s, i) => [s, i]));
  const indexOf = Object.fromEntries(cells.map((c, i) => [c.id, i]));
  const lgaOfCell = cells.map((c) => places.areas[c.area]?.lga ?? lgaSlugs[0]);

  // Phones in each block, then the feeder each block hangs from.
  const phones = new Array(n);
  const feederOf = new Array(n);
  const feederKey = new Map();
  const feederCells = [];
  let total = 0;
  for (let i = 0; i < n; i++) {
    const lga = lgaOfCell[i];
    phones[i] = Math.max(MIN_PHONES, Math.round((DENSITY[lga] ?? 20) * (0.6 + 0.8 * hash(i, 1))));
    total += phones[i];
    const key = `${lga}|${Math.floor(cells[i].lat / BUCKET)}|${Math.floor(cells[i].lng / BUCKET)}`;
    let f = feederKey.get(key);
    if (f === undefined) {
      f = feederCells.length;
      feederKey.set(key, f);
      feederCells.push([]);
    }
    feederCells[f].push(i);
    feederOf[i] = f;
  }
  const feederLga = feederCells.map((cs) => lgaIndex[lgaOfCell[cs[0]]]);
  const badness = feederCells.map((_, f) => Math.min(1, Math.max(0, 0.55 * hash(f, 2) + 0.45 * (SHAKY[lgaSlugs[feederLga[f]]] ?? hash(feederLga[f], 9))))); // 0 is a steady feeder, 1 a bad one

  // How long each block's phones take to notice, to agree, and to see the power come back.
  const dNotice = cells.map((_, i) => 1 + 6 * hash(i, 3));
  const dAgree = cells.map((_, i) => 2 + 4 * hash(i, 4));
  const dBack = cells.map((_, i) => 1 + 10 * hash(i, 5));
  const dShow = cells.map((_, i) => 20 + 12 * hash(i, 6)); // how long "Back" shows
  const lostShare = cells.map((_, i) => 0.6 + 0.35 * hash(i, 7)); // phones that lose power when the feeder drops

  /* ---- The grid: outages of every feeder, one local day at a time ---- */
  const dayCache = new Map();
  /** Outages that START on a local day, for every feeder: [start, end] in minutes since 1970 UTC. */
  function eventsOfDay(day) {
    let ev = dayCache.get(day);
    if (ev) return ev;
    const base = dayStart(day);
    const wide = lgaSlugs.map((_, l) => {
      if (hash(l, day, 50) >= 0.2) return null; // a fault on about one day in five, in each local government
      return { s: base + 60 * (4 + 19 * hash(l, day, 51)), d: 60 + 200 * hash(l, day, 52), share: 0.3 + 0.45 * hash(l, day, 53) };
    });
    ev = feederCells.map((_, f) => {
      const b = badness[f];
      const rate = 0.45 + 2.2 * b * b; // outages a day: about half for a steady feeder, up to 2.6 for a bad one
      const count = Math.floor(rate) + (hash(f, day, 10) < rate % 1 ? 1 : 0);
      const list = [];
      for (let k = 0; k < count; k++) {
        const u = hash(f, day, 20 + k);
        const v = hash(f, day, 30 + k);
        // Evening peak, early-morning peak, then midday and the dead of night.
        const startMin = u < 0.35 ? 17 * 60 + v * 360 : u < 0.65 ? 4 * 60 + v * 300 : u < 0.85 ? 9 * 60 + v * 480 : 23 * 60 + v * 300;
        const dur = Math.min(720, 25 + -Math.log(1 - hash(f, day, 40 + k)) * 95 * (0.7 + 0.9 * b));
        list.push([base + startMin, base + startMin + dur]);
      }
      const w = wide[feederLga[f]];
      if (w && hash(f, day, 54) < w.share) list.push([w.s + 25 * hash(f, day, 55), w.s + w.d + 25 * hash(f, day, 56)]);
      return list;
    });
    dayCache.set(day, ev);
    if (dayCache.size > 80) dayCache.delete(dayCache.keys().next().value);
    return ev;
  }

  const RANK = { CONFIRMED: 3, POSSIBLE: 2, RESTORED: 1, NORMAL: 0 };
  /** The state of one block at a minute, and when that state began (minutes since 1970), as { state, since }. */
  function look(i, t) {
    const f = feederOf[i];
    const day = dayOf(t);
    let state = 'NORMAL';
    let since = null;
    const take = (s, from) => {
      if (RANK[s] > RANK[state]) {
        state = s;
        since = from;
      }
    };
    for (let d = day - 1; d <= day; d++) {
      for (const [s, e] of eventsOfDay(d)[f]) {
        const out = s + dNotice[i];
        const back = e + dBack[i];
        if (t >= out && t < back) take(t < out + dAgree[i] ? 'POSSIBLE' : 'CONFIRMED', t < out + dAgree[i] ? out : out + dAgree[i]);
        else if (t >= back && t < back + dShow[i]) take('RESTORED', back);
      }
    }
    // One phone unplugged for a moment, now and then: "Maybe" until it is plugged back in.
    if (state === 'NORMAL') {
      const slot = Math.floor(t / 12);
      if (hash(i, slot, 60) < 0.0015) take('POSSIBLE', slot * 12);
    }
    return { state, since };
  }

  /** The state of every block at a minute, as an array of state names in the order of places.cells. */
  const states = (t) => {
    const out = new Array(n);
    for (let i = 0; i < n; i++) out[i] = look(i, t).state;
    return out;
  };

  /** How many phones of a block have stopped charging in a state. */
  const phonesOff = (i, state) => (state === 'CONFIRMED' ? Math.max(MIN_CONFIRM, Math.floor(phones[i] * lostShare[i])) : state === 'POSSIBLE' ? 1 + Math.floor(hash(i, 8) * 2) : 0);

  /** The numbers on the live counter at a minute. */
  function live(t, st = states(t)) {
    let blocksOut = 0;
    let blocksMaybe = 0;
    let phonesOut = 0;
    const lgaOut = new Set();
    for (let i = 0; i < n; i++) {
      if (st[i] === 'CONFIRMED') {
        blocksOut++;
        lgaOut.add(lgaOfCell[i]);
      } else if (st[i] === 'POSSIBLE') blocksMaybe++;
      phonesOut += phonesOff(i, st[i]);
    }
    return { phones: total, charging: Math.round(total * chargingShare(t)), blocks: n, blocksOut, blocksMaybe, phonesOut, lgasOut: lgaOut.size };
  }

  /** The latest outages and returns, newest first: what the phones are reporting right now. */
  function recent(t, count = 6, withinMin = 180) {
    const day = dayOf(t);
    const list = [];
    for (let d = day - 1; d <= day; d++) {
      eventsOfDay(d).forEach((evs, f) => {
        for (const [s, e] of evs) {
          const first = feederCells[f][0];
          const where = { feeder: f, cell: first, ward: cells[first].area, blocks: feederCells[f].length };
          if (s <= t && t - s <= withinMin) list.push({ ...where, type: 'out', at: s, ago: t - s });
          if (e <= t && t - e <= withinMin) list.push({ ...where, type: 'back', at: e, ago: t - e });
        }
      });
    }
    return list.sort((a, b) => a.ago - b.ago).slice(0, count);
  }

  /* ---- History: the last 30 local days of any group of blocks ---- */
  /** Merged outages of every feeder from the start of the window to now, clipped at now: [start, end, ongoing]. */
  function history(t) {
    const today = dayOf(t);
    const first = today - HISTORY_DAYS + 1;
    const from = dayStart(first);
    const intervals = feederCells.map((_, f) => {
      const raw = [];
      for (let d = first - 1; d <= today; d++) for (const [s, e] of eventsOfDay(d)[f]) if (e > from && s < t) raw.push([s, e]);
      raw.sort((a, b) => a[0] - b[0]);
      const merged = [];
      for (const [s, e] of raw) {
        const last = merged[merged.length - 1];
        if (last && s <= last[1]) last[1] = Math.max(last[1], e);
        else merged.push([s, e]);
      }
      return merged.map(([s, e]) => [s, Math.min(e, t), e > t]);
    });
    return { t, today, first, from, intervals };
  }
  const overlap = (s, e, a, b) => Math.max(0, Math.min(e, b) - Math.max(s, a));

  /**
   * The last 30 days for a group of blocks (indexes into places.cells). Hours of power per day, the Light Score (the share of
   * watched time with power: the same rule as the phone, Stats.scoreOf), outages per block, the longest outage, when power
   * most often goes, how many blocks were out hour by hour over the last 24 hours, and the outages themselves.
   */
  function insights(idx, t, H = history(t)) {
    const weight = new Map();
    for (const i of idx) weight.set(feederOf[i], (weight.get(feederOf[i]) ?? 0) + 1);
    const N = idx.length;
    const days = [];
    for (let k = 0; k < HISTORY_DAYS; k++) {
      const a = dayStart(H.first + k);
      const watched = Math.min(DAY, t - a) / 60;
      let off = 0;
      for (const [f, w] of weight) for (const [s, e] of H.intervals[f]) off += (w * overlap(s, e, a, a + DAY)) / 60;
      off /= N;
      days.push({ day: H.first + k, watched, hours: Math.max(0, watched - off) });
    }
    const watched = days.reduce((s, d) => s + d.watched, 0);
    const power = days.reduce((s, d) => s + d.hours, 0);
    let events = 0;
    let longest = 0;
    const starts = new Array(24).fill(0);
    const list = [];
    for (const [f, w] of weight) {
      for (const [s, e, ongoing] of H.intervals[f]) {
        if (s < H.from) continue;
        events += w;
        longest = Math.max(longest, e - s);
        starts[Math.floor((((s + TZ) % DAY) + DAY) % DAY / 60)] += w;
        list.push({ start: s, end: e, ongoing, minutes: e - s, blocks: w, feeder: f });
      }
    }
    // The 24 hours up to now, one bar for each clock hour: the share of these blocks without power.
    const hourNow = Math.floor((t + TZ) / 60);
    const last24 = [];
    for (let h = hourNow - 23; h <= hourNow; h++) {
      const a = h * 60 - TZ;
      let off = 0;
      for (const [f, w] of weight) for (const [s, e] of H.intervals[f]) off += w * overlap(s, e, a, a + 60);
      last24.push({ hour: ((h % 24) + 24) % 24, share: off / (Math.max(1, Math.min(60, t - a)) * N) });
    }
    const top = starts.reduce((b, v, h) => (v > starts[b] ? h : b), 0);
    const perBlock = events / N;
    return {
      blocks: N,
      phones: idx.reduce((s, i) => s + phones[i], 0),
      score: watched > 0 ? Math.min(100, Math.max(0, Math.round((100 * power) / watched))) : null,
      qualifyingDays: days.length,
      days,
      avgHours: days.reduce((s, d) => s + (d.watched >= 12 ? d.hours : 0), 0) / Math.max(1, days.filter((d) => d.watched >= 12).length),
      outagesPerBlock: perBlock,
      longestMinutes: longest,
      gapHours: perBlock > 0 ? watched / perBlock : null,
      usualHour: events > 0 ? top : null,
      last24,
      recent: list.sort((a, b) => b.start - a.start).slice(0, 6),
      longestList: list.slice().sort((a, b) => b.minutes - a.minutes).slice(0, 3),
    };
  }

  return { n, cells, phones, total, feederOf, feederCells, indexOf, lgaOfCell, look, states, live, recent, history, insights, phonesOff };
}
