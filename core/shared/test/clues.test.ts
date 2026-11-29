// ADR 0064: optional phone clues (`wifi`, `motion` on UNPLUG and BATTERY_FULL) and `cellSource` on every event type.
import fc from 'fast-check';
import { describe, expect, it } from 'vitest';
import armed from '../fixtures/ingest/event-armed.json';
import armedHere from '../fixtures/ingest/event-armed-cellsource.json';
import batteryFull from '../fixtures/ingest/event-battery-full.json';
import batteryFullClues from '../fixtures/ingest/event-battery-full-clues.json';
import rejects from '../fixtures/ingest/events-clue-rejects.json';
import disarmed from '../fixtures/ingest/event-disarmed.json';
import label from '../fixtures/ingest/event-label.json';
import labelSpot from '../fixtures/ingest/event-label-cellsource.json';
import replug from '../fixtures/ingest/event-replug.json';
import report from '../fixtures/ingest/event-report.json';
import reportHere from '../fixtures/ingest/event-report-cellsource.json';
import unplug from '../fixtures/ingest/event-unplug.json';
import unplugClues from '../fixtures/ingest/event-unplug-clues.json';
import unplugMoved from '../fixtures/ingest/event-unplug-moved.json';
import { CELL_SOURCES, MOTION_CLUES, validateEvent, WIFI_CLUES } from '../src/index.ts';
import { INSTALL, validEventArb } from './arbs.ts';
import { NUM_RUNS } from './runs.ts';

const BASES: Record<string, Record<string, unknown>> = {
  ARMED: armed,
  DISARMED: disarmed,
  UNPLUG: unplug,
  BATTERY_FULL: batteryFull,
  REPLUG: replug,
  LABEL: label,
  REPORT: report,
};

describe('ADR 0064 clue and cell-source fixtures', () => {
  it('R1.4 every new fixture validates and round-trips unchanged, clues included', () => {
    for (const ev of [unplugClues, unplugMoved, batteryFullClues, armedHere, labelSpot, reportHere]) {
      expect(validateEvent(ev, INSTALL)).toEqual({ ok: true, event: ev });
    }
  });

  it('R1.4 old clients: the fixtures without the new fields still validate to exactly the same event', () => {
    for (const ev of Object.values(BASES)) {
      const r = validateEvent(ev, INSTALL);
      expect(r).toEqual({ ok: true, event: ev });
      if (r.ok) for (const k of ['wifi', 'motion', 'cellSource']) expect(Object.hasOwn(r.event, k)).toBe(false);
    }
  });

  it('R1.2 every case in events-clue-rejects.json is rejected with its code', () => {
    expect(rejects.cases.length).toBeGreaterThan(10);
    for (const c of rejects.cases) {
      const ev = { ...BASES[c.base], ...c.set };
      expect(validateEvent(ev, INSTALL), JSON.stringify(c)).toEqual({ ok: false, code: c.code });
    }
  });
});

describe('ADR 0064 clue validation', () => {
  it('I8_strict_schema: every enum value of wifi and motion is accepted on UNPLUG and BATTERY_FULL, alone or together', () => {
    for (const base of [unplug, batteryFull]) {
      for (const wifi of [undefined, ...WIFI_CLUES]) {
        for (const motion of [undefined, ...MOTION_CLUES]) {
          const ev: Record<string, unknown> = { ...base };
          if (wifi) ev.wifi = wifi;
          if (motion) ev.motion = motion;
          expect(validateEvent(ev, INSTALL)).toEqual({ ok: true, event: ev });
        }
      }
    }
  });

  it('I8_strict_schema: cellSource HERE and SPOT are accepted on all seven event types', () => {
    for (const base of Object.values(BASES)) {
      for (const cellSource of CELL_SOURCES) {
        const ev = { ...base, cellSource };
        expect(validateEvent(ev, INSTALL)).toEqual({ ok: true, event: ev });
      }
    }
  });

  it('I8_strict_schema: any value outside the enums is BAD_FIELD (permanent), whatever its type', () => {
    fc.assert(
      fc.property(
        fc.constantFrom(['wifi', WIFI_CLUES] as const, ['motion', MOTION_CLUES] as const, ['cellSource', CELL_SOURCES] as const),
        fc.constantFrom(unplug, batteryFull),
        fc.jsonValue(),
        ([key, allowed], base, value) => {
          if (typeof value === 'string' && (allowed as readonly string[]).includes(value)) return;
          expect(validateEvent({ ...base, [key]: value }, INSTALL)).toEqual({ ok: false, code: 'BAD_FIELD' });
        },
      ),
      { numRuns: NUM_RUNS },
    );
  });

  it('I8_strict_schema: wifi and motion on ARMED, DISARMED, REPLUG, LABEL or REPORT are UNKNOWN_FIELD, even with a valid value', () => {
    for (const type of ['ARMED', 'DISARMED', 'REPLUG', 'LABEL', 'REPORT']) {
      for (const [key, value] of [
        ['wifi', 'DROPPED'],
        ['motion', 'STILL'],
      ]) {
        expect(validateEvent({ ...BASES[type], [key]: value }, INSTALL)).toEqual({ ok: false, code: 'UNKNOWN_FIELD' });
      }
    }
  });

  it('I8_strict_schema: a validated event never gains a clue it was not sent, and keeps the ones it was', () => {
    fc.assert(
      fc.property(validEventArb(), (ev) => {
        const r = validateEvent(ev, INSTALL);
        expect(r.ok).toBe(true);
        if (!r.ok) return;
        for (const k of ['wifi', 'motion', 'cellSource'] as const) {
          expect(Object.hasOwn(r.event, k)).toBe(Object.hasOwn(ev, k));
          if (Object.hasOwn(ev, k)) expect((r.event as unknown as Record<string, unknown>)[k]).toBe((ev as unknown as Record<string, unknown>)[k]);
        }
      }),
      { numRuns: NUM_RUNS },
    );
  });
});
