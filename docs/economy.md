# Pokémon RPG — Final Economy & Progression Data

**Status:** Baseline economy draft  
**Currency:** Poké Dollars (`₽`)  
**Pokémon coverage:** Generations I–IX, with cross-generation battle mechanics and regional gimmick items  
**Team-size baseline:** Six Pokémon

> Prices are game-balance values, not canonical prices from the Pokémon games. This document consolidates the agreed economy and the expanded item catalogue. Items/mechanics that do not exist in every generation can be enabled only in modes or regions where the corresponding mechanic is supported.

---

## 1. Core economy rules

| Rule | Final value |
|---|---:|
| Starting money | ₽0 |
| Maximum money | Unlimited |
| Negative balance | Allowed without limit |
| Maximum Pokémon level | 100 |
| Typical battle team | 6 Pokémon |
| NPC rematches | Unlimited |
| Repeat NPC reward | 20% of the normal payout after the first victory |
| Battle loss | Player loses money |
| PvP/friendly battles | Same money rules as NPC battles |
| PvP winner | Receives the amount deducted from the loser |
| Purchases while in debt | Not yet specified; recommended rule: disallow purchases that would further reduce the balance |

### Negative-balance example

If a player has ₽0 and loses a battle with a ₽13,800 penalty, their balance becomes `-₽13,800`. The winner receives the full ₽13,800.

There is no debt ceiling or automatic bankruptcy reset.

### NPC rematches

- First victory: normal trainer payout, plus any applicable first-time bonus.
- Later victories against the same NPC: 20% of the normal payout.
- NPCs can be rematched indefinitely.
- First-time bonuses are paid only once per trainer.

---

## 2. Battle payout and loss formulas

The following is the current simulation baseline. It assumes all six Pokémon are approximately the same level and that the opponent is at a comparable level.

### Team-size modifier

| Number of Pokémon | Modifier |
|---:|---:|
| 1 | ×0.60 |
| 2 | ×0.75 |
| 3 | ×0.85 |
| 4 | ×0.95 |
| 5 | ×1.05 |
| 6 | **×1.15** |

### Trainer base payout

| Trainer class | Base payout |
|---|---:|
| Youngster / Lass / Bug Catcher | ₽8 |
| School Kid | ₽12 |
| Fisherman | ₽16 |
| Hiker | ₽20 |
| Breeder | ₽24 |
| Black Belt | ₽32 |
| Beauty | ₽40 |
| Ace Trainer | ₽48 |
| Veteran | ₽64 |
| Gym Leader | ₽100 |
| Elite Four | ₽160 |
| Champion | ₽200 |

### Reward formula

`Battle reward = Trainer base payout × highest eligible Pokémon level × team-size modifier`

For a six-Pokémon team:

`Battle reward = Trainer base payout × highest eligible Pokémon level × 1.15`

For a repeat victory against the same NPC:

`Repeat reward = Normal battle reward × 0.20`

### Loss penalty

`Loss penalty = ₽20 × highest eligible Pokémon level × team-size modifier`

For a six-Pokémon team:

`Loss penalty = ₽23 × highest eligible Pokémon level`

### PvP and friendly battles

- Use the same loss formula.
- The losing player pays the calculated penalty.
- The winning player receives exactly that amount.
- If the loser cannot afford the penalty, their balance becomes negative.
- The winner still receives the full amount.
- No separate wager system is used.

> **Balance note:** The simulation's average earnings assume full-reward battles. Repeatedly rematching the same NPC at 20% rewards will produce lower income and can make the economy much less profitable.




# 5. Item shop catalogue

## 5.1 Poké Balls

| Item | Purchase price |
|---|---:|
| Poké Ball | ₽1,000 |
| Premier Ball | ₽1,000 |
| Great Ball | ₽3,000 |
| Ultra Ball | ₽6,000 |
| Net Ball | ₽5,000 |
| Dive Ball | ₽5,000 |
| Nest Ball | ₽5,000 |
| Repeat Ball | ₽5,000 |
| Timer Ball | ₽5,000 |
| Quick Ball | ₽5,000 |
| Dusk Ball | ₽5,000 |
| Heal Ball | ₽1,500 |
| Luxury Ball | ₽15,000 |
| Level Ball | ₽10,000 |
| Lure Ball | ₽10,000 |
| Moon Ball | ₽10,000 |
| Friend Ball | ₽10,000 |
| Love Ball | ₽10,000 |
| Heavy Ball | ₽10,000 |
| Fast Ball | ₽10,000 |
| Sport Ball | ₽25,000 |
| Safari Ball | ₽25,000 |
| Dream Ball | ₽25,000 |
| Beast Ball | ₽50,000 |
| Master Ball | **₽250,000** |

## 5.2 Healing and recovery

| Item | Purchase price |
|---|---:|
| Potion | ₽1,500 |
| Super Potion | ₽3,500 |
| Hyper Potion | ₽7,500 |
| Max Potion | ₽12,500 |
| Full Restore | ₽15,000 |
| Fresh Water | ₽1,000 |
| Soda Pop | ₽1,500 |
| Lemonade | ₽1,750 |
| Moomoo Milk | ₽2,500 |
| Energy Powder | ₽2,500 |
| Energy Root | ₽4,000 |
| Revival Herb | ₽14,000 |
| Revive | ₽7,500 |
| Max Revive | ₽20,000 |

## 5.3 Status recovery

| Item | Purchase price |
|---|---:|
| Antidote | ₽500 |
| Paralyze Heal | ₽1,000 |
| Burn Heal | ₽1,250 |
| Ice Heal | ₽1,250 |
| Awakening | ₽1,250 |
| Full Heal | ₽3,000 |
| Lum Berry | ₽2,500 |


## 5.5 Evolution stones

| Item | Purchase price |
|---|---:|
| Fire Stone | ₽15,000 |
| Water Stone | ₽15,000 |
| Thunder Stone | ₽15,000 |
| Leaf Stone | ₽15,000 |
| Moon Stone | ₽15,000 |
| Sun Stone | ₽15,000 |
| Shiny Stone | ₽15,000 |
| Dusk Stone | ₽15,000 |
| Dawn Stone | ₽15,000 |
| Ice Stone | ₽15,000 |

## 5.6 Evolution items

| Item | Purchase price |
|---|---:|
| King's Rock | ₽25,000 |
| Metal Coat | ₽25,000 |
| Dragon Scale | ₽25,000 |
| Upgrade | ₽25,000 |
| Dubious Disc | ₽25,000 |
| Protector | ₽25,000 |
| Electirizer | ₽25,000 |
| Magmarizer | ₽25,000 |
| Reaper Cloth | ₽25,000 |
| Razor Claw | ₽25,000 |
| Razor Fang | ₽25,000 |
| Prism Scale | ₽25,000 |
| Sachet | ₽25,000 |
| Whipped Dream | ₽25,000 |
| Sweet Apple | ₽25,000 |
| Tart Apple | ₽25,000 |
| Cracked Pot | ₽25,000 |
| Chipped Pot | ₽25,000 |
| Galarica Cuff | ₽25,000 |
| Galarica Wreath | ₽25,000 |

---

# 6. Mega Evolution

## 6.1 Unlock requirements

Mega Stones become available for purchase only when the player has:

1. At least **3 fully evolved Stage-3 Pokémon**.
2. At least **100 battle victories**.

These are account-wide progression requirements. Once unlocked, the player can purchase Mega Stones, subject to having the compatible Pokémon and the required Mega Evolution key item.

## 6.2 Mega Stone price tiers

| Category | Price |
|---|---:|
| Standard Mega Stones | **₽350,000** |
| Rare / Legendary Mega Stones | **₽500,000** |
| Mewtwonite X / Mewtwonite Y / Diancite | **₽600,000** |
| Rayquaza Mega access | **₽750,000** |


## 6.3 Mega Stones catalogue

The catalogue below includes the original Mega Evolution stones and the newer Mega Evolution additions represented in the expanded Pokédex. The price tier is assigned by the economy rather than by official game pricing.

Rayquaza uses a Dragon Ascent TM to mega evolve by learning it. the move can only be learned using the TM.

### Standard Mega Stones — ₽350,000 each

| Mega Stone | Compatible Pokémon |
|---|---|
| Venusaurite | Venusaur |
| Charizardite X | Charizard |
| Charizardite Y | Charizard |
| Blastoisinite | Blastoise |
| Beedrillite | Beedrill |
| Pidgeotite | Pidgeot |
| Alakazite | Alakazam |
| Slowbronite | Slowbro |
| Gengarite | Gengar |
| Kangaskhanite | Kangaskhan |
| Pinsirite | Pinsir |
| Gyaradosite | Gyarados |
| Aerodactylite | Aerodactyl |
| Ampharosite | Ampharos |
| Steelixite | Steelix |
| Scizorite | Scizor |
| Heracronite | Heracross |
| Houndoominite | Houndoom |
| Tyranitarite | Tyranitar |
| Sceptilite | Sceptile |
| Blazikenite | Blaziken |
| Swampertite | Swampert |
| Gardevoirite | Gardevoir |
| Sablenite | Sableye |
| Mawilite | Mawile |
| Aggronite | Aggron |
| Medichamite | Medicham |
| Manectite | Manectric |
| Sharpedonite | Sharpedo |
| Cameruptite | Camerupt |
| Altarianite | Altaria |
| Banettite | Banette |
| Absolite | Absol |
| Glalitite | Glalie |
| Salamencite | Salamence |
| Metagrossite | Metagross |
| Latiasite | Latias |
| Latiosite | Latios |
| Lopunnite | Lopunny |
| Garchompite | Garchomp |
| Lucarionite | Lucario |
| Abomasite | Abomasnow |
| Galladite | Gallade |
| Audinite | Audino |
| Clefablite | Clefable |
| Victreebelite | Victreebel |
| Starmite | Starmie |
| Dragoninite | Dragonite |
| Meganiumite | Meganium |
| Feraligite | Feraligatr |
| Skarmorite | Skarmory |
| Froslassite | Froslass |
| Emboarite | Emboar |
| Excadrillite | Excadrill |
| Scolipite | Scolipede |
| Scraftinite | Scrafty |
| Eelektrossite | Eelektross |
| Chandelurite | Chandelure |
| Chesnaughtite | Chesnaught |
| Delphoxite | Delphox |
| Greninjite | Greninja |
| Pyroarite | Pyroar |
| Floettite | Floette |
| Malamarite | Malamar |
| Barbaracite | Barbaracle |
| Dragalgite | Dragalge |
| Hawluchanite | Hawlucha |
| Zygardite | Zygarde |
| Drampanite | Drampa |
| Falinksite | Falinks |
| Chimechite | Chimecho |
| Golurkite | Golurk |
| Crabominite | Crabominable |
| Golisopodite | Golisopod |
| Magearnite | Magearna |
| Scovillainite | Scovillain |
| Glimmorite | Glimmora |
| Baxcalibrite | Baxcalibur |

### Rare / Legendary Mega Stones — ₽500,000 each

| Mega Stone | Compatible Pokémon |
|---|---|
| Raichunite X | Raichu |
| Raichunite Y | Raichu |
| Absolite Z | Absol |
| Garchompite Z | Garchomp |
| Lucarionite Z | Lucario |
| Staraptorite | Staraptor |
| Heatranite | Heatran |
| Darkranite | Darkrai |
| Meowsticite | Meowstic |
| Zeraorite | Zeraora |
| Tatsugirite | Tatsugiri |

### Premium Mega Stones — ₽600,000 each

| Mega Stone | Compatible Pokémon |
|---|---|
| Mewtwonite X | Mewtwo |
| Mewtwonite Y | Mewtwo |

### Special Mega access

| Pokémon | Requirement / price |
|---|---|
| Rayquaza | Dragon Ascent TM ₽750,000 |
| Primal Groudon | Red Orb — ₽500,000 |
| Primal Kyogre | Blue Orb — ₽500,000 |

**Implementation note:** Primal Reversion is not Mega Evolution, but the Red Orb and Blue Orb are included here because they occupy a comparable legendary transformation role. The Mega Stone list should be validated against the exact game roster before implementation, particularly newer Legends: Z-A additions and spelling of newly introduced stone names.

---

# 7. Z-Moves and Z-Crystals

## 7.1 Z-Move access items

| Item | Price |
|---|---:|
| Z-Ring | ₽100,000 |
| Z-Power Ring | ₽150,000 |

Only one Z-Move may be activated per trainer per battle, unless the game's battle rules explicitly define otherwise.

## 7.2 Type-based Z-Crystals — ₽150,000 each

| Z-Crystal | Type |
|---|---|
| Normalium Z | Normal |
| Fightinium Z | Fighting |
| Flyinium Z | Flying |
| Poisonium Z | Poison |
| Groundium Z | Ground |
| Rockium Z | Rock |
| Buginium Z | Bug |
| Ghostium Z | Ghost |
| Steelium Z | Steel |
| Firium Z | Fire |
| Waterium Z | Water |
| Grassium Z | Grass |
| Electrium Z | Electric |
| Psychium Z | Psychic |
| Icium Z | Ice |
| Dragonium Z | Dragon |
| Darkinium Z | Dark |
| Fairium Z | Fairy |

## 7.3 Pokémon-specific Z-Crystals — ₽250,000 each

| Z-Crystal | Compatible Pokémon / form |
|---|---|
| Pikanium Z | Pikachu |
| Pikashunium Z | Pikachu wearing a cap |
| Aloraichium Z | Alolan Raichu |
| Eevium Z | Eevee |
| Snorlium Z | Snorlax |
| Mewnium Z | Mew |
| Decidium Z | Decidueye |
| Incinium Z | Incineroar |
| Primarium Z | Primarina |
| Lycanium Z | Lycanroc |
| Mimikium Z | Mimikyu |
| Kommonium Z | Kommo-o |
| Tapunium Z | Tapu Koko, Tapu Lele, Tapu Bulu, Tapu Fini |
| Solganium Z | Solgaleo |
| Lunalium Z | Lunala |
| Ultranecrozium Z | Necrozma (Dusk Mane / Dawn Wings) |

---

# 8. Regional battle mechanics and related items

These items are included so the shop can support mechanics from multiple regions. They should only be enabled when the corresponding battle mechanic is enabled.

## 8.1 Dynamax and Gigantamax — Galar

| Item | Price |
|---|---:|
| Dynamax Band | ₽100,000 |
| Dynamax Candy | ₽5,000 |
| Max Mushroom | ₽25,000 |
| Max Honey | ₽15,000 |
| Wishing Piece | ₽10,000 |
| Dynamax Crystal | ₽50,000 |

- Dynamax Band enables Dynamax access.
- Dynamax Candy increases a Pokémon's Dynamax Level.
- Max Mushrooms are used for Max Soup.
- Max Soup enables eligible Pokémon to gain or change Gigantamax capability.
- Wishing Pieces are used for den encounters or equivalent game systems.
- Dynamax Crystals can be used for special den encounters if supported.

## 8.2 Gigantamax-compatible Max Soup ingredients

| Item | Price |
|---|---:|
| Max Mushroom | ₽25,000 |
| Max Honey | ₽15,000 |

## 8.3 Terastal phenomenon — Paldea

| Item | Price |
|---|---:|
| Tera Orb | ₽100,000 |
| Tera Shard (any type) | ₽5,000 each |
| 50 Tera Shards of one type | ₽250,000 |
| Stellar Tera Shard | ₽10,000 each |
| 50 Stellar Tera Shards | ₽500,000 |

Tera Shards are grouped by type:
- Normal
- Fire
- Water
- Electric
- Grass
- Ice
- Fighting
- Poison
- Ground
- Flying
- Psychic
- Bug
- Rock
- Ghost
- Dragon
- Dark
- Steel
- Fairy
- Stellar

Changing a Pokémon's Tera Type requires 50 shards of the chosen type.

## 8.4 Hisui regional items

| Item | Price |
|---|---:|
| Black Augurite | ₽25,000 |
| Peat Block | ₽25,000 |
| Linking Cord | ₽25,000 |
| Metal Coat | ₽25,000 |
| Razor Claw | ₽25,000 |
| Hisuian evolution item bundle | ₽75,000 |

The bundle is a convenience listing, not a separate canonical item. Individual items remain purchasable at their listed prices.

## 8.5 Galar regional evolution items

| Item | Price |
|---|---:|
| Galarica Cuff | ₽25,000 |
| Galarica Wreath | ₽25,000 |
| Sweet Apple | ₽25,000 |
| Tart Apple | ₽25,000 |
| Cracked Pot | ₽25,000 |
| Chipped Pot | ₽25,000 |
| Sachet | ₽25,000 |
| Whipped Dream | ₽25,000 |

## 8.6 Other regional / form-change items

| Item | Price |
|---|---:|
| Reveal Glass | ₽50,000 |
| Gracidea | ₽50,000 |
| DNA Splicers | ₽100,000 |
| Prison Bottle | ₽100,000 |
| N-Solarizer | ₽100,000 |
| N-Lunarizer | ₽100,000 |
| Reins of Unity | ₽100,000 |
| Rusted Sword | ₽100,000 |
| Rusted Shield | ₽100,000 |
| Adamant Crystal | ₽100,000 |
| Lustrous Globe | ₽100,000 |
| Griseous Core | ₽100,000 |
| Scroll of Darkness | ₽50,000 |
| Scroll of Waters | ₽50,000 |
| Auspicious Armor | ₽50,000 |
| Malicious Armor | ₽50,000 |
| Syrupy Apple | ₽25,000 |
| Unremarkable Teacup | ₽25,000 |
| Masterpiece Teacup | ₽50,000 |
| Metal Alloy | ₽50,000 |
| Stellar Tera Shard | ₽10,000 |

---

# 9. Battle items

| Item | Price |
|---|---:|
| X Attack | ₽2,500 |
| X Defense | ₽2,500 |
| X Sp. Atk | ₽2,500 |
| X Sp. Def | ₽2,500 |
| X Speed | ₽2,500 |
| X Accuracy | ₽2,500 |
| Dire Hit | ₽3,250 |
| Guard Spec. | ₽3,500 |
| Poké Doll | ₽1,500 |
| Fluffy Tail | ₽1,500 |

---

# 10. Vitamins, training items and stat customization

| Item | Price |
|---|---:|
| HP Up | ₽50,000 |
| Protein | ₽50,000 |
| Iron | ₽50,000 |
| Calcium | ₽50,000 |
| Zinc | ₽50,000 |
| Carbos | ₽50,000 |
| PP Up | ₽50,000 |
| PP Max | ₽100,000 |
| Rare Candy | ₽100,000 |
| Ability Capsule | ₽250,000 |
| Ability Patch | ₽500,000 |
| Nature Mint | ₽100,000 |
| Bottle Cap | ₽125,000 |
| Gold Bottle Cap | ₽500,000 |

---

# 11. Held items and competitive equipment

| Item | Price |
|---|---:|
| Leftovers | ₽75,000 |
| Black Sludge | ₽50,000 |
| Choice Band | ₽150,000 |
| Choice Specs | ₽150,000 |
| Choice Scarf | ₽150,000 |
| Life Orb | ₽150,000 |
| Focus Sash | ₽125,000 |
| Assault Vest | ₽125,000 |
| Eviolite | ₽150,000 |
| Rocky Helmet | ₽100,000 |
| Weakness Policy | ₽100,000 |
| Expert Belt | ₽75,000 |
| Muscle Band | ₽75,000 |
| Wise Glasses | ₽75,000 |
| Scope Lens | ₽75,000 |
| Razor Claw | ₽25,000 |
| King's Rock | ₽25,000 |
| Quick Claw | ₽25,000 |
| Wide Lens | ₽75,000 |
| Zoom Lens | ₽75,000 |
| Air Balloon | ₽75,000 |
| Red Card | ₽75,000 |
| Eject Button | ₽75,000 |
| Safety Goggles | ₽100,000 |
| Covert Cloak | ₽125,000 |
| Clear Amulet | ₽125,000 |
| Heavy-Duty Boots | ₽150,000 |
| Loaded Dice | ₽100,000 |
| Booster Energy | ₽200,000 |
| Light Clay | ₽50,000 |
| Terrain Extender | ₽50,000 |
| Damp Rock | ₽50,000 |
| Heat Rock | ₽50,000 |
| Smooth Rock | ₽50,000 |
| Icy Rock | ₽50,000 |
| Flame Orb | ₽75,000 |
| Toxic Orb | ₽75,000 |
| Choice item bundle (Band + Specs + Scarf) | ₽400,000 |

---

# 12. Berries

| Berry category | Examples | Price |
|---|---|---:|
| Basic recovery / status berries | Oran, Pecha, Cheri, Chesto, Rawst, Aspear | ₽1,000 |
| Utility berries | Sitrus, Lum, Leppa | ₽2,500 |
| Type-resist berries | Occa, Passho, Wacan, Rindo, Yache, Chople, Kebia, Shuca, Coba, Payapa, Tanga, Charti, Kasib, Haban, Colbur, Babiri, Chilan | ₽5,000 |
| Competitive berries | Salac, Petaya, Liechi, Ganlon, Apicot, Lansat, Starf | ₽10,000 |

---

# 13. Technical Machines (TMs)

TM prices depend on competitive usefulness and move strength. The following is the shop pricing standard.

| TM category | Price |
|---|---:|
| Common / utility moves | ₽25,000 |
| Intermediate moves | ₽75,000 |
| Powerful moves | **₽300,000** |
| Rare / competitive moves | **₽450,000** |

### Example move pricing

| Move | Price |
|---|---:|
| Protect | ₽75,000 |
| Thunder Wave | ₽75,000 |
| Toxic | ₽150,000 |
| Earthquake | ₽300,000 |
| Flamethrower | ₽300,000 |
| Ice Beam | ₽300,000 |
| Thunderbolt | ₽300,000 |
| Shadow Ball | ₽300,000 |
| Close Combat | ₽300,000 |
| Swords Dance | ₽300,000 |
| Nasty Plot | ₽300,000 |
| Calm Mind | ₽300,000 |
| Stealth Rock | ₽300,000 |
| Spikes | ₽300,000 |
| U-turn | ₽300,000 |
| Volt Switch | ₽300,000 |
| Knock Off | ₽300,000 |
| Dragon Dance | ₽450,000 |
| Draco Meteor | ₽450,000 |

The shop should price each move by actual battle value, not just base power. Strong setup, hazard, pivot, recovery and disruption moves may deserve the higher tier even if they deal no direct damage.

---

# 14. Cosmetics

| Cosmetic category | Price range |
|---|---:|
| Basic clothing | ₽2,500–10,000 |
| Shirts / trousers | ₽5,000–15,000 |
| Shoes | ₽7,500–20,000 |
| Hats | ₽5,000–25,000 |
| Glasses | ₽5,000–15,000 |
| Backpacks | ₽10,000–30,000 |
| Hairstyles | ₽10,000–25,000 |
| Special outfits | ₽50,000–125,000 |
| Rare outfits | ₽150,000–250,000 |
| Premium accessories | ₽50,000–150,000 |
| Rare accessories | ₽250,000–500,000 |

---

# 15. Selling prices

Default resale rule:

`Selling price = 50% of purchase price`

Exceptions:
- Key progression items may be non-sellable.
- Unique/event items may be non-sellable.
- Items obtained from quests may have a different resale value.
- Mega Stones, Z-Crystals and regional transformation key items should preferably be non-sellable to prevent accidental loss of progression items.

---

# 16. Important implementation rules

1. All money values are integer Poké Dollars.
2. The player's balance has no upper limit.
3. Negative balances are permitted.
4. Battle rewards and penalties are calculated from the eligible team level and team-size modifier.
5. The current baseline assumes a six-Pokémon team.
6. Repeat NPC wins pay 20% after the first victory.
7. PvP battles use the same loss and transfer rules.
8. The winner receives the exact amount deducted from the loser.
9. Mega Stone shop access requires three fully evolved Stage-3 Pokémon and 100 wins.
10. Mega Stones, Z-Crystals, Dynamax items and Tera items should only function when their corresponding battle mechanic is enabled.
11. A player's ability to afford an item does not automatically satisfy its unlock requirements.

---

## 17. Reference sources for item/mechanic coverage

These references are for checking names and mechanic compatibility. The prices in this document are custom game-economy values.

- [Bulbapedia — Mega Evolution](https://bulbapedia.bulbagarden.net/wiki/Mega_evolutions)
- [Bulbapedia — Z-Crystal](https://bulbapedia.bulbagarden.net/wiki/Z_Crystal)
- [Bulbapedia — Mega Stone](https://bulbapedia.bulbagarden.net/wiki/Mega_Stone)
- [Bulbapedia — List of Pokémon in the Mega Evolution Pokédex](https://bulbapedia.bulbagarden.net/wiki/List_of_Pok%C3%A9mon_in_the_Mega_Evolution_Pok%C3%A9dex)

---

## 18. Items requiring final roster validation

The expanded Mega Evolution roster has grown beyond the original Gen VI–VII set. Before shipping the shop data, validate every newly introduced Mega Stone name and compatible species against the exact Pokédex/game build being used. The economy tiers are ready to use, but names for newly introduced Mega Dimension-era stones should be checked against the game's data rather than treated as immutable identifiers.

Likewise, the full regional-item catalogue is intentionally broad: some items are form-change tools, some are evolution items, and some are battle-mechanic enablers. They should not all be made usable in every battle format.
