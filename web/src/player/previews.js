// The small pictures shown while you move about. Made here from the film's own key frames: each is one small request for
// that frame alone, turned into a picture by the browser. In the apps' order (Previews.kt): where you're moving to, round
// where it plays, spread over the film, then the rest. A film's pictures are kept in this browser for another time.

import { ALL_FORMATS, CustomSource, EncodedPacketSink, Input } from 'mediabunny';
import { log } from './log.js';
import { MkvIndex } from './mkvindex.js';

const WIDE = 320, SPREAD = 96, KEPT = 'stremonino-previews', FILMS = 12;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const within = (p, ms) => Promise.race([p, new Promise((_, no) => setTimeout(() => no(new Error('no picture came')), ms))]);

/** 0…n-1, coarse to fine. */
export function coarse(from, to) { const n = to - from + 1, out = new Set(); if (n <= 0) return []; for (let st = 1 << Math.ceil(Math.log2(n)); st >= 1; st >>= 1) for (let i = 0; i < n; i += st) out.add(from + i); return [...out]; }
/** Seconds between pictures: every 10, wider for a film past 66 minutes, and 30 for a heavy one. */
export const spacing = (length, bytes) => Math.max(length > 0 && bytes * 8 / length / 1e6 >= 20 ? 30 : 10, Math.ceil(length / 400));

export class Previews {
  /** [film]: opened. [id]: what to keep them under. [busy]: whether the film itself needs the line. [changed]: told as they come. */
  constructor(film, id, { busy, where, changed, pictures = true }) {
    Object.assign(this, { film, id, busy, where, changed, wanted: pictures, focus: null, way: 0, pictures: [], note: '', chapters: [], bytes: 0, made: 0, n: 0, over: false, stop: new AbortController() });
  }

  async start() {
    const t0 = performance.now();
    try {
      await this.#index(); if (this.over || !this.wanted) return;
      if (!globalThis.VideoDecoder) throw new Error('this browser has no way to make them');
      this.setup = await this.film.picture.track.getDecoderConfig(); const ok = await VideoDecoder.isConfigSupported(this.setup).catch(() => null); if (!ok?.supported) throw new Error('this browser can\'t make them from this kind of picture');
      await this.#kept(); const had = this.made; await this.#run();
      if (this.made > had) log.add(`previews: ${this.made - had} pictures in ${Math.round((performance.now() - t0) / 1000)} s, ${Math.round(this.bytes / 1048576)} MB`);
    } catch (e) { if (!this.over) { this.note = this.made ? 'previews stopped part way' : 'no previews for this one'; log.add('previews: ' + (e.message || e)); this.changed(); } }
    this.#shut();
  }

  /** Where you're moving to (seconds), or null once you've settled. */
  move(t) { if (t != null && this.focus != null && t !== this.focus) this.way = Math.sign(t - this.focus); this.focus = t; }
  /** The nearest picture there is to [t]. */
  at(t) { if (!this.n) return null; const c = Math.min(this.n - 1, Math.max(0, Math.floor(t / this.step))); for (let d = 0; d <= 12; d++) for (const i of [c - d, c + d]) if (this.pictures[i]) return this.pictures[i]; return null; }
  get line() { return this.note || (this.n ? this.made < this.n ? `previews ${Math.floor(this.made * 100 / this.n)}%` : 'previews ✓' : ''); }

  close() { if (this.over) return; this.over = true; this.stop.abort(); this.#shut(); this.#keep(); }
  #shut() { if (this.dec && this.dec.state !== 'closed') this.dec.close(); this.dec = null; this.input?.dispose(); this.input = null; }

  // ── The file ──

  async #index() {
    const read = async (from, length) => { const b = await this.film.link.bit(from, length, this.stop.signal); this.bytes += b.length; return b; };
    if (/matroska|webm/i.test(this.film.kind)) {
      const m = await new MkvIndex(read).open(); this.chapters = await m.names().catch(() => []); if (this.chapters.length) this.changed(); if (!this.wanted) return;
      const keys = await m.keys(); this.get = (t) => { let lo = 0, hi = keys.length - 1; while (lo < hi) { const x = (lo + hi) >> 1; if (keys[x].at < t) lo = x + 1; else hi = x; } if (lo && t - keys[lo - 1].at < keys[lo].at - t) lo--; return { id: lo, at: keys[lo].at, bytes: () => m.picture(keys[lo]) }; };
    } else if (this.wanted) {
      const size = await this.film.link.size(); this.input = new Input({ formats: ALL_FORMATS, source: new CustomSource({ getSize: () => size, read: (a, b) => read(a, b - a), prefetchProfile: 'none', maxCacheSize: 16 << 20, handleUnhandledError: () => {} }) });
      const [track] = await this.input.getVideoTracks(), sink = new EncodedPacketSink(track); this.get = async (t) => { const p = await sink.getKeyPacket(t) ?? await sink.getFirstKeyPacket(); return { id: p.timestamp, at: p.timestamp, bytes: async () => p.data }; };
    }
    if (!this.wanted) return; const length = this.film.length; this.step = spacing(length, await this.film.link.size()); this.n = Math.floor(length / this.step) + 1; this.done = Array(this.n).fill(false);
    this.spread = Array.from({ length: SPREAD }, (_, i) => Math.min(this.n - 1, Math.floor(length * (i + 0.5) / SPREAD / this.step))); this.all = coarse(0, this.n - 1);
  }

  // ── One picture ──

  #open() {
    this.dec = new VideoDecoder({ output: (f) => { if (this.frame) f.close(); else this.frame = f; }, error: (e) => { this.bad = e; } });
    this.dec.configure({ ...this.setup, optimizeForLatency: true }); this.bad = null;
  }
  async #turn(bytes) {
    if (!this.dec || this.dec.state !== 'configured') this.#open(); this.frame = null;
    try {
      this.dec.decode(new EncodedVideoChunk({ type: 'key', timestamp: 0, data: bytes })); await within(this.dec.flush(), 5000); const f = this.frame; if (!f) throw this.bad || new Error('no picture came');
      const w = WIDE, h = Math.max(2, Math.round(WIDE * f.displayHeight / f.displayWidth)); this.canvas ??= new OffscreenCanvas(w, h); if (this.canvas.height !== h) this.canvas.height = h;
      const c = this.canvas.getContext('2d', { alpha: false }); c.imageSmoothingQuality = 'medium'; c.drawImage(f, 0, 0, w, h); return await this.canvas.convertToBlob({ type: 'image/jpeg', quality: 0.72 });
    } catch (e) { if (this.dec?.state !== 'closed') this.dec?.close(); this.dec = null; throw e; } finally { this.frame?.close(); this.frame = null; }
  }

  // ── The order, and the run ──

  #next() {
    if (this.film.link.lost) return null;
    const open = (i) => i >= 0 && i < this.n && !this.done[i], f = this.focus;
    if (f != null) { const s = Math.floor(f / this.step), near = [...(this.way ? [0, 1, 2].map((j) => s + j * this.way) : []), s, s - 1, s + 1, s - 2, s + 2, s - 3, s + 3].find(open); if (near != null) return near; }
    if (this.onlyMoving || this.busy() || Date.now() < (this.quiet || 0)) return null;
    const p = Math.floor(this.where() / this.step); return coarse(Math.max(0, p - 1), Math.min(this.n - 1, p + 12)).find(open) ?? this.spread.find(open) ?? this.all.find(open) ?? null;
  }

  async #run() {
    const seen = new Map(), again = new Set(); let misses = 0, fresh = 0; const began = this.bytes;
    while (!this.over && this.made < this.n) {
      const i = this.#next(); if (i == null) { await sleep(200); continue; }
      let blob = null, bad = null;
      try { const k = await this.get(i * this.step); if (Math.abs(k.at - i * this.step) <= Math.max(12, this.step * 0.6)) { if (!seen.has(k.id)) { const b = await k.bytes(); if (b) seen.set(k.id, await this.#turn(b)); } blob = seen.get(k.id) || null; } } catch (e) { bad = e; }
      if (this.over) return;
      if (bad) { if (++misses >= 8) throw bad; log.add(`previews: missed one (${bad.message || bad})`); this.quiet = Date.now() + 1000 * 2 ** misses; if (!again.has(i)) { again.add(i); await sleep(500); continue; } } else misses = 0;
      this.done[i] = true; this.made++; if (blob) { this.pictures[i] = blob; fresh++; } this.changed(i);
      // On mobile data, a heavy film's are only made where you move.
      const line = navigator.connection; if (fresh === 6 && !this.onlyMoving && (line?.type === 'cellular' || line?.saveData)) { const mb = (this.bytes - began) / 6 * this.n / 1048576; if (mb > 40) { this.onlyMoving = true; this.note = 'previews where you move (mobile data)'; log.add(`previews: on mobile data, only where you move (all of them would be about ${Math.round(mb)} MB)`); this.changed(); } }
    }
    if (!this.pictures.some(Boolean)) this.note = 'no previews for this one'; this.changed(); this.#keep();
  }

  // ── Kept for another time ──

  get #name() { return new URL('kept-previews/' + encodeURIComponent(this.id), location.origin + '/').href; }
  async #kept() {
    if (!this.id || !globalThis.caches) return;
    try {
      const r = await (await caches.open(KEPT)).match(this.#name), of = r && JSON.parse(r.headers.get('x-of')); if (!of || of.step !== this.step || Math.abs(of.length - this.film.length) > 3) return;
      const b = await r.blob(); let at = 0; for (const [i, size] of of.each) { if (i < this.n && !this.done[i]) { this.done[i] = true; this.made++; if (size) this.pictures[i] = b.slice(at, at + size, 'image/jpeg'); } at += size; }
      this.saved = this.made; log.add(`previews: ${this.made} kept from before`); this.changed();
    } catch { /* made again */ }
  }
  async #keep() {
    if (!this.id || !globalThis.caches || !this.done || this.made < 4 || this.made === this.saved) return; this.saved = this.made;
    try {
      const each = [], bits = []; this.done.forEach((d, i) => { if (d) { each.push([i, this.pictures[i]?.size || 0]); if (this.pictures[i]) bits.push(this.pictures[i]); } });
      const c = await caches.open(KEPT); await c.delete(this.#name); await c.put(this.#name, new Response(new Blob(bits), { headers: { 'x-of': JSON.stringify({ step: this.step, length: this.film.length, each }) } }));
      for (const k of (await c.keys()).slice(0, -FILMS)) await c.delete(k);
    } catch { /* there's no room, or it isn't allowed: made again next time */ }
  }
}
