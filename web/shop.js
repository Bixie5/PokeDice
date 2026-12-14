'use strict';
/* Shop, bag, wallet and trainer-fight money. Draws screens only; every rule lives in Api.kt. */

const yen = n => (n < 0 ? '−' : '') + '₽' + Math.abs(Number(n)).toLocaleString('en-US');
const shopState = { tab: 'shop', cat: '', q: '' };
const USABLE = ['ball', 'heal', 'status', 'battle', 'vitamin', 'berry', 'held', 'other'];

async function shopScreen() {
  let w = await rpc('wallet');
  const head = () => `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="wallet ${w.money < 0 ? 'neg' : ''}">
      <span>Balance</span><b id="bal">${yen(w.money)}</b>
      <small>${w.wins} battle win${w.wins === 1 ? '' : 's'} · ${w.stage3} Stage-3 Pokémon</small>
    </div>
    <div class="tabs shoptabs" id="stabs">
      <button data-t="shop">Poke'Mart</button><button data-t="bag">Bag${w.bag.length ? ` (${w.bag.length})` : ''}</button>
    </div><div id="sbody"></div>`;

  async function draw() {
    app.innerHTML = head();
    $('#back').onclick = () => (history.length > 1 ? history.back() : (location.hash = '#/'));
    $$('#stabs button').forEach(b => { b.classList.toggle('on', b.dataset.t === shopState.tab); b.onclick = () => { shopState.tab = b.dataset.t; draw(); }; });
    if (shopState.tab === 'shop') await shopTab();
    else bagTab();
  }
  const refresh = async () => { w = await rpc('wallet'); await draw(); };
  const act = async (method, args, msg) => { try { await rpc(method, args); toast(msg); await refresh(); return true; } catch (e) { toast(e.message); return false; } };

  async function shopTab() {
    const r = await rpc('shop', { cat: shopState.cat, q: shopState.q });
    $('#sbody').innerHTML = `
      ${r.megaLock ? `<p class="note lockline">🔒 Mega Stones &amp; orbs — ${esc(r.megaLock)}</p>` : ''}
      <div class="shopbar">
        <select id="scat"><option value="">All categories</option>${r.cats.map(c => `<option ${c === shopState.cat ? 'selected' : ''}>${esc(c)}</option>`).join('')}</select>
        <input id="sq" type="search" placeholder="Search items" value="${esc(shopState.q)}" autocomplete="off">
      </div>
      <div class="items">${r.items.map(i => `
        <button class="item ${i.canBuy ? '' : 'off'}" data-id="${i.id}">
          <span class="in"><b>${esc(i.n)}</b><small>${esc(i.c)}${i.owned ? ` · you have ${i.owned}` : ''}${i.why && !i.canBuy ? ` · ${esc(i.why)}` : ''}</small></span>
          <span class="ip">${i.locked ? '🔒' : yen(i.p)}</span>
        </button>`).join('') || '<p class="muted" style="text-align:center">Nothing matches.</p>'}</div>
      ${r.items.length >= 250 ? '<p class="note" style="text-align:center">Showing the first 250 — narrow it with a category or search.</p>' : ''}`;
    $('#scat').onchange = e => { shopState.cat = e.target.value; shopTab(); };
    let tm; $('#sq').oninput = e => { clearTimeout(tm); tm = setTimeout(() => { shopState.q = e.target.value; shopTab().then(() => { const q = $('#sq'); q.focus(); q.setSelectionRange(q.value.length, q.value.length); }); }, 250); };
    $$('.item').forEach(b => b.onclick = () => buySheet(r.items.find(i => i.id === b.dataset.id)));
  }

  function buySheet(i) {
    let qty = 1;
    const unique = ['tm', 'mega', 'key', 'z', 'tera'].includes(i.k) && !/tera-shard/.test(i.id);
    openSheet(`
      <h2>${esc(i.n)}</h2>
      <p class="muted">${esc(i.c)} · ${yen(i.p)} each${i.sellable ? ` · sells for ${yen(i.sell)}` : ' · can’t be sold'}${i.owned ? ` · you have ${i.owned}` : ''}</p>
      ${unique ? '' : '<div class="stepper"><button id="qm">−</button><input id="qv" type="number" inputmode="numeric" min="1" max="99" value="1"><button id="qp">+</button></div>'}
      <p id="tot" class="total"></p>
      ${i.why ? `<p class="note">${esc(i.why)}</p>` : ''}
      <div class="btn-row"><button class="btn" id="cancel">Cancel</button><button class="btn primary" id="buy" ${i.canBuy ? '' : 'disabled'}>Buy</button></div>`,
    sh => {
      const upd = () => { qty = Math.max(1, Math.min(99, qty)); const q = $('#qv', sh); if (q) q.value = qty; $('#tot', sh).textContent = `Total ${yen(i.p * qty)} · balance after ${yen(w.money - i.p * qty)}`; $('#buy', sh).disabled = !i.canBuy || i.p * qty > w.money; };
      $('#qm', sh)?.addEventListener('click', () => { qty--; upd(); }); $('#qp', sh)?.addEventListener('click', () => { qty++; upd(); });
      $('#qv', sh)?.addEventListener('input', e => { qty = +e.target.value || 1; upd(); });
      $('#cancel', sh).onclick = () => closeSheet();
      $('#buy', sh).onclick = async () => { if (await act('buy', { id: i.id, qty }, `Bought ${i.n}`)) closeSheet(); };
      upd();
    });
  }

  function bagTab() {
    $('#sbody').innerHTML = `
      ${w.bag.length ? `<div class="items">${w.bag.map(i => `
        <button class="item" data-id="${i.id}"><span class="in"><b>${esc(i.n)}</b><small>${esc(i.c)}</small></span><span class="ip">×${i.qty}</span></button>`).join('')}</div>`
        : '<p class="muted" style="text-align:center;padding:26px 0">Your bag is empty. Buy things in the Poke&#39;Mart.</p>'}
      <div class="settings">
        <label class="check"><input type="checkbox" id="tmneed" ${w.tmNeedsItem ? 'checked' : ''}> A TM move also needs its TM item in the bag (plus Lv 40)</label>
        <button class="btn" id="adjust">Adjust money by hand</button>
      </div>`;
    $$('.item').forEach(b => b.onclick = () => bagSheet(w.bag.find(i => i.id === b.dataset.id)));
    $('#tmneed').onchange = e => act('setting', { tmNeedsItem: e.target.checked }, e.target.checked ? 'TMs need the item' : 'TM items not required');
    $('#adjust').onclick = adjustSheet;
  }

  function bagSheet(i) {
    let qty = 1;
    openSheet(`
      <h2>${esc(i.n)} ×${i.qty}</h2>
      <p class="muted">${esc(i.c)}${i.sellable ? ` · sells for ${yen(i.sell)} each` : ' · can’t be sold'}</p>
      <div class="stepper"><button id="qm">−</button><input id="qv" type="number" inputmode="numeric" min="1" max="${i.qty}" value="1"><button id="qp">+</button></div>
      <div class="btn-row"><button class="btn" id="use" ${USABLE.includes(i.k) ? '' : 'disabled'}>Use</button><button class="btn primary" id="sell" ${i.sellable ? '' : 'disabled'}>Sell</button></div>
      ${USABLE.includes(i.k) ? '<p class="note">Use removes it from the bag — apply its effect at the table.</p>' : '<p class="note">This is used automatically (evolution, TM or form change).</p>'}`,
    sh => {
      const upd = () => { qty = Math.max(1, Math.min(i.qty, qty)); $('#qv', sh).value = qty; };
      $('#qm', sh).onclick = () => { qty--; upd(); }; $('#qp', sh).onclick = () => { qty++; upd(); };
      $('#qv', sh).oninput = e => { qty = +e.target.value || 1; upd(); };
      $('#use', sh).onclick = async () => { if (await act('useItem', { id: i.id, qty }, `Used ${i.n}`)) closeSheet(); };
      $('#sell', sh).onclick = async () => { if (await act('sell', { id: i.id, qty }, `Sold for ${yen(i.sell * qty)}`)) closeSheet(); };
    });
  }

  function adjustSheet() {
    openSheet(`
      <h2>Adjust money</h2>
      <p class="muted">For table rulings and corrections. Use a minus sign to take money away.</p>
      <div class="stepper"><input id="amt" type="number" inputmode="numeric" placeholder="e.g. 500 or -500" style="width:100%;font-size:20px"></div>
      <div class="btn-row"><button class="btn" id="cancel">Cancel</button><button class="btn primary" id="ok">Apply</button></div>`,
    sh => {
      $('#cancel', sh).onclick = () => closeSheet();
      $('#ok', sh).onclick = async () => { const v = Math.trunc(Number($('#amt', sh).value)); if (!v) { toast('Enter an amount'); return; } if (await act('moneyAdjust', { amount: v }, `${v > 0 ? 'Added' : 'Removed'} ${yen(Math.abs(v))}`)) closeSheet(); };
    });
  }

  await draw();
}

/** Quest: trainer (NPC) fight results — separate from the shop. */
async function questScreen() {
  let w = await rpc('wallet');
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="wallet ${w.money < 0 ? 'neg' : ''}"><span>Quest</span><b>${yen(w.money)}</b><small>${w.wins} battle win${w.wins === 1 ? '' : 's'}</small></div>
    <div id="sbody"></div>`;
  $('#back').onclick = () => (history.length > 1 ? history.back() : (location.hash = '#/'));
  const refresh = async () => { await questScreen(); };
  {
    $('#sbody').innerHTML = `
      <div class="lobcard">
        <b>Trainer fight result</b>
        <p class="muted">Reward = trainer base × your highest Pokémon level × team-size bonus. A repeat win over the same trainer name pays 20%. A loss costs 20 × level × the same bonus.</p>
        <div class="lbl">Trainer type</div>
        <select id="ttype" class="textin">${w.trainers.map(t => `<option value="${t.base}">${esc(t.n)} (base ${t.base})</option>`).join('')}</select>
        <div class="lbl">Trainer name (to spot repeats)</div>
        <input id="tname" class="textin" maxlength="40" placeholder="e.g. Youngster Joey, Brock">
        <div class="lbl">Bonus prize (optional)</div>
        <input id="tbonus" class="textin" type="number" inputmode="numeric" placeholder="0">
        <div class="btn-row" style="margin-top:12px"><button class="btn danger" id="tloss">I lost</button><button class="btn primary" id="twin">I won</button></div>
        <p class="note">Uses your team: highest level and team size (${w.teamPercent}% bonus).</p>
      </div>`;
    const go = async win => {
      try {
        const r = await rpc('npcResult', { win, base: +$('#ttype').value, name: $('#tname').value, bonus: +$('#tbonus').value || 0 });
        toast(win ? `Won ${yen(r.amount)}${r.repeat ? ' (repeat, 20%)' : ''}` : `Lost ${yen(-r.amount)}`);
        await refresh();
      } catch (e) { toast(e.message); }
    };
    $('#twin').onclick = () => go(true); $('#tloss').onclick = () => go(false);
  }
}

/** Mega Evolution / form change sheet for one of my Pokémon. [p] is its detail, [after] reloads the screen. */
function formsSheet(p, uid, after) {
  const f = p.forms;
  openSheet(`
    <h2>Forms — ${esc(p.n)}</h2>
    ${f.current ? `<p class="muted">Currently <b>${esc(f.current)}</b>. Mega Evolution and Primal Reversion wear off when an app battle ends.</p>
      <div class="btn-row"><button class="btn primary" id="revert">Change back</button></div>`
    : f.options.length ? f.options.map(o => `
      <button class="evo-opt ${o.ok ? '' : 'off'}" data-to="${o.id}" style="${tstyle(o.t[0])}">${img(S.still(o.id), '', o.n)}<span><b>${esc(o.n)}</b>
        <small>${o.ok ? (o.items.length ? 'Uses ' + esc(o.items.join(' + ')) + ' (kept)' : 'Ready') : esc(o.why)}</small></span></button>`).join('')
    : '<p class="muted">This Pokémon has no other forms it can change into.</p>'}
    <div class="btn-row"><button class="btn" id="cancel">Close</button></div>`,
  sh => {
    $('#cancel', sh).onclick = () => closeSheet();
    $('#revert', sh)?.addEventListener('click', async () => { try { await rpc('formChange', { uid, to: 0 }); closeSheet(); toast('Changed back'); after(); } catch (e) { toast(e.message); } });
    $$('[data-to]', sh).forEach(b => b.onclick = async () => {
      const o = f.options.find(x => x.id === +b.dataset.to);
      if (!o.ok) { toast(o.why); return; }
      try { await rpc('formChange', { uid, to: o.id }); closeSheet(); toast(`${p.n} became ${o.n}!`); after(); } catch (e) { toast(e.message); }
    });
  });
}
