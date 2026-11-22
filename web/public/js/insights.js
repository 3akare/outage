// The Insights tab and the "Last 30 days" card on an area's sheet (ADR 0060). Pure functions that turn the live city's history
// (city.js `insights`) into HTML. The words follow the phone's History screen (strings.xml ins_* and log_*): Light Score,
// Day N of 7, Last 30 days, Longest outages, "Power most often goes off around ...". Charts are SVG with classes, because the
// page's security policy forbids inline styles. Vitest checks this file (web/test/web-city.test.ts).
import { duration } from './data.js';

const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
const lagos = (min, opts) => new Date(min * 60000).toLocaleString('en-GB', { timeZone: 'Africa/Lagos', ...opts });
/** "18:20" in Lagos time. */
export const clock = (min) => lagos(min, { hour: '2-digit', minute: '2-digit', hour12: false });
/** "Tue 9 Jun" in Lagos time. */
export const dayName = (min) => lagos(min, { weekday: 'short', day: 'numeric', month: 'short' });
const hourName = (h) => `${String(h).padStart(2, '0')}:00`;
const one = (x) => (Math.round(x * 10) / 10).toFixed(1);

/** The phone's rule for when the score shows: 7 days with enough data, otherwise "Day N of 7". */
export const scoreText = (d) => (d.score === null || d.qualifyingDays < 7 ? `Day ${Math.min(7, d.qualifyingDays + 1)} of 7` : `${d.score}%`);

function ring(d) {
  const shown = d.score !== null && d.qualifyingDays >= 7;
  const r = 52;
  const c = 2 * Math.PI * r;
  const dash = shown ? (c * d.score) / 100 : 0;
  return (
    `<svg class="ring" viewBox="0 0 120 120" role="img" aria-label="${shown ? `Light Score ${d.score} percent` : 'Light Score not available yet'}">` +
    `<circle class="ring-bg" cx="60" cy="60" r="${r}" fill="none" stroke-width="10"/>` +
    `<circle class="ring-fg" cx="60" cy="60" r="${r}" fill="none" stroke-width="10" stroke-linecap="round" stroke-dasharray="${dash.toFixed(1)} ${c.toFixed(1)}" transform="rotate(-90 60 60)"/>` +
    `<text x="60" y="68" text-anchor="middle" class="ring-n">${shown ? `${d.score}%` : scoreText(d)}</text></svg>`
  );
}

/** Hours of power for each of the last 30 days, one bar a day. */
export function daysChart(d) {
  const W = 300;
  const H = 120;
  const step = W / d.days.length;
  const bars = d.days
    .map((x, i) => {
      const h = Math.max(1, (x.hours / 24) * 96);
      const cls = x.hours >= 20 ? 'good' : x.hours >= 14 ? 'mid' : 'low';
      return `<rect class="bar ${cls}" x="${(i * step + 1).toFixed(1)}" y="${(100 - h).toFixed(1)}" width="${(step - 2).toFixed(1)}" height="${h.toFixed(1)}" rx="2"><title>${dayName(x.day * 1440 - 60)}: ${one(x.hours)} h of power</title></rect>`;
    })
    .join('');
  const first = d.days[0].day * 1440 - 60;
  const last = d.days[d.days.length - 1].day * 1440 - 60;
  return (
    `<svg class="chart" viewBox="0 0 ${W} ${H}" role="img" aria-label="Bar chart of hours of power per day over the last ${d.days.length} days. Average ${one(d.avgHours)} hours.">` +
    `<line class="grid" x1="0" y1="100" x2="${W}" y2="100"/><line class="grid dash" x1="0" y1="${(100 - (20 / 24) * 96).toFixed(1)}" x2="${W}" y2="${(100 - (20 / 24) * 96).toFixed(1)}"/>${bars}` +
    `<text class="axis" x="0" y="116">${dayName(first)}</text><text class="axis" x="${W}" y="116" text-anchor="end">${dayName(last)}</text></svg>`
  );
}

/** The last 24 hours, one bar for each clock hour: how much of the area was without power. */
export function hoursChart(d) {
  const W = 300;
  const H = 100;
  const step = W / d.last24.length;
  const bars = d.last24
    .map((x, i) => {
      const h = Math.max(1, Math.min(1, x.share * 2.2) * 70);
      return `<rect class="bar ${x.share >= 0.25 ? 'low' : x.share >= 0.1 ? 'mid' : 'good'}" x="${(i * step + 1).toFixed(1)}" y="${(76 - h).toFixed(1)}" width="${(step - 2).toFixed(1)}" height="${h.toFixed(1)}" rx="2"><title>${hourName(x.hour)}: ${Math.round(x.share * 100)}% without power</title></rect>`;
    })
    .join('');
  const label = (i) => `<text class="axis" x="${(i * step + step / 2).toFixed(1)}" y="94" text-anchor="middle">${hourName(d.last24[i].hour).slice(0, 2)}</text>`;
  return (
    `<svg class="chart" viewBox="0 0 ${W} ${H}" role="img" aria-label="Bar chart of the share of this area without power, hour by hour, over the last 24 hours.">` +
    `<line class="grid" x1="0" y1="76" x2="${W}" y2="76"/>${bars}${[0, 6, 12, 18, 23].map(label).join('')}</svg>`
  );
}

const outageRow = (o, blocksWord) =>
  `<li><div class="row static"><span class="txt"><b>${o.ongoing ? `Out since ${clock(o.start)}` : `${clock(o.start)} to ${clock(o.end)}`}</b>` +
  `<span>${dayName(o.start)}, ${o.blocks} ${blocksWord}${o.blocks === 1 ? '' : 's'}</span></span>` +
  `<span class="val word" data-state="${o.ongoing ? 'CONFIRMED' : 'NORMAL'}">${o.ongoing ? 'Out now' : duration(Math.round(o.minutes))}</span></div></li>`;

/** The four numbers on the Last 30 days card, in the phone's words. */
export function statsHtml(d) {
  const cell = (b, s) => `<div><b>${b}</b><span>${s}</span></div>`;
  return (
    '<div class="counts stats">' +
    cell(scoreText(d), 'Light Score') +
    cell(`${one(d.avgHours)} h`, 'Power a day') +
    cell(String(Math.round(d.outagesPerBlock)), 'Outages') +
    cell(duration(Math.round(d.longestMinutes)), 'Longest') +
    '</div>'
  );
}

/** The card on an area's sheet: "Last 30 days" with the four numbers, the usual time and a link to the Insights tab. */
export function areaCardHtml(d, slug) {
  return (
    '<h2 class="sec">Last 30 days</h2><div class="card insight-card">' +
    statsHtml(d) +
    `<p class="sub">${d.usualHour === null ? 'No outages in the last 30 days.' : `Power most often goes off around ${hourName(d.usualHour)}.`} ${d.phones.toLocaleString('en-GB')} phones watch ${d.blocks === 1 ? 'this block' : `these ${d.blocks} blocks`}.</p>` +
    `<button type="button" class="btn" data-insights="${esc(slug)}">See all insights</button></div>`
  );
}

/**
 * The Insights tab. `x`: { name, data, picker (HTML), lines (the area's current state), rankTitle, rank: [{ slug, name, score, avg }],
 * blocksWord }. `data` comes from city.insights().
 */
export function insightsHtml(x) {
  const d = x.data;
  const rows = x.rank
    .map((r) => `<li><button type="button" class="row" data-insights="${esc(r.slug)}"><span class="txt"><b>${esc(r.name)}</b><span>${one(r.avg)} h of power a day</span></span><span class="val">${r.score === null ? 'Day 1 of 7' : `${r.score}%`}</span></button></li>`)
    .join('');
  return (
    `<div class="screen-in wide"><header class="head"><div><p class="over">Last 30 days</p><h1>Insights</h1></div><span class="tag">Simulated</span></header>` +
    `<div class="card picker insight-pick">${x.picker}</div>` +
    `<h2 class="sec">${esc(x.name)}</h2>` +
    `<div class="insight-grid"><div class="card ring-card">${ring(d)}<div><h3>Light Score</h3><p class="sub">${d.score === null || d.qualifyingDays < 7 ? 'Patterns appear after 7 days.' : 'The share of watched time with power, over the last 30 days. It needs 7 days with enough data.'}</p></div></div>` +
    `<div class="card"><div class="counts stats">${[
      [`${one(d.avgHours)} h`, 'Power a day'],
      [String(Math.round(d.outagesPerBlock)), 'Outages'],
      [duration(Math.round(d.longestMinutes)), 'Longest'],
      [d.gapHours === null ? 'None' : duration(Math.round(d.gapHours * 60)), 'Between cuts'],
    ]
      .map(([b, s]) => `<div><b>${b}</b><span>${s}</span></div>`)
      .join('')}</div><p class="sub">${esc(x.lines)}</p></div></div>` +
    `<h2 class="sec">Average hours of power per day</h2><div class="card">${daysChart(d)}<p class="sub">Each bar is one day. ${d.usualHour === null ? '' : `Power most often goes off around ${hourName(d.usualHour)}.`}</p></div>` +
    `<h2 class="sec">The last 24 hours</h2><div class="card">${hoursChart(d)}<p class="sub">How much of ${esc(x.name)} was without power, hour by hour. Lagos time.</p></div>` +
    `<h2 class="sec">Recent outages</h2>${d.recent.length ? `<ul class="group">${d.recent.map((o) => outageRow(o, x.blocksWord)).join('')}</ul>` : '<div class="card"><p class="sub">No outages in the last 30 days</p></div>'}` +
    (d.longestList.length ? `<h2 class="sec">Longest outages</h2><ul class="group">${d.longestList.map((o) => outageRow(o, x.blocksWord)).join('')}</ul>` : '') +
    (rows ? `<h2 class="sec">${esc(x.rankTitle)}</h2><ul class="group">${rows}</ul>` : '') +
    `<p class="foot">Simulated: ${d.phones.toLocaleString('en-GB')} made-up phones in ${d.blocks.toLocaleString('en-GB')} blocks. On the phone, History shows your own power log.</p></div>`
  );
}
