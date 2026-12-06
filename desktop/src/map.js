"use strict";

/*
 * An offline map: US counties, US states and Canadian provinces drawn on a canvas from the
 * boundaries embedded in this page (FM_GEO_B64, built by tools/build_geo.py). No map tiles are
 * fetched, so your birding spots never leave this computer.
 */
const Geo = (() => {
  let regions = null;

  const mx = (lon) => (lon + 180) / 360;
  const my = (lat) => 0.5 - Math.log(Math.tan(Math.PI / 4 + (lat * Math.PI) / 360)) / (2 * Math.PI);

  function decode() {
    const bin = Uint8Array.from(atob(window.FM_GEO_B64 || ""), (c) => c.charCodeAt(0));
    if (bin.length < 10) return [];
    const dv = new DataView(bin.buffer);
    let p = 4;
    const scale = dv.getUint32(p); p += 4;
    const count = dv.getUint16(p); p += 2;
    const dec = new TextDecoder();
    const varint = () => {
      let n = 0, shift = 0, b;
      do { b = bin[p++]; n += (b & 0x7f) * 2 ** shift; shift += 7; } while (b & 0x80);
      return n;
    };
    const unzig = (n) => (n % 2 ? -(n + 1) / 2 : n / 2);
    const out = [];
    for (let i = 0; i < count; i++) {
      const kind = bin[p++];
      const code = String.fromCharCode(bin[p], bin[p + 1]); p += 2;
      const nlen = bin[p++];
      const name = dec.decode(bin.subarray(p, p + nlen)); p += nlen;
      p += 16; // lat/lon bbox (recomputed in map units below)
      const ringCount = dv.getUint16(p); p += 2;
      const rings = [];
      let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
      for (let r = 0; r < ringCount; r++) {
        const n = varint();
        const pts = new Float64Array(n * 2);
        let lat = 0, lon = 0;
        for (let k = 0; k < n; k++) {
          lat += unzig(varint());
          lon += unzig(varint());
          const x = mx(lon / scale), y = my(lat / scale);
          pts[2 * k] = x; pts[2 * k + 1] = y;
          if (x < minX) minX = x; if (x > maxX) maxX = x;
          if (y < minY) minY = y; if (y > maxY) maxY = y;
        }
        rings.push(pts);
      }
      const path = new Path2D();
      for (const pts of rings) {
        path.moveTo(pts[0], pts[1]);
        for (let k = 2; k < pts.length; k += 2) path.lineTo(pts[k], pts[k + 1]);
        path.closePath();
      }
      const key = kind === 0 ? code + "|" + countyKey(name) : code;
      out.push({ kind, code, name, key, rings, path, minX, minY, maxX, maxY });
    }
    return out;
  }

  function contains(region, x, y) {
    if (x < region.minX || x > region.maxX || y < region.minY || y > region.maxY) return false;
    let inside = false;
    for (const pts of region.rings) {
      for (let i = 0, j = pts.length - 2; i < pts.length; j = i, i += 2) {
        const yi = pts[i + 1], yj = pts[j + 1];
        if ((yi > y) !== (yj > y) && x < ((pts[j] - pts[i]) * (y - yi)) / (yj - yi) + pts[i]) inside = !inside;
      }
    }
    return inside;
  }

  return {
    mx, my,
    get regions() { if (!regions) regions = decode(); return regions; },
    contains,
  };
})();

class MapView {
  /**
   * opts.fill(region) -> CSS color or null, opts.dots -> [{ x, y, r, item }],
   * opts.tip(target) -> content, opts.onClick(target), where target is { region } or { dot }.
   */
  constructor(opts) {
    this.opts = opts;
    this.canvas = h("canvas", { "aria-label": "Map of your birding", role: "img" });
    this.legend = h("div", { class: "map-legend hidden" });
    this.el = h("div", { class: "map-box" }, this.canvas,
      h("div", { class: "map-controls" },
        h("button", { title: "Zoom in", "aria-label": "Zoom in", onclick: () => this.zoomBy(1.6) }, "+"),
        h("button", { title: "Zoom out", "aria-label": "Zoom out", onclick: () => this.zoomBy(1 / 1.6) }, "−"),
        h("button", { title: "Fit to your lists", "aria-label": "Fit to your lists", onclick: () => { this.fitDefault(); this.draw(); } }, "⌖")),
      this.legend);
    this.view = { x: 0.2, y: 0.35, scale: 2000 };
    this.hover = null;
    this.colors = {};
    this._raf = 0;
    this._wire();
    new ResizeObserver(() => this._resize()).observe(this.el);
  }

  setData({ fill, dots }) {
    if (fill) this.opts.fill = fill;
    if (dots) this.opts.dots = dots;
    this.draw();
  }

  setLegend(content) {
    this.legend.replaceChildren(...(content ? [content] : []));
    this.legend.classList.toggle("hidden", !content);
  }

  fitDefault() {
    // Fit to the dots, else to opts.focus points (where you've birded), else the lower 48.
    const dots = (this.opts.dots || []).length ? this.opts.dots : this.opts.focus || [];
    let b;
    if (dots.length) {
      b = dots.reduce((a, d) => ({ minX: Math.min(a.minX, d.x), maxX: Math.max(a.maxX, d.x), minY: Math.min(a.minY, d.y), maxY: Math.max(a.maxY, d.y) }),
        { minX: Infinity, maxX: -Infinity, minY: Infinity, maxY: -Infinity });
      const pad = Math.max(b.maxX - b.minX, b.maxY - b.minY, 0.004) * 0.25;
      b = { minX: b.minX - pad, maxX: b.maxX + pad, minY: b.minY - pad, maxY: b.maxY + pad };
    } else {
      b = { minX: Geo.mx(-125), maxX: Geo.mx(-66), minY: Geo.my(50), maxY: Geo.my(24) };
    }
    this.fit(b);
  }

  fit(b) {
    const W = this.el.clientWidth || 800, H = this.el.clientHeight || 500;
    const scale = Math.min(W / (b.maxX - b.minX), H / (b.maxY - b.minY));
    this.view = { x: (b.minX + b.maxX) / 2, y: (b.minY + b.maxY) / 2, scale: Math.min(Math.max(scale, 700), 400000) };
  }

  zoomBy(f, sx, sy) {
    const W = this.el.clientWidth, H = this.el.clientHeight;
    sx ??= W / 2; sy ??= H / 2;
    const [wx, wy] = this.toWorld(sx, sy);
    const scale = Math.min(Math.max(this.view.scale * f, 600), 600000);
    this.view.scale = scale;
    this.view.x = wx - (sx - W / 2) / scale;
    this.view.y = wy - (sy - H / 2) / scale;
    this.draw();
  }

  toWorld(sx, sy) {
    const W = this.el.clientWidth, H = this.el.clientHeight;
    return [this.view.x + (sx - W / 2) / this.view.scale, this.view.y + (sy - H / 2) / this.view.scale];
  }

  toScreen(wx, wy) {
    const W = this.el.clientWidth, H = this.el.clientHeight;
    return [(wx - this.view.x) * this.view.scale + W / 2, (wy - this.view.y) * this.view.scale + H / 2];
  }

  _resize() {
    const dpr = window.devicePixelRatio || 1;
    const W = this.el.clientWidth, H = this.el.clientHeight;
    if (!W || !H) return;
    this.canvas.width = Math.round(W * dpr);
    this.canvas.height = Math.round(H * dpr);
    if (!this._fitted) { this._fitted = true; this.fitDefault(); }
    this.draw();
  }

  draw() {
    if (this._raf) return;
    this._raf = requestAnimationFrame(() => { this._raf = 0; this._draw(); });
  }

  _draw() {
    const ctx = this.canvas.getContext("2d");
    const dpr = window.devicePixelRatio || 1;
    const W = this.el.clientWidth, H = this.el.clientHeight;
    if (!W || !H) return;
    const c = {
      water: cssVar("--water"), land: cssVar("--land"), line: cssVar("--land-line"), state: cssVar("--state-line"),
      dot: cssVar("--dot"), hover: cssVar("--text"), surface: cssVar("--surface"),
    };
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.fillStyle = c.water;
    ctx.fillRect(0, 0, this.canvas.width, this.canvas.height);
    const { x, y, scale } = this.view;
    const k = scale * dpr;
    ctx.setTransform(k, 0, 0, k, (W / 2 - x * scale) * dpr, (H / 2 - y * scale) * dpr);
    const [vx0, vy0] = this.toWorld(0, 0), [vx1, vy1] = this.toWorld(W, H);
    const visible = (r) => r.maxX >= vx0 && r.minX <= vx1 && r.maxY >= vy0 && r.minY <= vy1;
    const px = 1 / k;
    const regions = Geo.regions;
    const showCountyLines = scale > 2500;
    for (const r of regions) {
      if (r.kind === 2 || !visible(r)) continue;
      const col = this.opts.fill?.(r) || c.land;
      ctx.fillStyle = col;
      ctx.fill(r.path, "evenodd");
      // A hairline in the same colour hides antialiasing seams between neighbours.
      ctx.lineWidth = px * (showCountyLines ? 0.6 : 0.8);
      ctx.strokeStyle = showCountyLines && r.kind === 0 ? c.line : col;
      ctx.stroke(r.path);
    }
    ctx.strokeStyle = c.state;
    ctx.lineWidth = px * 1.1;
    for (const r of regions) {
      if ((r.kind === 2 || r.kind === 1) && visible(r)) ctx.stroke(r.path);
    }
    if (this.hover?.region) {
      ctx.strokeStyle = c.hover;
      ctx.lineWidth = px * 2.2;
      ctx.stroke(this.hover.region.path);
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    for (const d of this.opts.dots || []) {
      const [sx, sy] = this.toScreen(d.x, d.y);
      if (sx < -20 || sy < -20 || sx > W + 20 || sy > H + 20) continue;
      ctx.beginPath();
      ctx.arc(sx, sy, d.r, 0, Math.PI * 2);
      ctx.fillStyle = c.dot;
      ctx.globalAlpha = this.hover?.dot === d ? 1 : 0.78;
      ctx.fill();
      ctx.globalAlpha = 1;
      ctx.lineWidth = this.hover?.dot === d ? 2.5 : 1;
      ctx.strokeStyle = c.surface;
      ctx.stroke();
    }
  }

  hitTest(sx, sy) {
    const dots = this.opts.dots || [];
    for (let i = dots.length - 1; i >= 0; i--) {
      const d = dots[i];
      const [dx, dy] = this.toScreen(d.x, d.y);
      if ((dx - sx) ** 2 + (dy - sy) ** 2 <= (d.r + 3) ** 2) return { dot: d };
    }
    const [wx, wy] = this.toWorld(sx, sy);
    for (const r of Geo.regions) {
      if (r.kind !== 2 && Geo.contains(r, wx, wy)) return { region: r };
    }
    return null;
  }

  _wire() {
    const cv = this.canvas;
    let drag = null;
    cv.addEventListener("pointerdown", (e) => {
      drag = { x: e.clientX, y: e.clientY, vx: this.view.x, vy: this.view.y, moved: false };
      cv.setPointerCapture(e.pointerId);
    });
    cv.addEventListener("pointermove", (e) => {
      const r = cv.getBoundingClientRect();
      if (drag) {
        const dx = e.clientX - drag.x, dy = e.clientY - drag.y;
        if (Math.abs(dx) + Math.abs(dy) > 3) { drag.moved = true; cv.classList.add("dragging"); }
        this.view.x = drag.vx - dx / this.view.scale;
        this.view.y = drag.vy - dy / this.view.scale;
        this.draw();
        Tip.hide();
        return;
      }
      const hit = this.hitTest(e.clientX - r.left, e.clientY - r.top);
      const changed = (hit?.region || null) !== (this.hover?.region || null) || (hit?.dot || null) !== (this.hover?.dot || null);
      this.hover = hit;
      if (changed) this.draw();
      const tip = hit && this.opts.tip?.(hit);
      if (tip) Tip.show(tip, e.clientX, e.clientY); else Tip.hide();
      cv.style.cursor = hit?.dot || (hit?.region && this.opts.clickableRegion?.(hit.region)) ? "pointer" : "";
    });
    cv.addEventListener("pointerup", (e) => {
      const wasDrag = drag?.moved;
      drag = null;
      cv.classList.remove("dragging");
      if (wasDrag) return;
      const r = cv.getBoundingClientRect();
      const hit = this.hitTest(e.clientX - r.left, e.clientY - r.top);
      if (hit) this.opts.onClick?.(hit);
    });
    cv.addEventListener("pointerleave", () => { Tip.hide(); if (this.hover) { this.hover = null; this.draw(); } });
    cv.addEventListener("wheel", (e) => {
      e.preventDefault();
      const r = cv.getBoundingClientRect();
      this.zoomBy(Math.exp(-e.deltaY * 0.0015), e.clientX - r.left, e.clientY - r.top);
    }, { passive: false });
    cv.addEventListener("dblclick", (e) => {
      const r = cv.getBoundingClientRect();
      this.zoomBy(2, e.clientX - r.left, e.clientY - r.top);
    });
  }
}
