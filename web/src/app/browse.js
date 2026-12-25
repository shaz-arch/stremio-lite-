// Browse, the Index, a whole row, and Search: finding something to watch among your add-ons' rows.

import { entry, IDS, put, take, favourite } from '../account/basket.js';
import { findIn, groupFound, keyOf, parts, placesFor, SORTS, sortMetas } from '../account/rows.js';
import { details } from '../account/stremio.js';
import { backTop, billboard, FOLDERS, posters, toNext } from './basket.js';
import * as cat from './catalogue.js';
import * as store from './store.js';
import { actions, button, el, go, icon, picture, poster, posterOf, shelf, titleAt } from './ui.js';

const MARKS = { going: ['history', 'part watched'], next: ['next', 'in next watch'], ready: ['ready', 'ready'], checkout: ['checkout', 'in checkout'], waiting: ['clock', 'waiting'], watched: ['check', 'watched'] };
const some = (n, w) => `${n} ${w}${n === 1 ? '' : 's'}`;
const chip = (words, on, act) => { const b = button('chip' + (on ? ' on' : ''), words, act); b.ariaPressed = String(!!on); return b; };
const kept = (k, or) => { try { return localStorage.getItem('stremonino-' + k) ?? or; } catch { return or; } }, keep = (k, v) => { try { localStorage.setItem('stremonino-' + k, v); } catch { /* for this visit only */ } };

/** What a long press on a title offers, away from the Basket. */
function menu(m) {
  const t = { id: m.id, type: m.type, name: m.name, year: m.year }, has = (k) => store.inLists(k).some((e) => e.id === m.id), record = store.raw.get(m.id), liked = !!record && !record.removed && !record.temp, plain = m.type === 'movie' || m.type === 'series';
  actions(m.name, detailLine(m), [{ words: 'Open', main: true, act: () => { go(titleAt(m.type, m.id)); } }, plain && (has(IDS.next) ? { words: 'Take off Next watch', act: async () => { await store.update(IDS.next, take(IDS.next, m.id)); return 'Off Next watch'; } } : toNext(t)),
    plain && { words: has(IDS.basket) ? 'Take off Checkout' : 'Put in Checkout', act: async () => { const on = has(IDS.basket); await store.update(IDS.basket, on ? take(IDS.basket, m.id) : put(IDS.basket, entry(t))); return on ? 'Off Checkout' : 'In Checkout, to decide on later'; } }, plain && { words: liked ? 'Take off Favourites' : 'Add to Favourites', act: async () => { await store.update(m.id, favourite(t, !liked)); return liked ? 'Off Favourites' : 'Added to Favourites'; } }]);
}
function mark(a, id) { const k = store.markOf(id); if (a.dataset.mark === (k || '')) return; a.dataset.mark = k || ''; a.querySelector('.mark')?.remove(); if (!k) return; const s = el('span', 'mark ' + k, icon(MARKS[k][0], 15)); s.title = MARKS[k][1]; a.append(s); }
function posterFor(m, caption) { const a = poster({ title: m.id, type: m.type, name: m.name, year: m.year, badge: '', rating: m.rating }, { poster: m.poster, caption, menu: () => menu(m) }); a.dataset.id = m.id; mark(a, m.id); return a; }
const remark = (page) => { for (const a of page.querySelectorAll('[data-id]')) mark(a, a.dataset.id); };

const year = (y) => y.replace(/[-–]$/, '–'), nice = (d) => new Date(d + 'T00:00:00Z').toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' });
const detailLine = (m) => [m.released ? nice(m.released) : year(m.year), m.rating && '★ ' + m.rating, m.type === 'movie' ? 'Film' : m.type === 'series' ? 'Show' : 'Collection'].filter(Boolean).join('   ');
/** A title as a line: small poster, name, then what's known about it. */
function line(m) { const a = el('a', 'titleline', picture([posterOf('', m.poster), posterOf(m.id)], 'tall', ''), el('span', 'linetext', el('strong', '', m.name), el('small', 'mono', detailLine(m)), m.genres.length ? el('span', 'genres', m.genres.slice(0, 3).join(' · ')) : null)); a.href = '#/' + titleAt(m.type, m.id); a.dataset.id = m.id; a.oncontextmenu = (e) => { e.preventDefault(); menu(m); }; mark(a, m.id); return a; }
const notice = (words, again) => el('div', 'notice', el('p', again ? 'amber' : 'mono dim', words), again ? button('', 'Try again', again) : null);
const waiting = () => cat.state.trouble ? notice(cat.state.trouble, () => cat.load(true)) : notice('Loading your add-ons’ rows…');

// ── Browse ──────────────────────────────────────────────────────────────────

let kind = '';
export function browsePage(page) {
  let shown = null; const inView = new IntersectionObserver((l) => { for (const x of l) if (x.isIntersecting) { inView.unobserve(x.target); x.target.want(); } }, { rootMargin: '700px 0px' }), off = new Set(), stop = () => { off.forEach((f) => f()); off.clear(); };
  function rowOf(e) {
    const r = cat.Row.of(e), k = keyOf(e), s = shelf('row-' + k, e.name, null, [], { all: 'row/' + encodeURIComponent(k), note: e.addon.id === 'com.linvo.cinemeta' ? 'Cinemeta' : '' }), box = s.querySelector('.row-of');
    const fill = () => { const x = box.scrollLeft; if (r.items.length) { box.replaceChildren(...r.items.slice(0, 30).map((m) => posterFor(m))); box.scrollLeft = x; s.hidden = false; box.onscroll?.(); } else if (r.trouble) box.replaceChildren(notice(r.trouble, () => { box.replaceChildren(...blanks()); r.first(); })); else if (r.ended) s.hidden = true; else box.replaceChildren(...blanks()); };
    fill(); r.told.add(fill); off.add(() => r.told.delete(fill)); s.want = () => r.first(); inView.observe(s); return s;
  }
  function draw() {
    stop(); const a = cat.arranged(), b = store.basket(), rows = a?.front || [], pick = (l) => l.filter((x) => !kind || x.type === kind), hero = [...b.ready.map((x) => ({ ...x, word: 'READY' })), ...b.next.map((x) => ({ ...x, word: 'NEXT WATCH' }))].filter((x, i, l) => l.findIndex((y) => y.title === x.title) === i).slice(0, 6); shown = a;
    const head = el('header', 'top', el('h1', '', 'Browse'), rows.length ? el('span', 'count', some(rows.length, 'row')) : null), chips = el('div', 'chips', [['', 'All'], ['movie', 'Films'], ['series', 'Shows']].map(([k, w]) => chip(w, kind === k, () => { kind = k; draw(); })), chip('Index ›', false, () => go('index'))), going = pick(b.going);
    page.replaceChildren(...[head, hero.length ? billboard(hero) : null, chips, going.length ? shelf('going', FOLDERS.going[0], 'history', posters('going', going.slice(0, 30)), { all: 'folder/going', count: going.length }) : null, ...(!a ? [waiting()] : rows.length ? rows.filter((e) => !kind || e.catalog.type === kind).map(rowOf) : [notice('No rows on Browse. Your add-ons’ rows are in the Index.')])].filter(Boolean));
  }
  draw(); const heard = cat.on(redraw); cat.load();
  function redraw() { const y = scrollY, rows = [...page.querySelectorAll('[data-keep]')].map((r) => [r.dataset.keep, r.scrollLeft]); draw(); for (const [k, x] of rows) { const r = page.querySelector(`[data-keep="${CSS.escape(k)}"]`); if (r) r.scrollLeft = x; } scrollTo(0, y); }
  let was = basketSign(); function basketSign() { const b = store.basket(); return [...b.going, ...b.next, ...b.ready].map((x) => x.id + x.line).join(); }
  return { changed() { const now = basketSign(); if (cat.moved() || now !== was || cat.arranged() !== shown) { was = now; redraw(); } else remark(page); }, leave() { stop(); heard(); inView.disconnect(); } };
}
const blanks = () => Array.from({ length: 8 }, () => el('span', 'blank'));

// ── The Index ───────────────────────────────────────────────────────────────

const byName = new Set();
export function indexPage(page, path) {
  const tile = (name, note, ic, to) => { const a = el('a', 'tile', icon(ic, 26), el('strong', '', name), el('span', 'count', note)); a.href = '#/' + to; return a; };
  function draw() {
    const a = cat.arranged(), n = a && findIn(a.tree, path), az = byName.has(path), sort = (l) => az ? [...l].sort((x, y) => x.name.toLowerCase() < y.name.toLowerCase() ? -1 : 1) : l; if (!a) return page.replaceChildren(path ? backTop(parts(path).at(-1)) : el('header', 'top', el('h1', '', 'Index')), waiting());
    if (!n) return page.replaceChildren(backTop('Index'), notice('That folder isn’t there any more.'));
    const lines = [n.folders.length && some(n.folders.length, 'folder'), n.rows.length && some(n.rows.length, 'row'), !path && some(n.count, 'row') + ' in all'].filter(Boolean).join(' · '), head = path ? backTop(parts(path).join(' › ')) : el('header', 'top', el('h1', '', 'Index'));
    page.replaceChildren(head, el('div', 'under-top', el('span', 'count', lines), path ? chip('Sort: ' + (az ? 'A–Z' : 'your order'), false, () => { if (!byName.delete(path)) byName.add(path); draw(); }) : null), el('div', 'tiles', sort(n.folders).map((f) => tile(f.name, some(f.count, 'row'), 'index', 'index/' + encodeURIComponent(f.path))), sort(n.rows).map((e) => tile(e.name, `${cat.from(e)} · ${cat.kindOf(e)}`, 'rows', `row/${encodeURIComponent(keyOf(e))}/list`))), !n.folders.length && !n.rows.length ? notice('No folders: every row is on Browse.') : '');
  }
  draw(); const heard = cat.on(draw); cat.load(); return { changed() { if (cat.moved()) draw(); }, leave: heard };
}

// ── All of one row, or of one group found ───────────────────────────────────

const looks = new Map();
/** Titles as posters or as a list, sorted as you like. [r]: { items, more?(), ended, busy, trouble, told }. */
function whole(page, name, note, r, id, asList) {
  const s = looks.get(id) || { sort: 'match', list: kept('look', asList ? 'list' : 'posters') === 'list', hide: false }; looks.set(id, s); if (!s.set) { s.list = asList; s.set = true; }
  const head = backTop(name), tools = el('div', 'tools'), box = el('div', ''), foot = el('div', 'foot'); page.replaceChildren(head, tools, box, foot);
  const sort = el('select', ''); sort.ariaLabel = 'Sort'; sort.append(...Object.entries(SORTS).map(([v, w]) => { const o = el('option', '', w); o.value = v; return o; })); sort.value = s.sort; sort.onchange = () => { s.sort = sort.value; fill(true); };
  const tool = () => tools.replaceChildren(sort, chip('Posters', !s.list, () => { s.list = false; tool(); fill(true); }), chip('List', s.list, () => { s.list = true; tool(); fill(true); }), chip('Hide watched', s.hide, () => { s.hide = !s.hide; tool(); fill(true); }), el('span', 'count', note)); tool();
  let done = [];
  function fill(again) {
    const list = sortMetas(r.items, s.sort).filter((m) => !s.hide || store.markOf(m.id) !== 'watched'), wrap = box.firstChild, same = !again && wrap && done.every((id2, i) => list[i]?.id === id2), make = (m) => s.list ? line(m) : el('div', 'cell', posterFor(m), el('span', 'under', m.name), el('small', '', year(m.year)));
    if (same) wrap.append(...list.slice(done.length).map(make)); else box.replaceChildren(el('div', s.list ? 'lines' : 'grid', list.map(make))); done = list.map((m) => m.id);
    foot.replaceChildren(r.trouble ? notice(r.trouble, () => { foot.replaceChildren(notice('Loading…')); r.more(); }) : !r.ended ? notice('Loading…') : !list.length ? notice(r.items.length ? 'You’ve watched them all.' : 'Nothing in this row.') : notice(`${list.length} title${list.length === 1 ? '' : 's'}, that’s all of them.`)); near();
  }
  const near = () => { if (!r.ended && !r.busy && !r.trouble && foot.isConnected && foot.getBoundingClientRect().top < innerHeight + 900) r.more(); }, told = () => fill(false);
  addEventListener('scroll', near, { passive: true }); addEventListener('resize', near); r.told.add(told); fill(true); r.first?.(); return { changed: () => { if (s.hide) fill(true); else remark(page); }, leave() { removeEventListener('scroll', near); removeEventListener('resize', near); r.told.delete(told); } };
}
export function rowPage(page, key, asList) {
  let inner = null; const open = () => { const e = cat.arranged()?.byKey.get(key); if (!e) { page.replaceChildren(backTop('Row'), cat.arranged() && !cat.state.trouble ? notice('That row isn’t there any more.') : waiting()); return; } inner ??= whole(page, e.name, `${cat.from(e)} · ${cat.kindOf(e)}`, cat.Row.of(e), key, asList); };
  open(); const heard = cat.on(open); cat.load(); return { changed: () => inner ? inner.changed() : open(), leave() { heard(); inner?.leave(); } };
}

/** A film series: its films, by date. */
export function setPage(page, type, id) {
  page.replaceChildren(backTop('Collection'), notice('Loading…')); let over = false;
  details(type, id).then((m) => { if (over) return; const films = m.videos.map((v) => ({ id: v.id, type: 'movie', name: v.name || v.id, year: v.released.slice(0, 4), released: v.released.slice(0, 10), rating: '', genres: [], poster: v.picture })).sort((a, b) => (a.released || '9') < (b.released || '9') ? -1 : 1); page.replaceChildren(backTop(m.name, films.length), m.story ? el('p', '', m.story) : '', el('div', 'grid', films.map((f) => el('div', 'cell', posterFor({ ...f, poster: '' }), el('span', 'under', f.name), el('small', '', f.year))))); }, (e) => { if (!over) page.replaceChildren(backTop('Collection'), notice(e.message, () => setPage(page, type, id))); });
  return { changed: () => remark(page), leave() { over = true; } };
}

// ── Search ──────────────────────────────────────────────────────────────────

let words = '', found = [], count = [0, 0], trouble = [], asking = null, wait = 0;
const recent = () => kept('searches', '').split('\n').filter(Boolean), remember = (q) => { if (q.length > 1) keep('searches', [q, ...recent().filter((x) => x.toLowerCase() !== q.toLowerCase())].slice(0, 8).join('\n')); };
export function forgetSearches() { asking?.abort(); words = ''; found = []; count = [0, 0]; try { localStorage.removeItem('stremonino-searches'); } catch { /* none kept */ } }
export function searchPage(page) {
  const input = el('input'), box = el('div', 'results'), form = el('form', 'searchform', input); Object.assign(input, { type: 'search', placeholder: 'Film or show', ariaLabel: 'Film or show', autocomplete: 'off', enterKeyHint: 'search', value: words });
  const row = (k, name, l) => l.length ? shelf('found-' + k, name, null, l.slice(0, 20).map((m) => posterFor(m, `${m.name}${m.year ? ' · ' + year(m.year) : ''}`)), { count: l.length, all: k === 'best' ? null : 'found/' + k }) : null;
  function show() {
    if (words.length < 2) { const r = recent(); return box.replaceChildren(...(r.length ? [el('h2', 'label', 'Recent searches'), el('div', 'chips', r.map((q) => chip(q, false, () => { input.value = q; ask(true); })), chip('Clear', false, () => { keep('searches', ''); show(); }))] : [])); }
    const g = groupFound(found, words), a = cat.arranged(), places = a ? placesFor(words, a.tree, a.front) : [], keepX = new Map([...box.querySelectorAll('[data-keep]')].map((x) => [x.dataset.keep, x.scrollLeft])), done = count[0] >= count[1];
    const status = !done ? `Searching ${count[1]} lists… ${count[0]} done` : !count[1] ? 'None of your add-ons can search.' : !found.length ? `Nothing found for “${words}”.` : '';
    box.replaceChildren(...[status ? notice(status) : null, row('best', 'Best matches', g.best), row('films', 'Films', g.films), row('shows', 'Shows', g.shows), row('collections', 'Collections', g.collections), row('other', 'Other', g.other), places.length ? el('h2', 'label', 'Folders & rows') : null, places.length ? el('div', 'tiles', places.map((p) => { const x = el('a', 'tile', icon(p.to === 'folder' ? 'index' : 'rows', 26), el('strong', '', p.name), el('span', 'count', p.where)); x.href = '#/' + (p.to === 'folder' ? 'index/' + encodeURIComponent(p.path) : `row/${encodeURIComponent(p.key)}/list`); return x; })) : null, done && trouble.length ? el('p', 'mono dim', trouble.join('\n')) : null].filter(Boolean));
    for (const x of box.querySelectorAll('[data-keep]')) if (keepX.has(x.dataset.keep)) x.scrollLeft = keepX.get(x.dataset.keep);
  }
  function ask(now) {
    clearTimeout(wait); const q = input.value.trim(); if (now) remember(q); if (q === words && (found.length || count[0] < count[1])) return; asking?.abort(); words = q; found = []; trouble = []; count = [0, 0]; if (q.length < 2) return show(); count = [0, 1]; show();
    const mine = asking = new AbortController(); cat.search(q, mine.signal, (l, done, of, bad) => { if (asking !== mine) return; found = l; count = [done, of]; trouble = bad; if (box.isConnected) show(); });
  }
  input.oninput = () => { clearTimeout(wait); wait = setTimeout(() => ask(false), 500); }; form.onsubmit = (e) => { e.preventDefault(); input.blur(); ask(true); }; box.addEventListener('click', (e) => { if (e.target.closest('.poster')) remember(words); });
  page.replaceChildren(el('header', 'top', el('h1', '', 'Search')), form, box); show(); if (!words && matchMedia('(hover: hover)').matches) input.focus({ preventScroll: true }); cat.load(); return { changed: () => remark(page), leave: () => clearTimeout(wait) };
}
/** One group of what was found, in full. */
export function foundPage(page, group) { const l = groupFound(found, words)[group] || []; if (!l.length) { go('search'); return null; } return whole(page, { films: 'Films', shows: 'Shows', collections: 'Collections', other: 'Other' }[group] || 'Found', `for “${words}”`, { items: l, ended: true, told: new Set() }, 'found ' + group + words, false); }
