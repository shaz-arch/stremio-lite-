// Subtitles as text: read from a file or from inside the film, and which line belongs on screen now.

import { MkvSubs } from './mkvsubs.js';

// ── Reading them ────────────────────────────────────────────────────────────

const secs = (h, m, s, f) => (+h || 0) * 3600 + +m * 60 + +s + +('0.' + (f || 0));
const TIMES = /(?:(\d{1,3}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(?:(\d{1,3}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})(.*)/;

/** A subtitle file (SubRip, WebVTT or ASS): its lines in order, each { from, to, text, top }. */
export function readFile(text) {
  text = text.replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n');
  if (/^\s*\[Script Info\]/i.test(text) || /^Dialogue:/m.test(text)) return assFile(text);
  const out = [], lines = text.split('\n');
  for (let i = 0; i < lines.length; i++) {
    const m = TIMES.exec(lines[i]); if (!m) continue;
    const said = []; while (++i < lines.length && lines[i].trim()) { if (TIMES.test(lines[i])) { if (/^\d+$/.test(said.at(-1) || '')) said.pop(); i--; break; } said.push(lines[i]); }
    const c = cue(secs(m[1], m[2], m[3], m[4]), secs(m[5], m[6], m[7], m[8]), said.join('\n'), 'srt'); if (/\bline:(-?\d+)/.test(m[9]) && +RegExp.$1 >= 0 && +RegExp.$1 < 40) c.top = true; if (c.text) out.push(c);
  }
  return out.sort((a, b) => a.from - b.from);
}
function assFile(text) {
  const out = []; let order = null;
  for (const l of text.slice(Math.max(0, text.search(/^\[Events\]/mi))).split('\n')) {
    if (/^Format:/i.test(l)) order = l.slice(7).split(',').map((x) => x.trim().toLowerCase());
    if (!l.startsWith('Dialogue:')) continue;
    order ??= ['layer', 'start', 'end', 'style', 'name', 'marginl', 'marginr', 'marginv', 'effect', 'text'];
    const parts = l.slice(9).split(','), head = parts.slice(0, order.length - 1), t = (k) => { const m = /(\d+):(\d+):(\d+)[.:](\d+)/.exec(head[order.indexOf(k)] || ''); return m ? secs(m[1], m[2], m[3], m[4]) : 0; };
    const c = cue(t('start'), t('end'), parts.slice(order.length - 1).join(','), 'ass'); if (c.text) out.push(c);
  }
  return out.sort((a, b) => a.from - b.from);
}

/** One line tidied: colours, fonts and places on screen dropped, italics kept, and whether it belongs at the top. */
export function cue(from, to, raw, kind) {
  const top = /\{[^}]*\\an[789]\D/.test(raw);
  // ASS drawings are shapes, not words.
  if (kind === 'ass' && /\\p[1-9]/.test(raw)) return { from, to, text: '', top };
  const text = raw.replace(/\{[^}]*?\\i1[^}]*\}/g, '<i>').replace(/\{[^}]*?\\i0?(?:\\[^}]*)?\}/g, '</i>').replace(/\{[^}]*\}/g, '').replace(/\\N|\\n/g, '\n').replace(/\\h/g, ' ')
    .replace(/<(?!\/?i>)[^>]{0,200}>/gi, '').replace(/&nbsp;|&lrm;|&rlm;/g, ' ').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&')
    .split('\n').map((x) => x.trim()).filter((x) => x.replace(/<\/?i>/g, '')).join('\n');
  return { from, to, text, top };
}

/** The bytes of a subtitle file as text: unpacked if it's packed, and read in the old Windows lettering if it isn't UTF-8. */
export async function lettering(bytes) {
  if (bytes[0] === 0x1f && bytes[1] === 0x8b) bytes = new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer());
  if (bytes[0] === 0xff && bytes[1] === 0xfe) return new TextDecoder('utf-16le').decode(bytes);
  if (bytes[0] === 0xfe && bytes[1] === 0xff) return new TextDecoder('utf-16be').decode(bytes);
  try { return new TextDecoder('utf-8', { fatal: true }).decode(bytes); } catch { return new TextDecoder('windows-1252').decode(bytes); }
}

// ── Choosing ────────────────────────────────────────────────────────────────

export const english = (lang) => /^en(g|glish)?([-_].*)?$/i.test((lang || '').trim());
const partial = /\b(forced|signs?|songs?|foreign|commentary)\b/i;
/** A full set, not just the signs or the odd foreign line. */
export const whole = (t) => !t.forced && !partial.test(t.name || '');

/**
 * The one to start with, or null for none. [last]: what was picked for this title before ("off", "in", "file:<add-on>").
 * Otherwise a full English set inside the film, which is always in time with it; then an add-on's English file.
 */
export function choose(tracks, last) {
  if (last === 'off') return null;
  const mine = tracks.filter((t) => t.words && english(t.lang)), own = mine.filter((t) => !t.file).sort((a, b) => whole(b) - whole(a) || /sdh|\bcc\b|hearing/i.test(a.name) - /sdh|\bcc\b|hearing/i.test(b.name)), files = mine.filter((t) => t.file);
  if (last?.startsWith('file:')) { const f = files.find((t) => 'file:' + t.from === last); if (f) return f; }
  return own.find(whole) || files[0] || null;
}
export const remember = (t) => !t ? 'off' : t.file ? 'file:' + t.from : 'in';

// ── Keeping them for one film ───────────────────────────────────────────────

export class Subtitles {
  /** [changed]: told when there's something new to list or show. [log]: a line for the debug log. */
  constructor(changed, log = () => {}) {
    this.changed = changed; this.log = log; this.tracks = []; this.on = null; this.delay = 0; this.last = undefined; this.byHand = false; this.trouble = '';
    this.film = new MkvSubs((list) => { this.tracks.unshift(...list.map((t) => ({ id: 'in' + t.id, inside: t, lang: t.lang, name: t.name, forced: t.forced, words: !!t.kind, file: false, cues: [] }))); this.log(`subtitles inside: ${list.map((t) => t.lang + (t.kind ? '' : ' (pictures)')).join(', ') || 'none'}`); this.#pick(); },
      (t, c) => { const mine = this.tracks.find((x) => x.inside === t); if (mine) add(mine.cues, cue(c.from, c.to, t.kind === 'ass' ? c.raw.split(',').slice(8).join(',') : c.raw, t.kind)); });
  }

  /** What each title was left on before. */
  start(last) { this.last = last; this.#pick(); }

  /** Files add-ons have: [{ url, lang, from }]. */
  files(list) { this.tracks.push(...list.map((f, i) => ({ id: 'file' + this.tracks.length + '-' + i, url: f.url, lang: f.lang, from: f.from, name: '', words: true, file: true, cues: null }))); this.asked = true; this.#pick(); }

  #pick() { if (this.last !== undefined && !this.byHand) { const t = choose(this.tracks, this.last); if (t !== this.on) this.#set(t); } this.changed(); }

  /** Picked by hand (null: off). */
  pick(t) { this.byHand = true; this.#set(t); this.changed(); }

  async #set(t) {
    this.on = t; this.trouble = '';
    if (!t || t.cues) return;
    t.loading = true;
    try {
      const r = await fetch(t.url, { credentials: 'omit', signal: AbortSignal.timeout(30_000) }); if (!r.ok) throw new Error('answered ' + r.status);
      const cues = readFile(await lettering(new Uint8Array(await r.arrayBuffer()))); if (!cues.length) throw new Error('had no lines in it');
      t.cues = cues; this.log(`subtitles: ${cues.length} lines from ${t.from}`);
    } catch (e) {
      t.words = false; t.why = e.name === 'TimeoutError' ? 'didn\'t answer in time' : /answered|no lines/.test(e.message) ? e.message : 'won\'t let a page read it'; this.log(`subtitles from ${t.from}: ${t.why}`);
      if (this.on === t) { this.on = null; if (this.byHand) this.trouble = 'Those subtitles couldn\'t be read'; else this.#pick(); }
    } finally { t.loading = false; this.changed(); }
  }

  /** The lines on screen at [at] seconds. */
  now(at) {
    const cues = this.on?.cues; if (!cues?.length) return [];
    at -= this.delay; const out = [];
    let lo = 0, hi = cues.length; while (lo < hi) { const m = (lo + hi) >> 1; if (cues[m].from <= at) lo = m + 1; else hi = m; }
    // Looking back a little way: a long line can still be up when later ones have come.
    for (let i = lo - 1; i >= 0 && i > lo - 12; i--) { const c = cues[i], to = c.to ?? Math.min(c.from + 5, cues[i + 1]?.from ?? Infinity); if (at < to) out.unshift(c); }
    return out;
  }
}

/** Puts a line in its place; the same stretch of film can go by more than once. */
function add(cues, c) {
  if (!c.text) return;
  let i = cues.length; while (i && cues[i - 1].from > c.from) i--;
  for (let j = i - 1; j >= 0 && cues[j].from === c.from; j--) if (cues[j].text === c.text) return;
  cues.splice(i, 0, c);
}

/** A line's words as page elements: only italics and line breaks, never anything the file asks for. */
export function words(text) {
  const out = document.createDocumentFragment(); let into = out;
  for (const part of text.split(/(<\/?i>|\n)/)) {
    if (part === '<i>') { into = document.createElement('i'); out.append(into); } else if (part === '</i>') into = out;
    else if (part === '\n') into.append(document.createElement('br')); else if (part) into.append(part);
  }
  return out;
}
