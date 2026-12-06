"""Minimal MediaWiki wikitext -> plain text conversion for bird articles.

Keeps "== Heading ==" lines (so sections can be split), drops references, infoboxes, files,
tables and most templates, and renders the handful of inline templates that carry prose
(unit conversions, language tags, dashes).
"""

import html
import re

RANGE_WORDS = {"to", "-", "–", "and", "or", "x", "by", "+/-"}
KEEP_FIRST_ARG = {
    "lang", "nowrap", "nobr", "small", "sc", "smallcaps", "em", "tooltip", "abbr", "nobold", "noitalic",
    "transl", "vern", "linktext", "not a typo", "sic", "uline", "underline", "strong", "big",
}


def _template(body):
    parts = [p.strip() for p in body.split("|")]
    name = parts[0].lower().strip()
    args = [p for p in parts[1:] if "=" not in p or p.startswith("http")]
    if name in ("convert", "cvt"):
        if len(args) >= 4 and args[1] in RANGE_WORDS:
            sep = "–" if args[1] in ("-", "–") else f" {args[1]} "
            return f"{args[0]}{sep}{args[2]} {args[3]}"
        if len(args) >= 2:
            return f"{args[0]} {args[1]}"
        return ""
    if name.startswith("lang-") and args:
        return args[-1]
    if name in ("lang", "transl") and len(args) >= 2:
        return args[1]
    if name in KEEP_FIRST_ARG and args:
        return args[0]
    if name in ("snd", "spaced ndash", "spnd"):
        return " – "
    if name in ("ndash", "–"):
        return "–"
    if name in ("mdash", "—"):
        return "—"
    if name in ("circa", "c.") :
        return "c. " + (args[0] if args else "")
    if name == "frac" and len(args) >= 2:
        return f"{args[0]}/{args[1]}"
    if name == "as of" and args:
        return "As of " + args[0]
    if name in ("nbsp", "thinsp"):
        return " "
    return ""


def _links(text):
    """Replaces [[...]] links (with nesting) by their label; drops files and categories."""
    out = []
    i = 0
    while True:
        j = text.find("[[", i)
        if j < 0:
            out.append(text[i:])
            break
        out.append(text[i:j])
        depth, k = 0, j
        while k < len(text) - 1:
            if text.startswith("[[", k):
                depth += 1
                k += 2
            elif text.startswith("]]", k):
                depth -= 1
                k += 2
                if depth == 0:
                    break
            else:
                k += 1
        inner = text[j + 2:k - 2]
        target = inner.split("|", 1)[0].strip().lower()
        if not re.match(r"^(file|image|category|media|wikt|wiktionary|commons):", target):
            label = _links(inner.split("|")[-1]) if "|" in inner else _links(inner)
            out.append(label)
        i = k
    return "".join(out)


def to_text(wt):
    wt = re.sub(r"<!--.*?-->", "", wt, flags=re.S)
    wt = re.sub(r"<ref[^>]*/\s*>", "", wt)
    wt = re.sub(r"<ref[^>]*>.*?</ref\s*>", "", wt, flags=re.S | re.I)
    wt = re.sub(r"<(gallery|math|timeline|score|imagemap|syntaxhighlight)[^>]*>.*?</\1\s*>", "", wt, flags=re.S | re.I)
    wt = re.sub(r"<br\s*/?>", " ", wt, flags=re.I)
    wt = re.sub(r"</?[a-zA-Z][^>]*>", "", wt)
    for _ in range(12):  # innermost templates first
        new = re.sub(r"\{\{([^{}]*)\}\}", lambda m: _template(m.group(1)), wt)
        if new == wt:
            break
        wt = new
    for _ in range(6):  # tables
        new = re.sub(r"\{\|[^{}]*?\|\}", "", wt, flags=re.S)
        if new == wt:
            break
        wt = new
    wt = _links(wt)
    wt = re.sub(r"\[https?://\S+\s+([^\]]+)\]", r"\1", wt)
    wt = re.sub(r"\[https?://\S+\]", "", wt)
    wt = wt.replace("'''", "").replace("''", "")
    lines = []
    for line in wt.split("\n"):
        s = line.strip()
        if re.match(r"^=+\s*.+?\s*=+$", s):
            lines.append(s)
            continue
        s = re.sub(r"^[*#:;]+\s*", "", s)
        if s.startswith(("|", "!", "{", "}", "__")):
            continue
        lines.append(s)
    text = html.unescape("\n".join(lines)).replace(" ", " ")
    text = re.sub(r"\(\s*[,;]?\s*\)", "", text)
    text = re.sub(r"[ \t ]+", " ", text)
    text = re.sub(r" ([,.;:)])", r"\1", text)
    text = re.sub(r"\( ", "(", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()
