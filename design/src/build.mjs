// Builds the Phase 0 design directions for Echo into ../directions/*.html.
// Run: node design/src/build.mjs
// Every direction shows the same eight screens with the same data, so they can be compared.
import { writeFileSync, mkdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const OUT = fileURLToPath(new URL('../directions/', import.meta.url));
mkdirSync(OUT, { recursive: true });

/* ---------------------------------------------------------------- icons */
const P = {
  clip: '<rect x="8" y="3" width="8" height="4" rx="1"/><path d="M8 5H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2"/>',
  emoji: '<circle cx="12" cy="12" r="9"/><path d="M8.5 14.5s1.3 2 3.5 2 3.5-2 3.5-2"/><path d="M9 9.5h.01M15 9.5h.01"/>',
  onehand: '<rect x="9" y="3" width="11" height="18" rx="2"/><path d="M4.5 8v8"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M12 2.5v3M12 18.5v3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M2.5 12h3M18.5 12h3M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"/>',
  mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21"/>',
  bksp: '<path d="M21 5H9l-6 7 6 7h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1z"/><path d="M17.5 9.5l-5 5M12.5 9.5l5 5"/>',
  shift: '<path d="M12 4 4.5 12H8.5v7h7v-7h4z"/>',
  shiftOn: '<path d="M12 4 4.5 12H8.5v7h7v-7h4z" fill="currentColor"/>',
  send: '<path d="M4 12 20 4.5l-5.5 15-3.2-6.3z"/><path d="M11.3 13.2 20 4.5"/>',
  next: '<path d="M5 12h14M13 6l6 6-6 6"/>',
  enter: '<path d="M20 5v7a2 2 0 0 1-2 2H5"/><path d="M9 10l-4 4 4 4"/>',
  grid: '<rect x="4" y="4" width="6" height="6" rx="1.5"/><rect x="14" y="4" width="6" height="6" rx="1.5"/><rect x="4" y="14" width="6" height="6" rx="1.5"/><rect x="14" y="14" width="6" height="6" rx="1.5"/>',
  star: '<path d="m12 3.5 2.6 5.3 5.9.9-4.3 4.1 1 5.8-5.2-2.8-5.2 2.8 1-5.8-4.3-4.1 5.9-.9z"/>',
  trash: '<path d="M4 7h16M9.5 7V4.5h5V7M6.5 7l1 13h9l1-13"/>',
  refresh: '<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4.5v4.5H15"/>',
  book: '<path d="M5 4.5A1.5 1.5 0 0 1 6.5 3H19v15H6.5A1.5 1.5 0 0 0 5 19.5z"/><path d="M5 19.5A1.5 1.5 0 0 0 6.5 21H19"/>',
  home: '<path d="M4 10.5 12 4l8 6.5V20h-5v-5.5H9V20H4z"/>',
  cards: '<rect x="3.5" y="7" width="13" height="13" rx="2"/><path d="M8 3.5h10.5a2 2 0 0 1 2 2V16"/>',
  list: '<path d="M9 6h11M9 12h11M9 18h11"/><circle cx="4.5" cy="6" r=".6"/><circle cx="4.5" cy="12" r=".6"/><circle cx="4.5" cy="18" r=".6"/>',
  chart: '<path d="M5 20V11M12 20V5M19 20v-6"/>',
  back: '<path d="M15 5l-7 7 7 7"/>',
  more: '<circle cx="12" cy="5.5" r=".8"/><circle cx="12" cy="12" r=".8"/><circle cx="12" cy="18.5" r=".8"/>',
  flame: '<path d="M12 3c.8 3 5 5 5 10a5 5 0 0 1-10 0c0-2.2 1-3.6 2-4.5 0 1.8.9 3 2 3 0-3-1-5.2 1-8.5z"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  dot: '<circle cx="12" cy="12" r="4" fill="currentColor" stroke="none"/>',
  mac: '<rect x="3" y="4.5" width="18" height="12" rx="1.5"/><path d="M8.5 20h7M12 16.5V20"/>',
  phone: '<rect x="7" y="3" width="10" height="18" rx="2"/><path d="M11 18h2"/>',
  bolt: '<path d="M13 3 5 13.5h6L10 21l8-10.5h-6z"/>',
  play: '<path d="M8 5.5v13l10.5-6.5z" fill="currentColor"/>',
  down: '<path d="M12 5v14M6 13l6 6 6-6"/>',
  search: '<circle cx="11" cy="11" r="6.5"/><path d="M20 20l-4.4-4.4"/>',
  phrase: '<path d="M5 5h14v10H10l-5 4z"/>',
};
const I = (n, s = 20, cls = '') =>
  `<svg class="ic ${cls}" width="${s}" height="${s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">${P[n]}</svg>`;

/* --------------------------------------------------------------- diff helpers */
const del = (t) => `<del>${t}</del>`;
const ins = (t) => `<ins>${t}</ins>`;
const sw = (a, b) => `${del(a)}${ins(b)}`;

/* --------------------------------------------------------------- keyboard geometry */
const KW = 360, PAD = 3, U = (KW - 2 * PAD) / 10, KH = 44, PITCH = 52, TOP = 6;
const KB_KEYS_H = TOP + 3 * PITCH + KH + 8;
function keyRects() {
  const k = [];
  'qwertyuiop'.split('').forEach((c, i) => k.push({ c, x: PAD + i * U, y: TOP, w: U, hint: '1234567890'[i] }));
  'asdfghjkl'.split('').forEach((c, i) => k.push({ c, x: PAD + U / 2 + i * U, y: TOP + PITCH, w: U }));
  k.push({ c: 'shift', mod: 1, x: PAD, y: TOP + 2 * PITCH, w: 1.5 * U });
  'zxcvbnm'.split('').forEach((c, i) => k.push({ c, x: PAD + 1.5 * U + i * U, y: TOP + 2 * PITCH, w: U }));
  k.push({ c: 'bksp', mod: 1, x: PAD + 8.5 * U, y: TOP + 2 * PITCH, w: 1.5 * U });
  const y = TOP + 3 * PITCH;
  k.push({ c: '?123', mod: 1, x: PAD, y, w: 1.5 * U });
  k.push({ c: ',', mod: 1, x: PAD + 1.5 * U, y, w: U });
  k.push({ c: 'space', x: PAD + 2.5 * U, y, w: 5 * U });
  k.push({ c: '.', mod: 1, x: PAD + 7.5 * U, y, w: U });
  k.push({ c: 'action', x: PAD + 8.5 * U, y, w: 1.5 * U });
  return k;
}

function trailSvg(keys, word) {
  const pts = [];
  for (const ch of word) {
    const k = keys.find((q) => q.c === ch);
    const p = [k.x + k.w / 2, k.y + KH / 2];
    const last = pts[pts.length - 1];
    if (!last || last[0] !== p[0] || last[1] !== p[1]) pts.push(p);
  }
  // jitter so it looks like a finger, not a ruler
  const jit = [[0, 4], [-3, -2], [2, 3], [4, -3], [-2, 2], [3, -4], [0, 0]];
  pts.forEach((p, i) => { p[0] += (jit[i % jit.length][0]); p[1] += (jit[i % jit.length][1]); });
  const n = pts.length;
  let segs = '';
  for (let i = 0; i < n - 1; i++) {
    const p0 = pts[i - 1] || pts[i], p1 = pts[i], p2 = pts[i + 1], p3 = pts[i + 2] || p2;
    const c1 = [p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6];
    const c2 = [p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6];
    const t = (i + 1) / (n - 1);
    const d = `M${p1[0].toFixed(1)} ${p1[1].toFixed(1)}C${c1[0].toFixed(1)} ${c1[1].toFixed(1)} ${c2[0].toFixed(1)} ${c2[1].toFixed(1)} ${p2[0].toFixed(1)} ${p2[1].toFixed(1)}`;
    segs += `<path d="${d}" stroke-width="${(1.5 + 4.5 * t).toFixed(1)}" stroke-opacity="${(0.15 + 0.85 * t).toFixed(2)}"/>`;
  }
  const e = pts[n - 1];
  return `<svg class="trail" width="${KW}" height="${KB_KEYS_H}" viewBox="0 0 ${KW} ${KB_KEYS_H}">
    <g fill="none" stroke="var(--trail)" stroke-linecap="round">${segs}</g>
    <circle cx="${e[0]}" cy="${e[1]}" r="13" fill="var(--trail)" fill-opacity=".16"/>
    <circle cx="${e[0]}" cy="${e[1]}" r="5" fill="var(--trail)"/></svg>`;
}

function toolbar() {
  return `<div class="toolbar">
    <button class="tb">${I('clip', 21)}</button>
    <button class="tb">${I('emoji', 21)}</button>
    <button class="cap"><i class="rec"></i>Capturing</button>
    <button class="tb">${I('onehand', 21)}</button>
    <button class="tb">${I('gear', 21)}</button>
    <button class="tb">${I('mic', 21)}</button></div>`;
}
function suggest(s) {
  return `<div class="suggest">
    <button class="tb dotted">${I('grid', 19)}<i class="rec small"></i></button>
    <div class="sugs"><span>${s[0]}</span><b>${s[1]}</b><span>${s[2]}</span></div>
    <button class="tb">${I('mic', 20)}</button></div>`;
}

function keyboard({ mode = 'suggest', strip = [], caps = false, shiftOn = false, action = 'send', trail = null, theme = '' }) {
  const keys = keyRects();
  let h = `<div class="kb ${theme}"><div class="strip">${mode === 'toolbar' ? toolbar() : suggest(strip)}</div><div class="keys" style="height:${KB_KEYS_H}px">`;
  for (const k of keys) {
    let cls = 'key', label;
    if (k.mod) cls += ' mod';
    switch (k.c) {
      case 'shift': label = I(shiftOn ? 'shiftOn' : 'shift', 20); if (shiftOn) cls += ' on'; break;
      case 'bksp': label = I('bksp', 21); break;
      case '?123': label = '<span class="sym">?123</span>'; break;
      case 'space': label = '<span class="spacelbl">English</span>'; cls += ' space'; break;
      case 'action': label = I(action, 21); cls += ' action'; break;
      default: label = caps ? k.c.toUpperCase() : k.c;
    }
    h += `<div class="${cls}" style="left:${(k.x + 2.5).toFixed(1)}px;top:${k.y}px;width:${(k.w - 5).toFixed(1)}px;height:${KH}px">${k.hint ? `<i class="hint">${k.hint}</i>` : ''}<span class="lbl">${label}</span></div>`;
  }
  if (trail) h += trailSvg(keys, trail);
  h += `</div><div class="gesture"><i></i></div></div>`;
  return h;
}

/* --------------------------------------------------------------- shared chrome */
const statusBar = () => `<div class="sb"><span>9:41</span><span class="sbi">${I('bolt', 12)} 82%</span></div>`;
const phone = (theme, inner, cls = '') => `<div class="phone ${theme} ${cls}">${statusBar()}${inner}</div>`;
const frame = (n, title, note, body) => `<figure class="frame"><figcaption><span class="fnum">${n}</span><b>${title}</b><span>${note}</span></figcaption>${body}</figure>`;

function tabbar(d, active) {
  const tabs = [['home', 'Home'], ['cards', 'Review'], ['list', 'History'], ['chart', 'Insights']];
  if (d.layout === 'transcript') {
    return `<nav class="pillnav"><div class="pill">${tabs.filter(t => t[0] !== 'cards').map(([i, l]) => `<button class="${l === active ? 'on' : ''}">${I(i, 20)}<span>${l}</span></button>`).join('')}</div><button class="orb">${I('cards', 20)}<b>7</b></button></nav>`;
  }
  return `<nav class="tabbar">${tabs.map(([i, l]) => `<button class="${l === active ? 'on' : ''}">${I(i, 21)}<span>${l}</span>${l === 'Review' ? '<i class="badge">7</i>' : ''}</button>`).join('')}</nav>`;
}

function bars(vals, { w = 300, h = 84, labels = [], hi = vals.length - 1 } = {}) {
  const max = Math.max(...vals) * 1.1, n = vals.length, gap = 8, bw = (w - gap * (n - 1)) / n;
  let s = `<svg class="bars" width="${w}" height="${h + 18}" viewBox="0 0 ${w} ${h + 18}">`;
  vals.forEach((v, i) => {
    const bh = (v / max) * h, x = i * (bw + gap), y = h - bh;
    s += `<path d="M${x} ${h}V${y + 4}a4 4 0 0 1 4-4h${bw - 8}a4 4 0 0 1 4 4V${h}z" class="${i === hi ? 'hi' : ''}"><title>${labels[i] || ''}: ${v}</title></path>`;
  });
  s += `<line x1="0" x2="${w}" y1="${h + .5}" y2="${h + .5}" class="base"/>`;
  if (labels.length) {
    s += `<text x="0" y="${h + 14}" class="axl">${labels[0]}</text><text x="${w}" y="${h + 14}" text-anchor="end" class="axl">${labels[n - 1]}</text>`;
  }
  return s + '</svg>';
}
const WEEKS = ['Oct 5', 'Oct 12', 'Oct 19', 'Oct 26', 'Nov 2', 'Nov 9', 'Nov 16', 'This wk'];
const ERR = [9.8, 9.1, 8.7, 8.9, 7.6, 7.2, 6.4, 5.9];

/* --------------------------------------------------------------- host apps (not Echo) */
function hostChat() {
  return `<div class="host chat">
    <div class="hbar">${I('back', 20)}<i class="av">P</i><div><b>Priya</b><span>online</span></div></div>
    <div class="thread">
      <p class="in">Hey, did you get a chance to look at the Q4 deck?</p>
      <p class="out">Not yet, was in calls whole day</p>
      <p class="in">No worries. Need it before the review on Monday 🙏</p>
    </div>
    <div class="compose"><div class="field">Sure, I'll send the updated deck by <u>tomorrow</u><i class="caret"></i></div></div>
  </div>`;
}
function hostMail() {
  return `<div class="host mail">
    <div class="hbar">${I('back', 20)}<b>Compose</b><span class="grow"></span>${I('send', 20)}</div>
    <div class="mrow"><span>From</span>me@work.example</div>
    <div class="mrow"><span>To</span><i class="chip">Arjun Rao</i></div>
    <div class="mrow focus"><span>Subject</span><i class="caret"></i><em>Subject</em></div>
    <div class="mbody">Compose email</div>
  </div>`;
}

/* --------------------------------------------------------------- Echo screens */
const ORIGINAL = 'i will revert back to you by tomorrow evening, kindly do the needful';

function home(d, theme) {
  const head = `<header class="top"><div class="brand">${d.mark(22)}<b>Echo</b></div><span class="capstate"><i class="rec"></i>Capturing</span></header>`;
  const focus = `<section class="block focus">
      <p class="eyebrow">This week's focus</p>
      <div class="row gap8"><span class="tag">article</span><span class="muted sm">missed 11 times this week</span></div>
      <p class="sent">I sent ${ins('the')} deck to ${ins('the')} client yesterday.</p></section>`;
  const recent = `<section class="block">
      <div class="row between"><p class="eyebrow">New corrections</p><span class="link">See all</span></div>
      <div class="item"><div class="meta">WhatsApp · 9:42 PM</div><p class="sent sm2">We need to discuss ${del('about')} the timeline before ${sw('monday', 'Monday')}.</p><div class="row gap6"><span class="tag">extra-word</span><span class="tag">capitalization</span></div></div>
      <div class="item"><div class="meta">Slack · 6:10 PM</div><p class="sent sm2">I will ${sw('revert back', 'get back')} to you by tomorrow evening.</p><div class="row gap6"><span class="tag">indian-english</span></div></div>
    </section>`;
  const chart = `<section class="block">
      <div class="row between"><p class="eyebrow">Errors per 100 words</p><span class="muted sm">8 weeks</span></div>
      <div class="row between end"><p class="kpi">5.9 <span class="delta">${I('down', 13)} 40%</span></p></div>
      ${bars(ERR, { w: 312, h: 54, labels: WEEKS })}</section>`;

  if (d.layout === 'margin') {
    return phone(theme, `<div class="app">${head}<div class="scroll">
      <p class="eyebrow">Thursday, 26 November</p>
      <h1 class="display">7 cards due</h1>
      <p class="muted">3 new from last night · about 4 minutes</p>
      <button class="btn primary wide">Start review</button>
      <div class="stats"><div><b>12</b><span>day streak</span></div><div><b>5</b><span>new corrections</span></div><div><b>142</b><span>messages this month</span></div></div>
      ${focus}${chart}${recent}</div>${tabbar(d, 'Home')}</div>`);
  }
  if (d.layout === 'tide') {
    return phone(theme, `<div class="app">${head}<div class="scroll">
      <div class="hero"><div><p class="eyebrow">Due today · Thu 26 Nov</p><p class="huge">7</p><p class="muted">cards · 3 new from last night</p></div><button class="playbtn">${I('play', 26)}</button></div>
      <div class="stats line"><div><b>12</b><span>day streak</span></div><div><b>5</b><span>new</span></div><div><b>5.9</b><span>errors/100w</span></div></div>
      ${chart.replace('<p class="kpi">5.9 ', '<p class="kpi sm">down from 9.8 ')}${focus}${recent}</div>${tabbar(d, 'Home')}</div>`);
  }
  // transcript: your own messages, each echoed back
  return phone(theme, `<div class="app">
    <header class="top"><div class="brand">${d.mark(22)}<b>Echo</b></div><span class="capstate"><i class="rec"></i>Capturing</span></header>
    <div class="ticker"><div><span class="muted sm">Errors / 100 words</span><b>5.9</b><span class="delta">${I('down', 12)} 40%</span></div>${bars(ERR, { w: 108, h: 26 })}<div class="streak">${I('flame', 15)}<b>12</b></div></div>
    <div class="scroll feed">
      <div class="focusbar"><span class="eyebrow">Focus this week</span><span class="tag">article</span><span class="muted sm">11 misses</span></div>
      <div class="daysep"><span>Today</span></div>
      <div class="pair">
        <p class="meta right">WhatsApp · Priya · 9:42 PM</p>
        <p class="bubble mine">we need to discuss about the timeline before monday</p>
        <div class="echo"><i class="eline"></i><p>We need to discuss ${del('about')} the timeline before ${sw('monday', 'Monday')}.</p><div class="row gap6"><span class="tag">extra-word</span><span class="tag">capitalization</span><span class="link sm">Why?</span></div></div>
      </div>
      <div class="pair">
        <p class="meta right">Slack · #design · 6:10 PM</p>
        <p class="bubble mine">i will revert back to you by tomorrow evening</p>
        <div class="echo"><i class="eline"></i><p>I will ${sw('revert back', 'get back')} to you by tomorrow evening.</p><div class="row gap6"><span class="tag">indian-english</span><span class="link sm">Why?</span></div></div>
      </div>
      <div class="pair">
        <p class="meta right">Gmail · 2:15 PM</p>
        <p class="bubble mine">Thanks for the quick turnaround, the numbers look good to me.</p>
        <div class="echo clean"><i class="eline"></i><p class="row gap6">${I('check', 15)} Clean. Counts toward today.</p></div>
      </div>
    </div>${tabbar(d, 'Home')}</div>`);
}

function homeEmpty(d, theme) {
  return phone(theme, `<div class="app"><header class="top"><div class="brand">${d.mark(22)}<b>Echo</b></div><span class="capstate"><i class="rec"></i>Capturing</span></header>
    <div class="scroll">
      <div class="empty">
        <div class="emptymark">${d.mark(48)}</div>
        <h2 class="display md">Nothing to review yet</h2>
        <p class="muted">Keep typing as usual. Tonight the model on your Mac reads what you sent, and your first corrections show up here.</p>
      </div>
      <section class="block checklist">
        <p class="eyebrow">Setup</p>
        <div class="ck done">${I('check', 16)}<span>Echo is your keyboard</span></div>
        <div class="ck done">${I('check', 16)}<span>Signed in · synced 2 min ago</span></div>
        <div class="ck live"><i class="rec"></i><span>3 messages captured, waiting to be corrected</span></div>
        <div class="ck todo"><i class="ring"></i><span>No correction run yet<small>Runs nightly on your Mac, or choose Correct now there</small></span></div>
        <div class="ck warn"><i class="ring"></i><span>9 banking and UPI apps are skipped<small class="link">Review the denylist</small></span></div>
      </section>
    </div>${tabbar(d, 'Home')}</div>`);
}

function reviewTry(d, theme) {
  const bubble = d.layout === 'transcript';
  return phone(theme, `<div class="app review">
    <header class="top slim">${I('back', 20)}<div class="prog"><i style="width:28%"></i></div><span class="muted sm mono">2 / 7</span></header>
    <div class="scroll tight">
      <p class="eyebrow">You wrote · Slack · Tue</p>
      <p class="${bubble ? 'bubble mine solo' : 'sent lg'}">${ORIGINAL}</p>
      <p class="eyebrow mt">Your fix</p>
      <div class="attempt">I will get back to you by tomorrow evening<i class="caret"></i></div>
      <p class="muted sm">Fix it yourself first, then compare.</p>
      <div class="row between mt"><button class="btn ghost">Skip</button><button class="btn primary">Compare</button></div>
    </div>
    ${keyboard({ mode: 'suggest', strip: ['evening', 'evening.', 'evenings'], action: 'enter', theme })}
  </div>`, 'withkb');
}

function reviewReveal(d, theme) {
  const bubble = d.layout === 'transcript';
  const minimal = `${sw('i', 'I')} will ${sw('revert back', 'get back')} to you by tomorrow evening${sw(', kindly do the needful', '.')}`;
  return phone(theme, `<div class="app review">
    <header class="top slim">${I('back', 20)}<div class="prog"><i style="width:28%"></i></div><span class="muted sm mono">2 / 7</span></header>
    <div class="scroll tight">
      ${bubble ? `<p class="meta right">You wrote · Slack · Tue</p><p class="bubble mine">${ORIGINAL}</p>
        <p class="meta right">Your fix</p><p class="bubble mine attempt-b">I will get back to you by tomorrow evening</p>
        <div class="echo big"><i class="eline"></i><p class="eyebrow">Minimal fix</p><p>${minimal}</p><p class="eyebrow mt">Natural</p><p class="nat">I'll get back to you by tomorrow evening.</p></div>`
      : `<p class="eyebrow">Your fix</p><p class="sent mine-attempt">I will get back to you by tomorrow evening</p>
        <p class="score">${I('check', 14)} You caught 2 of 3</p>
        <p class="eyebrow mt">Minimal fix</p><p class="sent lg">${minimal}</p>
        <p class="eyebrow mt">Natural</p><p class="sent nat">I'll get back to you by tomorrow evening.</p>`}
      <div class="issues">
        <div class="iss"><div class="row gap6"><i class="sev major"></i><span class="tag">indian-english</span><span class="sevl">major</span></div><p><b>"Revert back"</b> isn't used this way outside India. Say <b>"get back to you"</b>.</p></div>
        <div class="iss"><div class="row gap6"><i class="sev major"></i><span class="tag">indian-english</span><span class="sevl">major</span></div><p><b>"Do the needful"</b> sounds old-fashioned. Ask for the exact thing, or drop it.</p></div>
        <div class="iss"><div class="row gap6"><i class="sev style"></i><span class="tag">capitalization</span><span class="sevl">style</span></div><p>Start with a capital <b>I</b>. Fine to skip in casual chat.</p></div>
      </div>
    </div>
    <div class="rate"><button><b>Missed</b><span>tomorrow</span></button><button><b>Partly</b><span>3 days</span></button><button class="best"><b>Got it</b><span>9 days</span></button></div>
  </div>`);
}

function entryDetail(d, theme) {
  return phone(theme, `<div class="app">
    <header class="top slim">${I('back', 20)}<div class="ttl"><b>WhatsApp · Priya</b><span>Thu 26 Nov, 9:42 PM</span></div><span class="grow"></span>${I('star', 20)}${I('more', 20)}</header>
    <div class="scroll tight">
      <div class="row between"><p class="eyebrow">Original</p><span class="scorepill">Score 64</span></div>
      <p class="sent orig">Can you send me the updated deck, i didnt received it yet. Also we need to discuss about the timeline before monday</p>
      <p class="eyebrow mt">Minimal fix</p>
      <p class="sent lg">Can you send me the updated deck${sw(',', '?')} ${sw('i didnt received', "I didn't receive")} it yet. Also${ins(',')} we need to discuss ${del('about')} the timeline before ${sw('monday', 'Monday.')}</p>
      <p class="eyebrow mt">Natural</p>
      <p class="sent nat">Could you send me the updated deck? I haven't received it yet. We also need to go over the timeline before Monday.</p>
      <p class="eyebrow mt">4 issues</p>
      <div class="issues compact">
        <div class="iss"><div class="row gap6"><i class="sev major"></i><span class="pair-s">${sw('didnt received', "didn't receive")}</span><span class="tag">verb-tense</span></div><p>After "didn't", use the base verb: receive.</p></div>
        <div class="iss"><div class="row gap6"><i class="sev major"></i><span class="pair-s">${del('discuss about')}${ins('discuss')}</span><span class="tag">extra-word</span></div><p>"Discuss" already means "talk about".</p></div>
        <div class="iss"><div class="row gap6"><i class="sev minor"></i><span class="pair-s">${sw(',', '?')}</span><span class="tag">punctuation</span></div><p>It's a question, so end it with "?".</p></div>
      </div>
      <div class="aclog"><p class="eyebrow">Autocorrect caught</p><p class="mono sm">${sw('recieved', 'received')}</p></div>
      <div class="typing mono"><span>23 words</span><span>14 ⌫</span><span>6 swiped</span><span>48 s</span></div>
    </div>
    <div class="actions"><button>${I('phrase', 18)}Save phrase</button><button>${I('refresh', 18)}Re-run</button><button class="danger">${I('trash', 18)}Delete</button></div>
  </div>`);
}

function insights(d, theme) {
  const tags = [['article', 31], ['preposition', 24], ['verb-tense', 19], ['indian-english', 14], ['extra-word', 9], ['spelling', 8]];
  const max = 31;
  return phone(theme, `<div class="app">
    <header class="top"><h2 class="display sm">Insights</h2><div class="seg"><button class="on">8 wk</button><button>6 mo</button><button>All</button></div></header>
    <div class="scroll tight">
      <section class="block first">
        <p class="eyebrow">Errors per 100 words</p>
        <p class="kpi xl">5.9 <span class="delta">${I('down', 14)} 40% since Oct</span></p>
        ${bars(ERR, { w: 312, h: 92, labels: WEEKS })}
      </section>
      <section class="block">
        <div class="row between"><p class="eyebrow">Mistakes by tag</p><span class="muted sm">105 total</span></div>
        <div class="hbars">${tags.map(([t, v]) => `<div class="hb"><span class="tagname">${t}</span><span class="track"><i style="width:${(v / max) * 100}%"></i></span><b class="mono">${v}</b></div>`).join('')}</div>
      </section>
      <section class="block">
        <p class="eyebrow">Repeated most</p>
        <div class="rep"><span>${del('discuss about')}${ins('discuss')}</span><b class="mono">×9</b></div>
        <div class="rep"><span>${sw('revert back', 'get back')}</span><b class="mono">×7</b></div>
        <div class="rep"><span>${sw('since 2 days', 'for 2 days')}</span><b class="mono">×5</b></div>
      </section>
      <section class="block">
        <p class="eyebrow">Most misspelled</p>
        <div class="row gap6 wrap"><span class="tag">recieve ×6</span><span class="tag">definately ×4</span><span class="tag">occured ×3</span><span class="tag">seperate ×3</span></div>
      </section>
    </div>${tabbar(d, 'Insights')}</div>`);
}

function kbDark(d) {
  return phone('t-dark host-dark', `${hostChat()}${keyboard({ mode: 'suggest', strip: ["tomorrow's", 'tomorrow', 'Tomorrow'], trail: 'tomorrow', action: 'send', theme: 't-dark' })}`, 'withkb');
}
function kbLight(d) {
  return phone('t-light host-light', `${hostMail()}${keyboard({ mode: 'toolbar', caps: true, shiftOn: true, action: 'next', theme: 't-light' })}`, 'withkb');
}

/* --------------------------------------------------------------- direction configs */
const BASE_CSS = String.raw`
*{box-sizing:border-box;margin:0;padding:0}
button{font:inherit;color:inherit;background:none;border:0;cursor:default}
html,body{background:var(--page);color:var(--page-ink)}
body{font-family:var(--sans);-webkit-font-smoothing:antialiased;font-feature-settings:"tnum" 0}
.wrap-all{display:grid;grid-template-columns:minmax(0,560px) minmax(0,1fr);gap:56px;padding:56px 64px;max-width:2400px;margin:0 auto}
.spec{position:sticky;top:40px;align-self:start;display:flex;flex-direction:column;gap:28px}
.spec h1{font:600 44px/1.05 var(--display);letter-spacing:-.02em}
.spec .num{font:500 13px var(--mono);color:var(--page-ink-3);letter-spacing:.08em;text-transform:uppercase}
.spec .idea{font:400 21px/1.4 var(--text);color:var(--page-ink-2)}
.spec h3{font:600 12px var(--sans);letter-spacing:.09em;text-transform:uppercase;color:var(--page-ink-3);margin-bottom:12px}
.spec ul{list-style:none;display:flex;flex-direction:column;gap:8px;font-size:15px;line-height:1.45;color:var(--page-ink-2)}
.spec li b{color:var(--page-ink)}
.swatches{display:grid;grid-template-columns:repeat(2,1fr);gap:12px}
.swset{border-radius:14px;padding:14px;display:flex;flex-direction:column;gap:8px;border:1px solid var(--line-2);background:var(--bg)}
.swset .lbl{font:600 11px var(--mono);letter-spacing:.06em;text-transform:uppercase;color:var(--ink-3)}
.sw{display:flex;align-items:center;gap:10px;font:500 12px var(--mono);color:var(--ink-2)}
.sw i{width:26px;height:26px;border-radius:7px;border:1px solid var(--line-2);flex:none}
.typespec{display:flex;flex-direction:column;gap:6px;color:var(--page-ink)}
.typespec .t1{font:var(--h-weight) 30px/1.1 var(--display);letter-spacing:-.015em}
.typespec .t2{font:400 18px/1.45 var(--text)}
.typespec .t3{font:500 13px var(--sans);color:var(--page-ink-2)}
.typespec .t4{font:500 12px var(--mono);color:var(--page-ink-3)}
.keyspec{display:flex;gap:14px;align-items:flex-end}
.keyspec .k{position:relative}
.keyspec .kcap{font:500 11px var(--mono);color:var(--page-ink-3);margin-top:8px;text-align:center}
.gallery{display:grid;grid-template-columns:repeat(4,360px);gap:56px 36px;justify-content:start}
.frame{display:flex;flex-direction:column;gap:14px}
.frame figcaption{display:flex;flex-direction:column;gap:2px;min-height:58px}
.frame figcaption b{font:600 15px var(--sans);color:var(--page-ink)}
.frame figcaption span{font-size:13px;color:var(--page-ink-3);line-height:1.35}
.frame .fnum{font:500 11px var(--mono)!important;letter-spacing:.08em}
@media (max-width:1900px){.gallery{grid-template-columns:repeat(3,360px)}}
@media (max-width:1500px){.wrap-all{grid-template-columns:1fr}.spec{position:static}.gallery{grid-template-columns:repeat(auto-fill,360px)}}
@media (max-width:640px){.wrap-all{padding:32px 16px}.gallery{grid-template-columns:1fr;justify-items:center}.frame{width:100%;max-width:360px}.phone{transform-origin:top left}}

/* phone */
.phone{width:360px;height:760px;border-radius:30px;overflow:hidden;position:relative;background:var(--bg);color:var(--ink);box-shadow:0 0 0 1px var(--line-2),0 40px 80px -40px rgba(0,0,0,.55);display:flex;flex-direction:column;font-family:var(--sans);font-size:14px}
.sb{height:30px;flex:none;display:flex;justify-content:space-between;align-items:center;padding:0 22px;font:600 12px var(--sans);color:var(--ink-2)}
.sbi{display:flex;align-items:center;gap:3px}
.app{flex:1;display:flex;flex-direction:column;min-height:0;position:relative}
.scroll{flex:1;overflow:hidden;padding:4px 20px 20px;display:flex;flex-direction:column;gap:12px;-webkit-mask-image:linear-gradient(#000 88%,transparent);mask-image:linear-gradient(#000 88%,transparent)}
.scroll.tight{gap:8px}
.scroll>*{flex:none}
.top{height:52px;flex:none;display:flex;align-items:center;justify-content:space-between;padding:0 20px;gap:12px}
.top.slim{height:48px;color:var(--ink-2)}
.brand{display:flex;align-items:center;gap:8px;font:var(--h-weight) 18px var(--display);letter-spacing:-.01em;color:var(--ink)}
.capstate{display:flex;align-items:center;gap:6px;font:500 12px var(--sans);color:var(--ink-2);padding:5px 10px;border-radius:999px;background:var(--surface)}
.rec{width:7px;height:7px;border-radius:50%;background:var(--rec);box-shadow:0 0 0 3px var(--rec-dim);flex:none;display:inline-block}
.rec.small{width:6px;height:6px;box-shadow:none;position:absolute;top:7px;right:7px}
.eyebrow{font:600 11px var(--sans);letter-spacing:.08em;text-transform:uppercase;color:var(--ink-3)}
.muted{color:var(--ink-2);line-height:1.45}
.sm{font-size:12px}
.mono{font-family:var(--mono);font-feature-settings:"tnum"}
.mt{margin-top:10px}
.row{display:flex;align-items:center}.between{justify-content:space-between}.end{align-items:flex-end}.wrap{flex-wrap:wrap}
.gap6{gap:6px}.gap8{gap:8px}.grow{flex:1}
.link{color:var(--accent-ink);font-weight:600;font-size:12px}
.display{font:var(--h-weight) 34px/1.08 var(--display);letter-spacing:-.02em;color:var(--ink)}
.display.md{font-size:26px}.display.sm{font-size:24px}
.btn{height:44px;padding:0 18px;border-radius:var(--r-btn);font:600 14px var(--sans);display:inline-flex;align-items:center;justify-content:center;gap:8px}
.btn.primary{background:var(--accent);color:var(--on-accent)}
.btn.ghost{color:var(--ink-2);border:1px solid var(--line-2)}
.btn.wide{width:100%;margin-top:6px;height:48px}
.stats{display:grid;grid-template-columns:repeat(3,1fr);border-top:1px solid var(--line);border-bottom:1px solid var(--line);padding:12px 0;margin-top:4px}
.stats div{display:flex;flex-direction:column;gap:2px;padding-left:12px;border-left:1px solid var(--line)}
.stats div:first-child{border-left:0;padding-left:0}
.stats b{font:600 20px var(--mono);font-feature-settings:"tnum";color:var(--ink)}
.stats span{font-size:11.5px;color:var(--ink-3);line-height:1.25}
.block{display:flex;flex-direction:column;gap:8px;padding-top:14px;border-top:1px solid var(--line)}
.block.first{border-top:0;padding-top:4px}
.tag{font:500 11px var(--mono);padding:3px 8px;border-radius:999px;background:var(--surface-2);color:var(--ink-2);white-space:nowrap}
.sent{font:400 var(--text-size)/1.5 var(--text);color:var(--ink)}
.sent.sm2{font-size:calc(var(--text-size) - 1.5px)}
.sent.lg{font-size:calc(var(--text-size) + 1.5px);line-height:1.55}
.sent.orig{color:var(--ink-2)}
.sent.nat{color:var(--ink);padding-left:12px;border-left:2px solid var(--ins)}
del{color:var(--del);text-decoration:line-through;text-decoration-thickness:1.5px;text-decoration-color:var(--del);background:var(--del-dim);border-radius:3px;padding:0 2px}
ins{color:var(--ins-ink);text-decoration:none;background:var(--ins-dim);border-radius:3px;padding:0 2px;box-shadow:inset 0 -1.5px 0 var(--ins)}
del+ins{margin-left:2px}
.kpi{font:600 28px var(--mono);font-feature-settings:"tnum";display:flex;align-items:center;gap:10px;color:var(--ink)}
.kpi.sm{font:500 12px var(--sans);color:var(--ink-3)}
.kpi.xl{font-size:40px;letter-spacing:-.02em}
.delta{font:600 12px var(--sans);color:var(--good);display:inline-flex;align-items:center;gap:2px}
.bars path{fill:var(--bar)}.bars path.hi{fill:var(--accent)}
.bars .base{stroke:var(--line-2)}.bars .axl{font:500 10px var(--mono);fill:var(--ink-3)}
.item{display:flex;flex-direction:column;gap:6px;padding:10px 0;border-bottom:1px solid var(--line)}
.meta{font:500 11.5px var(--sans);color:var(--ink-3)}
.meta.right{text-align:right}
.tabbar{flex:none;height:72px;display:grid;grid-template-columns:repeat(4,1fr);border-top:1px solid var(--line);background:var(--bg);padding-bottom:10px}
.tabbar button{display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;font:500 11px var(--sans);color:var(--ink-3);position:relative}
.tabbar button.on{color:var(--ink)}
.tabbar button.on .ic{color:var(--accent)}
.tabbar .badge{position:absolute;top:9px;left:calc(50% + 6px);font:700 10px var(--mono);font-style:normal;background:var(--accent);color:var(--on-accent);border-radius:999px;padding:1px 5px}
/* empty */
.empty{display:flex;flex-direction:column;gap:10px;padding:36px 4px 20px}
.emptymark{opacity:.9;margin-bottom:8px}
.checklist .ck{display:flex;gap:12px;align-items:flex-start;padding:10px 0;border-bottom:1px solid var(--line);font-size:13.5px;line-height:1.4}
.ck .ic{color:var(--good);flex:none;margin-top:1px}
.ck .rec{margin:5px 4px 0 4px}
.ck .ring{width:14px;height:14px;border-radius:50%;border:1.5px solid var(--ink-3);flex:none;margin-top:2px;margin-left:1px}
.ck.warn .ring{border-color:var(--amber)}
.ck span{display:flex;flex-direction:column;gap:2px}
.ck small{font-size:12px;color:var(--ink-3)}
.ck small.link{color:var(--accent-ink)}
/* review */
.prog{flex:1;height:4px;border-radius:2px;background:var(--surface-2);overflow:hidden}
.prog i{display:block;height:100%;background:var(--accent);border-radius:2px}
.attempt{min-height:68px;border-radius:12px;border:1.5px solid var(--accent);padding:10px 12px;font:400 var(--text-size)/1.5 var(--text);background:var(--surface)}
.caret{display:inline-block;width:2px;height:1.15em;background:var(--accent);vertical-align:text-bottom;margin-left:1px;border-radius:1px}
.mine-attempt{color:var(--ink-2);font-style:var(--attempt-style)}
.score{display:flex;align-items:center;gap:6px;font:600 12px var(--sans);color:var(--good)}
.issues{display:flex;flex-direction:column;margin-top:6px;border-top:1px solid var(--line)}
.iss{display:flex;flex-direction:column;gap:5px;padding:10px 0;border-bottom:1px solid var(--line)}
.iss p{font-size:13px;line-height:1.45;color:var(--ink-2)}
.iss p b{color:var(--ink);font-weight:600}
.issues.compact .iss{padding:8px 0}
.sev{width:8px;height:8px;border-radius:50%;flex:none}
.sev.major{background:var(--del)}.sev.minor{background:var(--amber)}.sev.style{background:transparent;border:1.5px solid var(--ink-3)}
.sevl{font:500 11px var(--sans);color:var(--ink-3)}
.pair-s{font:500 13px var(--text);margin-right:auto}
.rate{flex:none;display:grid;grid-template-columns:repeat(3,1fr);gap:8px;padding:10px 16px 22px;border-top:1px solid var(--line);background:var(--bg)}
.rate button{height:56px;border-radius:var(--r-btn);border:1px solid var(--line-2);display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px}
.rate b{font:600 14px var(--sans)}
.rate span{font:500 11px var(--mono);color:var(--ink-3)}
.rate button.best{background:var(--accent);color:var(--on-accent);border-color:transparent}
.rate button.best span{color:var(--on-accent);opacity:.75}
/* entry */
.ttl{display:flex;flex-direction:column;gap:1px}
.ttl b{font:600 14px var(--sans);color:var(--ink)}
.ttl span{font-size:11.5px;color:var(--ink-3)}
.top.slim .ic{flex:none}
.scorepill{font:600 11px var(--mono);padding:3px 8px;border-radius:999px;background:var(--amber-dim);color:var(--amber-ink)}
.aclog{display:flex;align-items:center;justify-content:space-between;padding:10px 12px;border-radius:10px;background:var(--surface);margin-top:6px}
.typing{display:flex;justify-content:space-between;font-size:11.5px;color:var(--ink-3);padding:6px 2px}
.actions{flex:none;display:grid;grid-template-columns:repeat(3,1fr);border-top:1px solid var(--line);padding:8px 8px 22px;background:var(--bg)}
.actions button{display:flex;flex-direction:column;align-items:center;gap:4px;font:500 12px var(--sans);color:var(--ink-2);padding:6px}
.actions .danger{color:var(--del)}
/* insights */
.seg{display:flex;background:var(--surface);border-radius:999px;padding:3px}
.seg button{font:600 12px var(--sans);padding:6px 11px;border-radius:999px;color:var(--ink-3)}
.seg button.on{background:var(--surface-3);color:var(--ink)}
.hbars{display:flex;flex-direction:column;gap:7px}
.hb{display:grid;grid-template-columns:104px 1fr 26px;align-items:center;gap:10px}
.tagname{font:500 12px var(--mono);color:var(--ink-2)}
.track{height:8px;border-radius:4px;background:var(--surface-2);overflow:hidden}
.track i{display:block;height:100%;background:var(--bar-strong);border-radius:0 4px 4px 0}
.hb:first-child .track i{background:var(--accent)}
.hb b{font-size:12px;text-align:right;color:var(--ink-2)}
.rep{display:flex;justify-content:space-between;align-items:center;padding:4px 0;font:400 14px var(--text)}
.rep b{font-size:12px;color:var(--ink-3)}

/* host apps (other people's apps, deliberately neutral) */
.host{flex:1;display:flex;flex-direction:column;min-height:0;font-family:-apple-system,system-ui,sans-serif}
.host-dark .host{background:#121212;color:#e8e8e8}
.host-light .host{background:#ffffff;color:#1d1d1f}
.hbar{height:52px;display:flex;align-items:center;gap:10px;padding:0 14px;font-size:15px}
.host-dark .hbar{background:#1b1b1b}
.hbar div{display:flex;flex-direction:column}.hbar span{font-size:11px;opacity:.6}
.av{width:30px;height:30px;border-radius:50%;background:#3a4a5a;display:grid;place-items:center;font:600 13px sans-serif;font-style:normal}
.thread{flex:1;display:flex;flex-direction:column;justify-content:flex-end;gap:6px;padding:12px}
.thread p{max-width:78%;padding:8px 11px;border-radius:14px;font-size:14px;line-height:1.35}
.thread .in{background:#262626;align-self:flex-start;border-bottom-left-radius:4px}
.thread .out{background:#2b3645;align-self:flex-end;border-bottom-right-radius:4px}
.compose{padding:8px 10px 10px}
.field{background:#222;border-radius:20px;padding:10px 14px;font-size:15px;line-height:1.35}
.field u{text-decoration:underline;text-decoration-color:#888;text-underline-offset:3px}
.host .caret{background:var(--accent)}
.mail .mrow{display:flex;align-items:center;gap:10px;padding:13px 16px;border-bottom:1px solid #ececec;font-size:14px}
.mail .mrow span{color:#777;width:56px}
.mail .chip{font-style:normal;background:#eef0f3;border-radius:999px;padding:3px 10px;font-size:13px}
.mail .mrow.focus em{font-style:normal;color:#aaa;margin-left:-8px}
.mail .mbody{padding:14px 16px;color:#aaa;font-size:14px}

/* keyboard */
.kb{flex:none;background:var(--kb-bg);color:var(--key-ink);font-family:var(--key-font)}
.strip{height:46px;display:flex;align-items:center}
.toolbar,.suggest{display:flex;align-items:center;width:100%;height:100%;padding:0 6px}
.toolbar{justify-content:space-between}
.tb{width:42px;height:40px;display:grid;place-items:center;color:var(--key-ink-2);border-radius:10px;position:relative}
.cap{display:flex;align-items:center;gap:7px;height:30px;padding:0 11px;border-radius:999px;background:var(--key);font:600 12px var(--sans);color:var(--key-ink);box-shadow:var(--key-shadow)}
.sugs{flex:1;display:grid;grid-template-columns:1fr 1fr 1fr;align-items:center;height:30px}
.sugs span,.sugs b{text-align:center;font-size:16px;overflow:hidden;white-space:nowrap;text-overflow:ellipsis;padding:0 4px}
.sugs span{color:var(--key-ink-2);font-weight:400}
.sugs b{font-weight:600;color:var(--key-ink);border-left:1px solid var(--line-2);border-right:1px solid var(--line-2)}
.keys{position:relative}
.key{position:absolute;border-radius:var(--key-r);background:var(--key);box-shadow:var(--key-shadow);display:grid;place-items:center;font-size:22px;font-weight:var(--key-weight);line-height:1}
.key.mod{background:var(--key-mod);font-size:15px}
.key.on{color:var(--accent-ink)}
.key .hint{position:absolute;top:3px;right:5px;font:500 9.5px var(--mono);font-style:normal;color:var(--key-ink-3)}
.key .sym{font:600 13px var(--sans)}
.key.space{background:var(--key)}
.spacelbl{font:500 11px var(--sans);color:var(--key-ink-3);letter-spacing:.04em}
.key.action{background:var(--accent);color:var(--on-accent)}
.key .lbl{display:grid;place-items:center}
.trail{position:absolute;inset:0;pointer-events:none}
.gesture{height:22px;display:flex;justify-content:center;align-items:center}
.gesture i{width:108px;height:4px;border-radius:2px;background:var(--key-ink-3);opacity:.6}
.withkb .app{min-height:0}
`;

/* ---- direction-specific layout CSS ---- */
const CSS_TIDE = String.raw`
.hero{display:flex;align-items:flex-end;justify-content:space-between;padding:8px 0 4px}
.huge{font:300 104px/0.95 var(--mono);letter-spacing:-.06em;color:var(--ink);margin:2px 0 2px -4px}
.playbtn{width:68px;height:68px;border-radius:50%;background:var(--accent);color:var(--on-accent);display:grid;place-items:center;margin-bottom:22px;box-shadow:0 0 0 8px var(--accent-dim)}
.stats.line{margin-top:0}
.sent{letter-spacing:-.005em}
`;
const CSS_TRANSCRIPT = String.raw`
.ticker{flex:none;display:flex;align-items:center;justify-content:space-between;gap:10px;margin:0 16px 4px;padding:8px 12px;border-radius:14px;background:var(--surface)}
.ticker>div:first-child{display:flex;flex-direction:column;gap:0}
.ticker>div:first-child b{font:600 20px var(--mono);display:inline}
.ticker .delta{font-size:11px}
.ticker .bars .axl{display:none}
.streak{display:flex;align-items:center;gap:4px;color:var(--amber-ink);font:600 15px var(--mono)}
.feed{padding-top:8px;gap:6px;padding-bottom:90px}
.focusbar{display:flex;align-items:center;gap:8px;padding:8px 0}
.daysep{display:flex;align-items:center;gap:10px;color:var(--ink-3);font:600 11px var(--sans);letter-spacing:.08em;text-transform:uppercase;margin:4px 0}
.daysep::before,.daysep::after{content:"";flex:1;height:1px;background:var(--line)}
.pair{display:flex;flex-direction:column;gap:5px;margin-bottom:12px}
.bubble{font:400 14.5px/1.42 var(--text);padding:9px 13px;border-radius:18px;max-width:84%}
.bubble.mine{align-self:flex-end;background:var(--surface-2);color:var(--ink-2);border-bottom-right-radius:5px}
.bubble.mine.solo{max-width:92%}
.attempt-b{background:var(--surface)!important;border:1px dashed var(--line-2);color:var(--ink)!important}
.echo{position:relative;padding:4px 0 4px 16px;display:flex;flex-direction:column;gap:7px;max-width:92%}
.echo p{font:400 15px/1.5 var(--text);color:var(--ink)}
.echo .eline{position:absolute;left:0;top:6px;bottom:6px;width:2px;border-radius:2px;background:var(--accent)}
.echo.clean p{font:500 13px var(--sans);color:var(--good)}
.echo.clean .eline{background:var(--good);opacity:.5}
.echo.big{max-width:100%;padding:10px 0 10px 16px}
.echo.big .eyebrow{font-size:10.5px}
.echo .nat{color:var(--ink)}
.pillnav{position:absolute;left:16px;right:16px;bottom:16px;display:flex;align-items:center;gap:10px}
.pill{flex:1;display:flex;justify-content:space-around;height:58px;border-radius:29px;background:var(--surface-3);box-shadow:0 10px 30px -10px rgba(0,0,0,.5),0 0 0 1px var(--line)}
.pill button{display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;font:500 10.5px var(--sans);color:var(--ink-3);padding:0 10px}
.pill button.on{color:var(--ink)}
.orb{width:58px;height:58px;border-radius:50%;background:var(--accent);color:var(--on-accent);display:flex;flex-direction:column;align-items:center;justify-content:center;gap:0;box-shadow:0 10px 30px -10px rgba(0,0,0,.5)}
.orb b{font:700 12px var(--mono)}
.app.review .scroll{gap:6px}
`;

const D = [
  {
    file: '01-margin.html', n: '01', name: 'Margin', layout: 'margin',
    idea: 'A keyboard that feels like a patient teacher writing in the margin of your own letters.',
    why: [
      '<b>Your words are set like a letter.</b> Your messages are shown in a book serif, and corrections are marked on them like a red pen, so the review feels like reading, not like a dashboard.',
      '<b>Crimson ink on deep navy.</b> One red-pen accent for actions and deletions; inserted words get a quiet green underline.',
      '<b>Home is a page.</b> One line says what to do today ("7 cards due"), with the week\'s focus written underneath.',
    ],
    keyNote: 'Soft rounded keys (8 px) with a 1 px bottom edge. On press the key darkens to the modifier tone in 0 ms and a preview bubble rises in 120 ms. Haptic: one light tick (EFFECT_TICK).',
    css: '',
    mark: (s) => `<svg width="${s}" height="${s}" viewBox="0 0 32 32"><rect width="32" height="32" rx="9" fill="var(--ink)"/><text x="16" y="22.5" text-anchor="middle" font-family="Iowan Old Style,Charter,Georgia,serif" font-size="20" font-style="italic" fill="var(--bg)">e</text><path d="M8 25.5c4-1.6 11-1.8 16-.4" stroke="var(--accent)" stroke-width="2" fill="none" stroke-linecap="round"/></svg>`,
    tokens: {
      dark: {
        bg: '#0F1420', surface: '#161C2A', 'surface-2': '#1E2536', 'surface-3': '#262E42', line: 'rgba(214,222,240,.08)', 'line-2': 'rgba(214,222,240,.14)',
        ink: '#ECE8DF', 'ink-2': '#B4B3AD', 'ink-3': '#7E8292', accent: '#E0505B', 'accent-ink': '#F07F86', 'accent-dim': 'rgba(224,80,91,.16)', 'on-accent': '#FFFFFF',
        del: '#F07F86', 'del-dim': 'rgba(224,80,91,.14)', ins: '#6FBF99', 'ins-ink': '#A6DDC2', 'ins-dim': 'rgba(111,191,153,.12)',
        amber: '#E2B66B', 'amber-ink': '#EBC88A', 'amber-dim': 'rgba(226,182,107,.14)', good: '#7FCBA5', rec: '#E0505B', 'rec-dim': 'rgba(224,80,91,.22)',
        bar: '#2C3550', 'bar-strong': '#59627E',
        'kb-bg': '#0B0F18', key: '#232A3C', 'key-mod': '#171D2C', 'key-ink': '#ECE8DF', 'key-ink-2': '#A9ABB5', 'key-ink-3': '#6E7386', 'key-shadow': '0 1px 0 rgba(0,0,0,.55)', trail: '#F07F86',
      },
      light: {
        bg: '#F6F3EC', surface: '#FFFDF8', 'surface-2': '#ECE7DC', 'surface-3': '#E3DDD0', line: 'rgba(28,32,48,.08)', 'line-2': 'rgba(28,32,48,.15)',
        ink: '#1B2030', 'ink-2': '#4D5163', 'ink-3': '#7F8291', accent: '#B42535', 'accent-ink': '#A61F2F', 'accent-dim': 'rgba(180,37,53,.1)', 'on-accent': '#FFFFFF',
        del: '#B42535', 'del-dim': 'rgba(180,37,53,.08)', ins: '#2E8360', 'ins-ink': '#1F6B4C', 'ins-dim': 'rgba(46,131,96,.1)',
        amber: '#B57A12', 'amber-ink': '#8E5F0C', 'amber-dim': 'rgba(181,122,18,.12)', good: '#2E8360', rec: '#C42B3B', 'rec-dim': 'rgba(196,43,59,.18)',
        bar: '#DCD6C9', 'bar-strong': '#9A9EAD',
        'kb-bg': '#E6E1D6', key: '#FFFDF8', 'key-mod': '#D3CDBF', 'key-ink': '#1B2030', 'key-ink-2': '#4D5163', 'key-ink-3': '#8A8C98', 'key-shadow': '0 1px 0 rgba(28,32,48,.22)', trail: '#B42535',
      },
    },
    fonts: { display: 'var(--serif)', text: 'var(--serif)', hWeight: 500, textSize: '16px', keyFont: 'var(--sans)', keyWeight: 400, keyR: '8px', btnR: '12px', attemptStyle: 'italic' },
  },
  {
    file: '02-tide.html', n: '02', name: 'Tide', layout: 'tide',
    idea: 'A calm, precise instrument that plays your words back a little clearer each week.',
    why: [
      '<b>Numbers lead.</b> A single big figure (cards due) on true black, with one gold button. You glance at it and go.',
      '<b>One typeface family.</b> A neutral sans for everything, with mono figures, so the gold, the diff and the trail are the only things that stand out.',
      '<b>Gold only means "act now".</b> The review button, the send key, the latest week and the swipe trail. Deletions are a soft rose and insertions a soft green.',
    ],
    keyNote: 'Flat keys with 6 px corners and no borders, set on true black. On press a gold-tinted flash fades in 90 ms and the preview bubble is the key itself, scaled up 1.6×. Haptic: one crisp click (EFFECT_CLICK) at 60% strength.',
    css: CSS_TIDE,
    mark: (s) => `<svg width="${s}" height="${s}" viewBox="0 0 32 32" fill="none" stroke-linecap="round"><circle cx="10" cy="16" r="3.2" fill="var(--accent)"/><path d="M16 9.5a9 9 0 0 1 0 13" stroke="var(--ink)" stroke-width="2.2"/><path d="M21.5 5.5a14.5 14.5 0 0 1 0 21" stroke="var(--ink)" stroke-opacity=".5" stroke-width="2.2"/></svg>`,
    tokens: {
      dark: {
        bg: '#000000', surface: '#111113', 'surface-2': '#1A1A1D', 'surface-3': '#242428', line: 'rgba(255,255,255,.07)', 'line-2': 'rgba(255,255,255,.13)',
        ink: '#EDEDEF', 'ink-2': '#A5A5AD', 'ink-3': '#6C6C75', accent: '#F2C14E', 'accent-ink': '#F5CF73', 'accent-dim': 'rgba(242,193,78,.14)', 'on-accent': '#1C1400',
        del: '#EE8A86', 'del-dim': 'rgba(238,138,134,.13)', ins: '#86C997', 'ins-ink': '#B3E0BE', 'ins-dim': 'rgba(134,201,151,.12)',
        amber: '#F2C14E', 'amber-ink': '#F5CF73', 'amber-dim': 'rgba(242,193,78,.14)', good: '#86C997', rec: '#EE5C55', 'rec-dim': 'rgba(238,92,85,.25)',
        bar: '#26262B', 'bar-strong': '#55555E',
        'kb-bg': '#000000', key: '#1F1F23', 'key-mod': '#141416', 'key-ink': '#EDEDEF', 'key-ink-2': '#A5A5AD', 'key-ink-3': '#5E5E66', 'key-shadow': 'none', trail: '#F2C14E',
      },
      light: {
        bg: '#F5F4F0', surface: '#FFFFFF', 'surface-2': '#EBEAE5', 'surface-3': '#E1E0DA', line: 'rgba(20,20,24,.08)', 'line-2': 'rgba(20,20,24,.14)',
        ink: '#141417', 'ink-2': '#4A4A52', 'ink-3': '#7C7C84', accent: '#C9940F', 'accent-ink': '#8A6400', 'accent-dim': 'rgba(201,148,15,.14)', 'on-accent': '#1C1400',
        del: '#B93A36', 'del-dim': 'rgba(185,58,54,.08)', ins: '#2D7A45', 'ins-ink': '#22663A', 'ins-dim': 'rgba(45,122,69,.1)',
        amber: '#B07D08', 'amber-ink': '#8A6400', 'amber-dim': 'rgba(201,148,15,.14)', good: '#2D7A45', rec: '#D2433C', 'rec-dim': 'rgba(210,67,60,.18)',
        bar: '#DEDDD7', 'bar-strong': '#98989F',
        'kb-bg': '#E3E2DD', key: '#FFFFFF', 'key-mod': '#CFCEC8', 'key-ink': '#141417', 'key-ink-2': '#4A4A52', 'key-ink-3': '#8A8A92', 'key-shadow': 'none', trail: '#C9940F',
      },
    },
    fonts: { display: 'var(--sans)', text: 'var(--sans)', hWeight: 600, textSize: '15px', keyFont: 'var(--sans)', keyWeight: 400, keyR: '6px', btnR: '999px', attemptStyle: 'normal' },
  },
  {
    file: '03-transcript.html', n: '03', name: 'Transcript', layout: 'transcript',
    idea: 'Your own chat history, echoed back to you in better English.',
    why: [
      '<b>Bold layout: the app is a conversation.</b> Home is a feed of what you sent. Under each message, Echo answers with the corrected line, connected by a green rule. Review uses the same bubbles.',
      '<b>Graphite and lichen green.</b> Green is the "echo" colour: the reply rule, insertions, the swipe trail and the review button. Deletions are muted crimson.',
      '<b>Thumb-first.</b> A floating pill for navigation, and Review as a round button with the due count, always within reach.',
    ],
    keyNote: 'Rounder keys (12 px) on graphite with a soft inner highlight. On press the key scales to 0.96 with a 150 ms spring, and the preview pops above it. Haptic: a soft tick (EFFECT_TICK) at 40%, plus a light double tick when a swipe word lands.',
    css: CSS_TRANSCRIPT,
    mark: (s) => `<svg width="${s}" height="${s}" viewBox="0 0 32 32"><path d="M5 9a4 4 0 0 1 4-4h10a4 4 0 0 1 4 4v5a4 4 0 0 1-4 4h-7l-5 4v-4.3A4 4 0 0 1 5 14z" fill="var(--surface-3)" stroke="var(--ink-2)" stroke-width="1.6"/><path d="M27 18a4 4 0 0 0-4-4h-6a4 4 0 0 0-4 4v4a4 4 0 0 0 4 4h5l4 3v-3.5a4 4 0 0 0 1-2.5z" fill="var(--accent)"/></svg>`,
    tokens: {
      dark: {
        bg: '#111315', surface: '#1A1D20', 'surface-2': '#23272B', 'surface-3': '#2B3034', line: 'rgba(235,231,223,.07)', 'line-2': 'rgba(235,231,223,.13)',
        ink: '#ECE9E2', 'ink-2': '#B5B2AA', 'ink-3': '#7F7D77', accent: '#A7CD9A', 'accent-ink': '#C3E0B8', 'accent-dim': 'rgba(167,205,154,.14)', 'on-accent': '#14200F',
        del: '#E68C8C', 'del-dim': 'rgba(230,140,140,.12)', ins: '#A7CD9A', 'ins-ink': '#C9E5BE', 'ins-dim': 'rgba(167,205,154,.13)',
        amber: '#E2BA7B', 'amber-ink': '#EBCB97', 'amber-dim': 'rgba(226,186,123,.14)', good: '#A7CD9A', rec: '#E36B6B', 'rec-dim': 'rgba(227,107,107,.22)',
        bar: '#2D3236', 'bar-strong': '#5C625F',
        'kb-bg': '#0D0F10', key: '#25292D', 'key-mod': '#1A1D20', 'key-ink': '#ECE9E2', 'key-ink-2': '#ABA8A0', 'key-ink-3': '#6A6862', 'key-shadow': 'inset 0 1px 0 rgba(255,255,255,.05), 0 1px 0 rgba(0,0,0,.5)', trail: '#A7CD9A',
      },
      light: {
        bg: '#F2F0EA', surface: '#FFFFFF', 'surface-2': '#E8E5DD', 'surface-3': '#FFFFFF', line: 'rgba(30,33,29,.08)', 'line-2': 'rgba(30,33,29,.14)',
        ink: '#1E211D', 'ink-2': '#4B4F48', 'ink-3': '#7D8079', accent: '#3E7A33', 'accent-ink': '#336829', 'accent-dim': 'rgba(62,122,51,.12)', 'on-accent': '#FFFFFF',
        del: '#B3343C', 'del-dim': 'rgba(179,52,60,.08)', ins: '#3E7A33', 'ins-ink': '#2F6326', 'ins-dim': 'rgba(62,122,51,.1)',
        amber: '#A8741A', 'amber-ink': '#87590C', 'amber-dim': 'rgba(168,116,26,.12)', good: '#3E7A33', rec: '#C2343C', 'rec-dim': 'rgba(194,52,60,.18)',
        bar: '#DAD7CE', 'bar-strong': '#9A9D95',
        'kb-bg': '#E1DFD8', key: '#FFFFFF', 'key-mod': '#CCCAC2', 'key-ink': '#1E211D', 'key-ink-2': '#4B4F48', 'key-ink-3': '#8A8C85', 'key-shadow': '0 1px 0 rgba(30,33,29,.2)', trail: '#3E7A33',
      },
    },
    fonts: { display: 'var(--sans)', text: 'var(--sans)', hWeight: 600, textSize: '15px', keyFont: 'var(--sans)', keyWeight: 400, keyR: '12px', btnR: '14px', attemptStyle: 'normal' },
  },
];

const tokenBlock = (sel, t) => `${sel}{${Object.entries(t).map(([k, v]) => `--${k}:${v}`).join(';')}}`;

function page(d) {
  const f = d.fonts;
  const swatch = (mode) => {
    const t = d.tokens[mode];
    const rows = [['bg', 'ground'], ['surface', 'surface'], ['ink', 'ink'], ['accent', 'accent'], ['del', 'deleted'], ['ins', 'inserted']];
    return `<div class="swset t-${mode}"><span class="lbl">${mode}</span>${rows.map(([k, l]) => `<div class="sw"><i style="background:${t[k]}"></i>${l} ${t[k]}</div>`).join('')}</div>`;
  };
  const keySpec = () => {
    const k = (label, extra = '', style = '') => `<div class="key ${extra}" style="position:relative;width:46px;height:52px;${style}"><span class="lbl">${label}</span></div>`;
    return `<div class="keyspec t-dark" style="background:var(--kb-bg);padding:18px 18px 12px;border-radius:16px;color:var(--key-ink);font-family:var(--key-font)">
      <div class="k">${k('a')}<p class="kcap">rest</p></div>
      <div class="k">${k('a', 'mod', 'transform:scale(.96);font-size:22px')}<p class="kcap">pressed</p></div>
      <div class="k"><div class="key" style="position:relative;width:52px;height:76px;margin-bottom:-24px;font-size:30px;border-radius:calc(var(--key-r) + 4px);box-shadow:0 8px 20px rgba(0,0,0,.45)"><span class="lbl">a</span></div><p class="kcap" style="margin-top:32px">preview</p></div>
      <div class="k">${k(I('send', 21), 'action')}<p class="kcap">action</p></div>
      <div class="k">${k(I('shiftOn', 20), 'mod on')}<p class="kcap">caps</p></div>
    </div>`;
  };
  const css = `
:root{--serif:"Iowan Old Style","Charter","Source Serif 4",Georgia,serif;--sans:"Inter",-apple-system,"SF Pro Text",system-ui,sans-serif;--mono:"JetBrains Mono",ui-monospace,"SF Mono",Menlo,monospace;
--display:${f.display};--text:${f.text};--h-weight:${f.hWeight};--text-size:${f.textSize};--key-font:${f.keyFont};--key-weight:${f.keyWeight};--key-r:${f.keyR};--r-btn:${f.btnR};--attempt-style:${f.attemptStyle}}
${tokenBlock('.t-dark', d.tokens.dark)}
${tokenBlock('.t-light', d.tokens.light)}
:root{--page:${d.tokens.dark.bg === '#000000' ? '#0A0A0B' : d.tokens.dark['kb-bg']};--page-ink:${d.tokens.dark.ink};--page-ink-2:${d.tokens.dark['ink-2']};--page-ink-3:${d.tokens.dark['ink-3']};--line-2:${d.tokens.dark['line-2']}}
${BASE_CSS}
${d.css}`;

  const frames = [
    frame('01', 'Keyboard · dark', 'Swiping "tomorrow" in a chat. Trail, best word in the middle of the strip, capture dot on the toolbar button.', kbDark(d)),
    frame('02', 'Keyboard · light', 'Empty subject field: toolbar instead of suggestions, auto-caps on, IME action "Next".', kbLight(d)),
    frame('03', 'Home', 'Cards due, streak, this week\'s focus, errors per 100 words over 8 weeks, new corrections.', home(d, 't-dark')),
    frame('04', 'Review · try first', 'Your original, then you type your own fix with Echo before you see the answer.', reviewTry(d, 't-dark')),
    frame('05', 'Review · compare', 'Minimal fix as a diff, the natural version, tagged issues, then rate yourself.', reviewReveal(d, 't-dark')),
    frame('06', 'Entry detail · light', 'Original vs fixes, issues, what autocorrect hid, typing stats, actions.', entryDetail(d, 't-light')),
    frame('07', 'Insights', 'Trend, mistakes by tag, repeated mistakes, misspellings from the autocorrect log.', insights(d, 't-dark')),
    frame('08', 'Home · first day', 'Empty state: no corrections yet, with setup and pipeline status.', homeEmpty(d, 't-light')),
  ];

  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Echo · ${d.name}</title><style>${css}</style></head><body>
<div class="wrap-all">
  <aside class="spec t-dark" style="background:transparent">
    <div><p class="num">Echo · direction ${d.n}</p><h1>${d.name}</h1></div>
    <p class="idea">${d.idea}</p>
    <div><h3>What makes it this</h3><ul>${d.why.map((w) => `<li>${w}</li>`).join('')}</ul></div>
    <div><h3>Colour</h3><div class="swatches">${swatch('dark')}${swatch('light')}</div></div>
    <div><h3>Type</h3><div class="typespec"><span class="t1">7 cards due</span><span class="t2">We need to discuss ${del('about')} the timeline before ${sw('monday', 'Monday')}.</span><span class="t3">Interface · Missed · Partly · Got it</span><span class="t4">5.9 errors / 100 words · 14 ⌫ · 48 s</span></div></div>
    <div><h3>Keys</h3>${keySpec()}<ul style="margin-top:12px"><li>${d.keyNote}</li></ul></div>
  </aside>
  <main class="gallery">${frames.join('\n')}</main>
</div></body></html>`;
}

for (const d of D) {
  writeFileSync(OUT + d.file, page(d));
  console.log('wrote', d.file);
}
