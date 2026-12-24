// Signing in, finding a title and choosing a copy: shared by the Watch page and the player test, until the real screens are here.

import * as stremio from '../account/stremio.js';
import { label, place } from '../account/record.js';
import { clock } from '../player/words.js';
import { inOrder, said, shut } from './copies.js';

const el = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };

const LAYOUT = `
  <section id="account"></section>
  <section id="find" hidden>
    <form id="searchForm"><label for="words">Film or show</label><div class="row"><input id="words" type="search" autocomplete="off" enterkeyhint="search"><button>Search</button></div></form>
    <div id="results"></div>
  </section>
  <section id="copies" hidden>
    <h2 id="titleName"></h2>
    <p class="dim" id="where" role="status"></p>
    <button id="carry" class="main" hidden></button>
    <form id="episode" class="row" hidden><label>Season <input id="season" type="number" min="0" value="1"></label><label>Episode <input id="number" type="number" min="1" value="1"></label><button>Find copies</button></form>
    <h3 id="copiesName"></h3>
    <p class="dim" id="copiesSay" role="status"></p>
    <button id="reach" class="main" hidden>Check which copies a page can read</button>
    <div id="copyList"></div>
  </section>`;

/**
 * Fills [box]. [picked]: (url, { type, id, name, copy, title }) when a copy is pressed; title: { type, id, name, videos, record }. [advice]: said beside how many copies there are.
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
    const go = el('button', { className: 'main', textContent: 'Sign in' }), stay = el('input', { type: 'checkbox', checked: true });
    const form = el('form', { onsubmit: async (e) => { e.preventDefault(); go.disabled = true; try { await stremio.signIn(email.value.trim(), pass.value, stay.checked); account(); $('words').focus(); } catch (x) { account(x.message, true); } } },
      el('label', { textContent: 'Stremio email' }, email), el('label', { textContent: 'Password' }, pass), el('label', { className: 'tick' }, stay, 'Keep me signed in on this device'), el('div', { className: 'row' }, go));
    const link = el('button', { type: 'button', textContent: 'Approve on Stremio\'s site instead', onclick: async () => {
      link.disabled = true;
      try {
        const { link: at, done } = await stremio.signInByLink(stay.checked);
        link.replaceWith(el('a', { href: at, target: '_blank', rel: 'noopener noreferrer', textContent: 'Open Stremio and approve, then come back here' }));
        await done; account();
      } catch (x) { account(x.message, true); }
    } });
    box.append(el('h2', { textContent: 'Sign in to Stremio' }), form, link, status, el('p', { className: 'dim', textContent: 'Goes straight to Stremio. Your password isn\'t kept. Without the tick, you\'re signed out when you close the tab.' }));
  }


  let title = null, looking = 0;
  const today = () => new Date().toISOString().slice(0, 10);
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
    title = { type, id: m.imdb_id || m.id, name: m.name, videos: [], record: null }; $('results').replaceChildren(); $('copies').hidden = false; $('titleName').textContent = m.name;
    $('episode').hidden = type !== 'series'; $('copyList').replaceChildren(); $('copiesSay').textContent = $('copiesName').textContent = '';
    $('where').textContent = ''; $('carry').hidden = true; if (type === 'movie') copies(title.id); whereabouts(title);
    $('titleName').scrollIntoView({ block: 'start' });
  }
  /** Where you are with it on your account, and for a show the episode to carry on with. */
  async function whereabouts(t, again) {
    const say = $('where'); if (!again) say.textContent = 'Looking up where you are…';
    const [m, r] = await Promise.allSettled([t.type === 'series' && !t.videos.length ? stremio.meta(t.type, t.id) : null, again ? t.record : stremio.record(t.id)]); if (title !== t) return;
    if (m.value) { t.videos = m.value.videos; t.name ||= m.value.name; } if (r.status === 'fulfilled') t.record = r.value;
    if (r.status === 'rejected') { say.textContent = 'Couldn\'t look up where you are. ' + r.reason.message; return; }
    const p = await place(t.record, t.type, t.id, t.videos, today()); if (title !== t) return;
    if (t.type === 'movie') { say.textContent = p.at ? `You were ${clock(p.at / 1000)} in. It carries on from there.` : p.why === 'watched' ? 'You\'ve watched this.' : ''; return; }
    if (!p) { say.textContent = m.status === 'rejected' ? 'Couldn\'t get its episodes. Type the season and episode.' : ''; return; }
    const v = t.videos.find((x) => x.id === p.video), b = $('carry'); $('season').value = v.season; $('number').value = v.episode;
    say.textContent = p.why === 'watched' ? 'You\'ve watched every episode that\'s out.' : ''; b.hidden = false;
    b.textContent = `${{ start: 'Start with', resume: 'Carry on', next: 'Next up:', watched: 'Watch again from' }[p.why]} ${label(v)}${p.at ? ' from ' + clock(p.at / 1000) : ''}`; b.onclick = () => copies(v.id);
  }
  $('episode').onsubmit = (e) => { e.preventDefault(); copies(`${title.id}:${$('season').value}:${$('number').value}`); };

  /** Forty to choose from, a dozen of them kept for HEVC, which would otherwise all sit below the H.264 ones. */
  function shortlist(found) { const hevc = found.filter((c) => c.head.includes('HEVC') && !shut(c)).slice(0, 12); return [...found.filter((c) => !hevc.includes(c)).slice(0, 40 - hevc.length), ...hevc].sort((a, b) => found.indexOf(a) - found.indexOf(b)); }

  async function copies(id) {
    const mine = ++looking, found = [], trouble = [], box = $('copyList'), say = $('copiesSay');
    const t = title, ep = t.type === 'series' ? id.split(':').slice(-2) : null, name = ep ? `${t.name} · ${label({ season: ep[0], episode: ep[1] })}` : t.name; $('copiesName').textContent = ep ? label({ season: ep[0], episode: ep[1] }) : '';
    box.replaceChildren(); $('reach').hidden = true; say.textContent = 'Asking your add-ons…';
    try {
      const asked = await stremio.streams(title.type, id, (name, list, error) => {
        if (mine !== looking) return;
        if (error) trouble.push(`${name} ${error}`); found.push(...list.map((s) => ({ s, from: name, ...said(s) })));
        found.splice(0, found.length, ...inOrder(found)); say.textContent = `${found.length} copies so far…`;
        box.replaceChildren(...shortlist(found).map((c) => el('button', { className: 'pick', onclick: () => picked(c.s.url, { type: t.type, id, name, copy: c, title: t }) }, c.head, el('small', { textContent: `${c.from}${shut(c) ? ' · a page can\'t read these' : ''}\n${c.file}` }))));
      });
      if (mine !== looking) return;
      $('reach').hidden = !found.length || !check; $('reach').onclick = () => check(found);
      say.textContent = !asked ? 'None of your add-ons give streams for this.' : (found.length ? `${found.length === 1 ? '1 copy' : `${found.length} copies`}. ${advice}` : 'No copies that a web page can play.') + (trouble.length ? ' ' + trouble.join('. ') + '.' : '');
    } catch (x) { if (mine === looking) say.textContent = x.message; }
  }

  account();
  return {
    title: () => title,
    /** After watching: where you are now, and nothing left over from the last episode. */
    refresh() { if (title) { if (title.type === 'series') { looking++; $('copyList').replaceChildren(); $('copiesSay').textContent = $('copiesName').textContent = ''; } $('where').textContent = ''; whereabouts(title, true); } },
    hide() { $('find').hidden = $('copies').hidden = true; },
    back() { $('find').hidden = !stremio.signedIn(); $('copies').hidden = !title; },
  };
}
