// Worker request handlers (event-ingest task 4 and 9). Stateless: authenticate, validate, compute event time, group by
// res-7 parent, make one area call per parent, assemble results. No detection logic (R7.4), no IP or user agent kept (R2.4).
// Dependencies are injected so Vitest runs this without the Workers runtime.
import {
  type DeleteRequest,
  type EventResult,
  type EventsResponse,
  type FollowRequest,
  type FollowResult,
  type DeviceDay,
  type FieldDump,
  HEARTBEAT_ON_BATTERY,
  isPermanent,
  parseDeleteRequest,
  parseDeviceDay,
  parseEventsRequest,
  parseFollowRequest,
  parseUnfollowRequest,
  type RegisterResponse,
  type RejectCode,
  res7Parent,
  validateEvent,
  type WireEvent,
} from '@outage/shared';
import { type AreaEvent, type AreaIngestInput, type AreaResponse, clues } from '../area/core.ts';
import type { RemovalRequest } from '../area/members.ts';
import type { Tunables } from '../../config.ts';
import { eventTimeMs } from './eventtime.ts';
import type { RegisterLimiter } from './limiter.ts';
import { DAY_PATTERN, dayAcceptable } from '../telemetry/core.ts';
import { mintInstallId, mintToken, verifyToken } from './token.ts';

export interface AreaGateway {
  ingest(parent: string, input: AreaIngestInput): Promise<AreaResponse>;
  deleteInstall(parent: string, installId: string): Promise<number>;
}
/** Subscriptions live in the area actor of the followed cell's res-7 parent (alerts-and-light-alarm design 5.1). */
export interface AlertsGateway {
  /** 'limit' when the install already follows MAX_FOLLOWS_PER_INSTALL other cells in that actor (ADR 0064). */
  follow(parent: string, request: FollowRequest): Promise<FollowResult>;
  unfollow(parent: string, installId: string, cell: string): Promise<void>;
}
export interface RegistryGateway {
  isRevoked(installId: string): Promise<boolean>;
  revoke(installId: string): Promise<void>;
  stats(): Promise<unknown>;
}
/** Field telemetry (field-telemetry task 5): device-day uploads, delete-my-data, and the admin read. */
export interface TelemetryGateway {
  putDay(day: DeviceDay): Promise<void>;
  deleteInstall(installId: string): Promise<number>;
  field(day: string): Promise<FieldDump | null>;
}
export interface Deps {
  secret: string | undefined;
  /** FIELD_READ_TOKEN: protects GET /v1/admin/field/:day. Unset means the endpoint is off. */
  fieldToken?: string | undefined;
  telemetry: TelemetryGateway;
  /** Per-install upload budget for POST /v1/telemetry (R3.3); keyed by install ID, memory only. */
  telemetryLimiter: RegisterLimiter;
  now(): number;
  randomBytes(n: number): Uint8Array;
  /** An opaque, already-hashed key for the register limit. Must not be logged or stored. */
  sourceKey(req: Request): Promise<string> | string;
  limiter: RegisterLimiter;
  area: AreaGateway;
  alerts: AlertsGateway;
  /** Per-install budget for follow and unfollow (design 5.4); keyed by install ID, memory only. */
  followLimiter: RegisterLimiter;
  registry: RegistryGateway;
  cfg: Tunables;
}

const JSON_HEADERS = { 'content-type': 'application/json', 'cache-control': 'no-store' };

function json(status: number, body: unknown, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { ...JSON_HEADERS, ...extra } });
}
const fail = (status: number, error: string, extra: Record<string, string> = {}) => json(status, { error }, extra);
const retryHeader = (ms: number) => ({ 'retry-after': String(Math.max(1, Math.ceil(ms / 1000))) });

export async function handleRequest(req: Request, deps: Deps): Promise<Response> {
  const { pathname } = new URL(req.url);
  if (pathname.startsWith(ADMIN_FIELD_PREFIX)) return adminRoute(req, deps, pathname.slice(ADMIN_FIELD_PREFIX.length));
  const route = ROUTES[pathname];
  if (!route) return fail(404, 'not_found');
  if (req.method !== route.method) return fail(405, 'method_not_allowed', { allow: route.method });
  if (route.needsSecret && !deps.secret) return fail(500, 'server_not_configured'); // no value is ever printed
  try {
    return await route.handler(req, deps);
  } catch {
    return fail(503, 'unavailable'); // e.g. the registry did not answer: transient for the Uploader, and nothing is processed
  }
}

// ---- body reading ----------------------------------------------------------------------------------------------

/** Read at most `max` bytes, stopping early on an oversize body. Returns null when over the limit. */
async function readLimited(req: Request, max: number): Promise<string | null> {
  const declared = Number(req.headers.get('content-length'));
  if (Number.isFinite(declared) && declared > max) return null;
  if (!req.body) return '';
  const reader = req.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > max) {
      await reader.cancel();
      return null;
    }
    chunks.push(value);
  }
  const all = new Uint8Array(total);
  let off = 0;
  for (const c of chunks) {
    all.set(c, off);
    off += c.byteLength;
  }
  return new TextDecoder().decode(all);
}

type Body = { ok: true; value: unknown } | { ok: false; res: Response };
async function readJson(req: Request, deps: Deps): Promise<Body> {
  const text = await readLimited(req, deps.cfg.MAX_BODY_BYTES);
  if (text === null) return { ok: false, res: fail(413, 'body_too_large') };
  try {
    return { ok: true, value: JSON.parse(text) };
  } catch {
    return { ok: false, res: fail(400, 'bad_json') };
  }
}

function bearer(req: Request): string {
  const h = req.headers.get('authorization') ?? '';
  return h.startsWith('Bearer ') ? h.slice(7) : '';
}

// ---- POST /v1/register -----------------------------------------------------------------------------------------

async function register(req: Request, deps: Deps): Promise<Response> {
  const now = deps.now();
  const key = await deps.sourceKey(req);
  const verdict = deps.limiter.allow(key, now);
  if (!verdict.ok) return fail(429, 'rate_limited', retryHeader(verdict.retryAfterMs));
  const installId = mintInstallId(deps.randomBytes(16));
  const token = await mintToken(deps.secret as string, installId); // nothing is stored (R2.2)
  const body: RegisterResponse = { installId, token };
  return json(200, body);
}

// ---- POST /v1/events -------------------------------------------------------------------------------------------

const rejected = (seq: number, code: RejectCode): EventResult => ({
  seq,
  status: 'rejected',
  code,
  permanent: isPermanent(code),
});

function toAreaEvent(ev: WireEvent, receiveTimeMs: number): AreaEvent {
  // R3.2: event time from the Worker clock and the monotonic elapsed value. `elapsedMs` goes no further (R3.3).
  const base = {
    installId: ev.installId,
    seq: ev.seq,
    type: ev.type,
    cell: ev.cell,
    eventTimeMs: eventTimeMs(receiveTimeMs, ev.elapsedMs),
    confidence: ev.confidence,
  };
  if (ev.type === 'LABEL') return { ...base, schedulingDelayMs: null, refSeq: ev.refSeq, answer: ev.answer };
  // Legacy APKs (removed Home Watch, ADR 0055) send this heartbeat on battery. The area actor accepts it as proof of life
  // only, so those phones neither retry it nor log a state change.
  if (ev.type === 'DISARMED' && ev.reason === HEARTBEAT_ON_BATTERY) return { ...base, schedulingDelayMs: null, reason: ev.reason };
  if (ev.type === 'REPORT') return { ...base, schedulingDelayMs: null };
  // ADR 0064: the phone clues travel on to the engine; `cellSource` stops here (it never leaves the Worker edge).
  return { ...base, schedulingDelayMs: ev.schedulingDelayMs ?? null, ...clues(ev) };
}

/**
 * area-cells R5.3 inside one request (ADR 0064). `cell` is where the phone was charging, so one upload can hold events
 * from two res-7 parents (a backlog sent after charging at home, then at work). Each parent whose newest event in the
 * request is older than the request's newest event is asked to forget the install, after its own events. Same order as
 * membership: event time, then the larger cell. Reports never move membership, so they are left out.
 */
export function movesInRequest(groups: ReadonlyMap<string, { events: readonly AreaEvent[] }>): Map<string, RemovalRequest> {
  const out = new Map<string, RemovalRequest>();
  const newestIn = new Map<string, AreaEvent>();
  let newest: { parent: string; ev: AreaEvent } | null = null;
  const later = (a: AreaEvent, b: AreaEvent) => a.eventTimeMs > b.eventTimeMs || (a.eventTimeMs === b.eventTimeMs && a.cell > b.cell);
  for (const [parent, g] of groups) {
    for (const ev of g.events) {
      if (ev.type === 'REPORT') continue;
      const cur = newestIn.get(parent);
      if (!cur || later(ev, cur)) newestIn.set(parent, ev);
      if (!newest || later(ev, newest.ev)) newest = { parent, ev };
    }
  }
  if (!newest) return out;
  for (const [parent, ev] of newestIn) {
    if (parent === newest.parent) continue;
    out.set(parent, { installId: ev.installId, oldCell: ev.cell, timeMs: newest.ev.eventTimeMs, seq: newest.ev.seq });
  }
  return out;
}

async function events(req: Request, deps: Deps): Promise<Response> {
  const receiveTimeMs = deps.now(); // R3.1: one receive time for the whole request
  const body = await readJson(req, deps);
  if (!body.ok) return body.res;
  const parsed = parseEventsRequest(body.value, deps.cfg.MAX_BATCH_EVENTS);
  if (!parsed.ok) return parsed.reason === 'TOO_MANY_EVENTS' ? fail(413, 'too_many_events') : fail(400, 'malformed');
  const { installId } = parsed;
  if (!(await authorized(req, installId, deps, true))) return fail(401, 'unauthorized'); // R2.3: whole request

  const results: EventResult[] = new Array(parsed.events.length);
  const groups = new Map<string, { idx: number[]; events: AreaEvent[] }>();
  parsed.events.forEach((raw, i) => {
    const v = validateEvent(raw, installId, deps.cfg.MAX_ELAPSED_MS);
    if (!v.ok) {
      const seq = (raw as { seq?: unknown } | null)?.seq;
      results[i] = rejected(typeof seq === 'number' && Number.isSafeInteger(seq) ? seq : -1, v.code);
      return;
    }
    const parent = res7Parent(v.event.cell); // R7.1: route by the parent of the event's own cell
    const g = groups.get(parent) ?? { idx: [], events: [] };
    g.idx.push(i);
    g.events.push(toAreaEvent(v.event, receiveTimeMs));
    groups.set(parent, g);
  });

  let retryAfterMs = 0;
  const moves = movesInRequest(groups);
  // R7.2: one actor call per parent. A failing actor affects only its own events (R8.2).
  await Promise.all(
    [...groups].map(async ([parent, g]) => {
      let res: AreaResponse | undefined;
      const removal = moves.get(parent);
      try {
        res = await deps.area.ingest(parent, { parent, receiveTimeMs, events: g.events, ...(removal ? { removals: [removal] } : {}) });
        if (res.results.length !== g.events.length) res = undefined;
      } catch {
        res = undefined;
      }
      g.idx.forEach((i, k) => {
        const seq = g.events[k].seq;
        const r = res?.results[k];
        if (!r) results[i] = rejected(seq, 'UNAVAILABLE');
        else if (r.status === 'rejected') results[i] = rejected(seq, r.code ?? 'UNAVAILABLE');
        else results[i] = { seq, status: r.status };
      });
      retryAfterMs = Math.max(retryAfterMs, res?.retryAfterMs ?? 0);
    }),
  );

  const out: EventsResponse = retryAfterMs > 0 ? { results, retryAfterMs } : { results };
  // R6.2: HTTP 429 with a retry hint when nothing at all got through because of the rate limit.
  const allLimited = results.length > 0 && results.every((r) => r.code === 'RATE_LIMITED');
  return allLimited ? json(429, out, retryHeader(retryAfterMs)) : json(200, out);
}

async function authorized(req: Request, installId: string, deps: Deps, checkRevoked: boolean): Promise<boolean> {
  const token = bearer(req);
  if (!(await verifyToken(deps.secret as string, installId, token))) return false;
  if (checkRevoked && (await deps.registry.isRevoked(installId))) return false; // R10.2, R12.2
  return true;
}

// ---- POST /v1/delete -------------------------------------------------------------------------------------------

async function deleteData(req: Request, deps: Deps): Promise<Response> {
  const body = await readJson(req, deps);
  if (!body.ok) return body.res;
  const parsed = parseDeleteRequest(body.value, deps.cfg.MAX_DELETE_CELLS);
  if (!parsed.ok) return fail(400, 'malformed');
  const { installId, cells }: DeleteRequest = parsed;
  // A revoked token may still delete: if a previous attempt failed half-way, the retry must be able to finish (ADR 0003 addendum).
  if (!(await authorized(req, installId, deps, false))) return fail(401, 'unauthorized');
  await deps.registry.revoke(installId); // first, so late uploads stop before the rows go
  const parents = [...new Set(cells.map(res7Parent))];
  let rows = 0;
  try {
    const [counts, telemetryRows] = await Promise.all([
      Promise.all(parents.map((p) => deps.area.deleteInstall(p, installId))),
      deps.telemetry.deleteInstall(installId), // device-day rows keyed by the install ID (field-telemetry R1.4)
    ]);
    rows = counts.reduce((a, b) => a + b, 0) + telemetryRows;
  } catch {
    return fail(502, 'delete_incomplete'); // the phone retries; the token is revoked but still accepted here
  }
  return json(200, { deleted: true, areas: parents.length, rows });
}

// ---- POST /v1/telemetry ----------------------------------------------------------------------------------------

async function telemetry(req: Request, deps: Deps): Promise<Response> {
  const body = await readJson(req, deps);
  if (!body.ok) return body.res;
  const parsed = parseDeviceDay(body.value); // R3.4: any field outside the schema is rejected; R2.3: at most 8 KiB
  if (!parsed.ok) {
    if (parsed.code === 'TOO_LARGE') return fail(413, 'body_too_large');
    return json(400, { error: 'malformed', code: parsed.code, ...(parsed.path ? { path: parsed.path } : {}) });
  }
  const d = parsed.value;
  if (!(await authorized(req, d.installId, deps, true))) return fail(401, 'unauthorized'); // revoked installs upload nothing
  const now = deps.now();
  if (!dayAcceptable(d.day, now, deps.cfg.TELEMETRY_RETENTION_MS)) return fail(400, 'bad_day');
  // A repeated upload is answered as accepted (R3.1). Only a flood from one install is limited (R3.3).
  const verdict = deps.telemetryLimiter.allow(d.installId, now);
  if (!verdict.ok) return fail(429, 'rate_limited', retryHeader(verdict.retryAfterMs));
  await deps.telemetry.putDay(d);
  return json(200, { status: 'accepted' });
}

// ---- POST /v1/follow, /v1/unfollow (alerts-and-light-alarm design 5.4, R6.1, R6.2, R8.5) ---------------------------------

async function follow(req: Request, deps: Deps): Promise<Response> {
  const body = await readJson(req, deps);
  if (!body.ok) return body.res;
  const parsed = parseFollowRequest(body.value); // strict: no extra field, a bad token or window is rejected, nothing stored
  if (!parsed.ok) return fail(400, 'malformed');
  const r = parsed.value;
  if (!(await authorized(req, r.installId, deps, true))) return fail(401, 'unauthorized');
  const verdict = deps.followLimiter.allow(r.installId, deps.now());
  if (!verdict.ok) return fail(429, 'rate_limited', retryHeader(verdict.retryAfterMs));
  // Following before coverage is allowed; pushes still need a public status.
  const result = await deps.alerts.follow(res7Parent(r.cell), r);
  if (result === 'limit') return fail(409, 'follow_limit'); // permanent until the phone unfollows a place
  return json(200, { following: true });
}

async function unfollow(req: Request, deps: Deps): Promise<Response> {
  const body = await readJson(req, deps);
  if (!body.ok) return body.res;
  const parsed = parseUnfollowRequest(body.value);
  if (!parsed.ok) return fail(400, 'malformed');
  const r = parsed.value;
  if (!(await authorized(req, r.installId, deps, true))) return fail(401, 'unauthorized');
  const verdict = deps.followLimiter.allow(r.installId, deps.now());
  if (!verdict.ok) return fail(429, 'rate_limited', retryHeader(verdict.retryAfterMs));
  await deps.alerts.unfollow(res7Parent(r.cell), r.installId, r.cell);
  return json(200, { following: false });
}

// ---- GET /v1/admin/field/:day ----------------------------------------------------------------------------------

const ADMIN_FIELD_PREFIX = '/v1/admin/field/';
const sha256 = async (s: string) => new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)));

/** Compares digests of both values, so the comparison time does not depend on where they differ or on the length. */
async function sameSecret(given: string, expected: string): Promise<boolean> {
  const [a, b] = await Promise.all([sha256(given), sha256(expected)]);
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

async function adminRoute(req: Request, deps: Deps, day: string): Promise<Response> {
  if (req.method !== 'GET') return fail(405, 'method_not_allowed', { allow: 'GET' });
  if (!deps.fieldToken) return fail(500, 'server_not_configured'); // no value is ever printed
  const given = bearer(req);
  if (given === '' || !(await sameSecret(given, deps.fieldToken))) return fail(401, 'unauthorized');
  if (!DAY_PATTERN.test(day)) return fail(400, 'bad_day');
  try {
    const dump = await deps.telemetry.field(day);
    return dump ? json(200, dump) : fail(400, 'bad_day');
  } catch {
    return fail(503, 'unavailable');
  }
}

// ---- GET /v1/stats ---------------------------------------------------------------------------------------------

async function stats(_req: Request, deps: Deps): Promise<Response> {
  return json(200, await deps.registry.stats()); // counters only: no install ids, no cells (R13)
}

const ROUTES: Record<string, { method: string; needsSecret: boolean; handler: (r: Request, d: Deps) => Promise<Response> }> = {
  '/v1/register': { method: 'POST', needsSecret: true, handler: register },
  '/v1/events': { method: 'POST', needsSecret: true, handler: events },
  '/v1/delete': { method: 'POST', needsSecret: true, handler: deleteData },
  '/v1/telemetry': { method: 'POST', needsSecret: true, handler: telemetry },
  '/v1/follow': { method: 'POST', needsSecret: true, handler: follow },
  '/v1/unfollow': { method: 'POST', needsSecret: true, handler: unfollow },
  '/v1/stats': { method: 'GET', needsSecret: false, handler: stats },
};
