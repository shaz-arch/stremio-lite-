// What the player needs to know about one film or episode: its copy, subtitles, where you left it, what's in it and what's next.

import { label, leftAt, nextAfter, played } from '../account/record.js';
import { momentsOf } from '../account/moments.js';
import { skips } from '../account/skips.js';
import { change, record, streams, subtitles } from '../account/stremio.js';
import { inOrder, said, shut } from '../find/copies.js';

const today = () => new Date().toISOString().slice(0, 10);
const soon = (p, ms, or) => Promise.race([p, new Promise((r) => setTimeout(() => r(or()), ms))]);

/** [t]: { type, id, name, videos, record }; [video]: the film's or episode's id; [copy]: the one picked; [others]: more to try if it won't start. */
export function sitting(t, video, copy, others = [], fromStart = false) {
  const v = t.videos.find((x) => x.id === video), ep = v || (t.type === 'series' && (([season, episode]) => ({ season, episode }))(video.split(':').slice(-2))), next = t.type === 'series' ? nextAfter(t.videos, video, today()) : null;
  // Your place is asked for again as the film opens, in case you've watched on another device since.
  const known = () => leftAt(t.record, video) / 1000, from = fromStart ? 0 : soon(record(t.id).then((r) => { t.record = r; return known(); }).catch(known), 5000, known);
  return {
    url: copy.s.url, spares: others.map((c) => c.s.url), title: ep ? `${t.name} · ${label(ep)}` : t.name, id: video, type: t.type, from, another: true, parts: skips(video),
    subtitles: (found, trouble) => subtitles(t.type, video, (name, list, error) => { if (list.length) found(list); if (error) trouble(`${name} ${error}`); }).then(() => found([])).catch((e) => trouble(e.message)),
    moments: momentsOf(video, ep ? `${t.name} · ${label(ep)}` : t.name),
    save: async ({ at, length, done }) => { t.record = await change(t.id, (r) => played(r, { id: t.id, type: t.type, name: t.name, video, at: at * 1000, length: length * 1000, done, videos: t.videos, next: next?.id })); },
    next: next && { title: `${label(next)}${next.name ? ' · ' + next.name : ''}`, get: async () => { const [first, ...rest] = await choose(t, next.id, copy); return sitting(t, next.id, first, rest.slice(0, 2), true); } },
  };
}

/** Copies of the next episode, the same release first. It doesn't wait for every add-on once that one's found. */
async function choose(t, video, last) {
  const found = [], group = last.s.behaviorHints?.bingeGroup;
  await new Promise((done, fail) => { streams(t.type, video, (name, list) => { found.push(...list.map((s) => ({ s, from: name, ...said(s) }))); if (group && list.some((s) => s.behaviorHints?.bingeGroup === group && !shut({ s }))) done(); }).then(done, fail); });
  const good = inOrder(found, last).filter((c) => !shut(c)); if (!good.length) throw new Error('No copy of the next episode that this page can play. Pick it from the list to see what there is.'); return good;
}
