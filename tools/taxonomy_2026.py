"""Applies the 2026 taxonomy changes for North American birds to the bundled data.

Usage:
    python tools/taxonomy_2026.py

The ABA Checklist (v8.19, January 2026) predates the AOS 67th Supplement (October 2026) and
the 2026 eBird/Clements update. Until ABA publishes a checklist with them, run this after
build_taxonomy.py and build_guide.py. It edits, in app/src/main/assets:

  * taxonomy.tsv          - splits, renames, genus changes and the new wren/nuthatch order
  * guide/extra.tsv       - links for the new species (the parent's, until eBird/iNat ones exist)
  * guide/regions.tsv     - re-indexed; the parent's state records divided between daughters
  * guide/wiki.fmw        - re-indexed; new species share the parent's Wikipedia text

Keys stay stable: a species keeps its "sp:Genus species" key when only its genus changes
(Pacific and Winter Wren), so lists, backups and the desktop page keep working. Existing
records of a split species are moved by the app (data/TaxonomySplits.kt), not here.

Names follow eBird/Clements as the rest of the list does; AOS spellings are search aliases.
Running it twice changes nothing.
"""

import json
import struct
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"
GUIDE = ASSETS / "guide"
WIKI_BLOCK = 32

HEADER = ["key", "order", "kind", "common", "scientific", "aliases", "alpha", "familyCommon",
          "familyScientific", "abaCode", "hawaiiOnly", "note"]

# key -> fields to change on an existing row
UPDATES = {
    # Willet split: the eastern bird keeps Tringa semipalmata.
    "sp:Tringa semipalmata": dict(common="Saltmarsh Willet", aliases="Willet|Eastern Willet", alpha="SAWI"),
    # Marsh Wren split: the eastern bird keeps Cistothorus palustris. AOS hyphenates "Marsh-Wren".
    "sp:Cistothorus palustris": dict(common="Eastern Marsh Wren", aliases="Marsh Wren|Eastern Marsh-Wren",
                                     alpha="EMWR", order=82700),
    # Great Egret split (AOS): Ardea alba is now the Old World bird, casual in the Aleutians.
    "sp:Ardea alba": dict(common="Great White Egret", aliases="Great Egret", alpha="GWEG", abaCode="",
                          order=51520),
    "sp:Mitrephanes phaeocercus": dict(common="Tawny Tufted-Flycatcher", aliases="Tufted Flycatcher", alpha="TTFL"),
    "sp:Turdus plumbeus": dict(common="Western Red-legged Thrush", aliases="Red-legged Thrush", alpha="WRLT"),
    "sp:Myioborus pictus": dict(common="Painted Whitestart", aliases="Painted Redstart", alpha="PAWH"),
    "sp:Myioborus miniatus": dict(common="Slate-throated Whitestart", aliases="Slate-throated Redstart", alpha="STWH"),
    "genus:Myioborus": dict(aliases="whitestart|redstart",
                            note="Unidentified Myioborus: Painted Whitestart, Slate-throated Whitestart"),
    # Pacific and Winter Wren move to Nannus (keys unchanged).
    "sp:Troglodytes pacificus": dict(scientific="Nannus pacificus", aliases="Troglodytes pacificus", order=82450),
    "sp:Troglodytes hiemalis": dict(scientific="Nannus hiemalis", aliases="Troglodytes hiemalis", order=82500),
    "genus:Troglodytes": dict(order=82950, note="Unidentified Troglodytes or Nannus: Northern House Wren, Pacific Wren, Winter Wren"),
    "genus:Cistothorus": dict(order=82860, note="Unidentified Cistothorus: Western Marsh Wren, Eastern Marsh Wren, Sedge Wren"),
    "genus:Tringa": dict(note="Unidentified Tringa: Green Sandpiper, Solitary Sandpiper, Gray-tailed Tattler, Wandering Tattler, "
                              "Lesser Yellowlegs, Prairie Willet, ..."),
    "genus:Ardea": dict(note="Unidentified Ardea: American Egret, Great White Egret, Medium Egret, Western Cattle-Egret, "
                             "Eastern Cattle-Egret, Gray Heron, Great Blue Heron"),
    # AOS 2026 linear sequence for wrens, nuthatches and gnatcatchers.
    "sp:Troglodytes aedon": dict(order=82900),
    "sp:Cistothorus stellaris": dict(order=82800),
    "sp:Sitta carolinensis": dict(order=81000),
    "sp:Sitta pygmaea": dict(order=81100),
    "sp:Sitta pusilla": dict(order=81200),
    "sp:Sitta canadensis": dict(order=81300),
    "sp:Polioptila caerulea": dict(order=81500),
    "sp:Polioptila nigriceps": dict(order=81600),
    "sp:Polioptila melanura": dict(order=81700),
    "sp:Polioptila californica": dict(order=81800),
}

# New rows: (key, parent key for links/text, fields)
ADDITIONS = [
    ("sp:Tringa inornata", "sp:Tringa semipalmata",
     dict(order=29550, kind="S", common="Prairie Willet", scientific="Tringa inornata", aliases="Willet|Western Willet",
          alpha="PRWI", abaCode="1")),
    ("group:willet", None,
     dict(order=29650, kind="X", common="Prairie/Saltmarsh Willet", scientific="Tringa inornata/semipalmata",
          note="A willet you couldn't tell to species. Saltmarsh Willets leave North America from November "
               "to February, so a winter willet is a Prairie Willet.")),
    ("sp:Ardea egretta", "sp:Ardea alba",
     dict(order=51450, kind="S", common="American Egret", scientific="Ardea egretta",
          aliases="Great Egret|American Great Egret", alpha="AMEG", abaCode="1")),
    ("sp:Cistothorus paludicola", "sp:Cistothorus palustris",
     dict(order=82600, kind="S", common="Western Marsh Wren", scientific="Cistothorus paludicola",
          aliases="Marsh Wren|Western Marsh-Wren", alpha="WMWR", abaCode="1")),
    ("group:marsh-wren", None,
     dict(order=82850, kind="X", common="Eastern/Western Marsh Wren", scientific="Cistothorus palustris/paludicola",
          note="A marsh wren you didn't hear sing. Western's song is a harsh, rattled trill; Eastern's is more "
               "musical and bubbling. Both occur from Wyoming and Nebraska south through central Texas.")),
    ("genus:Nannus", None,
     dict(order=82550, kind="G", common="Nannus sp.", scientific="Nannus sp.", aliases="wren",
          note="Unidentified Nannus: Pacific Wren, Winter Wren")),
]

# How a parent's per-state record counts are divided: state -> (share to new species, share kept).
WILLET_COAST = {"NL", "NS", "NB", "PE", "QC", "ME", "NH", "MA", "RI", "CT", "NY", "NJ", "DE", "MD", "VA",
                "NC", "SC", "GA", "FL", "AL", "MS", "LA", "TX", "DC"}
MARSH_WEST = {"AK", "WA", "OR", "CA", "NV", "ID", "MT", "UT", "AZ", "NM", "BC", "AB", "YT", "NT", "HI"}
MARSH_BOTH = {"WY", "CO", "NE", "KS", "OK", "TX", "SK", "ND", "SD"}


def region_split(key, state):
    """(share for the new species, share left with the parent row)."""
    if key == "sp:Tringa inornata":
        return (0.4, 0.6) if state in WILLET_COAST else (1.0, 0.0)
    if key == "sp:Cistothorus paludicola":
        if state in MARSH_WEST:
            return 1.0, 0.0
        return (0.5, 0.5) if state in MARSH_BOTH else (0.0, 1.0)
    if key == "sp:Ardea egretta":
        return (0.95, 0.05) if state == "AK" else (1.0, 0.0)
    raise KeyError(key)


def read_tsv(path):
    lines = path.read_text(encoding="utf-8").splitlines()
    return lines[0].split("\t"), [dict(zip(HEADER, l.split("\t"))) for l in lines[1:] if l.strip()]


def read_wiki(path):
    data = path.read_bytes()
    assert data[:4] == b"FMW2", "unexpected wiki.fmw format"
    count, block, blocks = struct.unpack(">III", data[4:16])
    entries = []
    for b in range(blocks):
        off, ln = struct.unpack(">II", data[16 + 8 * b: 24 + 8 * b])
        entries += json.loads(zlib.decompress(data[off: off + ln]).decode("utf-8"))
    return entries[:count]


def write_wiki(path, entries):
    blobs = []
    for start in range(0, len(entries), WIKI_BLOCK):
        block = entries[start: start + WIKI_BLOCK]
        blobs.append(zlib.compress(json.dumps(block, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), 9))
    header = b"FMW2" + struct.pack(">III", len(entries), WIKI_BLOCK, len(blobs))
    offset = len(header) + 8 * len(blobs)
    table = b""
    for b in blobs:
        table += struct.pack(">II", offset, len(b))
        offset += len(b)
    path.write_bytes(header + table + b"".join(blobs))


def main():
    _, rows = read_tsv(ASSETS / "taxonomy.tsv")
    old_keys = [r["key"] for r in rows]
    if "sp:Tringa inornata" in old_keys:
        print("2026 changes are already applied.")
        return
    by_key = {r["key"]: r for r in rows}
    for key, fields in UPDATES.items():
        if key not in by_key:
            raise SystemExit(f"Not in taxonomy.tsv: {key}")
        by_key[key].update({k: str(v) for k, v in fields.items()})
    for key, parent, fields in ADDITIONS:
        base = dict(by_key[parent]) if parent else {h: "" for h in HEADER}
        if not parent:
            fam_of = {"group:willet": "sp:Tringa semipalmata", "group:marsh-wren": "sp:Cistothorus palustris",
                      "genus:Nannus": "sp:Troglodytes pacificus"}[key]
            base["familyCommon"] = by_key[fam_of]["familyCommon"]
            base["familyScientific"] = by_key[fam_of]["familyScientific"]
        base.update({"key": key, "alpha": "", "abaCode": "", "hawaiiOnly": "", "note": "", "aliases": ""})
        base.update({k: str(v) for k, v in fields.items()})
        rows.append(base)
        by_key[key] = base
    rows.sort(key=lambda r: int(r["order"]))
    orders = [r["order"] for r in rows]
    assert len(orders) == len(set(orders)), "duplicate sort orders"
    new_keys = [r["key"] for r in rows]
    new_index = {k: i for i, k in enumerate(new_keys)}
    parent_of = {k: p for k, p, _ in ADDITIONS if p}

    # extra.tsv: key-based; new species borrow the parent's eBird code, iNat id and article.
    extra = {}
    for line in (GUIDE / "extra.tsv").read_text(encoding="utf-8").splitlines():
        if line.strip():
            c = line.split("\t")
            extra[c[0]] = c
    with open(GUIDE / "extra.tsv", "w", encoding="utf-8", newline="\n") as f:
        for k in new_keys:
            c = extra.get(k) or ([k] + extra[parent_of[k]][1:] if k in parent_of else [k, "", "", ""])
            f.write("\t".join(c) + "\n")

    # regions.tsv: row indices change; split species divide the parent's counts.
    out = []
    for line in (GUIDE / "regions.tsv").read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        state, rest = line.split("\t", 1)
        counts = {}
        for pair in filter(None, rest.split(",")):
            i, c = pair.split(":")
            counts[old_keys[int(i)]] = int(c)
        for child, parent in parent_of.items():
            if parent in counts:
                give, keep = region_split(child, state)
                total = counts[parent]
                if give > 0:
                    counts[child] = max(1, round(total * give))
                if keep > 0:
                    counts[parent] = max(1, round(total * keep))
                else:
                    del counts[parent]
        items = sorted(((new_index[k], c) for k, c in counts.items()), key=lambda kv: -kv[1])
        out.append(state + "\t" + ",".join(f"{i}:{c}" for i, c in items))
    (GUIDE / "regions.tsv").write_text("\n".join(out) + "\n", encoding="utf-8", newline="\n")

    # wiki.fmw: row-indexed; new species show the parent's article.
    old_wiki = dict(zip(old_keys, read_wiki(GUIDE / "wiki.fmw")))
    write_wiki(GUIDE / "wiki.fmw", [old_wiki.get(k) or old_wiki.get(parent_of.get(k)) for k in new_keys])

    with open(ASSETS / "taxonomy.tsv", "w", encoding="utf-8", newline="\n") as f:
        f.write("\t".join(HEADER) + "\n")
        for r in rows:
            f.write("\t".join(r[h] for h in HEADER) + "\n")
    print(f"Applied 2026 changes: {len(UPDATES)} rows updated, {len(ADDITIONS)} added, {len(rows)} rows in all.")


if __name__ == "__main__":
    main()
