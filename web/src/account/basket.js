// The Basket: your lists on the Stremio account, as the apps keep them (core: Queue.kt, NextWatch.kt, WaitingList.kt,
// Following.kt, MyLists.kt, AccountLibrary.kt). Pure: it reads records and gives the changed ones back.

import { fresh, readMarks, writeMarks } from './record.js';

export const IDS = { next: 'stremiolite:next', basket: 'stremiolite:basket', waiting: 'stremiolite:waiting', following: 'stremiolite:following', pinned: 'stremiolite:pinned', lists: 'stremiolite:mylists', order: 'stremiolite:listorder', checks: 'stremiolite:checks', settings: 'stremiolite:settings' };
export const titlesOf = (list) => 'stremiolite:mylist:' + list;
const HOURS6 = 6 * 3_600_000;

// ── Reading ─────────────────────────────────────────────────────────────────

const held = (r, or) => { try { const v = JSON.parse(r?.name || ''); return v && typeof v === 'object' && Array.isArray(v) === Array.isArray(or) ? v : or; } catch { return or; } };
/** A list record's entries: [{ id, type, name, year, … }]. */
export const entries = (r) => { const seen = new Set(); return held(r, []).filter((e) => e?.id && !seen.has(e.id) && seen.add(e.id)); };
export const settings = (r) => held(r, {});
const time = (s) => Date.parse(s || '') || 0;

/** A title's record, read. */
export function info(r) {
  const s = r.state || {}, n = (k) => Number(s[k]) || 0, removed = !!r.removed, temp = !!r.temp, type = r.type || '', offset = n('timeOffset');
  return { id: r._id, type, name: r.name || '', offset, length: n('duration'), video: s.video_id && s.video_id !== 'null' ? s.video_id : r._id, watchedField: s.watched && s.watched !== 'null' ? s.watched : '', times: n('timesWatched'),
    inLibrary: !removed && !temp && type !== 'other', continuing: (!removed || temp) && offset > 0 && type !== 'other', upNext: offset === 1, filmWatched: type === 'movie' && (n('flaggedWatched') === 1 || n('timesWatched') > 0),
    last: time(s.lastWatched) || time(r._mtime), added: time(r._ctime), poster: /^https?:/.test(r.poster || '') ? r.poster : '' };
}

const pad = (n) => String(n).padStart(2, '0');
export const epLabel = (video) => { const m = /:(\d+):(\d+)$/.exec(video || ''); return m ? `S${pad(m[1])}E${pad(m[2])}` : ''; };
const clock = (ms) => { const s = Math.floor(Math.max(0, ms) / 1000), h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60; return h ? `${h}:${pad(m)}:${pad(s % 60)}` : `${m}:${pad(s % 60)}`; };
const minutes = (ms) => { const m = Math.floor(Math.max(0, ms) / 60_000); return m >= 60 ? `${Math.floor(m / 60)}h ${m % 60}m` : `${m}m`; };
/** "S01E02 · 12:09 left", "Next: S01E08", "58:12 left". */
export function goingLine(i) { const ep = epLabel(i.video); return i.upNext ? (ep ? 'Next: ' + ep : 'Next episode') : i.length > 0 && i.offset > 0 ? (ep ? ep + ' · ' : '') + clock(i.length - i.offset) + ' left' : ep; }

/** The last checks the apps made, under 6 hours old: { group: 'READY' | 'SOON' | 'WAITING', detail, best, streams }. */
export function checks(r, now = Date.now()) { const out = new Map(); for (const [id, e] of Object.entries(held(r, {}))) if (now - e.at < HOURS6) out.set(id, { group: e.g, detail: e.d || '', best: e.b || '', streams: e.n || 0 }); return out; }

const over = (w, i) => { const done = !!i && (i.continuing || i.filmWatched); return !w.better ? done : w.ready > 0 && done && i.last > w.ready; };
const waitLine = (w) => w.better ? (w.ready > 0 ? 'better version found' + (w.found ? ': ' + w.found : '') : 'have: ' + (w.have || 'what\'s out now')) : w.ready > 0 ? 'a stream turned up' + (w.found ? ': ' + w.found : '') : 'no stream yet';

/** The shows you follow, as the apps count them: favourites and chosen ones (started ones too with [auto]), less those stopped. */
export function followed(infos, r, auto = false) {
  const c = held(r, {}), stop = new Set(c.unfollow || []), out = new Map(), shows = infos.filter((i) => i.type === 'series').sort((a, b) => b.last - a.last);
  if (auto) for (const i of shows) if (i.watchedField || i.offset > 0 || i.times > 0 || i.video !== i.id) out.set(i.id, i.name);
  for (const i of shows) if (i.inLibrary) out.set(i.id, i.name); for (const f of c.follow || []) if (f?.id && !out.has(f.id)) out.set(f.id, f.name);
  const modes = new Map((c.follow || []).map((f) => [f.id, f.mode === 'seasons' ? 'seasons' : 'episodes']));
  return [...out].filter(([id]) => !stop.has(id)).map(([id, name]) => ({ id, name, mode: modes.get(id) || 'seasons' }));
}
export const followedFilms = (r) => (held(r, {}).films || []).filter((f) => f?.id);

/**
 * Everything the Basket shows, from the account's records ([raw]: id → record). [nexts]: a show's next episode,
 * { text, day }, once it's been looked up. Each folder: [{ id, title, type, name, year, line, badge }].
 */
export function folders(raw, nexts = new Map(), now = Date.now()) {
  const infos = [...raw.values()].filter((r) => !String(r._id).startsWith('stremiolite:') && (r.type === 'movie' || r.type === 'series')).map(info), by = new Map(infos.map((i) => [i.id, i])), known = checks(raw.get(IDS.checks), now);
  const item = (e, line, badge = '') => ({ id: e.id, title: e.show || e.id, type: e.show ? 'series' : e.type, name: e.name, year: e.year || '', line, badge });
  const plays = (id) => known.get(id)?.group === 'READY', said = (id) => { const s = known.get(id); return s ? s.group === 'READY' ? '✓ plays' + (s.best ? ' · ' + s.best : '') : s.detail : ''; };
  const going = infos.filter((i) => i.continuing).sort((a, b) => b.last - a.last).map((i) => { const v = i.type === 'series' ? i.video : i.id, k = known.get(v); return item(i, [goingLine(i), said(v)].filter(Boolean).join(' · '), i.upNext ? (k ? (plays(v) ? 'plays' : 'no stream yet') : 'next') : i.length ? minutes(i.length - i.offset) + ' left' : ''); }).map((x, n, all) => Object.assign(x, { part: ((i) => i.length && i.offset > 1 ? i.offset / i.length : 0)(by.get(x.id)) }));
  const next = entries(raw.get(IDS.next)).filter((e) => { if (e.show) { const s = by.get(e.show); return !(s && s.video === e.id && s.offset > 1); } const i = by.get(e.id); return !(i && (i.continuing || i.filmWatched)); });
  const lined = new Set(next.map((e) => e.id)), waits = entries(raw.get(IDS.waiting)).filter((w) => !over(w, by.get(w.id)));
  const ready = waits.filter((w) => w.ready > 0 && !lined.has(w.id)).sort((a, b) => b.ready - a.ready), still = waits.filter((w) => !(w.ready > 0));
  const films = followedFilms(raw.get(IDS.following)), set = settings(raw.get(IDS.settings));
  const streams = [...still.filter((w) => !w.better).map((w) => item(w, films.find((f) => f.id === w.id)?.note || waitLine(w))), ...films.filter((f) => !still.some((w) => w.id === f.id)).map((f) => item({ ...f, type: 'movie' }, f.note || 'not out yet'))];
  const shows = followed(infos, raw.get(IDS.following), set.autoFollow === true).map((f) => ({ f, n: nexts.get(f.id) })).filter(({ n }) => !n?.ended).map(({ f, n }) => Object.assign(item({ ...f, type: 'series' }, n ? n.text : ''), { mode: f.mode, day: n?.day || '9' }));
  const badge = (x) => { const out = /out (\d{1,2} \w{3})/.exec(x.line), ep = /(S\d+E\d+)\s+\w{3}\s+(\d{1,2} \w{3})/.exec(x.line); return { ...x, badge: out ? 'out ' + out[1] : ep ? `${ep[1]} · ${ep[2]}` : /T(oday|omorrow)$/.exec(x.line)?.[0] || x.line.split(' · ')[0].slice(0, 16) }; }, soon = (a, b) => a.day < b.day ? -1 : a.day > b.day ? 1 : 0;
  const out = {
    going, next: next.map((e) => item(e, said(e.id) || (e.show ? 'episode lined up' : 'lined up'), plays(e.id) ? 'plays' : '')), ready: ready.map((w) => item(w, waitLine(w), 'plays')),
    checkout: entries(raw.get(IDS.basket)).map((e) => { const k = known.get(e.id); return item(e, said(e.id) || 'not checked yet', k ? plays(e.id) ? 'plays' : 'no stream yet' : ''); }),
    episodes: shows.filter((s) => s.mode === 'episodes').sort(soon).map(badge), seasons: shows.filter((s) => s.mode !== 'episodes').sort(soon).map(badge), streams: streams.map(badge),
    better: still.filter((w) => w.better).map((w) => item(w, waitLine(w), 'have: ' + String(w.have || '').slice(0, 12))),
    watched: infos.filter((i) => i.filmWatched || (i.type === 'series' && (i.times > 0 || i.watchedField))).sort((a, b) => b.last - a.last).map((i) => item(i, [i.type === 'series' ? epLabel(i.video) : '', i.last ? new Date(i.last).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' }) : ''].filter(Boolean).join(' · '))),
    favourites: infos.filter((i) => i.inLibrary).sort((a, b) => Math.max(b.added, b.last) - Math.max(a.added, a.last)).map((i) => item(i, i.type === 'movie' ? 'Film' : 'Show')),
  };
  const places = [['going', 'Continue watching'], ['next', 'Next watch'], ['ready', 'Ready'], ['episodes', 'Waiting'], ['seasons', 'Waiting'], ['streams', 'Waiting'], ['better', 'Waiting'], ['checkout', 'Checkout']];
  out.pinned = entries(raw.get(IDS.pinned)).map((e) => { for (const [k, name] of places) { const x = out[k].find((y) => y.title === e.id); if (x) return item(e, name + (x.line ? ' · ' + x.line : ''), x.badge); } return item(e, by.get(e.id)?.filmWatched ? 'Watched' : ''); });
  return out;
}

/** Your own lists, in your order, without hidden ones: [{ id, name, on (in its hours now), hours, items }]. */
export function lists(raw, hour = new Date().getHours()) {
  const order = entries(raw.get(IDS.order)), at = (k) => { const i = order.findIndex((e) => e.id === k); return i < 0 ? 1e6 : i; }, word = (h) => { const x = h % 24; return x === 0 ? 'midnight' : x === 12 ? 'noon' : x < 12 ? x + 'am' : x - 12 + 'pm'; };
  return entries(raw.get(IDS.lists)).map((l, i) => ({ l, i })).filter(({ l }) => order.find((e) => e.id === 'p:' + l.id)?.type !== 'hidden').sort((a, b) => at('p:' + a.l.id) - at('p:' + b.l.id) || a.i - b.i).map(({ l }) => {
    const [from, to] = String(l.year || '').split('-').map((x) => parseInt(x, 10)), timed = from >= 0 && to >= 0 && from !== to;
    return { id: l.id, name: l.name, on: timed && (from < to ? hour >= from && hour < to : hour >= from || hour < to), hours: timed ? `${word(from)}–${word(to)}` : '', items: entries(raw.get(titlesOf(l.id))).map((e) => ({ id: e.id, title: e.id, type: e.type, name: e.name, year: e.year || '', line: e.year || '', badge: '' })) };
  });
}

/** Where a title sits: which lists hold it. */
export function sits(raw, id) {
  const has = (k) => entries(raw.get(k)).some((e) => e.id === id), r = raw.get(id), i = r && info(r), w = entries(raw.get(IDS.waiting)).find((e) => e.id === id), all = i ? [i] : [];
  const f = followed(all, raw.get(IDS.following)).find((x) => x.id === id), film = followedFilms(raw.get(IDS.following)).some((x) => x.id === id);
  return { next: has(IDS.next), checkout: has(IDS.basket), pinned: has(IDS.pinned), favourite: !!i?.inLibrary, waiting: w ? (w.better ? 'better' : 'stream') : film ? 'stream' : '', follow: f ? f.mode : '', lists: entries(raw.get(IDS.lists)).filter((l) => has(titlesOf(l.id))).map((l) => l.id), watched: !!i?.filmWatched, going: !!i && i.continuing && i.offset > 1 };
}

// ── Changing: each gives the record to send, from the one the account has now ─

const stamp = () => new Date().toISOString();
function holding(r, id, text) { const now = stamp(); return { ...(r ? structuredClone(r) : fresh(id, 'other', '', now)), name: text, removed: true, temp: false, _mtime: now }; }
/** A list record that's there but can't be read is left alone, never written over. */
function list(r) { if (!r) return []; try { const v = JSON.parse(r.name || '[]'); if (Array.isArray(v)) return v.filter((e) => e?.id); } catch { /* below */ } throw new Error('That list couldn\'t be read'); }
function choices(r) { if (!r) return {}; try { const v = JSON.parse(r.name || '{}'); if (v && !Array.isArray(v)) return v; } catch { /* below */ } throw new Error('What you follow couldn\'t be read'); }

export const put = (id, e) => (r) => holding(r, id, JSON.stringify([...list(r).filter((x) => x.id !== e.id), e]));
export const take = (id, what) => (r) => holding(r, id, JSON.stringify(list(r).filter((x) => x.id !== what)));
export const entry = (t) => ({ id: t.id, type: t.type, name: t.name, year: String(t.year || '') });
export const follow = (t, mode, now = Date.now()) => (r) => { const c = choices(r), was = (c.follow || []).find((f) => f.id === t.id); return holding(r, IDS.following, JSON.stringify({ ...c, follow: [...(c.follow || []).filter((f) => f.id !== t.id), { id: t.id, name: t.name, mode, since: was?.since || now }], unfollow: (c.unfollow || []).filter((x) => x !== t.id), films: c.films || [] })); };
export const unfollow = (id) => (r) => { const c = choices(r); return holding(r, IDS.following, JSON.stringify({ ...c, follow: (c.follow || []).filter((f) => f.id !== id), unfollow: [...new Set([...(c.unfollow || []), id])], films: (c.films || []).filter((f) => f.id !== id) })); };
export const dropFilm = (id) => (r) => { const c = choices(r); return holding(r, IDS.following, JSON.stringify({ ...c, follow: c.follow || [], unfollow: c.unfollow || [], films: (c.films || []).filter((f) => f.id !== id) })); };

const own = (r, t) => { const now = stamp(), x = r ? structuredClone(r) : fresh(t.id, t.type, t.name, now); x.state ??= {}; x._mtime = now; return x; };
export const favourite = (t, on) => (r) => { const x = own(r, t); x.removed = !on; x.temp = !on && Number(x.state.timeOffset) > 0; return x; };
export const offGoing = (t) => (r) => { const x = own(r, t); x.state.timeOffset = 0; return x; };
export const filmSeen = (t, on) => (r) => { const x = own(r, t); if (on) { x.state.flaggedWatched = 1; x.state.timesWatched = Math.max(1, Number(x.state.timesWatched) || 0); x.state.timeOffset = 0; x.state.lastWatched = x._mtime; x.state.video_id ||= t.id; if (x.removed) x.temp = true; } else Object.assign(x.state, { timesWatched: 0, flaggedWatched: 0, timeOffset: 0 }); return x; };
/** An episode's tick on or off; refused if the marks there can't be read. */
export const seen = (t, ids, video, on) => async (r) => { const x = own(r, t), marks = await readMarks(x.state.watched, ids); if (!marks || !ids.includes(video)) throw new Error('This show\'s ticks couldn\'t be read'); if (on) marks.add(video); else { marks.delete(video); if (x.state.video_id === video) x.state.flaggedWatched = 0; } x.state.watched = await writeMarks(marks, ids); return x; };
