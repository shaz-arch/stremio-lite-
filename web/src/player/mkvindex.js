// An MKV's own index: where each key frame sits, and its chapters. Read with two or three small requests, and then a
// key frame with one more, for that picture alone (core of the apps' Previews.kt and Chapters.kt).

import { inside, num, uint } from './mkvsubs.js';

const utf8 = new TextDecoder(), SEEK = 0x114D9B74, INFO = 0x1549A966, TRACKS = 0x1654AE6B, CUES = 0x1C53BB6B, CHAPTERS = 0x1043A770, CLUSTER = 0x1F43B675;
const box = (b, at) => { const i = num(b, at, true), s = i && !i.bad && num(b, at + i.n); return s && !s.bad ? { id: i.v, size: s.v, from: at + i.n + s.n, end: at + i.n + s.n + s.v } : null; };
const one = (b, id) => { for (const [i, v] of inside(b)) if (i === id) return v; return null; };

export class MkvIndex {
  /** [read]: (from, length) gives those bytes. */
  constructor(read) { this.read = read; this.guess = 192 << 10; this.chapters = []; }

  async open() {
    const head = await this.read(0, 128 << 10), top = box(head, 0); if (top?.id !== 0x1A45DFA3) throw new Error('not an MKV');
    const seg = box(head, top.end); if (seg?.id !== 0x18538067) throw new Error('no film in it');
    this.start = seg.from; const at = {}, got = {};
    for (let p = seg.from; p < head.length - 12;) {
      const b = box(head, p); if (!b || b.id === CLUSTER) break; if (!at[b.id]) at[b.id] = p - seg.from; if (b.end > head.length) break;
      got[b.id] = head.subarray(b.from, b.end);
      if (b.id === SEEK) for (const [i, s] of inside(got[SEEK])) if (i === 0x4DBB) { const what = one(s, 0x53AB), where = one(s, 0x53AC); if (what && where) at[uint(what)] ??= uint(where); }
      p = b.end;
    }
    const whole = async (id, most) => { if (got[id]) return got[id]; if (at[id] == null) return null; const from = this.start + at[id], b = box(await this.read(from, 16), 0); if (b?.id !== id || !(b.size > 0 && b.size <= most)) return null; return (await this.read(from, b.end)).subarray(b.from); };
    this.whole = whole; const info = await whole(INFO, 1 << 16), tracks = await whole(TRACKS, 1 << 20), scale = info && one(info, 0x2AD7B1); this.scale = scale ? uint(scale) : 1e6;
    if (tracks) for (const [i, t] of inside(tracks)) if (i === 0xAE && this.track == null && uint(one(t, 0x83) || []) === 1) this.track = uint(one(t, 0xD7)), this.packed = !!one(t, 0x6D80);
    return this;
  }

  /** The chapters you'd see: [{ at (seconds), name }]; none if there's only one. */
  async names() {
    const b = await this.whole(CHAPTERS, 1 << 20), out = [], ed = b && one(b, 0x45B9); if (!ed) return out;
    for (const [i, c] of inside(ed)) if (i === 0xB6) { const at = one(c, 0x91), off = one(c, 0x98), said = one(c, 0x80), name = said && one(said, 0x85); if (at && !(off && uint(off) === 1)) out.push({ at: uint(at) / 1e9, name: name ? utf8.decode(name).replace(/\0+$/, '').trim() : '' }); }
    return out.length > 1 ? out.sort((a, b) => a.at - b.at) : [];
  }

  /** Every key frame's time (seconds) and place. */
  async keys() {
    if (this.track == null || this.packed) throw new Error('an unusual MKV');
    const b = await this.whole(CUES, 16 << 20), out = []; if (!b) throw new Error('no index in the file');
    for (const [i, p] of inside(b)) { if (i !== 0xBB) continue; const t = one(p, 0xB3); if (!t) continue;
      for (const [k, v] of inside(p)) if (k === 0xB7) { const tr = one(v, 0xF7), c = one(v, 0xF1), r = one(v, 0xF0); if (tr && c && uint(tr) === this.track) out.push({ at: uint(t) * this.scale / 1e9, cluster: uint(c), in: r ? uint(r) : -1 }); } }
    if (out.length < 4) throw new Error('too short an index in the file'); return out;
  }

  /** One key frame's bytes, as they're stored; null if it isn't where the index says. */
  async picture(k) {
    const abs = this.start + k.cluster; let buf = await this.read(abs, Math.min(8 << 20, (k.in >= 0 ? k.in + 32 : 64) + this.guess));
    const more = async (to) => { if (to <= buf.length) return; const rest = await this.read(abs + buf.length, to - buf.length), all = new Uint8Array(buf.length + rest.length); all.set(buf); all.set(rest, buf.length); buf = all; };
    const top = box(buf, 0); if (top?.id !== CLUSTER) return null;
    let b = null;
    if (k.in >= 0) { await more(top.from + k.in + 12); b = box(buf, top.from + k.in); }
    else for (let p = top.from; !b && p - top.from < 4 << 20;) { await more(p + 24); const x = box(buf, p); if (!x) return null; const inner = x.id === 0xA0 ? box(buf, x.from)?.from : x.id === 0xA3 ? x.from : -1; if (inner >= 0 && num(buf, inner)?.v === this.track) b = x; p = x.end; }
    if (!b || !(b.size < 16 << 20)) return null; await more(b.end);
    let block = buf.subarray(b.from, b.end); if (b.id === 0xA0) block = one(block, 0xA1); else if (b.id !== 0xA3) return null;
    const t = block && num(block, 0); if (!t || t.v !== this.track || block[t.n + 2] & 6) return null;
    const frame = block.slice(t.n + 3); this.guess = Math.min(4 << 20, Math.max(48 << 10, Math.round(this.guess * 0.7 + frame.length * 0.375))); return frame;
  }
}
