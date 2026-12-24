// Signing in, finding a title and choosing a copy: shared by the Watch page and the player test, until the real screens are here.

import * as stremio from '../account/stremio.js';
import { said } from './copies.js';

const el = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };

const LAYOUT = `
  <section id="account"></section>
  <section id="find" hidden>
    <form id="searchForm"><label for="words">Film or show</label><div class="row"><input id="words" type="search" autocomplete="off" enterkeyhint="search"><button>Search</button></div></form>
    <div id="results"></div>
  </section>
  <section id="copies" hidden>
    <h2 id="titleName"></h2>
    <form id="episode" class="row" hidden><label>Season <input id="season" type="number" min="0" value="1"></label><label>Episode <input id="number" type="number" min="1" value="1"></label><button>Find copies</button></form>
    <p class="dim" id="copiesSay" role="status"></p>
    <button id="reach" class="main" hidden>Check which copies a page can read</button>
    <div id="copyList"></div>
  </section>`;

/**
 * Fills [box]. [picked]: (url, { type, id, name, copy }) when a copy is pressed. [advice]: said beside how many copies there are.
 * [check]: (copies) for the test's button; without it there's none. Returns { hide(), back(), title() }.
 */
export function finder(box, { picked, advice = '', check = null }) {
  box.innerHTML = LAYOUT;
  const $ = (id) => box.querySelector('#' + id);
  function account(say = '', bad = false) {
    const box = $('account'); box.replaceChildren();
    const status = el('p', { className: bad ? 'bad' : 'dim', textContent: say, role: 'status' });
    $('find').hidden = !stremio.signedIn();
    if (stremio.signedIn()) { box.append(el('div', { className: 'row' }, el('span', { className: 'dim', textContent: 'Signed in to Stremio' }), el('button', { textContent: 'Sign out', onclick: () => { stremio.signOut(); location.reload(); } }))); return; }
    const email = el('input', { type: 'email', autocomplete: 'username', required: true }), pass = el('input', { type: 'password', autocomplete: 'current-password', required: true });
    const go = el('button', { className: 'main', textContent: 'Sign in' });
    const form = el('form', { onsubmit: async (e) => { e.preventDefault(); go.disabled = true; try { await stremio.signIn(email.value.trim(), pass.value); account(); $('words').focus(); } catch (x) { account(x.message, true); } } },
      el('label', { textContent: 'Stremio email' }, email), el('label', { textContent: 'Password' }, pass), el('div', { className: 'row' }, go));
    const link = el('button', { type: 'button', textContent: 'Approve on Stremio\'s site instead', onclick: async () => {
      link.disabled = true;
      try {
        const { link: at, done } = await stremio.signInByLink();
        link.replaceWith(el('a', { href: at, target: '_blank', rel: 'noopener noreferrer', textContent: 'Open Stremio and approve, then come back here' }));
        await done; account();
      } catch (x) { account(x.message, true); }
    } });
    box.append(el('h2', { textContent: 'Sign in to Stremio' }), form, link, status, el('p', { className: 'dim', textContent: 'Goes straight to Stremio. Your password isn\'t kept, and you\'re signed out when you close the tab.' }));
  }


  let title = null, looking = 0;
  $('searchForm').onsubmit = async (e) => {
    e.preventDefault(); const words = $('words').value.trim(), box = $('results'); if (!words) return;
    $('words').blur(); box.replaceChildren(el('p', { className: 'dim', textContent: 'Searching…' }));
    try {
      const { films, shows } = await stremio.search(words); box.replaceChildren();
      if (!films.length && !shows.length) box.append(el('p', { className: 'dim', textContent: 'Nothing found with that name.' }));
      for (const [head, list, type] of [['Films', films, 'movie'], ['Shows', shows, 'series']]) if (list.length) {
        box.append(el('h2', { textContent: head }), ...list.map((m) => el('button', { className: 'pick', onclick: () => chose(type, m) }, m.name, el('small', { textContent: m.releaseInfo || m.year || '' }))));
      }
    } catch (x) { box.replaceChildren(el('p', { className: 'bad', textContent: x.message })); }
  };
  function chose(type, m) {
    title = { type, id: m.imdb_id || m.id, name: m.name }; $('results').replaceChildren(); $('copies').hidden = false; $('titleName').textContent = m.name;
    $('episode').hidden = type !== 'series'; $('copyList').replaceChildren(); $('copiesSay').textContent = type === 'series' ? 'Choose an episode.' : '';
    if (type === 'movie') copies(title.id);
    $('titleName').scrollIntoView({ block: 'start' });
  }
  $('episode').onsubmit = (e) => { e.preventDefault(); copies(`${title.id}:${$('season').value}:${$('number').value}`); };

  /** Forty to choose from, a dozen of them kept for HEVC, which would otherwise all sit below the H.264 ones. */
  function shortlist(found) { const hevc = found.filter((c) => c.head.includes('HEVC') && !shut(c)).slice(0, 12); return [...found.filter((c) => !hevc.includes(c)).slice(0, 40 - hevc.length), ...hevc].sort((a, b) => found.indexOf(a) - found.indexOf(b)); }

  /** Torrentio's links turn web pages away (seen 23 Dec 2026), though the same files from AIOStreams don't. */
  const shut = (c) => Number(/(^|\.)torrentio\.strem\.fun$/.test(new URL(c.s.url).hostname));

  async function copies(id) {
    const mine = ++looking, found = [], trouble = [], box = $('copyList'), say = $('copiesSay');
    box.replaceChildren(); $('reach').hidden = true; say.textContent = 'Asking your add-ons…';
    try {
      const asked = await stremio.streams(title.type, id, (name, list, error) => {
        if (mine !== looking) return;
        if (error) trouble.push(`${name} ${error}`); found.push(...list.map((s) => ({ s, from: name, ...said(s) })));
        found.sort((a, b) => shut(a) - shut(b) || b.rank - a.rank); say.textContent = `${found.length} copies so far…`;
        box.replaceChildren(...shortlist(found).map((c) => el('button', { className: 'pick', onclick: () => picked(c.s.url, { type: title.type, id, name: title.type === 'series' ? `${title.name} · ${id.split(':').slice(1).join('×')}` : title.name, copy: c }) }, c.head, el('small', { textContent: `${c.from}${shut(c) ? ' · a page can\'t read these' : ''}\n${c.file}` }))));
      });
      if (mine !== looking) return;
      $('reach').hidden = !found.length || !check; $('reach').onclick = () => check(found);
      say.textContent = !asked ? 'None of your add-ons give streams for this.' : (found.length ? `${found.length === 1 ? '1 copy' : `${found.length} copies`}. ${advice}` : 'No copies that a web page can play.') + (trouble.length ? ' ' + trouble.join('. ') + '.' : '');
    } catch (x) { if (mine === looking) say.textContent = x.message; }
  }

  account();
  return {
    title: () => title,
    hide() { $('find').hidden = $('copies').hidden = true; },
    back() { $('find').hidden = !stremio.signedIn(); $('copies').hidden = !title; },
  };
}
