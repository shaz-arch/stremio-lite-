// The Stremio account, asked straight from the page: nothing passes through a server of ours. The password is never
// kept; the sign-in lasts until the tab is closed.

const API = 'https://api.strem.io/api/', LINK = 'https://link.stremio.com/api/v2/', KEPT = 'stremonino-web-session';
let key = null;
try { key = sessionStorage.getItem(KEPT); } catch { /* a browser that keeps nothing */ }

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
function keep(k) { key = k; try { sessionStorage.setItem(KEPT, k); } catch { /* until the page is left */ } }

export const signedIn = () => !!key;
export function signOut() { key = null; try { sessionStorage.removeItem(KEPT); } catch { /* nothing kept */ } }

export async function signIn(email, password) {
  const r = await ask('login', { type: 'Login', email, password });
  if (!r?.authKey) throw new Error('Stremio didn\'t send a sign-in back.');
  keep(r.authKey);
}

/** Signing in on Stremio's own page: gives its address, and [done] settles once it's approved there. */
export async function signInByLink() {
  const d = await get(LINK + 'create?type=Create'), { code, link } = d.result || d;
  if (!code || !/^https:\/\/([a-z]+\.)?stremio\.com\//.test(link || '')) throw new Error('Stremio didn\'t send a link.');
  const done = (async () => {
    for (const end = Date.now() + 270_000; Date.now() < end;) {
      await new Promise((r) => setTimeout(r, 3000));
      const a = await get(LINK + 'read?type=Read&code=' + encodeURIComponent(code)).catch(() => null);
      const k = (a?.result || a)?.authKey;
      if (k) return keep(k);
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

let addons = null;
/** The account's add-ons that give streams for this title. */
async function givers(type, id) {
  addons ??= (await ask('addonCollectionGet', { type: 'AddonCollectionGet', authKey: key, update: false })).addons;
  return addons.filter((a) => /^https:/.test(a.transportUrl) && a.manifest && has(a.manifest, 'stream', type, id));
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
