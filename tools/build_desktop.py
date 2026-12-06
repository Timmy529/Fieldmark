"""Bundles the Fieldmark Desktop page into one self-contained HTML file.

Usage:
    python tools/build_desktop.py

Inputs: desktop/src/* (page, styles, scripts), desktop/geo.bin (from build_geo.py), and the
phone app's taxonomy (app/src/main/assets/taxonomy.tsv + guide/extra.tsv) so the page can name
every species even in older backups.

Output: "Fieldmark Desktop.html" in the project root. Open it in Chrome, Edge or Firefox.
"""

import base64
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "desktop" / "src"
ASSETS = ROOT / "app" / "src" / "main" / "assets"
OUT = ROOT / "Fieldmark Desktop.html"
SCRIPTS = ["util.js", "store.js", "zip.js", "data.js", "charts.js", "map.js", "media.js", "views.js", "app.js"]


def taxa():
    codes = {}
    extra = ASSETS / "guide" / "extra.tsv"
    if extra.exists():
        for line in extra.read_text(encoding="utf-8").splitlines():
            c = line.split("\t")
            if len(c) >= 2:
                codes[c[0]] = c[1]
    rows = []
    lines = (ASSETS / "taxonomy.tsv").read_text(encoding="utf-8").splitlines()
    header = lines[0].split("\t")
    for line in lines[1:]:
        r = dict(zip(header, line.split("\t")))
        rows.append([r["key"], int(r["order"]), r["kind"], r["common"], r["scientific"], r["familyCommon"],
                     int(r["abaCode"]) if r.get("abaCode", "").isdigit() else 0, codes.get(r["key"], "")])
    return rows


def main():
    page = (SRC / "index.html").read_text(encoding="utf-8")
    css = (SRC / "style.css").read_text(encoding="utf-8")
    js = "\n".join(f"/* {name} */\n" + (SRC / name).read_text(encoding="utf-8") for name in SCRIPTS)
    geo = base64.b64encode((ROOT / "desktop" / "geo.bin").read_bytes()).decode("ascii")
    data = ("window.FM_TAXA = " + json.dumps(taxa(), ensure_ascii=False, separators=(",", ":")) + ";\n"
            + 'window.FM_GEO_B64 = "' + geo + '";')
    for chunk in (js, data, css):
        assert "</script" not in chunk.lower() and "</style" not in chunk.lower()
    html = page.replace("/*@CSS*/", css).replace("/*@DATA*/", data).replace("/*@JS*/", js)
    OUT.write_text(html, encoding="utf-8", newline="\n")
    print(f"Wrote {OUT.name}: {OUT.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
