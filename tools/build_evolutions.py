#!/usr/bin/env python3
"""
Builds assets/evolutions.json: the level at which each species evolves INTO the key species, as in the games.
Only plain level-up evolutions have a level (Charmander -> Charmeleon 16, Charmeleon -> Charizard 36); stone, trade,
friendship... evolutions have none and are left out.

Usage: build_evolutions.py <pokeapi_csv_dir> <out_dir>
"""
import csv, json, os, sys
csv.field_size_limit(10_000_000)
SRC, OUT = sys.argv[1], sys.argv[2]
levels = {}
with open(os.path.join(SRC, "pokemon_evolution.csv"), encoding="utf-8", newline="") as f:
    for r in csv.DictReader(f):
        if r["evolution_trigger_id"] != "1" or not r["minimum_level"]:
            continue
        sid = int(r["evolved_species_id"]); lv = int(r["minimum_level"])
        levels[sid] = min(levels.get(sid, lv), lv)
with open(os.path.join(OUT, "evolutions.json"), "w", encoding="utf-8") as f:
    json.dump({str(k): v for k, v in sorted(levels.items())}, f, separators=(",", ":"))
print(len(levels), "level evolutions;", {k: levels[k] for k in (2, 3, 5, 6, 8, 9) if k in levels})
