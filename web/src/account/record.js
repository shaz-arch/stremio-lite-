// A title's record on the account, read and changed exactly as the apps do it (core: LibraryItems.kt, WatchState.kt,
// Sync.kt), so your phone and stick carry on from here and the other way round. Pure: nothing is sent from this file.

const RESUME_FROM = 10_000;
const pass = async (bytes, by) => new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(by)).arrayBuffer());

/** Near enough the end: the last 8%, or the last 2 minutes (ms). */
export const finished = (at, length) => length > 0 && (at >= length * 0.92 || length - at < 120_000);

/** Every episode in the order Stremio's watched marks expect, and the regular ones in the order they're watched. */
const by = (...keys) => (a, b) => { for (const k of keys) { const x = a[k] ?? '', y = b[k] ?? ''; if (x !== y) return x < y ? -1 : 1; } return 0; };
export const allIds = (videos) => [...videos].sort(by('season', 'episode', 'released')).map((v) => v.id);
export const episodes = (videos) => videos.filter((v) => v.season > 0).sort(by('season', 'episode'));
export const aired = (v, today) => (v.released || '').length < 10 || v.released.slice(0, 10) <= today;

/** The watched episodes, or null if the marks can't be read with these ids (then they must be left alone). */
export async function readMarks(field, ids) {
  if (!field || field === 'null') return new Set();
  try {
    const last = field.lastIndexOf(':'), prev = field.lastIndexOf(':', last - 1), at = ids.indexOf(field.slice(0, prev)), length = Number(field.slice(prev + 1, last));
    if (at < 0 || !(length > 0)) return null;
    const bits = await pass(Uint8Array.from(atob(field.slice(last + 1)), (c) => c.charCodeAt(0)), new DecompressionStream('deflate')), shift = length - at - 1, out = new Set();
    for (let j = 0; j < bits.length * 8; j++) if (bits[j >> 3] >> (j % 8) & 1) { const id = ids[j - shift]; if (id === undefined) return null; out.add(id); }
    return out;
  } catch { return null; }
}
export async function writeMarks(marks, ids) {
  const bits = new Uint8Array(Math.ceil(ids.length / 8)); let last = 0;
  ids.forEach((id, i) => { if (marks.has(id)) { bits[i >> 3] |= 1 << (i % 8); last = i; } });
  return `${ids[last]}:${last + 1}:${btoa(String.fromCharCode(...await pass(bits, new CompressionStream('deflate'))))}`;
}

export function fresh(id, type, name, now) {
  return { _id: id, name, type, poster: '', posterShape: 'poster', removed: true, temp: true, _ctime: now, _mtime: now,
    state: { lastWatched: now, timeWatched: 0, timeOffset: 0, overallTimeWatched: 0, timesWatched: 0, flaggedWatched: 0, duration: 0, video_id: null, watched: null, noNotif: false },
    behaviorHints: { defaultVideoId: null, featuredVideoId: null, hasScheduledVideos: false } };
}

/**
 * The record after a play. [record]: as the account has it now, or null. [p]: { id, type, name, video, at, length (ms), done, videos, next }.
 * Everything it doesn't know about is kept as it was.
 */
export async function played(record, p, when = Date.now()) {
  if (!p.id || !['movie', 'series'].includes(p.type) || !(p.length > 0) || !(p.at >= 0)) throw new Error('Nothing to save');
  if (record && (record._id !== p.id || record.type !== p.type)) throw new Error('That record is another title\'s');
  const now = new Date(when).toISOString(), r = record ? structuredClone(record) : fresh(p.id, p.type, p.name, now), s = r.state && typeof r.state === 'object' ? r.state : (r.state = {}), n = (k) => Number(s[k]) || 0;
  if (r.removed && !r.temp) r.temp = true; // taken off the Library earlier: playing it puts it back in your history
  r._mtime = s.lastWatched = now;
  if (s.video_id !== p.video) { s.overallTimeWatched = n('overallTimeWatched') + n('timeWatched'); s.timeWatched = 0; s.flaggedWatched = 0; s.video_id = p.video; s.timeOffset = 0; }
  const at = Math.round(p.at), gained = Math.max(0, at - n('timeOffset'));
  s.timeWatched = n('timeWatched') + gained; s.overallTimeWatched = n('overallTimeWatched') + gained; s.duration = Math.round(p.length);
  if (!p.done) { s.timeOffset = Math.max(1, at); return r; }
  s.flaggedWatched = 1; s.timesWatched = n('timesWatched') + 1;
  if (p.type === 'series') { const ids = allIds(p.videos || []), marks = ids.includes(p.video) ? await readMarks(s.watched, ids) : null; if (marks) s.watched = await writeMarks(marks.add(p.video), ids); }
  if (p.next) { s.overallTimeWatched = n('overallTimeWatched') + n('timeWatched'); Object.assign(s, { video_id: p.next, timeWatched: 0, flaggedWatched: 0, timeOffset: 1 }); } else s.timeOffset = 0;
  return r;
}

/** What to play now, and from where (ms): { video, at, why: 'start' | 'resume' | 'next' | 'watched' }. */
export async function place(record, type, id, videos, today) {
  const s = record?.state || {}, off = Number(s.timeOffset) || 0, length = Number(s.duration) || 0, upNext = off === 1, going = !upNext && off >= RESUME_FROM && !finished(off, length) ? off : 0;
  if (type === 'movie') return { video: id, at: going, why: going ? 'resume' : Number(s.timesWatched) > 0 || Number(s.flaggedWatched) > 0 ? 'watched' : 'start' };
  const eps = episodes(videos); if (!eps.length) return null;
  const i = eps.findIndex((v) => v.id === s.video_id);
  if (i >= 0) { if (upNext) return { video: eps[i].id, at: 0, why: 'next' }; if (going) return { video: eps[i].id, at: going, why: 'resume' }; const n = eps[i + 1]; if (n && aired(n, today)) return { video: n.id, at: 0, why: 'next' }; }
  const done = await readMarks(s.watched, allIds(videos)) || new Set(), first = eps.find((v) => !done.has(v.id) && aired(v, today));
  return first ? { video: first.id, at: 0, why: done.size ? 'next' : 'start' } : { video: eps[0].id, at: 0, why: done.size ? 'watched' : 'start' };
}
/** Where one episode was left (ms), 0 for its start. */
export const leftAt = (record, video) => { const s = record?.state || {}, off = Number(s.timeOffset) || 0; return s.video_id === video && off >= RESUME_FROM && !finished(off, Number(s.duration) || 0) ? off : 0; };
export const nextAfter = (videos, video, today) => { const eps = episodes(videos), i = eps.findIndex((v) => v.id === video), n = eps[i + 1]; return i >= 0 && n && aired(n, today) ? n : null; };
export const label = (v) => `S${String(v.season).padStart(2, '0')}E${String(v.episode).padStart(2, '0')}`;
