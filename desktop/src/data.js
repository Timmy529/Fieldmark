"use strict";

/*
 * Turns a Fieldmark phone backup (format "fieldmark-backup", v1 or v2) into lists, records and a
 * life list. Species names come from the taxonomy bundled into this page (FM_TAXA), overridden by
 * the names the backup carries (v2), so older and newer backups both read correctly.
 */
const Taxa = (() => {
  const byId = new Map();
  const kindNames = { S: "SPECIES", P: "PROVISIONAL", G: "GENUS", X: "GROUP" };
  for (const [id, order, kind, common, sci, family, aba, code] of window.FM_TAXA || []) {
    byId.set(id, {
      id, order, kind: kindNames[kind] || kind, common, sci, family, aba: aba || null, ebirdCode: code || "",
      countsAsSpecies: kind === "S" || kind === "P",
    });
  }
  return {
    byId,
    get(id) { return byId.get(id); },
    all() { return [...byId.values()]; },
  };
})();

const Data = {
  loaded: false,
  exportedAt: 0,
  fileName: "",
  lists: [],
  listByKey: new Map(),
  taxa: new Map(),
  records: [],
  /** Whether birds only heard count toward life/year/state lists (the phone's setting, from the backup). */
  heardOnlyCounts: true,
  _cache: new Map(),

  /** Parses backup JSON text (throws a friendly error if it isn't one). */
  parse(text) {
    let root;
    try { root = JSON.parse(text); } catch { throw new Error("That file isn't a Fieldmark backup (it isn't JSON)."); }
    if (root?.format !== "fieldmark-backup" || !Array.isArray(root.checklists)) {
      throw new Error("That file isn't a Fieldmark backup. On your phone: Settings → Save a backup.");
    }
    return root;
  },

  load(root, fileName = "") {
    this._cache.clear();
    this.exportedAt = root.exportedAt || 0;
    this.heardOnlyCounts = root.settings?.heardOnlyCounts ?? true;
    this.fileName = fileName;
    const taxa = new Map(Taxa.byId);
    for (const t of root.taxa || []) {
      const base = taxa.get(t.id) || {};
      taxa.set(t.id, {
        ...base,
        id: t.id, order: t.sortOrder ?? base.order ?? 9e9, kind: t.kind || base.kind || "SPECIES",
        common: t.commonName || base.common || t.id, sci: t.scientificName ?? base.sci ?? "",
        family: t.familyCommon || base.family || "", countsAsSpecies: t.countsAsSpecies ?? base.countsAsSpecies ?? true,
        ebirdCode: t.ebirdCode || base.ebirdCode || "", aba: t.abaCode ?? base.aba ?? null,
      });
    }
    for (const t of root.customTaxa || []) {
      taxa.set(t.id, {
        id: t.id, order: t.sortOrder ?? 5e7, kind: "CUSTOM", common: t.commonName, sci: t.scientificName || "",
        family: "Your custom entries", countsAsSpecies: !!t.countsAsSpecies, ebirdCode: "", aba: null, note: t.note || "",
      });
    }
    const lists = [];
    root.checklists.forEach((c, i) => {
      const key = c.uuid || `legacy-${c.createdAt || 0}-${c.dateEpochDay ?? "x"}-${c.startMinuteOfDay ?? "x"}-${i}`;
      const list = {
        key,
        date: c.dateEpochDay ?? null,
        minute: c.startMinuteOfDay ?? null,
        location: c.locationName || "",
        county: c.county || "",
        state: c.state || "",
        lat: c.latitude ?? null,
        lon: c.longitude ?? null,
        accuracy: c.accuracyM ?? null,
        notes: c.notes || "",
        duration: c.durationMinutes ?? null,
        inProgress: !!c.inProgress,
        external: c.externalId || "",
        obs: [],
      };
      for (const o of c.observations || []) {
        let t = taxa.get(o.taxonId);
        if (!t) {
          const sci = o.scientificName || (o.taxonId.startsWith("sp:") ? o.taxonId.slice(3) : "");
          t = {
            id: o.taxonId, order: 9e9, kind: "SPECIES", common: o.commonName || sci || o.taxonId, sci,
            family: "", countsAsSpecies: !/ sp\.|\/| x /.test(o.commonName || sci), ebirdCode: "", aba: null,
          };
          taxa.set(o.taxonId, t);
        }
        list.obs.push({ taxon: t, count: o.count ?? null, seen: !!o.seen, heard: !!o.heard, description: o.description || "" });
      }
      list.obs.sort((a, b) => a.taxon.order - b.taxon.order);
      list.species = list.obs.filter((o) => o.taxon.countsAsSpecies).length;
      list.birds = list.obs.reduce((n, o) => n + (o.count || 0), 0);
      list.title = list.location || [countyLabel(list.county, list.state), stateName(list.state)].filter(Boolean).join(", ") || "Untitled list";
      lists.push(list);
    });
    lists.sort(byListTime);
    this.lists = lists;
    this.listByKey = new Map(lists.map((l) => [l.key, l]));
    this.taxa = taxa;
    this.records = lists.flatMap((l) => l.obs.map((o) => ({ list: l, ...o })));
    this.loaded = true;
  },

  /** Records filtered by year/state; cached per filter. */
  filter({ year = "", state = "" } = {}) {
    const k = `f|${year}|${state}`;
    if (!this._cache.has(k)) {
      this._cache.set(k, this.records.filter((r) =>
        (!year || String(yearOf(r.list.date)) === String(year)) && (!state || r.list.state === state)));
    }
    return this._cache.get(k);
  },

  listsFor(filter = {}) {
    return this.lists.filter((l) =>
      (!filter.year || String(yearOf(l.date)) === String(filter.year)) && (!filter.state || l.state === filter.state));
  },

  /** Per-species summary (first/last record, totals) for the given records, in taxonomic order. */
  tally(records) {
    const m = new Map();
    for (const r of records) {
      const id = r.taxon.id;
      let t = m.get(id);
      if (!t) {
        t = { taxon: r.taxon, first: r, last: r, lists: 0, total: 0, uncounted: 0, max: 0, seen: 0, heard: 0, records: [] };
        m.set(id, t);
      }
      t.lists++;
      t.records.push(r);
      if (r.count == null) t.uncounted++; else { t.total += r.count; t.max = Math.max(t.max, r.count); }
      if (r.seen) t.seen++;
      if (r.heard) t.heard++;
      if (byListTime(r.list, t.first.list) < 0) t.first = r;
      if (byListTime(r.list, t.last.list) > 0) t.last = r;
    }
    return [...m.values()].sort((a, b) => a.taxon.order - b.taxon.order);
  },

  /** Whether a record adds its species to life lists; unmarked records (eBird imports) count. */
  counts(r) {
    return r.taxon.countsAsSpecies && (this.heardOnlyCounts || r.seen || !r.heard);
  },

  setHeardOnlyCounts(value) {
    this.heardOnlyCounts = value;
    this._cache.clear();
  },

  /** Species on the life (or year/state) list; "first" is the first record that counts. */
  lifeList(filter = {}) {
    const k = `life|${filter.year || ""}|${filter.state || ""}`;
    if (!this._cache.has(k)) {
      this._cache.set(k, this.tally(this.filter(filter)).filter((t) => t.taxon.countsAsSpecies).flatMap((t) => {
        const counting = t.records.filter((r) => this.counts(r));
        if (!counting.length) return [];
        return [{ ...t, first: counting.reduce((a, b) => (byListTime(a.list, b.list) <= 0 ? a : b)) }];
      }));
    }
    return this._cache.get(k);
  },

  /** Species left off the life list because they were only heard. */
  heardOnly(filter = {}) {
    const on = new Set(this.lifeList(filter).map((t) => t.taxon.id));
    return this.tally(this.filter(filter)).filter((t) => t.taxon.countsAsSpecies && !on.has(t.taxon.id));
  },

  /** First-ever record keys, for "Lifer" badges. */
  liferKeys() {
    if (!this._cache.has("liferKeys")) {
      this._cache.set("liferKeys", new Set(this.lifeList().map((t) => t.first.list.key + "|" + t.taxon.id)));
    }
    return this._cache.get("liferKeys");
  },

  years() { return [...new Set(this.lists.map((l) => yearOf(l.date)).filter((y) => y != null))].sort((a, b) => b - a); },
  states() { return [...new Set(this.lists.map((l) => l.state).filter(Boolean))].sort((a, b) => stateName(a).localeCompare(stateName(b))); },
};

/** Oldest first; lists without a date go last. */
function byListTime(a, b) {
  const da = a.date ?? Infinity, db = b.date ?? Infinity;
  if (da !== db) return da < db ? -1 : 1;
  return (a.minute ?? -1) - (b.minute ?? -1);
}

/** Links out to reference sites for a species. */
function speciesLinks(t) {
  const links = [];
  if (t.ebirdCode) {
    links.push(["eBird species page", `https://ebird.org/species/${t.ebirdCode}`]);
    links.push(["Macaulay Library photos", `https://search.macaulaylibrary.org/catalog?taxonCode=${t.ebirdCode}&mediaType=photo&sort=rating_rank_desc`]);
    links.push(["Macaulay Library sounds", `https://search.macaulaylibrary.org/catalog?taxonCode=${t.ebirdCode}&mediaType=audio&sort=rating_rank_desc`]);
  }
  if (t.kind === "SPECIES" || t.kind === "PROVISIONAL") {
    const web = t.common.replace(/['’]/g, "");
    links.push(["All About Birds", "https://www.allaboutbirds.org/guide/" + encodeURIComponent(web.replace(/ /g, "_"))]);
  }
  if (t.sci && t.kind !== "CUSTOM") {
    const q = t.sci.replace(/ sp\.$/, "");
    links.push(["Xeno-canto recordings", "https://xeno-canto.org/explore?query=" + encodeURIComponent(q)]);
    links.push(["Wikipedia", "https://en.wikipedia.org/wiki/" + encodeURIComponent(q.replace(/ /g, "_"))]);
  }
  return links;
}
