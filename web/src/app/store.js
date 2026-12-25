// Your account's records, held here so every page opens at once: the last copy first, then what's changed since.

import * as stremio from '../account/stremio.js';
import { entries, folders, followed, IDS, info, settings } from '../account/basket.js';
import { log } from '../player/log.js';

const KEPT = 'stremonino-account', AT = new URL('kept-account', location.origin + '/').href, AGAIN = 60_000;
export const raw = new Map();
const told = new Set(); let pulled = 0, pulling = null, whole = false, saving = 0, version = 0, made = null;
export const state = { loading: true, trouble: '' };

/** [f] runs after every change. */
export const on = (f) => { told.add(f); return () => told.delete(f); };
let soon = 0; const changed = () => { version++; cancelAnimationFrame(soon); soon = requestAnimationFrame(() => told.forEach((f) => f())); clearTimeout(saving); saving = setTimeout(save, 1500); };
const set = (r) => { if (JSON.stringify(raw.get(r._id)) !== JSON.stringify(r)) { raw.set(r._id, r); changed(); } };
stremio.onChange(set);

async function save() { if (!stremio.stays() || !globalThis.caches) return; try { await (await caches.open(KEPT)).put(AT, new Response(JSON.stringify([...raw.values()]))); } catch { /* fetched again next time */ } }
async function kept() { try { const r = globalThis.caches && await (await caches.open(KEPT)).match(AT); if (r && !raw.size) for (const x of await r.json()) raw.set(x._id, x); if (raw.size) { state.loading = false; changed(); } } catch { /* fetched afresh */ } }

const time = (r) => Date.parse(r._mtime || '') || 0;
/** Brings in what's changed on the account: at most once a minute unless [force]. */
export function pull(force = false) {
  if (!stremio.signedIn() || (!force && Date.now() - pulled < AGAIN)) return pulling || Promise.resolve();
  return pulling ??= (async () => {
    const t0 = performance.now();
    try {
      if (!raw.size) await kept(); const at = raw.size && whole ? await stremio.stamps() : null; let got;
      if (at) { const want = [...at].filter(([id, t]) => Math.abs(time(raw.get(id) || {}) - t) > 999).map(([id]) => id); got = !want.length ? [] : want.length > 150 ? await stremio.records() : await stremio.records(want); }
      else { got = await stremio.records(); const ids = new Set(got.map((r) => r._id)); for (const id of raw.keys()) if (!ids.has(id)) raw.delete(id); whole = true; version++; }
      for (const r of got) if (time(r) >= time(raw.get(r._id) || {})) set(r); pulled = Date.now(); state.trouble = ''; log.add(`account: ${got.length} records in ${((performance.now() - t0) / 1000).toFixed(1)} s`);
    } catch (e) { state.trouble = e.message; log.add('account: ' + e.message); }
    state.loading = false; pulling = null; changed(); ahead();
  })();
}
export function clear() { raw.clear(); nexts.clear(); try { localStorage.removeItem(NEXTS); } catch { /* none kept */ } pulled = 0; whole = false; state.loading = true; version++; }

/** Changes a record here at once, then on the account; put back as it was if that fails. */
export async function update(id, how) {
  const was = raw.get(id); try { set(await how(was || null)); } catch (e) { throw e; }
  try { return await stremio.change(id, how); } catch (e) { if (was) raw.set(id, was); else raw.delete(id); changed(); throw e; }
}

// ── When each followed show is next on ──────────────────────────────────────

const nexts = new Map(), NEXTS = 'stremonino-nexts', DAY = 86_400_000;
let looking = false; try { for (const [id, n] of Object.entries(JSON.parse(localStorage.getItem(NEXTS) || '{}'))) nexts.set(id, n); } catch { /* looked up again */ }
export const today = () => new Date().toISOString().slice(0, 10);
export function dayName(day) { const d = Date.parse(day + 'T00:00:00Z'), t = Date.parse(today() + 'T00:00:00Z'); return d === t ? 'Today' : d === t + DAY ? 'Tomorrow' : new Date(d).toLocaleDateString('en-GB', { weekday: 'short', day: 'numeric', month: 'short', timeZone: 'UTC' }).replace(',', ''); }
export function nextOf(m) { const v = m.videos.filter((x) => x.season > 0 && x.released.slice(0, 10) > today()).sort((a, b) => a.released < b.released ? -1 : 1)[0], p = (n) => String(n).padStart(2, '0'); return v ? { text: `S${p(v.season)}E${p(v.episode)} ${dayName(v.released.slice(0, 10))}`, day: v.released.slice(0, 10) } : /^ended$/i.test(m.status) ? { text: 'ended · all out', day: '', ended: true } : { text: 'no date yet', day: '' }; }
async function ahead() {
  if (looking || !stremio.signedIn()) return; looking = true; const infos = [...raw.values()].filter((r) => r.type === 'series').map(info), want = followed(infos, raw.get(IDS.following), settings(raw.get(IDS.settings)).autoFollow === true).filter((f) => !(Date.now() - nexts.get(f.id)?.at < DAY));
  await Promise.all([0, 1, 2].map(async () => { for (let f; (f = want.shift());) try { nexts.set(f.id, { ...nextOf(await stremio.details('series', f.id)), at: Date.now() }); changed(); } catch { /* asked again another time */ } }));
  looking = false; try { localStorage.setItem(NEXTS, JSON.stringify(Object.fromEntries(nexts))); } catch { /* asked again next time */ }
}

/** Every folder, made once per change. */
export const basket = () => { if (made?.version !== version) made = { version, ...folders(raw, nexts) }; return made; };
export const setting = (k) => settings(raw.get(IDS.settings))[k];
export const inLists = (id) => entries(raw.get(id));
let marked = null;
/** Where a title is with you, for its poster's corner: 'going' | 'next' | 'ready' | 'checkout' | 'waiting' | 'watched', or undefined. */
export function markOf(id) { const b = basket(); if (marked?.b !== b) { const m = new Map(); for (const [k, w] of [['watched', 'watched'], ['streams', 'waiting'], ['better', 'waiting'], ['checkout', 'checkout'], ['ready', 'ready'], ['next', 'next'], ['going', 'going']]) for (const x of b[k]) m.set(x.title, w); marked = { b, m }; } return marked.m.get(id); }
