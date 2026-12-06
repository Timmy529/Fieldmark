"use strict";

/* Your own photos, recordings and videos, attached to a bird on a list. */
const Media = {
  all: [],
  byLink: new Map(),
  byTaxon: new Map(),
  byList: new Map(),
  urls: new Map(),

  async load() {
    this.all = await Store.allMedia();
    this.index();
  },

  index() {
    this.byLink.clear(); this.byTaxon.clear(); this.byList.clear();
    this.all.sort((a, b) => (a.lastModified || a.addedAt) - (b.lastModified || b.addedAt));
    for (const m of this.all) {
      push(this.byLink, m.listUuid + "|" + m.taxonId, m);
      push(this.byTaxon, m.taxonId, m);
      push(this.byList, m.listUuid, m);
    }
    function push(map, k, v) { if (!map.has(k)) map.set(k, []); map.get(k).push(v); }
  },

  for(listKey, taxonId) { return this.byLink.get(listKey + "|" + taxonId) || []; },

  /** Media whose list or bird isn't in the loaded backup (e.g. the list was deleted on the phone). */
  unlinked() {
    return this.all.filter((m) => {
      const l = Data.listByKey.get(m.listUuid);
      return !l || !l.obs.some((o) => o.taxon.id === m.taxonId);
    });
  },

  thumbUrl(m) {
    if (!m.thumb) return null;
    if (!this.urls.has(m.id)) this.urls.set(m.id, URL.createObjectURL(m.thumb));
    return this.urls.get(m.id);
  },

  async add(files, listKey, taxonId) {
    let added = 0, skipped = 0;
    for (const file of files) {
      const kind = kindOf(file);
      if (!kind) { skipped++; continue; }
      const rec = {
        id: newId(), listUuid: listKey, taxonId, kind,
        name: file.name, type: file.type || "", size: file.size, caption: "",
        addedAt: Date.now(), lastModified: file.lastModified || Date.now(),
        thumb: kind === "photo" ? await makeThumb(file) : null,
      };
      await Store.addMedia(rec, file);
      this.all.push(rec);
      added++;
    }
    this.index();
    if (added && navigator.storage?.persist) navigator.storage.persist().catch(() => {});
    if (skipped) toast(`${plural(skipped, "file")} skipped (only photos, audio and video can be attached)`);
    else if (added) toast(`Attached ${plural(added, "file")}`);
    return added;
  },

  async remove(id) {
    await Store.deleteMedia(id);
    this.all = this.all.filter((m) => m.id !== id);
    const u = this.urls.get(id);
    if (u) { URL.revokeObjectURL(u); this.urls.delete(id); }
    this.index();
  },

  async setCaption(m, caption) {
    m.caption = caption;
    await Store.updateMedia(m);
  },

  /** Little thumbnails + chips for a set of media, opening the viewer on click. */
  strip(items, onChange) {
    return h("div", { class: "thumbs" }, items.map((m, i) => {
      const open = () => Lightbox.open(items, i, onChange);
      if (m.kind === "photo") {
        const url = this.thumbUrl(m);
        return h("button", { class: "thumb", title: m.caption || m.name, onclick: open, "aria-label": "Open photo " + m.name },
          url ? h("img", { src: url, alt: m.caption || m.name, loading: "lazy" }) : icon("photo", 22));
      }
      return h("button", { class: "thumb audio", title: m.caption || m.name, onclick: open, "aria-label": "Open " + m.kind + " " + m.name },
        icon(m.kind === "audio" ? "audio" : "photo", 18), h("span", { class: "small" }, m.kind === "audio" ? "Sound" : "Video"));
    }));
  },
};

/** Full-size viewer with caption editing, download and delete. */
const Lightbox = {
  async open(items, index, onChange) {
    let i = index;
    let objectUrl = null;
    const stage = h("div", { class: "stage" });
    const caption = h("input", { type: "text", placeholder: "Add a caption (behaviour, plumage, where it was…)" });
    const meta = h("div", { class: "small", style: { color: "#aab5ab" } });
    const close = () => { overlay.remove(); document.removeEventListener("keydown", onKey); if (objectUrl) URL.revokeObjectURL(objectUrl); onChange?.(); };
    const show = async () => {
      const m = items[i];
      if (objectUrl) URL.revokeObjectURL(objectUrl);
      const blob = await Store.blob(m.id);
      objectUrl = blob ? URL.createObjectURL(blob) : null;
      const list = Data.listByKey.get(m.listUuid);
      const taxon = Data.taxa.get(m.taxonId);
      const media = !objectUrl ? h("p", null, "File missing")
        : m.kind === "photo" ? h("img", { src: objectUrl, alt: m.caption || m.name })
          : m.kind === "audio" ? h("audio", { src: objectUrl, controls: true, autoplay: true })
            : h("video", { src: objectUrl, controls: true, style: { maxWidth: "100%", maxHeight: "70vh" } });
      stage.replaceChildren(media,
        items.length > 1 ? h("button", { class: "nav-btn prev", "aria-label": "Previous", onclick: () => { i = (i - 1 + items.length) % items.length; show(); } }, "‹") : null,
        items.length > 1 ? h("button", { class: "nav-btn next", "aria-label": "Next", onclick: () => { i = (i + 1) % items.length; show(); } }, "›") : null);
      if (m.kind === "photo" && objectUrl && !m.thumb) {
        // HEIC and similar: the browser may not display it, so say so instead of a broken image.
        media.addEventListener("error", () => stage.replaceChildren(h("p", { style: { padding: "40px", textAlign: "center" } },
          "This browser can't display this photo format. Use “Download original” to open it.")));
      }
      caption.value = m.caption || "";
      meta.textContent = [
        taxon?.common, list ? `${list.title} · ${shortDate(list.date)}` : "list not in current backup",
        m.name, bytes(m.size), `${i + 1} of ${items.length}`,
      ].filter(Boolean).join("  ·  ");
    };
    caption.addEventListener("change", () => Media.setCaption(items[i], caption.value.trim()));
    const onKey = (e) => {
      if (e.target === caption) { if (e.key === "Escape") close(); return; }
      if (e.key === "Escape") close();
      if (e.key === "ArrowRight" && items.length > 1) { i = (i + 1) % items.length; show(); }
      if (e.key === "ArrowLeft" && items.length > 1) { i = (i - 1 + items.length) % items.length; show(); }
    };
    const overlay = h("div", { class: "overlay", role: "dialog", "aria-modal": "true", onmousedown: (e) => { if (e.target === overlay) close(); } },
      h("div", { class: "lightbox" }, stage,
        h("div", { class: "info" }, caption, meta,
          h("div", { class: "row" },
            h("button", { onclick: async () => { const m = items[i]; const b = await Store.blob(m.id); if (b) download(b, m.name); } }, "Download original"),
            h("button", {
              class: "danger",
              onclick: async () => {
                if (!(await confirmDialog("Delete this file?", "It will be removed from this computer's Fieldmark library. The original on your camera or phone isn't affected.", "Delete", true))) return;
                await Media.remove(items[i].id);
                items.splice(i, 1);
                if (!items.length) close(); else { i = Math.min(i, items.length - 1); show(); }
              },
            }, "Delete"),
            h("span", { class: "spacer" }),
            h("button", { onclick: close }, "Close")))));
    document.addEventListener("keydown", onKey);
    document.body.append(overlay);
    await show();
  },
};
