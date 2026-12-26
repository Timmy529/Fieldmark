"""Builds the index of Wikipedia photos: which picture leads each species' article, and who took it.

Usage:
    python tools/build_photos.py <cache_dir>

Run after build_guide.py (and taxonomy_2026.py). Responses are cached in <cache_dir>, so an
interrupted run picks up where it stopped.

Output: app/src/main/assets/guide/photos.tsv, one line per taxon with a photo:
    taxon key, thumbnail path ("{w}" stands for the width), original width, artist, license, file page title

Only this small index is bundled. The app downloads the pictures themselves from
upload.wikimedia.org when online photos are on; the credits are bundled so they always show.
"""

import hashlib
import html
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GUIDE = ROOT / "app" / "src" / "main" / "assets" / "guide"
API = "https://en.wikipedia.org/w/api.php?format=json&formatversion=2&action=query&"
UPLOAD = "https://upload.wikimedia.org/wikipedia/"
UA = "bird-guide-build/1.0 (offline field-guide photo index)"
INTERVAL = 7.0  # seconds between requests, to stay inside the anonymous rate limit
BATCH = 50
# Lead pictures that aren't of the bird.
NOT_A_PHOTO = re.compile(r"\.(svg|gif|ogv|webm|ogg|pdf|djvu)$|\b(map|range|distribution|mapa|verbreitung)\b", re.I)


class Fetcher:
    def __init__(self, cache_dir):
        self.cache = cache_dir
        self.cache.mkdir(parents=True, exist_ok=True)
        self.next_at = 0.0

    def json(self, url):
        path = self.cache / (hashlib.sha1(url.encode()).hexdigest() + ".json")
        if path.exists():
            return json.loads(path.read_text(encoding="utf-8"))
        for attempt in range(40):
            time.sleep(max(0.0, self.next_at - time.time()))
            try:
                req = urllib.request.Request(url, headers={"User-Agent": UA})
                with urllib.request.urlopen(req, timeout=60) as r:
                    data = json.loads(r.read().decode("utf-8"))
                break
            except (urllib.error.URLError, TimeoutError, ValueError) as e:
                headers = getattr(e, "headers", None)
                after = headers.get("Retry-After") if headers else None
                delay = max(int(after) if after and after.isdigit() else 0, min(20 * (attempt + 1), 120))
                print(f"  retry {attempt + 1} in {delay}s: {e}", flush=True)
                time.sleep(delay)
        else:
            raise SystemExit("Wikipedia kept refusing; run this again later (finished requests are cached).")
        self.next_at = time.time() + INTERVAL
        path.write_text(json.dumps(data), encoding="utf-8")
        return data


def batches(items):
    for i in range(0, len(items), BATCH):
        yield items[i:i + BATCH]


def lead_images(fx, titles):
    """Article title -> file name of its lead image."""
    out = {}
    for n, batch in enumerate(batches(titles), 1):
        q = fx.json(API + "prop=pageimages&piprop=name&pilicense=free&pilimit=50&redirects=1&titles="
                    + urllib.parse.quote("|".join(batch)))["query"]
        moved = {m["from"]: m["to"] for k in ("normalized", "redirects") for m in q.get(k, [])}
        names = {p["title"]: p["pageimage"] for p in q.get("pages", []) if p.get("pageimage")}
        for t in batch:
            at = t
            for _ in range(3):
                at = moved.get(at, at)
            if at in names and not NOT_A_PHOTO.search(names[at].replace("_", " ")):
                out[t] = names[at].replace("_", " ")
        print(f"  lead images: batch {n}, {len(out)} found", flush=True)
    return out


def plain(markup):
    text = html.unescape(re.sub(r"<[^>]+>", " ", markup or ""))
    text = re.sub(r"\s+", " ", text).strip()
    return text if len(text) <= 80 else text[:79].rstrip() + "…"


def file_info(fx, files):
    """File name -> (thumbnail path template, original width, artist, license)."""
    out = {}
    for n, batch in enumerate(batches(files), 1):
        q = fx.json(API + "prop=imageinfo&iiprop=url|size|extmetadata&iiurlwidth=250"
                    "&iiextmetadatafilter=Artist|LicenseShortName&titles="
                    + urllib.parse.quote("|".join("File:" + f for f in batch)))["query"]
        moved = {m["to"]: m["from"] for m in q.get("normalized", [])}
        for p in q.get("pages", []):
            info = (p.get("imageinfo") or [None])[0]
            if not info:
                continue
            url = (info.get("thumburl") or info["url"]).split("?")[0]
            if not url.startswith(UPLOAD):
                continue
            meta = info.get("extmetadata") or {}
            name = moved.get(p["title"], p["title"]).split(":", 1)[1]
            out[name] = (
                re.sub(r"/((?:[a-z0-9]+-)*)\d+px-", r"/\1{w}px-", url[len(UPLOAD):]),
                info["width"],
                plain((meta.get("Artist") or {}).get("value")) or "Unknown author",
                plain((meta.get("LicenseShortName") or {}).get("value")) or "see file page",
            )
        print(f"  file details: batch {n}, {len(out)} done", flush=True)
    return out


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    fx = Fetcher(Path(sys.argv[1]))
    article = {}
    for line in (GUIDE / "extra.tsv").read_text(encoding="utf-8").splitlines():
        c = line.split("\t")
        if len(c) >= 4 and c[3]:
            article[c[0]] = c[3]
    images = lead_images(fx, sorted(set(article.values())))
    info = file_info(fx, sorted(set(images.values())))
    rows = []
    for key, title in article.items():
        name = images.get(title)
        if name in info:
            path, width, artist, license_name = info[name]
            rows.append("\t".join([key, path, str(width), artist, license_name, name]))
    (GUIDE / "photos.tsv").write_text("\n".join(rows) + "\n", encoding="utf-8", newline="\n")
    print(f"Done: photos for {len(rows)} of {len(article)} taxa with an article")


if __name__ == "__main__":
    main()
