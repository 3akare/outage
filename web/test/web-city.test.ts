// ADR 0060: the live city. About 60,000 phones, every block always has a real state, and the same minute gives the same city.
import { describe, expect, it } from 'vitest';
import { renderLagosSim } from '../ui/simulate/lagos-sim.ts';
// @ts-expect-error plain browser script, no types
import { buildCity, dayStart, dayOf, HISTORY_DAYS } from '../public/js/city.js';
// @ts-expect-error plain browser script, no types
import { buildPlaces } from '../public/js/places.js';

const places = buildPlaces(JSON.parse(renderLagosSim().body as string));
const city = buildCity(places);
const NOW = Date.UTC(2026, 5, 10, 18, 30) / 60000; // a Wednesday evening, Lagos time 19:30
const share = (st: string[], s: string) => st.filter((x) => x === s).length / st.length;
const idxOf = (lga: string): number[] => places.areas[lga].cells.map((id: string) => city.indexOf[id]);

describe('the live city', () => {
  it('holds more than 50,000 phones, dense in Mushin and thin in Epe', () => {
    expect(city.total).toBeGreaterThan(50000);
    const per = (lga: string) => idxOf(lga).reduce((s, i) => s + city.phones[i], 0) / idxOf(lga).length;
    expect(per('mushin')).toBeGreaterThan(per('alimosho'));
    expect(per('alimosho')).toBeGreaterThan(per('ikorodu'));
    expect(per('ikorodu')).toBeGreaterThan(per('epe') * 2);
    expect(Math.min(...city.phones)).toBeGreaterThanOrEqual(3);
  });

  it('gives every block a real state, never "no data", and is the same every time', () => {
    const a = city.states(NOW);
    expect(a).toHaveLength(4968);
    expect(a.every((s: string) => ['NORMAL', 'POSSIBLE', 'CONFIRMED', 'RESTORED'].includes(s))).toBe(true);
    expect(buildCity(places).states(NOW)).toEqual(a);
  });

  it('is mostly on, with real patches of out, maybe and back', () => {
    const a = city.states(NOW);
    expect(share(a, 'NORMAL')).toBeGreaterThan(0.6);
    expect(share(a, 'CONFIRMED')).toBeGreaterThan(0.02);
    expect(share(a, 'CONFIRMED')).toBeLessThan(0.4);
    expect(a.includes('POSSIBLE') && a.includes('RESTORED')).toBe(true);
  });

  it('changes over time as outages start and end', () => {
    const a = city.states(NOW);
    const b = city.states(NOW + 60);
    expect(a.filter((s: string, i: number) => s !== b[i]).length).toBeGreaterThan(100);
    // Within a minute or two, some blocks flip.
    const c = city.states(NOW + 3);
    expect(a.filter((s: string, i: number) => s !== c[i]).length).toBeGreaterThan(0);
  });

  it('cuts whole groups of blocks together, not single blocks', () => {
    const a = city.states(NOW + 240);
    const out = new Set(a.flatMap((s: string, i: number) => (s === 'CONFIRMED' ? [city.feederOf[i]] : [])));
    expect(out.size).toBeGreaterThan(5);
    const grouped = [...out].filter((f) => city.feederCells[f as number].filter((i: number) => a[i] === 'CONFIRMED').length >= 2);
    expect(grouped.length / out.size).toBeGreaterThan(0.7);
  });

  it('follows Outage rules: a block is Out only with three or more phones, and Maybe with fewer', () => {
    const a = city.states(NOW);
    a.forEach((s: string, i: number) => {
      const off = city.phonesOff(i, s);
      if (s === 'CONFIRMED') expect(off).toBeGreaterThanOrEqual(3);
      if (s === 'POSSIBLE') expect(off).toBeLessThan(3);
      if (s === 'NORMAL') expect(off).toBe(0);
    });
  });

  it('counts phones for the live counter', () => {
    const l = city.live(NOW);
    expect(l.phones).toBe(city.total);
    expect(l.blocks).toBe(4968);
    expect(l.blocksOut).toBeGreaterThan(0);
    expect(l.phonesOut).toBeGreaterThanOrEqual(l.blocksOut * 3);
    expect(l.lgasOut).toBeGreaterThan(0);
  });

  it('lists the latest reports', () => {
    const r = city.recent(NOW, 6);
    expect(r.length).toBeGreaterThan(0);
    expect(r.every((x: { ago: number }) => x.ago >= 0 && x.ago <= 180)).toBe(true);
  });
});

describe('the history of the live city', () => {
  const all = Array.from({ length: city.n }, (_, i) => i);

  it('has 30 days, a Light Score and realistic hours of power for Lagos', () => {
    const h = city.insights(all, NOW);
    expect(h.days).toHaveLength(HISTORY_DAYS);
    expect(h.qualifyingDays).toBeGreaterThanOrEqual(7);
    expect(h.score).toBeGreaterThan(60);
    expect(h.score).toBeLessThan(97);
    expect(h.avgHours).toBeGreaterThan(14);
    expect(h.avgHours).toBeLessThan(23);
    expect(h.longestMinutes).toBeGreaterThan(60);
    expect(h.last24).toHaveLength(24);
    expect(h.usualHour).not.toBeNull();
  });

  it('differs between areas, and matches what the map showed', () => {
    const scores = ['mushin', 'epe', 'ikeja', 'eti-osa', 'alimosho'].map((s) => city.insights(idxOf(s), NOW).score);
    expect(new Set(scores).size).toBeGreaterThan(2);
    // The last hour of the 24 hour chart agrees with the share of blocks the map shows as Out, give or take the delays.
    const st = city.states(NOW);
    const out = st.filter((s: string) => s === 'CONFIRMED').length / st.length;
    const lastBar = city.insights(all, NOW).last24[23].share;
    expect(Math.abs(lastBar - out)).toBeLessThan(0.1);
  });

  it('never counts the future: hours today only cover the time so far', () => {
    const h = city.insights(all, NOW);
    const today = h.days[h.days.length - 1];
    expect(today.day).toBe(dayOf(NOW));
    expect(today.watched).toBeCloseTo((NOW - dayStart(today.day)) / 60, 5);
    expect(today.hours).toBeLessThanOrEqual(today.watched);
  });

  it('lists outages of a ward newest first, each with a start and an end', () => {
    const ward = places.wards.find((w: { cells: string[] }) => w.cells.length > 0).slug;
    const h = city.insights(idxOf(ward), NOW);
    for (let i = 1; i < h.recent.length; i++) expect(h.recent[i - 1].start).toBeGreaterThanOrEqual(h.recent[i].start);
    expect(h.recent.every((o: { end: number; start: number }) => o.end >= o.start)).toBe(true);
  });
});
