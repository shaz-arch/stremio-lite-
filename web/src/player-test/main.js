import { Film, FilmError } from '../player/film.js';
import { abilities, channels, pictureName, soundName } from '../player/takes.js';
import * as stremio from '../account/stremio.js';
import { said } from './copies.js';
import { reach, reachSays, sample } from './reach.js';

const $ = (id) => document.getElementById(id), video = $('video');
const el = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const clock = (s) => { s = Math.max(0, Math.floor(s || 0)); const p = (n) => String(n).padStart(2, '0'); return `${Math.floor(s / 3600)}:${p(Math.floor(s / 60) % 60)}:${p(s % 60)}`; };
const LONG = 30 * 60, NOTE = 'stremonino-web-player-test';

// ── Signing in ──────────────────────────────────────────────────────────────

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

// ── Finding a copy ──────────────────────────────────────────────────────────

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
      box.replaceChildren(...shortlist(found).map((c) => el('button', { className: 'pick', onclick: () => test(c.s.url) }, c.head, el('small', { textContent: `${c.from}${shut(c) ? ' · a page can\'t read these' : ''}\n${c.file}` }))));
    });
    if (mine !== looking) return;
    $('reach').hidden = !found.length; $('reach').onclick = () => readable(sample(found));
    say.textContent = !asked ? 'None of your add-ons give streams for this.' : (found.length ? `${found.length} copies. Try one with H.264 and Dolby sound first, then one with HEVC.` : 'No copies that a web page can play.') + (trouble.length ? ' ' + trouble.join('. ') + '.' : '');
  } catch (x) { if (mine === looking) say.textContent = x.message; }
}
$('linkForm').onsubmit = (e) => { e.preventDefault(); if (/^https?:/.test($('link').value.trim())) test($('link').value.trim()); };

// ── The test ────────────────────────────────────────────────────────────────

let film = null, running = 0, address = '', rows = new Map(), dragging = false;
function row(name, text, bad = false) {
  let r = rows.get(name);
  if (!r) { r = el('dd'); rows.set(name, r); $('report').append(el('div', {}, el('dt', { textContent: name }), r)); }
  r.textContent = text; r.className = bad ? 'bad' : '';
}
const verdict = (t, bad = false) => { $('verdict').textContent = t; $('verdict').className = bad ? 'bad' : ''; };
const frames = () => video.getVideoPlaybackQuality?.().totalVideoFrames ?? video.webkitDecodedFrameCount ?? 0;
const dropped = () => video.getVideoPlaybackQuality?.().droppedVideoFrames ?? 0;
/** Whether sound is really being decoded; null where the browser doesn't say. */
const heard = () => 'webkitAudioDecodedByteCount' in video ? video.webkitAudioDecodedByteCount : null;

function start() { film?.close(); film = null; video.removeAttribute('src'); video.load(); rows = new Map(); $('report').replaceChildren(); $('soundPick').hidden = true; $('controls').hidden = true; $('big').hidden = true; $('stage').hidden = false; $('screen').hidden = false; $('copies').hidden = true; $('find').hidden = true; $('stage').scrollIntoView({ block: 'start' }); return ++running; }

async function playing(mine) {
  try { await video.play(); } catch (e) {
    if (e.name !== 'NotAllowedError') throw e;
    $('big').hidden = false; await new Promise((r) => { $('big').onclick = () => { $('big').hidden = true; video.play().then(r, r); }; });
  }
  return mine === running;
}
/** Waits for the film to really move past [from]; how long that took, or null if it didn't in [ms]. */
async function moves(from, mine, ms = 45_000) {
  const t0 = performance.now();
  while (mine === running && performance.now() - t0 < ms) { if (video.currentTime > from + 0.3 && !video.seeking) return (performance.now() - t0) / 1000 - 0.3; if (stopped) throw stopped; await sleep(50); }
  return null;
}
let stopped = null;

async function test(url) {
  const mine = start(); address = url; stopped = null; verdict('Reading the film…');
  try {
    const f = film = new Film(video, (_, e) => { stopped = e; if (mine === running) failed(e); });
    await f.open(url); if (mine !== running) return f.close();
    row('Reading it', `Works. Opened in ${f.openedIn.toFixed(1)} s`);
    row('File', `${f.kind}, ${clock(f.length)}`);
    row('Picture', `${pictureName(f.picture.codec)} ${f.picture.width}×${f.picture.height}: ${f.picture.plays ? 'this browser plays it' : 'this browser can\'t play it'}`, !f.picture.plays);
    row('Sound', !f.sounds.length ? 'None in the file' : f.sounds.map((s) => `${s === f.sound ? '▸ ' : ''}${[s.lang !== 'und' && s.lang, soundName(s.codec), channels(s.channels)].filter(Boolean).join(' ')}: ${!s.plan ? 'can\'t play here' : s.plan.how === 'as it is' ? 'played as it is' : 'converted in the page'}`).join('\n'), f.sounds.length && !f.sound);
    rows.get('Sound').style.whiteSpace = 'pre-line';
    if (f.sounds.filter((s) => s.plan).length > 1) { $('soundPick').hidden = false; $('sounds').replaceChildren(...f.sounds.map((s, i) => el('option', { value: i, selected: s === f.sound, disabled: !s.plan, textContent: [s.lang !== 'und' && s.lang, s.name, soundName(s.codec), channels(s.channels)].filter(Boolean).join(' · ') }))); }

    verdict('Starting…'); let t = performance.now();
    await f.load(0); if (!await playing(mine)) return;
    $('controls').hidden = false;
    const first = await moves(0, mine); if (mine !== running) return;
    if (first == null) throw stopped || new FilmError('file', 'It never started playing.');
    row('Start', `${((performance.now() - t) / 1000).toFixed(1)} s to the first picture`);
    const [n, h] = [frames(), heard()]; await sleep(4000); if (mine !== running) return;
    const pic = frames() > n, snd = h == null ? null : heard() > h;
    row('Seen and heard', `${pic ? 'Picture is moving' : 'No picture'}. ${!f.sound ? 'No sound that plays here' : snd == null ? 'This browser won\'t say if sound is playing: do you hear it?' : snd ? 'Sound is playing' : 'No sound'}`, !pic || snd === false || !f.sound);

    verdict('Jumping about…'); const jumps = [];
    for (const part of [0.25, 0.75, 0.5]) { const to = f.length * part; video.currentTime = to; const took = await moves(to, mine); if (mine !== running) return; if (took == null) throw stopped || new FilmError('file', `It didn't carry on after a jump to ${clock(to)}.`); jumps.push(took); row('Jumps', jumps.map((j) => j.toFixed(1) + ' s').join(', ')); }
    verdict(pic && snd !== false && f.sound ? 'It plays. Leave it on for 30 minutes to be sure.' : 'It plays, with something missing.', !pic || snd === false || !f.sound);
    long(mine, f, { began: Date.now(), bytes: f.link.bytes });
  } catch (e) { if (mine === running) failed(e); }
}
/** Asks after a few copies without playing them: which of the sites holding them let a web page read. */
async function readable(some) {
  const mine = start(); address = ''; verdict(`Checking ${some.length} copies…`); $('screen').hidden = true; let good = 0;
  for (const [i, c] of some.entries()) { const r = await reach(c.s.url); if (mine !== running) return; if (r.part.ok || r.whole?.ok) good++; row(`${i + 1}. ${c.from}`, `${c.head}\n${reachSays(r)}`, !(r.part.ok || r.whole?.ok)); rows.get(`${i + 1}. ${c.from}`).style.whiteSpace = 'pre-line'; }
  verdict(good ? `A web page can read ${good} of these ${some.length}.` : 'A web page can\'t read any of these.', !good);
}
async function whereStopped(mine) { row('Where it stopped', 'Checking…'); const r = await reach(address); if (mine === running) row('Where it stopped', reachSays(r), true); }

function failed(e) {
  if (e.code === 'blocked') whereStopped(running); console.error(e); verdict(e instanceof FilmError ? e.message : 'Something went wrong: ' + (e.message || e), true); if (film?.picture && !film.picture.plays) row('What it means', 'Play best would choose another copy on this browser.'); }

/** The long run: how much was really watched, and what got in the way; noted as it goes, in case the browser closes the page. */
async function long(mine, f, from) {
  let ran = 0, stops = 0, stuck = false, last = video.currentTime, was = Date.now(), wrote = 0;
  while (mine === running && film === f) {
    await sleep(500); if (mine !== running || film !== f) break;
    const now = Date.now(), moved = video.currentTime - last;
    if (moved > 0 && moved < 5 && !video.seeking) { ran += moved; stuck = false; was = now; } else if (!video.paused && !video.ended && !video.seeking && now - was > 1500 && !stuck) { stuck = true; stops++; }
    if (video.paused || video.seeking) was = now;
    last = video.currentTime;
    const mb = f.link.bytes / 1048576, heap = performance.memory ? `, page using ${Math.round(performance.memory.usedJSHeapSize / 1048576)} MB of memory` : '';
    row('Long run', `${Math.floor(ran / 60)} of 30 min${ran >= LONG ? ', passed' : ''}. Stopped to load ${stops}×, ${dropped()} pictures skipped of ${frames()}`);
    row('Loading', `${Math.round(mb)} MB read, ${Math.round(f.ready)} s ready ahead${f.link.drops ? `, ${f.link.drops} reconnects` : ''}${heap}`);
    if (now - wrote > 5000) { wrote = now; try { localStorage.setItem(NOTE, JSON.stringify({ ran: Math.round(ran), what: pictureName(f.picture.codec) + ', ' + soundName(f.sound?.codec), at: now, over: false })); } catch { /* not kept */ } }
  }
  done();
}
function done() { try { const n = JSON.parse(localStorage.getItem(NOTE)); if (n) localStorage.setItem(NOTE, JSON.stringify({ ...n, over: true })); } catch { /* not kept */ } }
addEventListener('pagehide', done);

// ── The player's buttons ────────────────────────────────────────────────────

$('toggle').onclick = () => (video.paused ? video.play().catch(() => {}) : video.pause());
video.onplay = video.onpause = () => { $('toggle').textContent = video.paused ? 'Play' : 'Pause'; };
video.onclick = () => $('toggle').click();
$('bar').oninput = () => { dragging = true; $('time').textContent = clock($('bar').value / 1000 * video.duration); };
$('bar').onchange = () => { dragging = false; if (isFinite(video.duration)) video.currentTime = $('bar').value / 1000 * video.duration; };
video.ontimeupdate = () => { if (dragging || !isFinite(video.duration)) return; $('bar').value = video.currentTime / video.duration * 1000; $('time').textContent = `${clock(video.currentTime)} / ${clock(video.duration)}`; };
$('full').onclick = () => { if (document.fullscreenElement) document.exitFullscreen(); else if (video.requestFullscreen) video.requestFullscreen().catch(() => {}); else video.webkitEnterFullscreen?.(); };
$('sounds').onchange = () => film?.setSound(Number($('sounds').value));
$('again').onclick = () => { running++; film?.close(); film = null; $('stage').hidden = true; $('find').hidden = !stremio.signedIn(); $('copies').hidden = !title; };
$('copy').onclick = async () => {
  const lines = [navigator.userAgent, ...[...$('abilities').children].map((d) => `${d.children[0].textContent}: ${d.children[1].textContent}`), '', $('verdict').textContent, ...[...rows].map(([k, v]) => `${k}: ${v.textContent}`)].join('\n');
  try { await navigator.clipboard.writeText(lines); $('copy').textContent = 'Copied'; } catch { $('copy').textContent = 'Couldn\'t copy: send a screenshot'; }
  setTimeout(() => { $('copy').textContent = 'Copy report'; }, 2500);
};
/** For comparison: the link handed straight to the browser, as Stremio's page does with no helper. */
$('own').onclick = async () => {
  if (!address) return;
  const url = address, mine = start(); address = url; verdict('Handing it straight to the browser…'); video.src = url; $('controls').hidden = false;
  try { if (!await playing(mine)) return; } catch (e) { if (mine !== running) return; row('Browser\'s own way', 'Wouldn\'t play it', true); verdict('The browser can\'t play this by itself.', true); return; }
  const n = frames(), h = heard(); await sleep(6000); if (mine !== running) return;
  const pic = frames() > n, snd = h == null ? null : heard() > h; row('Browser\'s own way', `${pic ? 'Picture' : 'No picture'}, ${snd == null ? 'sound: listen' : snd ? 'sound' : 'no sound'}`, !pic || snd === false); verdict('That\'s the browser with no help from us.');
};

account();
try { const n = JSON.parse(localStorage.getItem(NOTE)); if (n && !n.over) $('intro').textContent += ` Last time the browser closed the page after ${Math.floor(n.ran / 60)} min (${n.what}).`; if (n) localStorage.removeItem(NOTE); } catch { /* none */ }
abilities().then((list) => $('abilities').replaceChildren(...list.map(([k, v]) => el('div', {}, el('dt', { textContent: k }), el('dd', { textContent: v === 'converted' ? 'yes, converted in the page' : v })))));
