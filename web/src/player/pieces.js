// The picture, cut into short pieces for the browser as it arrives. The library only lets go of film from one key
// frame to the next, up to ten seconds of it, which is what a jump had to wait for; the browser needs no such thing.

import { AppendOnlyStreamTarget, EncodedVideoPacketSource, Mp4OutputFormat, Output } from 'mediabunny';

const u32 = (v) => [v >>> 24 & 255, v >>> 16 & 255, v >>> 8 & 255, v & 255];
const name = (s) => [...s].map((c) => c.charCodeAt(0));
const box = (type, ...parts) => { const body = parts.flat(); return [...u32(body.length + 8), ...name(type), ...body]; };

/** What comes before the first piece: the kind of picture it is. The library writes it, from the first frame. */
export async function opening(codec, decoderConfig, first) {
  const parts = [];
  const out = new Output({ format: new Mp4OutputFormat({ fastStart: 'fragmented' }), target: new AppendOnlyStreamTarget(new WritableStream({ write(b) { parts.push(b.slice()); } })) });
  const to = new EncodedVideoPacketSource(codec);
  out.addVideoTrack(to); await out.start();
  await to.add(first.clone({ timestamp: 0 }), { decoderConfig }); await out.finalize();
  const all = new Uint8Array(parts.reduce((n, p) => n + p.length, 0)); let at = 0; for (const p of parts) { all.set(p, at); at += p.length; }
  const view = new DataView(all.buffer); let end = 0;
  while (end + 8 <= all.length && String.fromCharCode(...all.subarray(end + 4, end + 8)) !== 'moof') end += view.getUint32(end);
  const bytes = all.slice(0, end), m = find(bytes, 'mdhd'), k = find(bytes, 'tkhd');
  const head = new DataView(bytes.buffer);
  return { bytes, scale: head.getUint32(m + (bytes[m + 8] ? 28 : 20)), track: head.getUint32(k + (bytes[k + 8] ? 28 : 20)) };
}
/** Where the box called [type] starts, looking inside the ones that hold others. */
function find(bytes, type, from = 0, to = bytes.length) {
  const view = new DataView(bytes.buffer, bytes.byteOffset);
  for (let at = from; at + 8 <= to;) {
    const size = view.getUint32(at), t = String.fromCharCode(...bytes.subarray(at + 4, at + 8));
    if (t === type) return at;
    if (t === 'moov' || t === 'trak' || t === 'mdia') { const in_ = find(bytes, type, at + 8, at + size); if (in_ >= 0) return in_; }
    if (size < 8) break; at += size;
  }
  return -1;
}

/** One piece: [frames] in the order they're decoded, each { data, key, shown, turn, lasts } in the film's units. */
export function piece(number, track, frames) {
  const list = frames.flatMap((f) => [...u32(f.lasts), ...u32(f.data.byteLength), ...(f.key ? [2, 0, 0, 0] : [1, 1, 0, 0]), ...u32(f.shown - f.turn)]);
  const begins = frames[0].turn, make = (offset) => box('moof',
    box('mfhd', u32(0), u32(number)),
    box('traf', box('tfhd', [0, 2, 0, 0], u32(track)), box('tfdt', [1, 0, 0, 0], u32(Math.floor(begins / 2 ** 32)), u32(begins)), box('trun', [1, 0, 0x0f, 1], u32(frames.length), u32(offset), list)));
  const size = make(0).length, data = frames.reduce((n, f) => n + f.data.byteLength, 0);
  const all = new Uint8Array(size + 8 + data); all.set(make(size + 8)); all.set([...u32(data + 8), ...name('mdat')], size);
  let at = size + 8; for (const f of frames) { all.set(f.data, at); at += f.data.byteLength; }
  return all;
}

/**
 * Frames arrive in decoding order with only the time each is shown. The browser also wants the time each is decoded:
 * the same times, in order. [AHEAD_OF] frames are held back so the order is known.
 */
const AHEAD_OF = 8;
export class Cutter {
  constructor(scale, track, seconds = 0.5) { this.scale = scale; this.track = track; this.length = seconds * scale; this.held = []; this.times = []; this.ready = []; this.number = 0; this.last = -1; }

  /** Takes a frame; gives back a finished piece when there's one. */
  add(packet) {
    const shown = Math.round(packet.timestamp * this.scale);
    this.held.push({ data: packet.data, key: packet.type === 'key', shown, usual: Math.max(1, Math.round((packet.duration || 0.04) * this.scale)) });
    let i = this.times.length; while (i && this.times[i - 1] > shown) i--; this.times.splice(i, 0, shown);
    return this.held.length > AHEAD_OF ? this.#next() : null;
  }

  #next() {
    const f = this.held.shift(); f.turn = Math.max(this.last + 1, this.times.shift()); this.last = f.turn;
    f.lasts = this.times.length ? Math.max(1, this.times[0] - f.turn) : f.usual;
    this.ready.push(f);
    return f.turn + f.lasts - this.ready[0].turn >= this.length ? this.#cut() : null;
  }
  #cut() { const p = piece(++this.number, this.track, this.ready); this.ready = []; return p; }

  /** The end of the film: the pieces left. */
  *rest() { while (this.held.length) { const p = this.#next(); if (p) yield p; } if (this.ready.length) yield this.#cut(); }
}
