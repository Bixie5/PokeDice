#!/usr/bin/env python3
"""
Builds assets/forms.json: every alternate form (mega, primal, gigantamax, regional, other) as its own Pokedex
entry, plus the purely cosmetic forms (Pikachu caps, Vivillon patterns, Unown letters...) that only show on the
About page.

Usage:  build_forms.py <csv_dir> <sprite_file_list> <out_dir>
  <csv_dir>           PokeAPI data/v2/csv
  <sprite_file_list>  `git ls-tree -r --name-only HEAD sprites/pokemon` of github.com/PokeAPI/sprites
                      (tells us which artwork files exist for each form)
Entries keep the PokeAPI pokemon id (10001+) as their id, so sprites and learnsets line up.
"""
import csv, json, os, re, sys
from collections import defaultdict

csv.field_size_limit(10_000_000)
SRC, SPRITES, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
EN = "9"
ENGINE_TYPES = {"normal", "fighting", "flying", "poison", "ground", "rock", "bug", "ghost", "steel",
                "fire", "water", "grass", "electric", "psychic", "ice", "dragon", "dark", "fairy"}
METHOD_CODE = {"1": 0, "2": 1, "3": 2, "4": 3}
REGIONS = {"alola": "Alolan", "galar": "Galarian", "hisui": "Hisuian", "paldea": "Paldean"}


def rows(name):
    with open(os.path.join(SRC, name + ".csv"), encoding="utf-8", newline="") as f:
        yield from csv.DictReader(f)


type_name = {r["id"]: r["identifier"] for r in rows("types")}
def engine_type(tid):
    n = type_name.get(tid, "normal")
    return n if n in ENGINE_TYPES else "normal"

files = set(l.strip() for l in open(SPRITES))
def has(folder, stem): return f"sprites/pokemon/{folder}{stem}.png" in files
def flags(stem):
    d = {}
    if has("other/home/", stem): d["ha"] = 1
    if has("other/official-artwork/", stem): d["oa"] = 1
    if has("", stem): d["sa"] = 1
    return d

pokemon = {r["id"]: r for r in rows("pokemon")}
species = {r["id"]: r for r in rows("pokemon_species")}
vg_gen = {r["id"]: int(r["generation_id"]) for r in rows("version_groups")}
forms = list(rows("pokemon_forms"))
form_names = {r["pokemon_form_id"]: r for r in rows("pokemon_form_names") if r["local_language_id"] == EN}

types_of, stats_of, abil_of = defaultdict(list), defaultdict(dict), defaultdict(list)
for r in rows("pokemon_types"): types_of[r["pokemon_id"]].append((int(r["slot"]), engine_type(r["type_id"])))
for r in rows("pokemon_stats"): stats_of[r["pokemon_id"]][int(r["stat_id"])] = int(r["base_stat"])
ability_name = {r["ability_id"]: r["name"] for r in rows("ability_names") if r["local_language_id"] == EN}
for r in rows("pokemon_abilities"):
    if r["ability_id"] in ability_name:
        abil_of[r["pokemon_id"]].append((int(r["slot"]), ability_name[r["ability_id"]] + (" (hidden)" if r["is_hidden"] == "1" else "")))

alt_ids = {r["id"] for r in pokemon.values() if int(r["id"]) > 10000}
best = {}
for r in rows("pokemon_moves"):
    if r["pokemon_id"] not in alt_ids or r["pokemon_move_method_id"] not in METHOD_CODE: continue
    key = (r["pokemon_id"], r["move_id"], METHOD_CODE[r["pokemon_move_method_id"]]); vg = int(r["version_group_id"])
    if key not in best or vg > best[key][0]: best[key] = (vg, max(int(r["level"] or 0), 1) if key[2] == 0 else 0)
learn = defaultdict(list)
for (pid, mid, code), (_, lv) in best.items(): learn[pid].append((int(mid), code, lv))

def sig(pid):
    return ([t for _, t in sorted(types_of[pid])], [stats_of[pid].get(i, 0) for i in range(1, 7)], [a for _, a in sorted(abil_of[pid])])

form_row = {f["pokemon_id"]: f for f in forms if int(f["pokemon_id"]) > 10000}
real, cosmetic = [], []
for pid in sorted(alt_ids, key=int):
    p = pokemon[pid]; sp = p["species_id"]; f = form_row.get(pid)
    ident = p["identifier"]; parts = set(ident.split("-"))
    kind = "other"; region = None
    if f and f["is_mega"] == "1": kind = "mega"
    elif "primal" in parts: kind = "primal"
    elif "gmax" in parts or ident.endswith("eternamax"): kind = "gmax"
    else:
        for k in REGIONS:
            if k in parts: kind, region = "regional", k
    base_sig = sig(sp)                       # species default pokemon id == species id for 1..1025
    t, st, ab = sig(pid)
    fn = form_names.get(f["id"], {}) if f else {}
    dn = fn.get("pokemon_name") or ""
    if not dn:
        sname = next((r["name"] for r in rows("pokemon_species_names") if r["pokemon_species_id"] == sp and r["local_language_id"] == EN), ident) if False else ident
        dn = ident.replace("-", " ").title()
    entry = {"id": int(pid), "sp": int(sp), "n": ident, "dn": dn, "k": kind,
             "t": t, "st": st, "ab": ab, "h": int(p["height"]), "w": int(p["weight"])}
    if region: entry["r"] = region
    if f:
        entry["g"] = vg_gen.get(f["introduced_in_version_group_id"], 0)
        if f["is_battle_only"] == "1": entry["bo"] = 1
    entry.update(flags(pid))
    if kind == "other" and (t, st, ab) == base_sig and "totem" not in parts and not entry.get("bo"):
        entry["cn"] = fn.get("form_name") or dn          # cosmetic: shown on About only
        cosmetic.append(entry); continue
    ls = sorted(learn[pid], key=lambda x: (x[1], x[2], x[0]))
    if ls: entry["ls"] = [v for x in ls for v in x]
    else: entry["lf"] = int(sp)                         # no learnset of its own (megas...): use the base species'
    real.append(entry)

# same-id cosmetic variants (Unown letters, Vivillon patterns, Alcremie...)
by_poke = defaultdict(list)
for f in forms:
    if int(f["pokemon_id"]) <= 10000: by_poke[f["pokemon_id"]].append(f)
patterns = []
for pid, fl in by_poke.items():
    if len(fl) < 2: continue
    sp = pokemon[pid]["species_id"]
    for f in sorted(fl, key=lambda x: int(x["form_order"] or 0)):
        fid = f["form_identifier"]
        fn = form_names.get(f["id"], {})
        label = fn.get("form_name") or (fid.replace("-", " ").title() if fid else "Default")
        e = {"sp": int(sp), "fid": fid, "cn": label}
        if f["is_default"] == "1": e["df"] = 1
        e.update(flags(f"{pid}-{fid}") if fid and f["is_default"] != "1" else flags(pid))
        patterns.append(e)

out = {"forms": real, "cosmetic": cosmetic, "patterns": patterns}
with open(os.path.join(OUT, "forms.json"), "w", encoding="utf-8") as fh:
    json.dump(out, fh, ensure_ascii=False, separators=(",", ":"))
from collections import Counter
print("real forms:", len(real), dict(Counter(e["k"] for e in real)), "battle-only:", sum(1 for e in real if e.get("bo")))
print("cosmetic (own id):", len(cosmetic), " pattern variants:", len(patterns))
print("size MB:", os.path.getsize(os.path.join(OUT, "forms.json")) / 1e6)
print("without any artwork flag:", [e["n"] for e in real if not (e.get("ha") or e.get("oa") or e.get("sa"))][:10])
