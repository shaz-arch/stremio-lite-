// The Basket: the billboard, then your rows, as Modern lays them out.

import { dropFilm, entry, IDS, lists, offGoing, put, take, titlesOf, unfollow, favourite } from '../account/basket.js';
import * as store from './store.js';
import { actions, button, el, go, icon, label, picture, poster, shelf, titleAt, wideOf } from './ui.js';

/** Each folder: its name, picture, what an empty one says. */
export const FOLDERS = {
  pinned: ['Pinned', 'pin', 'Nothing pinned.'], going: ['Continue watching', 'history', 'Nothing part-watched.'], next: ['Next watch', 'next', 'Nothing to play next.'], ready: ['Ready', 'ready', 'Nothing ready.'], checkout: ['Checkout', 'checkout', 'Checkout is empty.'],
  episodes: ['New episodes', 'tv', 'Nothing followed for new episodes.'], better: ['Better versions', 'best', 'Nothing waiting for a better version.'], streams: ['New streams', 'film', 'Nothing waiting for a stream.'], seasons: ['Next seasons', 'tv', 'Nothing followed for new seasons.'],
  watched: ['Watched', 'eye', 'Nothing watched yet.'], favourites: ['Favourites', 'heart', 'No favourites yet.'],
};
const asTitle = (x) => ({ id: x.title, type: x.type, name: x.name, year: x.year });

/** What a long press on a poster offers, by the row it's in. */
export const menuFor = (key, list) => (x) => {
  const t = asTitle(x), off = (words, id, how, m) => ({ words, act: async () => { await store.update(id, how); return m; } });
  const here = { pinned: off('Unpin', IDS.pinned, take(IDS.pinned, x.id), 'Unpinned'), going: off('Take off Continue watching', t.id, offGoing(t), 'Off Continue watching'), next: off('Take off Next watch', IDS.next, take(IDS.next, x.id), 'Off Next watch'), checkout: off('Take off Checkout', IDS.basket, take(IDS.basket, x.id), 'Off Checkout'),
    ready: off('Take off Ready', IDS.waiting, take(IDS.waiting, x.id), 'Off Ready'), better: off('Stop waiting', IDS.waiting, take(IDS.waiting, x.id), 'Stopped waiting'), favourites: off('Take off Favourites', t.id, favourite(t, false), 'Off Favourites'), episodes: off('Stop following', IDS.following, unfollow(t.id), 'Stopped following'), seasons: off('Stop following', IDS.following, unfollow(t.id), 'Stopped following'),
    streams: { words: 'Stop waiting', act: async () => { if (store.inLists(IDS.waiting).some((e) => e.id === x.id)) await store.update(IDS.waiting, take(IDS.waiting, x.id)); await store.update(IDS.following, dropFilm(x.id)); return 'Stopped waiting'; } }, list: list && off(`Take off ${list.name}`, titlesOf(list.id), take(titlesOf(list.id), x.id), `Off ${list.name}`) }[key];
  actions(x.name, x.line, [{ words: 'Open', main: true, act: () => { go(titleAt(x.type, x.title)); } }, ['checkout', 'ready', 'pinned', 'favourites', 'list'].includes(key) && toNext(t), here]);
};
/** Into Next watch: it's decided, so it leaves Checkout. */
export const toNext = (t, main) => ({ words: 'Add to Next watch', main, act: async () => { await store.update(IDS.next, put(IDS.next, entry(t))); if (store.inLists(IDS.basket).some((e) => e.id === t.id)) await store.update(IDS.basket, take(IDS.basket, t.id)); return 'Added to Next watch'; } });

export const posters = (key, items, list) => items.map((x) => poster(x, { menu: menuFor(key, list), poster: store.raw.get(x.title)?.poster }));

// ── The billboard ───────────────────────────────────────────────────────────

let at = 0, touched = 0, turn = 0;
function slides(b) {
  const first = (k, word) => b[k][0] && { ...b[k][0], word }, all = [first('going', 'CONTINUE WATCHING'), first('next', 'NEXT WATCH'), first('ready', 'READY TO WATCH'), first('episodes', 'COMING BACK') || first('streams', 'COMING') || first('seasons', 'COMING BACK'), first('checkout', 'IN CHECKOUT')].filter(Boolean);
  return all.filter((s, i) => all.findIndex((x) => x.title === s.title) === i);
}
/** Turns [list] over, a picture at a time: each { title, type, name, word, line }. */
export function billboard(list) {
  clearInterval(turn); if (!list.length) return null; at %= list.length;
  const stage = el('div', 'stage'), dots = el('div', 'dots', list.map(() => el('i'))), box = el('section', 'billboard', stage, dots); box.ariaLabel = 'On the billboard';
  const made = list.map((s) => { const a = el('a', 'slide', picture([wideOf(s.title), store.raw.get(s.title)?.poster], 'wide'), el('div', 'words', el('span', 'badge', s.word), el('strong', '', s.name), s.line ? el('span', 'mono', s.line) : null)); a.href = '#/' + titleAt(s.type, s.title); a.draggable = false; return a; }); stage.append(...made);
  const show = (n) => { at = (n + list.length) % list.length; made.forEach((m, i) => { m.classList.toggle('on', i === at); m.inert = i !== at; }); [...dots.children].forEach((d, i) => d.classList.toggle('on', i === at)); }; show(at); dots.hidden = list.length < 2;
  let from = null, moved = false; box.onpointerdown = (e) => { from = e.clientX; moved = false; }; box.onpointerup = box.onpointercancel = (e) => { if (from != null && Math.abs(e.clientX - from) > 40) { moved = true; touched = Date.now(); show(at + (e.clientX < from ? 1 : -1)); } from = null; }; box.addEventListener('click', (e) => { if (moved) { e.preventDefault(); moved = false; } }, true);
  if (list.length > 1) { for (const [d, i, w] of [[-1, 'left', 'Previous'], [1, 'right', 'Next']]) { const a = button('arrow ' + i, '', () => { touched = Date.now(); show(at + d); }, icon(i, 28)); a.ariaLabel = w; box.append(a); } turn = setInterval(() => { if (!box.isConnected) return clearInterval(turn); if (!document.hidden && !box.matches(':hover, :focus-within') && Date.now() - touched > 8000) show(at + 1); }, 6000); }
  return box;
}

// ── The page ────────────────────────────────────────────────────────────────

export function basketPage() {
  const b = store.basket(), out = [], row = (k) => b[k].length ? shelf(k, FOLDERS[k][0], FOLDERS[k][1], posters(k, b[k].slice(0, 30)), { all: 'folder/' + k, count: b[k].length }) : null, block = (name, keys) => { const rows = keys.map(row).filter(Boolean); if (rows.length) out.push(name ? label(name) : null, ...rows); };
  const again = button('quiet refresh', 'Refresh', () => { again.classList.add('turning'); store.pull(true).then(() => again.classList.remove('turning')); }, icon('refresh', 20));
  out.push(el('header', 'top', el('h1', '', 'Basket'), again)); if (store.state.trouble) out.push(el('p', 'amber mono', store.state.trouble + (store.raw.size ? ' Showing your lists from last time.' : '')));
  if (store.state.loading && !store.raw.size) { out.push(el('p', 'mono dim', 'Getting your lists…')); return out; }
  out.push(billboard(slides(b))); block('', ['pinned']); const mine = lists(store.raw).filter((l) => l.items.length), shelfOf = (l) => shelf('list-' + l.id, l.name, 'list', posters('list', l.items.slice(0, 30), l), { all: 'list/' + l.id, count: l.items.length, note: l.on ? l.hours : '' });
  out.push(...mine.filter((l) => l.on).map(shelfOf)); block('Watching now', ['going']); block('Up next', ['next', 'ready', 'checkout']); block('Coming soon', ['episodes', 'better']); block('Following', ['streams', 'seasons']);
  const rest = mine.filter((l) => !l.on); if (rest.length) out.push(label('Lists'), ...rest.map(shelfOf));
  if (out.filter(Boolean).length < 3) out.push(el('p', 'dim', 'Nothing here yet. Search for a film or show, then play it or add it from its page.'));
  out.push(el('nav', 'rounds', ['watched', 'favourites'].map((k) => { const a = el('a', 'act', el('span', 'ring', icon(FOLDERS[k][1])), FOLDERS[k][0]); a.href = '#/folder/' + k; if (b[k].length) a.firstChild.append(el('b', '', b[k].length > 99 ? '99+' : String(b[k].length))); return a; })));
  return out;
}

/** All of one folder, or of one of your lists. */
export function folderPage(key, listId) {
  const l = listId && lists(store.raw).find((x) => x.id === listId), items = listId ? l?.items || [] : store.basket()[key] || [], [name, , none] = listId ? [l?.name || 'List', '', 'Nothing on this list.'] : FOLDERS[key] || ['Not found', '', ''];
  const films = items.filter((x) => x.type === 'movie'), shows = items.filter((x) => x.type !== 'movie'), grid = (list) => el('div', 'grid', posters(listId ? 'list' : key, list, l).map((p, i) => el('div', 'cell', p, el('span', 'under', list[i].name), list[i].line ? el('small', '', list[i].line) : null)));
  return [backTop(name, items.length), items.length ? null : el('p', 'dim', store.state.loading ? 'Getting your lists…' : none), ...(films.length && shows.length ? [label('Films'), grid(films), label('Shows'), grid(shows)] : items.length ? [grid(items)] : [])];
}
export function backTop(name, count) { const b = button('round', '', () => { if (history.length > 1) history.back(); else go(''); }, icon('back')); b.ariaLabel = 'Back'; return el('header', 'top back', b, el('h1', '', name), count ? el('span', 'count', String(count)) : null); }
