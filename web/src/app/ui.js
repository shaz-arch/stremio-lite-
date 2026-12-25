// The pieces every page is made of.

export const el = (tag, cls = '', ...kids) => { const e = document.createElement(tag); if (cls) e.className = cls; e.append(...kids.flat().filter((k) => k != null && k !== false)); return e; };
export const button = (cls, words, act, ...before) => { const b = el('button', cls, ...before, words); b.type = 'button'; b.onclick = act; return b; };

const P = {
  browse: 'M4 4.5h6.500v7H4zM13.500 4.500H20v7h-6.500zM4 14.500h6.500v5H4zM13.500 14.500H20v5h-6.500z', index: 'M4 6.500a1 1 0 0 1 1-1h4.500l2 2.500H19a1 1 0 0 1 1 1V18a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z', rows: 'M4 6.500h.010M8 6.500h12M4 12h.010M8 12h12M4 17.500h.010M8 17.500h12',
  basket: 'M4 10h16l-1.6 9.2a1 1 0 0 1-1 .8H6.6a1 1 0 0 1-1-.8zM8 10l3-6M16 10l-3-6M12 13.5v3', search: 'M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13zM15.5 15.5 20.5 20.5', you: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 12.5a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM6.3 18.4c1-2 3-3.1 5.700-3.100s4.700 1.100 5.700 3.100',
  back: 'M20 12H5M11 5l-7 7 7 7', play: 'M8 5.500v13l10.500-6.500z', history: 'M4.500 12a7.500 7.500 0 1 0 2.400-5.500M4.500 4.500v3.500H8M12 8v4.500l3 2', next: 'M4 7h12M4 12h9M4 17h7M16 12.500v6l4.500-3z', ready: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM8.300 12.300l2.600 2.600 5-5.200', clock: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7.500V12l3 2',
  tv: 'M3.500 7.500h17v11h-17zM8.500 3.500 12 7.500l3.500-4', film: 'M4 5.500h16v13H4zM8 5.500v13M16 5.500v13M4 12h16', best: 'M4 5.500h16v13H4zM7.500 9.500v5M7.500 12h3.500M11 9.500v5M14 9.500v5h1a2 2 0 0 0 2-2v-1a2 2 0 0 0-2-2z', list: 'M6.500 4h11v16L12 16l-5.500 4z', pin: 'M9 4h6l-.700 6 2.700 3H7l2.700-3zM12 13v7', heart: 'M12 20C6 15.500 3.500 12.500 3.500 9.200A4.200 4.200 0 0 1 7.700 5c1.800 0 3.300 1 4.300 2.500C13 6 14.500 5 16.300 5a4.200 4.200 0 0 1 4.200 4.200c0 3.300-2.500 6.300-8.500 10.800z', eye: 'M2.500 12S6 5.500 12 5.500 21.500 12 21.500 12 18 18.500 12 18.500 2.500 12 2.500 12zM12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z',
  checkout: 'M2.500 4h3l2.500 10.500h9.500L20 8M9 19.500h.010M16.500 19.500h.010M9.500 8.500h5M12.500 6l2.500 2.500-2.500 2.500', bell: 'M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 1.500h-15zM10 20.500h4', more: 'M5.500 12h.010M12 12h.010M18.500 12h.010', check: 'M5 12.500l4.500 4.500L19 7.500', refresh: 'M19.500 12a7.500 7.500 0 1 1-2.400-5.500M19.500 4.500v4H15.500', left: 'M14.500 5.500 8 12l6.500 6.500', right: 'M9.500 5.500 16 12l-6.500 6.500', close: 'M6 6l12 12M18 6 6 18',
};
export function icon(name, size = 24) {
  const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg'), p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  for (const [k, v] of Object.entries({ viewBox: '0 0 24 24', width: size, height: size, fill: 'none', stroke: 'currentColor', 'stroke-width': name === 'more' ? 3 : 1.7, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true' })) s.setAttribute(k, v);
  p.setAttribute('d', P[name]); s.append(p); return s;
}

export const go = (to) => { location.hash = '#/' + to; };
export const titleAt = (type, id) => `title/${type}/${encodeURIComponent(id)}`;
const HUB = 'https://images.metahub.space/', tt = (id) => /^tt\d+/.exec(id)?.[0];
export const posterOf = (id, given = '') => (given || (tt(id) ? `${HUB}poster/medium/${tt(id)}/img` : '')).replace(/\/t\/p\/(original|w500|w780|w1280)\//, '/t/p/w342/').replace('/poster/large/', '/poster/medium/');
export const wideOf = (id, given = '') => (given || (tt(id) ? `${HUB}background/medium/${tt(id)}/img` : '')).replace(/\/t\/p\/(original|w1920)\//, '/t/p/w1280/').replace('/background/large/', '/background/medium/');

/** A picture that fades in, trying each address in turn; its name stands in if there's none. */
export function picture(urls, cls, name = '') {
  const box = el('span', 'pic ' + cls), list = urls.filter(Boolean), img = el('img'); img.alt = ''; img.loading = 'lazy'; img.decoding = 'async'; img.referrerPolicy = 'no-referrer';
  const next = () => { const u = list.shift(); if (u) img.src = u; else { img.remove(); if (name) box.append(el('span', 'noname', name)); } }; img.onerror = next; img.onload = () => img.classList.add('in'); box.append(img); next(); if (img.complete && img.naturalWidth) img.classList.add('in'); return box;
}

/** A title's poster: its corner word, film or show, how far you are. [menu]: what a long press (or right click) offers. */
export function poster(x, { menu, poster: given, caption } = {}) {
  const a = el('a', 'poster', picture([given && posterOf('', given), posterOf(x.title)], 'tall', x.name), x.badge ? el('span', 'tag', x.badge) : null, el('span', 'kind', x.type === 'movie' ? 'FILM' : x.type === 'series' ? 'SHOW' : 'COLLECTION'), x.rating ? el('span', 'rate', '★ ' + x.rating) : null, x.part ? el('span', 'part') : null, caption ? el('span', 'cap', caption) : null);
  if (x.part) a.querySelector('.part').style.setProperty('--part', x.part); a.href = '#/' + titleAt(x.type, x.title); a.ariaLabel = [x.name, x.year, x.badge, x.rating && 'rated ' + x.rating].filter(Boolean).join(', '); a.title = x.name; a.draggable = false;
  if (menu) a.oncontextmenu = (e) => { e.preventDefault(); menu(x); }; return a;
}

/** A row of posters: its name and count, and all of it one press away. On a PC, arrows at its ends. */
export function shelf(key, name, ic, posters, { all, count, note } = {}) {
  const head = all ? el('a', 'shelfhead') : el('div', 'shelfhead'); if (all) head.href = '#/' + all;
  head.append(...[ic && icon(ic, 22), el('h3', '', name), count ? el('span', 'count', String(count)) : null, note ? el('span', 'count', note) : null, all ? el('span', 'all', 'See all ›') : null].filter(Boolean));
  const row = el('div', 'row-of', ...posters), by = (d) => () => row.scrollBy({ left: d * row.clientWidth * 0.85, behavior: 'smooth' }), arrow = (d, i, w) => { const b = button('arrow ' + i, '', by(d), icon(i, 28)); b.ariaLabel = w; b.tabIndex = -1; return b; }, box = el('div', 'rowbox', row, arrow(-1, 'left', 'Back along the row'), arrow(1, 'right', 'Further along the row'));
  row.dataset.keep = key; const ends = () => { box.classList.toggle('atstart', row.scrollLeft < 4); box.classList.toggle('atend', row.scrollLeft > row.scrollWidth - row.clientWidth - 4); }; row.onscroll = ends; requestAnimationFrame(ends); box.onpointerenter = ends; return el('section', 'shelf', head, box);
}
export const label = (t) => el('h2', 'label', t);

let gone = 0;
/** One short message at the foot of the screen. */
export function say(m) { let s = document.querySelector('.say'); if (!s) { s = el('div', 'say'); s.setAttribute('role', 'status'); document.body.append(s); } s.textContent = m; s.classList.add('in'); clearTimeout(gone); gone = setTimeout(() => s.classList.remove('in'), 3200); }

/** A sheet up from the foot of a phone, at the side on a PC. [fill](close) gives what's in it. */
export function sheet(name, line, fill) {
  const d = el('dialog', 'sheet'), close = () => d.close(); d.ariaLabel = name; d.onclose = () => d.remove(); d.onclick = (e) => { if (e.target === d) close(); };
  const x = button('round', '', close, icon('close')); x.ariaLabel = 'Close'; d.append(el('div', 'in', el('div', 'sheethead', el('h2', '', name), x), line ? el('p', 'dim', line) : null, fill(close))); document.body.append(d); d.showModal(); return d;
}
/** Choices: [{ words, act, main }]. An act that fails says why. */
export const actions = (name, line, list) => sheet(name, line, (close) => el('div', 'acts', list.filter(Boolean).map((a) => button(a.main ? 'main' : '', a.words, async () => { close(); try { const m = await a.act(); if (m) say(m); } catch (e) { say(e.message); } }))));
