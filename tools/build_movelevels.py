#!/usr/bin/env python3
"""
Builds assets/movelevels.json: each Pokemon's level-up move table (the moves it learns by levelling).

Rules (from the game design):
  * 20 level-up moves per Pokemon: 4 known at level 1, then one new move at levels 5, 10, ... 60 and 70, 80, 90, 100.
  * The table keeps the Pokemon's ORIGINAL level-up moveset from the games. Gaps are filled with other moves it can
    learn (TM / tutor / egg / other-stage moves) that fit the level.
  * Stronger moves need higher levels: a move of strength S can't be placed before the level where cap(level) >= S.
  * A Pokemon that evolves by level (Charmeleon, evolves at 36) gets its strongest moves in the last levels before
    the evolution (30 and 35) instead of waiting for the next form.
  * TM moves are NOT in the table: the app lets any Pokemon learn all its TM moves from level 40 (see Loader.kt).

Usage: build_movelevels.py <assets_dir> [report_file]
Reads species.json, moves.json, forms.json, evolutions.json; writes movelevels.json
Format: {"milestones":[...], "t": {"<id>": [[moveId, level], ...]}, "same": {"<formId>": <speciesId>}, "evo": {"<id>": level it evolves into <id>}}
"""
import json, os, sys

ASSETS = sys.argv[1]
REPORT = sys.argv[2] if len(sys.argv) > 2 else None
LEARN = list(range(5, 61, 5)) + [70, 80, 90, 100]      # 16 learn milestones
MILESTONES = [1, 1, 1, 1] + LEARN
WINDOW = 8                                             # "late levels before evolving" = last 8 levels

species = json.load(open(os.path.join(ASSETS, "species.json"), encoding="utf-8"))
moves = {m["id"]: m for m in json.load(open(os.path.join(ASSETS, "moves.json"), encoding="utf-8"))}
forms = json.load(open(os.path.join(ASSETS, "forms.json"), encoding="utf-8"))
evo_level = {int(k): v for k, v in json.load(open(os.path.join(ASSETS, "evolutions.json"))).items()}
by_id = {s["id"]: s for s in species}
children = {}
for s in species:
    if s.get("ev"):
        children.setdefault(s["ev"], []).append(s["id"])


# ------------------------------------------------------------------ move strength
def junk(m):
    tx = m.get("tx", "").lower()
    return m["n"] in ("struggle", "splash", "celebrate", "hold-hands", "happy-hour", "after-you", "teleport") \
        or tx.startswith("does nothing") or (m["c"] == "x" and not (m.get("sc") or m.get("al") or m.get("hl")) and len(tx) < 25)


def kind(m):
    return "dmg" if m["c"] in ("p", "s") else "status"


def strength(m):
    """How strong a move is: damage by power and accuracy, status moves by effect."""
    tx = m.get("tx", "").lower()
    acc = (m.get("ac") or 100) / 100.0
    if kind(m) == "dmg":
        pw = m.get("pw")
        if "one-hit ko" in tx:
            return 120.0
        if pw is None:
            return 45.0
        if "2-5 times" in tx or "2–5 times" in tx or "three times" in tx:
            pw *= 3.0
        elif "twice in" in tx or "hits twice" in tx:
            pw *= 2.0
        return pw * (0.75 + 0.25 * acc)
    s = 20.0
    selfish = "user’s" in tx or "user's" in tx or "raises the user" in tx
    for _stat, d in m.get("sc", []):
        s += (12 * d if selfish else 6 * d) if d > 0 else 7 * -d
    al = m.get("al")
    s += {"sleep": 65, "paralysis": 50, "burn": 50, "freeze": 50, "poison": 40, "confusion": 30}.get(al, 25 if al else 0)
    if m.get("hl"):
        s += 40 + m["hl"] * 0.3
    return min(s * (0.8 + 0.2 * acc), 110.0)


def cap(level):
    """Strongest move allowed at a level."""
    return 40 + 1.5 * level


def min_milestone(m):
    s = strength(m)
    for lv in LEARN:
        if cap(lv) >= s:
            return lv
    return LEARN[-1]


def snap_up(level):
    for lv in LEARN:
        if lv >= level:
            return lv
    return LEARN[-1]


# ------------------------------------------------------------------ per-species table
def pool_of(ls):
    """moveId -> (best method code, original level-up level or None)."""
    out = {}
    for mid, code, lv in zip(*[iter(ls)] * 3):
        if mid not in moves or junk(moves[mid]):
            continue
        cur = out.get(mid)
        if code == 0:
            out[mid] = (0, lv if cur is None or cur[0] != 0 else min(lv, cur[1]))
        elif cur is None:
            out[mid] = (code, None)
    return out


def utility(mid, meta, types, phys):
    m = moves[mid]
    code, lv = meta
    u = {0: 5.0, 3: 1.2, 2: 1.2, 1: 0.4}[code]
    if m["t"] in types:
        u += 4.0 if kind(m) == "dmg" else 1.0
    if kind(m) == "dmg":
        u += min(strength(m), 130) / 30.0 + (1.2 if m["c"] == ("p" if phys else "s") else -0.4)
        if (m.get("ac") or 100) < 80:
            u -= 0.8
    else:
        u += 0.5 + strength(m) / 40.0
    return u


def pick_base4(pool, natives):
    first = sorted((mid for mid in natives if strength(moves[mid]) <= cap(1) + 4),
                   key=lambda mid: (natives[mid], strength(moves[mid]), mid))
    base4 = []
    for mid in first:
        if kind(moves[mid]) == "status" and sum(kind(moves[x]) == "status" for x in base4) >= 2:
            continue
        base4.append(mid)
        if len(base4) == 4:
            break
    for mid in sorted((x for x in pool if x not in base4), key=lambda mid: (strength(moves[mid]), mid)):
        if len(base4) == 4:
            break
        base4.append(mid)
    return base4


def fill_window(e, pool, util, slots, used, table_slots, ends_at):
    """Fill the learn milestones in `slots` (a stage's window) with the best-fitting moves it can learn,
    weakest first, so the strongest move of the window comes last."""
    types = set(e["t"])
    n = len(slots)
    if n == 0:
        return
    def limit(idx):
        bump = 10 if ends_at is not None and idx >= n - 2 else 0           # late levels before evolving
        return cap(slots[idx]) + bump
    type_count = {}
    for mid in used:
        type_count[moves[mid]["t"]] = type_count.get(moves[mid]["t"], 0) + 1
    status_count = sum(kind(moves[mid]) == "status" for mid in used)
    picks = []
    left = [mid for mid in pool if mid not in used]
    top = limit(n - 1)
    while len(picks) < n:
        best, best_score = None, None
        for mid in left:
            m = moves[mid]
            if strength(m) > top:
                continue
            score = util[mid]
            c = type_count.get(m["t"], 0)
            score -= 1.4 * c if m["t"] not in types else 0.6 * c
            if kind(m) == "status" and status_count >= 5:
                score -= 5
            if best_score is None or score > best_score or (score == best_score and mid < best):
                best, best_score = mid, score
        if best is None:
            break
        left.remove(best); picks.append(best)
        type_count[moves[best]["t"]] = type_count.get(moves[best]["t"], 0) + 1
        status_count += kind(moves[best]) == "status"
    # weakest first; a move too strong for its slot is swapped for the best weaker one
    for _ in range(3 * n):
        picks.sort(key=lambda mid: (strength(moves[mid]), mid))
        bad = next((i for i, mid in enumerate(picks) if strength(moves[mid]) > limit(i)), None)
        if bad is None:
            break
        gone = picks.pop(bad)
        left.append(gone)
        repl = [mid for mid in left if mid != gone and strength(moves[mid]) <= limit(bad)]
        if repl:
            r = max(repl, key=lambda mid: (util[mid], -mid)); left.remove(r); picks.append(r)
    for lv, mid in zip(slots, picks):
        table_slots[lv] = mid; used.add(mid)


def build(e, parent_table, a, b):
    """e: species-like dict (t, st, ls).
    parent_table: the earlier form's table when this form evolves from it by level (its moves are inherited for
    the levels before `a`), else None. a = level this form is reached at (0 = base), b = level it evolves further."""
    types = set(e["t"]); phys = e["st"][1] >= e["st"][3]
    pool = pool_of(e["ls"])
    if not pool:
        return []
    util = {mid: utility(mid, meta, types, phys) for mid, meta in pool.items()}
    natives = {mid: lv for mid, (code, lv) in pool.items() if code == 0}
    table_slots = {}
    if parent_table:
        base4 = [mid for mid, lv in parent_table if lv == 1]
        for mid, lv in parent_table:
            if lv > 1 and lv < a:
                table_slots[lv] = mid
        # the evolved form keeps the earlier moves as they were; its own window starts at level `a`
        window = [lv for lv in LEARN if lv >= a and (b is None or lv < b)]
        ends_at = b
    else:
        base4 = pick_base4(pool, natives)
        window = [lv for lv in LEARN if b is None or lv < b]
        ends_at = b
    used = set(base4) | set(table_slots.values())
    fill_window(e, pool, util, window, used, table_slots, ends_at)
    if b is not None:
        # a pre-evolution also needs entries after its window (if the player doesn't evolve it)
        rest = [lv for lv in LEARN if lv >= b]
        fill_window(e, pool, util, rest, used, table_slots, None)
    return [[mid, 1] for mid in base4] + [[mid, lv] for lv, mid in sorted(table_slots.items())]


def evolves_at(sid):
    """Level this species evolves into its next form (lowest among its evolutions), if by level."""
    lvls = [evo_level[c] for c in children.get(sid, []) if c in evo_level]
    return min(lvls) if lvls else None


_done = {}
def table_for(sid):
    if sid in _done:
        return _done[sid]
    s = by_id[sid]
    par = s.get("ev")
    ptab = table_for(par) if par and sid in evo_level and par in by_id else None
    _done[sid] = build(s, ptab, evo_level.get(sid, 0), evolves_at(sid))
    return _done[sid]


tables = {}
for s in species:
    tables[str(s["id"])] = table_for(s["id"])
same = {}
for f in forms["forms"] + forms["cosmetic"]:
    if "ls" in f:
        tables[str(f["id"])] = build(f, None, 0, None)
    else:
        same[str(f["id"])] = f["sp"]

with open(os.path.join(ASSETS, "movelevels.json"), "w", encoding="utf-8") as fh:
    json.dump({"milestones": MILESTONES, "t": tables, "same": same, "evo": {str(k): v for k, v in evo_level.items()}}, fh, separators=(",", ":"))

# ------------------------------------------------------------------ report
sizes = {}
for t in tables.values():
    sizes[len(t)] = sizes.get(len(t), 0) + 1
lines = [f"tables: {len(tables)}  forms sharing a base table: {len(same)}  sizes: {sorted(sizes.items())}"]
for sid in (4, 5, 6, 25, 26, 133, 129, 1, 2, 3):
    s = by_id[sid]
    ev = evolves_at(sid)
    lines.append(f"\n#{sid} {s.get('dn') or s['n']} ({'/'.join(s['t'])})  evolves at: {ev}  came from lvl: {evo_level.get(sid)}")
    nat = {mid: lv for mid, c, lv in zip(*[iter(s['ls'])] * 3) if c == 0}
    for mid, lv in tables[str(sid)]:
        m = moves[mid]
        orig = f"orig L{nat[mid]}" if mid in nat else "added"
        lines.append(f"  L{lv:<3} {m.get('dn', m['n']):<18} {m['t']:<9} {m['c']} S={strength(m):<4.0f} {orig}")
text = "\n".join(lines)
if REPORT:
    open(REPORT, "w", encoding="utf-8").write(text)
print(text[:5500])
