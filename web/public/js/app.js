// The Outage app in the browser (ADR 0054). Simulated data only: the city file (/demo-city.json) and the replay of one
// blackout built by the real detection engine (/api/v1/public/judge/replay). No storage, no cookies, no tracking.
// Four tabs: Now (one giant answer for your spot), Map (MapLibre over OpenFreeMap, map.js), Insights and Settings.
// Nothing waits for a click: from the first frame a live city of about 90,000 simulated phones runs in this page (city.js, ADR 0060),
// and every block of Lagos always has a power state that changes over time. Picking a place and replaying a blackout still work on top of it.
// The simulation runs on any place in Lagos: all 20 local governments, 376 wards and 4,968 blocks (places.js, ADR 0060).
import { buildCity } from './city.js';
import { duration } from './data.js';
import { areaCardHtml, insightsHtml } from './insights.js';
import { cellCentre, createMap } from './map.js';
import { buildPlaces, targetBlocks } from './places.js';

const $ = (id) => document.getElementById(id);
const QA = (s, r = document) => [...r.querySelectorAll(s)];
const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
const ICON = JSON.parse($('icons')?.textContent ?? '{}');

const WORDS = {
  NORMAL: 'Power is on',
  POSSIBLE: 'Power may be out',
  CONFIRMED: 'Power is out',
  RESTORED: 'Power is back',
  NO_DATA: 'Not enough phones here yet',
};
const SHORT = { NORMAL: 'On', POSSIBLE: 'Maybe', CONFIRMED: 'Out', RESTORED: 'Back', NO_DATA: 'No data' };
const RANK = { CONFIRMED: 4, POSSIBLE: 3, RESTORED: 2, NORMAL: 1, NO_DATA: 0 };
const app = $('app');
const wide = () => window.matchMedia('(min-width: 900px)').matches;

let toastT = 0;
function toast(t) {
  const s = $('toast');
  s.textContent = t;
  s.classList.add('on');
  clearTimeout(toastT);
  toastT = setTimeout(() => s.classList.remove('on'), 3600);
}
let notifT = 0;
function notify(t, b) {
  $('notift').textContent = t;
  $('notifb').textContent = b;
  const n = $('notif');
  n.classList.add('on');
  n.setAttribute('aria-hidden', 'false');
  clearTimeout(notifT);
  notifT = setTimeout(() => {
    n.classList.remove('on');
    n.setAttribute('aria-hidden', 'true');
  }, 5000);
}

const places = buildPlaces(await fetch('/lagos-sim.json').then((r) => r.json()));
const city = { cells: places.cells };
const AREA_OF = Object.fromEntries(city.cells.map((c) => [c.id, c.area]));
const AREAS = places.areas;
const CELL = places.byId;
/* The live city: every block has a state from the first frame (city.js). The clock is the real one, in minutes since 1970. */
const sim = buildCity(places);
let skipMin = 0; // only the visual check moves the clock (window.__outageLive.skip)
const nowMin = () => Date.now() / 60000 + skipMin;
{
  const first = sim.states(nowMin());
  city.cells.forEach((c, i) => {
    c.state = first[i];
  });
}
// The place the blackout is simulated on (the rest of Lagos keeps its made-up colours): { slug, cell } and its blocks, the spot first. Null until one is chosen.
let target = null;
let blocks = [];
let SPOT = null;
let SPOT_LL = null;
const targetName = () => (target ? AREAS[target.slug].name : '');

/* ---- Map ---- */
const M = createMap($('map'), city, { fitPadding: 8 });
let spotSet = false;

function padding() {
  const sheet = $('sheet');
  const open = !sheet.hidden;
  if (wide()) return { left: open && app.dataset.tab === 'map' ? 440 : 40, top: 90, right: 40, bottom: 40 };
  return { left: 8, right: 8, top: 90, bottom: open ? Math.min(window.innerHeight * 0.55, sheet.getBoundingClientRect().height) + 24 : 80 };
}
// Keep Lagos filling the map whenever the map changes size (tab switch, window resize, phone turned) until the person
// moves the map themselves or a place is chosen.
let moved = false;
for (const ev of ['dragstart', 'zoomstart', 'rotatestart'])
  M.map.on(ev, (e) => {
    if (e.originalEvent) moved = true;
  });
M.map.on('resize', () => {
  if (!spotSet && !moved) M.showLagos(0, padding());
});
const flyTo = (ll, zoom, ms = 1800) => M.flyTo(ll, zoom, ms, padding());
$('zin').onclick = () => M.map.zoomIn();
$('zout').onclick = () => M.map.zoomOut();
$('myloc').onclick = () => {
  if (!spotSet) {
    toast('Choose a place first: pick one below, or tap any block on the map.');
    M.showLagos(1500, padding());
    return;
  }
  flyTo(SPOT_LL, 14);
};

/* ---- State of the city ---- */
const state = M.states();
let override = new Set(); // blocks the replay is driving right now: the live city leaves them alone
function setStates(next) {
  Object.assign(state, next);
  M.setStates(next);
  refreshNowLive();
  if (current) renderArea(current);
}
const fmt = (n) => n.toLocaleString('en-GB');
let liveNow = sim.live(nowMin(), city.cells.map((c) => c.state));
/** The counter at the top of the map and the Now tab. */
function updateLive() {
  const l = liveNow;
  for (const el of QA('[data-live]')) {
    const k = el.getAttribute('data-live');
    el.textContent =
      k === 'phones' ? fmt(l.phones) : k === 'out' ? `${fmt(l.blocksOut)} of ${fmt(l.blocks)} blocks out` : k === 'off' ? `${fmt(l.phonesOut)} phones without power` : k === 'lgas' ? `${l.lgasOut} of 20 local governments` : '';
  }
}
/** One beat of the city: work out every block's state for this minute and repaint only the blocks that changed. */
function liveTick() {
  const t = nowMin();
  const next = sim.states(t);
  const diff = {};
  let changed = 0;
  city.cells.forEach((c, i) => {
    if (!override.has(c.id) && state[c.id] !== next[i]) {
      diff[c.id] = next[i];
      changed++;
    }
  });
  if (changed) {
    Object.assign(state, diff);
    M.setStates(diff);
  }
  liveNow = sim.live(t, city.cells.map((c) => state[c.id]));
  updateLive();
  if (!running && !override.size) liveSpot();
  if (changed) {
    refreshNowLive();
    if (current) renderArea(current);
  }
  if (app.dataset.tab === 'insights' && !insAge(t) && document.activeElement?.tagName !== 'SELECT') renderInsights();
}
setInterval(liveTick, 4000);
// A handle for the visual check (web/visual/check.mjs): the blocks' states, and a way to move the clock on by minutes.
window.__outageLive = {
  states: () => ({ ...state }),
  skip(min) {
    skipMin = min;
    liveTick();
  },
};
document.addEventListener('visibilitychange', () => {
  if (!document.hidden) liveTick();
});
function areaCounts(slug) {
  const n = { NORMAL: 0, POSSIBLE: 0, CONFIRMED: 0, RESTORED: 0, NO_DATA: 0 };
  for (const c of AREAS[slug].cells) n[state[c]] += 1;
  return n;
}
function worst(slug) {
  let w = 'NO_DATA';
  for (const c of AREAS[slug].cells) if (RANK[state[c]] > RANK[w]) w = state[c];
  return w;
}
function areaLine(slug) {
  const n = areaCounts(slug);
  const total = AREAS[slug].cells.length;
  if (n.CONFIRMED) return `${n.CONFIRMED} of ${total} blocks out`;
  if (n.POSSIBLE) return `${n.POSSIBLE} of ${total} blocks may be out`;
  if (n.RESTORED) return `Back in ${n.RESTORED} of ${total} blocks`;
  return n.NO_DATA === total ? 'No data yet' : `On in ${n.NORMAL} of ${total} blocks`;
}

/* ---- Now: the one answer for your spot ---- */
const nowBody = $('nowbody');
const track = (step) =>
  `<ol class="track" aria-hidden="true">${['On', 'Maybe', 'Out', 'Back'].map((t, i) => `<li class="${i <= step ? 'done' : ''}">${t}</li>`).join('')}</ol>`;
let spotView = { s: 'NORMAL', sub: '', step: 0, since: null };
let simNow = null; // the replay's clock, in ms
function forLine() {
  if (spotView.since === null || simNow === null) return spotView.s === 'NO_DATA' ? 'Waiting for the simulation' : 'Right now';
  const min = Math.round((simNow - spotView.since) / 60000);
  return min < 1 ? 'Just now' : `For ${duration(min)}`;
}
function spotCard() {
  if (!spotSet) {
    return (
      '<div class="status unset" id="spotcard" data-state="NO_DATA"><div class="status-top">' +
      `<span class="glyph">${ICON.place}</span><p class="status-word">Choose a place</p></div>` +
      '<div class="status-body"><p class="sub">Lagos is running live below. Pick any local government, ward or block, or tap a block on the map, to see how its power is doing.</p></div></div>'
    );
  }
  return (
    `<div class="status" id="spotcard" data-state="${spotView.s}" aria-live="polite"><div class="status-top">` +
    `<span class="glyph">${ICON.logo}</span><p class="status-word">${WORDS[spotView.s]}</p><p class="status-for">${esc(forLine())}</p></div>` +
    `<div class="status-body"><p class="sub">${esc(spotView.sub)}</p>${track(spotView.step)}` +
    `<button type="button" class="btn lg block" id="go"${R && !running ? '' : ' disabled'}>${running ? 'Replaying…' : 'Replay a blackout here'}</button></div></div>`
  );
}
/* The picker: local government, then ward, then block. Every one of them is an option. */
const pick3 = { lga: '', ward: '', cell: '' };
function pickerHtml() {
  const lgas = places.lgas.map((a) => `<option value="${a.slug}"${a.slug === pick3.lga ? ' selected' : ''}>${esc(a.name)}</option>`).join('');
  const ws = pick3.lga ? places.wardsOf(pick3.lga) : [];
  const wards = ws.map((a) => `<option value="${a.slug}"${a.slug === pick3.ward ? ' selected' : ''}>${esc(a.name.split(',')[0])}</option>`).join('');
  const cs = pick3.ward ? AREAS[pick3.ward].cells : [];
  const blocksOpt = cs.map((id, i) => `<option value="${id}"${id === pick3.cell ? ' selected' : ''}>Block ${i + 1} of ${cs.length}</option>`).join('');
  return (
    '<h2 class="sec">Where to simulate</h2><div class="card picker">' +
    `<label class="field"><span>Local government (${places.lgas.length})</span><select id="plga"><option value="">Choose one</option>${lgas}</select></label>` +
    `<label class="field"><span>Ward${pick3.lga ? ` (${ws.length})` : ''}</span><select id="pward"${pick3.lga ? '' : ' disabled'}><option value="">Whole local government</option>${wards}</select></label>` +
    `<label class="field"><span>Block${pick3.ward ? ` (${cs.length})` : ''}</span><select id="pcell"${pick3.ward ? '' : ' disabled'}><option value="">Whole ward</option>${blocksOpt}</select></label>` +
    `<button type="button" class="btn primary lg block" id="usepick"${pick3.lga ? '' : ' disabled'}>Use this place</button></div>`
  );
}
function bindPicker() {
  const redraw = (focus) => {
    $('picker').innerHTML = pickerHtml();
    bindPicker();
    $(focus)?.focus();
  };
  $('plga').onchange = (e) => {
    Object.assign(pick3, { lga: e.target.value, ward: '', cell: '' });
    redraw('plga');
  };
  $('pward').onchange = (e) => {
    Object.assign(pick3, { ward: e.target.value, cell: '' });
    redraw('pward');
  };
  $('pcell').onchange = (e) => {
    pick3.cell = e.target.value;
    redraw('pcell');
  };
  $('usepick').onclick = () => setTarget(pick3.ward || pick3.lga, pick3.cell || null);
}
function nearbyRows() {
  return places.lgas
    .slice()
    .sort((a, b) => RANK[worst(b.slug)] - RANK[worst(a.slug)] || a.name.localeCompare(b.name))
    .map((a) => {
      const w = worst(a.slug);
      return `<li><button type="button" class="row" data-area="${a.slug}"><span class="txt"><b>${esc(a.name)}</b><span>${esc(areaLine(a.slug))}</span></span><span class="val word" data-state="${w}">${SHORT[w]}</span>${ICON.chevron}</button></li>`;
    })
    .join('');
}
let whyLines = null;
let alarmOn = true;
const liveCard = () =>
  '<div class="card livecard"><p class="live-top"><span class="pulse" aria-hidden="true"></span>Live, simulated</p>' +
  '<p class="live-big"><b data-live="phones"></b> phones watching Lagos</p>' +
  '<p class="live-sub"><span data-live="out"></span> <span class="dot">·</span> <span data-live="off"></span></p></div>';
function happeningRows() {
  const t = nowMin();
  return sim
    .recent(t, 6)
    .map((r) => {
      const a = AREAS[r.ward];
      const word = r.type === 'out' ? 'Power is out' : 'Power is back';
      const ago = r.ago < 1 ? 'just now' : `${duration(Math.round(r.ago))} ago`;
      return `<li><button type="button" class="row" data-area="${r.ward}"><span class="txt"><b>${esc(a.name.split(',').slice(-1)[0].trim())}: ${word}</b><span>${esc(a.name.split(',')[0])}, ${r.blocks} block${r.blocks === 1 ? '' : 's'}, ${ago}</span></span><span class="val word" data-state="${r.type === 'out' ? 'CONFIRMED' : 'RESTORED'}">${r.type === 'out' ? 'Out' : 'Back'}</span>${ICON.chevron}</button></li>`;
    })
    .join('');
}
function renderNow() {
  nowBody.innerHTML =
    `<header class="head"><div><p class="over">${spotSet ? 'Your place' : 'Lagos right now'}</p><h1>${spotSet ? esc(targetName()) : 'Outage'}</h1></div><span class="tag">Simulated</span></header>` +
    spotCard() +
    `<div id="picker">${pickerHtml()}</div>` +
    `<div class="card why" id="why"${whyLines ? '' : ' hidden'}><h2>How sure is Outage?</h2><ul id="whylist">${(whyLines ?? []).map((t) => `<li>${esc(t)}</li>`).join('')}</ul></div>` +
    (spotSet
      ? '<h2 class="sec">Your power</h2><ul class="group tiles">' +
        `<li><button type="button" class="row" id="alarmrow" role="switch" aria-checked="${alarmOn}"><span class="tile red">${ICON.alarm}</span><span class="txt"><b>Light Alarm</b><span>Rings when power comes back</span></span><span class="switch"></span></button></li></ul>`
      : '') +
    '<h2 class="sec">Happening now</h2><ul class="group" id="happening">' + happeningRows() + '</ul>' +
    `<h2 class="sec">Local governments</h2><ul class="group" id="arealist">${nearbyRows()}</ul>` +
    `<ul class="group cards" id="maprow"><li><button type="button" class="row" data-goto="map"><span class="tile blue">${ICON.map}</span><span class="txt"><b>Open the map</b><span>Every block, coloured by power</span></span>${ICON.chevron}</button></li></ul>` +
    liveCard() +
    '<p class="foot">Simulated power on real Lagos places: 20 local governments, 376 wards, 4,968 blocks. Map data from OpenStreetMap contributors, tiles by OpenFreeMap.</p>';
  drawn = { spot: spotCard(), list: nearbyRows(), hap: happeningRows() };
  bindNow();
  updateLive();
}
// Re-draw only the parts of the Now tab whose words changed, so a keyboard user's focus is not thrown away every few seconds.
let drawn = { spot: '', list: '', hap: '' };
function refreshNowLive() {
  const card = $('spotcard');
  const spot = spotCard();
  if (card && spot !== drawn.spot) {
    card.outerHTML = spot;
    drawn.spot = spot;
    bindNow();
  }
  const list = $('arealist');
  if (!list) return;
  const rows = nearbyRows();
  const hap = happeningRows();
  if (rows === drawn.list && hap === drawn.hap) return;
  const keep = document.activeElement?.closest?.('#arealist, #happening') ? document.activeElement.getAttribute('data-area') : null;
  const inList = keep ? document.activeElement.closest('#happening') ? 'happening' : 'arealist' : null;
  list.innerHTML = rows;
  if ($('happening')) $('happening').innerHTML = hap;
  drawn.list = rows;
  drawn.hap = hap;
  bindNow();
  if (keep) $(inList)?.querySelector(`[data-area="${keep}"]`)?.focus();
}
function bindNow() {
  for (const b of QA('[data-area]', nowBody)) b.onclick = () => openArea(b.getAttribute('data-area'));
  for (const b of QA('[data-goto]', nowBody)) b.onclick = () => tab(b.getAttribute('data-goto'));
  const go = $('go');
  if (go) go.onclick = start;
  bindPicker();
  const al = $('alarmrow');
  if (al)
    al.onclick = () => {
      alarmOn = !alarmOn;
      al.setAttribute('aria-checked', String(alarmOn));
      toast(alarmOn ? 'Light Alarm on. It rings when power comes back.' : 'Light Alarm off.');
    };
}

/* ---- Map tab: an area's sheet ---- */
const sheet = $('sheet');
const sheetBody = $('sheetbody');
let current = null; // the open area's slug
const followed = {};
function openArea(slug, fly = true) {
  current = slug;
  if (app.dataset.tab !== 'map') tab('map');
  renderArea(slug);
  sheet.hidden = false;
  const a = AREAS[slug];
  if (fly) setTimeout(() => flyTo([a.lng, a.lat], a.kind === 'lga' ? 11.4 : 13.2, 1200), 60);
}
function closeArea() {
  current = null;
  sheet.hidden = true;
  M.select(null);
}
$('grab').onclick = closeArea;
function renderArea(slug) {
  const a = AREAS[slug];
  const w = worst(slug);
  const n = areaCounts(slug);
  const keep = sheet.scrollTop;
  const kids =
    a.kind === 'lga'
      ? `<h2 class="sec">Wards (${places.wardsOf(slug).length})</h2><ul class="group">${places
          .wardsOf(slug)
          .map((x) => `<li><button type="button" class="row" data-area="${x.slug}"><span class="txt"><b>${esc(x.name.split(',')[0])}</b><span>${esc(areaLine(x.slug))}</span></span>${ICON.chevron}</button></li>`)
          .join('')}</ul>`
      : `<h2 class="sec">Blocks (${a.cells.length})</h2><ul class="group">${a.cells
          .map((id, i) => `<li><button type="button" class="row" data-cell="${id}"><span class="txt"><b>Block ${i + 1}</b><span>Show this block and the ones next to it</span></span><span class="val word" data-state="${state[id]}">${SHORT[state[id]]}</span></button></li>`)
          .join('')}</ul>`;
  sheetBody.innerHTML =
    `<div class="area-head"><div><h2>${esc(a.name)}</h2><p class="sub"><span class="word" data-state="${w}">${WORDS[w]}</span>, ${esc(areaLine(slug).toLowerCase())}</p></div>` +
    `<button type="button" class="icon-btn" id="close" aria-label="Close">${ICON.close}</button></div>` +
    `<div class="counts">${['CONFIRMED', 'POSSIBLE', 'RESTORED', 'NORMAL'].map((k) => `<div data-state="${k}"><b>${n[k]}</b><span>${SHORT[k]}</span></div>`).join('')}</div>` +
    areaCardHtml(insightsOf(slug), slug) +
    `<div class="btns"><button type="button" class="btn" id="simhere"${R && !running ? '' : ' disabled'}>Replay a blackout here</button>` +
    `<button type="button" class="btn" id="follow" aria-pressed="${followed[slug] ? 'true' : 'false'}">${followed[slug] ? `${ICON.check}Following` : `${ICON.notifications}Follow`}</button></div>` +
    kids +
    '<p class="foot">Colours show once 3 or more phones in a block agree.</p>';
  sheet.scrollTop = keep;
  $('close').onclick = closeArea;
  $('simhere').onclick = () => {
    setTarget(slug, null, false);
    start();
  };
  for (const b of QA('[data-area]', sheetBody)) b.onclick = () => openArea(b.getAttribute('data-area'));
  for (const b of QA('[data-insights]', sheetBody)) b.onclick = () => openInsights(b.getAttribute('data-insights'));
  for (const b of QA('[data-cell]', sheetBody))
    b.onclick = () => {
      const id = b.getAttribute('data-cell');
      setTarget(slug, id, false);
      M.select(id);
      flyTo(cellCentre(CELL[id]), 14.5, 900);
    };
  const follow = $('follow');
  follow.onclick = () => {
    const on = follow.getAttribute('aria-pressed') !== 'true';
    followed[slug] = on;
    follow.setAttribute('aria-pressed', String(on));
    follow.innerHTML = on ? `${ICON.check}Following` : `${ICON.notifications}Follow`;
    toast(on ? `You will hear when ${a.name} loses or gets back power.` : 'Not following any more.');
  };
}
M.on('cell', (id) => {
  if (!id) return;
  setTarget(AREA_OF[id], id, false);
  if (current !== AREA_OF[id]) openArea(AREA_OF[id], false);
  else renderArea(current);
  M.select(id);
});

/* ---- Insights: the last 30 days of the live city, for all of Lagos, a local government or a ward ---- */
const ins = { lga: '', ward: '' };
const insCache = new Map(); // slug -> { at, d }: the numbers are worked out once a minute, not every few seconds
const insAge = (t) => {
  const hit = insCache.get(ins.ward || ins.lga);
  return hit && t - hit.at < 1;
};
function insightsOf(slug) {
  const t = nowMin();
  const hit = insCache.get(slug);
  if (hit && t - hit.at < 1) return hit.d;
  const idx = slug ? AREAS[slug].cells.map((id) => sim.indexOf[id]) : city.cells.map((_, i) => i);
  const d = sim.insights(idx, t);
  insCache.set(slug, { at: t, d });
  return d;
}
function insPicker() {
  const lgas = places.lgas.map((a) => `<option value="${a.slug}"${a.slug === ins.lga ? ' selected' : ''}>${esc(a.name)}</option>`).join('');
  const ws = ins.lga ? places.wardsOf(ins.lga) : [];
  const wards = ws.map((a) => `<option value="${a.slug}"${a.slug === ins.ward ? ' selected' : ''}>${esc(a.name.split(',')[0])}</option>`).join('');
  return (
    `<label class="field"><span>Local government</span><select id="ilga"><option value="">All of Lagos</option>${lgas}</select></label>` +
    `<label class="field"><span>Ward${ins.lga ? ` (${ws.length})` : ''}</span><select id="iward"${ins.lga ? '' : ' disabled'}><option value="">Whole local government</option>${wards}</select></label>`
  );
}
function renderInsights() {
  const slug = ins.ward || ins.lga;
  const d = insightsOf(slug);
  const scope = slug ? AREAS[slug] : null;
  const kids = !scope ? places.lgas : scope.kind === 'lga' ? places.wardsOf(slug) : [];
  const rank = kids
    .map((a) => ({ slug: a.slug, name: scope ? a.name.split(',')[0] : a.name, ...(() => {
      const k = insightsOf(a.slug);
      return { score: k.score, avg: k.avgHours };
    })() }))
    .sort((a, b) => b.score - a.score || a.name.localeCompare(b.name));
  const keep = $('insights').scrollTop;
  $('insights').innerHTML = insightsHtml({
    name: scope ? scope.name : 'All of Lagos',
    data: d,
    picker: insPicker(),
    lines: scope ? `Right now: ${areaLine(slug)}.` : `Right now: ${fmt(liveNow.blocksOut)} of ${fmt(liveNow.blocks)} blocks out, ${liveNow.lgasOut} of 20 local governments affected.`,
    rankTitle: scope ? 'Wards, best Light Score first' : 'Local governments, best Light Score first',
    rank,
    blocksWord: 'block',
  });
  $('insights').scrollTop = keep;
  $('ilga').onchange = (e) => {
    Object.assign(ins, { lga: e.target.value, ward: '' });
    renderInsights();
    $('ilga').focus();
  };
  $('iward').onchange = (e) => {
    ins.ward = e.target.value;
    renderInsights();
    $('iward').focus();
  };
  for (const b of QA('[data-insights]', $('insights'))) b.onclick = () => openInsights(b.getAttribute('data-insights'));
}
/** Show the Insights tab for an area (or for all of Lagos with no slug). */
function openInsights(slug = '') {
  const a = AREAS[slug];
  Object.assign(ins, a ? (a.kind === 'lga' ? { lga: slug, ward: '' } : { lga: a.lga, ward: slug }) : { lga: '', ward: '' });
  tab('insights');
  $('insights').scrollTop = 0;
}

/* ---- Search ---- */
const q = $('q');
const sug = $('suggest');
function suggestions() {
  const t = q.value.trim().toLowerCase();
  $('clear').hidden = !t;
  if (!t) {
    sug.hidden = true;
    q.setAttribute('aria-expanded', 'false');
    return [];
  }
  const found = places.search(t);
  const hits = found.slice(0, 60);
  sug.innerHTML = hits.length
    ? hits.map((a, i) => `<li role="option" id="sg${i}" data-area="${a.slug}"><b>${esc(a.name)}</b><span class="word" data-state="${worst(a.slug)}">${a.kind === 'lga' ? 'LGA' : SHORT[worst(a.slug)]}</span></li>`).join('') +
      (found.length > hits.length ? `<li class="none">${found.length - hits.length} more. Type more of the name.</li>` : '')
    : `<li class="none">No local government or ward called “${esc(q.value.trim())}”.</li>`;
  sug.hidden = false;
  q.setAttribute('aria-expanded', 'true');
  for (const li of QA('[data-area]', sug))
    li.onmousedown = (ev) => {
      ev.preventDefault();
      pick(li.getAttribute('data-area'));
    };
  return hits;
}
function pick(slug) {
  q.value = AREAS[slug].name;
  sug.hidden = true;
  $('clear').hidden = false;
  q.blur();
  openArea(slug);
}
q.placeholder = 'Search 20 LGAs and 376 wards';
q.addEventListener('input', suggestions);
q.addEventListener('focus', suggestions);
q.addEventListener('blur', () => setTimeout(() => (sug.hidden = true), 120));
$('searchform').onsubmit = (ev) => {
  ev.preventDefault();
  const hits = suggestions();
  if (hits.length) pick(hits[0].slug);
};
$('clear').onclick = () => {
  q.value = '';
  suggestions();
  closeArea();
  q.focus();
};

/* ---- Replay of one blackout at the spot ---- */
let R = null;
let frames = [];
let first = 0;
let phones = [];
let on = {};
let timer = 0;
let running = false;
let last = 'NORMAL';
const pct = (p) => (p < 0.0001 ? 'under 0.01%' : `${(p * 100).toFixed(p < 0.01 ? 2 : 1)}%`);
const stOf = (f) => (WORDS[f.cells[0]?.state] ? f.cells[0].state : 'NORMAL');
function applyEvents(f) {
  for (const ev of f.events) {
    if (ev.type === 'UNPLUG') on[ev.alias] = false;
    else if (ev.type === 'REPLUG' || ev.type === 'ARMED') on[ev.alias] = true;
  }
}
const offCount = () => phones.filter((p) => !on[p.alias]).length;
function setSpotArea(s) {
  const next = { [SPOT]: s };
  const rest = blocks.slice(1);
  const near = s === 'POSSIBLE' ? Math.min(2, rest.length) : rest.length;
  rest.forEach((id, i) => {
    next[id] = i < near ? s : s === 'POSSIBLE' ? 'NORMAL' : state[id];
  });
  setStates(next);
}
/* Choose the place the blackout runs on: a block (and the ones next door), a ward, or a whole local government. */
function setTarget(slug, cellId = null, fly = true) {
  clearTimeout(timer);
  running = false;
  target = { slug, cell: cellId };
  blocks = targetBlocks(places, slug, cellId);
  SPOT = blocks[0];
  SPOT_LL = cellCentre(CELL[SPOT]);
  spotSet = true;
  override = new Set(); // until a replay starts, the place shows what the live city says
  const a = AREAS[slug];
  Object.assign(pick3, a.kind === 'lga' ? { lga: slug, ward: '', cell: '' } : { lga: a.lga, ward: slug, cell: cellId ?? '' });
  whyLines = null;
  liveSpot(false);
  M.setSpot(SPOT_LL);
  renderNow();
  if (current) renderArea(current);
  if (fly) flyTo(SPOT_LL, a.kind === 'lga' ? 11.4 : cellId ? 14.5 : 13.2, 1400);
  toast(`Showing ${cellId ? 'a block in ' : ''}${a.name}.`);
}
function why(x) {
  whyLines = [
    `${x.k} of ${x.n} watching phones stopped charging within ${Math.round(x.windowMs / 1000)} s.`,
    `Usual rate: ${(x.lambdaPerSec * 3600).toFixed(1)} unplugs an hour. Chance this is luck: ${pct(x.p)}.`,
    ...(x.restore ? [`Power back: ${x.restore.replugs} phones charging again, ${x.restore.quorum} needed.`] : []),
  ];
  const w = $('why');
  if (w) {
    w.hidden = false;
    $('whylist').innerHTML = whyLines.map((t) => `<li>${esc(t)}</li>`).join('');
  }
}
function show(f) {
  const s = stOf(f);
  const o = offCount();
  const n = phones.length;
  simNow = f.tMs;
  const since = s === spotView.s && spotView.since !== null ? spotView.since : f.tMs;
  if (s === 'NORMAL') spotView = { s, step: 0, since, sub: o === 0 ? `${n} of ${n} phones nearby are charging.` : `${o} of ${n} phones stopped charging. Not enough to call it a cut.` };
  else if (s === 'POSSIBLE') spotView = { s, step: 1, since, sub: `${o} of ${n} phones stopped charging within seconds. Checking.` };
  else if (s === 'CONFIRMED') spotView = { s, step: 2, since, sub: `${o} of ${n} phones lost power together. Too many to be luck.` };
  else spotView = { s, step: 3, since, sub: `${n - o} of ${n} phones are charging again.` };
  if (f.explanation) why(f.explanation);
  setSpotArea(s);
  if (s !== last) {
    if (s === 'POSSIBLE') toast(`Phones in ${targetName()} stopped charging. Outage is checking.`);
    if (s === 'CONFIRMED') notify(`Power cut in ${targetName()}`, 'Confirmed by phones at your place. Outage will ring when it is back.');
    if (s === 'RESTORED' && alarmOn) ring();
  }
  last = s;
}
const gap = (a, b) => {
  const g = b.tMs - a.tMs;
  return g > 5000 ? 2600 : Math.min(1100, Math.max(stOf(a) === 'POSSIBLE' ? 900 : 420, g));
};
function run(i) {
  if (i >= frames.length) {
    running = false;
    refreshNowLive();
    const go = $('go');
    if (go) go.textContent = 'Replay again';
    // A few seconds on the last frame, then the place goes back to the live city.
    timer = setTimeout(() => {
      override = new Set();
      toast('Back to the live city.');
      liveTick();
    }, 6000);
    return;
  }
  applyEvents(frames[i]);
  show(frames[i]);
  if (i + 1 < frames.length) timer = setTimeout(() => run(i + 1), gap(frames[i], frames[i + 1]));
  else run(i + 1);
}
function reset() {
  on = {};
  for (let i = 0; i < first; i++) applyEvents(frames[i]);
  last = 'NORMAL';
  whyLines = null;
  simNow = null;
  spotView = { s: 'NORMAL', step: 0, since: null, sub: `${phones.length} of ${phones.length} phones nearby are charging.` };
  // The replay drives the chosen blocks from On; the rest of the city keeps running live.
  override = new Set(blocks);
  const start = {};
  for (const id of blocks) start[id] = 'NORMAL';
  Object.assign(state, start);
  M.setStates(start);
}
/** The chosen place as the live city sees it: its spot block now, and for how long. */
const STEP = { NORMAL: 0, POSSIBLE: 1, CONFIRMED: 2, RESTORED: 3 };
function liveSpot(draw = true) {
  if (!SPOT) return;
  const i = sim.indexOf[SPOT];
  const t = nowMin();
  const { state: s, since } = sim.look(i, t);
  const n = sim.phones[i];
  const off = sim.phonesOff(i, s);
  const sub = {
    NORMAL: `${n} phones watch this block. All of them are on power.`,
    POSSIBLE: `${off} of ${n} phones here stopped charging. Checking with the rest.`,
    CONFIRMED: `${off} of ${n} phones here lost power together. Too many to be luck.`,
    RESTORED: `Power is back. ${n} phones here are charging again.`,
  }[s];
  simNow = t * 60000;
  spotView = { s, step: STEP[s], since: since === null ? null : since * 60000, sub };
  if (draw) refreshNowLive();
}
function start() {
  if (!target) {
    toast('Choose a place first.');
    return;
  }
  if (running || !R) return;
  running = true;
  clearTimeout(timer);
  reset();
  renderNow();
  if (wide()) flyTo(SPOT_LL, 14.2, 900);
  timer = setTimeout(() => run(first), 1000);
}
function ready(d) {
  R = d;
  frames = d.frames;
  phones = d.phones;
  first = frames.findIndex((f) => ['POSSIBLE', 'CONFIRMED'].includes(stOf(f)));
  if (first < 0) return fail();
  while (first > 0 && frames[first - 1].events.some((ev) => ev.type === 'UNPLUG')) first--;
  refreshNowLive();
}
function fail() {
  R = null; // the replay button stays off; the live city does not need the replay
  refreshNowLive();
}

/* ---- Light Alarm, as on the phone ---- */
function ring() {
  const a = document.createElement('div');
  a.className = 'alarm';
  a.setAttribute('role', 'alertdialog');
  a.setAttribute('aria-label', 'Light Alarm');
  a.innerHTML = `<div class="alarm-card"><div class="halo">${ICON.alarm}</div><h2>Power is back</h2><p>Power returned in ${esc(targetName())}.</p><p class="sub">On the phone this rings like an alarm clock, even on silent.</p><button type="button" class="btn primary lg">Stop alarm</button></div>`;
  app.appendChild(a);
  const b = a.querySelector('button');
  b.focus();
  b.onclick = () => {
    a.remove();
    toast('Light Alarm stopped. Power has been back for 1 min.');
  };
}

/* ---- Tabs ---- */
function tab(id) {
  app.dataset.tab = id;
  for (const b of QA('.rail button')) {
    if (b.getAttribute('data-tab') === id) b.setAttribute('aria-current', 'page');
    else b.removeAttribute('aria-current');
  }
  $('now').hidden = id !== 'now';
  $('settings').hidden = id !== 'settings';
  $('insights').hidden = id !== 'insights';
  if (id === 'settings') renderSettings();
  if (id === 'insights') renderInsights();
  if (id === 'map' || (id === 'now' && wide())) requestAnimationFrame(() => M.map.resize());
}
for (const b of QA('.rail button')) b.onclick = () => tab(b.getAttribute('data-tab'));

/* ---- Settings, as iOS-style grouped lists ---- */
function renderSettings() {
  const row = (ic, colour, t, s, sw) =>
    `<li><button type="button" class="row" data-t="${esc(t)}"${sw === undefined ? '' : ` role="switch" aria-checked="${sw}"`}><span class="tile ${colour}">${ICON[ic]}</span><span class="txt"><b>${t}</b>${s ? `<span>${s}</span>` : ''}</span>${sw === undefined ? ICON.chevron : '<span class="switch"></span>'}</button></li>`;
  $('settings').innerHTML =
    '<div class="screen-in"><header class="head"><div><p class="over">Outage 1.0</p><h1>Settings</h1></div><span class="tag">Simulated</span></header>' +
    '<h2 class="sec">Your power</h2><ul class="group tiles">' +
    row('alarm', 'red', 'Light Alarm', 'Ring when power comes back', alarmOn) +
    '</ul><h2 class="sec">About</h2><ul class="group tiles">' +
    row('play', 'pink', 'Replay a blackout', 'The simulation on the Now tab') +
    `</ul><ul class="group cards"><li><button type="button" class="row danger" data-t="Delete my data"><span class="txt"><b>Delete my data</b><span>From this phone and the server</span></span></button></li></ul>` +
    '<p class="foot">Outage 1.0, simulated. Map data from OpenStreetMap contributors, tiles by OpenFreeMap.</p></div>';
  for (const b of QA('.row', $('settings')))
    b.onclick = () => {
      const t = b.getAttribute('data-t');
      if (b.hasAttribute('aria-checked')) {
        const v = b.getAttribute('aria-checked') !== 'true';
        b.setAttribute('aria-checked', String(v));
        alarmOn = v;
        toast(`${t} ${v ? 'on' : 'off'}.`);
        return;
      }
      if (t === 'Replay a blackout') {
        tab('now');
        start();
        return;
      }
      toast('Simulation: there is nothing to delete.');
    };
}

/* ---- Start ---- */
// No welcome screen and no click needed: the live city is already running. On a phone the map is the first thing you see.
renderNow();
updateLive();
if (!wide()) tab('map');
fetch('/api/v1/public/judge/replay', { headers: { accept: 'application/json' } })
  .then((r) => {
    if (!r.ok) throw new Error(String(r.status));
    return r.json();
  })
  .then(ready)
  .catch(fail);
if ('serviceWorker' in navigator) navigator.serviceWorker.register('/judge-sw.js').catch(() => {});
