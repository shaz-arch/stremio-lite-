// Your add-ons' rows: which there are and where they go, and the titles in each, asked for as they come into view.

import filing from 'filing';
import { IDS, settings } from '../account/basket.js';
import * as rows from '../account/rows.js';
import * as stremio from '../account/stremio.js';
import { log } from '../player/log.js';
import * as store from './store.js';

// Kept with the account's own copy, so signing out clears it all.
const KEPT = 'stremonino-account', at = (k) => new URL('kept-' + k, location.origin + '/').href, HOUR = 3_600_000, ROWS = 120;
async function keep(k, v) { if (!stremio.stays() || !globalThis.caches) return; try { const c = await caches.open(KEPT); await c.put(at(k), new Response(JSON.stringify(v))); if (k.startsWith('row/')) for (const x of (await c.keys()).filter((r) => r.url.includes('/kept-row/')).slice(0, -ROWS)) await c.delete(x); } catch { /* asked for again */ } }
async function kept(k) { try { return globalThis.caches ? await (await (await caches.open(KEPT)).match(at(k)))?.json() ?? null : null; } catch { return null; } }

let addons = null, loading = null, fresh = 0, made = null; const told = new Set();
export const state = { trouble: '' };
/** [f] runs when the rows, or where they go, may have changed. */
export const on = (f) => { told.add(f); return () => told.delete(f); };
const tell = () => { made = null; told.forEach((f) => f()); };
export function clear() { addons = null; fresh = 0; made = null; lists.clear(); }

/** Brings in the add-ons: last time's at once, then as they are now. */
export function load(force = false) {
  if (!stremio.signedIn() || (!force && addons && Date.now() - fresh < HOUR)) return loading || Promise.resolve();
  return loading ??= (async () => {
    const t0 = performance.now(); if (!addons) { const was = await kept('addons'); if (was?.length && !addons) { addons = rows.addonsOf(was); tell(); } }
    try { const now = await stremio.liveAddons(), was = addons; addons = rows.addonsOf(now); fresh = Date.now(); state.trouble = ''; keep('addons', now.map(slim)); log.add(`rows: ${addons.length} add-ons, ${addons.reduce((n, a) => n + a.catalogs.length, 0)} rows in ${((performance.now() - t0) / 1000).toFixed(1)} s`); if (JSON.stringify(was) !== JSON.stringify(addons)) tell(); }
    catch (e) { state.trouble = 'Couldn\'t load your add-ons. ' + e.message; log.add('rows: ' + e.message); tell(); }
    loading = null;
  })();
}
const slim = (a) => ({ transportUrl: a.transportUrl, stickRows: a.stickRows, manifest: a.manifest && { id: a.manifest.id, name: a.manifest.name, catalogs: (a.manifest.catalogs || []).map((c) => ({ type: c.type, id: c.id, name: c.name, extra: c.extra?.map((e) => ({ name: e?.name, isRequired: e?.isRequired })), extraRequired: c.extraRequired, extraSupported: c.extraSupported })) } });

/** { front, tree, byKey }, in your arrangement; null until the add-ons are in. */
export function arranged() {
  if (!addons) return null; const r = store.raw.get(IDS.settings); if (made && made.from === r?.name) return made; const s = settings(r), d = rows.layoutOf(s.layout), entries = rows.entriesOf(addons, new Set(Array.isArray(s.hiddenRows) ? s.hiddenRows : []), d, filing), byKey = new Map(); for (const e of entries) if (!byKey.has(rows.keyOf(e))) byKey.set(rows.keyOf(e), e);
  return made = { from: r?.name, front: rows.frontOf(entries, d), tree: rows.treeOf(entries, d), byKey };
}
/** Whether the arrangement on the account has changed since it was last read here. */
export const moved = () => !!made && made.from !== store.raw.get(IDS.settings)?.name;

/** Where a row is from, in a word or two. */
export const from = (e) => e.addon.id === rows.PICKS ? 'combined' : e.addon.name.split('|')[0].replace(/\s*\(stick rows\)/i, '').trim().slice(0, 22);
export const kindOf = (e) => ({ movie: 'Films', series: 'Shows', all: 'Films & shows' })[e.catalog.type] || e.catalog.type.replace(/^./, (c) => c.toUpperCase());

// ── A row's titles ──────────────────────────────────────────────────────────

const enc = encodeURIComponent; let going = 0; const line = [];
/** A few at a time: a page of rows would otherwise ask for them all at once. */
async function turn(f) { if (going >= 6) await new Promise((r) => line.push(r)); going++; try { return await f(); } finally { going--; line.shift()?.(); } }
async function ask(a, c, extra = '', ms = 15_000, signal) { const r = await fetch(`${a.base}/catalog/${enc(c.type)}/${enc(c.id)}${extra}.json`, { credentials: 'omit', signal: signal && AbortSignal.any ? AbortSignal.any([signal, AbortSignal.timeout(ms)]) : AbortSignal.timeout(ms) }).catch((e) => { throw new Error(e.name === 'TimeoutError' ? 'It took too long to answer.' : 'It didn\'t answer.'); }); if (!r.ok) throw new Error(`It answered ${r.status}.`); return rows.metasOf(await r.json()); }
const skip = (n) => n > 0 ? '/skip=' + n : '';
async function page(e, n) {
  if (!e.parts) return ask(e.addon, e.catalog, skip(n));
  const got = await Promise.allSettled(e.parts.map(([a, c]) => ask(a, c, skip(Math.floor(n / e.parts.length))))), good = got.filter((g) => g.status === 'fulfilled').map((g) => g.value); if (!good.length) throw got[0].reason; return rows.inTurn(good);
}

const lists = new Map();
/** A row's titles, a page at a time, kept while the app is open: { items, more(), ended, trouble, busy }. */
export class Row {
  static of(e) { const k = rows.keyOf(e); let r = lists.get(k); if (!r) lists.set(k, r = new Row(k)); r.e = e; return r; }
  constructor(key) { Object.assign(this, { key, items: [], seen: new Set(), fetched: 0, at: 0, busy: null, ended: false, trouble: '', told: new Set() }); }
  /** The first page: last time's straight away, then this time's. */
  first() {
    if (this.busy || (this.at && Date.now() - this.at < HOUR)) return this.busy || Promise.resolve();
    return this.busy = (async () => {
      const k = 'row/' + enc(this.key); if (!this.items.length) { const was = await kept(k); if (was?.length && !this.items.length) { this.items = was; this.tell(); } }
      try { const got = await turn(() => page(this.e, 0)); this.trouble = ''; this.at = Date.now(); this.fetched = got.length; this.seen = new Set(got.map((m) => m.id)); this.ended = !got.length; const same = got.length === this.items.length && got.every((m, i) => m.id === this.items[i].id && m.poster === this.items[i].poster); this.items = got; if (got.length) keep(k, got.map((m) => ({ ...m, story: '' }))); if (same) return; }
      catch (e) { this.trouble = e.message; log.add(`row ${this.e.name}: ${e.message}`); } finally { this.busy = null; } this.tell();
    })();
  }
  async more() {
    if (!this.at) return this.first(); if (this.busy || this.ended) return this.busy;
    this.busy = (async () => { try { const got = await page(this.e, this.fetched), add = got.filter((m) => !this.seen.has(m.id) && this.seen.add(m.id)); this.fetched += got.length; this.items = [...this.items, ...add]; this.trouble = ''; if (!add.length) this.ended = true; } catch (e) { this.trouble = e.message; } finally { this.busy = null; } })(); await this.busy; this.tell();
  }
  tell() { this.told.forEach((f) => f()); }
}

/** Asks every add-on that can search. [each](found, answered, of) after every answer; found: [{ meta, addon, kind }]. */
export async function search(q, signal, each) {
  await load(); const from = rows.rowAddons(addons || []).flatMap((a) => a.catalogs.filter(rows.searchable).map((c) => [a, c])), got = from.map(() => []), trouble = []; let done = 0;
  const tell = () => { const seen = new Set(); each(got.flatMap((l, i) => l.filter((m) => !seen.has(m.type + m.id) && seen.add(m.type + m.id)).map((meta) => ({ meta, addon: from[i][0].name, kind: from[i][1].type }))), done, from.length, trouble); }; tell();
  await Promise.all(from.map(async ([a, c], i) => { try { got[i] = await turn(() => ask(a, c, '/search=' + enc(q), 12_000, signal)); } catch (e) { if (!signal.aborted) trouble.push(`${c.name}: ${e.message}`); } done++; if (!signal.aborted) tell(); }));
}
