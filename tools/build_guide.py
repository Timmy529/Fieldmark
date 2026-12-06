"""Builds the bundled field-guide data that sits alongside taxonomy.tsv.

Usage:
    python tools/build_guide.py <ebird_taxonomy.csv> <cache_dir>

Run after build_taxonomy.py. Network responses are cached in <cache_dir>, so re-runs are fast.

Outputs (app/src/main/assets/guide):
  * extra.tsv    - taxon key -> eBird species code, iNaturalist taxon id, Wikipedia title
  * regions.tsv  - per state/province: species recorded there (taxonomy row index : iNat count)
  * wiki.fmw     - per-species text from Wikipedia (CC BY-SA): summary, key sections, "did you know"

Sources: eBird/Clements taxonomy (species codes for links), iNaturalist research-grade bird
observations (which species occur in each state), English Wikipedia (text).
"""

import csv
import gzip
import hashlib
import json
import re
import struct
import sys
import time
import urllib.parse
import urllib.request
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"
OUT = ASSETS / "guide"
UA = "Fieldmark/1.1 (personal bird-listing app; offline field-guide build)"

US_STATES = {
    "AL": "Alabama", "AK": "Alaska", "AZ": "Arizona", "AR": "Arkansas", "CA": "California", "CO": "Colorado",
    "CT": "Connecticut", "DE": "Delaware", "DC": "District of Columbia", "FL": "Florida", "GA": "Georgia",
    "HI": "Hawaii", "ID": "Idaho", "IL": "Illinois", "IN": "Indiana", "IA": "Iowa", "KS": "Kansas",
    "KY": "Kentucky", "LA": "Louisiana", "ME": "Maine", "MD": "Maryland", "MA": "Massachusetts",
    "MI": "Michigan", "MN": "Minnesota", "MS": "Mississippi", "MO": "Missouri", "MT": "Montana",
    "NE": "Nebraska", "NV": "Nevada", "NH": "New Hampshire", "NJ": "New Jersey", "NM": "New Mexico",
    "NY": "New York", "NC": "North Carolina", "ND": "North Dakota", "OH": "Ohio", "OK": "Oklahoma",
    "OR": "Oregon", "PA": "Pennsylvania", "RI": "Rhode Island", "SC": "South Carolina", "SD": "South Dakota",
    "TN": "Tennessee", "TX": "Texas", "UT": "Utah", "VT": "Vermont", "VA": "Virginia", "WA": "Washington",
    "WV": "West Virginia", "WI": "Wisconsin", "WY": "Wyoming",
}
PROVINCES = {
    "AB": "Alberta", "BC": "British Columbia", "MB": "Manitoba", "NB": "New Brunswick",
    "NL": "Newfoundland and Labrador", "NS": "Nova Scotia", "NT": "Northwest Territories", "NU": "Nunavut",
    "ON": "Ontario", "PE": "Prince Edward Island", "QC": "Quebec", "SK": "Saskatchewan", "YT": "Yukon",
}
INAT_US, INAT_CANADA = 1, 6712


class Fetcher:
    """GET with an on-disk cache and a minimum interval per host."""

    def __init__(self, cache_dir: Path):
        self.cache = cache_dir
        self.cache.mkdir(parents=True, exist_ok=True)
        self.last = {}

    def json(self, url, min_interval=1.0):
        key = hashlib.sha1(url.encode()).hexdigest()
        path = self.cache / f"{key}.json"
        if path.exists():
            return json.loads(path.read_text(encoding="utf-8"))
        host = urllib.parse.urlparse(url).netloc
        wait = self.last.get(host, 0) + min_interval - time.time()
        if wait > 0:
            time.sleep(wait)
        for attempt in range(8):
            try:
                req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Encoding": "identity"})
                with urllib.request.urlopen(req, timeout=60) as r:
                    data = json.loads(r.read().decode("utf-8"))
                break
            except Exception as e:  # network hiccup or rate limit: back off and retry
                if attempt == 7:
                    raise
                retry_after = getattr(e, "headers", None) and e.headers.get("Retry-After")
                delay = int(retry_after) if retry_after and retry_after.isdigit() else 15 * (attempt + 1)
                print(f"  retry {attempt + 1} in {delay}s for {url[:90]}: {e}", flush=True)
                time.sleep(delay)
        self.last[host] = time.time()
        path.write_text(json.dumps(data), encoding="utf-8")
        return data


def load_taxa():
    rows = []
    with open(ASSETS / "taxonomy.tsv", encoding="utf-8") as f:
        header = f.readline().rstrip("\n").split("\t")
        for line in f:
            c = line.rstrip("\n").split("\t")
            rows.append(dict(zip(header, c)))
    return rows


def norm(s):
    return re.sub(r"[^a-z0-9]+", " ", s.lower().replace("'", "").replace("’", "")).strip()


# ---------------------------------------------------------------- eBird codes

def ebird_codes(taxa, ebird_csv):
    by_sci, by_common = {}, {}
    with open(ebird_csv, encoding="utf-8-sig", newline="") as f:
        for r in csv.DictReader(f):
            by_sci.setdefault(r["SCIENTIFIC_NAME"].lower(), r["SPECIES_CODE"])
            by_common.setdefault(norm(r["COMMON_NAME"]), r["SPECIES_CODE"])
    codes, missing = {}, []
    for t in taxa:
        code = by_sci.get(t["scientific"].lower()) or by_common.get(norm(t["common"]))
        if not code:
            for alias in filter(None, t["aliases"].split("|")):
                code = by_sci.get(alias.lower()) or by_common.get(norm(alias))
                if code:
                    break
        if code:
            codes[t["key"]] = code
        elif t["kind"] in ("S", "P"):
            missing.append(t["common"])
    print(f"eBird codes: {len(codes)} matched; species without a code: {missing[:15]}")
    return codes


# ---------------------------------------------------------------- iNaturalist regions

def inat_regions(fx, taxa):
    sci_index = {t["scientific"].lower(): i for i, t in enumerate(taxa) if t["kind"] in ("S", "P")}
    alias_index = {}
    for i, t in enumerate(taxa):
        if t["kind"] in ("S", "P"):
            for a in filter(None, t["aliases"].split("|")):
                alias_index.setdefault(a.lower(), i)
    common_index = {norm(t["common"]): i for i, t in enumerate(taxa) if t["kind"] in ("S", "P")}
    inat_ids = {}
    regions = {}
    for code, name in list(US_STATES.items()) + list(PROVINCES.items()):
        country = INAT_US if code in US_STATES else INAT_CANADA
        places = fx.json(f"https://api.inaturalist.org/v1/places/autocomplete?q={urllib.parse.quote(name)}&per_page=20")
        place = next((p for p in places["results"] if p.get("admin_level") == 10 and p["name"] == name
                      and country in (p.get("ancestor_place_ids") or [])), None)
        if place is None:
            print(f"  no iNat place for {name}")
            continue
        counts = {}
        page = 1
        while True:
            data = fx.json(
                "https://api.inaturalist.org/v1/observations/species_counts?"
                f"place_id={place['id']}&taxon_id=3&quality_grade=research&per_page=500&page={page}"
            )
            for r in data["results"]:
                tx = r["taxon"]
                if tx.get("rank") != "species":
                    continue
                i = sci_index.get(tx["name"].lower())
                if i is None:
                    i = alias_index.get(tx["name"].lower())
                if i is None and tx.get("preferred_common_name"):
                    i = common_index.get(norm(tx["preferred_common_name"]))
                if i is None:
                    continue
                counts[i] = counts.get(i, 0) + r["count"]
                inat_ids.setdefault(taxa[i]["key"], tx["id"])
            if page * 500 >= data["total_results"]:
                break
            page += 1
        regions[code] = counts
        print(f"  {code}: {len(counts)} species", flush=True)
    return regions, inat_ids


def inat_fill_ids(fx, taxa, inat_ids):
    missing = [t for t in taxa if t["kind"] in ("S", "P") and t["key"] not in inat_ids and t["abaCode"] != "6"]
    print(f"Looking up {len(missing)} more iNat taxon ids", flush=True)
    for t in missing:
        q = urllib.parse.quote(t["scientific"])
        data = fx.json(f"https://api.inaturalist.org/v1/taxa?q={q}&rank=species&per_page=5")
        for r in data["results"]:
            if r["name"].lower() == t["scientific"].lower():
                inat_ids[t["key"]] = r["id"]
                break


# ---------------------------------------------------------------- Wikipedia

SECTION_RULES = [
    ("Identification", re.compile(r"descript|identif|appearance|plumage|morpholog|characteristics", re.I), 650),
    ("Voice", re.compile(r"vocal|voice|song|call|sound", re.I), 480),
    ("Behavior & diet", re.compile(r"behavio|ecology|feeding|diet|food|foraging", re.I), 520),
    ("Nesting", re.compile(r"breed|nest|reproduc", re.I), 450),
    ("Range & habitat", re.compile(r"distribution|habitat|range|migration", re.I), 450),
    ("Status", re.compile(r"conservation|status", re.I), 320),
]
FACT_WORDS = re.compile(
    r"\b(oldest|record|largest|smallest|longest|fastest|heaviest|only|unique|mimic|imitat|named after|"
    r"state bird|national bird|provincial bird|folklore|legend|million|thousand|kilomet|miles|"
    r"nocturnal|cache|caches|tool|brood parasit|cooperative|monogam|polygyn|lek|dive|dives|hover|"
    r"migrat|nonstop|altitude|lifespan|live up to|years old|banded|ringed|unusual|remarkabl|"
    r"famous|symbol|mascot|first described|Audubon|Linnaeus)\b",
    re.I,
)


def clean(text):
    text = re.sub(r"\s*\([^()]*(?:/[^()]*/|listen|pronounc)[^()]*\)", "", text)  # pronunciation guides
    text = re.sub(r"\s+([,.;:])", r"\1", text)
    text = re.sub(r"[ \t]+", " ", text)
    return text.strip()


def sentences(text):
    return [s.strip() for s in re.split(r"(?<=[.!?])\s+(?=[A-Z\"(])", text) if s.strip()]


def cap(text, limit):
    out = ""
    for s in sentences(text):
        if out and len(out) + 1 + len(s) > limit:
            break
        out = (out + " " + s).strip()
        if len(out) >= limit:
            break
    return out


def split_sections(extract):
    parts = re.split(r"\n(=+)\s*(.+?)\s*\1\n", "\n" + extract)
    return parts[0], [(parts[i + 1], parts[i + 2]) for i in range(1, len(parts) - 2, 3)]


def wiki_entry(title, url, extract, is_genus):
    lead, sections = split_sections(extract)
    paras = [clean(p) for p in lead.split("\n") if len(p.strip()) > 40]
    about = cap(" ".join(paras[:3]), 700 if not is_genus else 500)
    if not about:
        return None
    out = {"t": title, "u": url, "a": about, "s": [], "f": []}
    if is_genus:
        return out
    used = set()
    for label, rx, limit in SECTION_RULES:
        for heading, body in sections:
            if heading in used or not rx.search(heading):
                continue
            text = cap(clean(" ".join(p for p in body.split("\n") if len(p.strip()) > 40)), limit)
            if len(text) > 60:
                out["s"].append([label, text])
                used.add(heading)
                break
    # "Did you know?": verbatim sentences with a fact-like hook, from anywhere but the summary.
    seen = set(sentences(about))
    candidates = []
    for heading, body in sections:
        if re.search(r"references|external|further|see also|notes|bibliograph|taxonom|systemat|subspecies", heading, re.I):
            continue
        for s in sentences(clean(" ".join(body.split("\n")))):
            if s in seen or not (70 <= len(s) <= 240) or not FACT_WORDS.search(s):
                continue
            if re.search(r"[\[\]{}=]|\bet al\b|\bfig\b|^\W|^(However|Also|Thus|This|These|They|It is also)\b", s):
                continue
            score = len(FACT_WORDS.findall(s)) * 10 + (5 if re.search(r"\d", s) else 0) - abs(len(s) - 150) / 30
            candidates.append((score, s))
    candidates.sort(key=lambda x: -x[0])
    for _, s in candidates:
        if len(out["f"]) == 2:
            break
        if all(s[:40] != f[:40] for f in out["f"]):
            out["f"].append(s)
    return out


def wikipedia(fx, taxa):
    """Fetches article wikitext 50 pages per request, staying inside Wikipedia's anonymous rate limit."""
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    import wikitext

    targets = []  # (row index, query title, is_genus)
    for i, t in enumerate(taxa):
        if t["kind"] in ("S", "P"):
            targets.append((i, t["scientific"], False))
        elif t["kind"] == "G":
            targets.append((i, t["scientific"].replace(" sp.", ""), True))
    entries, titles = {}, {}
    base = ("https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2"
            "&prop=revisions|info|pageprops&rvprop=content&rvslots=main&inprop=url&redirects=1&titles=")
    for start in range(0, len(targets), 50):
        batch = targets[start:start + 50]
        url = base + urllib.parse.quote("|".join(q for _, q, _ in batch))
        mapping, pages = {}, {}
        extra = ""
        while True:
            data = fx.json(url + extra, min_interval=7.0)
            qd = data.get("query", {})
            for n in qd.get("normalized", []):
                mapping[n["from"]] = n["to"]
            for r in qd.get("redirects", []):
                mapping[r["from"]] = r["to"]
            for pg in qd.get("pages", []):
                if pg.get("revisions") or pg["title"] not in pages:
                    pages[pg["title"]] = pg
            cont = data.get("continue")
            if not cont:
                break
            extra = "".join(f"&{k}={urllib.parse.quote(str(v))}" for k, v in cont.items())
        for i, query, is_genus in batch:
            title = query
            for _ in range(3):
                title = mapping.get(title, title)
            pg = pages.get(title)
            if not pg or pg.get("missing") or "disambiguation" in (pg.get("pageprops") or {}):
                continue
            revs = pg.get("revisions") or []
            if not revs:
                continue
            body = wikitext.to_text(revs[0]["slots"]["main"]["content"])
            head = body[:4000].lower()
            if "bird" not in head and "species" not in head:
                continue
            e = wiki_entry(pg["title"], pg.get("fullurl", ""), body, is_genus)
            if e:
                entries[i] = e
                titles[taxa[i]["key"]] = pg["title"]
        print(f"  wikipedia {min(start + 50, len(targets))}/{len(targets)} ({len(entries)} entries)", flush=True)
    return entries, titles


WIKI_BLOCK = 32  # entries compressed together; neighbours in taxonomic order share a lot of vocabulary


def write_wiki(entries, count):
    """FMW2: header, block table, then zlib-compressed JSON arrays of WIKI_BLOCK entries (null = none)."""
    blobs = []
    for start in range(0, count, WIKI_BLOCK):
        block = [entries.get(i) for i in range(start, min(start + WIKI_BLOCK, count))]
        blobs.append(zlib.compress(json.dumps(block, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), 9))
    header = b"FMW2" + struct.pack(">III", count, WIKI_BLOCK, len(blobs))
    offset = len(header) + 8 * len(blobs)
    table = b""
    for b in blobs:
        table += struct.pack(">II", offset, len(b))
        offset += len(b)
    (OUT / "wiki.fmw").write_bytes(header + table + b"".join(blobs))


def main():
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    fx = Fetcher(Path(sys.argv[2]))
    taxa = load_taxa()
    OUT.mkdir(parents=True, exist_ok=True)

    codes = ebird_codes(taxa, sys.argv[1])
    regions, inat_ids = inat_regions(fx, taxa)
    inat_fill_ids(fx, taxa, inat_ids)
    entries, wiki_titles = wikipedia(fx, taxa)

    with open(OUT / "extra.tsv", "w", encoding="utf-8", newline="\n") as f:
        for t in taxa:
            f.write("\t".join([t["key"], codes.get(t["key"], ""), str(inat_ids.get(t["key"], "")),
                               wiki_titles.get(t["key"], "")]) + "\n")
    with open(OUT / "regions.tsv", "w", encoding="utf-8", newline="\n") as f:
        for code, counts in regions.items():
            items = sorted(counts.items(), key=lambda kv: -kv[1])
            f.write(code + "\t" + ",".join(f"{i}:{c}" for i, c in items) + "\n")
    write_wiki(entries, len(taxa))
    size = (OUT / "wiki.fmw").stat().st_size
    print(f"Done: {len(codes)} eBird codes, {len(inat_ids)} iNat ids, {len(regions)} regions, "
          f"{len(entries)} Wikipedia entries ({size // 1024} KB)")


if __name__ == "__main__":
    main()
