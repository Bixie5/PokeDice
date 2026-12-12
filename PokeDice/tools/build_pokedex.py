#!/usr/bin/env python3
"""
Builds the Pokedex assets bundled in the APK from PokeAPI's CSV source data
(github.com/PokeAPI/pokeapi -> data/v2/csv).

Usage:  build_pokedex.py <csv_dir> <out_dir>
Writes: <out_dir>/species.json  and  <out_dir>/moves.json

Learnsets are the union over every game version: a Pokemon can learn a move if any game allowed it.
Level-up levels come from the most recent game that teaches the move by level-up.
"""
import csv, json, os, re, sys
from collections import defaultdict

csv.field_size_limit(10_000_000)
SRC, OUT = sys.argv[1], sys.argv[2]
EN = "9"                       # PokeAPI language id for English
MAX_SPECIES = 1025            # default forms only (species id == pokemon id)
ENGINE_TYPES = {"normal", "fighting", "flying", "poison", "ground", "rock", "bug", "ghost", "steel",
                "fire", "water", "grass", "electric", "psychic", "ice", "dragon", "dark", "fairy"}
ENGINE_AILMENTS = {"paralysis", "sleep", "freeze", "burn", "poison", "confusion"}
METHOD_CODE = {"1": 0, "2": 1, "3": 2, "4": 3}        # level-up, egg, tutor, machine (the rest are special cases)
STAT_TO_ENGINE = {"2": "ATK", "4": "ATK", "3": "DEF", "5": "DEF", "6": "SPD"}   # hp/accuracy/evasion ignored
TARGETS_USER = {"7", "13", "5"}                       # user, user-and-allies, user-or-ally
MARKUP = re.compile(r"\[([^\]]*)\]\{[^}]*\}")


def rows(name):
    with open(os.path.join(SRC, name + ".csv"), encoding="utf-8", newline="") as f:
        yield from csv.DictReader(f)


def table(name, key):
    return {r[key]: r for r in rows(name)}


def clean(text):
    text = MARKUP.sub(r"\1", text)
    return re.sub(r"\s+", " ", text.replace("\f", " ")).strip()


type_name = {r["id"]: r["identifier"] for r in rows("types")}
def engine_type(type_id):
    n = type_name.get(type_id, "normal")
    return n if n in ENGINE_TYPES else "normal"

# ------------------------------------------------------------------ species
species_rows = [r for r in rows("pokemon_species") if int(r["id"]) <= MAX_SPECIES]
default_pokemon = {r["species_id"]: r for r in rows("pokemon") if r["is_default"] == "1"}
for r in species_rows:   # learnsets/types/stats are keyed by pokemon id: it must equal the species id
    assert default_pokemon[r["id"]]["id"] == r["id"], r["id"]
default_ids = {r["id"] for r in species_rows}

names, genus = {}, {}
for r in rows("pokemon_species_names"):
    if r["local_language_id"] == EN:
        names[r["pokemon_species_id"]] = r["name"]; genus[r["pokemon_species_id"]] = r["genus"]

flavor = {}   # species -> (version_id, text): newest English entry
for r in rows("pokemon_species_flavor_text"):
    if r["language_id"] == EN and r["species_id"] in default_ids:
        v = int(r["version_id"])
        if r["species_id"] not in flavor or v > flavor[r["species_id"]][0]:
            flavor[r["species_id"]] = (v, r["flavor_text"])

types_of = defaultdict(list)
for r in rows("pokemon_types"):
    if r["pokemon_id"] in default_ids:
        types_of[r["pokemon_id"]].append((int(r["slot"]), engine_type(r["type_id"])))

stats_of = defaultdict(dict)
for r in rows("pokemon_stats"):
    if r["pokemon_id"] in default_ids:
        stats_of[r["pokemon_id"]][int(r["stat_id"])] = int(r["base_stat"])

ability_name = {r["ability_id"]: r["name"] for r in rows("ability_names") if r["local_language_id"] == EN}
abilities_of = defaultdict(list)
for r in rows("pokemon_abilities"):
    if r["pokemon_id"] in default_ids and r["ability_id"] in ability_name:
        label = ability_name[r["ability_id"]] + (" (hidden)" if r["is_hidden"] == "1" else "")
        abilities_of[r["pokemon_id"]].append((int(r["slot"]), label))

# learnsets: best[(pokemon, move, method)] = (version_group_id, level)
best = {}
for r in rows("pokemon_moves"):
    if r["pokemon_id"] not in default_ids or r["pokemon_move_method_id"] not in METHOD_CODE:
        continue
    key = (r["pokemon_id"], r["move_id"], METHOD_CODE[r["pokemon_move_method_id"]])
    vg = int(r["version_group_id"])
    if key not in best or vg > best[key][0]:
        best[key] = (vg, max(int(r["level"] or 0), 1) if key[2] == 0 else 0)
learn = defaultdict(list)
for (pid, mid, code), (_, level) in best.items():
    learn[pid].append((int(mid), code, level))

species_out = []
for r in sorted(species_rows, key=lambda r: int(r["id"])):
    sid = r["id"]; p = default_pokemon[sid]
    ls = sorted(learn[sid], key=lambda t: (t[1], t[2], t[0]))
    st = stats_of[sid]
    s = {
        "id": int(sid), "n": r["identifier"], "dn": names.get(sid, r["identifier"]),
        "g": int(r["generation_id"]),
        "t": [t for _, t in sorted(types_of[sid])],
        "gn": genus.get(sid, ""), "s": clean(flavor.get(sid, (0, ""))[1]),
        "h": int(p["height"]), "w": int(p["weight"]),
        "st": [st.get(i, 0) for i in range(1, 7)],
        "ab": [a for _, a in sorted(abilities_of[sid])],
        "ls": [x for t in ls for x in t],
    }
    if r["is_legendary"] == "1": s["lg"] = 1
    if r["is_mythical"] == "1": s["my"] = 1
    if r["is_baby"] == "1": s["bb"] = 1
    if r["evolves_from_species_id"]: s["ev"] = int(r["evolves_from_species_id"])
    species_out.append(s)

# ------------------------------------------------------------------ moves
move_name = {r["move_id"]: r["name"] for r in rows("move_names") if r["local_language_id"] == EN}
effect_text = {r["move_effect_id"]: r["short_effect"] for r in rows("move_effect_prose") if r["local_language_id"] == EN}
ailment_name = {r["id"]: r["identifier"] for r in rows("move_meta_ailments")}
meta = table("move_meta", "move_id")
stat_changes = defaultdict(list)
for r in rows("move_meta_stat_changes"):
    stat_changes[r["move_id"]].append((r["stat_id"], int(r["change"])))
CLASS = {"1": "x", "2": "p", "3": "s"}      # status, physical, special

moves_out = []
for r in rows("moves"):
    if int(r["id"]) > 10000:                 # shadow moves
        continue
    mid = r["id"]
    m = {"id": int(mid), "n": r["identifier"], "dn": move_name.get(mid, r["identifier"]),
         "t": engine_type(r["type_id"]), "c": CLASS[r["damage_class_id"]]}
    if r["power"]: m["pw"] = int(r["power"])
    if r["accuracy"]: m["ac"] = int(r["accuracy"])
    if r["pp"]: m["pp"] = int(r["pp"])
    if r["priority"] != "0": m["pr"] = int(r["priority"])
    txt = effect_text.get(r["effect_id"], "").replace("$effect_chance", r["effect_chance"] or "")
    if txt: m["tx"] = clean(txt)
    mt = meta.get(mid)
    if mt:
        ail = ailment_name.get(mt["meta_ailment_id"])
        if ail in ENGINE_AILMENTS:
            m["al"] = ail
            if int(mt["ailment_chance"] or 0) > 0: m["alc"] = int(mt["ailment_chance"])
        if int(mt["healing"] or 0) > 0: m["hl"] = int(mt["healing"])
        if int(mt["stat_chance"] or 0) > 0: m["scc"] = int(mt["stat_chance"])
    merged = {}                               # attack+sp.atk both changing counts once: keep the larger change
    for stat_id, delta in stat_changes.get(mid, []):
        eng = STAT_TO_ENGINE.get(stat_id)
        if eng and (eng not in merged or abs(delta) > abs(merged[eng])):
            merged[eng] = delta
    if merged: m["sc"] = [[k, v] for k, v in merged.items()]
    if r["target_id"] in TARGETS_USER: m["tu"] = 1
    moves_out.append(m)

os.makedirs(OUT, exist_ok=True)
for name, data in (("species.json", species_out), ("moves.json", moves_out)):
    with open(os.path.join(OUT, name), "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
    print(f"{name}: {len(data)} entries, {os.path.getsize(os.path.join(OUT, name)) / 1e6:.2f} MB")
print("learnset entries:", sum(len(s["ls"]) // 3 for s in species_out))
