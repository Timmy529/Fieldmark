"use strict";

const Views = {
  /* ---------- First run ---------- */
  welcome() {
    const zone = h("div", { class: "drop-zone" },
      h("p", null, h("strong", null, "Drop your Fieldmark backup file here")),
      h("p", { class: "small" }, "or"),
      h("button", { class: "primary", onclick: () => Views.chooseBackup() }, "Choose backup file…"));
    return h("div", { class: "card empty" },
      icon("bird", 40),
      h("h1", null, "Fieldmark Desktop"),
      h("p", null, "Review your lists on a big screen, attach your own photos and recordings, and explore maps and charts."),
      h("ol", { class: "steps" },
        h("li", null, "On your phone, open Fieldmark → Your Lists → ⚙ Settings → ", h("strong", null, "Save a backup"),
          ". Save it somewhere you can reach from this computer (Google Drive, email it to yourself, or a USB cable). ",
          "Automatic backups to a synced folder work too."),
        h("li", null, "Load that ", h("code", null, ".json"), " file here. Load a newer one whenever you like — your attachments stay put."),
        h("li", null, "Open a list and drop photos, sounds or videos onto a bird to attach them.")),
      zone,
      h("p", { class: "small", style: { marginTop: "16px" } },
        "Everything stays on this computer, in this browser. This page doesn't upload anything and draws its maps without contacting map servers."));
  },

  async chooseBackup() {
    const [file] = await pickFiles(".json,application/json", false);
    if (!file) return;
    try { await App.loadBackupFile(file); App.render(); } catch (e) { toast(e.message); }
  },

  /* ---------- Overview ---------- */
  overview() {
    const life = Data.lifeList();
    const lists = Data.lists;
    const hours = lists.reduce((n, l) => n + (l.duration || 0), 0) / 60;
    const counties = new Set(lists.filter((l) => l.county).map((l) => l.state + "|" + countyKey(l.county)));
    const states = new Set(lists.map((l) => l.state).filter(Boolean));
    const birds = lists.reduce((n, l) => n + l.birds, 0);
    const ageDays = Data.exportedAt ? (Date.now() - Data.exportedAt) / dayMs : 0;
    const lifers = [...life].sort((a, b) => byListTime(b.first.list, a.first.list)).slice(0, 8);
    const recent = [...lists].reverse().slice(0, 6);
    return h("div", { class: "stack" },
      h("div", { class: "page-head" },
        h("div", null, h("h1", null, "Your birding"),
          h("div", { class: "sub" }, Data.exportedAt ? `From the phone backup saved ${stamp(Data.exportedAt)}` : `From ${Data.fileName || "your backup"}`,
            " · ", h("a", { href: "#/data" }, "load a newer backup")))),
      heardOnlyNote({}),
      ageDays > 14 ? h("div", { class: "notice" }, `This backup is ${Math.round(ageDays)} days old. Save a fresh one on your phone to see recent lists.`) : null,
      h("div", { class: "kpis" },
        kpi(num(life.length), "species", "#/species"), kpi(num(lists.length), "lists", "#/lists"),
        kpi(num(Math.round(hours)), "hours in the field"), kpi(num(states.size), "states & provinces", "#/map"),
        kpi(num(counties.size), "counties"), kpi(num(birds), "birds counted"),
        kpi(num(Media.all.length), "photos & sounds", "#/media")),
      h("div", { class: "grid grid-2" },
        h("div", { class: "card" }, h("h2", null, "Life list growth"), Charts.growth(growthPoints(life))),
        h("div", { class: "card" }, h("h2", null, "Latest lifers"),
          lifers.length ? h("ul", { class: "list-plain" }, lifers.map((t) => h("li", null,
            h("a", { href: "#/bird/" + encodeURIComponent(t.taxon.id) }, t.taxon.common),
            h("div", { class: "small muted" }, `${shortDate(t.first.list.date)} · `, h("a", { href: "#/list/" + encodeURIComponent(t.first.list.key) }, t.first.list.title)))))
            : h("p", { class: "muted" }, "No species yet."))),
      h("div", { class: "card" }, h("h2", null, "Recent lists", h("a", { class: "muted small", href: "#/lists", style: { marginLeft: "auto" } }, "All lists →")),
        listTable(recent)));
  },

  /* ---------- Lists ---------- */
  _lists: { q: "", sort: "date", dir: -1 },

  lists() {
    const st = this._lists;
    const tbody = h("tbody");
    const count = h("span", { class: "muted" });
    const search = h("input", { type: "search", placeholder: "Search place, species, date…", value: st.q, "aria-label": "Search lists" });
    const draw = () => {
      const q = st.q.trim().toLowerCase();
      let rows = Data.listsFor(App.filter);
      if (q) {
        rows = rows.filter((l) => {
          const hay = [l.location, l.county, countyLabel(l.county, l.state), stateName(l.state), l.state, l.notes, longDate(l.date), shortDate(l.date),
            ...l.obs.map((o) => o.taxon.common + " " + o.taxon.sci)].join(" ").toLowerCase();
          return q.split(/\s+/).every((w) => hay.includes(w));
        });
      }
      const key = {
        date: (l) => (l.date ?? -1) * 2000 + (l.minute ?? 0), place: (l) => l.title.toLowerCase(), state: (l) => stateName(l.state) + l.county,
        time: (l) => l.duration ?? -1, species: (l) => l.species, media: (l) => (Media.byList.get(l.key) || []).length,
      }[st.sort];
      rows = [...rows].sort((a, b) => { const x = key(a), y = key(b); return (x < y ? -1 : x > y ? 1 : 0) * st.dir; });
      count.textContent = plural(rows.length, "list");
      tbody.replaceChildren(...listRows(rows.slice(0, 1000)));
    };
    search.addEventListener("input", debounce(() => { st.q = search.value; draw(); }, 120));
    const th = (label, k, cls) => h("th", {
      class: "sortable " + (cls || ""), "aria-sort": st.sort === k ? (st.dir > 0 ? "ascending" : "descending") : "none",
      onclick: () => { if (st.sort === k) st.dir = -st.dir; else { st.sort = k; st.dir = k === "place" || k === "state" ? 1 : -1; } App.refresh(); },
    }, label, st.sort === k ? (st.dir > 0 ? " ↑" : " ↓") : "");
    const view = h("div", { class: "stack" },
      h("div", { class: "page-head" }, h("h1", null, "Lists"), count, h("span", { class: "spacer" }), search, App.filterBar()),
      h("div", { class: "card" }, h("div", { class: "table-wrap" }, h("table", null,
        h("thead", null, h("tr", null, th("Date", "date"), h("th", null, "Start"), th("Place", "place"), th("County / state", "state"),
          th("Time", "time"), th("Species", "species", "num"), th("Media", "media", "num"))),
        tbody))));
    draw();
    return view;
  },

  /* ---------- One list ---------- */
  list(key) {
    const l = Data.listByKey.get(key);
    if (!l) return h("div", { class: "card empty" }, h("h2", null, "List not found"), h("p", null, "It may not be in the backup you loaded."), h("a", { href: "#/lists" }, "Back to lists"));
    const lifers = Data.liferKeys();
    const idx = Data.lists.indexOf(l);
    const prev = Data.lists[idx - 1], next = Data.lists[idx + 1];
    const media = Media.byList.get(l.key) || [];
    const place = [l.location ? countyLabel(l.county, l.state) : "", l.location ? stateName(l.state) : ""].filter(Boolean).join(", ");
    const rows = l.obs.map((o) => {
      const items = Media.for(l.key, o.taxon.id);
      const tr = h("tr", null,
        h("td", null, h("a", { href: "#/bird/" + encodeURIComponent(o.taxon.id) }, o.taxon.common), " ",
          lifers.has(l.key + "|" + o.taxon.id) ? h("span", { class: "badge lifer" }, "Lifer") : null,
          !o.taxon.countsAsSpecies ? h("span", { class: "badge" }, o.taxon.kind === "CUSTOM" ? "custom" : "sp.") : null,
          o.taxon.sci && o.taxon.sci !== o.taxon.common ? h("div", { class: "sci small" }, o.taxon.sci) : null),
        h("td", { class: "num" }, countLabel(o.count)),
        h("td", { class: "small nowrap" }, howLabel(o)),
        h("td", { class: "small", style: { maxWidth: "320px" } }, o.description),
        h("td", null, h("div", { class: "row", style: { flexWrap: "nowrap" } },
          items.length ? Media.strip(items, () => App.refresh()) : null,
          h("button", { class: "small", title: "Attach photos, sounds or videos", onclick: async () => {
            const files = await pickFiles("image/*,audio/*,video/*,.heic,.heif,.m4a,.wav,.mp3,.flac");
            if (files.length && await Media.add(files, l.key, o.taxon.id)) App.refresh();
          } }, icon("attach", 16), items.length ? "" : "Attach"))));
      tr.addEventListener("dragover", (e) => { e.preventDefault(); tr.classList.add("drop-hover"); });
      tr.addEventListener("dragleave", () => tr.classList.remove("drop-hover"));
      tr.addEventListener("drop", async (e) => {
        e.preventDefault();
        e.stopPropagation();
        tr.classList.remove("drop-hover");
        document.body.classList.remove("dragging");
        const files = [...e.dataTransfer.files];
        if (files.length && await Media.add(files, l.key, o.taxon.id)) App.refresh();
      });
      return tr;
    });
    return h("div", { class: "stack" },
      h("div", { class: "row small" },
        h("a", { href: "#/lists" }, "← All lists"), h("span", { class: "spacer" }),
        prev ? h("a", { href: "#/list/" + encodeURIComponent(prev.key) }, "‹ Previous") : null,
        next ? h("a", { href: "#/list/" + encodeURIComponent(next.key) }, "Next ›") : null),
      h("div", { class: "card" },
        h("h1", null, l.title, l.inProgress ? h("span", { class: "badge warn", style: { marginLeft: "8px" } }, "in progress") : null),
        h("div", { class: "muted" }, [longDate(l.date), timeOfDay(l.minute), duration(l.duration)].filter(Boolean).join("  ·  ")),
        place ? h("div", null, place) : null,
        l.lat != null ? h("div", { class: "small" }, icon("pin", 14), ` ${l.lat.toFixed(5)}, ${l.lon.toFixed(5)}`,
          l.accuracy ? ` ±${Math.round(l.accuracy)} m` : "", " · ",
          h("a", { href: `https://www.openstreetmap.org/?mlat=${l.lat}&mlon=${l.lon}#map=15/${l.lat}/${l.lon}`, target: "_blank", rel: "noopener" }, "open in OpenStreetMap")) : null,
        l.external.startsWith("ebird:") ? h("div", { class: "small muted" }, "Imported from eBird (", l.external.slice(6), ")") : null,
        l.notes ? h("p", { style: { whiteSpace: "pre-wrap" } }, l.notes) : null,
        h("div", { class: "row small muted", style: { marginTop: "8px" } },
          plural(l.species, "species", "species"), " · ", `${num(l.birds)} birds counted`, " · ", plural(media.length, "attachment"))),
      h("div", { class: "drop-zone" },
        "Drop photos, sounds or videos onto a bird's row to attach them — or ",
        h("button", { class: "small", onclick: async () => { const f = await pickFiles("image/*,audio/*,video/*,.heic,.heif"); if (f.length) Views.attachToList(l, f); } }, "choose files"),
        " and pick the bird."),
      h("div", { class: "card" }, h("div", { class: "table-wrap" }, h("table", null,
        h("thead", null, h("tr", null, h("th", null, "Species"), h("th", { class: "num" }, "Count"), h("th", null, "How"), h("th", null, "Notes"), h("th", null, "Your media"))),
        h("tbody", null, rows)))));
  },

  async attachToList(list, files) {
    if (!list.obs.length) { toast("This list has no birds to attach files to."); return; }
    const select = h("select", { style: { width: "100%" } }, list.obs.map((o) => h("option", { value: o.taxon.id }, o.taxon.common)));
    const ok = await modal((close) => [
      h("h2", null, `Attach ${plural(files.length, "file")}`),
      h("p", { class: "small muted" }, files.slice(0, 6).map((f) => f.name).join(", ") + (files.length > 6 ? ", …" : "")),
      h("label", null, "Which bird is this?", select),
      h("div", { class: "actions" }, h("button", { onclick: () => close(false) }, "Cancel"), h("button", { class: "primary", onclick: () => close(true) }, "Attach")),
    ]);
    if (ok && await Media.add(files, list.key, select.value)) App.refresh();
  },

  /* ---------- Life list ---------- */
  _species: { q: "", sort: "order" },

  species() {
    const st = this._species;
    const all = Data.lifeList(App.filter);
    const tbody = h("tbody");
    const search = h("input", { type: "search", placeholder: "Find a species…", value: st.q, "aria-label": "Search species" });
    const sortSel = h("select", { "aria-label": "Sort" },
      [["order", "Bird family"], ["first", "Newest first"], ["oldest", "Oldest first"], ["lists", "Most lists"], ["count", "Most counted"], ["family", "Family A–Z"], ["rare", "Rarest first"], ["az", "A–Z"]]
        .map(([v, t]) => h("option", { value: v }, t)));
    sortSel.value = st.sort;
    const draw = () => {
      const q = st.q.trim().toLowerCase();
      let rows = q ? all.filter((t) => (t.taxon.common + " " + t.taxon.sci + " " + t.taxon.family).toLowerCase().includes(q)) : all;
      const cmp = {
        order: (a, b) => a.taxon.order - b.taxon.order,
        first: (a, b) => byListTime(b.first.list, a.first.list),
        oldest: (a, b) => byListTime(a.first.list, b.first.list),
        lists: (a, b) => b.lists - a.lists,
        count: (a, b) => b.total - a.total,
        family: (a, b) => a.taxon.family.localeCompare(b.taxon.family) || a.taxon.order - b.taxon.order,
        rare: (a, b) => rarityRank(b.taxon) - rarityRank(a.taxon) || a.taxon.order - b.taxon.order,
        az: (a, b) => a.taxon.common.localeCompare(b.taxon.common),
      }[st.sort];
      const headerOf = { order: (t) => t.family || "Other", family: (t) => t.family || "Other", rare: rarityHeading }[st.sort];
      rows = [...rows].sort(cmp);
      let header = null;
      const out = [];
      rows.forEach((t, i) => {
        if (headerOf && headerOf(t.taxon) !== header) {
          header = headerOf(t.taxon);
          out.push(h("tr", null, h("td", { colspan: 8, class: "small", style: { color: "var(--primary)", fontWeight: 600, paddingTop: "14px" } }, header)));
        }
        const m = (Media.byTaxon.get(t.taxon.id) || []).length;
        out.push(h("tr", { class: "link", onclick: () => { location.hash = "#/bird/" + encodeURIComponent(t.taxon.id); } },
          h("td", { class: "num muted small" }, i + 1),
          h("td", null, h("a", { href: "#/bird/" + encodeURIComponent(t.taxon.id) }, t.taxon.common), h("div", { class: "sci small" }, t.taxon.sci)),
          h("td", { class: "small" }, shortDate(t.first.list.date), h("div", { class: "muted" }, t.first.list.title)),
          h("td", { class: "small nowrap" }, shortDate(t.last.list.date)),
          h("td", { class: "num" }, num(t.lists)),
          h("td", { class: "num" }, num(t.total) + (t.uncounted ? " + X" : "")),
          h("td", { class: "small nowrap" }, `${t.seen} seen · ${t.heard} heard`),
          h("td", { class: "num" }, m || "")));
      });
      tbody.replaceChildren(...out);
    };
    search.addEventListener("input", debounce(() => { st.q = search.value; draw(); }, 120));
    sortSel.addEventListener("change", () => { st.sort = sortSel.value; draw(); });
    const view = h("div", { class: "stack" },
      h("div", { class: "page-head" }, h("h1", null, App.filterName()), h("span", { class: "muted" }, plural(all.length, "species", "species")),
        h("span", { class: "spacer" }), search, sortSel, App.filterBar(),
        h("button", { onclick: () => exportLifeCsv(all) }, "Export CSV")),
      heardOnlyNote(),
      h("div", { class: "card" }, h("div", { class: "table-wrap" }, h("table", null,
        h("thead", null, h("tr", null, h("th", { class: "num" }, "#"), h("th", null, "Species"), h("th", null, "First seen"), h("th", null, "Last seen"),
          h("th", { class: "num" }, "Lists"), h("th", { class: "num" }, "Counted"), h("th", null, "Sight / ear"), h("th", { class: "num" }, "Media"))),
        tbody))));
    draw();
    return view;
  },

  /* ---------- One species ---------- */
  bird(id) {
    const taxon = Data.taxa.get(id);
    if (!taxon) return h("div", { class: "card empty" }, h("h2", null, "Species not found"), h("a", { href: "#/species" }, "Back to life list"));
    const recs = Data.records.filter((r) => r.taxon.id === id);
    const t = Data.tally(recs)[0];
    const media = Media.byTaxon.get(id) || [];
    const lifers = Data.liferKeys();
    const byMonth = MONTHS.map((_, i) => recs.filter((r) => monthOf(r.list.date) === i).length);
    const byState = new Map();
    for (const r of recs) if (r.list.state) byState.set(r.list.state, (byState.get(r.list.state) || 0) + 1);
    const sorted = [...recs].sort((a, b) => byListTime(b.list, a.list));
    return h("div", { class: "stack" },
      h("div", { class: "row small" }, h("a", { href: "#/species" }, "← Life list")),
      h("div", { class: "card" },
        h("h1", null, taxon.common),
        taxon.sci && taxon.sci !== taxon.common ? h("div", { class: "sci" }, taxon.sci) : null,
        h("div", { class: "muted small" }, [taxon.family, taxon.aba && taxon.aba >= 3 ? `ABA code ${taxon.aba}` : ""].filter(Boolean).join(" · ")),
        h("div", { class: "row", style: { marginTop: "10px" } },
          speciesLinks(taxon).map(([label, url]) => h("a", { class: "btn small", href: url, target: "_blank", rel: "noopener" }, label, icon("external", 14))))),
      t ? h("div", { class: "kpis" },
        kpi(num(t.lists), "lists"), kpi(num(t.total) + (t.uncounted ? "+" : ""), "birds counted"), kpi(num(t.max), "high count"),
        kpi(shortDate(t.first.list.date), "first seen"), kpi(`${t.seen} / ${t.heard}`, "times by sight / ear"))
        : h("div", { class: "card muted" }, "You haven't recorded this one yet."),
      h("div", { class: "card" }, h("h2", null, "Your photos & sounds", h("span", { class: "muted" }, media.length ? num(media.length) : "")),
        media.length ? gallery(media) : h("p", { class: "muted" }, "Nothing attached yet. Open one of the lists below and drop files onto this bird.")),
      recs.length ? h("div", { class: "grid grid-2" },
        h("div", { class: "card" }, h("h2", null, "When you've found it"),
          Charts.bars(MONTHS.map((m, i) => ({ label: m, value: byMonth[i], tip: `${m}: ${plural(byMonth[i], "list")}` })), { height: 180, ariaLabel: "Lists by month" })),
        h("div", { class: "card" }, h("h2", null, "Where"),
          Charts.hbars([...byState].sort((a, b) => b[1] - a[1]).map(([c, n]) => ({ label: stateName(c), value: n, sub: plural(n, "list") }))))) : null,
      recs.length ? h("div", { class: "card" }, h("h2", null, "Records"), h("div", { class: "table-wrap" }, h("table", null,
        h("thead", null, h("tr", null, h("th", null, "Date"), h("th", null, "Place"), h("th", { class: "num" }, "Count"), h("th", null, "How"), h("th", null, "Notes"), h("th", null, "Media"))),
        h("tbody", null, sorted.map((r) => h("tr", null,
          h("td", { class: "nowrap" }, h("a", { href: "#/list/" + encodeURIComponent(r.list.key) }, shortDate(r.list.date)),
            lifers.has(r.list.key + "|" + id) ? h("span", { class: "badge lifer", style: { marginLeft: "6px" } }, "Lifer") : null),
          h("td", null, r.list.title, h("div", { class: "small muted" }, [countyLabel(r.list.county, r.list.state), r.list.state].filter(Boolean).join(", "))),
          h("td", { class: "num" }, countLabel(r.count)),
          h("td", { class: "small nowrap" }, howLabel(r)),
          h("td", { class: "small" }, r.description),
          h("td", null, Media.strip(Media.for(r.list.key, id), () => App.refresh())))))))) : null);
  },

  /* ---------- Map ---------- */
  _map: { mode: "county", selected: null },

  map() {
    const st = this._map;
    const recs = Data.filter(App.filter);
    const lists = Data.listsFor(App.filter);
    const agg = new Map();
    const add = (k, r) => {
      if (!agg.has(k)) agg.set(k, { species: new Map(), lists: new Set() });
      const a = agg.get(k);
      a.lists.add(r.list);
      if (Data.counts(r) && (!a.species.has(r.taxon.id) || byListTime(r.list, a.species.get(r.taxon.id).list) < 0)) a.species.set(r.taxon.id, r);
    };
    for (const r of recs) {
      if (!r.list.state) continue;
      add("S:" + r.list.state, r);
      if (r.list.county) add("C:" + r.list.state + "|" + countyKey(r.list.county), r);
    }
    for (const l of lists) {
      if (!l.state) continue;
      for (const k of ["S:" + l.state, l.county ? "C:" + l.state + "|" + countyKey(l.county) : null]) {
        if (!k) continue;
        if (!agg.has(k)) agg.set(k, { species: new Map(), lists: new Set() });
        agg.get(k).lists.add(l);
      }
    }
    const keyFor = (region) => {
      if (region.kind === 1) return "S:" + region.code;
      return st.mode === "state" ? "S:" + region.code : "C:" + region.key;
    };
    const bins = st.mode === "state" ? [1, 25, 75, 150, 250, 400] : [1, 5, 15, 40, 80, 150];
    const ramp = [1, 2, 3, 4, 5, 6].map((i) => cssVar(`--ramp-${i}`));
    const colorFor = (n) => { let i = -1; for (let b = 0; b < bins.length; b++) if (n >= bins[b]) i = b; return i < 0 ? null : ramp[i]; };
    const fill = st.mode === "lists" ? () => null : (region) => {
      const a = agg.get(keyFor(region));
      return a && a.lists.size ? colorFor(Math.max(1, a.species.size)) : null;
    };
    const dots = st.mode !== "lists" ? [] : lists.filter((l) => l.lat != null && l.lon != null).map((l) => ({
      x: Geo.mx(l.lon), y: Geo.my(l.lat), r: Math.min(14, 3.5 + Math.sqrt(l.species) * 0.9), item: l,
    }));
    const regionLabel = (region) => {
      if (region.kind === 1) return stateName(region.code);
      return st.mode === "state" ? stateName(region.code) : `${countyLabel(region.name, region.code)}, ${region.code}`;
    };
    const side = h("div", { class: "card side-panel" });
    const showRegion = (region) => {
      const a = agg.get(keyFor(region));
      st.selected = { key: keyFor(region), label: regionLabel(region) };
      renderSide(a);
    };
    const renderSide = (a) => {
      if (!st.selected) {
        side.replaceChildren(h("h2", null, "Explore"),
          h("p", { class: "muted" }, st.mode === "lists" ? "Each dot is a list with coordinates; bigger dots had more species. Click one to open it."
            : "Click a county, state or province to see what you've recorded there. Scroll to zoom, drag to pan."),
          h("p", { class: "small muted" }, `${plural(lists.filter((l) => l.lat != null).length, "list")} have coordinates.`));
        return;
      }
      const sp = a ? [...a.species.values()].sort((x, y) => x.taxon.order - y.taxon.order) : [];
      const ls = a ? [...a.lists].sort((x, y) => byListTime(y, x)) : [];
      side.replaceChildren(
        h("h2", null, st.selected.label),
        h("p", { class: "muted" }, `${plural(sp.length, "species", "species")} · ${plural(ls.length, "list")}`),
        sp.length ? h("details", { open: true }, h("summary", null, "Species"),
          h("ul", { class: "list-plain small" }, sp.map((r) => h("li", null,
            h("a", { href: "#/bird/" + encodeURIComponent(r.taxon.id) }, r.taxon.common), h("span", { class: "muted" }, " · first " + shortDate(r.list.date)))))) : null,
        ls.length ? h("details", null, h("summary", null, "Lists"),
          h("ul", { class: "list-plain small" }, ls.map((l) => h("li", null, h("a", { href: "#/list/" + encodeURIComponent(l.key) }, l.title), h("span", { class: "muted" }, " · " + shortDate(l.date)))))) : null,
        h("button", { class: "small", style: { marginTop: "10px" }, onclick: () => { st.selected = null; renderSide(); } }, "Clear"));
    };
    if (st.selected) renderSide(agg.get(st.selected.key)); else renderSide();

    // Where you've birded: list coordinates, or the middle of each county/state with lists.
    let focus = lists.filter((l) => l.lat != null && l.lon != null).map((l) => ({ x: Geo.mx(l.lon), y: Geo.my(l.lat) }));
    if (!focus.length) {
      focus = Geo.regions.filter((r) => r.kind !== 2 && agg.get(keyFor(r))?.lists.size)
        .flatMap((r) => [{ x: r.minX, y: r.minY }, { x: r.maxX, y: r.maxY }]);
    }
    const mapView = new MapView({
      fill, dots, focus,
      clickableRegion: (region) => st.mode !== "lists",
      tip: (hit) => {
        if (hit.dot) { const l = hit.dot.item; return [h("strong", null, l.title), h("div", null, `${shortDate(l.date)} · ${plural(l.species, "species", "species")}`)]; }
        if (st.mode === "lists") return null;
        const a = agg.get(keyFor(hit.region));
        return [h("strong", null, regionLabel(hit.region)), h("div", null, a?.lists.size ? `${plural(a.species.size, "species", "species")} · ${plural(a.lists.size, "list")}` : "No lists")];
      },
      onClick: (hit) => {
        if (hit.dot) location.hash = "#/list/" + encodeURIComponent(hit.dot.item.key);
        else if (st.mode !== "lists") showRegion(hit.region);
      },
    });
    if (st.mode !== "lists") {
      mapView.setLegend(h("div", null, h("div", null, st.mode === "state" ? "Species per state" : "Species per county"),
        h("div", { class: "ramp" }, ramp.map((c) => h("span", { style: { background: c } }))),
        h("div", { class: "ramp-labels" }, bins.map((b) => h("span", null, b + (b === bins[bins.length - 1] ? "+" : ""))))));
    }
    const seg = h("div", { class: "seg", role: "group", "aria-label": "Map mode" },
      [["county", "Species by county"], ["state", "Species by state"], ["lists", "Lists"]].map(([m, label]) =>
        h("button", { class: st.mode === m ? "on" : "", "aria-pressed": st.mode === m, onclick: () => { st.mode = m; st.selected = null; App.refresh(); } }, label)));
    const counties = [...agg.keys()].filter((k) => k.startsWith("C:")).length;
    const states = [...agg.keys()].filter((k) => k.startsWith("S:")).length;
    return h("div", { class: "stack" },
      h("div", { class: "page-head" }, h("h1", null, "Map"), h("span", { class: "muted" }, `${plural(states, "state or province", "states & provinces")} · ${plural(counties, "county", "counties")}`),
        h("span", { class: "spacer" }), seg, App.filterBar()),
      h("div", { class: "map-layout" }, mapView.el, side));
  },

  /* ---------- Insights ---------- */
  insights() {
    const recs = Data.filter(App.filter);
    const lists = Data.listsFor(App.filter);
    const life = Data.lifeList(App.filter);
    if (!lists.length) return h("div", { class: "stack" }, h("div", { class: "page-head" }, h("h1", null, "Insights"), h("span", { class: "spacer" }), App.filterBar()),
      h("div", { class: "card empty" }, "No lists match this filter."));
    const dated = lists.filter((l) => l.date != null);
    const hours = lists.reduce((n, l) => n + (l.duration || 0), 0) / 60;
    const best = [...lists].sort((a, b) => b.species - a.species)[0];

    // Lists per calendar month across the whole span
    const monthKey = (d) => { const dt = dateOf(d); return dt.getUTCFullYear() * 12 + dt.getUTCMonth(); };
    const perMonth = new Map();
    for (const l of dated) perMonth.set(monthKey(l.date), (perMonth.get(monthKey(l.date)) || 0) + 1);
    const mk = [...perMonth.keys()];
    const monthBars = [];
    if (mk.length) {
      for (let k = Math.min(...mk); k <= Math.max(...mk); k++) {
        const y = Math.floor(k / 12), m = k % 12;
        const label = m === 0 || k === Math.min(...mk) ? `${MONTHS[m]} ${String(y).slice(2)}` : MONTHS[m];
        monthBars.push({ label, value: perMonth.get(k) || 0, tip: `${MONTHS[m]} ${y}: ${plural(perMonth.get(k) || 0, "list")}` });
      }
    }

    // Seasonality: share of each month's lists that have the species
    const monthLists = MONTHS.map((_, i) => dated.filter((l) => monthOf(l.date) === i).length);
    const tallies = Data.tally(recs).filter((t) => t.taxon.countsAsSpecies).sort((a, b) => b.lists - a.lists).slice(0, 30);
    const heatRows = tallies.map((t) => {
      const per = MONTHS.map((_, i) => new Set(t.records.filter((r) => monthOf(r.list.date) === i).map((r) => r.list.key)).size);
      return { label: t.taxon.common, href: "#/bird/" + encodeURIComponent(t.taxon.id), values: per.map((n, i) => (monthLists[i] ? n / monthLists[i] : 0)) };
    });

    // Start times
    const hoursBars = Array.from({ length: 24 }, (_, hr) => {
      const n = lists.filter((l) => l.minute != null && Math.floor(l.minute / 60) === hr).length;
      return { label: hr === 0 ? "12a" : hr < 12 ? hr + "a" : hr === 12 ? "12p" : hr - 12 + "p", value: n, tip: `${timeOfDay(hr * 60)}–${timeOfDay(((hr + 1) % 24) * 60)}: ${plural(n, "list")}` };
    });

    // Sight vs ear
    const how = { both: 0, seen: 0, heard: 0, none: 0 };
    for (const r of recs) how[r.seen && r.heard ? "both" : r.seen ? "seen" : r.heard ? "heard" : "none"]++;
    const earBirds = Data.tally(recs).filter((t) => t.taxon.countsAsSpecies && t.lists >= 2)
      .map((t) => ({ t, share: t.records.filter((r) => r.heard && !r.seen).length / t.lists }))
      .filter((x) => x.share > 0).sort((a, b) => b.share - a.share || b.t.lists - a.t.lists).slice(0, 10);

    // Places
    const places = new Map();
    for (const l of lists) {
      const k = (l.location || l.title).toLowerCase();
      if (!places.has(k)) places.set(k, { name: l.location || l.title, lists: [], species: new Set() });
      const p = places.get(k);
      p.lists.push(l);
      for (const o of l.obs) if (o.taxon.countsAsSpecies) p.species.add(o.taxon.id);
    }
    const topPlaces = [...places.values()].sort((a, b) => b.lists.length - a.lists.length || b.species.size - a.species.size).slice(0, 12);

    // Years
    const firstYear = new Map(Data.lifeList().map((t) => [t.taxon.id, yearOf(t.first.list.date)]));
    const years = [...new Set(dated.map((l) => yearOf(l.date)))].sort((a, b) => b - a).map((y) => {
      const ls = dated.filter((l) => yearOf(l.date) === y);
      const sp = new Set(ls.flatMap((l) => l.obs.filter((o) => Data.counts(o)).map((o) => o.taxon.id)));
      return {
        y, lists: ls.length, hours: ls.reduce((n, l) => n + (l.duration || 0), 0) / 60, species: sp.size,
        lifers: [...sp].filter((id) => firstYear.get(id) === y).length, states: new Set(ls.map((l) => l.state).filter(Boolean)).size,
      };
    });

    const bigCounts = recs.filter((r) => r.count).sort((a, b) => b.count - a.count).slice(0, 10);
    const bigDays = [...lists].sort((a, b) => b.species - a.species).slice(0, 10);

    return h("div", { class: "stack" },
      h("div", { class: "page-head" }, h("h1", null, "Insights"), h("span", { class: "muted" }, App.filterName()), h("span", { class: "spacer" }), App.filterBar()),
      h("div", { class: "kpis" },
        kpi(num(life.length), "species"), kpi(num(lists.length), "lists"), kpi(num(Math.round(hours)), "hours"),
        kpi((recs.filter((r) => r.taxon.countsAsSpecies).length / lists.length).toFixed(1), "species per list"),
        kpi(num(best?.species || 0), "best list"),
        kpi(num(new Set(lists.map((l) => (l.location || l.title).toLowerCase())).size), "places")),
      h("div", { class: "card" }, h("h2", null, App.filter.year || App.filter.state ? `${App.filterName()} growth` : "Life list growth"),
        Charts.growth(growthPoints(life))),
      h("div", { class: "grid grid-2" },
        h("div", { class: "card" }, h("h2", null, "Lists per month"), Charts.bars(monthBars, { height: 200, ariaLabel: "Lists per month" })),
        h("div", { class: "card" }, h("h2", null, "When you start", h("span", { class: "muted" }, "list start times")), Charts.bars(hoursBars, { height: 200, labelEvery: 3, ariaLabel: "Lists by start hour" }))),
      h("div", { class: "card" }, h("h2", null, "Seasonality", h("span", { class: "muted" }, "your 30 most-listed species, share of each month's lists")),
        heatRows.length ? Charts.heat(heatRows, monthLists) : h("p", { class: "muted" }, "Not enough data yet.")),
      h("div", { class: "grid grid-2" },
        h("div", { class: "card" }, h("h2", null, "Eye vs. ear"),
          Charts.hbars([
            { label: "Seen and heard", value: how.both }, { label: "Seen only", value: how.seen },
            { label: "Heard only", value: how.heard, color: "var(--accent)" }, { label: "Not marked", value: how.none, color: "var(--border)" },
          ].map((x) => ({ ...x, sub: `${num(x.value)} (${Math.round((100 * x.value) / Math.max(1, recs.length))}%)` }))),
          earBirds.length ? [h("h3", { style: { marginTop: "16px" } }, "Most often heard only"),
            Charts.hbars(earBirds.map((x) => ({ label: x.t.taxon.common, href: "#/bird/" + encodeURIComponent(x.t.taxon.id), value: x.share, sub: `${Math.round(x.share * 100)}% of ${x.t.lists}`, color: "var(--accent)" })), { max: 1 })] : null),
        h("div", { class: "card" }, h("h2", null, "Favourite places"),
          h("div", { class: "table-wrap" }, h("table", null,
            h("thead", null, h("tr", null, h("th", null, "Place"), h("th", { class: "num" }, "Lists"), h("th", { class: "num" }, "Species"), h("th", null, "Last visit"))),
            h("tbody", null, topPlaces.map((p) => {
              const last = p.lists.reduce((a, b) => (byListTime(a, b) > 0 ? a : b));
              return h("tr", null, h("td", null, p.name), h("td", { class: "num" }, p.lists.length), h("td", { class: "num" }, p.species.size),
                h("td", { class: "small" }, h("a", { href: "#/list/" + encodeURIComponent(last.key) }, shortDate(last.date))));
            })))))),
      h("div", { class: "grid grid-2" },
        h("div", { class: "card" }, h("h2", null, "Biggest lists"),
          Charts.hbars(bigDays.map((l) => ({ label: `${l.title} · ${shortDate(l.date)}`, href: "#/list/" + encodeURIComponent(l.key), value: l.species })))),
        h("div", { class: "card" }, h("h2", null, "Highest counts"),
          Charts.hbars(bigCounts.map((r) => ({ label: `${r.taxon.common} · ${r.list.title}`, href: "#/list/" + encodeURIComponent(r.list.key), value: r.count }))))),
      years.length ? h("div", { class: "card" }, h("h2", null, "Year by year"), h("div", { class: "table-wrap" }, h("table", null,
        h("thead", null, h("tr", null, h("th", null, "Year"), h("th", { class: "num" }, "Lists"), h("th", { class: "num" }, "Hours"), h("th", { class: "num" }, "Species"),
          h("th", { class: "num" }, "New lifers"), h("th", { class: "num" }, "States & provinces"))),
        h("tbody", null, years.map((y) => h("tr", null, h("td", null, y.y), h("td", { class: "num" }, y.lists), h("td", { class: "num" }, Math.round(y.hours)),
          h("td", { class: "num" }, y.species), h("td", { class: "num" }, y.lifers), h("td", { class: "num" }, y.states))))))) : null);
  },

  /* ---------- Media ---------- */
  _media: { kind: "", taxon: "" },

  media() {
    const st = this._media;
    const unlinked = new Set(Media.unlinked().map((m) => m.id));
    let items = Media.all.filter((m) => !unlinked.has(m.id));
    const taxaWithMedia = [...new Set(items.map((m) => m.taxonId))].map((id) => Data.taxa.get(id)).filter(Boolean).sort((a, b) => a.order - b.order);
    if (st.kind) items = items.filter((m) => m.kind === st.kind);
    if (st.taxon) items = items.filter((m) => m.taxonId === st.taxon);
    items = [...items].reverse();
    const taxonSel = h("select", { "aria-label": "Species" }, h("option", { value: "" }, "All species"), taxaWithMedia.map((t) => h("option", { value: t.id }, t.common)));
    taxonSel.value = st.taxon;
    taxonSel.addEventListener("change", () => { st.taxon = taxonSel.value; App.refresh(); });
    const seg = h("div", { class: "seg", role: "group", "aria-label": "Kind" },
      [["", "All"], ["photo", "Photos"], ["audio", "Sounds"], ["video", "Videos"]].map(([k, label]) =>
        h("button", { class: st.kind === k ? "on" : "", "aria-pressed": st.kind === k, onclick: () => { st.kind = k; App.refresh(); } }, label)));
    const orphans = Media.all.filter((m) => unlinked.has(m.id));
    const total = Media.all.reduce((n, m) => n + m.size, 0);
    return h("div", { class: "stack" },
      h("div", { class: "page-head" }, h("h1", null, "Photos & sounds"), h("span", { class: "muted" }, `${plural(Media.all.length, "file")} · ${bytes(total)}`),
        h("span", { class: "spacer" }), seg, taxonSel),
      Media.all.length ? h("div", { class: "card" }, items.length ? gallery(items) : h("p", { class: "muted" }, "Nothing matches."))
        : h("div", { class: "card empty" }, h("h2", null, "No attachments yet"), h("p", null, "Open a list and drop photos, sounds or videos onto a bird."), h("a", { class: "btn", href: "#/lists" }, "Go to lists")),
      orphans.length ? h("div", { class: "card" }, h("h2", null, "Not linked to a list", h("span", { class: "muted" }, num(orphans.length))),
        h("p", { class: "small muted" }, "These were attached to a list or bird that isn't in the backup you loaded (deleted or changed on the phone). They're kept until you delete them."),
        gallery(orphans)) : null);
  },

  /* ---------- Backup & data ---------- */
  data() {
    const stats = h("span", { class: "muted" }, "…");
    navigator.storage?.estimate?.().then((e) => {
      stats.textContent = e?.usage != null ? `Using ${bytes(e.usage)} of browser storage` + (e.quota ? ` (up to ${bytes(e.quota)} available)` : "") : "";
    });
    const persisted = h("span", { class: "muted" });
    navigator.storage?.persisted?.().then((p) => { persisted.textContent = p ? "Protected from automatic clean-up." : "Not yet protected from the browser's automatic clean-up."; });
    const photos = Media.all.filter((m) => m.kind === "photo").length;
    const sounds = Media.all.filter((m) => m.kind === "audio").length;
    const videos = Media.all.filter((m) => m.kind === "video").length;
    return h("div", { class: "stack" },
      h("div", { class: "page-head" }, h("h1", null, "Backup & data")),
      h("div", { class: "card" }, h("h2", null, "Phone backup"),
        Data.loaded ? h("p", null, `Showing ${plural(Data.lists.length, "list")} from `, h("strong", null, Data.fileName || "your backup"),
          Data.exportedAt ? `, saved on the phone ${stamp(Data.exportedAt)}.` : ".") : h("p", null, "No backup loaded yet."),
        h("p", { class: "small muted" }, "Load a newer backup any time: lists are replaced with the phone's latest, and your photos and sounds stay attached. ",
          "Lists are edited on the phone; this page is for reviewing and attaching media."),
        h("div", { class: "drop-zone" }, "Drop a ", h("code", null, ".json"), " backup anywhere on this page, or ",
          h("button", { class: "primary small", onclick: () => Views.chooseBackup() }, "choose a backup file"))),
      h("div", { class: "card" }, h("h2", null, "Your photos & sounds library"),
        h("p", null, `${plural(photos, "photo")}, ${plural(sounds, "recording")}, ${plural(videos, "video")} · ${bytes(Media.all.reduce((n, m) => n + m.size, 0))}`),
        h("p", { class: "small muted" }, "They're stored inside this browser on this computer. Export the library now and then to keep a copy (it includes the phone backup too), ",
          "or to move it to another computer."),
        h("div", { class: "row" },
          h("button", { class: "primary", onclick: () => exportLibrary() }, "Export library (.zip)"),
          h("button", { onclick: async () => { const [f] = await pickFiles(".zip,application/zip", false); if (f) Views.importLibrary(f); } }, "Import library…"),
          h("button", { onclick: () => { if (Data.loaded) exportLifeCsv(Data.lifeList()); } }, "Life list CSV"))),
      h("div", { class: "card" }, h("h2", null, "Storage"),
        h("p", null, stats), h("p", null, persisted, " ",
          h("button", { class: "small", onclick: async () => {
            const ok = await navigator.storage?.persist?.();
            toast(ok ? "The browser will keep this data unless you clear it yourself." : "The browser didn't allow it. Exporting the library keeps a safe copy.");
            App.refresh();
          } }, "Protect my data")),
        h("p", { class: "small muted" }, "Clearing this browser's site data (or “cookies and other site data”) for local files would erase the library, so keep an exported copy.")),
      h("div", { class: "card" }, h("h2", null, "Privacy"),
        h("p", { class: "small" }, "This page runs entirely on your computer. It never uploads your lists, photos or sounds, and its maps are drawn from boundaries built into the file. ",
          "The only network requests are links you choose to open (eBird, Macaulay Library, OpenStreetMap…).")),
      h("div", { class: "card" }, h("h2", null, "Start over"),
        h("p", { class: "small muted" }, "Removes the loaded backup and every attached file from this browser. Your phone isn't affected."),
        h("button", { class: "danger", onclick: async () => {
          if (!(await confirmDialog("Forget everything on this computer?", `This deletes the loaded backup and ${plural(Media.all.length, "attached file")} from this browser. Export the library first if you want to keep them.`, "Delete everything", true))) return;
          await Store.clearAll();
          Data.loaded = false;
          await Media.load();
          location.hash = "#/";
          App.render();
        } }, "Forget everything")));
  },

  async importLibrary(file) {
    try {
      const entries = await Zip.read(file);
      const manifest = entries.find((e) => e.name === "library.json");
      if (!manifest) throw new Error("That zip isn't a Fieldmark library export.");
      const lib = JSON.parse(await (await manifest.blob()).text());
      if (lib.format !== "fieldmark-desktop-library") throw new Error("That zip isn't a Fieldmark library export.");
      const have = new Set(Media.all.map((m) => m.id));
      const byName = new Map(entries.map((e) => [e.name, e]));
      let added = 0;
      for (const m of lib.media || []) {
        if (have.has(m.id)) continue;
        const entry = byName.get(m.file);
        if (!entry) continue;
        const blob = await entry.blob();
        const typed = new File([blob], m.name, { type: m.type || "", lastModified: m.lastModified || Date.now() });
        const rec = { ...m, thumb: m.kind === "photo" ? await makeThumb(typed) : null };
        delete rec.file;
        await Store.addMedia(rec, typed);
        added++;
      }
      let loadedBackup = false;
      if (lib.backup && (!Data.loaded || (lib.backup.exportedAt || 0) > Data.exportedAt)) {
        const text = JSON.stringify(lib.backup);
        Data.load(Data.parse(text), lib.backupFileName || "library backup");
        await Store.setMeta("backup", { text, fileName: lib.backupFileName || "library backup", loadedAt: Date.now() });
        loadedBackup = true;
      }
      await Media.load();
      toast(`Imported ${plural(added, "file")}` + (loadedBackup ? " and the lists in the library" : ""));
      App.render();
    } catch (e) {
      toast(e.message || String(e));
    }
  },
};

/* ---------- shared pieces ---------- */

/** ABA code for sorting by rarity; extinct birds (6) and ones without a code go last. */
function rarityRank(t) { return !t.aba ? -1 : t.aba === 6 ? 0 : t.aba; }

function rarityHeading(t) {
  return {
    1: "Common and widespread (ABA code 1)", 2: "Local or harder to find (ABA code 2)", 3: "Rare, but found every year (ABA code 3)",
    4: "Casual, a handful of records (ABA code 4)", 5: "Accidental, very few records (ABA code 5)", 6: "Extinct or no longer found (ABA code 6)",
  }[t.aba] || "Exotics & birds without a rarity code";
}

function heardOnlyNote(filter = App.filter) {
  if (Data.heardOnlyCounts) return null;
  const left = Data.heardOnly(filter);
  if (!left.length) return null;
  return h("div", { class: "notice small" }, `Counting birds you saw. ${plural(left.length, "species", "species")} you've only heard ` +
    `aren't counted: ${left.slice(0, 8).map((t) => t.taxon.common).join(", ")}${left.length > 8 ? ", \u2026" : ""}.`);
}

function kpi(value, label, href) {
  const inner = [h("div", { class: "v" }, value), h("div", { class: "l" }, label)];
  return href ? h("a", { class: "kpi", href, style: { color: "inherit", textDecoration: "none" } }, inner) : h("div", { class: "kpi" }, inner);
}

function howLabel(o) {
  return o.seen && o.heard ? "Seen & heard" : o.seen ? "Seen" : o.heard ? "Heard" : "";
}

function growthPoints(life) {
  const firsts = life.filter((t) => t.first.list.date != null).map((t) => t.first).sort((a, b) => byListTime(a.list, b.list));
  const pts = [];
  firsts.forEach((r, i) => {
    const tip = [h("strong", null, `#${i + 1} ${r.taxon.common}`), h("div", null, `${shortDate(r.list.date)} · ${r.list.title}`)];
    if (pts.length && pts[pts.length - 1].day === r.list.date) { pts[pts.length - 1].value = i + 1; pts[pts.length - 1].tip = tip; }
    else pts.push({ day: r.list.date, value: i + 1, tip });
  });
  return pts;
}

function listRows(rows) {
  return rows.map((l) => {
    const m = (Media.byList.get(l.key) || []).length;
    return h("tr", { class: "link", onclick: () => { location.hash = "#/list/" + encodeURIComponent(l.key); } },
      h("td", { class: "nowrap" }, h("a", { href: "#/list/" + encodeURIComponent(l.key) }, shortDate(l.date))),
      h("td", { class: "small nowrap" }, timeOfDay(l.minute)),
      h("td", null, l.title, l.inProgress ? h("span", { class: "badge warn", style: { marginLeft: "6px" } }, "in progress") : null),
      h("td", { class: "small" }, [countyLabel(l.county, l.state), l.state].filter(Boolean).join(", ")),
      h("td", { class: "small nowrap" }, duration(l.duration)),
      h("td", { class: "num" }, l.species),
      h("td", { class: "num" }, m || ""));
  });
}

function listTable(rows) {
  return h("div", { class: "table-wrap" }, h("table", null,
    h("thead", null, h("tr", null, h("th", null, "Date"), h("th", null, "Start"), h("th", null, "Place"), h("th", null, "County / state"), h("th", null, "Time"),
      h("th", { class: "num" }, "Species"), h("th", { class: "num" }, "Media"))),
    h("tbody", null, listRows(rows))));
}

function gallery(items) {
  return h("div", { class: "gallery" }, items.map((m, i) => {
    const l = Data.listByKey.get(m.listUuid);
    const t = Data.taxa.get(m.taxonId);
    const url = Media.thumbUrl(m);
    return h("button", { class: "tile", onclick: () => Lightbox.open(items, i, () => App.refresh()), title: m.caption || m.name },
      h("div", { class: "img" }, url ? h("img", { src: url, alt: m.caption || t?.common || m.name, loading: "lazy" }) : h("div", { class: "row" }, icon(m.kind === "audio" ? "audio" : "photo", 28))),
      h("div", { class: "cap" }, h("strong", null, t?.common || "Unknown bird"),
        h("div", { class: "muted" }, l ? `${shortDate(l.date)} · ${l.title}` : m.name),
        m.caption ? h("div", null, m.caption) : null));
  }));
}

function exportLifeCsv(life) {
  const rows = [["Order", "Common name", "Scientific name", "Family", "First date", "First place", "First state", "Last date", "Lists", "Total counted", "High count", "Times seen", "Times heard"]];
  life.forEach((t, i) => rows.push([i + 1, t.taxon.common, t.taxon.sci, t.taxon.family,
    t.first.list.date != null ? dateOf(t.first.list.date).toISOString().slice(0, 10) : "", t.first.list.title, t.first.list.state,
    t.last.list.date != null ? dateOf(t.last.list.date).toISOString().slice(0, 10) : "", t.lists, t.total, t.max, t.seen, t.heard]));
  download(new Blob([toCsv(rows)], { type: "text/csv" }), `${App.filterName()}.csv`);
}

async function exportLibrary() {
  const saved = await Store.getMeta("backup");
  const files = [];
  const meta = [];
  for (const m of Media.all) {
    const blob = await Store.blob(m.id);
    if (!blob) continue;
    const safe = m.name.replace(/[\\/:*?"<>|]+/g, "_").slice(-80);
    const path = `media/${m.id.slice(0, 8)}-${safe}`;
    const { thumb, ...rest } = m;
    meta.push({ ...rest, file: path });
    files.push({ name: path, data: blob, date: new Date(m.lastModified || m.addedAt) });
  }
  const manifest = {
    format: "fieldmark-desktop-library", version: 1, exportedAt: Date.now(),
    backupFileName: saved?.fileName || "", backup: saved?.text ? JSON.parse(saved.text) : null, media: meta,
  };
  toast("Preparing the library…");
  const zip = await Zip.write([{ name: "library.json", data: JSON.stringify(manifest) }, ...files]);
  download(zip, `Fieldmark library ${new Date().toISOString().slice(0, 10)}.zip`);
}
