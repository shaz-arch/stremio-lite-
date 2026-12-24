import test from 'node:test';
import assert from 'node:assert/strict';
import { deflateSync, inflateSync } from 'node:zlib';
import { allIds, finished, leftAt, nextAfter, place, played, readMarks, writeMarks } from '../src/account/record.js';
import { creditsAt, first, second, skipAt } from '../src/account/skips.js';

const videos = [...[1, 2].flatMap((s) => Array.from({ length: 10 }, (_, i) => ({ id: `tt1:${s}:${i + 1}`, season: s, episode: i + 1, released: `202${s}-01-${String(i + 1).padStart(2, '0')}T00:00:00Z` }))), { id: 'tt1:0:1', season: 0, episode: 1, released: '2020-01-01' }], ids = allIds(videos), today = '2022-01-06';
const field = (n, at) => { const b = Buffer.alloc(3); for (const i of n) b[i >> 3] |= 1 << (i % 8); return `${ids[at]}:${at + 1}:${deflateSync(b).toString('base64')}`; };
const record = (state) => ({ _id: 'tt1', type: 'series', name: 'Show', removed: false, temp: false, extra: { keep: 1 }, state: { custom: 9, timesWatched: 0, timeWatched: 500, overallTimeWatched: 1000, ...state } });

test('Watched marks: specials first, Stremio\'s own packing, and left alone when they can\'t be read', async () => {
  assert.equal(ids[0], 'tt1:0:1'); assert.deepEqual([...await readMarks(field([1, 2, 5], 5), ids)], ['tt1:1:1', 'tt1:1:2', 'tt1:1:5']);
  const w = await writeMarks(new Set(['tt1:1:1', 'tt1:2:3']), ids); assert.ok(w.startsWith('tt1:2:3:14:')); assert.equal(inflateSync(Buffer.from(w.split(':').at(-1), 'base64'))[0], 2);
  assert.deepEqual([...await readMarks(w, ids)], ['tt1:1:1', 'tt1:2:3']); assert.equal(await readMarks('tt9:1:1:3:xx', ids), null); assert.deepEqual([...await readMarks(null, ids)], []);
  // One more special since the marks were made: they still land on the right episodes.
  assert.deepEqual([...await readMarks(field([1, 2], 2), ['tt1:0:0', ...ids])], ['tt1:1:1', 'tt1:1:2']);
});
test('Stopped part-way, finished, and moved on to the next', async () => {
  const p = { id: 'tt1', type: 'series', name: 'New name', video: 'tt1:1:3', at: 600_000, length: 1_500_000, videos }, was = record({ video_id: 'tt1:1:3', timeOffset: 100_000, watched: field([1, 2], 2) });
  const half = await played(was, p); assert.equal(half.state.timeOffset, 600_000); assert.equal(half.state.timeWatched, 500_500); assert.equal(half.state.watched, was.state.watched); assert.equal(half.extra.keep, 1); assert.equal(half.state.custom, 9); assert.equal(half.name, 'Show'); assert.equal(was.state.timeOffset, 100_000);
  const done = await played(half, { ...p, at: 1_480_000, done: true, next: 'tt1:1:4' }); assert.equal(done.state.video_id, 'tt1:1:4'); assert.equal(done.state.timeOffset, 1); assert.equal(done.state.timesWatched, 1); assert.deepEqual([...await readMarks(done.state.watched, ids)], ['tt1:1:1', 'tt1:1:2', 'tt1:1:3']);
  const odd = record({ watched: 'tt7:9:9:2:zz' }); assert.equal((await played(odd, { ...p, done: true })).state.watched, 'tt7:9:9:2:zz');
  const film = await played(null, { id: 'tt5', type: 'movie', name: 'Film', video: 'tt5', at: 60_000, length: 6_000_000 }); assert.ok(film.removed && film.temp); assert.equal(film.state.timeOffset, 60_000);
  await assert.rejects(played(record({}), { ...p, id: 'tt2' })); await assert.rejects(played(null, { ...p, length: 0 }));
});
test('Where to carry on', async () => {
  const at = (s) => place(s && record(s), 'series', 'tt1', videos, today);
  assert.deepEqual(await at(null), { video: 'tt1:1:1', at: 0, why: 'start' }); assert.deepEqual(await at({ video_id: 'tt1:1:3', timeOffset: 90_000, duration: 1_500_000 }), { video: 'tt1:1:3', at: 90_000, why: 'resume' });
  assert.deepEqual(await at({ video_id: 'tt1:1:4', timeOffset: 1 }), { video: 'tt1:1:4', at: 0, why: 'next' }); assert.deepEqual(await at({ video_id: 'tt1:1:10', timeOffset: 1_490_000, duration: 1_500_000 }), { video: 'tt1:2:1', at: 0, why: 'next' });
  assert.equal(nextAfter(videos, 'tt1:2:6', today), null); assert.equal(nextAfter(videos, 'tt1:2:5', today).id, 'tt1:2:6'); assert.equal(leftAt(record({ video_id: 'tt1:1:3', timeOffset: 5000 }), 'tt1:1:3'), 0);
  assert.equal((await place({ state: { timeOffset: 3_000_000, duration: 6_000_000 } }, 'movie', 'tt5', [], today)).at, 3_000_000); assert.ok(finished(5_990_000, 6_000_000) && !finished(3_000_000, 6_000_000));
});
test('Intro and credits, from either list', () => {
  const a = first({ intro: [{ start_ms: 60000, end_ms: 90000 }], credits: [{ start_ms: 1400000, end_ms: null }] }); assert.equal(skipAt(a, 70).end, 90); assert.equal(skipAt(a, 89.5), null); assert.equal(creditsAt(a), 1400);
  assert.deepEqual(second({ intro: { start_sec: 5, end_sec: 35 }, outro: { start_sec: 1300, end_sec: 1390 } }).map((s) => s.kind), ['intro', 'credits']);
});
