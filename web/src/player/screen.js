// The player's screen: Modern's look and habits, with touch on a phone and a mouse and keyboard on a PC.

import { Film, FilmError } from './film.js';
import { icon, pie } from './icons.js';
import { log } from './log.js';
import { finished } from '../account/record.js';
import { creditsAt, skipAt } from '../account/skips.js';
import { Previews } from './previews.js';
import { DIMS, FITS, prefs, SETS, setOf, SIZES, SPEEDS, TIMES } from './prefs.js';
import { english, remember, Subtitles, whole, words } from './subs.js';
import { channels, describes, onlyDescribed, pickSound, pictureName, soundName } from './takes.js';
import { clock, language, ofDay } from './words.js';

const el = (tag, cls = '', ...kids) => { const e = document.createElement(tag); if (cls) e.className = cls; e.append(...kids); return e; };
const button = (cls, name, act, ...kids) => { const b = el('button', cls, ...kids); b.type = 'button'; b.ariaLabel = name; b.title = name; b.onclick = (e) => { e.stopPropagation(); act(); }; return b; };
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));

/** How long the controls stay up by themselves, and how far a jump must be to be offered a way back (seconds). */
const STAY = 3500, FAR = 60, BACK_FOR = 8000, HOLD = 550;
/** Your place is saved this often while it plays (ms); the next episode counts down this long (seconds). */
const SAVE_EVERY = 180_000, COUNT = 10;

/**
 * Opens the player over the page and plays [r]: { url, title, line, id, type, from, subtitles(each), another, spares, parts, next, save, moments }.
 * [from]: seconds, or a promise of them. [spares]: other copies' links, tried in turn if one won't start. [parts]: a promise of the
 * episode's recap, intro and credits. [next]: { title, get() }, get giving the next episode's own [r]. [save]({ at, length, done }): keeps your place.
 * [moments]: { list(), add(seconds), clear() }, each giving [{ at, day }].
 * Must be called from a press, so the phone lets it fill the screen. Settles when it's closed, with where it got to and in what.
 */
export function play(r) { return new Promise((done) => { new Screen(r, done).start(); }); }

class Screen {
  constructor(r, done) {
    this.r = r; this.done = done; this.touch = matchMedia('(hover: none), (pointer: coarse)').matches;
    this.speed = 1; this.#fresh(r); this.#build();
  }

  /** What belongs to one film or episode, as it is before it starts. */
  #fresh(r) {
    Object.assign(this, { r, watched: 0, from: r.from > 5 ? r.from : -1, target: null, was: null, upAt: 0, titleId: (r.id || '').split(':')[0], shownOnce: false, stoppedAt: null, mends: 0, lastAt: undefined, lastSubs: null, allSubs: false, at: 0,
      parts: [], moments: [], saved: { at: -1, when: Date.now(), done: false }, count: null, offerNow: null, ready: null, turned: false });
    this.small?.close(); this.small = null; Promise.resolve(r.moments?.list()).then((m) => this.#moments(r, m), (e) => log.add('moments: ' + e.message));
    const subs = this.subs = new Subtitles(() => { if (this.subs === subs) { this.#panel(); this.#lines(); } }, (m) => log.add(m));
    Promise.resolve(r.parts).then((p) => { if (this.r === r && p?.length) { this.parts = p; this.#marks(); log.add('parts: ' + p.map((x) => `${x.kind} ${clock(x.start)}`).join(', ')); } }, () => {});
  }

  // ── Laying it out ─────────────────────────────────────────────────────────

  #build() {
    const v = this.video = el('video'); v.playsInline = true; v.volume = prefs.get('volume'); v.muted = prefs.get('muted');
    const count = (k, sign) => { const hm = el('span'), s = el('span'), e = el('span', 't c ' + k, hm, el('span', 'secs', s)); if (sign) e.append(sign); this.t[k] = { e, hm, s }; return e; };
    const end = (k, cls) => { const w = el('span'), e = el('span', 'c ' + k + (k === 'half' ? ' half-way' : ''), w, pie(cls)); this.t[k] = { e, hm: w }; return e; };
    this.t = {};
    const length = count('length'), dot = this.dot = el('span', '', '\u00a0\u00a0·\u00a0\u00a0'); length.prepend(dot); const from = count('from');
    this.bar = el('div', 'bar c', el('i'), el('i', 'ready'), el('i', 'gone'), el('u'), el('s'), el('b'), this.dots = el('div', 'marks'), this.peek = el('em', '', this.peekPic = el('img'), this.peekAt = el('span')));
    this.peekPic.alt = ''; this.peekPic.hidden = true; this.made = el('div', 'p-made c');
    Object.assign(this.bar, { tabIndex: 0, role: 'slider', ariaLabel: 'Where in the film', ariaValueMin: '0' });
    this.note = el('div', 'p-note c'); this.note.setAttribute('role', 'status');
    this.times = el('div', 'p-times', el('div', '', from, el('div', '', count('at'), length)), el('div', '', count('sitting', icon('history', 13)), count('left', pie('left'))));
    this.low = el('div', 'p-low', this.note, this.bar, this.times);
    this.mid = button('p-mid c', 'Pause', () => this.#toggle());
    this.volume = button('round mouse', 'Mute', () => this.#mute()); this.full = button('round', 'Full screen', () => this.#fullscreen());
    // An iPhone can only fill the screen with the bare film, in its own player, which loses these controls and the subtitles: no button there.
    this.full.hidden = !this.full.requestFullscreen;
    const buttons = el('div', 'p-buttons c', this.volume, button('round', 'Subtitles, sound and settings', () => this.#open(true), icon('tune')), this.full);
    this.top = el('div', 'p-top', button('round c', 'Close', () => this.close(), icon('back')), el('div', 'p-what c', this.name = el('h2', 'p-title', this.r.title || 'Film'), this.line = el('div', 'p-line', this.r.line || '')),
      el('div', 'p-corner', el('div', 'p-ends', end('now', 'left'), end('half', 'half'), end('end', 'full')), this.made, buttons));
    this.wait = el('div', 'p-wait', 'loading…'); this.subLow = el('div', 'subs low'); this.subTop = el('div', 'subs top');
    this.undo = button('p-undo', 'Go back to where you were', () => this.#goBack(), icon('undo', 18), this.undoWord = el('span'));
    this.offer = button('p-offer', '', () => this.#takeOffer()); this.offer.title = ''; this.up = el('div', 'p-next'); this.up.hidden = true; this.up.setAttribute('role', 'group'); this.up.ariaLabel = 'Up next';
    this.side = el('aside', 'p-panel'); this.side.ariaLabel = 'Player settings'; this.fail = el('div', 'p-fail'); this.fail.hidden = true; this.fail.setAttribute('role', 'alert');
    this.root = el('div', 'player', v, el('div', 'cover'), el('div', 'shade up c'), el('div', 'shade low c'), this.subTop, this.subLow, this.top, this.low, this.mid, this.undo, this.offer, this.up, this.wait, this.side, this.fail);
    this.root.tabIndex = -1; this.root.setAttribute('role', 'dialog'); this.root.ariaLabel = this.r.title || 'Player';
    this.root.classList.toggle('mouse', !this.touch);
    this.#look(); this.#icons(); this.#hands();
  }

  #look() {
    const hidden = prefs.get('hidden'), kept = prefs.get('kept'), st = this.root.style;
    for (const [k, { e }] of Object.entries(this.t)) { e.hidden = hidden.includes(k); e.classList.toggle('kept', kept.includes(k)); }
    this.t.from.e.hidden ||= this.from < 0; this.t.sitting.e.hidden ||= this.from < 0;
    this.made.hidden = hidden.includes('previews'); this.bar.classList.toggle('kept', kept.includes('bar')); this.root.classList.toggle('barkept', kept.includes('bar'));
    st.setProperty('--dim', prefs.get('dim') / 100); st.setProperty('--subs', SIZES[prefs.get('subSize')][0]); st.setProperty('--raise', prefs.get('subRaise'));
    this.video.style.objectFit = FITS[prefs.get('fit')][0]; this.#tick();
  }

  #icons() {
    const v = this.video, set = (b, name, i, size) => { if (b.is === i) return; b.is = i; b.replaceChildren(icon(i, size)); b.ariaLabel = b.title = name; };
    set(this.mid, v.paused ? 'Play' : 'Pause', v.paused ? 'play' : 'pause', 36);
    set(this.volume, v.muted || !v.volume ? 'Sound on' : 'Mute', v.muted || !v.volume ? 'mute' : 'sound');
    set(this.full, document.fullscreenElement ? 'Leave full screen' : 'Full screen', document.fullscreenElement ? 'small' : 'full');
  }

  // ── Starting, stopping, going wrong ───────────────────────────────────────

  async start() {
    document.body.append(this.root); document.documentElement.style.overflow = 'hidden'; this.before = document.activeElement; this.root.focus();
    // The phone's Back closes the player rather than leaving the page.
    history.pushState({ player: true }, ''); this.onPop = () => { this.popped = true; this.close(); }; addEventListener('popstate', this.onPop);
    if (this.touch) this.#fullscreen(true);
    this.ticks = setInterval(() => this.#tick(), 200); this.size = new ResizeObserver(() => this.#measure()); this.size.observe(this.low); this.size.observe(this.root);
    this.#show(); this.#awake(); this.#keysOnHeadphones();
    await this.#begin();
  }

  async #begin() {
    const subs = this.subs; subs.start(prefs.forTitle('text', this.titleId) ?? null);
    this.r.subtitles?.((list) => subs.files(list), (why) => { log.add('subtitle add-ons: ' + why); });
    await this.#load(this.r.from || 0, true);
  }

  /** Another film or episode in the same player, so it stays full screen and needs no press. */
  #change(r) {
    this.loading = null; clearTimeout(this.commit); this.video.pause(); this.#fresh(r); this.root.classList.remove('shown', 'moving', 'canundo'); this.up.hidden = true; this.up.said = ''; this.#open(false);
    this.name.textContent = this.root.ariaLabel = r.title || 'Film'; this.line.textContent = r.line || ''; this.shownLines = null; this.#look(); this.#lines(); this.#keysOnHeadphones(); this.#wait(true);
    return this.#begin();
  }

  /** [still]: gets it ready but leaves it paused. */
  async #load(from, first, still = false) {
    const mine = this.loading = {}; this.still = still; this.opening = true; this.fail.hidden = true; this.root.classList.remove('shown', 'failed'); this.wait.textContent = 'loading…'; this.film?.close(); this.stopped = false;
    const film = this.film = new Film(this.video, (_, e) => { if (this.film === film) this.#failed(e); });
    try {
      await film.open(this.r.url, ((subs) => (at, bytes) => subs.film.feed(at, bytes))(this.subs)); if (this.loading !== mine) return film.close();
      from = Number(await from) || 0; if (this.loading !== mine) return film.close();
      // The sound picked for this title before, if any: its language, and whether it was the one with audio description.
      const kept = prefs.forTitle('sound', this.titleId), before = typeof kept === 'string' ? { lang: kept } : kept || {};
      film.sound = pickSound(film.sounds, { lang: before.lang, described: before.described ?? prefs.get('described') });
      const p = film.picture, s = film.sound;
      log.add(`opened in ${film.openedIn.toFixed(1)} s: ${film.kind}, ${pictureName(p.codec)} ${p.width}×${p.height}, ${film.sounds.map((x) => `${x.lang} ${soundName(x.codec)} ${channels(x.channels)}${x.plan ? x.plan.how === 'as it is' ? '' : ' (converted)' : ' (can\'t)'}`).join(', ') || 'no sound'}`);
      if (!this.r.line) this.line.textContent = [p.height > 1100 || p.width > 2000 ? '4K' : p.width > 1300 ? '1080p' : p.width > 1000 ? '720p' : `${p.height}p`, pictureName(p.codec), s && soundName(s.codec)].filter(Boolean).join(' · ');
      if (film.sounds.length && !film.sound) this.#say('No sound here: this browser can\'t play this film\'s kind');
      from = from < film.length - 30 ? from : 0; if (first && from > 5) { this.from = from; this.saved.at = from; this.#look(); } await film.load(from); if (this.loading !== mine) return;
      this.video.playbackRate = this.speed; this.#panel(); this.opening = false;
      if (this.still && this.video.paused) { this.#wait(false); this.#icons(); this.#show(); return; }
      await this.video.play().catch((e) => { if (e.name === 'NotAllowedError') { this.wait.textContent = 'press play'; this.#show(); } else if (e.name !== 'AbortError') throw e; });
    } catch (e) { if (this.loading === mine) this.#failed(e); }
  }

  #failed(e) {
    if (this.closed || this.stopped) return;
    // Lost part way: the same copy again from where it was, then another copy, before asking you. If it was paused (earphones
    // put away, say) it stays paused: never out loud by itself.
    if (Date.now() - (this.mendedAt || 0) > 600_000) this.mends = 0;
    if (this.shownOnce && ['lost', 'blocked', 'gone'].includes(e.code) && (!this.mends || (this.r.spares?.length && this.mends < 3))) {
      const at = this.mends && this.stoppedAt != null && !this.video.currentTime ? this.stoppedAt : this.target ?? this.video.currentTime, spare = this.mends > 0, still = this.opening ? this.still : this.video.paused; this.mends++; this.mendedAt = Date.now(); this.stoppedAt = at; log.add(`lost at ${clock(at)} (${e.message}): ${spare ? 'trying another copy' : 'opening it again'}`);
      this.stopped = true; this.at = at; this.#save(); this.small?.close(); this.small = null; if (spare) { const [url, ...spares] = this.r.spares; this.r = { ...this.r, url, spares }; } this.#load(at, false, still); this.wait.textContent = spare ? 'trying another copy…' : 'reconnecting…'; this.wait.hidden = false; this.root.classList.add('waiting'); return;
    }
    if (!this.shownOnce && this.r.spares?.length) { log.add(`that copy wouldn't start (${e.code || e.message || e}): trying another`); this.film?.close(); this.stopped = true; const [url, ...spares] = this.r.spares; this.#change({ ...this.r, url, spares }); return; }
    this.stopped = true; this.at = this.target ?? (this.video.currentTime || this.stoppedAt || (this.r.from > 0 ? this.r.from : 0)); this.#save();
    this.#wait(false); log.add(`stopped at ${clock(this.at)}: ${e.code || ''} ${e.message || e}`); console.error(e);
    const act = (name, go, main) => { const b = button(main ? 'main' : '', name, go, name); b.title = ''; return b; }, was = this.shownOnce;
    const kids = [el('p', '', this.mends && ['lost', 'blocked', 'gone'].includes(e.code) ? 'The connection to the film was lost.' : e instanceof FilmError ? e.message : 'The film stopped: ' + (e.message || e))], row = el('div');
    if (!this.r.nowhere && (was || !['picture', 'blocked', 'browser'].includes(e.code))) row.append(act(was ? 'Carry on from ' + clock(this.at) : 'Try again', () => { this.fail.hidden = true; this.#load(this.at); }, true));
    if (this.r.another) row.append(act('Another copy', () => this.close(), !row.children.length));
    if (this.r.nowhere) { /* there's no copy to open */ } else if (/Android/.test(navigator.userAgent)) { const a = el('a', '', 'Open in VLC'); const u = new URL(this.r.url); a.href = `intent://${u.host}${u.pathname}${u.search}#Intent;scheme=${u.protocol.slice(0, -1)};type=video/*;package=org.videolan.vlc;end`; row.append(a); }
    else row.append(act('Copy link for VLC', () => navigator.clipboard?.writeText(this.r.url).then(() => this.#say('Copied: in VLC, Media › Open network stream'), () => {})));
    row.append(act('Close', () => this.close())); this.fail.replaceChildren(...kids, row); this.fail.hidden = false; this.root.classList.add('failed'); this.film?.close(); row.querySelector('button, a')?.focus();
  }

  /** The next copy, from the same place: this one has only audio description. */
  #spare() {
    const [url, ...spares] = this.r.spares, at = this.target ?? this.video.currentTime; log.add(`only audio description at ${clock(at)}: trying another copy`);
    this.#open(false); this.at = at; this.#save(); this.small?.close(); this.small = null; this.r = { ...this.r, url, spares }; this.#load(at); this.wait.textContent = 'trying another copy…'; this.#wait(true);
  }

  close() {
    if (this.closed) return; this.#save(); this.closed = true; this.small?.close(); this.loading = null; clearInterval(this.ticks); clearTimeout(this.commit); this.size?.disconnect(); for (const f of this.off) f();
    const at = this.stopped ? this.at : this.video.currentTime, length = this.film?.length || 0; this.film?.close(); this.lock?.release?.().catch(() => {});
    removeEventListener('popstate', this.onPop); if (!this.popped && history.state?.player) history.back();
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    if (navigator.mediaSession) for (const k of ['play', 'pause', 'seekbackward', 'seekforward']) try { navigator.mediaSession.setActionHandler(k, null); } catch { /* not known here */ }
    this.root.remove(); document.documentElement.style.overflow = ''; this.before?.focus?.(); log.add(`closed at ${clock(at)}`);
    this.done({ at, length, watched: this.watched, r: this.r, saving: this.saving });
  }

  async #awake() { try { this.lock = await navigator.wakeLock?.request('screen'); } catch { /* the film itself usually keeps it on */ } }

  async #fullscreen(only) {
    try {
      if (document.fullscreenElement) { if (!only) await document.exitFullscreen(); return; }
      if (this.root.requestFullscreen) { await this.root.requestFullscreen({ navigationUI: 'hide' }); if (this.touch) await screen.orientation?.lock?.('landscape').catch(() => {}); }
    } catch { /* it plays in the page */ }
  }

  #keysOnHeadphones() {
    const m = navigator.mediaSession; if (!m) return;
    try { m.metadata = new MediaMetadata({ title: this.r.title || 'Stremonino', artist: 'Stremonino' }); m.setActionHandler('play', () => this.video.play()); m.setActionHandler('pause', () => this.video.pause()); m.setActionHandler('seekbackward', () => this.#scrub(-10)); m.setActionHandler('seekforward', () => this.#scrub(10)); } catch { /* some of them aren't known here */ }
  }

  // ── Hands ─────────────────────────────────────────────────────────────────

  #listen(on, what, f, o) { on.addEventListener(what, f, o); this.off.push(() => on.removeEventListener(what, f, o)); }

  #hands() {
    this.off = []; const v = this.video, on = (e, w, f, o) => this.#listen(e, w, f, o);
    on(v, 'play', () => { this.still = false; this.#icons(); this.#show(); }); on(v, 'pause', () => { this.#icons(); if (this.closed) return; this.#show(); clearTimeout(this.saveSoon); this.saveSoon = setTimeout(() => { if (v.paused && !this.closed) this.#save(); }, 1500); });
    on(v, 'playing', () => { if (!this.small) setTimeout(() => this.#pictures(), 2000); this.shownOnce = true; this.root.classList.add('shown'); this.#wait(false); this.upAt = Date.now(); });
    on(v, 'waiting', () => this.#wait(true)); on(v, 'seeked', () => { this.target = null; this.small?.move(null); this.root.classList.remove('moving'); if (v.readyState >= 2) this.root.classList.add('shown'); this.#tick(); });
    on(v, 'volumechange', () => { prefs.set('volume', v.volume); prefs.set('muted', v.muted); this.#icons(); }); on(v, 'ended', () => { log.add('the end'); this.#show(); this.#save(); if (this.count) { if (this.count.held) this.count.away = false; else this.#next(); } });
    on(v, 'error', () => { if (v.error && v.src) this.#failed(new FilmError('picture', 'The browser gave up on this film' + (v.error.message ? ': ' + v.error.message : '.'))); });
    on(document, 'fullscreenchange', () => { this.#icons(); this.#show(); }); on(document, 'visibilitychange', () => { if (!document.hidden) this.#awake(); else this.#save(); }); on(window, 'pagehide', () => this.#save());

    // The picture. Touch: a tap shows or hides the controls, two at a side jump 10 seconds. Mouse: a click pauses, two fill the screen.
    let tap = 0, held = 0;
    // A long press saves a moment; the tap at its end isn't one.
    on(this.root, 'pointerdown', (e) => { clearTimeout(held); this.longed = false; if (e.pointerType === 'mouse' || e.target.closest('button, .p-panel, .p-fail, .p-next, .bar') || this.root.classList.contains('panelled')) return; const { clientX: x, clientY: y } = e; this.pressed = [x, y]; held = setTimeout(() => { this.longed = true; this.#moment(); }, HOLD); });
    on(this.root, 'pointermove', (e) => { if (this.pressed && Math.hypot(e.clientX - this.pressed[0], e.clientY - this.pressed[1]) > 12) clearTimeout(held); }); for (const w of ['pointerup', 'pointercancel']) on(this.root, w, () => clearTimeout(held));
    on(this.root, 'contextmenu', (e) => { if (this.touch) e.preventDefault(); }); this.off.push(() => clearTimeout(held));
    on(this.root, 'click', (e) => {
      if (this.longed) { this.longed = false; return; }
      if (e.target.closest('.p-panel, .p-fail, .p-next, .bar')) return;
      if (this.root.classList.contains('panelled')) return this.#open(false);
      const touch = e.pointerType ? e.pointerType !== 'mouse' : this.touch;
      if (tap) { clearTimeout(tap); tap = 0; if (!touch) return this.#fullscreen(); return this.#scrub(e.clientX < innerWidth / 2 ? -10 : 10); }
      tap = setTimeout(() => { tap = 0; if (!touch) this.#toggle(); else if (this.root.classList.contains('on')) this.#hide(); else this.#show(); }, touch ? 230 : 200);
    });
    on(this.root, 'pointermove', (e) => { if (e.pointerType === 'mouse' && (e.movementX || e.movementY)) { this.touch = false; this.root.classList.add('mouse'); this.#show(); } });
    on(this.root, 'pointerleave', (e) => { if (e.pointerType === 'mouse' && !v.paused) this.#hide(); });
    on(this.root, 'focusin', (e) => { if (e.target !== this.root) this.#show(); });

    // The bar.
    const spot = (e) => { const b = this.bar.getBoundingClientRect(); return clamp((e.clientX - b.left) / b.width, 0, 1) * (this.film?.length || 0); };
    on(this.bar, 'pointerdown', (e) => { if (!this.film?.length || e.button) return; this.bar.setPointerCapture(e.pointerId); this.dragging = true; this.#aim(spot(e)); });
    on(this.bar, 'pointermove', (e) => { if (this.dragging) return this.#aim(spot(e)); this.hover = spot(e); this.small?.move(this.hover); this.#peekAt(this.hover); });
    on(this.bar, 'pointerleave', () => { this.hover = null; if (this.target == null) this.small?.move(null); });
    on(this.bar, 'pointerup', () => { if (this.dragging) { this.dragging = false; this.#go(this.target); } }); on(this.bar, 'pointercancel', () => { this.dragging = false; this.target = null; this.small?.move(null); this.root.classList.remove('moving'); this.#tick(); });

    on(document, 'keydown', (e) => this.#key(e), true);
  }

  #key(e) {
    if (this.closed || e.ctrlKey || e.metaKey || e.altKey) return;
    const panel = this.root.classList.contains('panelled'), k = e.key, act = {
      ' ': () => this.#toggle(), k: () => this.#toggle(), ArrowLeft: () => this.#scrub(e.shiftKey ? -60 : -10), ArrowRight: () => this.#scrub(e.shiftKey ? 60 : 10), j: () => this.#scrub(-10), l: () => this.#scrub(10),
      ArrowUp: () => this.#louder(0.05), ArrowDown: () => this.#louder(-0.05), m: () => this.#mute(), f: () => this.#fullscreen(), c: () => this.#flipSubs(), s: () => this.#open(true), t: () => this.#keep(), i: () => this.#takeOffer(), b: () => this.#moment(), n: () => { if (this.offerNow?.next || this.count) this.#next(); }, Backspace: () => this.#goBack(), Home: () => this.#go(0),
      Escape: () => this.close(),
    }[k.length === 1 ? k.toLowerCase() : k] || (/^\d$/.test(k) ? () => this.#go((this.film?.length || 0) * k / 10) : null);
    if (panel) { if (k === 'Escape' || k === 's') { e.preventDefault(); this.#open(false); } else if (k === 'ArrowDown' || k === 'ArrowUp') { const all = [...this.side.querySelectorAll('button:not(:disabled)')], i = all.indexOf(document.activeElement); e.preventDefault(); all[clamp(i + (k === 'ArrowDown' ? 1 : -1), 0, all.length - 1)]?.focus(); } return; }
    if (!this.fail.hidden) { if (k === 'Escape') this.close(); return; }
    // Enter and Space press a button that's been reached with Tab.
    if (!act || (k === ' ' && document.activeElement?.closest('button'))) return;
    e.preventDefault(); act(); if (!this.closed && !this.root.classList.contains('panelled')) this.#show();
  }

  #toggle() { if (this.video.paused) this.video.play().catch(() => {}); else this.video.pause(); }
  #mute() { this.video.muted = !this.video.muted; this.#say(this.video.muted ? 'muted' : 'sound on'); }
  #louder(by) { const v = this.video; v.muted = false; v.volume = clamp(Math.round((v.volume + by) * 20) / 20, 0, 1); this.#say(`volume ${Math.round(v.volume * 100)}`); }
  #flipSubs() { const s = this.subs; if (s.on) { this.lastSubs = s.on; s.pick(null); this.#say('subtitles off'); } else { const t = this.lastSubs || s.tracks.find((x) => x.words && english(x.lang)) || s.tracks.find((x) => x.words); if (t) { s.pick(t); this.#say('subtitles on'); } else this.#say('no subtitles found'); } prefs.keepFor('text', this.titleId, remember(s.on)); }
  #keep() { const i = setOf(prefs.get('kept')), next = SETS[(i + 1) % SETS.length], bar = prefs.get('kept').includes('bar') ? ['bar'] : []; prefs.set('kept', [...next[1], ...bar]); this.#say('kept on screen: ' + next[0]); this.#look(); this.#panel(); }

  // ── Moving about ──────────────────────────────────────────────────────────

  /** Where it's about to go; the film moves once you've settled. */
  #aim(t) { if (!this.film?.length) return; this.target = clamp(t, 0, this.film.length - 1); this.root.classList.add('moving'); this.small?.move(this.target); this.#show(); this.#tick(); }
  #scrub(by) { if (!this.film?.length) return; this.#aim((this.target ?? this.video.currentTime) + by); clearTimeout(this.commit); this.commit = setTimeout(() => this.#go(this.target), 350); }
  #go(t, back) {
    clearTimeout(this.commit); if (t == null || !this.film?.length || this.stopped) return; const from = this.video.currentTime; this.target = clamp(t, 0, this.film.length - 1);
    this.was = !back && Math.abs(this.target - from) > FAR ? from : null; this.wasAt = Date.now(); if (this.was != null) this.undoWord.textContent = 'back to ' + clock(from);
    log.add(`moved ${clock(from)} to ${clock(this.target)}`); this.video.currentTime = this.target; this.#show(); this.#tick();
  }
  #goBack() { if (this.was != null) this.#go(this.was, true); }

  // ── Marks, moments and the small pictures ─────────────────────────────────

  /** On the bar: the intro and credits lighter, a break at each chapter, a dot at each moment. */
  #marks() {
    const length = this.film?.length || 0; if (!length) return; const pc = (t) => clamp(t / length, 0, 1) * 100, mark = (cls, at, to) => { const m = el('span', cls); m.style.left = pc(at) + '%'; if (to != null) m.style.width = pc(to) - pc(at) + '%'; return m; };
    this.dots.replaceChildren(...this.parts.map((p) => mark('part', p.start, p.end < 0 ? length : p.end)), ...(this.small?.chapters || []).filter((c) => c.at > 0).map((c) => mark('chapter', c.at)), ...this.moments.map((m) => mark('moment', m.at)));
  }
  #moments(r, list) { if (this.r !== r || !list) return; this.moments = list; this.#marks(); this.#panel(); }
  #moment() {
    const r = this.r, at = this.video.currentTime; if (!this.shownOnce || this.stopped) return; if (!r.moments) return this.#say('Moments are for films and shows from your account');
    this.#say('moment saved · ' + clock(at)); const was = this.moments; this.moments = [...was, { at, day: new Date().toISOString().slice(0, 10) }]; this.#marks();
    r.moments.add(at).then((l) => { this.#moments(r, l); log.add('moment saved at ' + clock(at)); }, (e) => { this.#moments(r, was); log.add('moment not saved: ' + e.message); if (this.r === r) this.#say('Couldn\'t save that moment: ' + e.message); });
  }

  #pictures() {
    if (this.closed || this.small || !this.film?.length || this.stopped) return; const film = this.film;
    const mine = this.small = new Previews(film, this.r.id || '', { pictures: prefs.get('previews'), where: () => this.video.currentTime, busy: () => this.root.classList.contains('waiting') || this.video.seeking || (film.ready < 6 && this.video.currentTime + film.ready < film.length - 2),
      changed: (i) => { if (this.small !== mine || this.closed) return; if (this.made.textContent !== mine.line) this.made.textContent = mine.line; if (i == null) { this.#marks(); this.#panel(); } const t = this.target ?? this.hover; if (t != null) this.#peekAt(t); } });
    this.made.textContent = ''; mine.start();
  }

  /** The picture and time of [t], above the bar. */
  #peekAt(t) {
    const length = this.film?.length || 0; if (!length) return; const blob = prefs.get('previews') && this.small?.at(t) || null, wide = this.bar.clientWidth, half = blob ? Math.min(100, wide / 2) : 30;
    if (this.peekAt.textContent !== clock(t)) this.peekAt.textContent = clock(t); this.peek.style.left = clamp(t / length * wide, half, wide - half) + 'px';
    if (blob === this.peekBlob) return; this.peekBlob = blob; if (!blob) { this.peekPic.hidden = true; return; }
    const url = URL.createObjectURL(blob), next = new Image(); next.src = url; next.decode().then(() => { if (this.peekBlob !== blob) return URL.revokeObjectURL(url); next.alt = ''; const old = this.peekPic; old.replaceWith(next); if (old.src) URL.revokeObjectURL(old.src); this.peekPic = next; }, () => URL.revokeObjectURL(url));
  }

  // ── Your place, and what comes next ───────────────────────────────────────

  /** Keeps your place on the account. Not for a look of a few seconds, and "watched" is only said once a sitting. */
  #save(done) {
    const length = this.film?.length || 0, at = this.stopped ? this.at : this.target ?? this.video.currentTime, s = this.saved; if (!this.r.save || !this.shownOnce || !length || !(at >= 0)) return;
    const credits = creditsAt(this.parts); done ||= finished(at * 1000, length * 1000) || (credits != null && credits > length / 2 && at >= credits);
    if (done ? s.done : at < 10 || this.watched < 5 || Math.abs(at - s.at) < 2) return;
    this.saved = { at, when: Date.now(), done }; const r = this.r;
    this.saving = r.save({ at, length, done }).then(() => log.add(done ? 'saved as watched' : 'place saved at ' + clock(at)), (e) => { log.add('place not saved: ' + e.message); if (this.r === r) { this.saved = { at: -1, when: Date.now(), done: false }; if (!this.closed) this.#say('Couldn\'t save your place: ' + e.message); } });
  }

  #takeOffer() { const o = this.offerNow; if (!o) return; if (o.next) return this.#next(); this.#go(o.to, true); this.#say(o.word + ' skipped'); }

  /** Skip intro, Next episode, and the card that counts down to it. */
  #offers(at, length) {
    const up = this.root.classList.contains('on') || this.video.paused, busy = !this.shownOnce || this.target != null || this.stopped || this.turned || this.root.classList.contains('panelled');
    const skip = !busy && skipAt(this.parts, at); let o = skip ? { to: skip.end, word: skip.kind === 'recap' ? 'Recap' : 'Intro', text: `Skip ${skip.kind} ›` } : null;
    if (this.r.next && length >= 300) {
      const said = creditsAt(this.parts), credits = said != null && said > length / 2 ? said : length - 25;
      if (at >= credits - 60 && !this.ready && !busy) this.#ready();
      if (!busy && at >= credits) this.count ??= { left: COUNT, held: false }; else if (at < credits - 1 && this.count && this.target == null) this.count = null;
      if (this.count && !busy) { const c = this.count, now = Date.now(); if (!this.video.paused && !c.held && c.tick) c.left -= Math.min(1, (now - c.tick) / 1000); c.tick = now; if (c.left <= 0) return this.#next(); }
      if (!o && !busy && !this.count && up && at >= credits - Math.min(480, credits * 0.15)) o = { next: true, text: 'Next episode ›' };
    }
    this.offerNow = o; this.root.classList.toggle('offering', !!o); if (o && this.offer.textContent !== o.text) this.offer.textContent = this.offer.ariaLabel = o.text;
    const c = this.count, show = !!c && !c.away && !busy; if (this.up.hidden === show) { this.up.hidden = !show; }
    if (show) { const text = c.held ? 'Up next' : `Up next in ${Math.max(1, Math.ceil(c.left))}`; if (this.up.said !== this.r.id) { this.up.said = this.r.id; const b = (t, act, main) => { const x = button(main ? 'main' : '', t, act, t); x.title = ''; return x; };
      this.up.replaceChildren(this.upWord = el('span'), el('strong', '', this.r.next.title), el('div', '', b('Play now', () => this.#next(), true), b('Watch the credits', () => { if (this.count) { this.count.held = this.count.away = true; this.root.focus(); } }))); }
      if (this.upWord.textContent !== text) this.upWord.textContent = text; }
  }

  #ready() { const mine = this.ready = this.r.next.get(); mine.catch((e) => { log.add('next episode: ' + e.message); if (this.ready === mine) this.failedNext = true; }); this.failedNext = false; return mine; }
  async #next() {
    if (this.turned || !this.r.next || this.closed) return; this.turned = true; this.count = null; this.#save(true); const r = this.r;
    this.video.pause(); this.root.classList.remove('shown', 'offering'); this.up.hidden = true; clearTimeout(this.waitSoon); this.wait.textContent = r.next.title + '…'; this.wait.hidden = false; this.root.classList.add('waiting'); log.add('next episode');
    try { const n = await (this.ready && !this.failedNext ? this.ready : this.#ready()); if (this.closed || this.r !== r) return; await this.#change(n); }
    catch (e) { if (this.closed || this.r !== r) return; this.shownOnce = false; this.r = { ...r, spares: null, save: null, next: null, nowhere: true }; this.#failed(new FilmError('gone', e.message)); }
  }

  // ── What's on screen ──────────────────────────────────────────────────────

  #show() { this.upAt = Date.now(); this.#measure(); this.root.classList.add('on'); }
  #hide() { if (!this.root.classList.contains('panelled') && !this.dragging) this.root.classList.remove('on'); if (this.root.contains(document.activeElement) && document.activeElement !== this.root && !this.root.classList.contains('panelled')) this.root.focus(); }
  #measure() { this.root.style.setProperty('--times', this.times.offsetHeight + 'px'); this.root.style.setProperty('--low', this.root.clientHeight - this.low.offsetTop + 'px'); }
  #wait(on) { clearTimeout(this.waitSoon); if (on) this.waitSoon = setTimeout(() => { this.wait.textContent = this.shownOnce ? 'buffering…' : 'loading…'; this.wait.hidden = false; this.root.classList.add('waiting'); }, 350); else { this.wait.hidden = true; this.root.classList.remove('waiting'); } }
  #say(m) { this.note.textContent = m; clearTimeout(this.noteGone); this.noteGone = setTimeout(() => { this.note.textContent = ''; }, 2500); this.#show(); }

  #tick() {
    const v = this.video, length = this.film?.length || 0, now = Date.now(), at = this.stopped ? this.at : this.target ?? v.currentTime, left = Math.max(0, Math.floor(length) - Math.floor(at)), part = length ? at / length : 0;
    // Time really watched: only what played by itself, not what was jumped over.
    const moved = v.currentTime - (this.lastAt ?? v.currentTime); if (moved > 0 && moved < 2 && !v.seeking) this.watched += moved / this.speed; this.lastAt = v.currentTime;
    if (this.root.classList.contains('on') && now - this.upAt > STAY && !v.paused && !this.dragging && this.shownOnce && !this.root.contains(document.activeElement?.closest?.('.bar:focus-visible, .p-top button:focus-visible') || null)) this.#hide();
    this.root.classList.toggle('canundo', this.was != null && now - this.wasAt < BACK_FOR && !this.root.classList.contains('panelled'));
    const put = (k, text) => { const t = this.t[k], i = t.s ? text.lastIndexOf(':') : text.length, a = text.slice(0, i), b = text.slice(i); if (t.hm.textContent !== a) t.hm.textContent = a; if (t.s && t.s.textContent !== b) t.s.textContent = b; };
    put('at', clock(at)); put('length', length ? clock(length) : ''); this.dot.hidden = !length || prefs.get('hidden').includes('at'); put('left', length ? '-' + clock(left) : ''); if (this.from >= 0) { put('from', clock(this.from)); put('sitting', clock(this.watched)); }
    this.t.left.e.style.visibility = length ? '' : 'hidden';
    put('now', ofDay(now)); put('end', length ? ofDay(now + left * 1000 / this.speed) : ''); const half = length && at < length / 2; put('half', half ? ofDay(now + (length / 2 - at) * 1000 / this.speed) : '');
    this.t.half.e.style.display = half ? '' : 'none'; this.t.end.e.style.display = length ? '' : 'none'; this.root.style.setProperty('--part', part);
    const [, ready, gone, start, was, handle] = this.bar.children, pc = (x) => clamp(x, 0, 1) * 100 + '%';
    gone.style.width = handle.style.left = pc(part); ready.style.width = pc(length ? (v.currentTime + (this.film?.pictureIn ? Math.max(0, this.film.ready) : 0)) / length : 0);
    start.hidden = this.from < 0 || !length; start.style.left = pc(this.from / length); const spot = this.target != null ? v.currentTime : this.root.classList.contains('canundo') ? this.was : null; was.hidden = spot == null; if (spot != null) was.style.left = pc(spot / length);
    this.bar.ariaValueMax = String(Math.round(length)); this.bar.ariaValueNow = String(Math.round(at)); this.bar.ariaValueText = clock(at);
    if (this.target != null) this.#peekAt(this.target);
    this.#lines(); this.#offers(v.currentTime, length); if (this.shownOnce && !v.paused && now - this.saved.when > SAVE_EVERY) this.#save();
    if (now - (this.noted || 0) > 60_000 && this.shownOnce) { this.noted = now; const q = v.getVideoPlaybackQuality?.(); log.add(`at ${clock(v.currentTime)}: ${Math.round(this.film?.ready || 0)} s ready, ${Math.round((this.film?.link?.bytes || 0) / 1048576)} MB read, ${q ? `${q.droppedVideoFrames} of ${q.totalVideoFrames} pictures skipped` : ''}${performance.memory ? `, ${Math.round(performance.memory.usedJSHeapSize / 1048576)} MB of memory` : ''}`); }
  }

  #lines() {
    if (!this.subLow) return; const now = this.target != null ? [] : this.subs.now(this.video.currentTime), key = now.map((c) => c.from + c.text).join('|'); if (key === this.shownLines) return; this.shownLines = key;
    for (const [box, list] of [[this.subLow, now.filter((c) => !c.top)], [this.subTop, now.filter((c) => c.top)]]) box.replaceChildren(...list.map((c) => el('div', '', words(c.text))));
  }

  // ── The side panel ────────────────────────────────────────────────────────

  #open(on) { if (on) { this.#panel(true); this.side.scrollTop = 0; } this.root.classList.toggle('panelled', on); if (on) { this.root.classList.remove('on'); this.side.querySelector('button').focus({ preventScroll: true }); } else { this.root.focus(); this.#show(); } }

  #panel(force) {
    if (!this.side || !(force || this.root.classList.contains('panelled'))) return;
    const out = [], hadAt = [...this.side.querySelectorAll('button')].indexOf(document.activeElement), top = this.side.scrollTop;
    const head = (t) => out.push(el('h3', '', t)), again = () => { this.#look(); this.#panel(); };
    const pick = (t, on, act, off) => { const b = button('pick', t, act, t); b.title = ''; if (on == null) b.classList.add('act'); else b.ariaPressed = String(on); b.disabled = !!off; out.push(b); };
    const step = (t, value, dec, inc) => { const o = el('output', '', value); out.push(el('div', 'step', el('span', '', t), button('', t + ': back', dec, '‹'), o, button('', t + ': on', inc, '›'))); };
    const through = (k, list) => [-1, 1].map((by) => () => { prefs.set(k, clamp(prefs.get(k) + by, 0, list.length - 1)); again(); });
    out.push(button('round', 'Close settings', () => this.#open(false), icon('close')));

    const s = this.subs; head('Subtitles');
    const say = (t) => [language(t.lang) || 'Unknown language', t.name, t.forced ? 'only some lines' : '', t.file ? t.from : 'in the film', !t.words ? (t.why || 'pictures, not text') : t.loading ? 'loading…' : ''].filter(Boolean).join(' · ');
    const choosing = (t) => { s.pick(t); prefs.keepFor('text', this.titleId, remember(t)); };
    pick('off', !s.on, () => choosing(null));
    // English ones first and in full; the rest behind one press, since add-ons can have a hundred.
    const mine = s.tracks.filter((t) => english(t.lang)), rest = s.tracks.filter((t) => !english(t.lang)), from = {};
    for (const t of mine.sort((a, b) => a.file - b.file || whole(b) - whole(a))) if (!t.file || (from[t.from] = (from[t.from] || 0) + 1) <= 6 || t === s.on) pick(say(t) + (t.file && from[t.from] > 1 ? ' ' + from[t.from] : ''), t === s.on, () => choosing(t), !t.words);
    if (rest.length && !this.allSubs) pick(`${rest.length} in other languages ›`, null, () => { this.allSubs = true; this.#panel(); }); else for (const t of rest.sort((a, b) => a.file - b.file || language(a.lang).localeCompare(language(b.lang)))) pick(say(t), t === s.on, () => choosing(t), !t.words);
    if (s.trouble) out.push(el('p', '', s.trouble)); else if (!mine.length && s.asked) out.push(el('p', '', 'No English ones found.'));
    head('Subtitle look');
    step('size', SIZES[prefs.get('subSize')][1], ...through('subSize', SIZES)); step('height', prefs.get('subRaise') ? '+' + prefs.get('subRaise') : 'lowest', ...through('subRaise', Array(7)));
    const late = (by) => () => { s.delay = Math.round((s.delay + by) * 4) / 4; this.#panel(); this.#lines(); }, d = Math.abs(s.delay).toFixed(2);
    step('out of time?', !s.delay ? '‹ early · late ›' : s.delay < 0 ? `were late: ${d} s sooner` : `were early: ${d} s later`, late(0.25), late(-0.25));

    const f = this.film; if (f?.sounds?.length) { head('Sound'); f.sounds.forEach((x, i) => pick([language(x.lang), x.name, x.flagged && !describes({ name: x.name }) ? 'audio description' : '', soundName(x.codec), channels(x.channels), x.plan ? '' : 'can\'t play here'].filter(Boolean).join(' · '), x === f.sound, () => { prefs.keepFor('sound', this.titleId, { lang: x.lang, ...(f.sounds.some(describes) ? { described: describes(x) } : {}) }); f.setSound(i).then(() => this.#panel()); log.add('sound: ' + x.lang + ' ' + soundName(x.codec)); }, !x.plan)); if (onlyDescribed(f.sounds) && this.r.spares?.length) pick('try a copy without audio description', null, () => this.#spare()); }

    head('Picture'); const fit = prefs.get('fit'), turn = (by) => () => { prefs.set('fit', (fit + by + FITS.length) % FITS.length); again(); }; step('size', FITS[fit][1], turn(-1), turn(1));
    const quick = (by) => () => { this.speed = SPEEDS[clamp(SPEEDS.indexOf(this.speed) + by, 0, SPEEDS.length - 1)]; this.video.playbackRate = this.speed; again(); }; step('speed', this.speed === 1 ? 'normal' : this.speed + '×', quick(-1), quick(1));
    const flip = () => { prefs.set('previews', !prefs.get('previews')); this.small?.close(); this.small = null; this.made.textContent = ''; this.#pictures(); again(); }; step('previews while moving', prefs.get('previews') ? 'on' : 'off', flip, flip);

    const jump = (t) => () => { this.#open(false); this.#go(t); }, here = this.video.currentTime;
    if (this.r.moments) { head('Moments'); pick(`save this moment (${clock(here)})`, null, () => this.#moment()); for (const m of this.moments) pick(`${clock(m.at)} · saved ${new Date(m.day).toLocaleDateString('en-GB', { day: 'numeric', month: 'short' })}`, null, jump(m.at));
      if (this.moments.length) pick('clear these moments', null, () => { const r = this.r, was = this.moments; this.#moments(r, []); r.moments.clear().then((l) => this.#moments(r, l), (e) => { this.#moments(r, was); this.#say('Couldn\'t clear them: ' + e.message); }); }); }
    const chapters = this.small?.chapters || []; if (chapters.length) { head('Chapters'); const on = chapters.findLastIndex((c) => c.at <= here); chapters.forEach((c, i) => pick(`${c.name || 'Chapter ' + (i + 1)} · ${clock(c.at)}`, i === on, jump(c.at))); }

    head('On screen'); const kept = prefs.get('kept'), hidden = prefs.get('hidden'), set = setOf(kept), sets = (by) => () => { const n = SETS[(Math.max(set, 0) + by + SETS.length) % SETS.length][1]; prefs.set('kept', [...n, ...kept.filter((k) => k === 'bar')]); again(); };
    step('times kept on screen', set < 0 ? 'your own' : SETS[set][0], sets(-1), sets(1));
    const bar = () => { prefs.set('kept', kept.includes('bar') ? kept.filter((k) => k !== 'bar') : [...kept, 'bar']); again(); }; step('play bar', kept.includes('bar') ? 'on, kept dimmed' : 'on', bar, bar);
    const dim = (by) => () => { prefs.set('dim', DIMS[clamp(DIMS.indexOf(prefs.get('dim')) + by, 0, DIMS.length - 1)]); again(); }; step('kept brightness', prefs.get('dim') + '%', dim(-1), dim(1));
    const WAYS = ['on', 'on, kept dimmed', 'off']; for (const [k, name] of TIMES) { const i = hidden.includes(k) ? 2 : kept.includes(k) ? 1 : 0, to = (n) => () => { n = (n + 3) % 3; prefs.set('hidden', n === 2 ? [...hidden.filter((x) => x !== k), k] : hidden.filter((x) => x !== k)); prefs.set('kept', n === 1 ? [...kept.filter((x) => x !== k), k] : kept.filter((x) => x !== k)); again(); }; step(name, WAYS[i], to(i - 1), to(i + 1)); }

    const count = () => { prefs.set('hidden', hidden.includes('previews') ? hidden.filter((x) => x !== 'previews') : [...hidden, 'previews']); again(); }; step('previews count', hidden.includes('previews') ? 'off' : 'on', count, count);

    head('This sitting'); out.push(el('p', '', (this.from >= 0 ? `Resumed from ${clock(this.from)} · ` : '') + clock(this.watched) + ' watched'));
    if (!this.touch) { head('Keys'); out.push(el('p', '', 'Space pauses · ← → jump 10 s, with Shift a minute · ↑ ↓ volume · M mute · C subtitles · F full screen · I skips an intro · N next episode · B saves a moment · T times kept · S settings · Backspace goes back after a jump')); }
    head('If something\'s wrong'); pick('copy the debug log', null, () => navigator.clipboard?.writeText(navigator.userAgent + '\n' + log.text()).then(() => this.#say('Debug log copied'), () => this.#say('Couldn\'t copy it')));

    this.side.replaceChildren(...out); this.side.scrollTop = top; if (hadAt >= 0) this.side.querySelectorAll('button')[hadAt]?.focus({ preventScroll: true });
  }
}
