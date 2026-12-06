"use strict";

/*
 * Everything this page keeps lives in the browser's IndexedDB on this computer:
 *   meta   - the most recently loaded phone backup and a few settings
 *   media  - one record per attached photo/recording (metadata + small thumbnail)
 *   blobs  - the original files, keyed by the same id
 * Media are linked to a list by its stable id (uuid) and to a bird by its species id, so loading
 * a newer phone backup keeps every attachment in place.
 */
const Store = {
  db: null,
  memory: null, // fallback when the browser won't give a local file page any storage

  async open() {
    try {
      this.db = await new Promise((resolve, reject) => {
        const req = indexedDB.open("fieldmark-desktop", 1);
        req.onupgradeneeded = () => {
          const db = req.result;
          db.createObjectStore("meta", { keyPath: "key" });
          const media = db.createObjectStore("media", { keyPath: "id" });
          media.createIndex("listUuid", "listUuid");
          media.createIndex("taxonId", "taxonId");
          db.createObjectStore("blobs", { keyPath: "id" });
        };
        req.onsuccess = () => resolve(req.result);
        req.onerror = () => reject(req.error);
        req.onblocked = () => reject(new Error("blocked"));
      });
      return true;
    } catch (e) {
      console.warn("IndexedDB unavailable, keeping data in memory only", e);
      this.memory = { meta: new Map(), media: new Map(), blobs: new Map() };
      return false;
    }
  },

  get persistent() { return !this.memory; },

  _tx(stores, mode, fn) {
    if (this.memory) return Promise.resolve(fn(null));
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction(stores, mode);
      let result;
      Promise.resolve(fn(tx)).then((r) => { result = r; }, reject);
      tx.oncomplete = () => resolve(result);
      tx.onerror = () => reject(tx.error);
      tx.onabort = () => reject(tx.error || new Error("Storage transaction aborted"));
    });
  },

  _req(r) {
    return new Promise((resolve, reject) => { r.onsuccess = () => resolve(r.result); r.onerror = () => reject(r.error); });
  },

  async getMeta(key) {
    if (this.memory) return this.memory.meta.get(key);
    return this._tx(["meta"], "readonly", (tx) => this._req(tx.objectStore("meta").get(key)).then((r) => r?.value));
  },

  async setMeta(key, value) {
    if (this.memory) { this.memory.meta.set(key, value); return; }
    return this._tx(["meta"], "readwrite", (tx) => { tx.objectStore("meta").put({ key, value }); });
  },

  async allMedia() {
    if (this.memory) return [...this.memory.media.values()];
    return this._tx(["media"], "readonly", (tx) => this._req(tx.objectStore("media").getAll()));
  },

  async addMedia(record, blob) {
    if (this.memory) { this.memory.media.set(record.id, record); this.memory.blobs.set(record.id, blob); return; }
    return this._tx(["media", "blobs"], "readwrite", (tx) => {
      tx.objectStore("media").put(record);
      tx.objectStore("blobs").put({ id: record.id, blob });
    });
  },

  async updateMedia(record) {
    if (this.memory) { this.memory.media.set(record.id, record); return; }
    return this._tx(["media"], "readwrite", (tx) => { tx.objectStore("media").put(record); });
  },

  async blob(id) {
    if (this.memory) return this.memory.blobs.get(id);
    return this._tx(["blobs"], "readonly", (tx) => this._req(tx.objectStore("blobs").get(id)).then((r) => r?.blob));
  },

  async deleteMedia(id) {
    if (this.memory) { this.memory.media.delete(id); this.memory.blobs.delete(id); return; }
    return this._tx(["media", "blobs"], "readwrite", (tx) => {
      tx.objectStore("media").delete(id);
      tx.objectStore("blobs").delete(id);
    });
  },

  async clearAll() {
    if (this.memory) { this.memory.meta.clear(); this.memory.media.clear(); this.memory.blobs.clear(); return; }
    return this._tx(["meta", "media", "blobs"], "readwrite", (tx) => {
      for (const n of ["meta", "media", "blobs"]) tx.objectStore(n).clear();
    });
  },
};

const newId = () => (crypto.randomUUID ? crypto.randomUUID() : String(Date.now()) + Math.random()).replace(/-/g, "");

/** A ~320px JPEG thumbnail, or null if the browser can't decode the image (e.g. HEIC in Chrome). */
async function makeThumb(file) {
  try {
    const bmp = await createImageBitmap(file);
    const scale = Math.min(1, 320 / Math.max(bmp.width, bmp.height));
    const c = document.createElement("canvas");
    c.width = Math.round(bmp.width * scale);
    c.height = Math.round(bmp.height * scale);
    c.getContext("2d").drawImage(bmp, 0, 0, c.width, c.height);
    bmp.close?.();
    return await new Promise((r) => c.toBlob(r, "image/jpeg", 0.82));
  } catch {
    return null;
  }
}

function kindOf(file) {
  const t = file.type || "";
  const ext = (file.name.split(".").pop() || "").toLowerCase();
  if (t.startsWith("image/") || ["jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "tif", "tiff", "dng"].includes(ext)) return "photo";
  if (t.startsWith("audio/") || ["mp3", "m4a", "wav", "ogg", "oga", "opus", "flac", "aac", "aiff", "aif", "wma"].includes(ext)) return "audio";
  if (t.startsWith("video/") || ["mp4", "mov", "webm", "mkv", "avi"].includes(ext)) return "video";
  return null;
}
