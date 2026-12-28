// How you like the player, kept in this browser.

const KEPT = 'stremonino-player';
const USUAL = { subSize: 1, subRaise: 0, fit: 0, dim: 70, previews: true, hidden: [], kept: ['left'], volume: 1, muted: false, described: false, sound: {}, text: {} };
let all = { ...USUAL };
try { all = { ...USUAL, ...JSON.parse(localStorage.getItem(KEPT) || '{}') }; } catch { /* the usual */ }
const save = () => { try { localStorage.setItem(KEPT, JSON.stringify(all)); } catch { /* until the page is left */ } };

export const prefs = {
  get: (k) => all[k],
  set(k, v) { all[k] = v; save(); },
  /** What was picked for a title before; the latest hundred are kept. */
  forTitle: (what, id) => all[what][id],
  keepFor(what, id, v) { if (!id) return; const m = { ...all[what] }; delete m[id]; m[id] = v; for (const k of Object.keys(m).slice(0, -100)) delete m[k]; all[what] = m; save(); },
};

export const SIZES = [[0.8, 'small'], [1, 'medium'], [1.2, 'large'], [1.45, 'larger'], [1.75, 'huge']];
export const FITS = [['contain', 'fit'], ['cover', 'fill'], ['fill', 'stretch']];
export const SPEEDS = [0.75, 1, 1.25, 1.5, 2];
export const DIMS = [20, 30, 40, 50, 60, 70, 80, 90, 100];

/** Everything that can be on screen, by the apps' names, and the sets "times kept on screen" goes through. */
export const TIMES = [['at', 'playing time'], ['length', 'length'], ['from', 'resumed from'], ['sitting', 'watched this sitting'], ['left', 'time left'], ['now', 'time now'], ['half', 'half way time'], ['end', 'end time']];
export const SETS = [['off', []], ['time left', ['left']], ['end and time left', ['left', 'end']], ['all', ['left', 'sitting', 'end', 'now', 'half']]];
export const setOf = (kept) => { const k = kept.filter((x) => x !== 'bar').sort().join(); return SETS.findIndex(([, s]) => [...s].sort().join() === k); };
