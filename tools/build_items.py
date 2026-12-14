#!/usr/bin/env python3
"""
Builds the shop data from docs/economy.md (the game's economy document) and PokeAPI evolution data.

Usage: build_items.py <assets_dir> <economy_md> <pokeapi_csv_dir>
Writes:
  assets/items.json     {"items":[{"id","n","c","p","s","k"}...], "mega":[{"item","sp","form","kind"}], "tmMoves":{moveId: itemId}}
      c = category, p = price, s = 1 if it can be sold back (50%), k = kind (ball/heal/stone/evo/mega/z/tm/key/berry/...)
  assets/evoreq.json    [{"to": pokemonId, "from": pokemonId|null (null = any form of the earlier species), "lv", "item": shopItemId|null,
                          "trade": bool, "cond": "text the player has to confirm"|null}]

Additions that are NOT in the economy doc (flagged in the app notes): Soul Stone (15,000), Mega Ring (100,000).
"""
import csv, json, os, re, sys

ASSETS, MD, CSV = sys.argv[1], sys.argv[2], sys.argv[3]
csv.field_size_limit(10_000_000)

PRICE = re.compile(r"₽\s*([\d,]+)")


def slug(name):
    return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")


def norm(name):
    return re.sub(r"[^a-z0-9]", "", name.lower())


items = {}          # id -> dict
mega_rows = []      # (stone name, species name, price)


def add(name, cat, price, kind, sell=True):
    iid = slug(name)
    if iid in items:
        return
    items[iid] = {"id": iid, "n": name, "c": cat, "p": price, "s": 1 if sell else 0, "k": kind}


KIND_BY_SECTION = [
    ("Poké Balls", "ball"), ("Healing", "heal"), ("Status recovery", "heal"), ("Evolution stones", "stone"),
    ("Evolution items", "evo"), ("Battle items", "battle"), ("Vitamins", "vitamin"), ("Held items", "held"),
    ("Hisui", "evo"), ("Galar regional evolution", "evo"), ("Other regional", "key"), ("Dynamax", "key"),
    ("Gigantamax", "key"), ("Terastal", "tera"),
]

lines = open(MD, encoding="utf-8").read().splitlines()
SHOP = re.compile(r"^(5\.\d|7\.\d|8\.\d|9\.|10\.|11\.)")
section = ""        # the "5.1 Poké Balls" style heading
sub = ""            # ### sub-heading (mega price tiers)
sub_price = None
for line in lines:
    if line.startswith("#"):
        title = line.lstrip("#").strip()
        m0 = PRICE.search(title)
        if line.startswith("### "):
            sub = title; sub_price = int(m0.group(1).replace(",", "")) if m0 else None
        else:
            section = re.sub(r"^#+\s*", "", line).strip()
            sub = ""; sub_price = int(m0.group(1).replace(",", "")) if m0 else None
        continue
    if not line.startswith("|") or set(line.replace("|", "").strip()) <= set("-: "):
        continue
    cells = [c.strip() for c in line.strip().strip("|").split("|")]
    if len(cells) < 2:
        continue
    first, second = cells[0], cells[1]
    clean = lambda t: t.replace("**", "")
    if first in ("Item", "Mega Stone", "Z-Crystal", "Pokémon", "Move"):
        continue
    kind = next((k for key, k in KIND_BY_SECTION if key.lower() in section.lower()), "other")
    if section.startswith("6.") or "Mega Evolution" in section:
        if "Mega Stone" in sub:
            mega_rows.append((first, second, sub_price))
        continue
    if not SHOP.match(section):
        continue
    m = PRICE.search(clean(second))
    if section.startswith("7.2") or section.startswith("7.3"):
        if sub_price:
            add(first, "Z-Crystals", sub_price, "z", False)
        continue
    if not m:
        continue
    price = int(m.group(1).replace(",", ""))
    name = first
    if "Tera Shard (any type)" in name or re.match(r"\d+ ", name) or "bundle" in name.lower() or section.startswith("8.3"):
        continue                                   # shards are expanded per type below; bundles are convenience listings
    cat = re.sub(r"^[\d.]+\s*", "", section)
    add(name, cat, price, kind, sell=kind not in ("key", "tera") and not section.startswith("7.1"))

# ---- special mega access, Z rings (table of "Pokémon | requirement")
txt = "\n".join(lines)
add("Dragon Ascent TM", "Mega access", 750_000, "key", False)
add("Red Orb", "Mega access", 500_000, "key", False)
add("Blue Orb", "Mega access", 500_000, "key", False)
# ---- items added on top of the economy doc (flagged)
add("Soul Stone", "Evolution stones", 15_000, "stone")          # Cubone -> Alolan Marowak (stone tier price)
add("Mega Ring", "Key items", 100_000, "key", False)
add("Tera Orb", "Terastal phenomenon — Paldea", 100_000, "key", False)             # the key item Mega Evolution needs (same tier as the Z-Ring)

# ---- Tera shards per type
TYPES = ["Normal", "Fire", "Water", "Electric", "Grass", "Ice", "Fighting", "Poison", "Ground", "Flying", "Psychic",
         "Bug", "Rock", "Ghost", "Dragon", "Dark", "Steel", "Fairy"]
for t in TYPES:
    add(f"{t} Tera Shard", "Tera shards", 5_000, "tera", False)
add("Stellar Tera Shard", "Tera shards", 10_000, "tera", False)

# ---- berries
berry_tiers = [
    (["Oran", "Pecha", "Cheri", "Chesto", "Rawst", "Aspear"], 1_000),
    (["Sitrus", "Lum", "Leppa"], 2_500),
    (["Occa", "Passho", "Wacan", "Rindo", "Yache", "Chople", "Kebia", "Shuca", "Coba", "Payapa", "Tanga", "Charti",
      "Kasib", "Haban", "Colbur", "Babiri", "Chilan"], 5_000),
    (["Salac", "Petaya", "Liechi", "Ganlon", "Apicot", "Lansat", "Starf"], 10_000),
]
for names, price in berry_tiers:
    for n in names:
        add(f"{n} Berry", "Berries", price, "berry")
items.pop("lum-berry", None) if False else None

# ---- mega stones
species = json.load(open(os.path.join(ASSETS, "species.json"), encoding="utf-8"))
forms = json.load(open(os.path.join(ASSETS, "forms.json"), encoding="utf-8"))
moves = {m["id"]: m for m in json.load(open(os.path.join(ASSETS, "moves.json"), encoding="utf-8"))}
sp_by_name = {}
for s in species:
    for key in (s["n"], s.get("dn", "")):
        sp_by_name[norm(key)] = s["id"]
sp_by_name.update({"floette": 670, "meowstic": 678, "zygarde": 718})
mega_forms = {}
for f in forms["forms"]:
    if f["k"] == "mega":
        mega_forms.setdefault(f["sp"], []).append(f)

mega = []
unmatched = []
for stone, compat, price in mega_rows:
    price = price or 350_000
    if stone.startswith("Mewtwonite"):
        price = 600_000
    cat = "Mega Stones"
    add(stone, cat, price, "mega", False)
    sid = sp_by_name.get(norm(compat))
    if sid is None:
        unmatched.append((stone, compat, "species")); continue
    suffix = stone.strip().split()[-1].lower() if re.search(r" [XYZ]$", stone) else ""
    cands = mega_forms.get(sid, [])
    pick = None
    if suffix:
        pick = next((f for f in cands if f["n"].endswith("-mega-" + suffix)), None)
    else:
        pick = next((f for f in cands if f["n"].endswith("-mega")), None) or (cands[0] if len(cands) == 1 else None)
    if pick is None:
        unmatched.append((stone, compat, "form")); continue
    mega.append({"item": slug(stone), "sp": sid, "form": pick["id"]})

# ---- TM prices by actual battle value
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
machine_moves = set()
for s in species:
    for mid, code, lv in zip(*[iter(s["ls"])] * 3):
        if code == 3:
            machine_moves.add(mid)
for f in forms["forms"] + forms["cosmetic"]:
    if "ls" in f:
        for mid, code, lv in zip(*[iter(f["ls"])] * 3):
            if code == 3:
                machine_moves.add(mid)


def strength(m):
    tx = m.get("tx", "").lower()
    acc = (m.get("ac") or 100) / 100.0
    if m["c"] in ("p", "s"):
        pw = m.get("pw")
        if "one-hit ko" in tx:
            return 120.0
        if pw is None:
            return 45.0
        if "2-5 times" in tx or "three times" in tx:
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


EXAMPLES = {"protect": 75_000, "thunder-wave": 75_000, "toxic": 150_000, "earthquake": 300_000, "flamethrower": 300_000,
            "ice-beam": 300_000, "thunderbolt": 300_000, "shadow-ball": 300_000, "close-combat": 300_000,
            "swords-dance": 300_000, "nasty-plot": 300_000, "calm-mind": 300_000, "stealth-rock": 300_000,
            "spikes": 300_000, "u-turn": 300_000, "volt-switch": 300_000, "knock-off": 300_000,
            "dragon-dance": 450_000, "draco-meteor": 450_000}
RARE = {"quiver-dance", "shell-smash", "belly-drum", "tail-glow", "geomancy", "coil", "shift-gear", "spore", "recover",
        "roost", "soft-boiled", "wish", "substitute", "baton-pass", "trick-room", "tailwind", "extreme-speed",
        "fake-out", "sticky-web", "toxic-spikes", "defog", "will-o-wisp", "parting-shot", "boomburst", "fire-blast",
        "hydro-pump", "blizzard", "thunder", "focus-blast", "hyper-beam", "giga-impact", "meteor-beam", "last-respects"}
POWERFUL = {"bulk-up", "agility", "hone-claws", "iron-defense", "amnesia", "rock-polish", "autotomize", "curse",
            "leech-seed", "taunt", "encore", "reflect", "light-screen", "aurora-veil", "rain-dance", "sunny-day",
            "sandstorm", "hail", "snowscape", "psych-up", "heal-bell", "aromatherapy", "dark-pulse", "flash-cannon",
            "energy-ball", "air-slash", "psychic", "surf", "brave-bird", "outrage", "iron-head", "play-rough",
            "moonblast", "waterfall", "x-scissor", "stone-edge", "crunch", "scald", "sludge-bomb", "bug-buzz",
            "dazzling-gleam", "focus-punch", "gunk-shot", "leaf-blade", "power-whip", "wild-charge", "zen-headbutt"}


def tm_price(m):
    n = m["n"]
    if n in EXAMPLES:
        return EXAMPLES[n]
    if n in RARE:
        return 450_000
    if n in POWERFUL:
        return 300_000
    s = strength(m)
    if m["c"] == "x":
        return 300_000 if s >= 95 else 75_000 if s >= 55 else 25_000
    return 450_000 if s >= 125 else 300_000 if s >= 85 else 75_000 if s >= 55 else 25_000


tm_moves = {}
for mid in sorted(machine_moves):
    m = moves.get(mid)
    if not m:
        continue
    price = 750_000 if m["n"] == "dragon-ascent" else tm_price(m)
    name = f"TM {m.get('dn') or m['n'].replace('-', ' ').title()}"
    add(name, "Technical Machines", price, "tm")
    tm_moves[str(mid)] = slug(name)
dragon_ascent = next((m for m in moves.values() if m["n"] == "dragon-ascent"), None)
if dragon_ascent:
    tm_moves[str(dragon_ascent["id"])] = "dragon-ascent-tm"

# ---- evolution edges (items, trade, level, other conditions) from PokeAPI
item_ident = {}
for r in csv.DictReader(open(os.path.join(CSV, "items.csv"), encoding="utf-8", newline="")):
    item_ident[int(r["id"])] = r["identifier"]
by_norm = {norm(i["n"]): i["id"] for i in items.values()}
move_name = {m["id"]: m["n"] for m in moves.values()}
form_pid = {}                                   # pokemon_forms.csv id -> pokemon id (what the app calls a Pokemon id)
for r in csv.DictReader(open(os.path.join(CSV, "pokemon_forms.csv"), encoding="utf-8", newline="")):
    form_pid[int(r["id"])] = int(r["pokemon_id"])
known_pids = {s["id"] for s in species} | {f["id"] for f in forms["forms"]}
REGIONS = {"1": "Kanto", "2": "Johto", "3": "Hoenn", "4": "Sinnoh", "5": "Unova", "6": "Kalos", "7": "Alola", "8": "Galar",
           "9": "Hisui", "10": "Paldea"}
TRIGGER_TEXT = {"4": "the Pokémon is shed in a spare Poké Ball", "5": "spin in a special way", "8": "lands three critical hits in one battle",
                "9": "takes a lot of damage and walks under a stone arch", "10": "a special condition", "11": "uses its agile style move 20 times",
                "12": "uses its strong style move 20 times", "13": "special condition", "14": "takes 294 recoil damage"}
edges = []
seen = set()
for r in csv.DictReader(open(os.path.join(CSV, "pokemon_evolution.csv"), encoding="utf-8", newline="")):
    trig = r["evolution_trigger_id"]
    if trig in ("6", "7"):                                     # Kubfu towers: the scrolls do the same job
        continue
    to_pid = form_pid.get(int(r["evolved_pokemon_form_id"])) if r["evolved_pokemon_form_id"] else None
    species_id = int(r["evolved_species_id"])
    to = to_pid if to_pid in known_pids else species_id
    if r["region_id"] and to == species_id:
        continue                                                # regional duplicate of a normal evolution
    frm = form_pid.get(int(r["required_pokemon_form_id"])) if r["required_pokemon_form_id"] else None
    if frm is not None and frm not in known_pids:
        frm = None
    lv = int(r["minimum_level"]) if r["minimum_level"] else None
    ident = item_ident.get(int(r["trigger_item_id"])) if r["trigger_item_id"] else (item_ident.get(int(r["held_item_id"])) if r["held_item_id"] else None)
    item_id = by_norm.get(norm(ident)) if ident else None
    trade = False
    if trig == "2" and not ident:
        item_id = "linking-cord"; trade = True                 # trade evolutions use the Linking Cord
    cond = []
    if r["time_of_day"]: cond.append(r["time_of_day"] + "time")
    if r["minimum_happiness"]: cond.append("high friendship")
    if r["minimum_beauty"]: cond.append("high beauty")
    if r["minimum_affection"]: cond.append("high affection")
    if r["known_move_id"]: cond.append("knows " + move_name.get(int(r["known_move_id"]), "a move").replace("-", " ").title())
    if r["known_move_type_id"]: cond.append("knows a move of a certain type")
    if r["location_id"]: cond.append("at a special location")
    if r["gender_id"]: cond.append("female" if r["gender_id"] == "1" else "male")
    if r["party_species_id"]: cond.append("a certain Pokémon in the team")
    if r["party_type_id"]: cond.append("a Pokémon of a certain type in the team")
    if r["relative_physical_stats"]: cond.append("Attack/Defense condition")
    if r["needs_overworld_rain"] == "1": cond.append("raining")
    if r["turn_upside_down"] == "1": cond.append("console held upside down")
    if r["trade_species_id"]: cond.append("traded for a certain Pokémon")
    if r["region_id"]: cond.append("only in " + REGIONS.get(r["region_id"], "a certain region"))
    if trig in TRIGGER_TEXT: cond.append(TRIGGER_TEXT[trig])
    if r["minimum_move_count"] or r["minimum_damage_taken"] or r["minimum_steps"] or r["condition_expression"]: cond.append("special condition")
    if ident and item_id is None:
        cond.append("needs " + ident.replace("-", " ").title())
    edge = {"to": to, "from": frm, "lv": lv, "item": item_id, "trade": trade, "cond": ", ".join(cond) or None}
    key = (edge["to"], edge["from"], edge["lv"], edge["item"], edge["trade"])
    if key in seen:
        continue
    seen.add(key)
    edges.append(edge)

# Soul Stone: Cubone + Soul Stone at the Marowak level -> Alolan Marowak (replaces "at night in Alola")
marowak_alola = next(f["id"] for f in forms["forms"] if f["n"] == "marowak-alola")
for e in edges:
    if e["to"] == marowak_alola:
        e.update({"item": "soul-stone", "lv": 28, "cond": None, "from": None})
        break
else:
    edges.append({"to": marowak_alola, "from": None, "lv": 28, "item": "soul-stone", "trade": False, "cond": None})
evoreq = edges

with open(os.path.join(ASSETS, "items.json"), "w", encoding="utf-8") as f:
    json.dump({"items": list(items.values()), "mega": mega, "tmMoves": tm_moves}, f, ensure_ascii=False, separators=(",", ":"))
with open(os.path.join(ASSETS, "evoreq.json"), "w", encoding="utf-8") as f:
    json.dump(evoreq, f, ensure_ascii=False, separators=(",", ":"))

from collections import Counter
cats = Counter(i["c"] for i in items.values())
print(len(items), "items;", dict(cats))
print("mega mapped", len(mega), "of", len(mega_rows), "unmatched:", unmatched)
print("TM tiers:", Counter(items[v]["p"] for v in tm_moves.values() if v in items))
print("edges:", len(evoreq), [e for e in evoreq if e["to"] in (105, marowak_alola, 863, 862, 10202, 80)][:8])
