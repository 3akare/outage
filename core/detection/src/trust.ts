// Phone-clue trust (ADR 0064, R18). Pure. A clue is a small piece of evidence about one drop: a phone that stayed still
// while its charger stopped, or whose Wi-Fi dropped with it, is a little more likely to have seen a power cut than a hand
// pulling the plug. The clue scales that drop's contribution to the window's evidence, inside [floor, ceiling]. It never
// changes k, n or eligibility, so it can move a p-value but never make a window with too few phones reach a level.
import type { EngineEvent } from './types.ts';
import type { Params } from './params.ts';

const WIFI_CODE: Record<string, number> = { DROPPED: 1, STAYED: 2, NONE: 3 };
const MOTION_CODE: Record<string, number> = { STILL: 1, MOVED: 2 };

/** The stored clue code of an event (see StoredEvent), 0 when it carries none. */
export function clueCode(e: Pick<EngineEvent, 'wifi' | 'motion'>): number {
  const w = e.wifi === undefined ? 0 : (WIFI_CODE[e.wifi] ?? 0);
  const m = e.motion === undefined ? 0 : (MOTION_CODE[e.motion] ?? 0);
  return w + 4 * m;
}

/** Combined multiplier of a stored clue code: clamp(motion x wifi, floor, ceiling). Exactly 1 for code 0. */
export function trustOf(code: number, params: Params): number {
  if (code === 0) return 1;
  const t = params.trust;
  const w = code % 4;
  const m = (code - w) / 4;
  const wifi = w === 1 ? t.wifiDropped : w === 2 ? t.wifiStayed : w === 3 ? t.wifiNone : 1;
  const motion = m === 1 ? t.still : m === 2 ? t.moved : 1;
  return Math.min(t.ceiling, Math.max(t.floor, wifi * motion));
}
