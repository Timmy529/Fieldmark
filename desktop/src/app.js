"use strict";

const App = {
  filter: { year: "", state: "" },
  routes: [
    ["", "Overview"], ["lists", "Lists"], ["species", "Life list"], ["map", "Map"],
    ["insights", "Insights"], ["media", "Photos & sounds"], ["data", "Backup & data"],
  ],

  async boot() {
    this.applyTheme(localStorageGet("fm-theme"));
    this.buildChrome();
    const durable = await Store.open();
    try {
      const saved = await Store.getMeta("backup");
      if (saved?.text) Data.load(Data.parse(saved.text), saved.fileName);
    } catch (e) {
      console.warn("Couldn't read the saved backup", e);
    }
    await Media.load();
    if (!durable) {
      document.querySelector("main").before(h("div", { style: { maxWidth: "1240px", margin: "12px auto 0", padding: "0 16px" } },
        h("div", { class: "notice" }, "This browser won't let a page opened from a file keep data, so anything you load or attach " +
          "here is forgotten when you close the tab. Open this file in Chrome or Edge to keep your library.")));
    }
    window.addEventListener("hashchange", () => this.render());
    this.wireDragAndDrop();
    this.render();
  },

  buildChrome() {
    const themeBtn = h("button", { class: "icon-btn", title: "Switch light/dark", "aria-label": "Switch light or dark theme", onclick: () => this.toggleTheme() });
    this.themeBtn = themeBtn;
    this.updateThemeIcon();
    this.nav = h("nav", { class: "nav", "aria-label": "Sections" },
      this.routes.map(([r, label]) => h("a", { href: "#/" + r, dataset: { route: r } }, label)));
    document.body.prepend(h("header", { class: "topbar" },
      h("div", { class: "topbar-inner" },
        h("a", { class: "brand", href: "#/" }, icon("bird", 22), h("span", null, "Fieldmark Desktop")),
        this.nav, themeBtn)));
  },

  applyTheme(theme) {
    if (theme === "light" || theme === "dark") document.documentElement.dataset.theme = theme;
    else delete document.documentElement.dataset.theme;
  },

  isDark() {
    const t = document.documentElement.dataset.theme;
    return t ? t === "dark" : matchMedia("(prefers-color-scheme: dark)").matches;
  },

  toggleTheme() {
    const next = this.isDark() ? "light" : "dark";
    this.applyTheme(next);
    localStorageSet("fm-theme", next);
    this.updateThemeIcon();
    this.render();
  },

  updateThemeIcon() { this.themeBtn?.replaceChildren(icon(this.isDark() ? "sun" : "moon", 18)); },

  route() {
    const parts = location.hash.replace(/^#\/?/, "").split("/").map(decodeURIComponent);
    return { name: parts[0] || "", arg: parts.slice(1).join("/") };
  },

  render() {
    const { name, arg } = this.route();
    for (const a of this.nav.querySelectorAll("a")) {
      const r = a.dataset.route;
      a.classList.toggle("active", r === name || (r === "lists" && name === "list") || (r === "species" && name === "bird"));
    }
    const main = document.querySelector("main");
    Tip.hide();
    let view;
    if (!Data.loaded && !["data"].includes(name)) view = Views.welcome();
    else {
      switch (name) {
        case "lists": view = Views.lists(); break;
        case "list": view = Views.list(arg); break;
        case "species": view = Views.species(); break;
        case "bird": view = Views.bird(arg); break;
        case "map": view = Views.map(); break;
        case "insights": view = Views.insights(); break;
        case "media": view = Views.media(); break;
        case "data": view = Views.data(); break;
        default: view = Views.overview();
      }
    }
    main.replaceChildren(view);
    const title = this.routes.find(([r]) => r === name)?.[1];
    document.title = title && name ? `${title} · Fieldmark Desktop` : "Fieldmark Desktop";
    if (!this._keepScroll) window.scrollTo(0, 0);
    this._keepScroll = false;
  },

  /** Re-render without jumping to the top (after attaching or editing). */
  refresh() { this._keepScroll = true; const y = scrollY; this.render(); window.scrollTo(0, y); },

  async loadBackupFile(file) {
    const text = await file.text();
    const root = Data.parse(text);
    Data.load(root, file.name);
    await Store.setMeta("backup", { text, fileName: file.name, loadedAt: Date.now() });
    const orphans = Media.unlinked().length;
    toast(`Loaded ${plural(Data.lists.length, "list")} from ${file.name}` + (orphans ? ` · ${orphans} attachment(s) no longer match a list` : ""));
  },

  /** Year/state filter used by the life list, map and insights. */
  filterBar(onChange) {
    const yearSel = h("select", { "aria-label": "Year" },
      h("option", { value: "" }, "All years"), Data.years().map((y) => h("option", { value: y }, y)));
    const stateSel = h("select", { "aria-label": "State or province" },
      h("option", { value: "" }, "All states & provinces"), Data.states().map((c) => h("option", { value: c }, stateName(c))));
    // Starts at the phone's "Count birds only heard" setting; changing it here only affects this page.
    const ruleSel = h("select", { "aria-label": "What counts toward species totals", title: "What counts toward species totals" },
      h("option", { value: "yes" }, "Seen or heard"), h("option", { value: "no" }, "Seen only"));
    yearSel.value = this.filter.year;
    stateSel.value = this.filter.state;
    ruleSel.value = Data.heardOnlyCounts ? "yes" : "no";
    const changed = () => {
      this.filter = { year: yearSel.value, state: stateSel.value };
      if ((ruleSel.value === "yes") !== Data.heardOnlyCounts) Data.setHeardOnlyCounts(ruleSel.value === "yes");
      onChange ? onChange() : this.refresh();
    };
    yearSel.addEventListener("change", changed);
    stateSel.addEventListener("change", changed);
    ruleSel.addEventListener("change", changed);
    return h("div", { class: "row" }, yearSel, stateSel, ruleSel);
  },

  filterName() {
    const { year, state } = this.filter;
    if (year && state) return `${year} ${stateName(state)} list`;
    if (year) return `${year} year list`;
    if (state) return `${stateName(state)} list`;
    return "Life list";
  },

  wireDragAndDrop() {
    let depth = 0;
    const hasFiles = (e) => [...(e.dataTransfer?.types || [])].includes("Files");
    window.addEventListener("dragenter", (e) => { if (hasFiles(e)) { depth++; document.body.classList.add("dragging"); } });
    window.addEventListener("dragleave", (e) => { if (hasFiles(e) && --depth <= 0) { depth = 0; document.body.classList.remove("dragging"); } });
    window.addEventListener("dragover", (e) => { if (hasFiles(e)) e.preventDefault(); });
    window.addEventListener("drop", async (e) => {
      depth = 0;
      document.body.classList.remove("dragging");
      if (!hasFiles(e)) return;
      e.preventDefault();
      const files = [...e.dataTransfer.files];
      // A backup dropped anywhere loads; media dropped outside a bird's row asks which bird.
      const backup = files.find((f) => /\.json$/i.test(f.name));
      if (backup) {
        try { await this.loadBackupFile(backup); this.render(); } catch (err) { toast(err.message); }
        return;
      }
      const lib = files.find((f) => /\.zip$/i.test(f.name));
      if (lib) { Views.importLibrary(lib); return; }
      const { name, arg } = this.route();
      if (name === "list" && Data.listByKey.has(arg)) Views.attachToList(Data.listByKey.get(arg), files);
      else if (files.length) toast("Open a list, then drop photos or recordings on a bird to attach them.");
    });
  },
};

function localStorageGet(k) { try { return localStorage.getItem(k); } catch { return null; } }
function localStorageSet(k, v) { try { localStorage.setItem(k, v); } catch { /* storage blocked */ } }

document.addEventListener("DOMContentLoaded", () => App.boot());
