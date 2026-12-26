"""Builds the offline county/province boundary file used to fill in county + state from GPS.

Usage:
    python tools/build_geo.py <cb_2020_us_county_500k.kml> <national_county2020.txt> <ne_10m_admin_1.geojson>

Inputs (all public domain):
  * US Census cartographic boundary counties (2020 vintage, so Connecticut keeps its historic
    counties, matching eBird and counties.tsv).
  * US Census national county list (for clean county names, same as build_taxonomy.py).
  * Natural Earth admin-1 states/provinces (for Canadian provinces).

Outputs:
  * app/src/main/assets/geo/regions.bin - county lookup for the phone (RegionLocator.kt)
  * app/src/main/assets/geo/outlines.bin - US state and province outlines, for the phone's Explore map
  * desktop/geo.bin - a coarser copy plus US state outlines, for the Fieldmark Desktop map

Format (big-endian): "FMG2", u32 coordinate scale (units per degree), u16 region count, then per region:
  u8 kind (0 = US county, 1 = province, 2 = US state outline), 2-byte state/province code, u8 name length + UTF-8 name,
  4 x i32 bounding box (minLat, minLon, maxLat, maxLon, in scale units), u16 ring count,
  and per ring a varint point count followed by zigzag-varint deltas of (lat, lon) in scale units.
Point-in-region uses the even-odd rule across all rings, so holes and islands need no flags.
"""

import json
import math
import struct
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app" / "src" / "main" / "assets" / "geo" / "regions.bin"
OUTLINES_OUT = OUT.with_name("outlines.bin")
DESKTOP_OUT = ROOT / "desktop" / "geo.bin"

COUNTY_TOLERANCE_M = 100.0
PROVINCE_TOLERANCE_M = 600.0
# The maps only draw boundaries, so they can be much coarser than the phone's lookup data.
DESKTOP_COUNTY_TOLERANCE_M = 350.0
DESKTOP_PROVINCE_TOLERANCE_M = 1500.0
DESKTOP_STATE_TOLERANCE_M = 800.0
STATE_SKIP = {"PR", "VI", "GU", "AS", "MP", "UM"}
SCALE = 10_000  # coordinates stored in 1e-4 degrees (about 11 m)
SUFFIXES = [" City and Borough", " Census Area", " Municipality", " Municipio", " Borough", " County",
            " Parish", " Planning Region"]


def clean_county(name):
    for suf in SUFFIXES:
        if name.endswith(suf):
            return name[: -len(suf)]
    if name.endswith(" city"):
        return name[: -len(" city")] + " City"
    return name


def county_names(path):
    names, state_of = {}, {}
    with open(path, encoding="utf-8-sig") as f:
        f.readline()
        for line in f:
            p = line.rstrip("\n").split("|")
            names[p[1] + p[2]] = (p[0], clean_county(p[4]))
            state_of[p[1]] = p[0]
    return names, state_of


def simplify(points, tol_m):
    """Iterative Ramer-Douglas-Peucker on (lat, lon) using local metres."""
    if len(points) < 5:
        return points
    lat0 = math.radians(sum(p[0] for p in points) / len(points))
    kx = 111_320.0 * math.cos(lat0)
    ky = 110_540.0
    xy = [(p[1] * kx, p[0] * ky) for p in points]
    keep = [False] * len(points)
    keep[0] = keep[-1] = True
    stack = [(0, len(points) - 1)]
    tol2 = tol_m * tol_m
    while stack:
        a, b = stack.pop()
        ax, ay = xy[a]
        bx, by = xy[b]
        dx, dy = bx - ax, by - ay
        seg2 = dx * dx + dy * dy
        best, best_i = -1.0, -1
        for i in range(a + 1, b):
            px, py = xy[i]
            if seg2 == 0:
                d2 = (px - ax) ** 2 + (py - ay) ** 2
            else:
                t = ((px - ax) * dx + (py - ay) * dy) / seg2
                t = max(0.0, min(1.0, t))
                qx, qy = ax + t * dx, ay + t * dy
                d2 = (px - qx) ** 2 + (py - qy) ** 2
            if d2 > best:
                best, best_i = d2, i
        if best > tol2:
            keep[best_i] = True
            stack.append((a, best_i))
            stack.append((best_i, b))
    out = [p for p, k in zip(points, keep) if k]
    return out if len(out) >= 4 else points[:1] + points[len(points) // 3: len(points) // 3 + 1] + \
        points[2 * len(points) // 3: 2 * len(points) // 3 + 1] + points[-1:]


def varint(n):
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def zigzag(n):
    return (n << 1) ^ (n >> 31)


def encode_region(kind, code, name, rings):
    q_rings = []
    for ring in rings:
        q = [(round(lat * SCALE), round(lon * SCALE)) for lat, lon in ring]
        dedup = [q[0]] + [p for i, p in enumerate(q[1:], 1) if p != q[i - 1]]
        if len(dedup) >= 4:
            q_rings.append(dedup)
    if not q_rings:
        return None
    lats = [p[0] for r in q_rings for p in r]
    lons = [p[1] for r in q_rings for p in r]
    name_b = name.encode("utf-8")
    out = bytearray()
    out += struct.pack(">B2sB", kind, code.encode("ascii"), len(name_b)) + name_b
    out += struct.pack(">iiiiH", min(lats), min(lons), max(lats), max(lons), len(q_rings))
    for r in q_rings:
        out += varint(len(r))
        plat = plon = 0
        for lat, lon in r:
            out += varint(zigzag(lat - plat)) + varint(zigzag(lon - plon))
            plat, plon = lat, lon
    return bytes(out), sum(len(r) for r in q_rings)


def parse_coords(text):
    pts = []
    for tok in text.split():
        lon, lat = tok.split(",")[:2]
        pts.append((float(lat), float(lon)))
    return pts


def counties(kml_path, names):
    ns = "{http://www.opengis.net/kml/2.2}"
    for _, el in ET.iterparse(kml_path, events=("end",)):
        if el.tag != ns + "Placemark":
            continue
        data = {sd.get("name"): sd.text for sd in el.iter(ns + "SimpleData")}
        geoid = data.get("STATEFP", "") + data.get("COUNTYFP", "")
        state, name = names.get(geoid, (None, data.get("NAME")))
        rings = [parse_coords(c.text) for c in el.iter(ns + "coordinates")]
        el.clear()
        if state is None or state in STATE_SKIP:
            continue
        yield state, name, rings


def admin1(geojson_path, country):
    data = json.loads(Path(geojson_path).read_text(encoding="utf-8"))
    for f in data["features"]:
        p = f["properties"]
        if p.get("iso_a2") != country or not p.get("postal") or p["postal"] in STATE_SKIP:
            continue
        g = f["geometry"]
        polys = g["coordinates"] if g["type"] == "MultiPolygon" else [g["coordinates"]]
        rings = [[(lat, lon) for lon, lat in ring] for poly in polys for ring in poly]
        yield p["postal"], p["name"], rings


def build(out, county_rings, admin, county_tol, province_tol, state_tol=None):
    blobs, points_in, points_out = [], 0, 0

    def add(kind, code, name, rings, tol):
        nonlocal points_in, points_out
        points_in += sum(len(r) for r in rings)
        enc = encode_region(kind, code, name, [simplify(r, tol) for r in rings])
        if enc:
            blobs.append(enc[0])
            points_out += enc[1]

    for state, name, rings in county_rings:
        add(0, state, name, rings, county_tol)
    n_counties = len(blobs)
    for code, name, rings in admin1(admin, "CA"):
        add(1, code, name, rings, province_tol)
    if state_tol is not None:
        for code, name, rings in admin1(admin, "US"):
            add(2, code, name, rings, state_tol)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(b"FMG2" + struct.pack(">IH", SCALE, len(blobs)) + b"".join(blobs))
    print(f"{out.name}: {n_counties} counties + {len(blobs) - n_counties} other regions; "
          f"{points_in:,} -> {points_out:,} points; {out.stat().st_size // 1024} KB")


def main():
    if len(sys.argv) != 4:
        raise SystemExit(__doc__)
    names, _ = county_names(sys.argv[2])
    county_rings = list(counties(sys.argv[1], names))
    build(OUT, county_rings, sys.argv[3], COUNTY_TOLERANCE_M, PROVINCE_TOLERANCE_M)
    build(OUTLINES_OUT, [], sys.argv[3], DESKTOP_COUNTY_TOLERANCE_M, DESKTOP_PROVINCE_TOLERANCE_M,
          DESKTOP_STATE_TOLERANCE_M)
    build(DESKTOP_OUT, county_rings, sys.argv[3], DESKTOP_COUNTY_TOLERANCE_M, DESKTOP_PROVINCE_TOLERANCE_M,
          DESKTOP_STATE_TOLERANCE_M)


if __name__ == "__main__":
    main()
