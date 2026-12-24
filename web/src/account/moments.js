// Moments: places you saved in a film or episode. Kept on the account as one hidden record the apps share (core: Moments.kt).

import { fresh } from './record.js';
import { change, record } from './stremio.js';

export const ID = 'stremiolite:moments';
const KEEP = 400;
const read = (r) => { try { const l = JSON.parse(r?.name || '[]'); return Array.isArray(l) ? l.filter((e) => e?.id) : []; } catch { return null; } };
const split = (e) => { const i = e.id.lastIndexOf('@'); return { video: e.id.slice(0, i), at: Number(e.id.slice(i + 1)), day: e.year }; };

/** [video]'s, in order: [{ at (seconds), day }]. */
export const listed = (r, video) => (read(r) || []).map(split).filter((m) => m.video === video && m.at >= 0).sort((a, b) => a.at - b.at).map((m) => ({ at: m.at / 1000, day: m.day }));
/** The record with one added; one within 5 s of another takes its place. */
export function added(r, video, at, name, now = new Date()) { const l = need(r), ms = Math.round(at * 1000); return put(r, [...l.filter((e) => { const m = split(e); return m.video !== video || Math.abs(m.at - ms) >= 5000; }), { id: `${video}@${ms}`, type: '', name, year: now.toISOString().slice(0, 10) }].slice(-KEEP), now); }
export const cleared = (r, video, now = new Date()) => put(r, need(r).filter((e) => split(e).video !== video), now);
function need(r) { const l = read(r); if (!l) throw new Error('the list couldn\'t be read'); return l; }
function put(r, list, now) { const at = now.toISOString(); return { ...(r ? structuredClone(r) : fresh(ID, 'other', '[]', at)), name: JSON.stringify(list), removed: true, temp: false, _mtime: at }; }

/** For the player: this film's or episode's. */
export const momentsOf = (video, name) => ({
  list: async () => listed(await record(ID), video),
  add: async (at) => listed(await change(ID, (r) => added(r, video, at, name)), video),
  clear: async () => listed(await change(ID, (r) => cleared(r, video)), video),
});
