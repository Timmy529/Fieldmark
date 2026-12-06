"""Builds the bundled species index and county list for the Fieldmark app.

Usage:
    python tools/build_taxonomy.py <ABA_Checklist.csv> <national_county2020.txt>

Inputs
  * ABA Checklist CSV (https://www.aba.org/aba-checklist/) - the North American
    (ABA Area) list, which matches the coverage of the Sibley Guide.
  * US Census national county list (public domain).

Outputs (written into app/src/main/assets):
  * taxonomy.tsv - one row per selectable entry (species, provisional exotics,
    genus "sp." entries and group "sp." entries such as "peep sp.").
  * counties.tsv - state code + county name, used for county autocomplete.
"""

import csv
import re
import sys
from collections import OrderedDict, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"

# Species whose ABA-Area occurrence is (essentially) only in Hawaii. Sibley covers
# mainland North America, so these are hidden in the index unless the user opts in.
HAWAII_ONLY = {
    "Branta sandvicensis", "Anas laysanensis", "Anas wyvilliana", "Lophura leucomelanos",
    "Pavo cristatus", "Ortygornis pondicerianus", "Francolinus francolinus", "Gallus gallus",
    "Pternistis erckelii", "Pterocles exustus", "Geopelia striata", "Aerodramus bartschi",
    "Fulica alai", "Zapornia palmeri", "Zapornia sandwichensis", "Pterodroma hypoleuca",
    "Puffinus newelli", "Buteo solitarius", "Chasiempis sclateri", "Chasiempis ibidis",
    "Chasiempis sandwichensis", "Corvus hawaiiensis", "Acrocephalus familiaris",
    "Horornis diphone", "Pycnonotus cafer", "Pterorhinus pectoralis", "Garrulax canorus",
    "Leiothrix lutea", "Zosterops japonicus", "Moho braccatus", "Moho apicalis", "Moho bishopi",
    "Moho nobilis", "Chaetoptila angustipluma", "Myadestes myadestinus", "Myadestes woahensis",
    "Myadestes lanaiensis", "Myadestes obscurus", "Myadestes palmeri", "Copsychus malabaricus",
    "Euodice cantans", "Padda oryzivora", "Lonchura atricapilla", "Amandava amandava",
    "Glaucestrilda caerulescens", "Estrilda astrild", "Melamprosops phaeosoma",
    "Oreomystis bairdi", "Paroreomyza maculata", "Paroreomyza flammea", "Paroreomyza montana",
    "Loxioides bailleui", "Telespiza cantans", "Telespiza ultima", "Chloridops kona",
    "Rhodacanthis flaviceps", "Rhodacanthis palmeri", "Ciridops anna", "Palmeria dolei",
    "Himatione fraithii", "Himatione sanguinea", "Drepanis coccinea", "Drepanis pacifica",
    "Drepanis funerea", "Psittirostra psittacea", "Dysmorodrepanis munroi",
    "Pseudonestor xanthophrys", "Hemignathus hanapepe", "Hemignathus lucidus",
    "Hemignathus affinis", "Hemignathus wilsoni", "Akialoa obscura", "Akialoa stejnegeri",
    "Akialoa ellisiana", "Akialoa lanaiensis", "Magumma parva", "Chlorodrepanis virens",
    "Chlorodrepanis flava", "Chlorodrepanis stejnegeri", "Viridonia sagittirostris",
    "Loxops mana", "Loxops caeruleirostris", "Loxops wolstenholmei", "Loxops ochraceus",
    "Loxops coccineus", "Crithagra mozambica", "Serinus canaria", "Paroaria coronata",
    "Paroaria capitata", "Sicalis flaveola", "Coturnix japonica",
}

# The ABA list prints "Clements name (AOS name)" where the two authorities differ.
# Display the Clements/eBird name (it matches the species concept) and keep the
# AOS form as a searchable alias.
NAME_FIXES = {
    "Erckel's Spurfowl (Francolin)": ("Erckel's Spurfowl", ["Erckel's Francolin"]),
    "Common Wood-Pigeon (Wood Pigeon)": ("Common Wood-Pigeon", ["Wood Pigeon"]),
    "Pacific (Fork-tailed) Swift": ("Pacific Swift", ["Fork-tailed Swift"]),
    "Antillean Palm Swift (Palm-Swift)": ("Antillean Palm Swift", ["Antillean Palm-Swift"]),
    "Eurasian (Common) Moorhen": ("Eurasian Moorhen", ["Common Moorhen"]),
    "Gray-headed (Purple) Swamphen": ("Gray-headed Swamphen", ["Purple Swamphen"]),
    "Eurasian Whimbrel (Whimbrel)": ("Eurasian Whimbrel", ["Whimbrel"]),
    "Atlantic Yellow-nosed (Yellow-nosed) Albatross": ("Atlantic Yellow-nosed Albatross", ["Yellow-nosed Albatross"]),
    "Wandering Albatross (sp.)": ("Wandering Albatross", []),
    "Desertas (Fea’s) Petrel": ("Desertas Petrel", ["Fea's Petrel"]),
    "Eurasian (Common) Hoopoe": ("Eurasian Hoopoe", ["Common Hoopoe"]),
    "Chinese Hwamei (Hwamei)": ("Chinese Hwamei", ["Hwamei"]),
    "Rufous-tailed Rock-Thrush (Rock-thrush)": ("Rufous-tailed Rock-Thrush", []),
    "Blue Rock-Thrush (Rock-thrush)": ("Blue Rock-Thrush", []),
    "Northern Yellow (Yellow) Warbler": ("Northern Yellow Warbler", ["Yellow Warbler"]),
    "Mangrove Yellow (Yellow) Warbler": ("Mangrove Yellow Warbler", ["Mangrove Warbler", "Yellow Warbler"]),
}

# Names used in the Sibley Guide 2nd ed. (2014) or common older usage, kept as aliases
# so searching an old name still finds the current species.
OLD_NAMES = {
    "Canada Jay": ["Gray Jay"],
    "Thick-billed Longspur": ["McCown's Longspur"],
    "Short-billed Gull": ["Mew Gull"],
    "Common Gull": ["Mew Gull"],
    "American Goshawk": ["Northern Goshawk"],
    "Western Flycatcher": ["Pacific-slope Flycatcher", "Cordilleran Flycatcher"],
    "Iceland Gull": ["Thayer's Gull", "Kumlien's Gull"],
    "California Scrub-Jay": ["Western Scrub-Jay"],
    "Woodhouse's Scrub-Jay": ["Western Scrub-Jay"],
    "American Herring Gull": ["Herring Gull"],
    "European Herring Gull": ["Herring Gull"],
    "Hudsonian Whimbrel": ["Whimbrel"],
    "Bell's Sparrow": ["Sage Sparrow"],
    "Sagebrush Sparrow": ["Sage Sparrow"],
    "Rock Pigeon": ["Rock Dove"],
    "Dusky Grouse": ["Blue Grouse"],
    "Sooty Grouse": ["Blue Grouse"],
    "Long-tailed Duck": ["Oldsquaw"],
    "Nelson's Sparrow": ["Sharp-tailed Sparrow"],
    "Saltmarsh Sparrow": ["Sharp-tailed Sparrow"],
    "Baltimore Oriole": ["Northern Oriole"],
    "Bullock's Oriole": ["Northern Oriole"],
    "Spotted Towhee": ["Rufous-sided Towhee"],
    "Eastern Towhee": ["Rufous-sided Towhee"],
}

# Friendly names for genus-level "sp." entries.
GENUS_ALIASES = {
    "Dendrocygna": "whistling-duck", "Cygnus": "swan", "Melanitta": "scoter",
    "Mergus": "merganser", "Aechmophorus": "Western/Clark's Grebe", "Chordeiles": "nighthawk",
    "Limosa": "godwit", "Limnodromus": "dowitcher", "Phalaropus": "phalarope",
    "Stercorarius": "jaeger/skua", "Uria": "murre", "Gavia": "loon", "Megascops": "screech-owl",
    "Sphyrapicus": "sapsucker", "Contopus": "pewee", "Tyrannus": "kingbird",
    "Vireo": "vireo", "Corvus": "crow/raven", "Poecile": "chickadee", "Baeolophus": "titmouse",
    "Regulus": "kinglet", "Sitta": "nuthatch", "Polioptila": "gnatcatcher",
    "Toxostoma": "thrasher", "Anthus": "pipit", "Loxia": "crossbill",
    "Leucosticte": "rosy-finch", "Calcarius": "longspur", "Sturnella": "meadowlark",
    "Icterus": "oriole", "Quiscalus": "grackle", "Molothrus": "cowbird", "Pipilo": "towhee",
    "Melozone": "towhee", "Archilochus": "hummingbird", "Selasphorus": "hummingbird",
    "Catharus": "thrush", "Empidonax": "empid flycatcher", "Myiarchus": "flycatcher",
    "Spizella": "sparrow", "Buteo": "hawk", "Falco": "falcon", "Aythya": "scaup",
    "Calidris": "sandpiper", "Larus": "gull", "Piranga": "tanager", "Passerina": "bunting",
    "Pheucticus": "grosbeak", "Haemorhous": "finch", "Spinus": "goldfinch/siskin",
    "Setophaga": "warbler", "Geothlypis": "yellowthroat", "Junco": "junco",
    "Zonotrichia": "sparrow", "Melospiza": "sparrow", "Coccyzus": "cuckoo",
    "Antrostomus": "nightjar", "Rallus": "rail", "Tringa": "yellowlegs", "Pluvialis": "plover",
    "Charadrius": "plover", "Numenius": "curlew", "Sterna": "tern", "Thalasseus": "tern",
    "Podiceps": "grebe", "Egretta": "egret/heron", "Ardea": "heron", "Accipiter": "hawk",
    "Bubo": "owl", "Strix": "owl", "Lagopus": "ptarmigan", "Tympanuchus": "prairie-chicken",
    "Callipepla": "quail", "Columbina": "ground dove", "Patagioenas": "pigeon",
    "Puffinus": "shearwater", "Ardenna": "shearwater", "Pterodroma": "petrel",
    "Hydrobates": "storm-petrel", "Sula": "booby", "Aphelocoma": "scrub-jay",
    "Tachycineta": "swallow", "Thryomanes": "wren", "Troglodytes": "wren",
    "Cistothorus": "wren", "Vermivora": "warbler", "Leiothlypis": "warbler",
    "Cardellina": "warbler", "Oreothlypis": "warbler", "Picoides": "woodpecker",
    "Dryobates": "woodpecker", "Melanerpes": "woodpecker", "Colaptes": "flicker",
    "Chaetura": "swift", "Euphagus": "blackbird", "Agelaius": "blackbird",
    "Ammospiza": "sparrow", "Peucaea": "sparrow", "Passerculus": "sparrow",
    "Artemisiospiza": "sparrow", "Bucephala": "goldeneye/bufflehead", "Anser": "goose",
    "Branta": "goose", "Spatula": "teal/shoveler", "Mareca": "wigeon/gadwall", "Anas": "duck",
}

# Group "sp." entries (eBird calls these "spuhs") for birds you can only narrow
# to a broad group. (key, display name, scientific label, family it follows, note)
GROUP_SPUHS = [
    ("goose", "goose sp.", "Anserinae sp.", "Anatidae", "Any goose"),
    ("duck", "duck sp.", "Anatidae sp.", "Anatidae", "Any duck"),
    ("dabbling-duck", "dabbling duck sp.", "Anatinae sp. (dabbling)", "Anatidae", "Mallard, teal, wigeon, pintail, shoveler, gadwall and kin"),
    ("teal", "teal sp.", "Spatula/Anas sp.", "Anatidae", "Green-winged, Blue-winged or Cinnamon Teal"),
    ("scaup", "scaup sp.", "Aythya marila/affinis", "Anatidae", "Greater/Lesser Scaup"),
    ("goldeneye", "goldeneye sp.", "Bucephala clangula/islandica", "Anatidae", "Common/Barrow's Goldeneye"),
    ("diving-duck", "diving duck sp.", "Aythyini sp.", "Anatidae", "Scaup, Redhead, Canvasback, Ring-necked Duck and kin"),
    ("merganser", "merganser sp.", "Mergus/Lophodytes sp.", "Anatidae", "Any merganser"),
    ("grebe", "grebe sp.", "Podicipedidae sp.", "Podicipedidae", "Any grebe"),
    ("pigeon-dove", "pigeon/dove sp.", "Columbidae sp.", "Columbidae", "Any pigeon or dove"),
    ("nightjar", "nightjar sp.", "Caprimulgidae sp.", "Caprimulgidae", "Any nighthawk, poorwill or whip-poor-will"),
    ("swift", "swift sp.", "Apodidae sp.", "Apodidae", "Any swift"),
    ("hummingbird", "hummingbird sp.", "Trochilidae sp.", "Trochilidae", "Any hummingbird"),
    ("rail", "rail/crake sp.", "Rallidae sp.", "Rallidae", "Any rail or crake"),
    ("plover", "plover sp.", "Charadriidae sp.", "Charadriidae", "Any plover"),
    ("peep", "peep sp.", "Calidris sp. (peep)", "Scolopacidae", "Small Calidris sandpipers: Least, Semipalmated, Western and kin"),
    ("yellowlegs", "yellowlegs sp.", "Tringa melanoleuca/flavipes", "Scolopacidae", "Greater/Lesser Yellowlegs"),
    ("small-shorebird", "small shorebird sp.", "Charadriiformes sp. (small)", "Scolopacidae", "Any small shorebird"),
    ("shorebird", "shorebird sp.", "Charadriiformes sp.", "Scolopacidae", "Any shorebird"),
    ("jaeger", "jaeger sp.", "Stercorarius sp. (jaeger)", "Stercorariidae", "Pomarine, Parasitic or Long-tailed Jaeger"),
    ("alcid", "alcid sp.", "Alcidae sp.", "Alcidae", "Any auk, murre, murrelet, auklet or puffin"),
    ("gull", "gull sp.", "Laridae sp. (gull)", "Laridae", "Any gull"),
    ("large-gull", "large gull sp.", "Larus sp. (large)", "Laridae", "Herring-type and other large gulls"),
    ("tern", "tern sp.", "Sterninae sp.", "Laridae", "Any tern"),
    ("storm-petrel", "storm-petrel sp.", "Hydrobatidae/Oceanitidae sp.", "Hydrobatidae", "Any storm-petrel"),
    ("shearwater", "shearwater sp.", "Procellariidae sp. (shearwater)", "Procellariidae", "Any shearwater"),
    ("cormorant", "cormorant sp.", "Phalacrocoracidae sp.", "Phalacrocoracidae", "Any cormorant"),
    ("heron", "heron/egret sp.", "Ardeidae sp.", "Ardeidae", "Any heron, egret or bittern"),
    ("vulture", "vulture sp.", "Cathartidae sp.", "Cathartidae", "Black/Turkey Vulture"),
    ("accipiter", "accipiter sp.", "Accipiter/Astur sp.", "Accipitridae", "Sharp-shinned/Cooper's Hawk or goshawk"),
    ("eagle", "eagle sp.", "Accipitridae sp. (eagle)", "Accipitridae", "Bald/Golden Eagle"),
    ("hawk", "hawk sp.", "Accipitridae sp.", "Accipitridae", "Any hawk"),
    ("raptor", "raptor sp.", "Accipitriformes/Falconiformes sp.", "Accipitridae", "Any diurnal raptor"),
    ("owl", "owl sp.", "Strigiformes sp.", "Strigidae", "Any owl"),
    ("woodpecker", "woodpecker sp.", "Picidae sp.", "Picidae", "Any woodpecker"),
    ("large-falcon", "large falcon sp.", "Falco sp. (large)", "Falconidae", "Peregrine, Prairie, Gyrfalcon"),
    ("falcon", "falcon sp.", "Falco sp.", "Falconidae", "Any falcon"),
    ("parrot", "parakeet/parrot sp.", "Psittaciformes sp.", "Psittacidae", "Any parakeet or parrot"),
    ("flycatcher", "flycatcher sp.", "Tyrannidae sp.", "Tyrannidae", "Any tyrant flycatcher"),
    ("swallow", "swallow sp.", "Hirundinidae sp.", "Hirundinidae", "Any swallow or martin"),
    ("wren", "wren sp.", "Troglodytidae sp.", "Troglodytidae", "Any wren"),
    ("thrush", "thrush sp.", "Turdidae sp.", "Turdidae", "Any thrush"),
    ("finch", "finch sp.", "Fringillidae sp.", "Fringillidae", "Any finch"),
    ("sparrow", "sparrow sp.", "Passerellidae sp.", "Passerellidae", "Any New World sparrow"),
    ("blackbird", "blackbird sp.", "Icteridae sp.", "Icteridae", "Any blackbird, grackle or cowbird"),
    ("warbler", "warbler sp.", "Parulidae sp.", "Parulidae", "Any wood-warbler"),
    ("passerine", "passerine sp.", "Passeriformes sp.", None, "Any songbird"),
    ("bird", "bird sp.", "Aves sp.", None, "Completely unidentified bird"),
]


def clean_common(raw):
    raw = raw.strip()
    note = ""
    m = re.match(r"^(.*?)\s*\((extinct, \d{4}|\d{4}-\d{4})\)$", raw)
    if m:
        raw, note = m.group(1), m.group(2)
        if note[0].isdigit():
            note = "Former exotic population " + note
        else:
            note = note[0].upper() + note[1:]
    raw = raw.rstrip("*").strip()
    aliases = []
    if raw in NAME_FIXES:
        raw, aliases = NAME_FIXES[raw]
        aliases = list(aliases)
    elif "(" in raw:
        raise SystemExit(f"Unhandled parenthetical name: {raw!r}")
    return raw, aliases, note


def clean_scientific(raw):
    raw = raw.strip()
    aliases = []
    m = re.match(r"^(\S+) (\S+) \((\S+)\)$", raw)
    if m:
        genus, epithet, alt = m.groups()
        raw = f"{genus} {epithet}"
        if alt != "sp.":
            aliases.append(f"{genus} {alt}")
    return raw, aliases


def parse_family(header):
    m = re.match(r"^(.*)\s+\((\w+)\)$", header.strip())
    if not m:
        raise SystemExit(f"Unparseable family header: {header!r}")
    return m.group(1).strip(), m.group(2)


def main():
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    aba_path, county_path = sys.argv[1], sys.argv[2]

    species = []  # dicts in ABA order
    family = None
    provisional = False
    with open(aba_path, encoding="utf-8-sig", newline="") as f:
        rows = list(csv.reader(f))
    for row in rows[1:]:
        row = (row + [""] * 6)[:6]
        head, common, _french, sci, alpha, code = [c.strip() for c in row]
        if head:
            if head.startswith("Provisional List"):
                provisional = True
                family = ("Provisional list: exotics & birds of unknown origin", "")
            elif not provisional:
                family = parse_family(head)
            continue
        if not common or not sci or common.startswith("*"):
            continue
        name, aliases, note = clean_common(common)
        sci_name, sci_aliases = clean_scientific(sci)
        if provisional:
            note = "ABA provisional list (not yet established / origin uncertain)"
        species.append({
            "common": name, "sci": sci_name,
            "aliases": aliases + OLD_NAMES.get(name, []) + sci_aliases,
            "alpha": alpha, "aba": code, "fam_common": family[0], "fam_sci": family[1],
            "provisional": provisional, "note": note,
        })

    # Drop provisional duplicates of species already on the main list.
    main_sci = {s["sci"] for s in species if not s["provisional"]}
    species = [s for s in species if not (s["provisional"] and s["sci"] in main_sci)]

    missing_hawaii = HAWAII_ONLY - {s["sci"] for s in species}
    if missing_hawaii:
        raise SystemExit(f"Hawaii-only names not on list: {sorted(missing_hawaii)}")
    for name in list(OLD_NAMES):
        if name not in {s["common"] for s in species}:
            raise SystemExit(f"Old-name target not on list: {name}")

    out = []  # (key, order, kind, common, sci, aliases, alpha, famCommon, famSci, aba, hawaii, note)
    genus_members = defaultdict(list)
    family_last = OrderedDict()
    for i, s in enumerate(species, start=1):
        order = i * 100
        s["order"] = order
        kind = "P" if s["provisional"] else "S"
        hawaii = s["sci"] in HAWAII_ONLY
        out.append([f"sp:{s['sci']}", order, kind, s["common"], s["sci"], "|".join(s["aliases"]),
                    s["alpha"], s["fam_common"], s["fam_sci"], s["aba"], "1" if hawaii else "",
                    s["note"]])
        if s["provisional"]:
            continue
        family_last[s["fam_sci"]] = (order, s["fam_common"])
        extinct = s["aba"] == "6"
        if not extinct and not hawaii:
            genus_members[s["sci"].split()[0]].append(s)

    # Genus "sp." entries for every genus with 2+ living mainland species.
    for genus, members in genus_members.items():
        if len(members) < 2:
            continue
        last = members[-1]
        names = ", ".join(m["common"] for m in members[:6]) + (", ..." if len(members) > 6 else "")
        friendly = GENUS_ALIASES.get(genus)
        aliases = [friendly] if friendly else []
        out.append([f"genus:{genus}", last["order"] + 50, "G", f"{genus} sp.", f"{genus} sp.",
                    "|".join(aliases), "", last["fam_common"], last["fam_sci"], "", "",
                    f"Unidentified {genus}: {names}"])

    # Group "sp." entries after the last species of their family.
    end_order = (len(species) + 1) * 100
    offsets = defaultdict(int)
    for key, name, sci, fam, note in GROUP_SPUHS:
        if fam is None:
            order, fam_common, fam_sci = end_order, "Unidentified birds", ""
            end_order += 1
        else:
            if fam not in family_last:
                raise SystemExit(f"Unknown family for group spuh: {fam}")
            last_order, fam_common = family_last[fam]
            order = last_order + 60 + offsets[fam]
            offsets[fam] += 1
            fam_sci = fam
        out.append([f"group:{key}", order, "X", name, sci, "", "", fam_common, fam_sci, "", "", note])

    # Provisional exotics go after everything else.
    for row in out:
        if row[2] == "P":
            row[1] += 10_000_000

    out.sort(key=lambda r: r[1])
    keys = [r[0] for r in out]
    assert len(keys) == len(set(keys)), "duplicate keys"

    ASSETS.mkdir(parents=True, exist_ok=True)
    header = ["key", "order", "kind", "common", "scientific", "aliases", "alpha", "familyCommon",
              "familyScientific", "abaCode", "hawaiiOnly", "note"]
    with open(ASSETS / "taxonomy.tsv", "w", encoding="utf-8", newline="\n") as f:
        f.write("\t".join(header) + "\n")
        for r in out:
            f.write("\t".join(str(c).replace("\t", " ") for c in r) + "\n")

    # Counties: strip the legal suffix so "Travis County" is stored as "Travis".
    suffixes = [" City and Borough", " Census Area", " Municipality", " Municipio", " Borough", " County",
                " Parish", " Planning Region"]
    counties = []
    with open(county_path, encoding="utf-8-sig") as f:
        for line in f.readlines()[1:]:
            parts = line.rstrip("\n").split("|")
            state, name = parts[0], parts[4]
            for suf in suffixes:
                if name.endswith(suf):
                    name = name[: -len(suf)]
                    break
            else:
                if name.endswith(" city"):
                    name = name[: -len(" city")] + " City"
            counties.append((state, name))
    counties = sorted(set(counties))
    with open(ASSETS / "counties.tsv", "w", encoding="utf-8", newline="\n") as f:
        for state, name in counties:
            f.write(f"{state}\t{name}\n")

    kinds = defaultdict(int)
    for r in out:
        kinds[r[2]] += 1
    print(f"taxonomy.tsv: {len(out)} rows {dict(kinds)}; hawaii-only {len(HAWAII_ONLY)}")
    print(f"counties.tsv: {len(counties)} rows")


if __name__ == "__main__":
    main()
