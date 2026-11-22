// The landing page's live map (ADR 0054, ADR 0060): the live city on the real street map. The same simulated Lagos as the
// app (city.js), so the colours on the hero are the colours the app shows at that minute, and they change while you watch.
import { buildCity } from './city.js';
import { createMap } from './map.js';
import { buildPlaces } from './places.js';

const box = document.getElementById('heromap');
const places = buildPlaces(await fetch('/lagos-sim.json').then((r) => r.json()));
const sim = buildCity(places);
const city = { cells: places.cells };
const nowMin = () => Date.now() / 60000;
const first = sim.states(nowMin());
city.cells.forEach((c, i) => {
  c.state = first[i];
});
const fmt = (n) => n.toLocaleString('en-GB');
function counter(st) {
  const l = sim.live(nowMin(), st);
  for (const el of document.querySelectorAll('[data-live]')) {
    const k = el.getAttribute('data-live');
    el.textContent = k === 'phones' ? fmt(l.phones) : k === 'out' ? `${fmt(l.blocksOut)} of ${fmt(l.blocks)} blocks out` : '';
  }
}
if (box) {
  const m = createMap(box, city, { cooperative: true, globe: false, fitLagos: true, fitPadding: window.innerWidth <= 600 ? { top: 48, bottom: 260, left: 8, right: 8 } : 8 });
  m.on('ready', () => box.setAttribute('data-ready', '1'));
  counter(first);
  // Every few seconds, repaint only the blocks whose power changed.
  let shown = first;
  setInterval(() => {
    const next = sim.states(nowMin());
    const diff = {};
    city.cells.forEach((c, i) => {
      if (next[i] !== shown[i]) diff[c.id] = next[i];
    });
    shown = next;
    m.setStates(diff);
    counter(next);
  }, 4000);
}
