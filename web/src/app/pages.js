// Search, You, and signing in.

import * as stremio from '../account/stremio.js';
import { log } from '../player/log.js';
import * as store from './store.js';
import { button, el, poster, say, shelf } from './ui.js';

let words = '', found = null, asking = 0, wait = 0;
export function searchPage(page) {
  const box = el('div', ''), input = el('input'); Object.assign(input, { type: 'search', placeholder: 'Film or show', ariaLabel: 'Film or show', autocomplete: 'off', enterKeyHint: 'search', value: words });
  const show = () => { if (!found) return box.replaceChildren(); const row = (k, name, list, type) => list.length ? shelf(k, name, null, list.map((m) => poster({ title: m.imdb_id || m.id, type, name: m.name, year: m.releaseInfo || m.year || '', badge: '' }, { poster: m.poster, caption: `${m.name}${m.releaseInfo ? ' · ' + m.releaseInfo : ''}` }))) : null, rows = [row('films', 'Films', found.films, 'movie'), row('shows', 'Shows', found.shows, 'series')].filter(Boolean); box.replaceChildren(...(rows.length ? rows : [el('p', 'dim', 'Nothing found with that name.')])); };
  const ask = async () => { clearTimeout(wait); words = input.value.trim(); if (words.length < 2) { found = null; return show(); } const mine = ++asking; try { const f = await stremio.search(words); if (mine === asking) { found = f; show(); } } catch (e) { if (mine === asking) box.replaceChildren(el('p', 'amber', e.message)); } };
  input.oninput = () => { clearTimeout(wait); wait = setTimeout(ask, 350); }; const form = el('form', 'searchform', input); form.onsubmit = (e) => { e.preventDefault(); input.blur(); ask(); };
  page.replaceChildren(el('header', 'top', el('h1', '', 'Search')), form, box); show(); if (!words) input.focus({ preventScroll: true });
}

export function youPage(page) {
  const link = el('input'); Object.assign(link, { type: 'url', placeholder: 'https://…', ariaLabel: 'Link to a video file', autocomplete: 'off' }); const form = el('form', 'row', link, el('button', '', 'Play')); form.onsubmit = async (e) => { e.preventDefault(); const u = link.value.trim(); if (/^https?:/.test(u)) { const { play } = await import('../player/screen.js'); play({ url: u, title: 'Your link' }); } };
  const test = el('a', '', 'Player test'); test.href = 'player-test/';
  page.replaceChildren(el('header', 'top', el('h1', '', 'You')), el('div', 'card', el('strong', '', 'Signed in to Stremio'), el('p', 'dim', stremio.stays() ? 'On this device until you sign out.' : 'Until you close this tab.'), button('', 'Sign out', () => { stremio.signOut(); store.clear(); location.hash = ''; location.reload(); })), el('div', 'card', el('strong', '', 'Play a link'), form),
    el('div', 'card', el('strong', '', 'If something\'s wrong'), el('p', 'dim', 'The log says what the app and player did. It never holds a link or your sign-in.'), el('div', 'row', button('', 'Copy the debug log', () => navigator.clipboard?.writeText(navigator.userAgent + '\n' + log.text()).then(() => say('Debug log copied'), () => say('Couldn\'t copy it'))), test)));
}

export function signInPage(page, done) {
  const say2 = el('p', 'amber'), email = el('input'), pass = el('input'), stay = el('input'), go = el('button', 'main', 'Sign in'); say2.setAttribute('role', 'status'); Object.assign(email, { type: 'email', autocomplete: 'username', required: true }); Object.assign(pass, { type: 'password', autocomplete: 'current-password', required: true }); Object.assign(stay, { type: 'checkbox', checked: true });
  const form = el('form', '', el('label', '', 'Stremio email', email), el('label', '', 'Password', pass), el('label', 'tick', stay, 'Keep me signed in on this device'), go); form.onsubmit = async (e) => { e.preventDefault(); go.disabled = true; say2.textContent = ''; try { await stremio.signIn(email.value.trim(), pass.value, stay.checked); done(); } catch (x) { say2.textContent = x.message; go.disabled = false; } };
  const link = button('', 'Approve on Stremio\'s site instead', async () => { link.disabled = true; say2.textContent = ''; try { const { link: at, done: ok } = await stremio.signInByLink(stay.checked), a = el('a', '', 'Open Stremio and approve, then come back here'); a.href = at; a.target = '_blank'; a.rel = 'noopener noreferrer'; link.replaceWith(a); await ok; done(); } catch (x) { say2.textContent = x.message; link.disabled = false; } });
  page.replaceChildren(el('div', 'signin', el('h1', '', 'Stremonino'), el('p', 'dim', 'Sign in with your Stremio account. It goes straight to Stremio, and your password isn\'t kept.'), form, link, say2));
}
