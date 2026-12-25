// Your add-ons' rows as Browse and the Index show them, by the apps' own rules (core: Folders.kt, Layout.kt,
// BrowsePicks.kt, SearchRank.kt, MetaSort.kt), with the arrangement you made in them. Pure: it asks nothing.
// [filing]: the catalogue's own choices, { browse: [...], refile: {...} }.

export const PICKS = 'stremonino.browse', PICKS_NAME = 'Stremonino Browse', FRONT = '@front';
const CINEMETA = 'com.linvo.cinemeta', STICK = '.stickrows', uniq = (l) => [...new Set(l)];

/** The account's add-ons (their manifests), read: only those a page could reach. */
export function addonsOf(list) {
  return list.filter((a) => a?.manifest && /^https:/.test(a.transportUrl || '')).map((a) => {
    const m = a.manifest, id = String(m.id || ''), stick = !!a.stickRows || id.endsWith(STICK);
    return { id: id.endsWith(STICK) ? id.slice(0, -STICK.length) : id, stick, name: m.name || id || 'Add-on', base: a.transportUrl.replace(/\/manifest\.json$/, ''), catalogs: (m.catalogs || []).filter((c) => c && typeof c === 'object').map((c) => ({
      type: String(c.type || ''), id: String(c.id || ''), name: c.name || String(c.id || ''), required: uniq([...(c.extra || []).filter((e) => e?.isRequired).map((e) => e.name), ...(c.extraRequired || [])]), extras: uniq([...(c.extra || []).map((e) => e?.name), ...(c.extraSupported || [])]) })) };
  });
}
export const isAio = (a) => (/aiometadata/i.test(a.id) || /aiometadata/i.test(a.name.replace(/ /g, ''))) && (a.base + '/').includes('/stremio/');
const openable = (c) => c.required.every((r) => r === 'genre');
export const searchable = (c) => c.extras.includes('search') && c.required.every((r) => r === 'search') && c.id !== 'gemini.search';
/** One installed for its rows takes the place of the add-on with the same id. */
export const rowAddons = (list) => { const swapped = new Set(list.filter((a) => a.stick).map((a) => a.id)); return list.filter((a) => a.stick || !swapped.has(a.id)); };
export const rowKey = (a, c) => `${a.name}|${c.type}|${c.id}`;
export const keyOf = (e) => rowKey(e.addon, e.catalog);
export const parts = (path) => (path || '').split(' > ').map((x) => x.trim()).filter(Boolean);

const AUTO = [['Streaming', 'netflix|prime video|disney+|apple tv|hbo|paramount|hulu|peacock|starz|crunchyroll|hayu|sky |now tv|itv|bbc|channel 4'], ['Kids & Family', 'kids|family|nick|cartoon|pixar|dreamworks|disney'], ['Documentaries', 'documentar|docs|nature'], ['Decades', '70s|80s|90s|2000s|2010s|2020s|decade'],
  ['Studios & Directors', 'studio|pictures|director|a24|marvel|lucasfilm|blumhouse'], ['Collections', 'collection|film series'], ['Indian', 'bollywood|india|hindi|tamil|telugu'], ['Anime', 'anime|mal '], ['Charts', 'top 250|top rated|imdb|anticipated|certified|chart|award'],
  ['Genres', 'action|adventure|comedy|crime|drama|fantasy|horror|mystery|romance|sci-fi|science fiction|thriller|war|western|history|music|animat|sitcom']].map(([f, w]) => [f, w.split('|')]);
export const autoFolder = (name) => { const n = ` ${name.toLowerCase()} `; return AUTO.find(([, w]) => w.some((x) => n.includes(x)))?.[0] || 'More'; };
export function split(name) { const i = name.indexOf(': '), max = name.slice(0, Math.max(i, 0)).includes(' > ') ? 60 : 24; return i >= 1 && i <= max ? [name.slice(0, i).trim(), name.slice(i + 2).trim()] : [null, name]; }
const isPersonal = (c) => ['mdblist.watchlist', 'trakt.watchlist', 'simkl.watchlist'].some((x) => c.id.startsWith(x)) || /watchlist/i.test(c.name);
function topicOf(c) {
  const n = c.name.toLowerCase(), id = c.id.toLowerCase(), has = (...w) => w.some((x) => n.includes(x));
  return isPersonal(c) ? 'Your lists' : has('director') ? 'Directors' : has('actor', 'starring') ? 'Actors' : has('anime') ? 'Anime' : has('doc', 'true crime', 'nature', 'history', 'space ', 'war ') || id.includes('docs_') ? 'Documentaries' : has('kids', 'family', 'animation', 'cartoon') ? 'Kids & Family'
    : has('collection', 'franchise', 'saga') || id.startsWith('tmdb.collection') ? 'Collections' : has('top 10', 'top 100', 'trending', 'chart', 'popular', 'most watched') ? 'Charts' : has('latest', 'new ', 'cinema', 'coming', 'upcoming', 'release') ? 'New & Latest' : /\b(19|20)\d0s\b/.test(n) || has('decade') ? 'Decades'
      : has('based on', 'gems', 'true stor', 'book', 'award', 'oscar') ? 'Themes' : has('sitcom') ? 'Sitcoms' : has('reality') ? 'Reality' : 'More rows';
}

/** Your arrangement, from the shared settings' "layout". */
export function layoutOf(text) {
  let o; try { o = JSON.parse(text || '{}'); } catch { o = null; } if (!o || typeof o !== 'object') o = {}; const map = (v) => v && typeof v === 'object' && !Array.isArray(v) ? v : {}, list = (v) => Array.isArray(v) ? v : [];
  return { folder: map(o.folder), name: map(o.name), order: map(o.order), hidden: new Set(list(o.hidden)), copies: list(o.copies), homeFolder: map(o.homeFolder), combos: list(o.combos).filter((c) => c?.id).map((c) => ({ id: c.id, name: c.name || '', parts: list(c.parts), browse: c.browse !== false, index: c.index !== false })), hideBrowse: new Set(list(o.hideBrowse)), hideIndex: new Set(list(o.hideIndex)) };
}
const own = (o, k) => Object.hasOwn(o, k) ? o[k] : undefined;
const arrange = (entries, d) => entries.map((e) => { const k = keyOf(e), name = own(d.name, k) ?? e.name; if (e.copy) return { ...e, folder: own(d.homeFolder, k) || e.folder, name }; const f = own(d.folder, k); return { ...e, folder: f === undefined ? e.folder : f || null, name }; });

function auto(list, hidden, filing) {
  const pairs = rowAddons(list).flatMap((a) => a.catalogs.filter((c) => openable(c) && !hidden.has(rowKey(a, c))).map((c) => [a, c])), top = (p) => p.split(' > ')[0].trim(), count = new Map();
  for (const [, c] of pairs) { const p = split(c.name)[0]; if (p != null) count.set(top(p), (count.get(top(p)) || 0) + 1); }
  const others = pairs.some(([a, c]) => a.id !== CINEMETA && !c.required.length);
  const rows = pairs.map(([addon, catalog]) => { let [prefix, name] = split(catalog.name); if (prefix == null || (count.get(top(prefix)) || 0) < 2) [prefix, name] = [null, catalog.name]; return { addon, catalog, name, copy: false, folder: own(filing.refile || {}, `${catalog.id}|${catalog.type}`) ?? (addon.id === CINEMETA && others ? 'Cinemeta' : null) ?? prefix ?? (catalog.required.length ? autoFolder(catalog.name) : null) }; });
  return [...rows, ...rows.filter((e) => e.folder == null).map((e) => ({ ...e, folder: topicOf(e.catalog), copy: true }))];
}

/** Copies of Index rows, and rows made of several, as rows of their own; each has [parts]: [[addon, catalog], …]. */
function picks(list, base, d, hidden, filing) {
  const rows = rowAddons(list), addons = [...rows].sort((a, b) => (a.stick ? 0 : isAio(a) ? 1 : 2) - (b.stick ? 0 : isAio(b) ? 1 : 2)), at = new Map(); for (const a of addons) for (const c of a.catalogs) if (openable(c)) { const k = `${c.id}|${c.type}`; if (!at.has(k)) at.set(k, [a, c]); }
  const byKey = new Map(); for (const a of rows) for (const c of a.catalogs) if (!byKey.has(rowKey(a, c))) byKey.set(rowKey(a, c), [a, c]);
  const front = new Set(base.filter((e) => e.folder == null).map(keyOf)), found = new Map(), index = new Map(), put = (k, name, p) => found.set(k, { name, p });
  for (const x of filing.browse || []) { const p = (x.parts || []).map((k) => at.get(k)).filter(Boolean); if (!p.length || (p.length === 1 && front.has(rowKey(...p[0])))) continue; if (x.browse !== false) put('d:' + x.name, x.name, p); if (p.length > 1 && x.folder) { put('i:' + x.name, x.name, p); index.set('i:' + x.name, x.folder); } }
  const single = new Set([...found.values()].filter((v) => v.p.length === 1).map((v) => rowKey(...v.p[0])));
  for (const c of d.combos) { const p = c.parts.map((k) => byKey.get(k)).filter(Boolean); if (!p.length) continue; if (c.browse) put('ub:' + c.id, c.name, p); if (c.index) { put('ui:' + c.id, c.name, p); index.set('ui:' + c.id, 'My combined rows'); } }
  for (const k of d.copies) {
    if (k.startsWith(PICKS_NAME + '|')) { const id = k.slice(k.lastIndexOf('|') + 1), twin = id.startsWith('i:') ? 'd:' + id.slice(2) : null, f = found.get(id); if (f && !(twin && found.has(twin))) found.set('c:' + k, f); continue; }
    const e = base.find((x) => keyOf(x) === k); if (!e || e.folder == null || single.has(k)) continue; const f = parts(e.folder).at(-1); put('c:' + k, !f || e.name.toLowerCase().includes(f.toLowerCase()) ? e.name : `${f} · ${e.name}`, [[e.addon, e.catalog]]);
  }
  const addon = { id: PICKS, name: PICKS_NAME, base: '', stick: false, catalogs: [] };
  return [...found].map(([id, { name, p }]) => { const types = uniq(p.map(([, c]) => c.type)); return { addon, catalog: { type: types.length === 1 ? types[0] : 'all', id, name, required: [], extras: [] }, folder: index.get(id) ?? null, name, copy: false, parts: p }; }).filter((e) => !hidden.has(keyOf(e)));
}

/** Every row that isn't hidden, with the folder it's in (null: Browse). */
export function entriesOf(list, hidden, d, filing = {}) {
  const all = arrange(auto(list, hidden, filing), d), filed = new Set(all.filter((e) => !e.copy && e.folder != null).map(keyOf)), base = all.filter((e) => !e.copy || !filed.has(keyOf(e)));
  return [...base, ...arrange(picks(list, base, d, hidden, filing), d)];
}
const sorted = (d, path, items, id) => { const order = own(d.order, path); if (!Array.isArray(order)) return items; const pos = new Map(order.map((x, i) => [x, i])); return items.map((x, i) => ({ x, i, p: pos.get(id(x)) ?? Infinity })).sort((a, b) => a.p === b.p ? a.i - b.i : a.p - b.p).map((y) => y.x); };
const once = (l) => { const seen = new Set(); return l.filter((e) => !seen.has(keyOf(e)) && seen.add(keyOf(e))); };
/** Browse's rows, in your order. */
export const frontOf = (entries, d) => once(sorted(d, FRONT, entries.filter((e) => e.folder == null && !d.hideBrowse.has(keyOf(e))), (e) => 'r:' + keyOf(e)));
/** The Index: { name, path, folders, rows, count }, in your order. */
export function treeOf(entries, d) {
  const node = (name, path, list, depth) => {
    const groups = new Map(), direct = []; for (const e of list) { const p = parts(e.folder); if (p.length > depth) { if (!groups.has(p[depth])) groups.set(p[depth], []); groups.get(p[depth]).push(e); } else direct.push(e); }
    const last = groups.get('More'); if (last) { groups.delete('More'); groups.set('More', last); }
    const subs = [...groups].map(([n, l]) => node(n, path ? `${path} > ${n}` : n, l, depth + 1)).filter((n) => !d.hidden.has(n.path)), all = sorted(d, path, [...subs, ...direct], (x) => x.folders ? 'f:' + x.name : 'r:' + keyOf(x)), folders = all.filter((x) => x.folders), rows = once(all.filter((x) => !x.folders));
    return { name, path, folders, rows, count: rows.length + folders.reduce((n, f) => n + f.count, 0) };
  };
  return node('', '', entries.filter((e) => e.folder != null && !d.hideIndex.has(keyOf(e))), 0);
}
export const findIn = (root, path) => parts(path).reduce((n, p) => n?.folders.find((f) => f.name === p), root) || null;

/** Folders, then rows, whose names hold every word of [q]: [{ to: 'folder' | 'row', path | key, name, where }]. */
export function placesFor(q, root, front, most = 8) {
  const words = q.toLowerCase().split(/\s+/).filter((w) => w.length > 1), hit = (s) => words.every((w) => s.toLowerCase().includes(w)), out = [], seen = new Set(); if (!words.length) return out;
  const row = (e, where) => { const k = keyOf(e); if (hit(e.name) && !seen.has(k)) { seen.add(k); out.push({ to: 'row', key: k, name: e.name, where }); } };
  const walk = (n, trail) => { for (const f of n.folders) { if (hit(f.name)) out.push({ to: 'folder', path: f.path, name: f.name, where: `folder · Index${trail.map((t) => ' › ' + t).join('')} · ${f.count} rows` }); walk(f, [...trail, f.name]); } for (const e of n.rows) row(e, 'row · Index' + trail.map((t) => ' › ' + t).join('')); }; walk(root, []); for (const e of front) row(e, 'row · Browse');
  const same = (p) => p.name.toLowerCase() === q.trim().toLowerCase() ? 0 : 1; return out.sort((a, b) => (a.to === 'folder' ? 0 : 1) - (b.to === 'folder' ? 0 : 1) || same(a) - same(b)).slice(0, most);
}

// ── Titles ──────────────────────────────────────────────────────────────────

const day = (s) => /^(?!1970)\d{4}-\d{2}-\d{2}/.test(s || '') ? s.slice(0, 10) : '', http = (s) => /^https?:/.test(s || '') ? String(s).trim() : '';
/** A row's answer, read: [{ id, type, name, year, rating, runtime, genres, story, poster, background, released }]. */
export function metasOf(o) {
  const seen = new Set(); return (Array.isArray(o?.metas) ? o.metas : []).filter((m) => m?.id && !seen.has(m.type + m.id) && seen.add(m.type + m.id)).map((m) => { const g = m.genres || m.genre, r = String(m.imdbRating ?? '').trim(), y = String(m.releaseInfo || m.year || ''); return { id: String(m.id), type: String(m.type || ''), name: m.name || String(m.id), year: y.startsWith('1970') ? '' : y, rating: Number(r) > 0 ? r : '', runtime: String(m.runtime || ''), genres: Array.isArray(g) ? g.filter((x) => typeof x === 'string') : [], story: m.description || '', poster: http(m.poster), background: http(m.background), released: day(m.released) }; });
}
/** Several rows' pages taken in turn, without repeats. */
export function inTurn(lists) { const out = [], seen = new Set(); for (let i = 0; i < Math.max(0, ...lists.map((l) => l.length)); i++) for (const l of lists) if (l[i] && !seen.has(l[i].id)) { seen.add(l[i].id); out.push(l[i]); } return out; }

export const SORTS = { match: 'Best match', name: 'Name A–Z', newest: 'Newest first', oldest: 'Oldest first', rating: 'Highest rated' };
export function sortMetas(list, how) {
  const out = (m) => m.released || (/\d{4}/.exec(m.year)?.[0] ?? '').replace(/.+/, '$&-00-00'), cmp = (a, b) => a < b ? -1 : a > b ? 1 : 0, name = (m) => m.name.toLowerCase().replace(/^the /, ''), rate = (m) => Number(String(m.rating).replace(',', '.')) || 0;
  const by = { name: (a, b) => cmp(name(a), name(b)), newest: (a, b) => cmp(out(b), out(a)), oldest: (a, b) => cmp(out(a) || '9999', out(b) || '9999'), rating: (a, b) => rate(b) - rate(a) }[how]; return by ? [...list].sort(by) : list;
}

const plain = (s) => s.toLowerCase().replace(/&/g, ' ').replace(/[^\p{L}\p{N} ]/gu, ' ').replace(/\s+/g, ' ').trim();
/** 0 the same title, 1 starts with it, 2 has it as whole words, 3 has it somewhere, 4 none of those. */
export function closeness(name, q) { const n = plain(name), w = plain(q); return !w ? 4 : n === w ? 0 : n.startsWith(w) ? 1 : ` ${n} `.includes(` ${w} `) ? 2 : n.includes(w) ? 3 : 4; }
/** [found]: [{ meta, addon (its name), kind (its catalogue's type) }], in the add-ons' order. Gives { best, films, shows, collections, other }. */
export function groupFound(found, q) {
  const isSet = ({ meta: m, addon, kind }) => m.type.startsWith('collection') || kind.startsWith('collection') || /collection/i.test(addon) || (/collection$/i.test(m.name) && /^\d{4}\s*[-–]\s*\d{4}$/.test(m.year.trim()));
  const ranked = found.map((f, i) => ({ f, i, c: closeness(f.meta.name, q) })).sort((a, b) => a.c - b.c || a.i - b.i), sets = ranked.filter((r) => isSet(r.f)), rest = ranked.filter((r) => !isSet(r.f)), list = (l) => l.map((r) => r.f.meta), best = ranked.filter((r) => r.c <= 1).slice(0, 10);
  return { best: list(best.length ? best : rest.slice(0, 4)), films: list(rest.filter((r) => r.f.meta.type === 'movie')), shows: list(rest.filter((r) => r.f.meta.type === 'series')), collections: list(sets), other: list(rest.filter((r) => !['movie', 'series'].includes(r.f.meta.type))) };
}
