"use strict";

/* Small DOM + formatting helpers shared by every view. */

function h(tag, attrs, ...children) {
  const el = tag === "svg" || attrs?.svg ? document.createElementNS("http://www.w3.org/2000/svg", tag) : document.createElement(tag);
  if (attrs) {
    for (const [k, v] of Object.entries(attrs)) {
      if (v == null || v === false || k === "svg") continue;
      if (k.startsWith("on") && typeof v === "function") el.addEventListener(k.slice(2).toLowerCase(), v);
      else if (k === "class") el.setAttribute("class", v);
      else if (k === "style" && typeof v === "object") Object.assign(el.style, v);
      else if (k === "dataset") Object.assign(el.dataset, v);
      else if (k in el && !(el instanceof SVGElement) && k !== "list" && k !== "form") el[k] = v;
      else el.setAttribute(k, v === true ? "" : v);
    }
  }
  append(el, children);
  return el;
}

function append(el, children) {
  for (const c of children.flat(Infinity)) {
    if (c == null || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return el;
}

/** SVG element builder. */
function s(tag, attrs, ...children) {
  const el = document.createElementNS("http://www.w3.org/2000/svg", tag);
  if (attrs) for (const [k, v] of Object.entries(attrs)) {
    if (v == null) continue;
    if (k.startsWith("on") && typeof v === "function") el.addEventListener(k.slice(2).toLowerCase(), v);
    else el.setAttribute(k, v);
  }
  return append(el, children);
}

const ICONS = {
  bird: "M21 7.5c-1.4 0-2.6.6-3.4 1.6L14 6c-.9-.8-2.1-1.1-3.3-.8L4 7l5 1.5L6 13c-1.6 2.4-.5 5.6 2.2 6.5l.8.3V22h2v-2h3v2h2v-2.6c2.4-1.1 4-3.5 4-6.2V11h2V9.5c0-1.1-.9-2-2-2zM18 11a1 1 0 110-2 1 1 0 010 2z",
  sun: "M12 7a5 5 0 100 10 5 5 0 000-10zm0-5l1.5 3h-3L12 2zm0 20l-1.5-3h3L12 22zM2 12l3-1.5v3L2 12zm20 0l-3 1.5v-3L22 12zM4.9 4.9l3.2 1-2.1 2.1-1.1-3.1zm14.2 14.2l-3.2-1 2.1-2.1 1.1 3.1zM4.9 19.1l1-3.2 2.1 2.1-3.1 1.1zM19.1 4.9l-1 3.2-2.1-2.1 3.1-1.1z",
  moon: "M20 14.5A8.5 8.5 0 019.5 4a8.5 8.5 0 1010.5 10.5z",
  photo: "M4 5h3l2-2h6l2 2h3a1 1 0 011 1v13a1 1 0 01-1 1H4a1 1 0 01-1-1V6a1 1 0 011-1zm8 3a5 5 0 100 10 5 5 0 000-10zm0 2a3 3 0 110 6 3 3 0 010-6z",
  audio: "M12 3v10.6A4 4 0 1014 17V7h4V3h-6z",
  attach: "M16.5 6v11.5a4 4 0 01-8 0V5a2.5 2.5 0 015 0v10.5a1 1 0 01-2 0V6H10v9.5a2.5 2.5 0 005 0V5a4 4 0 00-8 0v12.5a5.5 5.5 0 0011 0V6h-1.5z",
  pin: "M12 2a7 7 0 00-7 7c0 5.3 7 13 7 13s7-7.7 7-13a7 7 0 00-7-7zm0 9.5A2.5 2.5 0 1112 6.5a2.5 2.5 0 010 5z",
  external: "M14 3h7v7h-2V6.4l-9.3 9.3-1.4-1.4L17.6 5H14V3zM5 5h6v2H5v12h12v-6h2v6a2 2 0 01-2 2H5a2 2 0 01-2-2V7a2 2 0 012-2z",
};

function icon(name, size = 18) {
  return s("svg", { width: size, height: size, viewBox: "0 0 24 24", "aria-hidden": "true", fill: "currentColor" }, s("path", { d: ICONS[name] }));
}

const STATES = {
  AL: "Alabama", AK: "Alaska", AZ: "Arizona", AR: "Arkansas", CA: "California", CO: "Colorado", CT: "Connecticut",
  DE: "Delaware", DC: "District of Columbia", FL: "Florida", GA: "Georgia", HI: "Hawaii", ID: "Idaho", IL: "Illinois",
  IN: "Indiana", IA: "Iowa", KS: "Kansas", KY: "Kentucky", LA: "Louisiana", ME: "Maine", MD: "Maryland",
  MA: "Massachusetts", MI: "Michigan", MN: "Minnesota", MS: "Mississippi", MO: "Missouri", MT: "Montana",
  NE: "Nebraska", NV: "Nevada", NH: "New Hampshire", NJ: "New Jersey", NM: "New Mexico", NY: "New York",
  NC: "North Carolina", ND: "North Dakota", OH: "Ohio", OK: "Oklahoma", OR: "Oregon", PA: "Pennsylvania",
  RI: "Rhode Island", SC: "South Carolina", SD: "South Dakota", TN: "Tennessee", TX: "Texas", UT: "Utah",
  VT: "Vermont", VA: "Virginia", WA: "Washington", WV: "West Virginia", WI: "Wisconsin", WY: "Wyoming",
};
const PROVINCES = {
  AB: "Alberta", BC: "British Columbia", MB: "Manitoba", NB: "New Brunswick", NL: "Newfoundland and Labrador",
  NS: "Nova Scotia", NT: "Northwest Territories", NU: "Nunavut", ON: "Ontario", PE: "Prince Edward Island",
  QC: "Quebec", SK: "Saskatchewan", YT: "Yukon",
};
const isProvince = (code) => code in PROVINCES;
const stateName = (code) => STATES[code] || PROVINCES[code] || code || "";

/** Same normalisation as the phone app, so "Travis" and "Travis County" group together. */
function countyKey(county) {
  return String(county || "").trim().toLowerCase().replace(/ (county|parish|borough)$/, "").trim();
}

function countyLabel(county, state) {
  if (!county) return "";
  if (/(county|parish|borough|city|area)$/i.test(county)) return county;
  if (state === "LA") return county + " Parish";
  if (state in STATES && state !== "AK") return county + " County";
  return county;
}

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const dayMs = 86400000;
const fmtLong = new Intl.DateTimeFormat(undefined, { weekday: "short", month: "short", day: "numeric", year: "numeric", timeZone: "UTC" });
const fmtShort = new Intl.DateTimeFormat(undefined, { month: "short", day: "numeric", year: "numeric", timeZone: "UTC" });
const fmtMonthYear = new Intl.DateTimeFormat(undefined, { month: "short", year: "numeric", timeZone: "UTC" });
const fmtStamp = new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" });
const nf = new Intl.NumberFormat();

const dateOf = (epochDay) => new Date(epochDay * dayMs);
const longDate = (d) => (d == null ? "No date" : fmtLong.format(dateOf(d)));
const shortDate = (d) => (d == null ? "No date" : fmtShort.format(dateOf(d)));
const yearOf = (d) => (d == null ? null : dateOf(d).getUTCFullYear());
const monthOf = (d) => (d == null ? null : dateOf(d).getUTCMonth());
const stamp = (ms) => fmtStamp.format(new Date(ms));
const num = (n) => nf.format(n);

function timeOfDay(minute) {
  if (minute == null) return "";
  const hh = Math.floor(minute / 60), mm = minute % 60;
  const d = new Date(Date.UTC(2000, 0, 1, hh, mm));
  return d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit", timeZone: "UTC" });
}

function duration(min) {
  if (min == null) return "";
  const hh = Math.floor(min / 60), mm = min % 60;
  return hh === 0 ? `${mm} min` : mm === 0 ? `${hh} h` : `${hh} h ${mm} min`;
}

function bytes(n) {
  if (n < 1024) return n + " B";
  if (n < 1024 ** 2) return (n / 1024).toFixed(0) + " KB";
  if (n < 1024 ** 3) return (n / 1024 ** 2).toFixed(1) + " MB";
  return (n / 1024 ** 3).toFixed(2) + " GB";
}

const plural = (n, one, many = one + "s") => `${num(n)} ${n === 1 ? one : many}`;
const countLabel = (c) => (c == null ? "X" : num(c));

function debounce(fn, ms) {
  let t;
  return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); };
}

let toastTimer;
function toast(message) {
  const el = document.getElementById("toast");
  el.textContent = message;
  el.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove("show"), 3200);
}

function download(blob, name) {
  const url = URL.createObjectURL(blob);
  const a = h("a", { href: url, download: name });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60000);
}

function pickFiles(accept, multiple = true) {
  return new Promise((resolve) => {
    const input = h("input", { type: "file", accept, multiple, style: { display: "none" } });
    input.addEventListener("change", () => { resolve([...input.files]); input.remove(); });
    document.body.append(input);
    input.click();
  });
}

/** A modal dialog; `build(close)` returns its content. Resolves with whatever close() is given. */
function modal(build, { className = "modal" } = {}) {
  return new Promise((resolve) => {
    const overlay = h("div", { class: "overlay", role: "dialog", "aria-modal": "true" });
    const close = (value) => { overlay.remove(); document.removeEventListener("keydown", onKey); resolve(value); };
    const onKey = (e) => { if (e.key === "Escape") close(undefined); };
    overlay.addEventListener("mousedown", (e) => { if (e.target === overlay) close(undefined); });
    document.addEventListener("keydown", onKey);
    const box = h("div", { class: className }, build(close));
    overlay.append(box);
    document.body.append(overlay);
    box.querySelector("button.primary, input, select, button")?.focus();
  });
}

function confirmDialog(title, text, okLabel = "OK", danger = false) {
  return modal((close) => [
    h("h2", null, title),
    h("p", null, text),
    h("div", { class: "actions" },
      h("button", { onclick: () => close(false) }, "Cancel"),
      h("button", { class: danger ? "primary danger" : "primary", onclick: () => close(true) }, okLabel)),
  ]);
}

/** Shared floating tooltip for charts and the map. */
const Tip = {
  el: null,
  show(html, x, y) {
    if (!this.el) { this.el = h("div", { class: "tip" }); document.body.append(this.el); }
    this.el.replaceChildren(...(Array.isArray(html) ? html : [html]));
    this.el.style.display = "block";
    const r = this.el.getBoundingClientRect();
    let left = x + 14, top = y + 14;
    if (left + r.width > innerWidth - 8) left = x - r.width - 14;
    if (top + r.height > innerHeight - 8) top = y - r.height - 14;
    this.el.style.left = Math.max(8, left) + "px";
    this.el.style.top = Math.max(8, top) + "px";
  },
  hide() { if (this.el) this.el.style.display = "none"; },
};

function cssVar(name) {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
}

function csvCell(v) {
  const t = v == null ? "" : String(v);
  return /[",\r\n]/.test(t) ? '"' + t.replace(/"/g, '""') + '"' : t;
}
const toCsv = (rows) => rows.map((r) => r.map(csvCell).join(",")).join("\r\n") + "\r\n";
