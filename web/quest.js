'use strict';
/* Quest: regions with Gym Leaders (or Island Trials), the Elite Four and the Champion, plus a manual result form for other trainers. */

const TRAINER_IMG = 'https://play.pokemonshowdown.com/sprites/trainers/';
const REGION_TINT = { kanto: '#f4c6c6', johto: '#f3e0a8', hoenn: '#b9e3d1', sinnoh: '#bccdf0', unova: '#d3d3da', kalos: '#e6c6ec', alola: '#fbd9a6', galar: '#c9c0f0', paldea: '#f0b9b0' };
const KIND_LABEL = { gym: 'Gym Leader', elite: 'Elite Four', champion: 'Champion' };

/** Trainer picture, with the ace Pokémon's artwork as the fallback when the trainer sprite doesn't load. */
const trainerImg = (t, cls = '') => img([TRAINER_IMG + t.img + '.png', ...S.still((t.team[t.team.length - 1] || {}).id || 25)], cls, t.name);

async function questHome() {
  const r = await rpc('questRegions');
  const w = await rpc('wallet');
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="dex-head"><h1>Quest</h1><p>Pick a region, beat every Gym Leader, then the Elite Four, then the Champion.</p></div>
    <div class="wallet ${w.money < 0 ? 'neg' : ''}" style="margin-top:0"><span>Balance</span><b>${yen(w.money)}</b><small>${w.wins} battle win${w.wins === 1 ? '' : 's'}</small></div>
    <div class="regions">${r.regions.map(g => `
      <button class="region" data-r="${g.id}" style="background:${REGION_TINT[g.id] || '#ddd'}">
        <span class="rname">${esc(g.name)}</span><small>${esc(g.games)}</small>
        <span class="rprog"><i style="width:${100 * g.done / g.total}%"></i></span>
        <span class="rstat">${g.champion ? '🏆 Champion!' : `${g.badges}/${g.gyms} badges · ${g.done}/${g.total} beaten`}</span>
      </button>`).join('')}</div>
    <div style="margin:6px 18px 26px"><button class="btn" id="other" style="width:100%">Other trainer result (manual)</button></div>`;
  $('#back').onclick = () => (location.hash = '#/');
  $$('.region').forEach(b => b.onclick = () => (location.hash = '#/quest/' + b.dataset.r));
  $('#other').onclick = () => manualTrainerSheet(w);
}

async function questRegionScreen(id) {
  const g = await rpc('questRegion', { id });
  app.innerHTML = `
    <div class="topbar"><button class="icon-btn" id="back" aria-label="Back">←</button></div>
    <div class="dex-head"><h1>${esc(g.name)}</h1><p>${esc(g.games)} · ${g.done}/${g.total} beaten</p></div>
    ${g.tiers.map(t => `
      <h3 class="tierh">${esc(t.name)}</h3>
      <div class="trainers">${t.trainers.map(x => `
        <button class="trainer ${x.locked ? 'locked' : ''} ${x.done ? 'done' : ''}" data-t="${x.id}" style="${tstyle(x.type)}">
          <span class="tpic">${trainerImg(x)}</span>
          <span class="tinfo"><b>${esc(x.name)}</b><small>${esc(x.title)}</small>
            <span class="tteam">${x.team.map(p => `<span class="tp">${img(S.still(p.id), '', p.n)}<em>${p.lv}</em></span>`).join('')}</span>
          </span>
          <span class="tstate">${x.done ? '✓' : x.locked ? '🔒' : '⚔'}</span>
        </button>`).join('')}</div>`).join('')}`;
  $('#back').onclick = () => (location.hash = '#/quest');
  const all = g.tiers.flatMap(t => t.trainers);
  $$('.trainer').forEach(b => b.onclick = () => trainerSheet(g, all.find(x => x.id === b.dataset.t)));
}

function trainerSheet(g, x) {
  openSheet(`
    <div class="tsheet-pic" style="${tstyle(x.type)}">${trainerImg(x)}</div>
    <h2 style="text-align:center;margin:8px 0 0">${esc(x.name)}</h2>
    <p class="muted" style="text-align:center;margin:2px 0 8px">${esc(x.title)} · ${KIND_LABEL[x.kind]} · #${x.step}</p>
    <div class="chips-wrap" style="justify-content:center">${tchip(x.type)}<span class="chip">🏅 ${esc(x.badge)}${x.done ? ' ✓' : ''}</span></div>
    <p style="text-align:center">${esc(x.bio)}</p>
    <div class="lbl">Lineup</div>
    <div class="tlineup">${x.team.map(p => `<span class="tl" style="${tstyle(p.t[0])}">${img(S.still(p.id), '', p.n)}<b>${esc(p.n)}</b><small>Lv ${p.lv}</small></span>`).join('')}</div>
    <p class="muted" style="text-align:center">${x.done ? `Rematch pays 20%: ${yen(x.reward)}` : `Win for ${yen(x.reward)} plus the badge`} · Their levels grow as the quest goes on.</p>
    ${x.locked ? `<p class="note" style="text-align:center">🔒 ${esc(x.why)}</p>` : `
      <div class="lbl">Who picks ${esc(x.name)}'s moves?</div>
      <div class="chips-wrap"><button class="chip pick on" data-auto="0">I'll choose</button><button class="chip pick" data-auto="1">App rolls a d6 (auto)</button></div>`}
    <div class="btn-row"><button class="btn" id="close">Close</button><button class="btn primary" id="go" ${x.locked ? 'disabled' : ''}>${x.done ? 'Rematch' : 'Challenge'}</button></div>`,
  sh => {
    let auto = false;
    $$('[data-auto]', sh).forEach(b => b.onclick = () => { auto = b.dataset.auto === '1'; $$('[data-auto]', sh).forEach(y => y.classList.toggle('on', y === b)); });
    $('#close', sh).onclick = () => closeSheet();
    $('#go', sh).onclick = async () => {
      try {
        await rpc('questFight', { region: g.id, trainer: x.id, auto, name: lsGet('pname', '') });
        bs.returnTo = '#/quest/' + g.id; bs.enc = false; bs.quest = true; closeSheet(); location.hash = '#/battle';
      } catch (e) { toast(e.message); }
    };
  });
}

/** For trainers that aren't in the regions: enter the result of a fight you played at the table. */
function manualTrainerSheet(w) {
  openSheet(`
    <h2>Other trainer result</h2>
    <p class="muted">Reward = trainer base × your highest Pokémon level × team-size bonus. A repeat win over the same trainer name pays 20%. A loss costs 20 × level × the same bonus.</p>
    <div class="lbl">Trainer type</div>
    <select id="ttype" class="textin">${w.trainers.map(t => `<option value="${t.base}">${esc(t.n)} (base ${t.base})</option>`).join('')}</select>
    <div class="lbl">Trainer name (to spot repeats)</div>
    <input id="tname" class="textin" maxlength="40" placeholder="e.g. Youngster Joey">
    <div class="lbl">Bonus prize (optional)</div>
    <input id="tbonus" class="textin" type="number" inputmode="numeric" placeholder="0">
    <div class="btn-row" style="margin-top:12px"><button class="btn danger" id="tloss">I lost</button><button class="btn primary" id="twin">I won</button></div>`,
  sh => {
    const go = async win => {
      try {
        const r = await rpc('npcResult', { win, base: +$('#ttype', sh).value, name: $('#tname', sh).value, bonus: +$('#tbonus', sh).value || 0 });
        toast(win ? `Won ${yen(r.amount)}${r.repeat ? ' (repeat, 20%)' : ''}` : `Lost ${yen(-r.amount)}`);
        closeSheet(); questHome();
      } catch (e) { toast(e.message); }
    };
    $('#twin', sh).onclick = () => go(true); $('#tloss', sh).onclick = () => go(false);
  });
}
