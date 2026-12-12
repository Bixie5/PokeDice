'use strict';
/* PokeDice UI. All game logic lives in Kotlin (Api.kt); this file only draws screens and calls rpc(). */

const $ = (s, el = document) => el.querySelector(s);
const $$ = (s, el = document) => [...el.querySelectorAll(s)];
const app = $('#app');
const DEV = location.protocol.startsWith('http');   // desktop preview (sprites go through the preview server)

async function rpc(method, args = {}) {
  const a = JSON.stringify(args);
  let txt;
  if (window.Android && window.Android.call) txt = window.Android.call(method, a);
  else txt = await (await fetch('/rpc', { method: 'POST', body: JSON.stringify({ method, args: a }) })).text();
  const r = JSON.parse(txt);
  if (!r.ok) throw new Error(r.error);
  return r.data;
}

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

/* ---------------- types: colour + icon ---------------- */
const TYPES = {
  normal: ['#A8A77A', '⚪'], fire: ['#FF7A59', '🔥'], water: ['#4FA3F7', '💧'], electric: ['#F9CF30', '⚡'],
  grass: ['#48D0B0', '🍃'], ice: ['#7FD8E8', '❄️'], fighting: ['#D5564B', '🥊'], poison: ['#B565C7', '☠️'],
  ground: ['#D8B66A', '⛰️'], flying: ['#8FA8F0', '🕊️'], psychic: ['#FA7CA0', '🔮'], bug: ['#9BC53D', '🐛'],
  rock: ['#BDA566', '🪨'], ghost: ['#7C6CB0', '👻'], dragon: ['#7F5CF0', '🐉'], dark: ['#6B5B53', '🌙'],
  steel: ['#9AA5B8', '⚙️'], fairy: ['#F2A5C6', '✨'],
};
const rgb = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16));
const lum = h => { const [r, g, b] = rgb(h).map(v => v / 255); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
const inkOn = h => (lum(h) > 0.74 ? '#2a2a3a' : '#ffffff');
const SOFT = [238, 243, 243];   // blend toward a cool off-white so the pastels stay muted
const mixWhite = (h, w) => '#' + rgb(h).map((v, i) => Math.round(v + (SOFT[i] - v) * w).toString(16).padStart(2, '0')).join('');
/** CSS variables for a type: --tb soft pastel surface, --tbs the full-strength colour, --tx readable text on --tb. */
const tstyle = t => { const c = (TYPES[t] || TYPES.normal)[0]; return `--tb:${mixWhite(c, 0.68)};--tbs:${c};--tx:#2b2f5b;--txs:${inkOn(c)}`; };
const tchip = t => `<span class="chip type" style="${tstyle(t)};--tc:var(--tx)">${esc(t)}</span>`;
const tsolid = (t, extra = '') => `<span class="chip solid" style="${tstyle(t)};--tc:var(--tx)">${esc(t)}${extra}</span>`;
const pad = n => String(n).padStart(3, '0');
const maxHp = L => 400 + 10 * (L - 1) + (L >= 10 ? 10 : 0);   // same rule as BattleMath.maxHpForLevel (display only)

/* ---------------- sprites ---------------- */
const SPR = 'https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon';
const S = {
  still: id => [`${SPR}/other/official-artwork/${id}.png`, `${SPR}/${id}.png`],
  front: id => [`${SPR}/other/showdown/${id}.gif`, `${SPR}/versions/generation-v/black-white/animated/${id}.gif`, `${SPR}/${id}.png`],
  back: id => [`${SPR}/other/showdown/back/${id}.gif`, `${SPR}/versions/generation-v/black-white/animated/back/${id}.gif`, `${SPR}/back/${id}.png`],
};
const via = u => (DEV ? '/sprite?u=' + encodeURIComponent(u) : u);
/** <img> that walks down a list of fallback addresses if one fails to load. */
function img(urls, cls = '', alt = '') {
  const [first, ...rest] = urls;
  return `<img class="${cls}" alt="${esc(alt)}" loading="lazy" decoding="async" src="${via(first)}" data-rest='${JSON.stringify(rest)}'>`;
}
document.addEventListener('error', e => {
  const t = e.target;
  if (!t || t.tagName !== 'IMG' || !t.dataset.rest) return;
  const rest = JSON.parse(t.dataset.rest);
  if (!rest.length) { t.style.visibility = 'hidden'; return; }
  t.src = via(rest.shift());
  t.dataset.rest = JSON.stringify(rest);
}, true);

/* ---------------- small state helpers ---------------- */
const mem = {
  get(k, d) { try { const v = sessionStorage.getItem(k); return v ? JSON.parse(v) : d; } catch (e) { return d; } },
  set(k, v) { try { sessionStorage.setItem(k, JSON.stringify(v)); } catch (e) { /* storage can be unavailable */ } },
};
const F = Object.assign({ gens: [], types: [], allTypes: false, rarity: [], q: '', sort: 'number', desc: false }, mem.get('filter', {}));
const saveF = () => mem.set('filter', F);
const dexState = { items: [], rendered: 0, shown: 36 };
const scrollMem = {};
let curHash = null;

function toast(msg) {
  const t = $('#toast');
  t.textContent = msg; t.classList.add('show');
  clearTimeout(toast.h); toast.h = setTimeout(() => t.classList.remove('show'), 2600);
}

/* ---------------- bottom sheets ---------------- */
let sheetEl = null;
function openSheet(html, onMount) {
  closeSheet(true);
  const root = $('#sheet-root');
  root.innerHTML = `<div class="scrim"></div><div class="sheet" role="dialog"><div class="grab"></div>${html}</div>`;
  const scrim = $('.scrim', root), sheet = $('.sheet', root);
  requestAnimationFrame(() => { scrim.classList.add('in'); sheet.classList.add('in'); });
  scrim.onclick = () => closeSheet();
  sheetEl = sheet;
  if (onMount) onMount(sheet);
}
function closeSheet(instant) {
  if (!sheetEl) return;
  const root = $('#sheet-root');
  sheetEl = null;
  if (instant) { root.innerHTML = ''; return; }
  $('.scrim', root)?.classList.remove('in'); $('.sheet', root)?.classList.remove('in');
  setTimeout(() => { if (!sheetEl) root.innerHTML = ''; }, 240);
}
/** The Android back button calls this; returns true when it handled the press. */
window.__back = () => {
  if (sheetEl) { closeSheet(); return true; }
  if (location.hash && location.hash !== '#/' && location.hash !== '#') { history.back(); return true; }
  return false;
};

/* ---------------- router ---------------- */
async function route() {
  if (curHash !== null) scrollMem[curHash] = window.scrollY;
  closeSheet(true);
  const h = location.hash || '#/';
  curHash = h;
  try {
    let m;
    if ((m = h.match(/^#\/pokemon\/(\d+)/))) await detail(+m[1]);
    else if (h.startsWith('#/pokedex')) {
      const q = new URLSearchParams(h.split('?')[1] || '').get('q');
      if (q !== null) { F.q = q; saveF(); }
      await dex();
    } else await home();
  } catch (e) {
    app.innerHTML = `<div class="loading">Something went wrong.<br><small>${esc(e.message)}</small><br><br><button class="btn" onclick="location.hash='#/'">Home</button></div>`;
  }
  window.scrollTo(0, scrollMem[h] || 0);
}
window.addEventListener('hashchange', route);

/* ---------------- home ---------------- */
async function home() {
  const meta = await rpc('meta');
  app.innerHTML = `
    <div class="hero">
      <h1>What Pokémon are you looking for?</h1>
      <form class="searchbox" id="hsearch"><span>🔍</span><input id="hq" placeholder="Search by name or number" enterkeyhint="search" autocomplete="off"></form>
    </div>
    <div class="tiles">
      <button class="tile" style="background:#b4dccd" data-go="#/pokedex"><i class="ball"></i>Pokédex<span class="sub">${meta.species} Pokémon</span></button>
      <button class="tile soon" style="background:#f1c9bf" data-soon="My Pokémon"><i class="ball"></i><span class="badge">Soon</span>My Pokémon<span class="sub">Team &amp; Base</span></button>
      <button class="tile wide soon" style="background:#b9d0ea" data-soon="Battle Calculator"><i class="ball"></i><span class="badge">Soon</span>Battle Calculator<span class="sub">Two players, one hotspot</span></button>
    </div>
    <div class="stats-card">
      <div><b>${meta.caught}</b><span>Caught</span></div>
      <div><b>${meta.teamCount}/${meta.teamSize}</b><span>On team</span></div>
      <div><b>${meta.moves}</b><span>Moves</span></div>
    </div>`;
  $('#hsearch').onsubmit = e => { e.preventDefault(); location.hash = '#/pokedex?q=' + encodeURIComponent($('#hq').value.trim()); };
  $$('[data-go]').forEach(b => b.onclick = () => { F.q = ''; saveF(); location.hash = b.dataset.go; });
  $$('[data-soon]').forEach(b => b.onclick = () => toast(`${b.dataset.soon} is coming in a later stage`));
}

/* ---------------- pokedex list ---------------- */
const filterCount = () => F.gens.length + F.types.length + F.rarity.length + (F.sort !== 'number' || F.desc ? 1 : 0);

function cardHTML(it) {
  return `<button class="card" data-id="${it.id}" style="${tstyle(it.t[0])}">
    ${img(S.still(it.id), '', it.n)}
    <span class="nm">${esc(it.n)}</span>
    <span class="num">${pad(it.id)}</span>
    <span class="chips">${it.t.map(tchip).join('')}</span>
    ${it.lg ? '<span class="lg">Legendary</span>' : it.my ? '<span class="lg">Mythical</span>' : ''}
  </button>`;
}

async function runSearch() {
  const r = await rpc('search', { gens: F.gens, types: F.types, allTypes: F.allTypes, rarity: F.rarity, q: F.q, sort: F.sort, desc: F.desc });
  dexState.items = r.items;
  return r;
}

function renderGrid(reset) {
  const grid = $('#grid');
  if (reset) { grid.innerHTML = ''; dexState.rendered = 0; }
  const items = dexState.items;
  if (!items.length) { grid.innerHTML = '<div class="empty">No Pokémon match.<br>Try clearing a filter.</div>'; return; }
  $('.sentinel', grid)?.remove();
  const upto = Math.min(dexState.shown, items.length);
  grid.insertAdjacentHTML('beforeend', items.slice(dexState.rendered, upto).map(cardHTML).join(''));
  dexState.rendered = upto;
  if (upto < items.length) {
    grid.insertAdjacentHTML('beforeend', '<div class="sentinel"></div>');
    new IntersectionObserver((es, ob) => {
      if (es[0].isIntersecting) { ob.disconnect(); dexState.shown += 36; renderGrid(false); }
    }, { rootMargin: '700px' }).observe($('.sentinel', grid));
  }
}

function activeChips() {
  const out = [];
  F.gens.forEach(g => out.push(['gens', g, `Gen ${g}`]));
  F.types.forEach(t => out.push(['types', t, t]));
  F.rarity.forEach(r => out.push(['rarity', r, r]));
  return out.map(([k, v, label]) => `<button class="chip pick on" data-rm="${k}" data-v="${v}">${esc(label)} ✕</button>`).join('');
}

async function dex() {
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="dex-head"><h1>Pokédex</h1><p>Search for a Pokémon by name or using its National Pokédex number.</p></div>
    <div class="sticky">
      <div class="dex-head"><div class="dex-search">
        <label class="searchbox"><span>🔍</span><input id="q" placeholder="Name or number" value="${esc(F.q)}" autocomplete="off" enterkeyhint="search"></label>
        <button class="filter-btn" id="filter" aria-label="Filters">☰${filterCount() ? `<span class="dot">${filterCount()}</span>` : ''}</button>
      </div></div>
      <div class="active-chips" id="active">${activeChips()}</div>
    </div>
    <div class="grid" id="grid"></div>
    <button class="fab" id="fab" aria-label="Filters">⚙</button>`;
  $('#back').onclick = () => (history.length > 1 ? history.back() : (location.hash = '#/'));
  $('#filter').onclick = $('#fab').onclick = openFilters;
  $('#grid').onclick = e => { const c = e.target.closest('.card'); if (c) location.hash = '#/pokemon/' + c.dataset.id; };
  let timer;
  $('#q').oninput = e => { clearTimeout(timer); timer = setTimeout(async () => { F.q = e.target.value; saveF(); dexState.shown = 36; await runSearch(); renderGrid(true); }, 140); };
  $('#active').onclick = async e => {
    const b = e.target.closest('[data-rm]'); if (!b) return;
    const k = b.dataset.rm, v = k === 'gens' ? +b.dataset.v : b.dataset.v;
    F[k] = F[k].filter(x => x !== v); saveF(); await dex();
  };
  await runSearch();
  renderGrid(true);
}

function openFilters() {
  const T = JSON.parse(JSON.stringify(F));
  const toggle = (arr, v) => (arr.includes(v) ? arr.filter(x => x !== v) : [...arr, v]);
  const body = () => `
    <div class="row-between"><h2>Filters</h2><button class="chip pick" id="reset">Reset</button></div>
    <div class="lbl" style="margin-top:2px">Generation</div>
    <div class="chips-wrap">${[1, 2, 3, 4, 5, 6, 7, 8, 9].map(g => `<button class="chip pick ${T.gens.includes(g) ? 'on' : ''}" data-g="${g}">Gen ${g}</button>`).join('')}</div>
    <div class="lbl">Type</div>
    <div class="chips-wrap">${Object.keys(TYPES).map(t => `<button class="chip pick type ${T.types.includes(t) ? 'on' : ''}" style="${tstyle(t)};--tc:var(--tx)" data-t="${t}">${TYPES[t][1]} ${t}</button>`).join('')}</div>
    <div class="chips-wrap"><button class="chip pick ${!T.allTypes ? 'on' : ''}" data-m="any">Match any type</button><button class="chip pick ${T.allTypes ? 'on' : ''}" data-m="all">Match all types</button></div>
    <div class="lbl">Rarity</div>
    <div class="chips-wrap">${['legendary', 'mythical'].map(r => `<button class="chip pick ${T.rarity.includes(r) ? 'on' : ''}" data-r="${r}">${r[0].toUpperCase() + r.slice(1)}</button>`).join('')}</div>
    <div class="lbl">Sort by</div>
    <select id="sort">${[['number', 'Pokédex number'], ['name', 'Name'], ['type', 'Type'], ['stats', 'Total base stats']].map(([v, l]) => `<option value="${v}" ${T.sort === v ? 'selected' : ''}>${l}</option>`).join('')}</select>
    <div class="chips-wrap" style="margin-top:10px"><button class="chip pick ${T.desc ? 'on' : ''}" data-d="1">Descending</button></div>
    <div class="btn-row"><button class="btn" id="cancel">Cancel</button><button class="btn primary" id="apply">Apply</button></div>`;
  openSheet(body(), sheet => {
    const redraw = () => { const keep = $('#sort', sheet)?.value; sheet.innerHTML = '<div class="grab"></div>' + body(); wire(); if (keep) $('#sort', sheet).value = keep; };
    const wire = () => {
      $$('[data-g]', sheet).forEach(b => b.onclick = () => { T.gens = toggle(T.gens, +b.dataset.g); redraw(); });
      $$('[data-t]', sheet).forEach(b => b.onclick = () => { T.types = toggle(T.types, b.dataset.t); redraw(); });
      $$('[data-r]', sheet).forEach(b => b.onclick = () => { T.rarity = toggle(T.rarity, b.dataset.r); redraw(); });
      $$('[data-m]', sheet).forEach(b => b.onclick = () => { T.allTypes = b.dataset.m === 'all'; redraw(); });
      $('[data-d]', sheet).onclick = () => { T.desc = !T.desc; redraw(); };
      $('#sort', sheet).onchange = e => { T.sort = e.target.value; };
      $('#reset', sheet).onclick = () => { Object.assign(T, { gens: [], types: [], allTypes: false, rarity: [], sort: 'number', desc: false }); redraw(); };
      $('#cancel', sheet).onclick = () => closeSheet();
      $('#apply', sheet).onclick = async () => { Object.assign(F, T, { q: F.q }); saveF(); dexState.shown = 36; closeSheet(); await dex(); };
    };
    wire();
  });
}

/* ---------------- pokemon detail ---------------- */
const statColor = v => (v < 50 ? '#e8928a' : v < 80 ? '#f0bb73' : v < 110 ? '#a3cf8f' : '#72c5b4');
const fmt = x => String(+Number(x).toFixed(2));

async function detail(id) {
  app.innerHTML = '<div class="loading">Loading…</div>';
  const s = await rpc('species', { id });
  const t0 = s.t[0];
  const kind = s.lg ? 'Legendary' : s.my ? 'Mythical' : s.bb ? 'Baby' : 'Standard';
  app.innerHTML = `
    <div class="d-hero" style="${tstyle(t0)}">
      <div class="deco"></div>
      <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
      <div class="d-title"><h1>${esc(s.n)}</h1><span class="no">#${pad(s.id)}</span></div>
      <div class="d-chips">${s.t.map(tchip).join('')}${s.lg || s.my ? `<span class="chip type" style="--tc:var(--tx)">${kind}</span>` : ''}</div>
      <div class="nav-arrows">${id > 1 ? '<button id="prev" aria-label="Previous">‹</button>' : '<span></span>'}${id < 1025 ? '<button id="next" aria-label="Next">›</button>' : '<span></span>'}</div>
      <div class="view-toggle" id="views"><button class="on" data-v="art">Art</button><button data-v="front">Front</button><button data-v="back">Back</button></div>
      <div id="dimg">${img(S.still(id), 'd-img', s.n).replace('loading="lazy"', '')}</div>
    </div>
    <div class="sheet-body" style="${tstyle(t0)}">
      <div class="tabs" id="tabs"><button data-tab="about" class="on">About</button><button data-tab="stats">Base Stats</button><button data-tab="evo">Evolution</button><button data-tab="moves">Moves</button></div>
      <div id="tabbody"></div>
    </div>
    <div class="capture-bar"><button id="capture"><span class="pball"></span>Capture ${esc(s.n)}</button></div>`;

  $('#back').onclick = () => (history.length > 1 ? history.back() : (location.hash = '#/pokedex'));
  $('#prev')?.addEventListener('click', () => location.replace('#/pokemon/' + (id - 1)));
  $('#next')?.addEventListener('click', () => location.replace('#/pokemon/' + (id + 1)));
  $('#views').onclick = e => {
    const b = e.target.closest('button'); if (!b) return;
    $$('#views button').forEach(x => x.classList.toggle('on', x === b));
    const urls = b.dataset.v === 'art' ? S.still(id) : b.dataset.v === 'front' ? S.front(id) : S.back(id);
    $('#dimg').innerHTML = img(urls, 'd-img' + (b.dataset.v === 'art' ? '' : ' pix'), s.n).replace('loading="lazy"', '');
  };
  $('#capture').onclick = () => openCapture(s);

  let tab = 'about', movesTab = 'levelUp';
  const draw = () => {
    $$('#tabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === tab));
    const body = $('#tabbody');
    if (tab === 'about') body.innerHTML = aboutTab(s, kind);
    else if (tab === 'stats') body.innerHTML = statsTab(s);
    else if (tab === 'evo') { body.innerHTML = evoTab(s); $$('.evo-card', body).forEach(c => c.onclick = () => { if (+c.dataset.id !== id) location.hash = '#/pokemon/' + c.dataset.id; }); }
    else {
      body.innerHTML = movesTab_(s, movesTab);
      $$('.seg button', body).forEach(b => b.onclick = () => { movesTab = b.dataset.m; draw(); });
      $$('.move-row', body).forEach(r => r.onclick = () => openMove(+r.dataset.id));
    }
  };
  $('#tabs').onclick = e => { const b = e.target.closest('button'); if (b) { tab = b.dataset.tab; draw(); } };
  draw();
}

const aboutTab = (s, kind) => `
  <div class="genus">${esc(s.genus)}</div>
  <p class="summary">${esc(s.summary)}</p>
  <dl class="kv">
    <dt>Height</dt><dd>${fmt(s.heightM)} m</dd>
    <dt>Weight</dt><dd>${fmt(s.weightKg)} kg</dd>
    <dt>Abilities</dt><dd>${s.abilities.map(esc).join('<br>') || '—'}</dd>
    <dt>Generation</dt><dd>Gen ${s.g}</dd>
    <dt>Category</dt><dd>${kind}</dd>
  </dl>`;

function statsTab(s) {
  const groups = { 'Weak to': [], 'Resists': [], 'Immune to': [] };
  Object.entries(s.defenses).forEach(([t, m]) => { if (m > 1) groups['Weak to'].push([t, m]); else if (m === 0) groups['Immune to'].push([t, m]); else if (m < 1) groups['Resists'].push([t, m]); });
  groups['Weak to'].sort((a, b) => b[1] - a[1]); groups['Resists'].sort((a, b) => a[1] - b[1]);
  const def = Object.entries(groups).filter(([, v]) => v.length).map(([label, v]) => `
    <div class="def-group"><div class="lbl">${label}</div><div class="def-chips">${v.map(([t, m]) => tsolid(t, `<small>×${fmt(m)}</small>`)).join('')}</div></div>`).join('');
  return `
    ${s.stats.map(x => `<div class="stat"><span class="k">${esc(x.k)}</span><span class="v">${x.v}</span><div class="bar"><i style="width:${Math.min(100, x.v / 160 * 100)}%;background:${statColor(x.v)}"></i></div></div>`).join('')}
    <div class="stat"><span class="k"><b>Total</b></span><span class="v">${s.total}</span><span></span></div>
    <h3>Type defenses</h3>
    ${def || '<p class="muted">No special weaknesses or resistances.</p>'}
    <p class="note">Damage multipliers used in this game: super effective ×1.25, resisted ×0.8, immune ×0. Dual types multiply together (kept between ×0.5 and ×1.5, immunity always wins).</p>`;
}

function evoTab(s) {
  const nodes = s.evolution.nodes;
  if (nodes.length === 1) return '<p class="muted" style="text-align:center;padding:30px 0">This Pokémon does not evolve.</p>';
  const depth = {};
  nodes.forEach(n => { depth[n.id] = n.from == null ? 0 : depth[n.from] + 1; });
  const cols = [];
  nodes.forEach(n => { (cols[depth[n.id]] = cols[depth[n.id]] || []).push(n); });
  const card = n => `<div class="evo-card ${n.id === s.evolution.current ? 'cur' : ''}" data-id="${n.id}" style="${tstyle(n.t[0])}">${img(S.still(n.id), '', n.n)}<b>${esc(n.n)}</b><small>#${pad(n.id)}</small></div>`;
  return `<div class="evo">${cols.map((c, i) => `${i ? '<span class="evo-arrow">→</span>' : ''}<div class="evo-col">${c.map(card).join('')}</div>`).join('')}</div>
    <p class="note" style="text-align:center">Tap a Pokémon to open it.</p>`;
}

function movesTab_(s, which) {
  const defs = [['levelUp', 'Level'], ['machine', 'TM'], ['egg', 'Egg'], ['tutor', 'Tutor']];
  const list = s.moves[which];
  const lead = m => (which === 'levelUp' ? `Lv ${m.lv}` : which === 'machine' ? 'TM' : which === 'egg' ? 'Egg' : 'Tutor');
  const rows = list.map(m => `
    <button class="move-row" data-id="${m.id}">
      <span class="lv">${lead(m)}</span>
      <span><span class="mn">${esc(m.n)}</span><span class="meta">${tsolid(m.t)}<span class="cat">${m.c === 'status' ? 'Status' : m.c === 'physical' ? 'Physical' : 'Special'}</span></span></span>
      <span class="pw"><b>${m.pw ?? '—'}</b>${m.ac != null ? m.ac + '% acc' : 'acc —'}</span>
    </button>`).join('');
  return `<div class="seg">${defs.map(([k, l]) => `<button data-m="${k}" class="${k === which ? 'on' : ''}">${l} (${s.moves[k].length})</button>`).join('')}</div>
    ${rows || '<p class="muted" style="text-align:center;padding:24px 0">No moves of this kind are listed for this Pokémon.<br>Egg moves are listed on the first stage of an evolution line.</p>'}`;
}

/* ---------------- move card ---------------- */
async function openMove(id) {
  const m = await rpc('move', { id });
  const catLabel = { physical: 'Physical', special: 'Special', status: 'Status' }[m.c];
  openSheet(`
    <div class="mv" style="${tstyle(m.t)}">
      <div class="ico">${TYPES[m.t][1]}</div>
      <h2>${esc(m.n)}</h2>
      <span class="catpill">${catLabel}</span>
      <div class="nums">
        <div><b>${m.pw ?? '—'}</b><span>Power</span></div>
        <div><b>${m.ac ?? '—'}</b><span>Accuracy</span></div>
        <div><b>${m.pp ?? '—'}</b><span>PP</span></div>
        <div><b>${m.pr ? (m.pr > 0 ? '+' : '') + m.pr : 'Default'}</b><span>Priority</span></div>
      </div>
      <div class="box">
        <div class="h">Description</div><p>${esc(m.summary || 'No description.')}</p>
        <div class="h">Type</div><p style="text-transform:capitalize">${esc(m.t)}</p>
        <div class="h">In this game</div>${m.game.map(g => `<p>${esc(g)}</p>`).join('')}
      </div>
    </div>`);
}

/* ---------------- capture ---------------- */
async function openCapture(s) {
  const meta = await rpc('meta');
  const room = meta.teamCount < meta.teamSize;
  let lv = meta.captureLevel;
  openSheet(`
    <div class="cap-top" style="${tstyle(s.t[0])}">${img(S.still(s.id), '', s.n).replace('loading="lazy"', '')}
      <div><div class="nm">${esc(s.n)}</div><div class="muted">#${pad(s.id)} · ${s.t.join(' / ')}</div></div></div>
    <div class="lbl">Capture level</div>
    <div class="stepper"><button id="dn" aria-label="Lower level">−</button><input id="lv" type="number" inputmode="numeric" min="1" max="100" value="${lv}"><button id="up" aria-label="Raise level">+</button></div>
    <input type="range" id="rng" min="1" max="100" value="${lv}">
    <div class="chips-wrap" style="margin-top:12px;justify-content:center">${[1, 5, 10, 20, 30, 50, 75, 100].map(n => `<button class="chip pick" data-q="${n}">${n}</button>`).join('')}</div>
    <div class="hp-note">Max HP at this level: <b id="hp"></b></div>
    <div class="hp-note">${room ? `Joins your team (slot ${meta.teamCount + 1} of ${meta.teamSize})` : `Team is full (${meta.teamSize}/${meta.teamSize}) — goes to your Base`}</div>
    <div class="btn-row"><button class="btn" id="cancel">Cancel</button><button class="btn primary" id="ok">Capture</button></div>`,
  sheet => {
    const set = v => {
      lv = Math.max(1, Math.min(100, Math.round(+v) || 1));
      $('#lv', sheet).value = lv; $('#rng', sheet).value = lv; $('#hp', sheet).textContent = maxHp(lv);
      $$('[data-q]', sheet).forEach(b => b.classList.toggle('on', +b.dataset.q === lv));
    };
    set(lv);
    $('#dn', sheet).onclick = () => set(lv - 1);
    $('#up', sheet).onclick = () => set(lv + 1);
    $('#rng', sheet).oninput = e => set(e.target.value);
    $('#lv', sheet).onchange = e => set(e.target.value);
    $$('[data-q]', sheet).forEach(b => b.onclick = () => set(b.dataset.q));
    $('#cancel', sheet).onclick = () => closeSheet();
    $('#ok', sheet).onclick = async () => {
      try {
        const r = await rpc('capture', { id: s.id, level: lv });
        closeSheet();
        toast(r.toTeam ? `${r.name} (Lv ${r.level}) joined your team — ${r.teamCount}/${r.teamSize}` : `${r.name} (Lv ${r.level}) sent to your Base — ${r.caught} caught`);
      } catch (e) { toast('Could not capture: ' + e.message); }
    };
  });
}

route();
