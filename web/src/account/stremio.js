// The Stremio account, asked straight from the page: nothing passes through a server of ours. The password is never
// kept; the sign-in is, on this device if you ask for that, or else until the tab is closed.

const API = 'https://api.strem.io/api/', LINK = 'https://link.stremio.com/api/v2/', KEPT = 'stremonino-web-session';
let key = null, addons = null;
try { key = localStorage.getItem(KEPT) || sessionStorage.getItem(KEPT); } catch { /* a browser that keeps nothing */ }

async function get(url, init = {}, ms = 15_000) {
  const r = await fetch(url, { ...init, credentials: 'omit', signal: AbortSignal.timeout(ms) });
  if (!r.ok) throw Object.assign(new Error(`answered ${r.status}`), { status: r.status });
  return r.json();
}
async function ask(method, body) {
  let d;
  try { d = await get(API + method, { method: 'POST', body: JSON.stringify(body) }, 20_000); } catch (e) { throw new Error('Couldn\'t reach Stremio. ' + (e.status ? `It ${e.message}.` : 'Check your connection.')); }
  if (d.error) throw new Error(method === 'login' ? 'Stremio didn\'t accept that email and password.' : 'Stremio turned that down. Sign in again.');
  return d.result;
}
function keep(k, stay) { forget(); key = k; try { (stay ? localStorage : sessionStorage).setItem(KEPT, k); } catch { /* until the page is left */ } }
function forget() { key = null; addons = null; try { globalThis.caches?.delete('stremonino-account').catch(() => {}); } catch { /* none here */ } for (const s of ['localStorage', 'sessionStorage']) try { globalThis[s].removeItem(KEPT); } catch { /* nothing kept */ } }

export const signedIn = () => !!key;
/** On this device only: the same sign-in may be in use elsewhere. */
export const signOut = forget;

export async function signIn(email, password, stay) {
  const r = await ask('login', { type: 'Login', email, password });
  if (!r?.authKey) throw new Error('Stremio didn\'t send a sign-in back.');
  keep(r.authKey, stay);
}

/** Signing in on Stremio's own page: gives its address, and [done] settles once it's approved there. */
export async function signInByLink(stay) {
  const d = await get(LINK + 'create?type=Create'), { code, link } = d.result || d;
  if (!code || !/^https:\/\/([a-z]+\.)?stremio\.com\//.test(link || '')) throw new Error('Stremio didn\'t send a link.');
  const done = (async () => {
    for (const end = Date.now() + 270_000; Date.now() < end;) {
      await new Promise((r) => setTimeout(r, 3000));
      const a = await get(LINK + 'read?type=Read&code=' + encodeURIComponent(code)).catch(() => null);
      const k = (a?.result || a)?.authKey;
      if (k) return keep(k, stay);
    }
    throw new Error('That link ran out. Start again.');
  })();
  return { link, done };
}

const has = (m, what, type, id) => (m.resources || []).some((r) => {
  if ((r.name || r) !== what) return false;
  const types = r.types || m.types || [], pre = r.idPrefixes || m.idPrefixes;
  return types.includes(type) && (!pre?.length || pre.some((p) => id.startsWith(p)));
});

// ── Where you are with a title ──────────────────────────────────────────────

/** A title's record as the account has it now; null if there's none. */
export async function record(id) {
  const got = await ask('datastoreGet', { type: 'DatastoreGet', authKey: key, collection: 'libraryItem', ids: [id], all: false });
  if (!Array.isArray(got) || got.length > 1 || got.some((r) => r?._id !== id)) throw new Error('Stremio sent something unexpected.');
  return got[0] || null;
}
/** Every record on the account; or, given ids, only those. */
export async function records(ids) {
  const got = await ask('datastoreGet', { type: 'DatastoreGet', authKey: key, collection: 'libraryItem', ids: ids || [], all: !ids });
  if (!Array.isArray(got) || got.some((r) => !r?._id)) throw new Error('Stremio sent something unexpected.');
  return got;
}
/** When each record last changed: Map of id → ms; null if Stremio doesn't say it the way it's known to. */
export async function stamps() {
  const got = await ask('datastoreMeta', { type: 'DatastoreMeta', authKey: key, collection: 'libraryItem' }).catch(() => null);
  return Array.isArray(got) && got.every((x) => Array.isArray(x) && x[0]) ? new Map(got.map(([id, t]) => [id, typeof t === 'number' ? t : Date.parse(t) || 0])) : null;
}
let line = Promise.resolve(); const told = new Set();
/** [f] is given every record changed from here, as it was sent. */
export const onChange = (f) => { told.add(f); return () => told.delete(f); };
/** Changes one record: read as it is now, changed, sent back. One at a time, in order. Gives back what was sent. */
export function change(id, how) {
  const mine = key, next = line.then(async () => {
    if (!mine || mine !== key) throw new Error('Signed out');
    const now = await how(await record(id)); if (mine !== key) throw new Error('Signed out');
    await ask('datastorePut', { type: 'DatastorePut', authKey: key, collection: 'libraryItem', changes: [now] }); for (const f of told) f(now); return now;
  });
  line = next.catch(() => {}); return next;
}

/** Whether the sign-in is kept on this device. */
export const stays = () => { try { return !!localStorage.getItem(KEPT); } catch { return false; } };

const text = (...v) => { for (const x of v) { const t = Array.isArray(x) ? x.filter((y) => typeof y === 'string').join(', ') : typeof x === 'string' || typeof x === 'number' ? String(x) : ''; if (t && t !== 'null') return t; } return ''; };
const many = (...v) => { for (const x of v) { const l = Array.isArray(x) ? x.map((y) => typeof y === 'string' ? y : y?.name || '') : typeof x === 'string' ? x.split(/,\s*/) : []; if (l.some(Boolean)) return l.filter(Boolean); } return []; };
/** A title's details, from your own add-on as the apps ask it (AIOMetadata first), or Cinemeta when that doesn't answer. */
export async function details(type, id) {
  const all = (await list()).filter((a) => /^https:/.test(a.transportUrl) && a.manifest && has(a.manifest, 'meta', type, id)), aio = (a) => /aiometadata/i.test(a.manifest.name + a.manifest.id) ? 0 : 1; all.sort((a, b) => aio(a) - aio(b));
  let m = null, from = '';
  for (const a of all.slice(0, 3)) try { m = (await get(`${a.transportUrl.replace(/\/manifest\.json$/, '')}/meta/${type}/${encodeURIComponent(id)}.json`, {}, 9_000)).meta; if (m?.name) { from = a.manifest.name; break; } } catch { m = null; }
  if (!m?.name) { m = (await get(`${CINEMETA}meta/${type}/${encodeURIComponent(id)}.json`)).meta; from = 'Cinemeta'; } if (!m?.name) throw new Error('Couldn\'t find that title.');
  const links = (c) => (m.links || []).filter((l) => l?.category === c).map((l) => l.name);
  return { id, type, from, name: m.name, year: text(m.releaseInfo, m.year), rating: /\d/.test(m.imdbRating || '') ? String(m.imdbRating) : '', runtime: text(m.runtime), genres: many(m.genres, m.genre, links('Genres')), director: many(m.director, m.directors, links('Directors')), cast: many(m.cast, links('Cast')), story: text(m.description), status: text(m.status),
    age: text(m.certification, m.app_extras?.certification), released: /^\d{4}-\d{2}-\d{2}/.test(m.released || '') ? m.released.slice(0, 10) : '', poster: text(m.poster), background: text(m.background), trailer: (m.trailers || []).map((t) => t?.source || t?.ytId).find((t) => /^[\w-]{11}$/.test(t || '')) || '',
    videos: (m.videos || []).filter((v) => v?.id).map((v) => ({ id: v.id, season: Number(v.season) || 0, episode: Number(v.episode ?? v.number) || 0, name: text(v.title, v.name), released: text(v.released, v.firstAired), story: text(v.overview, v.description), picture: text(v.thumbnail) })) };
}

/** What a title is: its name, and a show's episodes [{ id, season, episode, name, released }]. */
export async function meta(type, id) {
  const m = (await get(`${CINEMETA}meta/${type}/${encodeURIComponent(id)}.json`)).meta; if (!m) throw new Error('Couldn\'t find that title\'s episodes.');
  return { id, type, name: m.name || '', videos: (m.videos || []).filter((v) => v?.id).map((v) => ({ id: v.id, season: Number(v.season) || 0, episode: Number(v.episode ?? v.number) || 0, name: v.name || v.title || '', released: v.released || v.firstAired || '' })) };
}

const list = async () => addons ??= (await ask('addonCollectionGet', { type: 'AddonCollectionGet', authKey: key, update: false })).addons;
/** The account's add-ons with each one's list of rows as it is now: the account itself keeps only a short copy. */
export async function liveAddons() {
  return Promise.all((await list()).map(async (a) => {
    const id = String(a.manifest?.id || ''); if (!/^https:/.test(a.transportUrl || '') || id.endsWith('.detailsonly')) return a;
    const m = await get(a.transportUrl, {}, 8_000).catch(() => null), stickRows = a.stickRows || id.endsWith('.stickrows'); return m?.id && m.resources ? { ...a, manifest: m, stickRows } : { ...a, stickRows };
  }));
}
/** The account's add-ons that give streams for this title. */
async function givers(type, id) {
  return (await list()).filter((a) => /^https:/.test(a.transportUrl) && a.manifest && has(a.manifest, 'stream', type, id));
}

/** Asks each add-on at once; [each] is told as they answer: (add-on's name, its streams, or an error). */
export async function streams(type, id, each) {
  const from = await givers(type, id);
  await Promise.all(from.map(async (a) => {
    const base = a.transportUrl.replace(/\/manifest\.json$/, '');
    try {
      const d = await get(`${base}/stream/${type}/${encodeURIComponent(id)}.json`, {}, 40_000);
      each(a.manifest.name, (d.streams || []).filter((s) => /^https:/.test(s.url || '')), null);
    } catch (e) { each(a.manifest.name, [], e.name === 'TimeoutError' ? 'didn\'t answer in time' : e.status ? e.message : 'won\'t answer a web page'); }
  }));
  return from.length;
}

/** Subtitle files the account's add-ons have for this title: [{ url, lang, from }], as they answer. */
export async function subtitles(type, id, each) {
  addons ??= (await ask('addonCollectionGet', { type: 'AddonCollectionGet', authKey: key, update: false })).addons;
  let from = addons.filter((a) => /^https:/.test(a.transportUrl) && a.manifest && has(a.manifest, 'subtitles', type, id));
  if (!from.length) from = [{ transportUrl: 'https://opensubtitles-v3.strem.io/manifest.json', manifest: { name: 'OpenSubtitles' } }];
  await Promise.all(from.map(async (a) => {
    try {
      const d = await get(`${a.transportUrl.replace(/\/manifest\.json$/, '')}/subtitles/${type}/${encodeURIComponent(id)}.json`, {}, 25_000);
      each(a.manifest.name, (d.subtitles || []).filter((s) => /^https:/.test(s.url || '')).map((s) => ({ url: s.url, lang: s.lang || '', from: a.manifest.name })), null);
    } catch (e) { each(a.manifest.name, [], e.name === 'TimeoutError' ? 'didn\'t answer in time' : e.status ? e.message : 'won\'t answer a web page'); }
  }));
}

const CINEMETA = 'https://v3-cinemeta.strem.io/';
export async function search(words) {
  const one = (type) => get(`${CINEMETA}catalog/${type}/top/search=${encodeURIComponent(words)}.json`).then((d) => (d.metas || []).slice(0, 8), () => null);
  const [films, shows] = await Promise.all([one('movie'), one('series')]);
  if (!films && !shows) throw new Error('Couldn\'t search just now. Check your connection.');
  return { films: films || [], shows: shows || [] };
}
