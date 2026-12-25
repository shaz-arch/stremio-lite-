// The app: which page is open, and the tabs round it. Addresses are after the #, so any page can be reloaded or kept.

import * as stremio from '../account/stremio.js';
import { basketPage, folderPage } from './basket.js';
import { browsePage, foundPage, indexPage, rowPage, searchPage, setPage } from './browse.js';
import { signInPage, youPage } from './pages.js';
import * as store from './store.js';
import { titlePage } from './title.js';
import { el, icon } from './ui.js';

const page = document.getElementById('page'), tabs = document.getElementById('tabs'), places = new Map(); let open = null, at = null, tab = '';
const TABS = [['', 'Basket', 'basket'], ['browse', 'Browse', 'browse'], ['index', 'Index', 'index'], ['search', 'Search', 'search'], ['you', 'You', 'you']];
tabs.append(...TABS.map(([to, name, i]) => { const a = el('a', '', el('span', 'pill', icon(i)), name); a.href = '#/' + to; a.dataset.to = to; a.onclick = (e) => { if (location.hash === a.hash || (!to && !location.hash)) { e.preventDefault(); scrollTo({ top: 0, behavior: 'smooth' }); } }; return a; }));

const route = () => location.hash.replace(/^#\/?/, '').split('/').map((x) => { try { return decodeURIComponent(x); } catch { return x; } });
/** Fills the page again where it stands: the rows stay as far along as they were. */
function fill(nodes) { const rows = new Map([...page.querySelectorAll('[data-keep]')].map((r) => [r.dataset.keep, r.scrollLeft])); page.replaceChildren(...nodes.filter(Boolean)); for (const r of page.querySelectorAll('[data-keep]')) if (rows.has(r.dataset.keep)) r.scrollLeft = rows.get(r.dataset.keep); }

function show() {
  if (at != null) places.set(at, { y: scrollY, rows: [...page.querySelectorAll('[data-keep]')].map((r) => [r.dataset.keep, r.scrollLeft]) });
  open?.leave?.(); open = null; document.querySelectorAll('dialog').forEach((d) => d.close()); document.title = 'Stremonino'; at = location.hash || '#/'; const [what, a, b] = route(); page.className = 'page-' + (what || 'basket'); const inn = stremio.signedIn(); tabs.hidden = !inn;
  if (!inn) return signInPage(page, () => { store.pull(true); show(); });
  const under = { row: b === 'list' ? 'index' : 'browse', found: 'search', folder: tab === 'browse' ? 'browse' : '', list: '' }; if (what !== 'title') tab = under[what] ?? (TABS.some((t) => t[0] === what) ? what : ''); for (const t of tabs.children) if (t.dataset.to === tab) t.setAttribute('aria-current', 'page'); else t.removeAttribute('aria-current');
  if (what === 'title' && b) open = a === 'movie' || a === 'series' ? titlePage(page, a, b) : setPage(page, a, b); else if (what === 'browse') open = browsePage(page); else if (what === 'index') open = indexPage(page, a || ''); else if (what === 'row' && a) open = rowPage(page, a, b === 'list'); else if (what === 'found') open = foundPage(page, a); else if (what === 'search') open = searchPage(page); else if (what === 'you') youPage(page);
  else { const draw = () => fill(what === 'folder' ? folderPage(a) : what === 'list' ? folderPage('', a) : basketPage()); page.replaceChildren(); draw(); open = { changed: draw }; }
  const was = places.get(at); for (const [k, x] of was?.rows || []) { const r = page.querySelector(`[data-keep="${CSS.escape(k)}"]`); if (r) r.scrollLeft = x; } scrollTo(0, was && what !== 'title' ? was.y : 0); store.pull();
}
addEventListener('hashchange', show); history.scrollRestoration = 'manual'; store.on(() => { if (!document.querySelector('.player')) open?.changed?.(); });
document.addEventListener('visibilitychange', () => { if (!document.hidden && !document.querySelector('.player')) store.pull(); }); store.pull(true); show();
