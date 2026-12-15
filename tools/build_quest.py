#!/usr/bin/env python3
"""Builds assets/quest.json: regions -> tiers (gyms / elite four / champion) -> trainers with canonical lineups.
Levels are NOT stored here; the app scales them by quest progress (see data/Quest.kt).
Usage: python3 tools/build_quest.py assets"""
import json, sys, re, os
out = sys.argv[1] if len(sys.argv) > 1 else "assets"
names = {}
for x in json.load(open(os.path.join(out, "species.json"))): names[x["n"]] = x["id"]
for x in json.load(open(os.path.join(out, "forms.json")))["forms"]: names[x["n"]] = x["id"]
missing = []
def sp(n):
    n = n.strip()
    if n not in names: missing.append(n); return None
    return names[n]

# trainer: (id, name, title, type, badge, showdown-sprite, blurb, [team])
R = []
def region(rid, name, games, tiers): R.append(dict(id=rid, name=name, games=games, tiers=tiers))
def tier(tid, name, kind, base, rows):
    return dict(id=tid, name=name, kind=kind, base=base, trainers=[dict(
        id=r[0], name=r[1], title=r[2], type=r[3], badge=r[4], img=r[5], bio=r[6], team=[sp(t) for t in r[7]]) for r in rows])
G, E, C = "gym", "elite", "champion"

region("kanto", "Kanto", "Red · Blue · FireRed · LeafGreen", [
 tier("gyms", "Gym Leaders", G, 100, [
  ("brock","Brock","Pewter City Gym Leader","rock","Boulder Badge","brock","A rock-solid trainer who dreams of becoming a Pokémon breeder.",["geodude","onix"]),
  ("misty","Misty","Cerulean City Gym Leader","water","Cascade Badge","misty","The tomboyish mermaid who loves water Pokémon.",["staryu","starmie"]),
  ("surge","Lt. Surge","Vermilion City Gym Leader","electric","Thunder Badge","ltsurge","The Lightning American, a war veteran with a shocking temper.",["voltorb","pikachu","raichu"]),
  ("erika","Erika","Celadon City Gym Leader","grass","Rainbow Badge","erika","A calm nature lover who runs a perfume shop.",["victreebel","tangela","vileplume"]),
  ("koga","Koga","Fuchsia City Gym Leader","poison","Soul Badge","koga","A ninja master of poison and trickery.",["koffing","muk","koffing","weezing"]),
  ("sabrina","Sabrina","Saffron City Gym Leader","psychic","Marsh Badge","sabrina","A powerful psychic who rarely smiles.",["kadabra","mr-mime","venomoth","alakazam"]),
  ("blaine","Blaine","Cinnabar Island Gym Leader","fire","Volcano Badge","blaine","A quiz-loving fire expert living in a volcano lab.",["growlithe","ponyta","rapidash","arcanine"]),
  ("giovanni","Giovanni","Viridian City Gym Leader","ground","Earth Badge","giovanni","Secret boss of Team Rocket.",["rhyhorn","dugtrio","nidoqueen","nidoking","rhydon"]),
 ]),
 tier("elite", "Elite Four", E, 160, [
  ("lorelei","Lorelei","Elite Four","ice","Elite Four defeated","lorelei","An ice specialist who adores cute Pokémon.",["dewgong","cloyster","slowbro","jynx","lapras"]),
  ("bruno","Bruno","Elite Four","fighting","Elite Four defeated","bruno","A fighter who trains with his Pokémon every day.",["onix","hitmonchan","hitmonlee","onix","machamp"]),
  ("agatha","Agatha","Elite Four","ghost","Elite Four defeated","agatha","A veteran of ghost Pokémon and old rival of the Professor.",["gengar","golbat","haunter","arbok","gengar"]),
  ("lance","Lance","Elite Four","dragon","Elite Four defeated","lance","A dragon master with a flowing cape.",["gyarados","dragonair","dragonair","aerodactyl","dragonite"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("blue","Blue","Pokémon League Champion","normal","Hall of Fame","blue","Your rival, who just beat the Elite Four before you.",["pidgeot","alakazam","rhydon","gyarados","exeggutor","arcanine"]),
 ]),
])

region("johto", "Johto", "Gold · Silver · HeartGold · SoulSilver", [
 tier("gyms", "Gym Leaders", G, 100, [
  ("falkner","Falkner","Violet City Gym Leader","flying","Zephyr Badge","falkner","Follows his father's bird-Pokémon style.",["pidgey","pidgeotto"]),
  ("bugsy","Bugsy","Azalea Town Gym Leader","bug","Hive Badge","bugsy","A bug researcher with a deep love of his Pokémon.",["metapod","kakuna","scyther"]),
  ("whitney","Whitney","Goldenrod City Gym Leader","normal","Plain Badge","whitney","Cheerful girl whose Miltank is famously tough.",["clefairy","miltank"]),
  ("morty","Morty","Ecruteak City Gym Leader","ghost","Fog Badge","morty","A mystic who hopes to see the legendary Pokémon.",["gastly","haunter","haunter","gengar"]),
  ("chuck","Chuck","Cianwood City Gym Leader","fighting","Storm Badge","chuck","Trains under waterfalls with his fighting Pokémon.",["primeape","poliwrath"]),
  ("jasmine","Jasmine","Olivine City Gym Leader","steel","Mineral Badge","jasmine","A gentle girl devoted to her sick Ampharos.",["magnemite","magnemite","steelix"]),
  ("pryce","Pryce","Mahogany Town Gym Leader","ice","Glacier Badge","pryce","A veteran who has trained ice Pokémon for decades.",["seel","dewgong","piloswine"]),
  ("clair","Clair","Blackthorn City Gym Leader","dragon","Rising Badge","clair","The proud dragon tamer of the Dragon's Den.",["dragonair","dragonair","dragonair","kingdra"]),
 ]),
 tier("elite", "Elite Four", E, 160, [
  ("will","Will","Elite Four","psychic","Elite Four defeated","will","A showy psychic trainer who trained abroad.",["xatu","jynx","exeggutor","slowbro","xatu"]),
  ("koga2","Koga","Elite Four","poison","Elite Four defeated","koga","The ninja master of Kanto, now on the Johto Elite Four.",["ariados","venomoth","forretress","muk","crobat"]),
  ("bruno2","Bruno","Elite Four","fighting","Elite Four defeated","bruno","The Kanto fighting master returns.",["hitmontop","hitmonlee","hitmonchan","onix","machamp"]),
  ("karen","Karen","Elite Four","dark","Elite Four defeated","karen","A cool trainer who believes in strong, charming Pokémon.",["umbreon","vileplume","gengar","murkrow","houndoom"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("lance2","Lance","Pokémon League Champion","dragon","Hall of Fame","lance","The dragon master who now stands as Johto's Champion.",["gyarados","dragonite","dragonite","dragonite","aerodactyl","charizard"]),
 ]),
])

region("hoenn", "Hoenn", "Ruby · Sapphire · Emerald · Omega Ruby · Alpha Sapphire", [
 tier("gyms", "Gym Leaders", G, 100, [
  ("roxanne","Roxanne","Rustboro City Gym Leader","rock","Stone Badge","roxanne","A studious leader and top of her class.",["geodude","nosepass"]),
  ("brawly","Brawly","Dewford Town Gym Leader","fighting","Knuckle Badge","brawly","A surfer with a laid-back, fiery fighting spirit.",["machop","makuhita"]),
  ("wattson","Wattson","Mauville City Gym Leader","electric","Dynamo Badge","wattson","A cheerful old inventor who loves a good joke.",["voltorb","electrike","magneton","manectric"]),
  ("flannery","Flannery","Lavaridge Town Gym Leader","fire","Heat Badge","flannery","A fiery new leader inheriting her grandfather's gym.",["numel","slugma","torkoal"]),
  ("norman","Norman","Petalburg City Gym Leader","normal","Balance Badge","norman","The Gym Leader who is also your father.",["spinda","vigoroth","linoone","slaking"]),
  ("winona","Winona","Fortree City Gym Leader","flying","Feather Badge","winona","A sky-high bird-Pokémon expert.",["swablu","tropius","pelipper","skarmory","altaria"]),
  ("tateliza","Tate & Liza","Mossdeep City Gym Leaders","psychic","Mind Badge","tateandliza","Twin psychic leaders who fight as one.",["lunatone","solrock","claydol","xatu"]),
  ("juan","Juan","Sootopolis City Gym Leader","water","Rain Badge","juan","A graceful artist who adores water Pokémon.",["luvdisc","whiscash","sealeo","crawdaunt","kingdra"]),
 ]),
 tier("elite", "Elite Four", E, 160, [
  ("sidney","Sidney","Elite Four","dark","Elite Four defeated","sidney","A rebel who loves a strong challenge.",["mightyena","shiftry","cacturne","sharpedo","absol"]),
  ("phoebe","Phoebe","Elite Four","ghost","Elite Four defeated","phoebe","A shrine maiden who trained on Mt. Pyre.",["sableye","dusclops","banette","banette","dusclops"]),
  ("glacia","Glacia","Elite Four","ice","Elite Four defeated","glacia","A cool beauty from the frozen north.",["glalie","sealeo","sealeo","glalie","walrein"]),
  ("drake","Drake","Elite Four","dragon","Elite Four defeated","drake","A dragon master who sailed the seas.",["shelgon","altaria","flygon","flygon","salamence"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("steven","Steven Stone","Pokémon League Champion","steel","Hall of Fame","steven","A rock-loving champion from a wealthy family.",["skarmory","claydol","aggron","cradily","armaldo","metagross"]),
 ]),
])

region("sinnoh", "Sinnoh", "Diamond · Pearl · Platinum · Brilliant Diamond · Shining Pearl", [
 tier("gyms", "Gym Leaders", G, 100, [
  ("roark","Roark","Oreburgh City Gym Leader","rock","Coal Badge","roark","A miner who battles with a hard hat on.",["geodude","onix","cranidos"]),
  ("gardenia","Gardenia","Eterna City Gym Leader","grass","Forest Badge","gardenia","A kind nature lover.",["cherubi","turtwig","roserade"]),
  ("maylene","Maylene","Veilstone City Gym Leader","fighting","Cobble Badge","maylene","A devoted young martial artist.",["meditite","machoke","lucario"]),
  ("wake","Crasher Wake","Pastoria City Gym Leader","water","Fen Badge","crasherwake","A wrestling-mask-wearing water enthusiast.",["gyarados","quagsire","floatzel"]),
  ("fantina","Fantina","Hearthome City Gym Leader","ghost","Relic Badge","fantina","A glamorous Contest star.",["drifblim","gengar","mismagius"]),
  ("byron","Byron","Canalave City Gym Leader","steel","Mine Badge","byron","A strict dad and steel specialist.",["bronzor","steelix","bastiodon"]),
  ("candice","Candice","Snowpoint City Gym Leader","ice","Icicle Badge","candice","A bubbly leader who believes in focus.",["snover","sneasel","medicham","abomasnow"]),
  ("volkner","Volkner","Sunyshore City Gym Leader","electric","Beacon Badge","volkner","A bored genius searching for a worthy challenger.",["raichu","ambipom","octillery","luxray"]),
 ]),
 tier("elite", "Elite Four", E, 160, [
  ("aaron","Aaron","Elite Four","bug","Elite Four defeated","aaron","A bug-type fan with unwavering passion.",["dustox","ambipom","drapion","yanmega","vespiquen"]),
  ("bertha","Bertha","Elite Four","ground","Elite Four defeated","bertha","A kindly grandmother with a mighty team.",["whiscash","gliscor","hippowdon","golem","rhyperior"]),
  ("flint","Flint","Elite Four","fire","Elite Four defeated","flint","A hot-blooded fire master.",["rapidash","infernape","steelix","drifblim","lopunny"]),
  ("lucian","Lucian","Elite Four","psychic","Elite Four defeated","lucian","A bookworm psychic trainer.",["mr-mime","espeon","bronzong","alakazam","gallade"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("cynthia","Cynthia","Pokémon League Champion","ghost","Hall of Fame","cynthia","A legendary champion and mythology scholar.",["spiritomb","roserade","togekiss","lucario","milotic","garchomp"]),
 ]),
])

region("unova", "Unova", "Black · White · Black 2 · White 2", [
 tier("gyms", "Gym Leaders", G, 100, [
  ("cilan","Cilan","Striaton City Gym Leader","grass","Trio Badge","cilan","A connoisseur who evaluates Pokémon like fine cuisine.",["lillipup","pansage"]),
  ("lenora","Lenora","Nacrene City Gym Leader","normal","Basic Badge","lenora","A museum director and researcher.",["herdier","watchog"]),
  ("burgh","Burgh","Castelia City Gym Leader","bug","Insect Badge","burgh","An artist inspired by bug Pokémon.",["whirlipede","dwebble","leavanny"]),
  ("elesa","Elesa","Nimbasa City Gym Leader","electric","Bolt Badge","elesa","A glamorous model with electric style.",["emolga","zebstrika","emolga"]),
  ("clay","Clay","Driftveil City Gym Leader","ground","Quake Badge","clay","A tycoon and miner who hates being bossed.",["krokorok","palpitoad","excadrill"]),
  ("skyla","Skyla","Mistralton City Gym Leader","flying","Jet Badge","skyla","A pilot who adores the sky.",["swoobat","unfezant","swanna"]),
  ("brycen","Brycen","Icirrus City Gym Leader","ice","Freeze Badge","brycen","A movie star who trains under frozen waterfalls.",["vanillish","cryogonal","beartic"]),
  ("drayden","Drayden","Opelucid City Gym Leader","dragon","Legend Badge","drayden","The mayor and a master of dragons.",["druddigon","flygon","haxorus"]),
 ]),
 tier("elite", "Elite Four", E, 160, [
  ("shauntal","Shauntal","Elite Four","ghost","Elite Four defeated","shauntal","A novelist inspired by ghosts.",["cofagrigus","chandelure","golurk","jellicent"]),
  ("grimsley","Grimsley","Elite Four","dark","Elite Four defeated","grimsley","A gambler who lives by the roll of the dice.",["scrafty","krookodile","liepard","bisharp"]),
  ("caitlin","Caitlin","Elite Four","psychic","Elite Four defeated","caitlin","A dreamy psychic lady.",["gothitelle","reuniclus","musharna","sigilyph"]),
  ("marshal","Marshal","Elite Four","fighting","Elite Four defeated","marshal","A disciplined fighter who trains the body and mind.",["throh","sawk","mienshao","conkeldurr"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("alder","Alder","Pokémon League Champion","bug","Hall of Fame","alder","A wise champion who loves Pokémon and people alike.",["accelgor","bouffalant","druddigon","vanilluxe","escavalier","volcarona"]),
 ]),
])

region("kalos", "Kalos", "X · Y", [
 tier("gyms", "Gym Leaders", G, 100, [
  ("viola","Viola","Santalune City Gym Leader","bug","Bug Badge","viola","A photographer chasing the perfect shot.",["surskit","vivillon"]),
  ("grant","Grant","Cyllage City Gym Leader","rock","Cliff Badge","grant","A climber who is always scaling cliffs.",["amaura","tyrunt"]),
  ("korrina","Korrina","Shalour City Gym Leader","fighting","Rumble Badge","korrina","A roller-skating fighter and Mega Evolution expert.",["mienfoo","machoke","hawlucha"]),
  ("ramos","Ramos","Coumarine City Gym Leader","grass","Plant Badge","ramos","A gardener with a green thumb.",["jumpluff","weepinbell","gogoat"]),
  ("clemont","Clemont","Lumiose City Gym Leader","electric","Voltage Badge","clemont","An inventor who dreams up wonderful machines.",["emolga","magneton","heliolisk"]),
  ("valerie","Valerie","Laverre City Gym Leader","fairy","Fairy Badge","valerie","A fashion designer with a fairy-tale gym.",["mawile","mr-mime","sylveon"]),
  ("olympia","Olympia","Anistar City Gym Leader","psychic","Psychic Badge","olympia","A seer who reads the stars.",["sigilyph","slowking","meowstic"]),
  ("wulfric","Wulfric","Snowbelle City Gym Leader","ice","Iceberg Badge","wulfric","A jolly bear of a man who loves winter.",["abomasnow","cryogonal","avalugg"]),
 ]),
 tier("elite", "Elite Four", E, 160, [
  ("malva","Malva","Elite Four","fire","Elite Four defeated","malva","A news anchor who is also a fiery trainer.",["pyroar","torkoal","chandelure","talonflame"]),
  ("siebold","Siebold","Elite Four","water","Elite Four defeated","siebold","A chef who battles with fine technique.",["clawitzer","gyarados","starmie","barbaracle"]),
  ("wikstrom","Wikstrom","Elite Four","steel","Elite Four defeated","wikstrom","A chivalrous knight of steel.",["klefki","probopass","scizor","aegislash"]),
  ("drasna","Drasna","Elite Four","dragon","Elite Four defeated","drasna","A sweet-natured dragon lover.",["dragalge","altaria","druddigon","noivern"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("diantha","Diantha","Pokémon League Champion","fairy","Hall of Fame","diantha","A film star and the elegant Champion of Kalos.",["hawlucha","tyrantrum","aurorus","gourgeist","goodra","gardevoir"]),
 ]),
])

region("alola", "Alola", "Sun · Moon · Ultra Sun · Ultra Moon", [
 tier("gyms", "Island Trials & Kahunas", G, 100, [
  ("ilima","Ilima","Trial Captain, Verdant Cavern","normal","Normalium Z","ilima","A kind captain and the Trial's first guide.",["yungoos","gumshoos"]),
  ("lana","Lana","Trial Captain, Brooklet Hill","water","Waterium Z","lana","A fisher girl who loves water Pokémon.",["wishiwashi","araquanid"]),
  ("kiawe","Kiawe","Trial Captain, Wela Volcano Park","fire","Firium Z","kiawe","A fire dancer from Akala Island.",["salandit","marowak-alola"]),
  ("mallow","Mallow","Trial Captain, Lush Jungle","grass","Grassium Z","mallow","A cheerful cook with a big appetite.",["steenee","lurantis"]),
  ("sophocles","Sophocles","Trial Captain, Hokulani Observatory","electric","Electrium Z","sophocles","A tech-loving kid who builds machines.",["charjabug","togedemaru","vikavolt"]),
  ("nanu","Nanu","Ula'ula Kahuna","dark","Darkinium Z","nanu","A grumpy police officer and kahuna.",["persian-alola","krokorok","sableye"]),
  ("hapu","Hapu","Poni Kahuna","ground","Groundium Z","hapu","A thoughtful kahuna of Poni Island.",["dugtrio-alola","gastrodon","flygon","mudsdale"]),
 ]),
 tier("elite", "Elite Four", E, 160, [
  ("hala","Hala","Elite Four","fighting","Elite Four defeated","hala","The big-hearted Melemele kahuna.",["hariyama","primeape","bewear","poliwrath","crabominable"]),
  ("olivia","Olivia","Elite Four","rock","Elite Four defeated","olivia","The Akala kahuna with a rocky style.",["relicanth","carbink","golem-alola","probopass","lycanroc-midnight"]),
  ("acerola","Acerola","Elite Four","ghost","Elite Four defeated","acerola","A cheerful girl with a ghostly family legacy.",["sableye","drifblim","dhelmise","froslass","palossand"]),
  ("kahili","Kahili","Elite Four","flying","Elite Four defeated","kahili","A pro golfer who loves flying Pokémon.",["skarmory","crobat","oricorio","mandibuzz","toucannon"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("kukui","Professor Kukui","Pokémon League Champion","normal","Hall of Fame","kukui","The professor who built the Alola League and defends it.",["lycanroc","braviary","magnezone","snorlax","ninetales-alola","incineroar"]),
 ]),
])

region("galar", "Galar", "Sword · Shield", [
 tier("gyms", "Gym Leaders", G, 100, [
  ("milo","Milo","Turffield Gym Leader","grass","Grass Badge","milo","A farmer with a warm, relaxed smile.",["gossifleur","eldegoss"]),
  ("nessa","Nessa","Hulbury Gym Leader","water","Water Badge","nessa","A model and fisher with a cool head.",["goldeen","arrokuda","drednaw"]),
  ("kabu","Kabu","Motostoke Gym Leader","fire","Fire Badge","kabu","A veteran flame master and legend of the league.",["ninetales","arcanine","centiskorch"]),
  ("bea","Bea","Stow-on-Side Gym Leader","fighting","Fighting Badge","bea","A stern martial artist who never smiles in battle.",["hitmontop","pangoro","sirfetchd","machamp"]),
  ("opal","Opal","Ballonlea Gym Leader","fairy","Fairy Badge","opal","An elderly tea-loving Gym Leader.",["weezing-galar","mawile","togekiss","alcremie"]),
  ("gordie","Gordie","Circhester Gym Leader","rock","Rock Badge","gordie","A tough, tattooed ex-wrestler of the rock.",["barbaracle","shuckle","stonjourner","coalossal"]),
  ("piers","Piers","Spikemuth Gym Leader","dark","Dark Badge","piers","A punk rocker who looks after his hometown.",["scrafty","malamar","skuntank","obstagoon"]),
  ("raihan","Raihan","Hammerlocke Gym Leader","dragon","Dragon Badge","raihan","A cool-headed Gym Leader and the Champion's rival.",["gigalith","flygon","sandaconda","duraludon"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("leon","Leon","Galar Champion","fire","Hall of Fame","leon","The undefeated Champion of Galar.",["aegislash","dragapult","haxorus","seismitoad","mr-rime","charizard"]),
 ]),
])

region("paldea", "Paldea", "Scarlet · Violet", [
 tier("gyms", "Gym Leaders", G, 100, [
  ("katy","Katy","Cortondo Gym Leader","bug","Bug Badge","katy","A patissier who lives for sweets and bugs.",["nymble","tarountula","teddiursa"]),
  ("brassius","Brassius","Artazon Gym Leader","grass","Grass Badge","brassius","An artist with a natural touch.",["petilil","smoliv","sudowoodo"]),
  ("iono","Iono","Levincia Gym Leader","electric","Electric Badge","iono","A popular streamer with a shocking following.",["wattrel","bellibolt","luxio","mismagius"]),
  ("kofu","Kofu","Cascarrafa Gym Leader","water","Water Badge","kofu","A market chef who dives for his ingredients.",["veluza","wugtrio","crabominable"]),
  ("larry","Larry","Medali Gym Leader","normal","Normal Badge","larry","A tired office worker with a steady team.",["komala","dudunsparce","staraptor"]),
  ("ryme","Ryme","Montenevera Gym Leader","ghost","Ghost Badge","ryme","A rapping Gym Leader with a spooky style.",["greavard","toxtricity","houndstone"]),
  ("tulip","Tulip","Alfornada Gym Leader","psychic","Psychic Badge","tulip","A beauty-guru Gym Leader.",["farigiraf","gardevoir","espathra","florges"]),
  ("grusha","Grusha","Glaseado Gym Leader","ice","Ice Badge","grusha","A former pro snowboarder.",["frosmoth","cetitan","altaria","beartic"]),
 ]),
 tier("elite", "Elite Four", E, 160, [
  ("rika","Rika","Elite Four","ground","Elite Four defeated","rika","A calm, collected ground-type master.",["whiscash","camerupt","donphan","dugtrio","clodsire"]),
  ("poppy","Poppy","Elite Four","steel","Elite Four defeated","poppy","A tiny trainer with a mighty steel team.",["copperajah","magnezone","bronzong","corviknight","tinkaton"]),
  ("larry2","Larry","Elite Four","flying","Elite Four defeated","larry","The Elite Four's flying specialist.",["tropius","staraptor","altaria","oranguru","flamigo"]),
  ("hassel","Hassel","Elite Four","dragon","Elite Four defeated","hassel","A teacher and dragon expert.",["noivern","haxorus","dragalge","flapple","baxcalibur"]),
 ]),
 tier("champion", "Champion", C, 200, [
  ("geeta","Geeta","Paldea Top Champion","normal","Hall of Fame","geeta","The League's elegant Top Champion.",["espathra","gogoat","veluza","avalugg","kingambit","glimmora"]),
 ]),
])

for r in R:
    for t in r["tiers"]:
        for tr in t["trainers"]:
            tr["team"] = [x for x in tr["team"] if x]
json.dump({"regions": R}, open(os.path.join(out, "quest.json"), "w"), ensure_ascii=False, separators=(",", ":"))
print("regions", len(R), "trainers", sum(len(t["trainers"]) for r in R for t in r["tiers"]), "missing", sorted(set(missing)))
