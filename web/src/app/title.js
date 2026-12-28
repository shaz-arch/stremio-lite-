// A title's page: what it is, one button that plays the best copy this browser can, its episodes, and where it goes in your Basket.

import * as basket from '../account/basket.js';
import { allIds, aired, episodes, label, place, readMarks } from '../account/record.js';
import { details, streams } from '../account/stremio.js';
import { playable, said, shut } from '../find/copies.js';
import { log } from '../player/log.js';
import { prefs } from '../player/prefs.js';
import { clock } from '../player/words.js';
import { toNext } from './basket.js';
import * as store from './store.js';
import { actions, button, el, go, icon, label as heading, picture, poster, posterOf, say, sheet, shelf, titleAt, wideOf } from './ui.js';

const { IDS } = basket, known = new Map(), looks = new Map(), alike = new Map(), FRESH = 600_000;
const player = () => Promise.all([import('../player/screen.js'), import('../watch/sitting.js')]);
const hours = (r) => { const m = /^(\d+)\s*min/i.exec(r || ''); return m && m[1] >= 60 ? `${Math.floor(m[1] / 60)}h${m[1] % 60 ? String(m[1] % 60).padStart(2, '0') + 'min' : ''}` : r; };
const niceDate = (d) => d.length >= 10 ? new Date(d.slice(0, 10) + 'T00:00:00Z').toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' }) : '';

/** Copies of one film or episode, asked for once and kept ten minutes: { found, done, list (what plays here, best first), wait }. */
function look(type, video, again) {
  prefs.set('described', store.setting('audioDesc') === true); // as set in the apps
  const had = looks.get(video); if (had && !again && Date.now() - had.at < FRESH) return had;
  const l = { at: Date.now(), found: [], list: [], trouble: [], done: false, told: new Set() }; looks.set(video, l); const tell = () => { l.list = playable(l.found); l.told.forEach((f) => f()); };
  l.wait = streams(type, video, (name, list, error) => { if (error) l.trouble.push(`${name} ${error}`); l.found.push(...list.map((s) => ({ s, from: name, ...said(s) }))); tell(); }).then((n) => { l.asked = n; }, (e) => { l.trouble.push(e.message); l.at = 0; }).then(() => { l.done = true; tell(); log.add(`${video}: ${l.found.length} copies, ${l.list.length} for this browser`); }); return l;
}

/** Fills [page]; gives what to run when your account changes, and when the page is left. */
export function titlePage(page, type, id) {
  const from = store.raw.get(id), listed = Object.values(IDS).flatMap((k) => store.inLists(k)).find((e) => e.id === id); let m = known.get(id), over = false, season = null, chosen = null, target = null, marks = new Set(), l = null, wanting = false, busy = false;
  const t = () => ({ id, type, name: m?.name || from?.name || listed?.name || '', year: m?.year || listed?.year || '', videos: m?.videos || [], record: store.raw.get(id) || null });
  const back = button('round over', '', () => { if (history.length > 1) history.back(); else go(''); }, icon('back')); back.ariaLabel = 'Back';
  const wide = el('div', 'backdrop'), head = el('div', 'head'), story = el('p', 'story'), playB = button('main play', '', () => press()), line = el('p', 'mono streamline'), others = button('link', 'Other streams ›', () => choose()), rounds = el('div', 'rounds'), where = el('p', 'mono dim sits'), eps = el('section', 'episodes'), more = el('section', 'details'), like = el('section', 'like');
  line.setAttribute('role', 'status'); page.replaceChildren(wide, back, el('div', 'titlebody', head, story, el('div', 'plays', playB, line, others), rounds, where, eps, more, like)); story.onclick = () => story.classList.toggle('open'); wide.append(picture([wideOf(id)], 'wide'));

  const now = () => { const v = chosen && t().videos.find((x) => x.id === chosen); return v || (type === 'series' ? t().videos.find((x) => x.id === target?.video) : null); }, video = () => chosen || target?.video || (type === 'movie' ? id : null);
  const badge = () => { if (!target) return type === 'movie' ? 'FILM' : 'SHOW'; const e = now() && type === 'series' ? ' · ' + label(now()) : ''; return chosen ? 'PICKED' + e : { resume: 'CONTINUE' + e, next: 'NEXT UP' + e, watched: type === 'movie' ? 'WATCHED ✓' : 'ALL WATCHED ✓', start: type === 'movie' ? 'FILM' : 'START' + e }[target.why]; };
  const resumeAt = () => { const s = store.raw.get(id)?.state; return video() && s?.video_id === video() || (type === 'movie' && target?.why === 'resume') ? (target?.video === video() ? target.at : 0) : 0; };

  function heads() {
    const facts = [m?.year, hours(m?.runtime), m?.rating && '★ ' + m.rating, m?.age, type === 'series' && m?.status].filter(Boolean), who = [m?.director.length && 'Dir. ' + m.director.slice(0, 2).join(', '), m?.cast.slice(0, 3).join(', ')].filter(Boolean).join(' · ');
    head.replaceChildren(picture([posterOf(id, m?.poster || from?.poster), posterOf(id)], 'tall', ''), el('div', 'about', el('span', 'badge', badge()), el('h1', '', t().name), el('p', 'mono facts', el('b', '', type === 'movie' ? 'Film' : 'Show'), facts.map((f) => ' · ' + f)), m?.genres.length ? el('p', 'mono', m.genres.join(', ')) : null, who ? el('p', '', who) : null));
    story.textContent = m?.story || ''; document.title = (t().name || 'Stremonino') + ' · Stremonino'; const w = m?.background && wideOf(id, m.background), img = wide.querySelector('img'); if (w && img && !img.src && !wide.set) { wide.set = true; wide.replaceChildren(picture([w], 'wide')); }
  }
  function playLine() {
    const e = type === 'series' && now() ? ' · ' + label(now()) : '', at = resumeAt(), words = busy ? 'Opening…' : at ? `Resume${e} from ${clock(at / 1000)}` : (target?.why === 'watched' && !chosen ? 'Play again' : 'Play best') + e; playB.replaceChildren(icon('play', 22), words);
    const v = now(), out = !v || aired(v, store.today()); playB.disabled = !video() || busy; playB.classList.toggle('dull', !!l?.done && !l.list.length || !out); others.disabled = !l;
    const best = l?.list[0]; line.classList.toggle('finding', !!l && !l.done && !best); line.textContent = !l ? '' : best ? `✓ ${l.list.length} stream${l.list.length === 1 ? '' : 's'} · best: ${best.head}` : !l.done ? 'finding streams' : !out ? `airs ${niceDate(v.released)}` : l.found.length ? `${l.found.length} found, none this browser can play` : l.asked === 0 ? 'none of your add-ons give streams for this' : 'no stream yet'; if (l?.done && l.trouble.length && !best) line.textContent += ' · ' + l.trouble.join(' · ');
  }
  function seek(again) { const v = video(); if (!v) return playLine(); const next = look(type, v, again); if (next !== l) { l?.told.delete(playLine2); l = next; l.told.add(playLine2); } playLine(); }
  const playLine2 = () => { playLine(); if (wanting && l.list.length) { wanting = false; press(); } else if (wanting && l.done) { wanting = false; say('No stream this browser can play'); } };

  async function press(copy, start) {
    const v = video(); if (!v || busy) return; if (!copy && !l?.list.length) { if (!l?.done) { wanting = true; say('Playing as soon as a stream is found'); } else seek(true); return; }
    const first = copy || l.list[0], rest = copy ? [] : l.list.slice(1, 3); busy = true; playLine();
    try { const [{ play }, { sitting }] = await player(); if (over) return; const got = await play(sitting(t(), v, first, rest, start)); await got.saving; chosen = null; season = null; } catch (e) { say(e.message); } finally { busy = false; if (!over) refresh(); }
  }
  function choose() {
    let list, all = false; const fill = () => { const good = l.list, bad = l.found.filter((c) => !good.includes(c)), row = (c, dull) => button('pick' + (dull ? ' dull' : ''), '', () => { d.close(); press(c); }, c.head, el('small', '', `${c.from}${shut(c) ? ' · a page can\'t read these' : dull ? ' · this browser may not show it' : ''}\n${c.file}`));
      list.replaceChildren(...good.slice(0, 60).map((c) => row(c)), ...(bad.length ? [all ? null : button('quiet', `${bad.length} this browser can't play ›`, () => { all = true; fill(); }), ...(all ? bad.slice(0, 40).map((c) => row(c, true)) : [])] : []).filter(Boolean), good.length || bad.length ? '' : el('p', 'dim', l.done ? 'None found.' : 'Asking your add-ons…')); };
    const d = sheet('Streams' + (type === 'series' && now() ? ' · ' + label(now()) : ''), `${l.found.length} found, ${l.list.length} for this browser`, (close) => { list = el('div', ''); fill(); return el('div', '', list, button('quiet', 'Look again', () => { close(); seek(true); })); }); l.told.add(fill); d.addEventListener('close', () => l.told.delete(fill));
  }

  // ── Where it goes ──
  const change = (list, how) => store.update(list, how), e = () => basket.entry(t());
  function acts() {
    const s = basket.sits(store.raw, id), act = (ic, words, on, f, n) => { const b = button('act' + (on ? ' on' : ''), words, async () => { try { const x = await f(); if (typeof x === 'string') say(x); } catch (x) { say(x.message); } }, el('span', 'ring', icon(ic), n ? el('b', '', String(n)) : null)); b.ariaPressed = String(!!on); return b; };
    const flip = (on, list, off) => async () => { await change(list, on ? basket.take(list, id) : basket.put(list, e())); return off[on ? 1 : 0]; };
    rounds.replaceChildren(
      act('basket', 'Basket', s.next || s.favourite || s.pinned, () => { actions('Basket · ' + t().name, 'Line it up next, keep it as a favourite, or pin it.', [s.next ? { words: 'Take off Next watch', act: flip(true, IDS.next, ['', 'Off Next watch']) } : toNext(t(), true), { words: s.favourite ? 'Take off Favourites' : 'Add to Favourites', act: async () => { await change(id, basket.favourite(t(), !s.favourite)); return s.favourite ? 'Off Favourites' : 'Added to Favourites'; } }, { words: s.pinned ? 'Unpin' : 'Pin', act: flip(s.pinned, IDS.pinned, ['Pinned', 'Unpinned']) }]); }),
      act('checkout', 'Checkout', s.checkout, flip(s.checkout, IDS.basket, ['In Checkout, to decide on later', 'Off Checkout'])), act('list', 'Lists', s.lists.length, () => { listsSheet(); }, s.lists.length), act('bell', s.waiting || s.follow ? 'Following' : 'Follow', s.waiting || s.follow, () => { followSheet(s); }), act('more', 'More', false, () => { moreSheet(s); }));
    where.textContent = [s.next && 'in next watch', s.favourite && 'a favourite', s.pinned && 'pinned', s.checkout && 'in checkout', ...store.inLists(IDS.lists).filter((x) => s.lists.includes(x.id)).map((x) => x.name), type === 'movie' ? s.waiting && (s.waiting === 'better' ? 'waiting for a better version' : 'waiting for a stream') : s.follow && (s.follow === 'seasons' ? 'following new seasons' : 'following new episodes')].filter(Boolean).join(' · ');
  }
  function listsSheet() {
    let box; const fill = () => { const on = basket.sits(store.raw, id).lists, all = store.inLists(IDS.lists); box.replaceChildren(...all.map((x) => { const has = on.includes(x.id), k = basket.titlesOf(x.id), b = button('tickrow', '', async () => { b.disabled = true; try { await change(k, has ? basket.take(k, id) : basket.put(k, e())); } catch (y) { say(y.message); } fill(); }, el('span', 'tickbox' + (has ? ' on' : ''), icon('check', 16)), x.name); b.ariaPressed = String(has); return b; }), all.length ? '' : el('p', 'dim', 'No lists yet.'), making()); };
    const making = () => { const i = el('input'); i.placeholder = 'New list…'; i.ariaLabel = 'New list\'s name'; i.maxLength = 60; const f = el('form', 'row', i, el('button', '', 'Make it')); f.onsubmit = async (ev) => { ev.preventDefault(); const name = i.value.trim(); if (!name) return; const nid = Date.now().toString(36); try { await change(IDS.lists, basket.put(IDS.lists, { id: nid, type: 'list', name, year: '' })); await change(basket.titlesOf(nid), basket.put(basket.titlesOf(nid), e())); } catch (y) { say(y.message); } fill(); }; return f; };
    sheet('Lists · ' + t().name, '', () => { box = el('div', 'acts'); fill(); return box; });
  }
  function followSheet(s) {
    if (type === 'movie') return actions('Follow · ' + t().name, 'It moves to Ready when a stream turns up. Your apps do the checking.', [s.waiting ? { words: s.waiting === 'better' ? 'Stop following a better stream' : 'Stop following a stream', act: async () => { if (store.inLists(IDS.waiting).some((x) => x.id === id)) await change(IDS.waiting, basket.take(IDS.waiting, id)); if (basket.followedFilms(store.raw.get(IDS.following)).some((x) => x.id === id)) await change(IDS.following, basket.dropFilm(id)); return 'Stopped following'; } } : { words: 'Follow: a stream', main: true, act: async () => { if (l?.list.length) return 'It has streams that play already'; await change(IDS.waiting, basket.put(IDS.waiting, { ...e(), ready: 0 })); if (s.checkout) await change(IDS.basket, basket.take(IDS.basket, id)); return 'Following: it moves to Ready when a stream turns up'; } }]);
    const as = (mode, words, m2) => ({ words: words + (s.follow === mode ? ' ✓' : ''), main: !s.follow && mode === 'episodes', act: async () => { await change(IDS.following, basket.follow(t(), mode)); return m2; } });
    actions('Follow · ' + t().name, 'You\'ll hear when new ones come out.', [as('episodes', 'New episodes', 'Following new episodes and seasons'), as('seasons', 'Only new seasons', 'Following new seasons'), s.follow && { words: 'Stop following', act: async () => { await change(IDS.following, basket.unfollow(id)); return 'Stopped following'; } }]);
  }
  function moreSheet(s) {
    const open = (words, url) => ({ words, act: () => { window.open(url, '_blank', 'noopener'); } });
    actions(t().name, '', [resumeAt() && { words: 'Play from the start', main: true, act: () => { press(null, true); } }, m?.trailer && open('Trailer', 'https://www.youtube.com/watch?v=' + m.trailer), { words: 'Check streams again', act: () => { seek(true); return 'Looking for streams again…'; } },
      type === 'movie' && { words: s.watched ? 'Take off watched' : 'Mark watched', act: async () => { await change(id, basket.filmSeen(t(), !s.watched)); return s.watched ? 'Off your watched list' : 'Marked watched'; } }, s.going && { words: 'Take off Continue watching', act: async () => { await change(id, basket.offGoing(t())); return 'Off Continue watching'; } }, /^tt\d+$/.test(id) && open('IMDb page', `https://www.imdb.com/title/${id}/`)]);
  }

  // ── Episodes and the rest ──
  function list() {
    const all = episodes(t().videos); if (type !== 'series' || !all.length) { eps.replaceChildren(); return; } const seasons = [...new Set(all.map((v) => v.season))], mine = season ?? now()?.season ?? seasons[0], s = store.raw.get(id)?.state || {}, ids = allIds(t().videos), rows = all.filter((v) => v.season === mine), keep = eps.querySelector('.chips')?.scrollLeft;
    const chips = el('div', 'chips', seasons.map((n) => { const b = button('chip' + (n === mine ? ' on' : ''), 'Season ' + n, () => { season = n; list(); }); b.ariaPressed = String(n === mine); return b; }));
    const cards = rows.map((v) => { const out = aired(v, store.today()), seen = marks?.has(v.id), going = s.video_id === v.id && Number(s.timeOffset) > 10_000 && s.duration > 0 ? s : null, isNow = v.id === video(), note = !out ? (v.released ? 'airs ' + niceDate(v.released) : 'date not set') : going ? clock((going.duration - going.timeOffset) / 1000) + ' left' : seen ? 'watched' : isNow ? 'next up' : niceDate(v.released);
      const b = button('ep', '', () => { chosen = v.id; heads(); seek(); list(); scrollTo({ top: 0, behavior: 'smooth' }); }, v.picture ? picture([v.picture], 'still') : el('span', 'pic still'), el('span', 'eptext', el('strong', '', `E${v.episode}  ${v.name || 'Episode ' + v.episode}`), el('small', '', note), v.story ? el('span', 'epstory', v.story) : null)); b.disabled = !out;
      const tick = marks && out ? button('round tickmark' + (seen ? ' on' : ''), '', async () => { tick.disabled = true; try { await store.update(id, basket.seen(t(), ids, v.id, !seen)); } catch (x) { say(x.message); tick.disabled = false; } }, icon('check', 18)) : null; if (tick) { tick.ariaLabel = `${seen ? 'Take the tick off' : 'Mark watched'}: episode ${v.episode}`; tick.ariaPressed = String(!!seen); }
      const r = el('div', 'eprow' + (isNow ? ' now' : ''), b, tick, going ? el('span', 'part') : null); if (going) r.lastChild.style.setProperty('--part', going.timeOffset / going.duration); return r; });
    eps.replaceChildren(el('h2', '', 'Episodes'), seasons.length > 1 ? chips : '', el('div', 'eplist', cards)); if (keep != null) chips.scrollLeft = keep; else { const on = chips.querySelector('.on'); if (on) chips.scrollLeft = on.offsetLeft - chips.clientWidth / 2 + on.offsetWidth / 2; }
  }
  function rest() {
    const row = (k, v) => v ? el('div', '', el('dt', '', k), el('dd', '', v)) : null; if (!m) return;
    more.replaceChildren(el('h2', '', 'Details'), el('dl', '', [row('Released', niceDate(m.released)), row('Runtime', hours(m.runtime)), row('Genres', m.genres.join(', ')), row('Director', m.director.slice(0, 3).join(', ')), row('Cast', m.cast.slice(0, 6).join(', ')), row('Age rating', m.age), row('Details from', m.from)].filter(Boolean)));
  }
  async function similar() {
    const key = store.setting('tmdbKey'), tt = /^tt\d+/.exec(id)?.[0]; if (!key || !tt) return; const tv = type === 'series', bearer = String(key).startsWith('eyJ'), ask = async (path) => { const r = await fetch(`https://api.themoviedb.org/3${path}${bearer ? '' : (path.includes('?') ? '&' : '?') + 'api_key=' + encodeURIComponent(key)}`, { credentials: 'omit', headers: bearer ? { authorization: 'Bearer ' + key } : {}, signal: AbortSignal.timeout(12_000) }); if (!r.ok) throw new Error('TMDB answered ' + r.status); return r.json(); };
    try {
      if (!alike.has(id)) { const kind = tv ? 'tv' : 'movie', f = (await ask(`/find/${tt}?external_source=imdb_id`))[tv ? 'tv_results' : 'movie_results']?.[0]; const got = f ? (await ask(`/${kind}/${f.id}/recommendations`)).results.filter((x) => !x.adult).slice(0, 15) : []; alike.set(id, (await Promise.all(got.map(async (x) => ({ id: (await ask(`/${kind}/${x.id}/external_ids`).catch(() => ({}))).imdb_id, name: x.title || x.name, year: (x.release_date || x.first_air_date || '').slice(0, 4), picture: x.poster_path ? 'https://image.tmdb.org/t/p/w342' + x.poster_path : '' })))).filter((x) => x.id && x.id !== id)); }
      if (!over && alike.get(id).length) like.replaceChildren(shelf('like', 'More like this', null, alike.get(id).map((x) => poster({ title: x.id, type, name: x.name, year: x.year, badge: '' }, { poster: x.picture }))));
    } catch (x) { log.add('more like this: ' + x.message); }
  }

  async function refresh() {
    const r = store.raw.get(id) || null; target = await place(r, type, id, t().videos, store.today()); if (type === 'series') marks = await readMarks(r?.state?.watched, allIds(t().videos)); if (over) return; heads(); acts(); seek(); list();
  }
  heads(); playLine(); acts(); if (m || type === 'movie') refresh();
  details(type, id).then((got) => { known.set(id, got); if (over) return; m = got; rest(); return refresh(); }).catch((x) => { if (over) return; story.textContent = x.message; }).finally(() => { if (!over) similar(); }); player();
  return { changed: () => { if (!busy) refresh(); }, leave() { over = true; l?.told.delete(playLine2); } };
}
