"use strict";

/* Hand-rolled SVG/HTML charts. Each returns an element that re-renders itself when resized. */
const Charts = (() => {
  function responsive(render, height) {
    const box = h("div", { style: { width: "100%", minHeight: height + "px" } });
    let lastW = 0;
    const draw = () => {
      const w = Math.floor(box.clientWidth);
      if (!w || w === lastW) return;
      lastW = w;
      box.replaceChildren(render(w));
    };
    new ResizeObserver(draw).observe(box);
    requestAnimationFrame(draw);
    return box;
  }

  function niceTicks(max, count = 4) {
    if (max <= 0) return [0, 1];
    const raw = max / count;
    const mag = 10 ** Math.floor(Math.log10(raw));
    const step = [1, 2, 2.5, 5, 10].map((m) => m * mag).find((s) => s >= raw) || raw;
    const ticks = [];
    for (let v = 0; v <= max + step * 0.001; v += step) ticks.push(Math.round(v * 1000) / 1000);
    if (ticks[ticks.length - 1] < max) ticks.push(ticks[ticks.length - 1] + step);
    return ticks;
  }

  function yAxis(g, ticks, y, x0, x1) {
    const grid = s("g", { class: "grid" });
    const labels = s("g");
    for (const t of ticks) {
      grid.append(s("line", { x1: x0, x2: x1, y1: y(t), y2: y(t) }));
      labels.append(s("text", { x: x0 - 6, y: y(t) + 4, "text-anchor": "end" }, num(t)));
    }
    g.append(grid, labels);
  }

  /** Cumulative step line over dates. points: [{ day, value, tip }] sorted by day. */
  function growth(points, { height = 240 } = {}) {
    return responsive((W) => {
      const m = { l: 44, r: 12, t: 10, b: 26 };
      const svg = s("svg", { class: "chart", width: W, height, role: "img", "aria-label": "Life list growth over time" });
      if (!points.length) return svg;
      const d0 = points[0].day, d1 = Math.max(points[points.length - 1].day, d0 + 30);
      const maxV = points[points.length - 1].value;
      const ticks = niceTicks(maxV);
      const x = (d) => m.l + ((d - d0) / (d1 - d0)) * (W - m.l - m.r);
      const y = (v) => height - m.b - (v / ticks[ticks.length - 1]) * (height - m.t - m.b);
      yAxis(svg, ticks, y, m.l, W - m.r);
      // x ticks: years, or months when the span is short
      const span = d1 - d0;
      const startDate = dateOf(d0);
      const xt = s("g");
      if (span > 540) {
        for (let yr = startDate.getUTCFullYear() + 1; ; yr++) {
          const d = Date.UTC(yr, 0, 1) / dayMs;
          if (d > d1) break;
          xt.append(s("line", { x1: x(d), x2: x(d), y1: height - m.b, y2: height - m.b + 4, stroke: "currentColor", class: "axis" }),
            s("text", { x: x(d), y: height - 6, "text-anchor": "middle" }, yr));
        }
      } else {
        const step = span > 200 ? 3 : 1;
        for (let k = 1; ; k += step) {
          const dt = new Date(Date.UTC(startDate.getUTCFullYear(), startDate.getUTCMonth() + k, 1));
          const d = dt.getTime() / dayMs;
          if (d > d1) break;
          xt.append(s("text", { x: x(d), y: height - 6, "text-anchor": "middle" }, fmtMonthYear.format(dt)));
        }
      }
      svg.append(xt);
      let path = `M${x(d0)},${y(0)}`;
      for (const p of points) path += `H${x(p.day)}V${y(p.value)}`;
      path += `H${x(d1)}`;
      svg.append(s("path", { class: "area", d: path + `V${y(0)}Z`, opacity: 0.6 }), s("path", { class: "line", d: path }));
      const dot = s("circle", { class: "hover-dot", r: 5, cx: 0, cy: 0, visibility: "hidden" });
      svg.append(dot);
      svg.addEventListener("mousemove", (e) => {
        const r = svg.getBoundingClientRect();
        const day = d0 + ((e.clientX - r.left - m.l) / (W - m.l - m.r)) * (d1 - d0);
        let best = points[0];
        for (const p of points) if (Math.abs(p.day - day) < Math.abs(best.day - day)) best = p;
        dot.setAttribute("visibility", "visible");
        dot.setAttribute("cx", x(best.day));
        dot.setAttribute("cy", y(best.value));
        Tip.show(best.tip, e.clientX, e.clientY);
      });
      svg.addEventListener("mouseleave", () => { Tip.hide(); dot.setAttribute("visibility", "hidden"); });
      return svg;
    }, height);
  }

  /** Vertical bars. items: [{ label, value, tip, alt }]. */
  function bars(items, { height = 200, labelEvery = 1, ariaLabel = "Bar chart" } = {}) {
    return responsive((W) => {
      const m = { l: 40, r: 8, t: 10, b: 26 };
      const svg = s("svg", { class: "chart", width: W, height, role: "img", "aria-label": ariaLabel });
      const maxV = Math.max(1, ...items.map((i) => i.value));
      const ticks = niceTicks(maxV);
      const y = (v) => height - m.b - (v / ticks[ticks.length - 1]) * (height - m.t - m.b);
      yAxis(svg, ticks, y, m.l, W - m.r);
      const bw = (W - m.l - m.r) / Math.max(1, items.length);
      const every = Math.max(labelEvery, Math.ceil(items.length / Math.max(1, Math.floor((W - m.l) / 46))));
      items.forEach((it, i) => {
        const x = m.l + i * bw;
        const bh = height - m.b - y(it.value);
        if (it.value > 0) {
          const rect = s("rect", {
            class: "bar" + (it.alt ? " alt" : ""), x: x + bw * 0.15, width: Math.max(1, bw * 0.7), y: y(it.value), height: Math.max(1, bh), rx: 2,
          });
          rect.addEventListener("mousemove", (e) => Tip.show(it.tip || `${it.label}: ${num(it.value)}`, e.clientX, e.clientY));
          rect.addEventListener("mouseleave", () => Tip.hide());
          svg.append(rect);
        }
        if (i % every === 0) svg.append(s("text", { x: x + bw / 2, y: height - 8, "text-anchor": "middle" }, it.label));
      });
      return svg;
    }, height);
  }

  /** Horizontal bars as HTML rows (long labels wrap nicely). items: [{ label, value, sub, href }]. */
  function hbars(items, { max } = {}) {
    const top = max ?? Math.max(1, ...items.map((i) => i.value));
    return h("div", { class: "hbars" }, items.map((it) =>
      h("div", { style: { display: "grid", gridTemplateColumns: "minmax(120px, 38%) 1fr auto", gap: "10px", alignItems: "center", padding: "3px 0" } },
        h("div", { style: { overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }, title: it.label },
          it.href ? h("a", { href: it.href }, it.label) : it.label),
        h("div", { style: { background: "var(--surface-2)", borderRadius: "4px", height: "12px" } },
          h("div", { style: { width: `${(100 * it.value) / top}%`, height: "100%", borderRadius: "4px", background: it.color || "var(--primary)" } })),
        h("div", { class: "num small", style: { minWidth: "3ch" } }, it.sub ?? num(it.value)))));
  }

  /** Species x month grid of reporting frequency (share of that month's lists with the species). */
  function heat(rows, monthLists) {
    const ramp = [1, 2, 3, 4, 5, 6].map((i) => `var(--ramp-${i})`);
    const color = (f) => (f <= 0 ? "var(--surface-2)" : ramp[Math.min(5, Math.floor(f * 6))]);
    return h("div", { class: "table-wrap" },
      h("table", { class: "heat" },
        h("thead", null, h("tr", null, h("th"), MONTHS.map((mo, i) => h("th", { title: `${monthLists[i]} lists` }, mo)))),
        h("tbody", null, rows.map((r) => h("tr", null,
          h("td", { class: "name" }, h("a", { href: r.href }, r.label)),
          r.values.map((f, i) => {
            const td = h("td", { class: "cell", style: { background: monthLists[i] ? color(f) : "transparent" } });
            td.addEventListener("mousemove", (e) => Tip.show(
              monthLists[i] ? `${r.label}, ${MONTHS[i]}: on ${Math.round(f * 100)}% of ${plural(monthLists[i], "list")}` : `No lists in ${MONTHS[i]}`,
              e.clientX, e.clientY));
            td.addEventListener("mouseleave", () => Tip.hide());
            return td;
          }))))),
      h("div", { class: "legend" },
        h("span", null, "Share of lists:"),
        ["<17%", "17–33%", "33–50%", "50–67%", "67–83%", "83%+"].map((t, i) => h("span", null, h("span", { class: "sw", style: { background: ramp[i] } }), t))));
  }

  return { growth, bars, hbars, heat, niceTicks };
})();
