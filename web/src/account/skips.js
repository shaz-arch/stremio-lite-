// Where an episode's recap, intro and credits are (core: Skips.kt), from the free community lists: TheIntroDB, then
// IntroDB. Only the show's public number and the episode are sent. Times in seconds; end -1 means to the end.

import { log } from '../player/log.js';

const kept = new Map();
const num = (o, ...keys) => { for (const k of keys) { const v = o?.[k]; if (v != null && isFinite(Number(v))) return /ms$/i.test(k) ? Number(v) / 1000 : Number(v); } return null; };
const part = (kind, a, b) => ({ kind: kind === 'outro' ? 'credits' : kind, start: a || 0, end: b ?? -1 });
const good = (s) => s.end < 0 || s.end > s.start;

export const first = (o) => ['recap', 'intro', 'credits'].flatMap((k) => (Array.isArray(o?.[k]) ? o[k] : []).filter(Boolean).map((s) => part(k, num(s, 'start_ms', 'startMs'), num(s, 'end_ms', 'endMs')))).filter(good);
export function second(o) {
  const a = ['start_ms', 'start_sec', 'start'], b = ['end_ms', 'end_sec', 'end'], list = Array.isArray(o) ? o : o?.segments;
  return (Array.isArray(list) ? list.map((s) => [s?.segment_type || s?.type, s]) : ['recap', 'intro', 'outro'].map((k) => [k, o?.[k]])).filter(([k, s]) => k && s && num(s, ...b) != null).map(([k, s]) => part(k, num(s, ...a), num(s, ...b))).filter(good);
}

const get = async (url) => { try { const r = await fetch(url, { credentials: 'omit', signal: AbortSignal.timeout(8000) }); if (r.ok) return await r.json(); if (r.status !== 404) log.add(`${new URL(url).hostname} answered ${r.status}`); } catch (e) { log.add(`${new URL(url).hostname} ${e.name === 'TimeoutError' ? 'didn\'t answer in time' : 'won\'t answer a web page'}`); } return null; };
/** The parts of an episode ("tt…:2:5"); none for a film or when nobody's listed it. */
export async function skips(video) {
  const m = /^(tt\d+):(\d+):(\d+)$/.exec(video || ''); if (!m) return [];
  if (!kept.has(video)) {
    const [, tt, s, e] = m; let list = first(await get(`https://api.theintrodb.org/v4/media?imdb_id=${tt}&imdbId=${tt}&season=${s}&episode=${e}`));
    if (!list.length) list = second(await get(`https://api.introdb.app/segments?imdb_id=${tt}&season=${s}&episode=${e}`)); kept.set(video, list);
  }
  return kept.get(video);
}
export const skipAt = (list, at) => list.find((s) => (s.kind === 'recap' || s.kind === 'intro') && s.end > 0 && at >= s.start && at < s.end - 1) || null;
export const creditsAt = (list) => { const c = list.find((s) => s.kind === 'credits'); return c && c.start > 0 ? c.start : null; };
