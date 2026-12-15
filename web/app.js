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
const maxHp = (L, big) => (big ? 600 : 400) + 10 * (L - 1) + (L >= 10 ? 10 : 0);   // same rule as BattleMath.maxHpForLevel (display only)

/* ---------------- sprites ---------------- */
const SPR = 'https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon';
const S = {
  still: id => [`${SPR}/other/official-artwork/${id}.png`, `${SPR}/other/home/${id}.png`, `${SPR}/${id}.png`],
  /** Largest picture available: HOME render, then official artwork, then the pixel sprite. */
  hd: id => [`${SPR}/other/home/${id}.png`, `${SPR}/other/official-artwork/${id}.png`, `${SPR}/${id}.png`],
  /** Cosmetic pattern variants are named by stem ("666-fancy"). */
  stemHd: st => [`${SPR}/other/home/${st}.png`, `${SPR}/other/official-artwork/${st}.png`, `${SPR}/${st}.png`],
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
const F = Object.assign({ gens: [], types: [], allTypes: false, rarity: [], q: '', sort: 'number', desc: false, forms: false, formKinds: [] }, mem.get('filter', {}));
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
  if ($('#lightbox')) { closeLightbox(); return true; }
  if (sheetEl) { closeSheet(); return true; }
  if (location.hash && location.hash !== '#/' && location.hash !== '#') { history.back(); return true; }
  return false;
};

/* ---------------- router ---------------- */
async function route() {
  if (curHash !== null) scrollMem[curHash] = window.scrollY;
  closeSheet(true);
  clearInterval(bs.timer);
  const h = location.hash || '#/';
  curHash = h;
  try {
    let m;
    if (h.startsWith('#/shop')) await shopScreen();
    else if (h.startsWith('#/quest/')) await questRegionScreen(h.split('/')[2]);
    else if (h.startsWith('#/quest')) await questHome();
    else if (h.startsWith('#/random')) await randomPicker();
    else if (h.startsWith('#/battle')) await battle();
    else if ((m = h.match(/^#\/mine\/([\w-]+)/))) await minePokemon(m[1]);
    else if (h.startsWith('#/mine')) await mineList();
    else if ((m = h.match(/^#\/pokemon\/(\d+)/))) await detail(+m[1]);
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
  const wal = await rpc('wallet');
  app.innerHTML = `
    <div class="hero">
      <h1>What Pokémon are you looking for?</h1>
      <form class="searchbox" id="hsearch"><span>🔍</span><input id="hq" placeholder="Search by name or number" enterkeyhint="search" autocomplete="off"></form>
    </div>
    <div class="tiles">
      <button class="tile" style="background:#b4dccd" data-go="#/pokedex"><i class="ball"></i>Pokédex<span class="sub">${meta.species} Pokémon</span></button>
      <button class="tile" style="background:#f1c9bf" data-go="#/mine"><i class="ball"></i>My Pokémon<span class="sub">Team &amp; Base</span></button>
      <button class="tile wide" style="background:#b9d0ea" data-go="#/battle"><i class="ball"></i>Battle Calculator<span class="sub">Two players, one hotspot</span></button>
      <button class="tile wide" style="background:#f3e3b5" data-go="#/shop"><i class="ball"></i>Poke'Mart<span class="sub">${yen(wal.money)} · ${wal.bag.length} item type${wal.bag.length === 1 ? '' : 's'} in bag</span></button>
      <button class="tile wide" style="background:#f0c9d6" data-go="#/quest"><i class="ball"></i>Quest<span class="sub">Trainer fights &amp; rewards</span></button>
      <button class="tile wide" style="background:#e3d3ef" data-go="#/random"><i class="ball"></i>Random Pokémon<span class="sub">Nominate, roll, capture</span></button>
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
const filterCount = () => F.gens.length + F.types.length + F.rarity.length + (F.forms ? 1 : 0) + F.formKinds.length + (F.sort !== 'number' || F.desc ? 1 : 0);

const KIND_NAMES = { mega: 'Mega', primal: 'Primal', gmax: 'Gigantamax', regional: 'Regional', other: 'Other forms' };
const REGIONS = { alola: 'Alolan', galar: 'Galarian', hisui: 'Hisuian', paldea: 'Paldean' };
const kindLabel = (k, r) => (k === 'regional' ? REGIONS[r] || 'Regional' : k === 'cosmetic' ? 'Cosmetic' : KIND_NAMES[k] || k);

function cardHTML(it) {
  return `<button class="card" data-id="${it.id}" style="${tstyle(it.t[0])}">
    ${img(S.still(it.id), '', it.n)}
    <span class="nm">${esc(it.n)}</span>
    <span class="num">${pad(it.dex || it.id)}</span>
    ${it.kind ? `<span class="fkind">${esc(kindLabel(it.kind, it.region))}</span>` : ''}
    <span class="chips">${it.t.map(tchip).join('')}</span>
    ${it.lg ? '<span class="lg">Legendary</span>' : it.my ? '<span class="lg">Mythical</span>' : ''}
  </button>`;
}

async function runSearch() {
  const r = await rpc('search', { gens: F.gens, types: F.types, allTypes: F.allTypes, rarity: F.rarity, forms: F.forms, formKinds: F.formKinds, q: F.q, sort: F.sort, desc: F.desc });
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
  if (F.forms && !F.formKinds.length) out.push(['forms', '1', 'With forms']);
  F.formKinds.forEach(k => out.push(['formKinds', k, KIND_NAMES[k] || k]));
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
    if (k === 'forms') F.forms = false; else F[k] = F[k].filter(x => x !== v); saveF(); await dex();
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
    <div class="lbl">Forms</div>
    <div class="chips-wrap"><button class="chip pick ${T.forms ? 'on' : ''}" data-f="1">Show alternate forms</button></div>
    <div class="chips-wrap">${Object.entries(KIND_NAMES).map(([k, l]) => `<button class="chip pick ${T.formKinds.includes(k) ? 'on' : ''}" data-fk="${k}">${l}</button>`).join('')}</div>
    <p class="note" style="margin:2px 0 0">Picking a kind lists only those forms.</p>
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
      $('[data-f]', sheet).onclick = () => { T.forms = !T.forms; redraw(); };
      $$('[data-fk]', sheet).forEach(b => b.onclick = () => { T.formKinds = toggle(T.formKinds, b.dataset.fk); redraw(); });
      $('[data-d]', sheet).onclick = () => { T.desc = !T.desc; redraw(); };
      $('#sort', sheet).onchange = e => { T.sort = e.target.value; };
      $('#reset', sheet).onclick = () => { Object.assign(T, { gens: [], types: [], allTypes: false, rarity: [], forms: false, formKinds: [], sort: 'number', desc: false }); redraw(); };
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
      <div class="d-title"><h1>${esc(s.n)}</h1><span class="no">#${pad(s.dex)}</span></div>
      <div class="d-chips">${s.kind ? `<span class="chip type" style="--tc:var(--tx)">${esc(kindLabel(s.kind, s.region))}${s.battleOnly ? ' · battle only' : ''}</span>` : ''}${s.t.map(tchip).join('')}${s.lg || s.my ? `<span class="chip type" style="--tc:var(--tx)">${kind}</span>` : ''}</div>
      <div class="nav-arrows">${s.dex > 1 ? '<button id="prev" aria-label="Previous">‹</button>' : '<span></span>'}${s.dex < 1025 ? '<button id="next" aria-label="Next">›</button>' : '<span></span>'}</div>
      <div class="view-toggle" id="views"><button class="on" data-v="art">Art</button><button data-v="front">Front</button><button data-v="back">Back</button></div>
      <div id="dimg">${img(S.still(id), 'd-img', s.n).replace('loading="lazy"', '')}</div>
    </div>
    <div class="sheet-body" style="${tstyle(t0)}">
      <div class="tabs" id="tabs"><button data-tab="about" class="on">About</button><button data-tab="stats">Base Stats</button><button data-tab="evo">Evolution</button><button data-tab="moves">Moves</button></div>
      <div id="tabbody"></div>
    </div>
    <div class="capture-bar"><button id="capture"><span class="pball"></span>Capture ${esc(s.n)}</button></div>`;

  $('#back').onclick = () => (history.length > 1 ? history.back() : (location.hash = '#/pokedex'));
  $('#prev')?.addEventListener('click', () => location.replace('#/pokemon/' + (s.dex - 1)));
  $('#next')?.addEventListener('click', () => location.replace('#/pokemon/' + (s.dex + 1)));
  $('#views').onclick = e => {
    const b = e.target.closest('button'); if (!b) return;
    $$('#views button').forEach(x => x.classList.toggle('on', x === b));
    const urls = b.dataset.v === 'art' ? S.still(id) : b.dataset.v === 'front' ? S.front(id) : S.back(id);
    $('#dimg').innerHTML = img(urls, 'd-img' + (b.dataset.v === 'art' ? '' : ' pix'), s.n).replace('loading="lazy"', '');
  };
  $('#capture').onclick = () => openCapture(s);
  $('#dimg').onclick = () => openLightbox(S.hd(id), s.n);

  let tab = 'about', movesTab = 'levelUp';
  const draw = () => {
    $$('#tabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === tab));
    const body = $('#tabbody');
    if (tab === 'about') {
      body.innerHTML = aboutTab(s, kind);
      $$('[data-id]', body).forEach(c => c.onclick = e => { e.stopPropagation(); if (+c.dataset.id !== id) location.hash = '#/pokemon/' + c.dataset.id; });
      $$('[data-stem]', body).forEach(c => c.onclick = () => openLightbox(S.stemHd(c.dataset.stem), c.dataset.name));
    }
    else if (tab === 'stats') body.innerHTML = statsTab(s);
    else if (tab === 'evo') { body.innerHTML = evoTab(s); $$('[data-id]', body).forEach(c => c.onclick = e => { e.stopPropagation(); if (+c.dataset.id !== id) location.hash = '#/pokemon/' + c.dataset.id; }); }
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
  </dl>${formsBlock(s)}${cosmeticBlock(s)}`;

const formChipHTML = (f, cur) => `<button class="formchip ${cur ? 'cur' : ''}" data-id="${f.id}" style="${tstyle(f.t[0])}">${img(S.still(f.id), '', f.n)}<b>${esc(f.n)}</b><small>${f.kind ? esc(kindLabel(f.kind, f.region)) : 'Base form'}</small></button>`;

function formsBlock(s) {
  if (!s.forms || s.forms.length < 2) return '';
  return `<h3>Forms</h3><div class="formrow">${s.forms.map(f => formChipHTML(f, f.current)).join('')}</div>
    <p class="note">Tap a form to open its page.</p>`;
}

function cosmeticBlock(s) {
  if (!s.cosmetic || !s.cosmetic.length) return '';
  const item = c => c.id
    ? `<button class="cosmo ${c.current ? 'cur' : ''}" data-id="${c.id}">${img(S.still(c.id), '', c.n)}<small>${esc(c.n)}</small></button>`
    : `<button class="cosmo" data-stem="${esc(c.stem)}" data-name="${esc(s.n + ' – ' + c.n)}">${img(S.stemHd(c.stem), '', c.n)}<small>${esc(c.n)}</small></button>`;
  return `<h3>Cosmetic forms</h3><div class="cosmogrid">${s.cosmetic.map(item).join('')}</div>
    <p class="note">These only change how it looks; stats and moves stay the same. Tap one to see it larger.</p>`;
}

/* ---------------- full-screen picture ---------------- */
function openLightbox(urls, name) {
  closeLightbox();
  const lb = document.createElement('div');
  lb.id = 'lightbox';
  lb.innerHTML = `<button class="lb-x" aria-label="Close">✕</button>${img(urls, 'lb-img', name).replace('loading="lazy"', '')}<div class="lb-cap">${esc(name)}</div>`;
  lb.onclick = closeLightbox;
  document.body.appendChild(lb);
}
function closeLightbox() { $('#lightbox')?.remove(); }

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
  const card = n => `<div class="evo-card ${n.id === s.evolution.current || (n.id === s.dex && s.kind === '') ? 'cur' : ''}" data-id="${n.id}" style="${tstyle(n.t[0])}">${img(S.still(n.id), '', n.n)}<b>${esc(n.n)}</b><small>#${pad(n.id)}</small>${n.via ? `<button class="via" data-id="${n.via}">from ${esc(n.viaName)}</button>` : ''}</div>`
    + (n.variants && n.variants.length ? `<div class="evo-var">${n.variants.map(v => `<button class="vchip ${v.id === s.evolution.current ? 'cur' : ''}" data-id="${v.id}" style="${tstyle(v.t[0])}">${img(S.still(v.id), '', v.n)}<small>${esc(v.n)}${v.how ? `<br>${esc(v.how)}` : ''}</small></button>`).join('')}</div>` : '');
  return `<div class="evo">${cols.map((c, i) => `${i ? `<span class="evo-arrow">→${(() => { const h = c.find(n => n.how)?.how; return h ? `<small>${esc(h)}</small>` : c.some(n => n.lvl) ? `<small>Lv ${c.find(n => n.lvl).lvl}</small>` : ''; })()}</span>` : ''}<div class="evo-col">${c.map(card).join('')}</div>`).join('')}</div>
    <p class="note" style="text-align:center">Tap a Pokémon to open it.</p>`;
}

function movesTab_(s, which) {
  const defs = [['levelUp', 'Level'], ['machine', 'TM'], ['egg', 'Egg'], ['tutor', 'Tutor']];
  const list = s.moves[which];
  const lead = m => (which === 'levelUp' ? `Lv ${m.lv}` : `Lv ${m.lv} · ${which === 'machine' ? 'TM' : which === 'egg' ? 'Egg' : 'Tutor'}`);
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
      $('#lv', sheet).value = lv; $('#rng', sheet).value = lv; $('#hp', sheet).textContent = maxHp(lv, s.bigHp);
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

/* ---------------- my pokémon: list ---------------- */
const hpColor = f => (f > 0.5 ? '#72c5b4' : f > 0.2 ? '#f0bb73' : '#e8928a');
const mineState = { tab: mem.get('mineTab', 'team') };

function rowHTML(p, i, n) {
  const hf = p.hp / p.maxHp, xf = p.xpNext ? p.xp / p.xpNext : 1;
  return `<div class="prow" data-uid="${p.uid}" style="${tstyle(p.t[0])}">
    <button class="open">
      ${img(S.still(p.id), '', p.n)}
      <span class="info">
        <span class="top"><b>${esc(p.n)}</b><span class="lv">Lv ${p.lv}</span></span>
        <span class="bars">
          <span class="bl">HP</span><span class="bar"><i style="width:${hf * 100}%;background:${hpColor(hf)}"></i></span><span class="bv">${p.hp}/${p.maxHp}</span>
          <span class="bl">EXP</span><span class="bar"><i style="width:${xf * 100}%;background:#8f9bd6"></i></span><span class="bv">${p.xpNext ? p.xp + '/' + p.xpNext : 'MAX'}</span>
        </span>
        <span class="chips">${p.t.map(tchip).join('')}</span>
      </span>
    </button>
    ${mineState.tab === 'team'
      ? `<div class="side"><button data-act="up" ${i === 0 ? 'disabled' : ''} aria-label="Move up">▲</button><button data-act="down" ${i === n - 1 ? 'disabled' : ''} aria-label="Move down">▼</button></div>`
      : p.team ? '<div class="side"><span class="ontag">Team</span></div>' : '<div class="side"><button data-act="add" class="addbtn">+ Team</button></div>'}
  </div>`;
}

async function mineList() {
  const r = await rpc('roster');
  const list = mineState.tab === 'team' ? r.team : r.base;
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="dex-head"><div class="row-between"><h1>My Pokémon</h1>${r.base.some(p => p.hp < p.maxHp) ? '<button class="mini" id="healAll">Heal all</button>' : ''}</div><p>${r.base.length} caught · team ${r.teamCount}/${r.teamSize}</p></div>
    <div class="seg mine-seg" id="mtabs"><button data-t="team" class="${mineState.tab === 'team' ? 'on' : ''}">Team (${r.teamCount}/${r.teamSize})</button><button data-t="base" class="${mineState.tab === 'base' ? 'on' : ''}">Base (${r.base.length})</button></div>
    <div class="plist">${list.length ? list.map((p, i) => rowHTML(p, i, list.length)).join('') :
      `<div class="empty2">${mineState.tab === 'team' ? 'Your team is empty.' : 'Nothing caught yet.'}<br>Open the Pokédex and tap Capture.<br><br><button class="btn primary" onclick="location.hash='#/pokedex'">Go to Pokédex</button></div>`}</div>`;
  $('#back').onclick = () => (history.length > 1 ? history.back() : (location.hash = '#/'));
  $('#healAll')?.addEventListener('click', async () => { await rpc('healAll'); toast('Everyone is fully healed'); mineList(); });
  $('#mtabs').onclick = e => { const b = e.target.closest('button'); if (!b) return; mineState.tab = b.dataset.t; mem.set('mineTab', mineState.tab); mineList(); };
  $$('.prow').forEach(row => {
    const uid = row.dataset.uid;
    $('.open', row).onclick = () => { location.hash = '#/mine/' + uid; };
    $$('[data-act]', row).forEach(b => b.onclick = async () => {
      try {
        if (b.dataset.act === 'add') await rpc('teamAdd', { uid });
        else { const i = list.findIndex(x => x.uid === uid); await rpc('teamMove', { from: i, to: b.dataset.act === 'up' ? i - 1 : i + 1 }); }
        scrollMem[curHash] = window.scrollY; await mineList(); window.scrollTo(0, scrollMem[curHash] || 0);
      } catch (e) { toast(e.message); }
    });
  });
}

/* ---------------- my pokémon: one individual ---------------- */
async function minePokemon(uid) {
  app.innerHTML = '<div class="loading">Loading…</div>';
  let p = await rpc('pokemon', { uid });
  let tab = mineState.dtab || 'moves', learnFilter = 'ready', shown = 60;
  const t0 = () => p.t[0];

  const shell = () => {
    const hf = p.hp / p.maxHp, xf = p.xpNext ? p.xp / p.xpNext : 1;
    $('#phead').innerHTML = `
      <div class="d-title"><h1>${esc(p.n)}</h1><span class="no">Lv ${p.lv}</span></div>
      <div class="d-chips">${p.t.map(tchip).join('')}${p.nick ? `<span class="chip type" style="--tc:var(--tx)">${esc(p.species)}</span>` : ''}<span class="chip type" style="--tc:var(--tx)">${p.team ? 'On team' : 'In base'}</span></div>`;
    $('#vitals').innerHTML = `
      <div class="vrow"><span class="vl">HP</span><span class="bar big"><i style="width:${hf * 100}%;background:${hpColor(hf)}"></i></span><b>${p.hp}/${p.maxHp}</b><button class="mini" id="editHp">Edit</button></div>
      <div class="vrow"><span class="vl">EXP</span><span class="bar big"><i style="width:${xf * 100}%;background:#8f9bd6"></i></span><b>${p.xpNext ? p.xp + '/' + p.xpNext : 'MAX'}</b><button class="mini" id="addXp" ${p.maxLevel ? 'disabled' : ''}>+ EXP</button></div>`;
    $('#editHp').onclick = openHp; $('#addXp').onclick = openXp;
  };

  const draw = () => {
    $$('#ptabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === tab));
    const body = $('#pbody');
    if (tab === 'moves') { body.innerHTML = slotsTab(); $$('.slot', body).forEach(r => r.onclick = () => +r.dataset.slot > 1 && openSlot(+r.dataset.slot)); $('#autoSlots', body).onclick = async () => { p = await rpc('autoSlots', { uid }); draw(); toast('Latest 5 moves placed in slots 2-6'); }; }
    else if (tab === 'known') { body.innerHTML = knownTab(); $$('.move-row', body).forEach(r => r.onclick = () => openKnown(+r.dataset.id)); }
    else {
      body.innerHTML = learnTab();
      $$('.seg button', body).forEach(b => b.onclick = () => { learnFilter = b.dataset.f; shown = 60; draw(); });
      $$('.move-row', body).forEach(r => r.onclick = () => openLearn(+r.dataset.id));
      $('#more', body)?.addEventListener('click', () => { shown += 60; draw(); });
    }
  };

  const slotsTab = () => `
    <p class="note" style="margin-top:0">Slot number sets attack strength. Slot 1 is always nil. Tap slot 2–6 to choose which known move goes there.</p>
    ${p.slots.map(s => {
      const m = s.move;
      return `<button class="slot ${s.locked ? 'locked' : ''}" data-slot="${s.slot}" ${m ? `style="${tstyle(m.t)}"` : ''}>
        <span class="sn">${s.slot}</span>
        <span class="sm">${s.locked ? '<span class="mn muted">Nil (locked)</span>' : m ? `<span class="mn">${esc(m.n)}</span><span class="meta">${tsolid(m.t)}<span class="cat">${m.c}</span></span>` : '<span class="mn muted">Empty — tap to assign</span>'}</span>
        <span class="sv"><b>${s.value}</b>${m && m.c === 'status' ? '<small>no dmg</small>' : '<small>attack</small>'}</span>
      </button>`;
    }).join('')}
    <button class="btn" id="autoSlots" style="width:100%;margin-top:14px">Auto-fill with latest 5 moves</button>`;

  const knownTab = () => p.known.length ? `
    <p class="note" style="margin-top:0">${p.known.length} known move${p.known.length === 1 ? '' : 's'}. Tap one to slot it or forget it.</p>
    ${p.known.map(m => `
    <button class="move-row" data-id="${m.id}">
      <span class="lv">${m.slot ? 'S' + m.slot : '—'}</span>
      <span><span class="mn">${esc(m.n)}</span><span class="meta">${tsolid(m.t)}<span class="cat">${m.c}</span></span></span>
      <span class="pw"><b>${m.pw ?? '—'}</b>${m.ac != null ? m.ac + '% acc' : 'acc —'}</span>
    </button>`).join('')}` : '<p class="muted" style="text-align:center;padding:24px 0">No moves known yet.</p>';

  const MET = { level_up: 'Level', machine: 'TM', egg: 'Egg', tutor: 'Tutor' };
  const learnTab = () => {
    const defs = [['ready', 'Ready'], ['level_up', 'Level'], ['machine', 'TM'], ['egg', 'Egg'], ['tutor', 'Tutor']];
    const cnt = f => p.learnable.filter(m => f === 'ready' ? m.ok : m.method === f).length;
    const list = p.learnable.filter(m => learnFilter === 'ready' ? m.ok : m.method === learnFilter);
    const lead = m => (m.method === 'level_up' ? `Lv ${m.lvReq}` : `Lv ${m.lvReq} · ${MET[m.method] || m.method}`);
    return `<div class="seg">${defs.map(([k, l]) => `<button data-f="${k}" class="${k === learnFilter ? 'on' : ''}">${l} (${cnt(k)})</button>`).join('')}</div>
      <p class="note" style="margin-top:0">Level-up moves: 4 at Lv 1, then one new move every 5 levels up to 60, then 70, 80, 90, 100. Every TM move unlocks at Lv 40. Egg and tutor moves need a condition from the table — you confirm it when learning.</p>
      ${list.slice(0, shown).map(m => `
      <button class="move-row ${m.ok ? '' : 'dim'}" data-id="${m.id}">
        <span class="lv">${lead(m)}</span>
        <span><span class="mn">${esc(m.n)}</span><span class="meta">${tsolid(m.t)}<span class="cat">${m.c}</span></span></span>
        <span class="pw"><b>${m.pw ?? '—'}</b>${m.ac != null ? m.ac + '% acc' : 'acc —'}</span>
      </button>`).join('') || '<p class="muted" style="text-align:center;padding:24px 0">Nothing here.</p>'}
      ${list.length > shown ? `<button class="btn" id="more" style="width:100%;margin-top:12px">Show more (${list.length - shown} left)</button>` : ''}`;
  };

  /* ----- sheets ----- */
  const apply = async (method, args, msg) => {
    try { p = await rpc(method, { uid, ...args }); shell(); draw(); if (msg) toast(msg); return true; }
    catch (e) { toast(e.message); return false; }
  };

  function openSlot(slot) {
    const cur = p.slots[slot - 1].move;
    openSheet(`
      <h2>Slot ${slot} <small class="muted">· attack ${p.slots[slot - 1].value}</small></h2>
      ${p.known.length ? p.known.map(m => `
        <button class="move-row pick" data-id="${m.id}" ${cur && cur.id === m.id ? 'disabled' : ''}>
          <span class="lv">${m.slot ? 'S' + m.slot : ''}</span>
          <span><span class="mn">${esc(m.n)}</span><span class="meta">${tsolid(m.t)}<span class="cat">${m.c}</span></span></span>
          <span class="pw"><b>${m.pw ?? '—'}</b>${cur && cur.id === m.id ? 'here' : ''}</span>
        </button>`).join('') : '<p class="muted">Learn a move first (Learn tab).</p>'}
      <div class="btn-row"><button class="btn" id="cancel">Close</button>${cur ? '<button class="btn" id="clr">Clear slot</button>' : ''}</div>`,
    sh => {
      $$('.move-row.pick', sh).forEach(r => r.onclick = async () => { if (await apply('assign', { slot, move: +r.dataset.id })) closeSheet(); });
      $('#cancel', sh).onclick = () => closeSheet();
      $('#clr', sh)?.addEventListener('click', async () => { if (await apply('clearSlot', { slot })) closeSheet(); });
    });
  }

  function openKnown(id) {
    const m = p.known.find(x => x.id === id);
    openSheet(`
      <h2>${esc(m.n)}</h2>
      <div class="lbl">Put in slot</div>
      <div class="chips-wrap">${[2, 3, 4, 5, 6].map(s => `<button class="chip pick ${m.slot === s ? 'on' : ''}" data-s="${s}">${s} · ${[0, 0, 20, 50, 100, 150, 200][s]}</button>`).join('')}</div>
      <div class="btn-row"><button class="btn" id="info">Move info</button><button class="btn danger" id="forget">Forget</button></div>`,
    sh => {
      $$('[data-s]', sh).forEach(b => b.onclick = async () => { if (await apply('assign', { slot: +b.dataset.s, move: id })) closeSheet(); });
      $('#info', sh).onclick = () => openMove(id);
      $('#forget', sh).onclick = async () => { if (await apply('forget', { move: id }, `${m.n} forgotten`)) closeSheet(); };
    });
  }

  function openLearn(id) {
    const m = p.learnable.find(x => x.id === id);
    const cond = m.method === 'egg' || m.method === 'tutor';
    openSheet(`
      <h2>${esc(m.n)}</h2>
      <p>${tsolid(m.t)} <span class="cat">${m.c}</span> &nbsp; Power ${m.pw ?? '—'} · Acc ${m.ac ?? '—'}</p>
      <p class="muted">${m.lvOk ? `Unlocked at level ${m.lvReq} — ${esc(p.n)} is level ${p.lv}.` : `Unlocks at level ${m.lvReq}. ${esc(p.n)} is level ${p.lv}.`}${m.method === 'machine' ? ' TM moves unlock at level 40 for every Pokémon.' : ''}${m.tm ? (m.hasTm ? ` You have the ${esc(m.tm)}.` : ` Needs the ${esc(m.tm)} in your bag — buy it in Poke'Mart.`) : ''}${cond ? ` Learned by ${MET[m.method]}, so it also needs the condition from the table.` : ''}</p>
      ${cond ? '<label class="check"><input type="checkbox" id="cond"> The condition was met at the table</label>' : ''}
      <div class="btn-row"><button class="btn" id="info">Move info</button><button class="btn primary" id="learn" ${!m.lvOk || (m.tm && !m.hasTm) ? 'disabled' : ''}>Learn</button></div>`,
    sh => {
      $('#info', sh).onclick = () => openMove(id);
      $('#learn', sh).onclick = async () => {
        const ok = await apply('learn', { move: id, conditionMet: cond ? $('#cond', sh).checked : false }, `${esc(p.n)} learned ${m.n}`);
        if (ok) closeSheet();
      };
    });
  }

  function openHp() {
    openSheet(`
      <h2>Set HP</h2>
      <div class="stepper"><button id="m10">−10</button><input id="hpv" type="number" inputmode="numeric" min="0" max="${p.maxHp}" value="${p.hp}"><button id="p10">+10</button></div>
      <input type="range" id="hpr" min="0" max="${p.maxHp}" value="${p.hp}">
      <div class="hp-note">Max HP: <b>${p.maxHp}</b></div>
      <div class="btn-row"><button class="btn" id="full">Full heal</button><button class="btn primary" id="ok">Save</button></div>`,
    sh => {
      let v = p.hp;
      const set = x => { v = Math.max(0, Math.min(p.maxHp, Math.round(+x) || 0)); $('#hpv', sh).value = v; $('#hpr', sh).value = v; };
      $('#m10', sh).onclick = () => set(v - 10); $('#p10', sh).onclick = () => set(v + 10);
      $('#hpr', sh).oninput = e => set(e.target.value); $('#hpv', sh).onchange = e => set(e.target.value);
      $('#full', sh).onclick = async () => { if (await apply('heal', {}, 'Fully healed')) closeSheet(); };
      $('#ok', sh).onclick = async () => { if (await apply('setHp', { hp: v })) closeSheet(); };
    });
  }

  function openXp() {
    openSheet(`
      <h2>Add EXP</h2>
      <p class="muted">${esc(p.n)} needs ${p.xpNext - p.xp} more EXP to reach Lv ${p.lv + 1}.</p>
      <div class="stepper"><input id="xpv" type="number" inputmode="numeric" min="0" value="0"></div>
      <div class="chips-wrap" style="justify-content:center">${[50, 100, 250, 500, 1000].map(n => `<button class="chip pick" data-a="${n}">+${n}</button>`).join('')}</div>
      <div class="btn-row"><button class="btn" id="cancel">Cancel</button><button class="btn primary" id="ok">Add</button></div>`,
    sh => {
      const inp = $('#xpv', sh);
      $$('[data-a]', sh).forEach(b => b.onclick = () => { inp.value = (+inp.value || 0) + +b.dataset.a; });
      $('#cancel', sh).onclick = () => closeSheet();
      $('#ok', sh).onclick = async () => {
        const amount = Math.max(0, Math.round(+inp.value) || 0);
        try {
          const r = await rpc('addExp', { uid, amount });
          p = r; shell(); draw(); closeSheet();
          toast(r.levelsGained ? `Level up! Now Lv ${r.lv}${r.newMoves.length ? ' · learned ' + r.newMoves.map(m => m.n).join(', ') : ''}` : `+${amount} EXP`);
        } catch (e) { toast(e.message); }
      };
    });
  }

  function openRename() {
    openSheet(`
      <h2>Nickname</h2>
      <div class="stepper"><input id="nk" type="text" maxlength="24" value="${esc(p.nick || '')}" placeholder="${esc(p.species)}" style="width:100%;font-size:20px"></div>
      <p class="note" style="text-align:center">Leave blank to use the species name.</p>
      <div class="btn-row"><button class="btn" id="cancel">Cancel</button><button class="btn primary" id="ok">Save</button></div>`,
    sh => {
      $('#cancel', sh).onclick = () => closeSheet();
      $('#ok', sh).onclick = async () => { if (await apply('rename', { name: $('#nk', sh).value })) closeSheet(); };
    });
  }

  function openRelease() {
    openSheet(`
      <h2>Release ${esc(p.n)}?</h2>
      <p class="muted">Lv ${p.lv} ${esc(p.species)} will be removed permanently, along with its moves and EXP. This can't be undone.</p>
      <div class="btn-row"><button class="btn" id="cancel">Keep</button><button class="btn danger" id="ok">Release</button></div>`,
    sh => {
      $('#cancel', sh).onclick = () => closeSheet();
      $('#ok', sh).onclick = async () => {
        try { await rpc('release', { uid }); closeSheet(); toast(`${p.n} was released`); history.length > 1 ? history.back() : (location.hash = '#/mine'); }
        catch (e) { toast(e.message); }
      };
    });
  }

  const evoNeeds = e => {
    const parts = [];
    if (e.lvl) parts.push(p.lv >= e.lvl ? `Lv ${e.lvl} ✓` : `Lv ${e.lvl} (now ${p.lv})`);
    if (e.item) parts.push(e.hasItem ? `${esc(e.item)} ✓ (used up)` : `${esc(e.item)} — buy in Poke'Mart`);
    if (e.cond) parts.push(esc(e.cond));
    return parts.join(' · ') || 'Ready';
  };

  function openEvolve() {
    openSheet(`
      <h2>Evolve ${esc(p.n)}</h2>
      <p class="muted">Level, EXP, moves and nickname stay as they are.</p>
      ${p.evolutions.map(e => `<button class="evo-opt ${e.ok ? '' : 'off'}" data-to="${e.id}" style="${tstyle(e.t[0])}">${img(S.still(e.id), '', e.n)}<span><b>${esc(e.n)}</b><small>${evoNeeds(e)}</small></span></button>`).join('')}
      ${p.evolutions.some(e => e.cond) ? '<label class="check"><input type="checkbox" id="econd"> The extra condition (shown under the Pokémon) was met at the table</label>' : ''}
      <div class="btn-row"><button class="btn" id="cancel">Cancel</button></div>`,
    sh => {
      $('#cancel', sh).onclick = () => closeSheet();
      $$('[data-to]', sh).forEach(b => b.onclick = async () => {
        const e = p.evolutions.find(x => x.id === +b.dataset.to);
        if (!e.ok) { toast(e.lvl && p.lv < e.lvl ? `Needs level ${e.lvl}` : `Needs a ${e.item}`); return; }
        try {
          p = await rpc('evolve', { uid, to: e.id, conditionMet: $('#econd', sh)?.checked === true });
          closeSheet(); toast(`${p.species} evolved!`);
          app.innerHTML = ''; await minePokemon(uid);
        } catch (err) { toast(err.message); }
      });
    });
  }

  app.innerHTML = `
    <div class="d-hero short" style="${tstyle(t0())}">
      <div class="deco"></div>
      <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button><span style="flex:1"></span><button class="icon-btn" id="rename" aria-label="Nickname">✎</button></div>
      <div id="phead"></div>
      <div class="view-toggle" id="views"><button class="on" data-v="art">Art</button><button data-v="front">Front</button><button data-v="back">Back</button></div>
      <div id="dimg">${img(S.still(p.id), 'd-img small', p.n).replace('loading="lazy"', '')}</div>
    </div>
    <div class="sheet-body short" style="${tstyle(t0())}">
      <div id="vitals" class="vitals"></div>
      <div class="tabs" id="ptabs"><button data-tab="moves">Moves</button><button data-tab="known">Known</button><button data-tab="learn">Learn</button></div>
      <div id="pbody"></div>
      <div class="manage">
        <button class="btn" id="teamBtn"></button>
        ${p.evolutions.length && !p.form ? '<button class="btn primary" id="evolve">Evolve</button>' : ''}
        ${p.forms && (p.forms.current || p.forms.options.length) ? `<button class="btn ${p.form ? 'primary' : ''}" id="formsBtn">${p.form ? 'Form: ' + esc(p.forms.current) : 'Mega / Forms'}</button>` : ''}
        <button class="btn danger" id="release">Release</button>
      </div>
    </div>`;

  const teamBtn = () => {
    const b = $('#teamBtn'); b.textContent = p.team ? 'Move to base only' : 'Add to team';
    b.onclick = async () => { try { await rpc(p.team ? 'teamRemove' : 'teamAdd', { uid }); p = await rpc('pokemon', { uid }); shell(); teamBtn(); toast(p.team ? 'Added to team' : 'Removed from team'); } catch (e) { toast(e.message); } };
  };
  $('#back').onclick = () => (history.length > 1 ? history.back() : (location.hash = '#/mine'));
  $('#rename').onclick = openRename;
  $('#release').onclick = openRelease;
  $('#evolve')?.addEventListener('click', openEvolve);
  $('#formsBtn')?.addEventListener('click', () => formsSheet(p, uid, async () => { app.innerHTML = ''; await minePokemon(uid); }));
  $('#views').onclick = e => {
    const b = e.target.closest('button'); if (!b) return;
    $$('#views button').forEach(x => x.classList.toggle('on', x === b));
    const urls = b.dataset.v === 'art' ? S.still(p.id) : b.dataset.v === 'front' ? S.front(p.id) : S.back(p.id);
    $('#dimg').innerHTML = img(urls, 'd-img small' + (b.dataset.v === 'art' ? '' : ' pix'), p.n).replace('loading="lazy"', '');
  };
  $('#ptabs').onclick = e => { const b = e.target.closest('button'); if (b) { tab = b.dataset.tab; mineState.dtab = tab; shown = 60; draw(); } };
  shell(); teamBtn(); draw();
}

/* ---------------- battle calculator ---------------- */
const bs = { timer: null, last: '', pick: null, lead: null, finished: null, finishing: false, returnTo: null, enc: false, cap: null, quest: false, menu: 'main', scene: null };
const lsGet = (k, d) => { try { return localStorage.getItem(k) ?? d; } catch (e) { return d; } };
const lsSet = (k, v) => { try { localStorage.setItem(k, v); } catch (e) { /* ignore */ } };
const STAGE = { atk: 'ATK', def: 'DEF', spd: 'SPD' };

async function battle() {
  const st = await rpc('bState');
  if (st.role) return battleRun();
  battleLobby();
}

function battleLobby() {
  bs.returnTo = null; bs.enc = false; bs.menu = 'main'; bs.scene = null;
  clearInterval(bs.timer); bs.last = ''; bs.pick = null; bs.lead = null; bs.finished = null; bs.finishing = false;
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="dex-head"><h1>Battle Calculator</h1><p>Two phones, one hotspot. Pick your moves in secret, the app does the maths.</p></div>
    <div class="lobby">
      <div class="lbl">Your name</div>
      <input id="pname" class="textin" maxlength="24" value="${esc(lsGet('pname', ''))}" placeholder="Trainer">
      <div class="lobcard">
        <b>Host a battle</b>
        <p>Turn on your phone's hotspot. Your friend connects to it and joins using the address shown here.</p>
        <button class="btn primary" id="host">Host</button>
      </div>
      <div class="lobcard">
        <b>Join a battle</b>
        <p>Connect to your friend's hotspot, then type the address they see.</p>
        <input id="hip" class="textin" inputmode="decimal" placeholder="192.168.43.1" value="${esc(lsGet('hip', ''))}">
        <button class="btn primary" id="join" style="margin-top:10px">Join</button>
      </div>
      <p class="note" style="text-align:center">Your current team (${'<span id="tc">…</span>'}) is what you battle with. Both phones need a Pokémon that can fight.</p>
    </div>`;
  rpc('roster').then(r => { const e = $('#tc'); if (e) e.textContent = r.team.map(p => p.n).join(', ') || 'empty'; });
  $('#back').onclick = () => (location.hash = '#/');
  const name = () => { const v = $('#pname').value.trim(); lsSet('pname', v); return v; };
  $('#host').onclick = async () => { try { await rpc('bHost', { name: name() }); battleRun(); } catch (e) { toast(e.message); } };
  $('#join').onclick = async () => {
    const ip = $('#hip').value.trim(); if (!ip) return toast('Type the host\'s address first');
    lsSet('hip', ip); const b = $('#join'); b.disabled = true; b.textContent = 'Connecting…';
    try { await rpc('bJoin', { name: name(), ip }); battleRun(); }
    catch (e) { toast('Could not connect: ' + e.message); b.disabled = false; b.textContent = 'Join'; }
  };
}

function battleRun() {
  bs.last = ''; clearInterval(bs.timer);
  const tick = async () => {
    let st; try { st = await rpc('bState'); } catch (e) { return; }
    if (!st.role) return battleLobby();
    const key = JSON.stringify([st.view, st.connected, st.error, st.ips, st.peer, bs.pick, bs.lead, bs.finished, st.wild, bs.cap]);
    if (key === bs.last) return;
    bs.last = key; battleDraw(st);
  };
  tick(); bs.timer = setInterval(tick, 700);
}

async function battleLeave() {
  clearInterval(bs.timer);
  try { await rpc('bLeave'); } catch (e) { /* already closed */ }
  const to = bs.returnTo || '#/'; bs.returnTo = null; bs.enc = false; bs.cap = null; bs.quest = false;
  if (location.hash === to) route(); else location.hash = to;
}

const hpBar = (hp, max, big) => { const f = max ? hp / max : 0; return `<span class="bar ${big ? 'big' : ''}"><i style="width:${f * 100}%;background:${hpColor(f)}"></i></span>`; };
const stageBadges = p => [['atk', p.atk], ['def', p.def], ['spd', p.spd]].filter(([, v]) => v).map(([k, v]) => `<span class="stg ${v > 0 ? 'up' : 'dn'}">${STAGE[k]} ${v > 0 ? '+' : ''}${v}</span>`).join('');
const statusBadges = p => (p.status ? `<span class="stg st">${esc(p.status)}</span>` : '') + (p.confused ? '<span class="stg st">Confused</span>' : '');

function battleDraw(st) {
  const v = st.view;
  if (!v) {
    const host = st.role === 'host';
    app.innerHTML = `
      <div class="topbar"><button class="icon-btn" id="leave" aria-label="Cancel">←</button></div>
      <div class="dex-head"><h1>${host ? 'Waiting for a friend' : 'Connecting…'}</h1></div>
      <div class="lobby">
        ${host ? `<div class="lobcard"><b>Your address${st.ips.length > 1 ? 'es' : ''}</b>
          ${st.ips.length ? st.ips.map(ip => `<div class="ip">${esc(ip)}</div>`).join('') : '<p>No network address found. Turn on your hotspot, then go back and host again.</p>'}
          <p>Your friend joins that address (port ${st.port} is automatic).</p></div>`
          : '<div class="lobcard"><p>Reaching the host…</p></div>'}
        ${st.error ? `<p class="err">${esc(st.error)}</p>` : ''}
        <button class="btn" id="leave2">Cancel</button>
      </div>`;
    $('#leave').onclick = $('#leave2').onclick = battleLeave;
    return;
  }
  if (v.phase === 'leads') return drawLeads(st, v);
  drawArena(st, v);
}

function teamCard(p, extra = '', cls = '') {
  return `<button class="bcard ${cls}" data-idx="${p.idx}" style="${tstyle(p.t[0])}" ${extra}>
    ${img(S.still(p.id), '', p.n)}
    <span class="info"><b>${esc(p.n)}</b><span class="lvl">Lv ${p.lv}</span>${hpBar(p.hp, p.maxHp)}<small>${p.hp}/${p.maxHp}${p.status ? ' · ' + esc(p.status) : ''}${p.fainted ? ' · Fainted' : ''}</small></span>
  </button>`;
}

function drawLeads(st, v) {
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="leave" aria-label="Leave">←</button></div>
    <div class="dex-head"><h1>Choose your lead</h1><p>${esc(v.you)} vs ${esc(v.foeName)} · ${v.foeTeam} Pokémon on their team</p></div>
    <div class="plist">${v.team.map(p => teamCard(p, p.fainted || v.picked ? 'disabled' : '', (bs.lead === p.idx ? 'sel' : '') + (p.fainted ? ' down' : ''))).join('')}</div>
    <p class="note" style="text-align:center">${v.picked ? `Waiting for ${esc(v.foeName)} to choose…` : 'Tap the Pokémon you want to send out first.'}</p>`;
  $('#leave').onclick = battleLeave;
  $$('.bcard').forEach(b => b.onclick = async () => { try { bs.lead = +b.dataset.idx; await rpc('bLead', { idx: bs.lead }); } catch (e) { bs.lead = null; toast(e.message); } });
}

function drawArena(st, v) {
  const me = v.team[v.active], foe = v.foeActive;
  const lost = !st.connected && !v.over;
  const waitingPick = v.phase === 'pick' && v.picked;
  const d = v.detail;
  const logHTML = `<div class="blog"><div class="h">${v.turn <= 1 && !d ? 'Battle start' : 'Last turn'}</div>
    ${d ? `<div class="vs"><span>${esc(d.move[0])}${d.slot[0] ? ` <small>slot ${d.slot[0]}</small>` : ''}<b>${d.atk[0]}</b></span><i>vs</i><span>${esc(d.move[1])}${d.slot[1] ? ` <small>slot ${d.slot[1]}</small>` : ''}<b>${d.atk[1]}</b></span></div>` : ''}
    ${v.log.map(l => `<p>${esc(l)}</p>`).join('')}</div>`;

  let actions = '';
  if (v.over) {
    actions = `<div class="result ${v.result}"><b>${v.result === 'win' ? 'You win!' : v.result === 'loss' ? 'You lost' : 'Draw'}</b>
      ${bs.finished && bs.finished.quest ? `<p class="questline">${bs.finished.quest.win ? (bs.finished.quest.first ? `🏅 ${esc(bs.finished.quest.badge)} earned!${bs.finished.quest.regionDone ? ' 🏆 Region cleared!' : ''}` : 'Rematch won.') : `${esc(bs.finished.quest.name)} wins this time.`}</p>` : ''}
      ${bs.finished && bs.finished.money ? `<p class="moneyline ${bs.finished.money < 0 ? 'neg' : ''}">${bs.finished.money > 0 ? 'You received' : 'You paid'} ${yen(Math.abs(bs.finished.money))} · balance ${yen(bs.finished.balance)}</p>` : ''}
      ${bs.finished ? `<div class="xp">${bs.finished.results.map(r => `<div class="xprow"><span>${esc(r.n)}</span><span>${r.exp ? '+' + r.exp + ' EXP' : '—'}${r.levelsGained ? ` · <b>Lv ${r.lv}!</b>` : ''}${r.newMoves.length ? ' · learned ' + r.newMoves.map(m => esc(m.n)).join(', ') : ''}</span><span class="muted">${r.hp}/${r.maxHp} HP</span></div>`).join('') || '<p class="muted">Results were already saved.</p>'}</div>` : '<p class="muted">Saving results…</p>'}
      ${bs.enc && v.result === 'win' ? `<button class="btn primary" id="capwild" style="width:100%;margin-top:12px" ${bs.cap ? 'disabled' : ''}>${bs.cap ? 'Captured ' + esc(bs.cap) + '!' : 'Capture ' + esc(foe.n)}</button>` : ''}
      ${bs.enc && v.result === 'win' && !bs.cap ? '<button class="btn" id="leavewild" style="width:100%;margin-top:12px">Leave without capturing</button>' : ''}
      <button class="btn ${bs.enc && v.result === 'win' && !bs.cap ? '' : 'primary'}" id="done" style="width:100%;margin-top:12px">${bs.enc ? 'Back to the list' : bs.quest ? 'Back to the region' : 'Done'}</button></div>`;
    if (!bs.finished && !bs.finishing) {
      bs.finishing = true;
      rpc('bFinish').then(r => { bs.finished = r; }).catch(e => { bs.finished = { results: [] }; toast(e.message); });
    }
  } else if (v.mustReplace) {
    actions = `<div class="lbl">Your Pokémon fainted — send out the next one</div><div class="plist">${v.team.map(p => teamCard(p, p.fainted ? 'disabled' : '', p.fainted ? 'down' : '')).join('')}</div>`;
  } else if (v.waitingReplace) {
    actions = `<p class="wait">Waiting for ${esc(v.foeName)} to send out a Pokémon…</p>`;
  } else if (waitingPick && st.wild) {
    const w = st.wild.team[st.wild.active];
    actions = `<div class="lbl">Now pick ${esc(w.n)}'s move (${bs.quest ? esc(v.foeName) : 'wild'})</div><div class="mgrid">${w.slots.map(s => {
      const m = s.move; return `<button class="mbtn" data-wslot="${s.slot}" ${m ? `style="${tstyle(m.t)}"` : ''}><span class="sn">${s.slot}</span><span class="mname">${s.slot === 1 ? 'Nil' : m ? esc(m.n) : 'Empty'}</span><span class="mval">${m && m.c === 'status' ? 0 : s.value}</span><span class="mmeta">${m ? (m.c === 'status' ? 'status · no damage' : esc(m.c)) : 'attack 0'}</span></button>`; }).join('')}</div>
    ${st.wild.team.length > 1 ? `<div class="lbl">Or tap to switch ${esc(v.foeName)}'s Pokémon <small class="muted">(uses their turn)</small></div>
    <div class="swrow">${st.wild.team.filter(p => p.idx !== st.wild.active && !p.fainted).map(p => `<button class="sw" data-wsw="${p.idx}" style="${tstyle(p.t[0])}">${img(S.still(p.id), '', p.n)}<b>${esc(p.n)}</b><small>Lv ${p.lv} · ${p.hp}/${p.maxHp}</small></button>`).join('') || '<span class="muted">No other Pokémon left.</span>'}</div>` : ''}`;
  } else if (waitingPick) {
    actions = `<p class="wait">Move locked in. Waiting for ${esc(v.foeName)}…</p>`;
  } else {
    const grid = me.slots.map(s => {
      const m = s.move, mult = m && m.mult != null ? m.mult : null;
      const cls = mult === 0 ? 'imm' : mult > 1 ? 'sup' : mult != null && mult < 1 ? 'res' : '';
      return `<button class="mbtn ${bs.pick === s.slot ? 'sel' : ''}" data-slot="${s.slot}" ${m ? `style="${tstyle(m.t)}"` : ''}>
        <span class="sn">${s.slot}</span><span class="mname">${s.slot === 1 ? 'Nil' : m ? esc(m.n) : 'Empty'}</span>
        <span class="mval">${m && m.c === 'status' ? 0 : s.value}</span>
        ${m ? `<span class="mmeta">${m.c === 'status' ? 'status · no damage' : esc(m.c)}${mult != null && mult !== 1 ? ` <em class="${cls}">×${fmt(mult)}</em>` : ''}</span>` : '<span class="mmeta">attack 0</span>'}</button>`;
    }).join('');
    if (bs.menu === 'fight') {
      actions = `<div class="mgrid">${grid}</div>
      <button class="btn primary lock" id="lock" ${bs.pick ? '' : 'disabled'}>${bs.pick ? `Lock in slot ${bs.pick}` : 'Pick a slot'}</button>
      <button class="btn lock" id="mback">◀ Back</button>`;
    } else if (bs.menu === 'mons') {
      actions = `<div class="lbl">Switch Pokémon <small class="muted">(uses your turn — the foe hits the one that comes in)</small></div>
      <div class="swrow">${v.team.filter(p => p.idx !== v.active && !p.fainted).map(p => `<button class="sw" data-sw="${p.idx}" style="${tstyle(p.t[0])}">${img(S.still(p.id), '', p.n)}<b>${esc(p.n)}</b><small>${p.hp}/${p.maxHp}</small></button>`).join('') || '<span class="muted">No other Pokémon can battle.</span>'}</div>
      <button class="btn lock" id="mback">◀ Back</button>`;
    } else {
      actions = st.formOptions && st.formOptions.length ? '<button class="btn formbtn" id="bform">⚡ Mega / Form change <small>(free · once per battle)</small></button>' : '';
    }
  }

  const SCENES = ['grass', 'forest', 'beach', 'cave'];
  if (v.turn <= 1 && !v.detail) bs.scene = null;
  const scene = bs.scene || (bs.scene = SCENES[(foe.id * 7 + v.team.length) % 4]);
  const inMenu = !v.over && !v.mustReplace && !v.waitingReplace && !waitingPick && !lost;
  const msg = v.over ? (v.result === 'win' ? `${esc(foe.n)} fainted! You win!` : v.result === 'loss' ? 'You lost the battle…' : 'It was a draw.')
    : v.mustReplace ? `${esc(me.n)} fainted! Send out the next Pokémon.`
    : v.waitingReplace ? `Waiting for ${esc(v.foeName)} to send out a Pokémon…`
    : waitingPick ? (st.wild ? `Pick ${esc(st.wild.team[st.wild.active].n)}'s move.` : `Move locked in. Waiting for ${esc(v.foeName)}…`)
    : bs.menu === 'fight' ? 'Choose a move.' : bs.menu === 'mons' ? 'Choose a Pokémon.'
    : v.turn <= 1 && !d ? `${esc(v.foeName === 'Wild' || bs.enc ? 'Wild ' + foe.n : v.foeName + ' sent out ' + foe.n)}!<br>What will ${esc(me.n)} do?` : `What will ${esc(me.n)} do?`;
  const menu = inMenu && (!bs.menu || bs.menu === 'main') ? `<div class="fmenu"><button data-m="fight">FIGHT</button><button data-m="bag">BAG</button><button data-m="mons">POKéMON</button><button data-m="run">RUN</button></div>` : '';
  const box = (p, own) => `<div class="ibox ${own ? 'own' : 'foe'}"><div class="r1"><b>${esc(p.n)}</b><span>Lv${p.lv}</span></div>
    <div class="r2"><span class="hpl">HP</span>${hpBar(p.hp, p.maxHp, true)}</div>${own ? `<div class="hpn">${p.hp}/ ${p.maxHp}</div>` : ''}
    <div class="stgs">${statusBadges(p)}${stageBadges(p)}</div></div>`;

  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="leave" aria-label="Leave">←</button><span style="flex:1;text-align:center;font-weight:700">Turn ${v.turn}</span><span class="foeleft">${esc(v.foeName)}: ${v.foeLeft}/${v.foeTeam} left</span></div>
    ${lost ? `<div class="banner">Connection lost. <button class="mini" id="leave3">Leave</button></div>` : ''}
    ${st.error && !lost ? `<div class="banner">${esc(st.error)}</div>` : ''}
    <div class="scene ${scene}">
      <div class="bgfx"></div>
      ${box(foe, false)}
      <div class="spot foe"><i class="plat"></i>${img(S.front(foe.id), 'spr', foe.n).replace('loading="lazy"', '')}</div>
      <div class="spot me"><i class="plat"></i>${img(S.back(me.id), 'spr', me.n).replace('loading="lazy"', '')}</div>
      ${box(me, true)}
    </div>
    <div class="fpanel"><div class="fmsg">${msg}</div>${menu}</div>
    <div class="bactions">${actions}</div>
    ${logHTML}`;

  const askLeave = () => (v.over || lost ? battleLeave() : openSheet(`<h2>Leave the battle?</h2><p class="muted">The battle ends for both players and nothing is saved.</p><div class="btn-row"><button class="btn" id="stay">Stay</button><button class="btn danger" id="go">Leave</button></div>`, sh => { $('#stay', sh).onclick = () => closeSheet(); $('#go', sh).onclick = () => { closeSheet(); battleLeave(); }; }));
  $('#leave').onclick = askLeave;
  $$('[data-m]').forEach(b => b.onclick = () => {
    const m = b.dataset.m;
    if (m === 'run') return askLeave();
    if (m === 'bag') return toast("Bag items can't be used in battle yet");
    bs.menu = m; bs.pick = null; battleDraw(st);
  });
  $('#mback')?.addEventListener('click', () => { bs.menu = 'main'; bs.pick = null; battleDraw(st); });
  $('#leave3')?.addEventListener('click', battleLeave);
  $('#bform')?.addEventListener('click', () => openSheet(`
    <h2>Change form</h2>
    <p class="muted">Doesn't use your turn. ${esc(me.n)} gets +100 max HP and +100 current HP. You can do this once per battle.</p>
    ${st.formOptions.map(o => `<button class="evo-opt ${o.ok ? '' : 'off'}" data-fo="${o.id}" style="${tstyle(o.t[0])}">${img(S.still(o.id), '', o.n)}<span><b>${esc(o.n)}</b><small>${o.ok ? (o.items.length ? 'Uses ' + esc(o.items.join(' + ')) + ' (kept)' : 'Ready') : esc(o.why)}</small></span></button>`).join('')}
    <div class="btn-row"><button class="btn" id="cancel">Close</button></div>`,
  sh => {
    $('#cancel', sh).onclick = () => closeSheet();
    $$('[data-fo]', sh).forEach(b => b.onclick = async () => {
      const o = st.formOptions.find(x => x.id === +b.dataset.fo);
      if (!o.ok) { toast(o.why); return; }
      try { await rpc('bForm', { to: o.id }); closeSheet(); toast(`${me.n} became ${o.n}!`); bs.last = ''; } catch (e) { toast(e.message); }
    });
  }));
  $('#done')?.addEventListener('click', battleLeave);
  $('#leavewild')?.addEventListener('click', async () => { try { await rpc('encEnd'); } catch (e) { /* nothing open */ } bs.returnTo = '#/'; battleLeave(); toast('You left without capturing'); });
  $('#capwild')?.addEventListener('click', async () => { try { const r = await rpc('encCapture'); bs.cap = r.name; toast(`${r.name} (Lv ${r.level}) captured${r.toTeam ? ' and added to your team' : ' and sent to your base'}`); bs.last = ''; } catch (e) { toast(e.message); } });
  $$('[data-wsw]').forEach(b => b.onclick = async () => { try { await rpc('bActWild', { kind: 'switch', n: +b.dataset.wsw }); } catch (e) { toast(e.message); } });
  $$('[data-wslot]').forEach(b => b.onclick = async () => { try { await rpc('bActWild', { kind: 'attack', n: +b.dataset.wslot }); } catch (e) { toast(e.message); } });
  $$('.mbtn[data-slot]').forEach(b => b.onclick = () => { bs.pick = +b.dataset.slot; battleDraw(st); });
  $('#lock')?.addEventListener('click', async () => {
    const n = bs.pick; if (!n) return;
    try { await rpc('bAct', { kind: 'attack', n }); bs.pick = null; bs.menu = 'main'; } catch (e) { toast(e.message); }
  });
  $$('.sw').forEach(b => b.onclick = () => {
    const p = v.team[+b.dataset.sw];
    openSheet(`<h2>Switch to ${esc(p.n)}?</h2><p class="muted">Switching uses your turn. ${esc(foe.n)} attacks ${esc(p.n)} with nothing to clash against.</p><div class="btn-row"><button class="btn" id="no">Cancel</button><button class="btn primary" id="yes">Switch</button></div>`,
      sh => { $('#no', sh).onclick = () => closeSheet(); $('#yes', sh).onclick = async () => { try { await rpc('bAct', { kind: 'switch', n: p.idx }); bs.pick = null; bs.menu = 'main'; closeSheet(); } catch (e) { toast(e.message); } }; });
  });
  if (v.mustReplace) $$('.bcard').forEach(b => b.onclick = async () => { try { await rpc('bAct', { kind: 'switch', n: +b.dataset.idx }); } catch (e) { toast(e.message); } });
}

/* ---------------- random pokémon picker ---------------- */
const rs = { count: null, chosen: [], d20: 10 };

async function randomPicker() {
  const v = await rpc('encState');
  if (v) return encList(v);
  rs.count = null; rs.chosen = [];
  encCount();
}

const numChips = (n, sel, attr) => Array.from({ length: n }, (_, i) => `<button class="numchip ${sel === i + 1 ? 'on' : ''}" ${attr}="${i + 1}">${i + 1}</button>`).join('');

function encCount() {
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="dex-head"><h1>Random Pokémon</h1><p>Step 1 of 3 · Roll a d6 to see how many Pokémon you may nominate.</p></div>
    <div class="lobby">
      <div class="lobcard">
        <b>Your d6 roll</b>
        <p>Roll your physical die and tap the number, or let the app roll for you.</p>
        <div class="numrow">${numChips(6, rs.count, 'data-c')}</div>
        <button class="btn" id="roll6">Roll d6 for me</button>
        <button class="btn primary" id="next" style="margin-top:10px" ${rs.count ? '' : 'disabled'}>${rs.count ? `Nominate ${rs.count} Pokémon` : 'Pick a number'}</button>
      </div>
    </div>`;
  $('#back').onclick = () => (location.hash = '#/');
  $$('[data-c]').forEach(b => b.onclick = () => { rs.count = +b.dataset.c; rs.chosen = rs.chosen.slice(0, rs.count); encCount(); });
  $('#roll6').onclick = async () => { rs.count = await rpc('roll', { sides: 6 }); rs.chosen = rs.chosen.slice(0, rs.count); toast(`Rolled a ${rs.count}`); encCount(); };
  $('#next').onclick = () => encNominate();
}

async function encNominate() {
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="dex-head"><h1>Nominate ${rs.count}</h1><p>Step 2 of 3 · Base forms only. Evolutions can't be nominated.</p></div>
    <div class="lobby" style="padding-bottom:110px">
      <div id="picked" class="nomgrid"></div>
      <input id="q" class="textin" placeholder="Search a Pokémon (e.g. Charmander)" autocomplete="off">
      <div id="res" class="plist" style="padding:12px 0 0"></div>
    </div>
    <div class="fabbar"><button class="btn primary" id="gen">Generate list</button></div>`;
  $('#back').onclick = () => encCount();
  const drawPicked = () => {
    $('#picked').innerHTML = Array.from({ length: rs.count }, (_, i) => rs.chosen[i]
      ? `<button class="pk" data-rm="${i}" style="${tstyle(rs.chosen[i].t[0])}">${img(S.still(rs.chosen[i].id), '', rs.chosen[i].n)}<b>${esc(rs.chosen[i].n)}</b><small>tap to remove</small></button>`
      : `<div class="pk empty"><b>${i + 1}</b><small>empty</small></div>`).join('');
    $$('[data-rm]').forEach(b => b.onclick = () => { rs.chosen.splice(+b.dataset.rm, 1); drawPicked(); drawRes(); });
    const g = $('#gen'); g.disabled = rs.chosen.length !== rs.count; g.textContent = rs.chosen.length === rs.count ? 'Generate list' : `${rs.chosen.length} of ${rs.count} chosen`;
  };
  let results = [];
  const drawRes = () => {
    $('#res').innerHTML = results.map(p => {
      const taken = rs.chosen.some(c => c.id === p.id);
      return `<button class="bcard ${!p.ok || taken ? 'down' : ''}" data-id="${p.id}" style="${tstyle(p.t[0])}" ${!p.ok ? 'data-bad="1"' : ''}>
        ${img(S.still(p.id), '', p.n)}<span class="info"><b>${esc(p.n)}</b><span class="chips">${p.t.map(tchip).join('')}</span>${p.ok ? (taken ? '<small>Already nominated</small>' : '') : `<small>${esc(p.why)}</small>`}</span></button>`;
    }).join('') || '<p class="muted" style="text-align:center">No match.</p>';
    $$('#res .bcard').forEach(b => b.onclick = () => {
      const p = results.find(x => x.id === +b.dataset.id);
      if (!p.ok) return toast(p.why);
      if (rs.chosen.some(c => c.id === p.id)) return toast('Already nominated');
      if (rs.chosen.length >= rs.count) return toast(`You can only nominate ${rs.count}. Tap one above to remove it.`);
      rs.chosen.push(p); drawPicked(); drawRes();
    });
  };
  let timer; const search = async () => { results = await rpc('encBases', { q: $('#q').value }); drawRes(); };
  $('#q').oninput = () => { clearTimeout(timer); timer = setTimeout(search, 220); };
  $('#gen').onclick = async () => {
    try { const v = await rpc('encStart', { count: rs.count, ids: rs.chosen.map(c => c.id) }); rs.chosen = []; rs.count = null; encList(v); }
    catch (e) { toast(e.message); }
  };
  drawPicked(); search();
}

function encCard(e, v) {
  const behind = v.pos && e.num < v.pos, cur = v.pos === e.num;
  const done = cur && v.captured;
  return `<button class="ecard ${behind ? 'behind' : ''} ${cur ? 'cur' : ''}" data-n="${e.num}" style="${tstyle(e.t[0])}">
    <span class="num">${e.num}</span>
    ${img(S.still(e.id), '', e.n)}
    <b>${esc(e.n)}</b><span class="lvl">Lv ${e.lv}</span>
    ${e.legendary ? '<span class="lg">Legendary</span>' : ''}${done ? '<span class="lg">Captured</span>' : ''}
  </button>`;
}

function encList(v) {
  const left = 20 - v.pos;
  let panel = '';
  const roller = label => `
    <div class="numrow small">${numChips(20, rs.d20, 'data-d')}</div>
    <div class="btn-row"><button class="btn" id="rollme">Roll d20 for me</button><button class="btn primary" id="useroll">Use roll ${rs.d20}</button></div>`;
  if (v.phase === 'start') {
    panel = `<b>Roll your d20</b><p>The number you roll is the Pokémon you may try to capture. Roll your die and tap the number.</p>${roller()}`;
  } else if (v.phase === 'chosen') {
    panel = `<b>You're on #${v.pos}: ${esc(v.currentName)} (Lv ${v.currentLv})</b>
      <p>Fight it and try to capture it, or roll again from #${v.pos}. A roll over ${left} loses your chance.</p>
      <div class="btn-row"><button class="btn primary" id="fight">Fight &amp; capture</button><button class="btn" id="again">Roll again</button></div>
      <div id="rerollbox" hidden>${left > 0 ? roller() : '<p class="err">You\'re on #20 — any roll loses your chance.</p><button class="btn" id="rollme">Roll anyway</button>'}</div>`;
  } else if (v.phase === 'lost') {
    panel = `<b>Chance lost</b><p>You rolled ${v.last} from #${v.pos}, which is past 20. No capture this time.</p><div class="btn-row"><button class="btn primary" id="finish">Finish</button></div>`;
  } else {
    panel = v.won
      ? (v.captured ? `<b>${esc(v.currentName)} captured!</b><p>It's been added to your Pokémon.</p><div class="btn-row"><button class="btn primary" id="finish">Finish</button></div>`
        : `<b>You won!</b><p>Capture ${esc(v.currentName)} (Lv ${v.currentLv})?</p><div class="btn-row"><button class="btn" id="finish">Let it go</button><button class="btn primary" id="capture">Capture</button></div>`)
      : `<b>You lost the battle</b><p>${esc(v.currentName)} got away. The chance is gone.</p><div class="btn-row"><button class="btn primary" id="finish">Finish</button></div>`;
  }
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="dex-head"><h1>Random Pokémon</h1><p>Step 3 of 3 · ${v.pos ? 'Greyed Pokémon are behind you.' : 'Your 20 wild Pokémon.'}</p></div>
    <div class="lobby"><div class="lobcard enc-panel">${panel}</div></div>
    <div class="egrid">${v.entries.map(e => encCard(e, v)).join('')}</div>`;
  $('#back').onclick = () => (location.hash = '#/');
  $$('[data-d]').forEach(b => b.onclick = () => { rs.d20 = +b.dataset.d; const box = $('#rerollbox'); const open = box && !box.hidden; encList(v); if (open) { $('#rerollbox').hidden = false; } });
  const doRoll = async value => {
    try { const r = await rpc('encRoll', value ? { value } : {}); toast(`Rolled a ${r.rolled}`); encList(r); }
    catch (e) { toast(e.message); }
  };
  $('#rollme')?.addEventListener('click', () => doRoll());
  $('#useroll')?.addEventListener('click', () => doRoll(rs.d20));
  $('#again')?.addEventListener('click', () => { $('#rerollbox').hidden = !$('#rerollbox').hidden; });
  $('#fight')?.addEventListener('click', () => openEnc(v, v.entries[v.pos - 1]));
  $('#capture')?.addEventListener('click', async () => { try { const r = await rpc('encCapture'); toast(`${r.name} captured${r.toTeam ? ' and added to your team' : ' and sent to your base'}`); encList(await rpc('encState')); } catch (e) { toast(e.message); } });
  $('#finish')?.addEventListener('click', async () => { await rpc('encEnd'); location.hash = '#/'; });
  $$('.ecard').forEach(c => c.onclick = () => openEnc(v, v.entries[+c.dataset.n - 1]));
}

function openEnc(v, e) {
  const canFight = v.phase === 'chosen' && v.pos === e.num;
  openSheet(`
    <div style="text-align:center">${img(S.still(e.id), '', e.n).replace('<img', '<img style="width:120px;height:120px;object-fit:contain;display:block;margin:0 auto"')}</div>
    <h2 style="text-align:center">#${e.num} · ${esc(e.n)} <small class="muted">Lv ${e.lv}</small></h2>
    <div class="chips-wrap" style="justify-content:center">${e.t.map(tchip).join('')}</div>
    ${canFight ? `<div class="lbl" style="margin-top:14px">Who picks the wild Pokémon's moves?</div>
      <div class="chips-wrap"><button class="chip pick on" data-auto="0">I'll choose</button><button class="chip pick" data-auto="1">App rolls a d6 (auto)</button></div>` : `<p class="muted" style="text-align:center;margin-top:10px">${v.phase === 'start' ? 'Roll the d20 to choose a Pokémon to fight.' : e.num < v.pos ? 'This one is behind you.' : v.phase === 'chosen' ? `You're on #${v.pos}. Only that Pokémon can be fought.` : ''}</p>`}
    <div class="btn-row"><button class="btn" id="view">View</button><button class="btn primary" id="battle" ${canFight ? '' : 'disabled'}>Battle</button></div>`,
  sh => {
    let auto = false;
    $$('[data-auto]', sh).forEach(b => b.onclick = () => { auto = b.dataset.auto === '1'; $$('[data-auto]', sh).forEach(x => x.classList.toggle('on', x === b)); });
    $('#view', sh).onclick = () => { closeSheet(); location.hash = '#/pokemon/' + e.id; };
    $('#battle', sh).onclick = async () => {
      try { await rpc('encFight', { auto, name: lsGet('pname', '') }); bs.returnTo = '#/random'; bs.enc = true; bs.cap = null; closeSheet(); location.hash = '#/battle'; }
      catch (err) { toast(err.message); }
    };
  });
}

route();
