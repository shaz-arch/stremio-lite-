// The subtitles inside an MKV, picked out of the film's own bytes as they go by: nothing more is downloaded for them.
// The library that reads the film passes them over, so this looks at the same bytes and keeps only what's a subtitle.

const ID = { EBML: 0x1A45DFA3, SEGMENT: 0x18538067, INFO: 0x1549A966, SCALE: 0x2AD7B1, TRACKS: 0x1654AE6B, CLUSTER: 0x1F43B675, TIME: 0xE7, SIMPLE: 0xA3, GROUP: 0xA0, BLOCK: 0xA1, LASTS: 0x9B };
const TEXT = { 'S_TEXT/UTF8': 'srt', 'S_TEXT/ASCII': 'srt', 'S_TEXT/ASS': 'ass', 'S_TEXT/SSA': 'ass', 'S_ASS': 'ass', 'S_SSA': 'ass', 'S_TEXT/WEBVTT': 'vtt' };
const utf8 = new TextDecoder();

/** A Matroska number: its value and how many bytes it took; null if there aren't enough yet. [whole]: with its marker, as ids are. */
export function num(b, at, whole) {
  if (at >= b.length) return null;
  let n = 1, mark = 0x80; while (n <= 8 && !(b[at] & mark)) { n++; mark >>= 1; }
  if (n > 8) return { bad: true }; if (at + n > b.length) return null;
  let v = whole ? b[at] : b[at] & (mark - 1), ones = !whole && v === mark - 1;
  for (let i = 1; i < n; i++) { v = v * 256 + b[at + i]; ones = ones && b[at + i] === 255; }
  return { v: ones ? Infinity : v, n };
}
export const uint = (b) => b.reduce((v, x) => v * 256 + x, 0);
const trimmed = (b) => utf8.decode(b).replace(/\0+$/, '');
/** The boxes directly inside [b]: [id, bytes] each. */
export function* inside(b) { for (let at = 0; at < b.length;) { const i = num(b, at, true); if (!i || i.bad) return; const s = num(b, at + i.n); if (!s || s.bad) return; at += i.n + s.n; const end = Math.min(b.length, at + s.v); yield [i.v, b.subarray(at, end)]; at = end; } }

export class MkvSubs {
  /** [onTracks]: told once they're known. [onCue]: (track, cue) for each line found. */
  constructor(onTracks = () => {}, onCue = () => {}) { this.onTracks = onTracks; this.onCue = onCue; this.tracks = null; this.scale = 1e6; this.next = -1; this.#fresh(0, false); }

  #fresh(at, lost) { this.left = new Uint8Array(0); this.pos = at; this.skip = 0; this.lost = lost; this.time = null; this.group = null; }

  /** The film's bytes from [at] on, in whatever pieces they come. */
  feed(at, bytes) {
    if (this.over) return;
    if (at !== this.next) this.#fresh(at, at !== 0);
    this.next = at + bytes.length;
    if (this.skip >= bytes.length) { this.skip -= bytes.length; this.pos += bytes.length; return; }
    if (this.skip) { bytes = bytes.subarray(this.skip); this.pos += this.skip; this.skip = 0; }
    let b = bytes; if (this.left.length) { b = new Uint8Array(this.left.length + bytes.length); b.set(this.left); b.set(bytes, this.left.length); }
    const used = this.#read(b);
    if (used >= b.length) { this.skip = used - b.length; this.pos += b.length; this.left = new Uint8Array(0); } else { this.pos += used; this.left = b.slice(used); }
  }

  /** Reads what it can of [b]; how far it got (past the end where the rest is to be passed over). */
  #read(b) {
    let at = 0;
    for (;;) {
      if (this.group && this.pos + at >= this.group.end) this.#groupOver();
      if (at >= b.length) return at;
      if (this.lost) { at = this.#cluster(b, at); if (this.lost) return at; }
      const i = num(b, at, true); if (!i) return at; if (i.bad) { this.lost = true; at++; continue; }
      const s = num(b, at + i.n); if (!s) return at; if (s.bad) { this.lost = true; at++; continue; }
      const from = at + i.n + s.n, end = from + s.v;
      if (at === 0 && this.pos === 0 && i.v !== ID.EBML) { this.over = true; return b.length; } // not an MKV
      switch (i.v) {
        case ID.SEGMENT: case ID.INFO: at = from; continue;
        case ID.CLUSTER: this.time = null; at = from; continue;
        case ID.GROUP: this.group = { end: this.pos + end }; at = from; continue;
        case ID.SCALE: case ID.TIME: case ID.LASTS: case ID.TRACKS: {
          if (end > b.length) return at;
          const body = b.subarray(from, end);
          if (i.v === ID.SCALE) this.scale = uint(body); else if (i.v === ID.TIME) this.time = uint(body); else if (i.v === ID.TRACKS) this.#tracks(body); else if (this.group) this.group.lasts = uint(body);
          at = end; continue;
        }
        case ID.SIMPLE: case ID.BLOCK: {
          const t = num(b, from); if (!t) return at;
          const track = this.tracks?.find((x) => x.id === t.v && x.kind);
          if (!track || this.time == null) { at = end; continue; }
          if (end > b.length) return at;
          const when = this.time + new DataView(b.buffer, b.byteOffset + from + t.n).getInt16(0), body = b.slice(from + t.n + 3, end);
          if (i.v === ID.SIMPLE || !this.group) this.#line(track, when, 0, body); else Object.assign(this.group, { track, when, body });
          at = end; continue;
        }
        default: if (!(s.v < Infinity)) { this.lost = true; at++; continue; } at = end;
      }
    }
  }

  #groupOver() { const g = this.group; this.group = null; if (g.track) this.#line(g.track, g.when, g.lasts || 0, g.body); }

  /** Dropped in the middle: finds where the next stretch of film starts. */
  #cluster(b, at) {
    for (; at + 16 <= b.length; at++) {
      if (b[at] !== 0x1F || b[at + 1] !== 0x43 || b[at + 2] !== 0xB6 || b[at + 3] !== 0x75) continue;
      const s = num(b, at + 4); if (s && !s.bad && [ID.TIME, 0xBF, 0xEC].includes(b[at + 4 + s.n])) { this.lost = false; this.group = null; return at; }
    }
    return Math.max(0, b.length - 15);
  }

  #tracks(body) {
    if (this.tracks) return;
    this.tracks = [];
    for (const [id, t] of inside(body)) {
      if (id !== 0xAE) continue;
      const f = { id: 0, type: 0, codec: '', lang: 'eng', name: '', forced: false, pack: null };
      for (const [k, v] of inside(t)) {
        if (k === 0xD7) f.id = uint(v); else if (k === 0x83) f.type = uint(v); else if (k === 0x86) f.codec = trimmed(v); else if (k === 0x22B59C && !f.ietf) f.lang = trimmed(v);
        else if (k === 0x22B59D) { f.lang = trimmed(v); f.ietf = true; } else if (k === 0x536E) f.name = trimmed(v); else if (k === 0x55AA) f.forced = !!uint(v);
        else if (k === 0x6D80) for (const [, e] of inside(v)) for (const [k2, c] of inside(e)) if (k2 === 0x5034) { f.pack = { how: 0, with: new Uint8Array(0) }; for (const [k3, x] of inside(c)) if (k3 === 0x4254) f.pack.how = uint(x); else if (k3 === 0x4255) f.pack.with = x.slice(); }
      }
      if (f.type === 0x11) this.tracks.push({ ...f, kind: TEXT[f.codec] || null, cues: [] });
    }
    this.onTracks(this.tracks);
  }

  async #line(track, when, lasts, body) {
    if (track.pack?.how === 3) { const w = new Uint8Array(track.pack.with.length + body.length); w.set(track.pack.with); w.set(body, track.pack.with.length); body = w; }
    else if (track.pack?.how === 0) { try { body = new Uint8Array(await new Response(new Blob([body]).stream().pipeThrough(new DecompressionStream('deflate'))).arrayBuffer()); } catch { return; } }
    const s = this.scale / 1e9, from = when * s;
    this.onCue(track, { from, to: lasts ? from + lasts * s : null, raw: trimmed(body) });
  }
}
