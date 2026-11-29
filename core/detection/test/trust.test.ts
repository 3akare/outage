// R18 (ADR 0064): phone clues as a small, capped trust adjustment of a drop's evidence in the window p-value.
import * as fc from 'fast-check';
import { describe, expect, it } from 'vitest';
import {
  classifyWindow,
  clueCode,
  DEFAULT_PARAMS,
  type EngineEvent,
  evaluate,
  initialState,
  levelFromExplanation,
  type Params,
  tail,
  tailReal,
  trustOf,
  validateParams,
} from '../src/index.ts';
import { mergeInputs } from '../src/merge.ts';
import { emptyState } from '../src/settle.ts';
import { sweep } from '../src/sweep.ts';
import { levelRank } from '../src/window.ts';
import { HOUR, MIN, SEC, T0, armAll, ev, ids, input, P } from './helpers/build.ts';
import { NUM_RUNS } from './helpers/runs.ts';
import { buildScenario, finalNow, permute, scenarioArb } from './helpers/scenario.ts';

type Wifi = EngineEvent['wifi'];
type Motion = EngineEvent['motion'];
const WIFI: Wifi[] = [undefined, 'DROPPED', 'STAYED', 'NONE'];
const MOTION: Motion[] = [undefined, 'STILL', 'MOVED'];
/** All 12 clue combinations, index = wifi index + 4 x motion index (the stored code). */
const COMBOS: { wifi: Wifi; motion: Motion }[] = MOTION.flatMap((motion) => WIFI.map((wifi) => ({ wifi, motion })));

const clue = (c: { wifi: Wifi; motion: Motion }): Partial<EngineEvent> => ({
  ...(c.wifi ? { wifi: c.wifi } : {}),
  ...(c.motion ? { motion: c.motion } : {}),
});

/** Give the UNPLUG events clues picked from `pool` by `picks` (cycled). */
function withClues(events: EngineEvent[], picks: number[], pool: { wifi: Wifi; motion: Motion }[]): EngineEvent[] {
  let j = 0;
  return events.map((e) => {
    if (e.type !== 'UNPLUG' || picks.length === 0) return e;
    return { ...e, ...clue(pool[picks[j++ % picks.length] % pool.length]) };
  });
}

const POSITIVE = COMBOS.filter((c) => c.motion !== 'MOVED' && c.wifi !== 'STAYED' && c.wifi !== 'NONE'); // STILL and/or DROPPED
const NEGATIVE = COMBOS.filter((c) => c.motion !== 'STILL' && c.wifi !== 'DROPPED'); // MOVED, STAYED, NONE
const NEUTRAL = COMBOS.filter((c) => c.motion === undefined && c.wifi !== 'DROPPED'); // STAYED, NONE (x1.0)
const ONES: Params = { ...P, trust: { still: 1, moved: 1, wifiDropped: 1, wifiStayed: 1, wifiNone: 1, floor: 1, ceiling: 1 } };

/** Drops of `installs` armed phones inside one hour, at most `perInstall` each, no replugs (so nothing closes). */
const burstArb = fc.record({
  installs: fc.integer({ min: 2, max: 12 }),
  drops: fc.array(fc.record({ install: fc.nat({ max: 11 }), atMs: fc.integer({ min: 0, max: 40 * MIN }) }), { minLength: 1, maxLength: 24 }),
  picks: fc.array(fc.nat({ max: 11 }), { minLength: 1, maxLength: 24 }),
});
function buildBurst(b: { installs: number; drops: { install: number; atMs: number }[] }): EngineEvent[] {
  const start = T0 + 5 * HOUR;
  const who = ids(b.installs);
  const seqs = new Map<string, number>();
  const out = [...armAll(who, start, 30 * MIN)];
  const sorted = [...b.drops].sort((x, y) => x.atMs - y.atMs || x.install - y.install);
  for (const d of sorted) {
    const id = who[d.install % b.installs];
    const seq = (seqs.get(id) ?? 1) + 1;
    if (seq > 4) continue; // at most 3 drops each: weight 8/11 stays above the cut, so eligibility cannot differ
    seqs.set(id, seq);
    out.push(ev(id, seq, 'UNPLUG', start + d.atMs));
  }
  return out;
}
const sweepOf = (events: EngineEvent[], params: Params) => {
  const merged = mergeInputs(emptyState(), events, []);
  return sweep({ ...emptyState(), installs: merged.installs }, merged.installs, params);
};
const maxLevel = (events: EngineEvent[], params: Params): number => {
  const r = evaluate(initialState(), input(events, finalNow(events)), params);
  return Math.max(0, ...r.outputs.decisions.map((d) => levelRank(d.level)));
};

describe('R18 trust params', () => {
  it('R18_defaults_are_the_approved_values_and_valid', () => {
    expect(DEFAULT_PARAMS.trust).toEqual({ still: 1.25, moved: 0.8, wifiDropped: 1.5, wifiStayed: 1, wifiNone: 1, floor: 0.8, ceiling: 1.5 });
    expect(validateParams(DEFAULT_PARAMS)).toEqual([]);
    expect(DEFAULT_PARAMS.windowMs).toBe(90_000); // ADR 0064 keeps W at 90 s for late JobScheduler plug reports
  });

  it('R18_rejects_values_that_would_make_a_clue_work_against_its_meaning_or_grow_large', () => {
    const bad = (f: (t: Params['trust']) => void) => {
      const p = JSON.parse(JSON.stringify(DEFAULT_PARAMS)) as Params;
      f(p.trust);
      return validateParams(p);
    };
    expect(bad((t) => (t.still = 0.9))).not.toEqual([]);
    expect(bad((t) => (t.wifiDropped = 0.5))).not.toEqual([]);
    expect(bad((t) => (t.moved = 1.1))).not.toEqual([]);
    expect(bad((t) => (t.wifiStayed = 1.2))).not.toEqual([]);
    expect(bad((t) => (t.wifiNone = 0))).not.toEqual([]);
    expect(bad((t) => (t.ceiling = 3))).not.toEqual([]);
    expect(bad((t) => (t.ceiling = 0.9))).not.toEqual([]);
    expect(bad((t) => (t.floor = 0.2))).not.toEqual([]);
    expect(bad((t) => (t.floor = 1.1))).not.toEqual([]);
    expect(bad((t) => (t.still = Number.NaN))).not.toEqual([]);
    const missing = { ...DEFAULT_PARAMS } as Partial<Params>;
    delete missing.trust;
    expect(validateParams(missing as Params).length).toBeGreaterThan(0);
  });
});

describe('R18 trustOf', () => {
  it('R18_trust_is_capped_and_each_clue_pulls_only_its_own_way', () => {
    const t = (still: number, moved: number, dropped: number, stayed: number, none: number, floor: number, ceiling: number): Params => ({
      ...P,
      trust: { still, moved, wifiDropped: dropped, wifiStayed: stayed, wifiNone: none, floor, ceiling },
    });
    const up = fc.double({ min: 1, max: 2, noNaN: true });
    const down = fc.double({ min: 0.5, max: 1, noNaN: true });
    fc.assert(
      fc.property(up, down, up, down, down, down, up, (still, moved, dropped, stayed, none, floor, ceiling) => {
        const params = t(still, moved, dropped, stayed, none, floor, ceiling);
        expect(validateParams(params)).toEqual([]);
        COMBOS.forEach((c, code) => {
          expect(clueCode(c)).toBe(code);
          const x = trustOf(code, params);
          expect(x).toBeGreaterThanOrEqual(floor);
          expect(x).toBeLessThanOrEqual(ceiling);
          if (POSITIVE.includes(c)) expect(x).toBeGreaterThanOrEqual(1);
          if (NEGATIVE.includes(c)) expect(x).toBeLessThanOrEqual(1);
        });
        expect(trustOf(0, params)).toBe(1);
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R18_default_multipliers: STILL 1.25, MOVED 0.8, DROPPED 1.5, combined and capped at 1.5', () => {
    const at = (wifi: Wifi, motion: Motion) => trustOf(clueCode({ wifi, motion }), P);
    expect(at(undefined, undefined)).toBe(1);
    expect(at(undefined, 'STILL')).toBe(1.25);
    expect(at(undefined, 'MOVED')).toBe(0.8);
    expect(at('DROPPED', undefined)).toBe(1.5);
    expect(at('STAYED', undefined)).toBe(1);
    expect(at('NONE', undefined)).toBe(1);
    expect(at('DROPPED', 'STILL')).toBe(1.5); // 1.875 capped
    expect(at('DROPPED', 'MOVED')).toBeCloseTo(1.2, 12);
    expect(at('STAYED', 'MOVED')).toBe(0.8);
    expect(at('NONE', 'STILL')).toBe(1.25);
  });
});

describe('R18 tailReal', () => {
  const erf = (x: number) => {
    // Maclaurin series, enough terms for x <= 3
    let sum = 0;
    let term = x;
    for (let n = 0; n < 200; n++) {
      sum += term / (2 * n + 1);
      term *= (-x * x) / (n + 1);
    }
    return (2 / Math.sqrt(Math.PI)) * sum;
  };

  it('R18_tailReal_equals_tail_at_integers_bit_for_bit', () => {
    fc.assert(
      fc.property(fc.integer({ min: 0, max: 60 }), fc.double({ min: 0, max: 40, noNaN: true }), (k, mu) => {
        expect(tailReal(k, mu)).toBe(tail(k, mu));
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R18_tailReal_matches_closed_forms_at_half_integers', () => {
    for (const x of [0.01, 0.1, 0.25, 0.5, 1, 2, 4]) {
      // P(1/2, x) = erf(sqrt x); P(3/2, x) = erf(sqrt x) - 2 sqrt(x / pi) e^-x
      expect(Math.abs(tailReal(0.5, x) - erf(Math.sqrt(x)))).toBeLessThan(1e-9);
      const p15 = erf(Math.sqrt(x)) - 2 * Math.sqrt(x / Math.PI) * Math.exp(-x);
      expect(Math.abs(tailReal(1.5, x) - p15) / p15).toBeLessThan(1e-8);
    }
  });

  it('R18_tailReal_decreases_in_s_and_lies_between_its_integer_neighbours', () => {
    fc.assert(
      fc.property(fc.double({ min: 0, max: 30, noNaN: true }), fc.double({ min: 0.001, max: 2, noNaN: true }), fc.double({ min: 0.001, max: 30, noNaN: true }), (s, ds, mu) => {
        const p = tailReal(s, mu);
        expect(tailReal(s + ds, mu)).toBeLessThanOrEqual(p * (1 + 1e-9) + 1e-300);
        expect(p).toBeLessThanOrEqual(tail(Math.floor(s), mu) * (1 + 1e-9) + 1e-300);
        expect(p).toBeGreaterThanOrEqual(tail(Math.ceil(s), mu) * (1 - 1e-9));
      }),
      { numRuns: NUM_RUNS },
    );
  });
});

describe('R18 clues in the engine', () => {
  it('R18_clues_absent_is_old_behaviour: neutral clues, or all multipliers 1, give exactly the outputs of no clues (P3 order too)', () => {
    fc.assert(
      fc.property(scenarioArb, fc.array(fc.nat({ max: 11 }), { minLength: 1, maxLength: 20 }), fc.array(fc.nat(), { maxLength: 60 }), (s, picks, keys) => {
        const plain = buildScenario(s);
        const now = finalNow(plain);
        const ref = evaluate(initialState(), input(plain, now), P).outputs;
        // STAYED and NONE are x1.0 by default
        const neutral = evaluate(initialState(), input(withClues(plain, picks, NEUTRAL), now), P).outputs;
        expect(neutral).toEqual(ref);
        // any clue at all when every multiplier is 1, in any order
        const anyClue = permute(withClues(plain, picks, COMBOS), keys);
        expect(evaluate(initialState(), input(anyClue, now), ONES).outputs).toEqual(evaluate(initialState(), input(plain, now), ONES).outputs);
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R18_clues_absent_is_old_behaviour: a state without clues stores five-element events, as before', () => {
    fc.assert(
      fc.property(scenarioArb, (s) => {
        const events = buildScenario(s);
        const st = evaluate(initialState(), input(events, finalNow(events)), P).state;
        for (const part of Object.values(st.installs)) for (const e of part.events) expect(e.length).toBe(5);
        for (const d of st.decisions) expect(d.explanation.evidence).toBeUndefined();
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R18_still_or_dropped_can_only_raise_confidence: per window evidence >= k, p never rises, level never falls', () => {
    fc.assert(
      fc.property(burstArb, (b) => {
        const plain = buildBurst(b);
        const clued = withClues(plain, b.picks, POSITIVE);
        const a = sweepOf(plain, P).windows;
        const c = sweepOf(clued, P).windows;
        expect(c.length).toBe(a.length);
        a.forEach((w, i) => {
          expect([c[i].t, c[i].k, c[i].n]).toEqual([w.t, w.k, w.n]);
          expect(c[i].evidence).toBeGreaterThanOrEqual(w.k);
          expect(c[i].evidence).toBeLessThanOrEqual(w.k * P.trust.ceiling);
          expect(c[i].p).toBeLessThanOrEqual(w.p * (1 + 1e-12));
          expect(levelRank(c[i].level)).toBeGreaterThanOrEqual(levelRank(w.level));
        });
        expect(maxLevel(clued, P)).toBeGreaterThanOrEqual(maxLevel(plain, P));
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R18_moved_can_only_lower_weight_never_eligibility: evidence <= k, level never rises, every drop keeps its eligibility', () => {
    fc.assert(
      fc.property(burstArb, (b) => {
        const plain = buildBurst(b);
        const clued = withClues(plain, b.picks, NEGATIVE);
        const sa = sweepOf(plain, P);
        const sc = sweepOf(clued, P);
        expect(sc.windows.length).toBe(sa.windows.length);
        sa.windows.forEach((w, i) => {
          expect([sc.windows[i].t, sc.windows[i].k, sc.windows[i].n, sc.windows[i].excludedNoisy]).toEqual([w.t, w.k, w.n, w.excludedNoisy]);
          expect(sc.windows[i].evidence).toBeLessThanOrEqual(w.k);
          expect(sc.windows[i].evidence).toBeGreaterThanOrEqual(w.k * P.trust.floor - 1e-12);
          expect(levelRank(sc.windows[i].level)).toBeLessThanOrEqual(levelRank(w.level));
        });
        for (const [id, r] of sa.rts) expect(sc.rts.get(id)?.unplugs.map((u) => u.eligible)).toEqual(r.unplugs.map((u) => u.eligible));
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R18_moved_can_only_lower_weight_never_eligibility: a phone exactly at the weight cut stays eligible with MOVED', () => {
    const start = T0 + 5 * HOUR;
    // 8 isolated unplugs in the look-back: weight 8 / (8 + 8) = 0.5, exactly the cut, so still eligible.
    const cycles: EngineEvent[] = [];
    for (let j = 0; j < 8; j++) {
      cycles.push(ev('x', 2 + 2 * j, 'UNPLUG', T0 + HOUR + j * 10 * MIN));
      cycles.push(ev('x', 3 + 2 * j, 'REPLUG', T0 + HOUR + j * 10 * MIN + 20 * SEC));
    }
    const events = [...armAll(['a', 'b', 'x', 's1', 's2'], start, 2 * HOUR), ...cycles, ev('a', 2, 'UNPLUG', start), ev('b', 2, 'UNPLUG', start + 300)];
    const moved = [...events, ev('x', 18, 'UNPLUG', start + 600, { motion: 'MOVED', wifi: 'STAYED' })];
    const w = sweepOf(moved, P).windows.at(-1);
    expect(w?.k).toBe(3);
    expect(w?.excludedNoisy).toBe(0);
    expect(w?.evidence).toBeCloseTo(2.8, 12);
  });

  it('R18_clues_never_lift_k: one phone never reaches POSSIBLE and two never CONFIRM, whatever the clues and the cap', () => {
    const strong: Params = { ...P, trust: { ...P.trust, still: 2, wifiDropped: 2, ceiling: 2 } };
    fc.assert(
      fc.property(
        fc.integer({ min: 1, max: 2 }),
        fc.integer({ min: 0, max: 500 }),
        fc.double({ min: 1e-9, max: 1e-2, noNaN: true }),
        fc.double({ min: 0, max: 1, noNaN: true }),
        (k, n, lambda, frac) => {
          const evidence = k * (strong.trust.floor + frac * (strong.trust.ceiling - strong.trust.floor));
          const lv = classifyWindow(k, n, lambda, strong, evidence).level;
          if (k === 1) expect(lv).toBe('NONE');
          else expect(lv).not.toBe('CONFIRMED');
        },
      ),
      { numRuns: NUM_RUNS },
    );
    // End to end: 30 armed phones, two drop with the strongest clues.
    const start = T0 + 5 * HOUR;
    const who = ids(30);
    const events = [
      ...armAll(who, start, 20 * MIN),
      ev(who[0], 2, 'UNPLUG', start, { motion: 'STILL', wifi: 'DROPPED' }),
      ev(who[1], 2, 'UNPLUG', start + 500, { motion: 'STILL', wifi: 'DROPPED' }),
    ];
    const one = evaluate(initialState(), input(events.slice(0, -1), start + MIN), strong).outputs.decisions;
    expect(one).toEqual([]);
    const two = evaluate(initialState(), input(events, start + MIN), strong).outputs.decisions;
    expect(two.every((d) => d.level !== 'CONFIRMED')).toBe(true);
  });

  it('R18_worked_example: three still phones in a sparse cell confirm where three plain ones are only possible', () => {
    // prior lambda 1/1800 per s, n = 5 armed, W = 90 s: mu = 0.25. P(X >= 3) = 0.0022 (POSSIBLE);
    // all three STILL: evidence 3.75, P = 0.00027 (CONFIRMED). All three MOVED: evidence 2.4, still POSSIBLE (and only
    // from the third drop on).
    const start = T0 + 5 * HOUR;
    const who = ['a', 'b', 'c', 'd', 'e'];
    const base = armAll(who, start, 20 * MIN);
    const drops = (extra: Partial<EngineEvent>) => ['a', 'b', 'c'].map((id, i) => ev(id, 2, 'UNPLUG', start + i * 400, extra));
    const run = (extra: Partial<EngineEvent>) => evaluate(initialState(), input([...base, ...drops(extra)], start + MIN), P).outputs.decisions;
    const plain = run({});
    const still = run({ motion: 'STILL' });
    const moved = run({ motion: 'MOVED' });
    expect(plain.map((d) => d.level)).toEqual(['POSSIBLE']);
    expect(plain[0].explanation.evidence).toBeUndefined();
    expect(still.map((d) => d.level)).toEqual(['POSSIBLE', 'CONFIRMED']); // opened at k = 2, raised at k = 3
    const raised = still[1].explanation;
    expect(raised.k).toBe(3);
    expect(raised.evidence).toBe(3.75);
    expect(raised.p).toBe(tailReal(3.75, raised.muValue));
    expect(raised.p).toBeLessThan(P.confirmed.maxP);
    expect(levelFromExplanation(raised)).toBe('CONFIRMED');
    expect(moved.map((d) => d.level)).toEqual(['POSSIBLE']);
    // With MOVED the two-phone window (evidence 1.6) is not enough; the outage opens at the third drop instead.
    expect(moved[0].explanation.k).toBe(3);
    expect(moved[0].explanation.evidence).toBeCloseTo(2.4, 12);
  });

  it('R18_explanation_recomputes: p = P(X >= evidence | mu) and the level from the explanation alone, with clues (D3)', () => {
    fc.assert(
      fc.property(scenarioArb, fc.array(fc.nat({ max: 11 }), { minLength: 1, maxLength: 20 }), (s, picks) => {
        const events = withClues(buildScenario(s), picks, COMBOS);
        const r = evaluate(initialState(), input(events, finalNow(events)), P).outputs;
        for (const d of r.decisions) {
          const x = d.explanation;
          if (x.evidence !== undefined) expect(x.evidence).not.toBe(x.k);
          expect(x.p).toBe(tailReal(x.evidence ?? x.k, x.muValue));
          expect(levelFromExplanation(x)).toBe(d.level);
          expect(JSON.stringify(d)).not.toMatch(/wifi|motion|STILL|MOVED|DROPPED/);
        }
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R18 P3 P4 with clues: order, batching and duplicates do not change the result', () => {
    fc.assert(
      fc.property(scenarioArb, fc.array(fc.nat({ max: 11 }), { minLength: 1, maxLength: 20 }), fc.array(fc.nat(), { maxLength: 80 }), fc.integer({ min: 1, max: 5 }), (s, picks, keys, parts) => {
        const events = withClues(buildScenario(s), picks, COMBOS);
        const now = finalNow(events);
        const ref = evaluate(initialState(), input(events, now), P);
        const shuffled = permute([...events, ...events.slice(0, 5)], keys);
        let st = initialState();
        const size = Math.ceil(shuffled.length / parts);
        for (let i = 0; i < shuffled.length; i += size) st = evaluate(st, input(shuffled.slice(i, i + size), now), P).state;
        const again = evaluate(st, input([], now), P);
        expect(again.outputs.decisions).toEqual(ref.outputs.decisions);
      }),
      { numRuns: NUM_RUNS },
    );
  });

  it('R18 malformed clue values are rejected with a reason and the rest is processed (R2.6)', () => {
    const start = T0 + 5 * HOUR;
    const events = [
      ...armAll(['a', 'b'], start),
      { ...ev('a', 2, 'UNPLUG', start), wifi: 'LOST' } as unknown as EngineEvent,
      { ...ev('b', 2, 'UNPLUG', start), motion: 'SHAKEN' } as unknown as EngineEvent,
    ];
    const r = evaluate(initialState(), input(events, start + MIN), P).outputs;
    expect(r.rejected.map((x) => x.reason)).toEqual(['wifi must be DROPPED, STAYED or NONE', 'motion must be STILL or MOVED']);
  });

  it('R18 clues on events other than UNPLUG are ignored and not stored', () => {
    const start = T0 + 5 * HOUR;
    const events = [ev('a', 1, 'ARMED', start - MIN), ev('a', 2, 'BATTERY_FULL', start, { wifi: 'DROPPED', motion: 'STILL' })];
    const st = evaluate(initialState(), input(events, start + MIN), P).state;
    expect(st.installs.a.events.map((e) => e.length)).toEqual([5, 5]);
    const clued = evaluate(initialState(), input([ev('a', 3, 'UNPLUG', start, { wifi: 'DROPPED', motion: 'MOVED' })], start + MIN), P).state;
    expect(clued.installs.a.events[0]).toEqual([3, 2, start, 0, null, 1 + 4 * 2]);
  });
});
