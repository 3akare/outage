// Visual check at 390 x 844 and 1280 x 800 (web-and-area-pages task 11, material-redesign, steering judge-demo.md).
// Usage: BASE=http://localhost:8787 SHOTS=../docs/visual node visual/check.mjs
// Drives headless Chromium with Playwright: https://playwright.dev/docs/api/class-browsercontext
import { mkdirSync } from 'node:fs';
import { chromium } from 'playwright';

const BASE = process.env.BASE ?? 'http://localhost:8787';
const SHOTS = process.env.SHOTS ?? '../docs/visual';
const W = 390;
const H = 844;
mkdirSync(SHOTS, { recursive: true });

const pages = [
  { path: '/', name: 'landing', expect: ['Your phone charger is a', 'Try the app in your browser', 'GitHub'] },
  { path: '/areas', name: 'areas', expect: ['Install Outage'] },
  { path: '/app/simulate', name: 'simulate', expect: ['simulated data, not live', 'phones watching Lagos'], app: true },
  // The 20 Lagos LGAs and 376 wards are listed (ADR 0056).
  { path: '/area/lagos-mainland', name: 'area-lagos-mainland', expect: ['Install Outage', 'Wards in Lagos Mainland'], status: [200] },
  { path: '/area/ikeja-alade', name: 'area-ward', expect: ['Alade, Ikeja'], status: [200] },
  { path: '/areas?q=alade', name: 'areas-search', expect: ['Alade, Ikeja'], status: [200] },
  { path: '/c/88589c9861fffff', name: 'cell', expect: ['Install Outage'] },
  { path: '/install', name: 'install', expect: ['Install Outage'] },
  { path: '/privacy', name: 'privacy', expect: ['cookies'] },
];
const SIZES = [
  { w: 390, h: 844, tag: '' },
  { w: 1280, h: 800, tag: '-desktop' },
];

const failures = [];
const fail = (where, what) => {
  failures.push(`${where}: ${what}`);
  console.log(`FAIL ${where}: ${what}`);
};
const ok = (where, what) => console.log(`ok   ${where}: ${what}`);

/** Runs in the page: layout measurements. Text follows the Material 3 type scale (11 px label-small is the floor). */
function measure() {
  const visible = (el) => {
    const r = el.getBoundingClientRect();
    const s = getComputedStyle(el);
    return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none' && !el.closest('[aria-hidden="true"]');
  };
  const small = [];
  for (const el of document.body.querySelectorAll('*')) {
    if (!visible(el)) continue;
    const hasText = [...el.childNodes].some((n) => n.nodeType === 3 && n.textContent.trim());
    if (!hasText) continue;
    const px = Number.parseFloat(getComputedStyle(el).fontSize);
    if (px < 11) small.push(`${el.tagName.toLowerCase()}.${el.className} ${px}px "${el.textContent.trim().slice(0, 30)}"`);
  }
  const smallTargets = [];
  for (const el of document.querySelectorAll('button, a')) {
    if (!visible(el)) continue;
    const r = el.getBoundingClientRect();
    const inText = el.tagName === 'A' && !el.classList.contains('btn') && el.closest('p, li') !== null;
    // Inline links inside a sentence are exempt (WCAG 2.5.8 inline exception); everything else must be 44 px.
    if (inText) continue;
    // MapLibre's own attribution control (third-party, compact by design) is not ours to resize.
    if (el.closest('.maplibregl-ctrl')) continue;
    if (r.height < 44 || r.width < 44) {
      smallTargets.push(`${el.tagName.toLowerCase()} "${el.textContent.trim().slice(0, 20)}" ${Math.round(r.width)}x${Math.round(r.height)}`);
    }
  }
  return { scrollWidth: document.documentElement.scrollWidth, small, smallTargets };
}

const browser = await chromium.launch(process.env.CHROMIUM ? { executablePath: process.env.CHROMIUM } : {});
try {
  const consoleErrors = [];
  const origins = new Set();
  const expected404 = new Set(pages.filter((p) => p.status?.includes(404)).map((p) => BASE + p.path));
  const watch = (pg) => {
    // The browser logs "Failed to load resource" for a 404 page; that is not a script error.
    pg.on('console', (m) => {
      if (m.type() === 'error' && !expected404.has(m.location().url)) consoleErrors.push(`${m.text()} ${m.location().url}`);
    });
    pg.on('pageerror', (e) => consoleErrors.push(String(e)));
    pg.on('request', (r) => origins.add(new URL(r.url()).origin));
  };

  for (const size of SIZES) {
    for (const scheme of ['light', 'dark']) {
      const ctx = await browser.newContext({ viewport: { width: size.w, height: size.h }, deviceScaleFactor: 1, colorScheme: scheme });
      const page = await ctx.newPage();
      watch(page);
      const tag = `${size.tag}${scheme === 'dark' ? '-dark' : ''}`;
      for (const p of pages) {
        if (scheme === 'dark' && !(p.app || p.path === '/')) continue;
        const res = await page.goto(BASE + p.path, { waitUntil: 'networkidle' });
        const where = `${p.path} (${size.w}${scheme === 'dark' ? ', dark' : ''})`;
        if (!(p.status ?? [200]).includes(res.status())) fail(where, `status ${res.status()}`);
        const m = await page.evaluate(measure);
        if (m.scrollWidth > size.w) fail(where, `horizontal scroll, scrollWidth ${m.scrollWidth}`);
        if (m.small.length) fail(where, `text under 11 px: ${m.small.join('; ')}`);
        if (m.smallTargets.length) fail(where, `tap targets under 44 px: ${m.smallTargets.join('; ')}`);
        const text = await page.innerText('body');
        for (const s of p.expect) if (!text.includes(s)) fail(where, `missing text "${s}"`);
        if (!m.small.length && !m.smallTargets.length && m.scrollWidth <= size.w) ok(where, 'layout, text and targets');
        await page.screenshot({ path: `${SHOTS}/${p.name}${tag}.png`, fullPage: false });
      }
      await ctx.close();
    }
  }

  // The app in the browser: first run, the map, the whole blackout, the Light Alarm, the bar and its tabs.
  async function playApp(size, tag) {
    const ctx = await browser.newContext({ viewport: { width: size.w, height: size.h }, deviceScaleFactor: 1 });
    const pg = await ctx.newPage();
    watch(pg);
    const where = `/app/simulate${tag}`;
    await pg.goto(`${BASE}/app/simulate`, { waitUntil: 'networkidle' });
    // ADR 0060: no welcome screen and no click. The live city is already on the map: a counter of 50,000 or more phones, and every
    // block with a real colour that changes as the clock moves.
    await pg.waitForFunction(() => /\d/.test(document.querySelector('[data-live="phones"]')?.textContent ?? '') && window.__outageLive, null, { timeout: 15000 });
    const liveBar = await pg.evaluate(() => ({ phones: Number((document.querySelector('.livebar [data-live="phones"]')?.textContent ?? '').replace(/,/g, '')), out: document.querySelector('.livebar [data-live="out"]')?.textContent ?? '' }));
    if (liveBar.phones < 50000) fail(where, `live counter says ${liveBar.phones} phones, not 50,000 or more`);
    else ok(where, `live counter: ${liveBar.phones} phones, ${liveBar.out}`);
    if (!/^[1-9][\d,]* of 4,968 blocks out$/.test(liveBar.out)) fail(where, `no blocks out in the live city: "${liveBar.out}"`);
    const live = await pg.evaluate(() => {
      const st = Object.values(window.__outageLive.states());
      return { total: st.length, kinds: [...new Set(st)].sort() };
    });
    if (live.total !== 4968 || live.kinds.includes('NO_DATA') || live.kinds.length < 3) fail(where, `live city states: ${JSON.stringify(live)}`);
    else ok(where, `every one of ${live.total} blocks has a real state (${live.kinds.join(', ')})`);
    await pg.waitForTimeout(2500);
    await pg.screenshot({ path: `${SHOTS}/simulate-live${tag}.png` });
    // Move the page's clock forward half an hour: the city must have changed colours on its own.
    const before = await pg.evaluate(() => window.__outageLive.states());
    await pg.evaluate(() => window.__outageLive.skip(30));
    await pg.waitForTimeout(500);
    const after = await pg.evaluate(() => window.__outageLive.states());
    const flipped = Object.keys(before).filter((id) => before[id] !== after[id]).length;
    if (flipped < 50) fail(where, `only ${flipped} blocks changed colour in 30 minutes`);
    else ok(where, `${flipped} blocks changed colour in 30 simulated minutes`);
    await pg.evaluate(() => window.__outageLive.skip(0));
    await pg.click('nav.rail button[data-tab="now"]');
    await pg.waitForTimeout(300);
    if (!(await pg.innerText('#nowbody')).includes('Happening now')) fail(where, 'Now tab has no "Happening now" list');
    // The live card is the last card on the Now tab, after the picker and the lists.
    const liveLast = await pg.evaluate(() => {
      const cards = [...document.querySelectorAll('#nowbody > .card, #nowbody .card')];
      const live = document.querySelector('#nowbody .livecard');
      const pick = document.querySelector('#nowbody #picker');
      return { isLast: cards.length > 0 && cards[cards.length - 1] === live, afterPicker: !!(live && pick && (pick.compareDocumentPosition(live) & Node.DOCUMENT_POSITION_FOLLOWING)) };
    });
    if (!liveLast.isLast || !liveLast.afterPicker) fail(where, `live card is not the last card on the Now tab: ${JSON.stringify(liveLast)}`);
    else ok(where, 'live card is the last card on the Now tab');
    // Every place is an option: pick Ikeja, its first ward, then use it.
    await pg.selectOption('#plga', 'ikeja');
    await pg.selectOption('#pward', { index: 1 });
    await pg.selectOption('#pcell', { index: 1 });
    await pg.click('#usepick');
    await pg.waitForTimeout(600);
    if (!/(Power is on|Power may be out|Power is out|Power is back)/.test(await pg.innerText('#spotcard'))) fail(where, 'the chosen place shows no live state before any replay');
    else ok(where, 'the chosen place shows its live state before any replay');
    await pg.waitForTimeout(1600); // the fly-in to the place
    const counts = await pg.evaluate(() => ({ lgas: document.querySelectorAll('#plga option[value]:not([value=""])').length }));
    if (counts.lgas !== 20) fail(where, `picker offers ${counts.lgas} LGAs, not 20`);
    else ok(where, 'picker offers all 20 LGAs');
    await pg.screenshot({ path: `${SHOTS}/simulate-home${tag}.png` });
    await pg.click('nav.rail button[data-tab="map"]');
    await pg.waitForTimeout(1200);
    const map = await pg.evaluate(() => {
      const c = document.querySelector('#map canvas.maplibregl-canvas');
      return { w: c?.width ?? 0, h: c?.height ?? 0 };
    });
    if (map.w < 100 || map.h < 100) fail(where, `street map not drawn: ${JSON.stringify(map)}`);
    else ok(where, `MapLibre street map drawn ${map.w}x${map.h}, flew to the spot`);
    if (size.w < 900) {
      // The tab bar is centred: the buttons fill it with equal gaps on both sides.
      const nav = await pg.locator('nav.rail').boundingBox();
      const btns = await pg.locator('nav.rail button').evaluateAll((els) => els.map((e) => e.getBoundingClientRect().toJSON()));
      const left = btns[0].left - nav.x;
      const right = nav.x + nav.width - btns[btns.length - 1].right;
      if (Math.abs(left - right) > 2) fail(where, `tab bar is off centre: ${left}px left, ${right}px right`);
      else ok(where, 'tab bar is centred');
    }
    const bar = await pg.locator('nav.rail button').allInnerTexts();
    if (bar.map((s) => s.trim()).join(',') !== 'Now,Map,Insights,Settings') fail(where, `bar is ${bar.join(',')}`);
    else ok(where, 'bar is Now, Map, Insights, Settings');
    await pg.screenshot({ path: `${SHOTS}/simulate-map${tag}.png` });
    await pg.click('#map', { position: { x: Math.round(size.w / 2), y: Math.round((size.h - 140) / 2) } });
    await pg.waitForTimeout(1600);
    await pg.screenshot({ path: `${SHOTS}/simulate-area${tag}.png` });
    const sheetText = await pg.innerText('#sheetbody').catch(() => '');
    if (!/Last 30 days/.test(sheetText) || !/Light Score/.test(sheetText)) fail(where, 'the area sheet has no Last 30 days and Light Score');
    else ok(where, 'the area sheet shows Last 30 days and a Light Score');
    // The Insights tab: Light Score, hours of power per day, outages, longest outage and a timeline, for all of Lagos and for a place.
    await pg.click('nav.rail button[data-tab="insights"]');
    await pg.waitForSelector('#insights .ring', { timeout: 5000 });
    const insText = await pg.innerText('#insights');
    const wanted = ['Light Score', 'Average hours of power per day', 'The last 24 hours', 'Recent outages', 'Longest outages', 'Outages', 'Longest'];
    const lack = wanted.filter((w) => !insText.includes(w));
    if (lack.length) fail(where, `Insights is missing ${lack.join(', ')}`);
    else ok(where, 'Insights tab has Light Score, hours a day, outages, longest outage and the timeline');
    const bars = await pg.locator('#insights svg.chart rect.bar').count();
    if (bars < 50) fail(where, `Insights charts drew only ${bars} bars`);
    await pg.screenshot({ path: `${SHOTS}/simulate-insights${tag}.png` });
    await pg.selectOption('#ilga', 'ikeja');
    await pg.waitForTimeout(300);
    if (!(await pg.innerText('#insights')).includes('Ikeja')) fail(where, 'Insights did not switch to Ikeja');
    await pg.screenshot({ path: `${SHOTS}/simulate-insights-lga${tag}.png` });
    await pg.click('nav.rail button[data-tab="now"]');
    await pg.waitForTimeout(300);
    await pg.waitForFunction(() => !document.getElementById('go').disabled);
    await pg.click('#go');
    for (const [state, name] of [['POSSIBLE', 'possible'], ['CONFIRMED', 'confirmed']]) {
      try {
        await pg.waitForSelector(`#spotcard[data-state=${state}]`, { timeout: 20000 });
        await pg.waitForTimeout(300);
        const c = await pg.innerText('#spotcard .sub');
        if (!/\d+ of \d+ phones/.test(c)) fail(where, `no count in ${state}: ${c}`);
        await pg.screenshot({ path: `${SHOTS}/simulate-${name}${tag}.png` });
        ok(where, `${state}: ${c}`);
      } catch {
        fail(where, `never reached ${state}`);
      }
    }
    try {
      await pg.waitForSelector('.alarm', { timeout: 30000 });
      await pg.screenshot({ path: `${SHOTS}/simulate-alarm${tag}.png` });
      await pg.click('.alarm button');
      ok(where, 'Light Alarm rang at restore and stopped');
    } catch {
      fail(where, 'the Light Alarm never rang');
    }
    await pg.waitForFunction(() => document.getElementById('go').textContent === 'Replay again', null, { timeout: 20000 });
    await pg.screenshot({ path: `${SHOTS}/simulate-restored${tag}.png` });
    for (const tab of ['settings']) {
      await pg.click(`nav.rail button[data-tab="${tab}"]`);
      await pg.waitForTimeout(200);
      await pg.screenshot({ path: `${SHOTS}/simulate-${tab}${tag}.png` });
    }
    const banner = await pg.locator('.sim-banner').boundingBox();
    if (!banner || banner.y > 1) fail(where, 'banner is not pinned at the top');
    await ctx.close();
  }
  // The tab bar is centred as drawn, and every web map starts on Lagos with its cells coloured.
  const BOX = { w: 2.7, s: 6.36, e: 4.37, n: 6.71 }; // LAGOS_BOUNDS in public/js/map.js
  const CORE = { w: 3.18, s: 6.4, e: 3.62, n: 6.72 }; // CORE_BOUNDS in public/js/map.js: where a phone opens (ADR 0061)
  for (const w of [360, 390, 412, 768]) {
    for (const scheme of ['light', 'dark']) {
      const ctx = await browser.newContext({ viewport: { width: w, height: 800 }, deviceScaleFactor: 1, colorScheme: scheme });
      const pg = await ctx.newPage();
      watch(pg);
      const where = `dock /app/simulate (${w}${scheme === 'dark' ? ', dark' : ''})`;
      await pg.goto(`${BASE}/app/simulate`, { waitUntil: 'networkidle' });
      const d = await pg.evaluate(() => {
        const rail = document.querySelector('nav.rail').getBoundingClientRect();
        const b = [...document.querySelectorAll('nav.rail button')].map((e) => e.getBoundingClientRect());
        return { railL: rail.left, railR: innerWidth - rail.right, firstL: b[0].left - rail.left, lastR: rail.right - b[b.length - 1].right, mid: b.length % 2 ? (b[b.length >> 1].left + b[b.length >> 1].right) / 2 : (b[b.length / 2 - 1].right + b[b.length / 2].left) / 2, vw: innerWidth, sw: document.documentElement.scrollWidth, n: b.length };
      });
      const bad = [];
      if (Math.abs(d.railL - d.railR) > 1) bad.push(`rail gaps ${d.railL}/${d.railR}`);
      if (Math.abs(d.firstL - d.lastR) > 1) bad.push(`first button ${d.firstL} vs last ${d.lastR}`);
      if (Math.abs(d.mid - d.vw / 2) > 1) bad.push(`middle of the bar at ${d.mid}, middle of screen ${d.vw / 2}`);
      if (d.sw > d.vw) bad.push(`horizontal scroll ${d.sw}`);
      if (bad.length) fail(where, bad.join('; '));
      else ok(where, `rail gaps ${d.railL}/${d.railR}, button gaps ${d.firstL}/${d.lastR}, middle of the bar at ${d.mid}`);
      if (scheme === 'light') await pg.screenshot({ path: `${SHOTS}/dock-${w}.png` });
      await ctx.close();
    }
  }
  {
    const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    const pg = await ctx.newPage();
    watch(pg);
    await pg.goto(`${BASE}/app/simulate`, { waitUntil: 'networkidle' });
    const r = await pg.evaluate(() => {
      const rail = document.querySelector('nav.rail').getBoundingClientRect();
      const b = [...document.querySelectorAll('nav.rail button')].map((e) => e.getBoundingClientRect());
      return { left: rail.left, width: rail.width, tall: rail.height > 300, stacked: b[1].top > b[0].top };
    });
    if (r.left === 0 && r.width < 300 && r.tall && r.stacked) ok('dock /app/simulate (1280)', `rail is the left column, ${r.width}px wide`);
    else fail('dock /app/simulate (1280)', `rail is not a left column: ${JSON.stringify(r)}`);
    await ctx.close();
  }
  const startView = (m) => {
    const c = m.getCenter();
    const data = m.getSource('cells')?.serialize().data;
    const feats = data?.features ?? [];
    const coloured = feats.filter((f) => f.properties.state !== 'NO_DATA').length;
    // The hero on a phone shifts Lagos up to clear the card, so its centre sits south of the box: check Lagos is on screen instead.
    const p = m.project([3.535, 6.535]);
    const cv = m.getCanvas();
    const inView = p.x >= 0 && p.x <= cv.clientWidth && p.y >= 0 && p.y <= cv.clientHeight;
    return { lng: c.lng, lat: c.lat, zoom: m.getZoom(), cells: feats.length, coloured, inView };
  };
  for (const [path, size, blockOutlines] of [['/app/simulate', 390, false], ['/app/simulate', 1280, false], ['/', 390, false], ['/', 1280, false], ['/app/simulate', 390, true]]) {
    const ctx = await browser.newContext({ viewport: { width: size, height: size === 390 ? 844 : 800 } });
    const pg = await ctx.newPage();
    watch(pg);
    // Pretend the outlines file fails: the map must still be on Lagos. The browser's own network error for it is expected.
    if (blockOutlines) await pg.route('**/lga-outlines.json', (route) => route.abort());
    if (blockOutlines) expected404.add(`${BASE}/lga-outlines.json`);
    const where = `map start ${path} (${size}${blockOutlines ? ', outlines blocked' : ''})`;
    await pg.goto(BASE + path, { waitUntil: 'networkidle' });
    await pg.waitForFunction(() => window.__outageMap?.getSource('cells'), null, { timeout: 15000 }).catch(() => {});
    const v = await pg.evaluate(`(${startView.toString()})(window.__outageMap)`).catch(() => null);
    if (!v) {
      fail(where, 'no map found');
      await ctx.close();
      continue;
    }
    const inBox = v.inView && v.lng >= BOX.w && v.lng <= BOX.e && v.lat >= BOX.s - 0.6 && v.lat <= BOX.n;
    // On the app the intro is still showing here: the map was built behind it and must already be on Lagos.
    if (!inBox || v.zoom < 7) fail(where, `map is not on Lagos: centre ${v.lng.toFixed(2)},${v.lat.toFixed(2)} zoom ${v.zoom.toFixed(2)}`);
    else ok(where, `centre ${v.lng.toFixed(2)},${v.lat.toFixed(2)} zoom ${v.zoom.toFixed(2)}`);
    if (v.cells !== 4968 || v.coloured / v.cells <= 0.5) fail(where, `cells coloured ${v.coloured} of ${v.cells}`);
    else ok(where, `${v.coloured} of ${v.cells} cells coloured`);
    if (path === '/app/simulate' && !blockOutlines) {
      // On the Map tab the map fills its width with Lagos (the whole state on a wide screen, the dense core on a phone,
      // ADR 0061), even though the map was first sized behind the Now tab.
      await pg.locator('.rail button', { hasText: 'Map' }).click();
      await pg.waitForTimeout(1500);
      const span = await pg.evaluate(
        ([b]) => {
          const m = window.__outageMap;
          const a = m.project([b.w, b.s]);
          const z = m.project([b.e, b.n]);
          return { span: Math.abs(z.x - a.x), width: m.getCanvas().clientWidth };
        },
        [size <= 600 ? CORE : BOX],
      );
      const what = size <= 600 ? 'the Lagos core' : 'Lagos';
      if (span.span < span.width * 0.8) fail(where, `${what} spans ${Math.round(span.span)} of ${span.width}px on the Map tab`);
      else ok(where, `${what} spans ${Math.round((span.span / span.width) * 100)}% of the map width on the Map tab`);
    }
    if (path === '/') {
      const hero = await pg.evaluate(() => {
        const card = document.querySelector('.stage .nowcard');
        const attrib = document.querySelector('.stage .maplibregl-ctrl-attrib');
        const c = card.getBoundingClientRect();
        const a = attrib?.getBoundingClientRect();
        const overlap = a ? !(a.right <= c.left || a.left >= c.right || a.bottom <= c.top || a.top >= c.bottom) : false;
        return { bg: getComputedStyle(card).backgroundColor, overlap };
      });
      if (/rgba\(0, 0, 0, 0\)|transparent/.test(hero.bg)) fail(where, `hero card background is ${hero.bg}`);
      else if (hero.overlap) fail(where, 'hero card overlaps the map attribution');
      else ok(where, `hero card is solid (${hero.bg}) and clear of the attribution`);
    }
    await ctx.close();
  }
  await playApp({ w: W, h: H }, '');
  await playApp({ w: 1280, h: 800 }, '-desktop');

  const probe = await browser.newContext();
  for (const path of ['/app', '/app/insights', '/app/settings', '/judge']) {
    const r = await probe.request.get(BASE + path, { maxRedirects: 0 });
    if (r.status() !== 301 || r.headers().location !== '/app/simulate') fail(path, `status ${r.status()} to ${r.headers().location}`);
    else ok(path, '301 to the app in the browser');
  }
  await probe.close();

  if (consoleErrors.length) fail('all', `console errors: ${consoleErrors.join(' | ')}`);
  else ok('all', 'no console errors');
  // The one other origin allowed: OpenFreeMap's street-map tiles (ADR 0053).
  const foreign = [...origins].filter((o) => o !== new URL(BASE).origin && o !== 'https://tiles.openfreemap.org' && !/^(data|blob):/.test(o));
  if (foreign.length) fail('all', `requests to other origins: ${foreign.join(', ')}`);
  else ok('all', `only same-origin requests (${[...origins].join(', ')})`);

  // Offline refresh through the service worker (ADR 0016, ADR 0029).
  const context = await browser.newContext({ viewport: { width: W, height: H } });
  const page = await context.newPage();
  await page.goto(`${BASE}/app/simulate`, { waitUntil: 'networkidle' });
  const ready = await page.evaluate(async () => {
    const r = await Promise.race([navigator.serviceWorker.ready, new Promise((res) => setTimeout(() => res(null), 5000))]);
    return Boolean(r);
  });
  if (!ready) fail('/app/simulate offline', 'service worker never became ready');
  else {
    await page.reload({ waitUntil: 'networkidle' });
    await context.setOffline(true);
    try {
      await page.reload({ waitUntil: 'domcontentloaded' });
      await page.waitForFunction(() => /\d/.test(document.querySelector('[data-live="phones"]')?.textContent ?? ''), null, { timeout: 8000 });
      const t = await page.innerText('body');
      if (t.includes('simulated data, not live')) ok('/app/simulate offline', 'reload offline still works, banner shown');
      else fail('/app/simulate offline', 'banner missing after offline reload');
    } catch (e) {
      fail('/app/simulate offline', `reload failed: ${e.message}`);
    }
    await context.setOffline(false);
    const cached = await page.evaluate(async () => {
      const out = [];
      for (const k of await caches.keys()) for (const r of await (await caches.open(k)).keys()) out.push(new URL(r.url).pathname);
      return out.sort();
    });
    const allowed = ['/app/simulate', '/fonts/inter.woff2', '/js/app.js', '/js/map.js', '/js/data.js', '/js/city.js', '/js/insights.js', '/js/places.js', '/lagos-sim.json', '/lga-grid.json', '/lga-outlines.json', '/app.css', '/favicon.svg', '/demo-city.json',
      '/vendor/maplibre-gl/maplibre-gl.mjs', '/vendor/maplibre-gl/maplibre-gl-worker.mjs', '/vendor/maplibre-gl/maplibre-gl.css', '/api/v1/public/judge/replay'];
    if (cached.every((p) => allowed.includes(p))) ok('cache', `only simulation files cached (${cached.join(', ')})`);
    else fail('cache', `unexpected cache entries: ${cached.join(', ')}`);
  }
  await context.close();

  // Scripts off: the banner, the guide and the app as it looks after first run are server-rendered.
  const noJs = await browser.newContext({ viewport: { width: 1280, height: 800 }, javaScriptEnabled: false });
  const p2 = await noJs.newPage();
  await p2.goto(`${BASE}/app/simulate`, { waitUntil: 'load' });
  const t2 = await p2.innerText('body');
  const missing = ['simulated data, not live', 'This is the Outage Android app running in your browser', 'Yaba'].filter((x) => !t2.includes(x));
  if (missing.length) fail('/app/simulate scripts off', `missing ${missing.join(', ')}`);
  else ok('/app/simulate scripts off', 'banner, guide and app are readable');
  await noJs.close();
} finally {
  await browser.close();
}

console.log(failures.length ? `\n${failures.length} failure(s)` : '\nAll visual checks passed');
process.exit(failures.length ? 1 : 0);
