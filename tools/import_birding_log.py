"""Converts a "Birding Log" spreadsheet (and, optionally, an eBird data export) into a file
Fieldmark can import.

Usage:
    python tools/import_birding_log.py "2026 Birding Log (Current).xlsx" --ebird MyEBirdData.csv -o "Fieldmark import.json"

Then on the phone: Your Lists -> Settings -> Restore from a backup -> pick the file -> "Add missing lists".

Spreadsheet layout this understands:
  * One tab per outing, named "<place> MM-DD-YY" (or "<place> MMDD-MMDD" for a multi-day stay, or
    just "<place>"), with columns Bird Name | ID Status | Lifer?. ID Status is Visual (seen),
    Auditory (heard), ID'ed (verified, method not recorded) or Merlin (an unverified Merlin
    Sound ID detection). An optional "Unverified Merlin Detections" column is read too.
  * "Masterlist" tab (Species Name | Family | ID Status | Lifer?): used to fill in seen/heard for
    "ID'ed" birds, and any species with no outing gets an undated "Other sightings" list.
  * "Yard List" tab (Bird Name | Family | Yard First?): becomes one undated "Yard" list.
  * Other summary tabs (e.g. a trip lifer list) are skipped; Fieldmark works lifers out itself.

When the eBird export is given, each outing is paired with its eBird checklist (same or nearby
date, mostly the same birds). The pair becomes ONE Fieldmark list: eBird's time, duration,
coordinates, counts and comments plus the spreadsheet's seen/heard marks. eBird checklists
without a tab are imported as they are, exactly like the app's own eBird import.

Re-running and re-importing is safe: every list gets a stable id (and eBird lists their
submission id), so Fieldmark skips lists it already has, including when you later import a
newer MyEBirdData.csv in the app.

Unverified Merlin detections go in the list's notes, not on the list itself (they weren't
submitted to eBird either). Pass --merlin heard to log them as heard-only birds instead.
"""

import argparse
import csv
import datetime as dt
import difflib
import json
import re
import sys
import unicodedata
import uuid
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"
CUSTOM_BASE_ORDER = 50_000_000
ID_NAMESPACE = uuid.UUID("6f1b8c1e-6a52-4c49-9a8e-6c4f0e1d7a11")

# Spreadsheet spellings that fuzzy matching can't safely guess.
NAME_FIXES = {
    "gold finch": "American Goldfinch",
    "goldfinch": "American Goldfinch",
}


# ---------------------------------------------------------------- names and taxonomy

def normalize(text):
    """Same rules as the app's normalizeForSearch, so custom-entry ids line up."""
    out = []
    for ch in unicodedata.normalize("NFD", text):
        if unicodedata.category(ch) == "Mn" or ch in "'’ʻ":
            continue
        out.append(ch.lower() if ch.isalnum() else " ")
    return re.sub(" +", " ", "".join(out)).strip()


def clean(text):
    return re.sub(r"\s+", " ", (text or "").replace("’", "'")).strip()


LUMPED_2026 = {"Willet": "sp:Tringa semipalmata", "Marsh Wren": "sp:Cistothorus palustris",
               "Great Egret": "sp:Ardea alba"}


class Taxonomy:
    def __init__(self):
        lines = (ASSETS / "taxonomy.tsv").read_text(encoding="utf-8").splitlines()
        header = lines[0].split("\t")
        self.taxa = {}
        for line in lines[1:]:
            r = dict(zip(header, line.split("\t")))
            self.taxa[r["key"]] = r
        self.by_sci = {t["scientific"].lower(): t for t in self.taxa.values()}
        self.by_common = {normalize(t["common"]): t for t in self.taxa.values()}
        self.by_alias = {}
        for t in self.taxa.values():
            for a in filter(None, t["aliases"].split("|")):
                self.by_alias.setdefault(normalize(a), t)
        # Names of species split in 2026 point at the key the old species used, so the app
        # sorts each record into the right daughter by place and season when you restore.
        for name, key in LUMPED_2026.items():
            self.by_alias[normalize(name)] = self.taxa[key]
        self.fuzzy_pool = {}
        for t in self.taxa.values():
            if t["kind"] in ("S", "P"):
                self.fuzzy_pool[normalize(t["common"])] = t
                for a in filter(None, t["aliases"].split("|")):
                    if " " in a and not re.match(r"^[A-Z][a-z]+ [a-z]+$", a):  # skip scientific-name aliases
                        self.fuzzy_pool.setdefault(normalize(a), t)
        self.custom = {}  # id -> custom taxon dict
        self.corrections = {}  # original spreadsheet name -> (resolved common name, how)

    def add_custom(self, cid, common, sci, note, counts):
        if cid not in self.custom:
            self.custom[cid] = {"id": cid, "sortOrder": CUSTOM_BASE_ORDER + 1 + len(self.custom), "commonName": common,
                                "scientificName": sci, "note": note, "countsAsSpecies": counts}
        return cid

    def common_of(self, tid):
        return self.taxa[tid]["common"] if tid in self.taxa else self.custom[tid]["commonName"]

    def sci_of(self, tid):
        return self.taxa[tid]["scientific"] if tid in self.taxa else self.custom[tid]["scientificName"]

    def counts(self, tid):
        return self.taxa[tid]["kind"] in ("S", "P") if tid in self.taxa else self.custom[tid]["countsAsSpecies"]

    def resolve_ebird(self, common, sci):
        """The app's EbirdImport rules: returns (taxon id, extra description)."""
        sci_l = sci.lower()
        special = "/" in common or " x " in common or " x " in sci_l or "domestic" in common.lower() or " sp." in sci_l
        t = self.by_sci.get(sci_l) if sci_l else None
        if t and t["kind"] != "C":
            return t["key"], ""
        t = self.by_common.get(normalize(common))
        if t:
            return t["key"], ""
        words = sci.split()
        if not special and len(words) >= 3:
            t = self.by_sci.get((words[0] + " " + words[1]).lower())
            if t:
                return t["key"], f"Form: {common}"
        t = self.by_alias.get(normalize(common))
        if t:
            return t["key"], ""
        if not special and "(" in common:
            t = self.by_common.get(normalize(common.split("(")[0]))
            if t:
                return t["key"], f"Form: {common}"
        cid = "custom:ebird:" + normalize(sci or common).replace(" ", "-")
        return self.add_custom(cid, common, sci, "Imported from eBird", False), ""

    def resolve_sheet(self, raw):
        """A spreadsheet bird name -> (taxon id, extra description). Typos are matched fuzzily."""
        name = clean(raw)
        key = normalize(name)
        form = ""
        if NAME_FIXES.get(key):
            t = self.by_common[normalize(NAME_FIXES[key])]
            self.corrections[name] = (t["common"], "known spelling")
            return t["key"], ""
        hybrid = " x " in f" {key} " or "hybrid" in key
        if "(" in name and not hybrid:
            base, form = name.split("(", 1)[0].strip(), name.split("(", 1)[1].rstrip(")").strip()
            key = normalize(base)
        t = self.by_common.get(key) or self.by_alias.get(key)
        if t:
            return t["key"], (f"Form: {form}" if form else "")
        if not hybrid and "/" not in name:
            best = difflib.get_close_matches(key, list(self.fuzzy_pool), n=2, cutoff=0.82)
            if best:
                ratio = difflib.SequenceMatcher(None, key, best[0]).ratio()
                second = difflib.SequenceMatcher(None, key, best[1]).ratio() if len(best) > 1 else 0
                if ratio >= 0.86 or ratio - second >= 0.08:
                    t = self.fuzzy_pool[best[0]]
                    self.corrections[name] = (t["common"], f"spelling ({ratio:.0%} match)")
                    return t["key"], (f"Form: {form}" if form else "")
        cid = "custom:sheet:" + normalize(name).replace(" ", "-")
        self.corrections[name] = (name, "no match: added as a custom entry")
        return self.add_custom(cid, name, "", "From the birding log spreadsheet", False), ""


# ---------------------------------------------------------------- spreadsheet

NS = {"m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main",
      "r": "http://schemas.openxmlformats.org/officeDocument/2006/relationships"}


def read_xlsx(path):
    """[(sheet name, [ {column index: text} per row ])] using only the standard library."""
    z = zipfile.ZipFile(path)
    shared = []
    if "xl/sharedStrings.xml" in z.namelist():
        for si in ET.fromstring(z.read("xl/sharedStrings.xml")).findall("m:si", NS):
            shared.append("".join(t.text or "" for t in si.iter("{%s}t" % NS["m"])))
    rels = {r.get("Id"): r.get("Target") for r in ET.fromstring(z.read("xl/_rels/workbook.xml.rels"))}
    sheets = []
    for sh in ET.fromstring(z.read("xl/workbook.xml")).findall("m:sheets/m:sheet", NS):
        target = rels[sh.get("{%s}id" % NS["r"])].lstrip("/")
        target = target if target.startswith("xl/") else "xl/" + target
        rows = []
        for row in ET.fromstring(z.read(target)).findall("m:sheetData/m:row", NS):
            vals = {}
            for c in row.findall("m:c", NS):
                col = 0
                for ch in re.match(r"[A-Z]+", c.get("r")).group():
                    col = col * 26 + ord(ch) - 64
                v = c.find("m:v", NS)
                if c.get("t") == "s" and v is not None:
                    vals[col - 1] = shared[int(v.text)]
                elif c.get("t") == "inlineStr":
                    vals[col - 1] = "".join(x.text or "" for x in c.iter("{%s}t" % NS["m"]))
                elif v is not None:
                    vals[col - 1] = v.text
            rows.append(vals)
        sheets.append((sh.get("name"), rows))
    return sheets


def sheet_dates(name, year):
    """(place, first day, last day) from a tab name; days are None when the name has no date."""
    m = re.search(r"\s*\b(\d{2})-(\d{2})-(\d{2})\s*$", name)
    if m:
        d = dt.date(2000 + int(m.group(3)), int(m.group(1)), int(m.group(2)))
        return name[:m.start()].strip(), d, d
    m = re.search(r"\s*\b(\d{2})(\d{2})-(\d{2})(\d{2})\s*$", name)
    if m:
        a = dt.date(year, int(m.group(1)), int(m.group(2)))
        b = dt.date(year, int(m.group(3)), int(m.group(4)))
        return name[:m.start()].strip(), a, b
    return name.strip(), None, None


class Outing:
    def __init__(self, sheet, place, first, last):
        self.sheet, self.place, self.first, self.last = sheet, place, first, last
        self.birds = []  # (taxon id, status, original name, form note)
        self.merlin = []  # original names of unverified Merlin detections
        self.ebird = None


def parse_workbook(path, tax, merlin_mode):
    sheets = read_xlsx(path)
    year_guess = re.search(r"(20\d{2})", Path(path).name)
    year = int(year_guess.group(1)) if year_guess else dt.date.today().year
    outings, master, yard, skipped = [], {}, [], []
    for name, rows in sheets:
        header = {k: clean(v) for k, v in (rows[0] if rows else {}).items()}
        h0, h1, h2 = header.get(0, "").lower(), header.get(1, "").lower(), header.get(2, "").lower()
        body = [r for r in rows[1:] if clean(r.get(0))]
        if h0 in ("bird name", "species name", "species") and h1 == "id status":
            place, first, last = sheet_dates(name, year)
            o = Outing(name, place, first, last)
            merlin_col = next((k for k, v in header.items() if "merlin" in v.lower()), None)
            for r in body:
                status = clean(r.get(1)).lower()
                if status == "merlin":
                    o.merlin.append(clean(r[0]))
                    continue
                tid, form = tax.resolve_sheet(r[0])
                o.birds.append((tid, status, clean(r[0]), form))
            if merlin_col is not None:
                o.merlin += [clean(r[merlin_col]) for r in rows[1:] if clean(r.get(merlin_col))]
            if merlin_mode == "heard":
                for m in o.merlin:
                    tid, form = tax.resolve_sheet(m)
                    o.birds.append((tid, "merlin", m, form))
                o.merlin = []
            outings.append(o)
        elif "id status" in h2 and h1 == "family":
            for r in body:
                tid, _ = tax.resolve_sheet(r[0])
                master[tid] = clean(r.get(2)).lower()
        elif h2.startswith("yard"):
            for r in body:
                tid, form = tax.resolve_sheet(r[0])
                yard.append((tid, clean(r.get(2)).upper() == "Y", form))
        else:
            skipped.append(name)
    # Tabs without a date sit between dated tabs; assume they fall in that window.
    for i, o in enumerate(outings):
        if o.first is None:
            before = next((p.last for p in reversed(outings[:i]) if p.last), None)
            after = next((p.first for p in outings[i + 1:] if p.first), None)
            o.first, o.last = before or after, after or before
            o.undated = True
        else:
            o.undated = False
    return outings, master, yard, skipped


# ---------------------------------------------------------------- eBird

class EbirdList:
    def __init__(self, sub, rows):
        self.sub, self.rows = sub, rows
        f = rows[0]
        self.date = dt.date.fromisoformat(f["Date"]) if f.get("Date") else None
        self.location = re.sub(r"\s*\(please consider using more specific location/hotspot\)", "", clean(f.get("Location")), flags=re.I)
        self.taxa = []


def parse_ebird(path, tax):
    with open(path, encoding="utf-8-sig", newline="") as fh:
        rows = [{k: (v or "").strip() for k, v in r.items() if k} for r in csv.DictReader(fh)]
    if not rows or "Submission ID" not in rows[0]:
        raise SystemExit(f"{path} doesn't look like an eBird 'Download My Data' export.")
    groups = {}
    for r in rows:
        if r.get("Submission ID"):
            groups.setdefault(r["Submission ID"], []).append(r)
    lists = []
    for sub, rs in groups.items():
        e = EbirdList(sub, rs)
        for r in rs:
            tid, extra = tax.resolve_ebird(r.get("Common Name", ""), r.get("Scientific Name", ""))
            r["_taxon"], r["_extra"] = tid, extra
            if tid not in e.taxa:
                e.taxa.append(tid)
        lists.append(e)
    lists.sort(key=lambda e: (e.date or dt.date.max, e.rows[0].get("Time", "")))
    return lists


def slash_parts(common):
    """'Glossy/White-faced Ibis' -> {'glossy ibis', 'white faced ibis'}."""
    if "/" not in common:
        return set()
    parts = [p.strip() for p in re.sub(r"\(.*?\)", "", common).split("/")]
    last_word = parts[-1].split()[-1] if parts[-1].split() else ""
    return {normalize(p if " " in p or p == parts[-1] else f"{p} {last_word}") for p in parts}


def pair(outings, ebird, tax):
    """Greedy best-first pairing of spreadsheet outings with eBird checklists."""
    candidates = []
    for o in outings:
        if o.first is None:
            continue
        s = {b[0] for b in o.birds}
        for e in ebird:
            if e.date is None or not (o.first - dt.timedelta(days=3) <= e.date <= o.last + dt.timedelta(days=3)):
                continue
            ev = set(e.taxa)
            common = len(s & ev)
            if not ev or common < min(3, len(ev)):
                continue
            dice = 2 * common / (len(s) + len(ev))
            contained = common / len(ev)
            if contained < 0.6:
                continue
            in_range = o.first <= e.date <= o.last
            place = place_similarity(o.place, e.location)
            candidates.append((dice + (0.25 if in_range else 0) + 0.15 * place, o, e))
    candidates.sort(key=lambda c: -c[0])
    used = set()
    for score, o, e in candidates:
        if o.ebird is None and e.sub not in used:
            o.ebird = e
            used.add(e.sub)


def place_similarity(a, b):
    ta = set(normalize(a).split()) - {"the", "of", "co", "area"}
    tb = set(normalize(b).split()) - {"the", "of", "co", "area"}
    if not ta or not tb:
        return 0.0
    hits = sum(1 for x in ta if any(y.startswith(x) or x.startswith(y) for y in tb if min(len(x), len(y)) >= 2))
    return hits / len(ta)


# ---------------------------------------------------------------- building lists

def seen_heard(status, tid, master):
    if status == "visual":
        return True, False
    if status == "auditory":
        return False, True
    if status == "merlin":
        return False, True
    m = master.get(tid)  # "ID'ed": verified, method not written down; use the Masterlist's call
    if m == "visual":
        return True, False
    if m == "auditory":
        return False, True
    return False, False


def ebird_minutes(text):
    try:
        t = dt.datetime.strptime(text.strip().upper(), "%I:%M %p")
        return t.hour * 60 + t.minute
    except ValueError:
        return None


def int_or_none(text):
    try:
        return int(text)
    except (TypeError, ValueError):
        return None


def float_or_none(text):
    try:
        return float(text)
    except (TypeError, ValueError):
        return None


def stable_uuid(key):
    return uuid.uuid5(ID_NAMESPACE, key).hex


def epoch_day(d):
    return (d - dt.date(1970, 1, 1)).days if d else None


def ebird_checklist(e, tax):
    """The list exactly as the app's eBird import would build it."""
    f = e.rows[0]
    protocol = f.get("Protocol", "")
    effort = [p for p in [
        protocol.removeprefix("eBird - ").split(" Count")[0].strip() if protocol else "",
        f"{float(f['Distance Traveled (km)']):.1f} km" if float_or_none(f.get("Distance Traveled (km)")) is not None else "",
        f"{f['Number of Observers']} observers" if (int_or_none(f.get("Number of Observers")) or 0) > 1 else "",
    ] if p]
    notes = "\n".join(p for p in [f.get("Checklist Comments", ""),
                                  f"Imported from eBird ({e.sub}" + (f" · {', '.join(effort)}" if effort else "") + ")"] if p)
    state = f.get("State/Province", "")
    obs = {}
    for r in e.rows:
        tid = r["_taxon"]
        desc = "\n".join(p for p in [r.get("Observation Details", ""), r["_extra"],
                                     f"Breeding code: {r['Breeding Code']}" if r.get("Breeding Code") else "",
                                     f"Macaulay Library: {r['ML Catalog Numbers']}" if r.get("ML Catalog Numbers") else ""] if p)
        count = int_or_none(r.get("Count"))
        if tid in obs:  # same species twice (two forms): combine like the app does
            o = obs[tid]
            o["count"] = None if o["count"] is None or count is None else o["count"] + count
            o["description"] = "\n".join(p for p in [o["description"], desc] if p)
        else:
            obs[tid] = {"taxonId": tid, "count": count, "seen": False, "heard": False, "description": desc}
    return {
        "uuid": stable_uuid("ebird:" + e.sub),
        "externalId": "ebird:" + e.sub,
        "dateEpochDay": epoch_day(e.date),
        "startMinuteOfDay": ebird_minutes(f.get("Time", "")),
        "locationName": e.location,
        "county": f.get("County", ""),
        "state": state.split("-", 1)[1] if "-" in state else state,
        "latitude": float_or_none(f.get("Latitude")),
        "longitude": float_or_none(f.get("Longitude")),
        "notes": notes,
        "durationMinutes": int_or_none(f.get("Duration (Min)")),
        "observations": list(obs.values()),
    }


def genus(tax, tid):
    sci = tax.sci_of(tid)
    return sci.split()[0].lower() if sci and " sp." not in sci and "/" not in sci else None


def merged_checklist(o, tax, master, report, extras_mode):
    """eBird checklist + the spreadsheet tab's seen/heard marks and extra birds."""
    c = ebird_checklist(o.ebird, tax)
    by_taxon = {ob["taxonId"]: ob for ob in c["observations"]}
    by_name, slash = {}, {}
    for r in o.ebird.rows:
        common = r.get("Common Name", "")
        by_name[normalize(common)] = r["_taxon"]
        for part in slash_parts(common):
            slash[part] = r["_taxon"]

    def counterpart(tid, original):
        """The eBird entry for a spreadsheet bird: same species, same name, or a slash that includes it."""
        for key in (tid, by_name.get(normalize(original)), slash.get(normalize(tax.common_of(tid)))):
            if key in by_taxon:
                return by_taxon[key]
        return None

    matched, leftovers = set(), []
    for tid, status, original, form in o.birds:
        seen, heard = seen_heard(status, tid, master)
        target = counterpart(tid, original)
        if target is None:
            leftovers.append((tid, seen, heard, original, form))
            continue
        matched.add(target["taxonId"])
        target["seen"] |= seen
        target["heard"] |= heard
        if target["taxonId"] != tid and f"Spreadsheet: {original}" not in target["description"]:
            target["description"] = "\n".join(p for p in [target["description"], f"Spreadsheet: {original}"] if p)

    extras = []
    for tid, seen, heard, original, form in leftovers:
        # An unmatched eBird bird of the same genus means the ID was revised before submitting
        # (e.g. Glossy Ibis on the tab, White-faced Ibis on eBird): keep eBird's.
        g = genus(tax, tid)
        revised = next((ob for t2, ob in by_taxon.items() if t2 not in matched and g and genus(tax, t2) == g), None)
        if revised is not None:
            matched.add(revised["taxonId"])
            revised["seen"] |= seen
            revised["heard"] |= heard
            revised["description"] = "\n".join(p for p in [revised["description"], f"Spreadsheet had this as {original}"] if p)
            report.append(f"  ~ {o.sheet}: tab says {original}, eBird {o.ebird.sub} says {tax.common_of(revised['taxonId'])}; kept eBird's ID")
            continue
        extras.append(tax.common_of(tid))
        if extras_mode == "add":
            ob = {"taxonId": tid, "count": None, "seen": seen, "heard": heard,
                  "description": "\n".join(p for p in [form, "From the spreadsheet (not on the eBird checklist)"] if p)}
            c["observations"].append(ob)
            by_taxon[tid] = ob
            matched.add(tid)
    if extras:
        verb = "added" if extras_mode == "add" else "put in the notes"
        report.append(f"  + {o.sheet}: {len(extras)} bird(s) on the tab but not on eBird {o.ebird.sub} ({verb}): {', '.join(extras)}")
    extra_note = f"Also on the spreadsheet tab: {', '.join(extras)}" if extras and extras_mode == "notes" else ""
    c["notes"] = "\n".join(p for p in [c["notes"], f"Spreadsheet tab: {o.sheet}", extra_note, merlin_note(o)] if p)
    return c


def merlin_note(o):
    return f"Merlin Sound ID (unverified): {', '.join(o.merlin)}" if o.merlin else ""


def sheet_checklist(o, tax, master):
    obs = {}
    for tid, status, original, form in o.birds:
        seen, heard = seen_heard(status, tid, master)
        if tid in obs:
            obs[tid]["seen"] |= seen
            obs[tid]["heard"] |= heard
            continue
        desc = "Merlin Sound ID (unverified)" if status == "merlin" else form
        obs[tid] = {"taxonId": tid, "count": None, "seen": seen, "heard": heard, "description": desc}
    dated = o.first if o.first == o.last and not o.undated else None
    notes = [f"From the birding log spreadsheet (tab “{o.sheet}”)."]
    if not dated and o.first:
        notes.append(f"Dates: {o.first:%b %d} – {o.last:%b %d, %Y}." if o.first != o.last else f"Date not recorded (around {o.first:%b %d, %Y}).")
    notes.append(merlin_note(o))
    return {
        "uuid": stable_uuid("sheet:" + o.sheet),
        "externalId": "sheet:" + o.sheet,
        "dateEpochDay": epoch_day(dated),
        "startMinuteOfDay": None,
        "locationName": o.place,
        "county": "", "state": "", "latitude": None, "longitude": None,
        "notes": "\n".join(p for p in notes if p),
        "durationMinutes": None,
        "observations": list(obs.values()),
    }


def undated_list(key, name, notes, birds):
    return {
        "uuid": stable_uuid(key), "externalId": key, "dateEpochDay": None, "startMinuteOfDay": None,
        "locationName": name, "county": "", "state": "", "latitude": None, "longitude": None,
        "notes": notes, "durationMinutes": None, "observations": birds,
    }


# ---------------------------------------------------------------- main

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("log", nargs="?", help="the birding log .xlsx")
    ap.add_argument("--ebird", help="MyEBirdData.csv from eBird's 'Download My Data'")
    ap.add_argument("-o", "--out", default="Fieldmark import.json", help="file to write (default: %(default)s)")
    ap.add_argument("--merlin", choices=["notes", "heard"], default="notes",
                    help="unverified Merlin detections: list them in the notes (default) or log them as heard-only birds")
    ap.add_argument("--extras", choices=["add", "notes"], default="add",
                    help="birds on a tab but missing from its eBird checklist: add them to the list (default) or mention them in the notes")
    ap.add_argument("--no-yard", action="store_true", help="skip the Yard List tab")
    args = ap.parse_args()
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    if not args.log and not args.ebird:
        ap.error("give the spreadsheet, --ebird, or both")

    tax = Taxonomy()
    report = []
    outings, master, yard, skipped = parse_workbook(args.log, tax, args.merlin) if args.log else ([], {}, [], [])
    ebird = parse_ebird(args.ebird, tax) if args.ebird else []
    pair(outings, ebird, tax)

    lists = []
    paired = {o.ebird.sub for o in outings if o.ebird}
    for o in outings:
        if o.ebird:
            lists.append(merged_checklist(o, tax, master, report, args.extras))
            shift = (o.ebird.date - o.first).days if not (o.first <= o.ebird.date <= o.last) else 0
            if shift and not o.undated:
                report.append(f"  ! {o.sheet}: paired with eBird {o.ebird.sub} dated {o.ebird.date:%b %d}; the dates differ, so the list uses eBird's date")
        else:
            lists.append(sheet_checklist(o, tax, master))
    for e in ebird:
        if e.sub not in paired:
            lists.append(ebird_checklist(e, tax))

    if yard and not args.no_yard:
        birds, seen_ids = [], set()
        for tid, first, form in yard:
            if tid in seen_ids:
                continue
            seen_ids.add(tid)
            birds.append({"taxonId": tid, "count": None, "seen": False, "heard": False,
                          "description": "\n".join(p for p in [form, "Marked “Yard First” in the spreadsheet" if first else ""] if p)})
        lists.append(undated_list("sheet:yard-list", "Yard", "2026 yard list from the birding log spreadsheet (no dates were recorded).", birds))

    counted = {ob["taxonId"] for c in lists for ob in c["observations"] if tax.counts(ob["taxonId"])}
    missing = [tid for tid in master if tid not in counted and tax.counts(tid)]
    if missing:
        birds = [{"taxonId": tid, "count": None, "seen": master[tid] == "visual", "heard": master[tid] == "auditory",
                  "description": "On the spreadsheet's Masterlist without an outing"} for tid in missing]
        lists.append(undated_list("sheet:masterlist-extras", "Other sightings",
                                  "Species on the spreadsheet's Masterlist that aren't on any outing tab or eBird checklist.", birds))

    # Fill in names (the app matches by id, the desktop page shows these) and write the backup.
    used = set()
    for c in lists:
        c.update({"inProgress": False, "createdAt": 0, "updatedAt": 0})
        for ob in c["observations"]:
            ob["commonName"], ob["scientificName"] = tax.common_of(ob["taxonId"]), tax.sci_of(ob["taxonId"])
            ob.update({"createdAt": 0, "updatedAt": 0})
            if ob["count"] is None:
                del ob["count"]
            used.add(ob["taxonId"])
        for k in ("startMinuteOfDay", "latitude", "longitude", "durationMinutes", "dateEpochDay"):
            if c[k] is None:
                del c[k]
    taxa_ref = [{
        "id": t["key"], "sortOrder": int(t["order"]), "kind": {"S": "SPECIES", "P": "PROVISIONAL", "G": "GENUS", "X": "GROUP"}[t["kind"]],
        "commonName": t["common"], "scientificName": t["scientific"], "familyCommon": t["familyCommon"],
        "familyScientific": t["familyScientific"], "countsAsSpecies": t["kind"] in ("S", "P"), "ebirdCode": "",
    } for t in sorted((tax.taxa[i] for i in used if i in tax.taxa), key=lambda t: int(t["order"]))]
    lists.sort(key=lambda c: (c.get("dateEpochDay", 10 ** 9), c.get("startMinuteOfDay", -1), c["locationName"]))
    backup = {"format": "fieldmark-backup", "version": 2, "exportedAt": int(dt.datetime.now().timestamp() * 1000),
              "customTaxa": sorted((c for c in tax.custom.values() if c["id"] in used), key=lambda c: c["sortOrder"]),
              "taxa": taxa_ref, "checklists": lists}
    Path(args.out).write_text(json.dumps(backup, ensure_ascii=False, indent=1), encoding="utf-8")

    # Report
    out = [f"Wrote {args.out}: {len(lists)} lists, {sum(len(c['observations']) for c in lists)} birds, "
           f"{len(counted)} species."]
    if outings:
        out.append(f"\nSpreadsheet: {len(outings)} outing tabs, {sum(1 for o in outings if o.ebird)} paired with eBird checklists."
                   + (f" Skipped tabs: {', '.join(skipped)}." if skipped else ""))
        for o in outings:
            when = "no date" if o.first is None else (f"{o.first:%b %d}" if o.first == o.last else f"{o.first:%b %d}–{o.last:%b %d}")
            match = f"eBird {o.ebird.sub} {o.ebird.date:%b %d} {o.ebird.location[:45]}" if o.ebird else "no eBird checklist: imported from the tab alone"
            out.append(f"  {o.sheet:<34} {when:<14} -> {match}")
    if ebird:
        out.append(f"\neBird: {len(ebird)} checklists, {len(ebird) - len(paired)} without a spreadsheet tab (imported as-is).")
    if report:
        out.append("\nNotes:")
        out += report
    fixes = sorted(tax.corrections.items())
    if fixes:
        out.append("\nSpreadsheet names matched to the species list (check these):")
        out += [f"  {k!r:<44} -> {v[0]}  ({v[1]})" for k, v in fixes if k != v[0]]
    customs = [c for c in tax.custom.values() if c["id"] in used]
    if customs:
        out.append("\nCustom entries (not counted as species): " + ", ".join(c["commonName"] for c in customs))
    if missing:
        out.append(f"\n{len(missing)} Masterlist species had no outing or eBird record and went on an undated "
                   f"“Other sightings” list: {', '.join(tax.common_of(t) for t in missing)}")
    idd = sum(1 for o in outings for b in o.birds if b[1] == "id'ed")
    if idd:
        unknown = sum(1 for o in outings for b in o.birds if b[1] == "id'ed" and b[0] not in master)
        out.append(f"\n{idd} “ID'ed” birds took seen/heard from the Masterlist" + (f"; {unknown} weren't on it and are left unmarked." if unknown else "."))
    text = "\n".join(out)
    print(text)
    Path(args.out).with_name(Path(args.out).stem + " report.txt").write_text(text + "\n", encoding="utf-8")


if __name__ == "__main__":
    sys.exit(main())
