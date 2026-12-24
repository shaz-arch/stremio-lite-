import test from 'node:test';
import assert from 'node:assert/strict';
import * as b from '../src/account/basket.js';
import { allIds, readMarks } from '../src/account/record.js';

const now = Date.parse('2026-12-24T12:00:00Z'), rec = (id, type, name, state = {}, more = {}) => [id, { _id: id, type, name, removed: false, temp: false, _ctime: '2026-01-01T00:00:00Z', _mtime: '2026-12-20T00:00:00Z', state: { lastWatched: '2026-12-20T00:00:00Z', ...state }, ...more }], list = (id, l) => [id, { _id: id, type: 'other', name: JSON.stringify(l), removed: true }], e = (id, type = 'movie', more = {}) => ({ id, type, name: 'T' + id, year: '2026', ...more });
const raw = new Map([
  rec('tt1', 'movie', 'Part way', { timeOffset: 600_000, duration: 6_000_000 }), rec('tt2', 'series', 'Show', { timeOffset: 1, duration: 100, video_id: 'tt2:1:8' }, { removed: true, temp: true }), rec('tt3', 'movie', 'Seen', { timesWatched: 1 }), rec('tt4', 'series', 'Liked show'),
  list(b.IDS.next, [e('tt1'), e('tt5'), e('tt2:1:8', 'series', { show: 'tt2' })]), list(b.IDS.waiting, [e('tt6', 'movie', { ready: now }), e('tt7', 'movie', { ready: 0 }), e('tt8', 'movie', { ready: 0, better: true, have: '1080p HEVC' }), e('tt3', 'movie', { ready: 0 })]), list(b.IDS.basket, [e('tt9')]), list(b.IDS.pinned, [e('tt5')]),
  list(b.IDS.following, { follow: [{ id: 'tt10', name: 'New one', mode: 'episodes', since: 5 }], unfollow: [], films: [{ id: 'tt11', name: 'Cinema', year: '2026', note: 'not out to stream yet · out 17 Dec 2026' }], other: 1 }), list(b.IDS.checks, { tt5: { at: now - 1000, g: 'READY', d: 'plays', b: '1080p' }, tt9: { at: now - 1000, g: 'WAITING', d: 'no streams yet' }, tt1: { at: now - 7 * 3_600_000, g: 'READY' } }),
  list(b.IDS.lists, [{ id: 'a', type: 'list', name: 'Evenings', year: '18-23' }, { id: 'z', type: 'list', name: 'Hidden' }, { id: 'c', type: 'list', name: 'First' }]), list(b.IDS.order, [{ id: 'p:c' }, { id: 'p:z', type: 'hidden' }]), list(b.titlesOf('a'), [e('tt5')]),
]);

test('The Basket\'s folders, as the apps fill them', () => {
  const f = b.folders(raw, new Map([['tt10', { text: 'S02E01 Fri 25 Dec', day: '2026-12-25' }]]), now), ids = (k) => f[k].map((x) => x.id);
  assert.deepEqual(ids('going'), ['tt1', 'tt2']); assert.equal(f.going[0].badge, '1h 30m left'); assert.equal(f.going[0].line, '1:30:00 left'); assert.equal(f.going[1].line, 'Next: S01E08');
  assert.deepEqual(ids('next'), ['tt5', 'tt2:1:8']); assert.equal(f.next[0].line, '✓ plays · 1080p'); assert.equal(f.next[1].title, 'tt2'); assert.deepEqual(ids('ready'), ['tt6']); assert.deepEqual(ids('streams'), ['tt7', 'tt11']); assert.equal(f.streams[1].badge, 'out 17 Dec'); assert.deepEqual(ids('better'), ['tt8']);
  assert.equal(f.checkout[0].badge, 'no stream yet'); assert.deepEqual(ids('episodes'), ['tt10']); assert.equal(f.episodes[0].badge, 'S02E01 · 25 Dec'); assert.deepEqual(ids('seasons'), ['tt4']); assert.deepEqual(ids('watched'), ['tt3']); assert.equal(f.pinned[0].line, 'Next watch · ✓ plays · 1080p'); assert.deepEqual(ids('favourites').sort(), ['tt1', 'tt3', 'tt4']);
  const l = b.lists(raw, 20); assert.deepEqual(l.map((x) => x.name), ['First', 'Evenings']); assert.ok(l[1].on && l[1].hours === '6pm–11pm' && !b.lists(raw, 9)[1].on);
});
test('Changes keep what they don\'t know about, and never write over what can\'t be read', async () => {
  const r = b.put(b.IDS.next, e('tt12'))(raw.get(b.IDS.next)); assert.equal(JSON.parse(r.name).length, 4); assert.equal(JSON.parse(r.name)[2].show, 'tt2'); assert.ok(r.removed && !r.temp); assert.equal(JSON.parse(raw.get(b.IDS.next).name).length, 3); assert.equal(JSON.parse(b.take(b.IDS.next, 'tt5')(r).name).length, 3);
  assert.throws(() => b.put(b.IDS.next, e('x'))({ name: 'spoilt' })); assert.equal(JSON.parse(b.put(b.IDS.next, e('x'))(null).name)[0].id, 'x');
  const f = JSON.parse(b.follow({ id: 'tt10', name: 'New one' }, 'seasons', 9)(raw.get(b.IDS.following)).name); assert.deepEqual(f.follow[0], { id: 'tt10', name: 'New one', mode: 'seasons', since: 5 }); assert.equal(f.films.length, 1); assert.equal(f.other, 1); const u = JSON.parse(b.unfollow('tt10')(raw.get(b.IDS.following)).name); assert.deepEqual([u.follow, u.unfollow], [[], ['tt10']]);
  const fav = b.favourite({ id: 'tt1', type: 'movie', name: 'x' }, false)(raw.get('tt1')); assert.ok(fav.removed && fav.temp && fav.state.timeOffset === 600_000); assert.equal(b.offGoing({ id: 'tt1' })(raw.get('tt1')).state.timeOffset, 0);
  const videos = [1, 2, 3].map((n) => ({ id: 'tt2:1:' + n, season: 1, episode: n })), ids = allIds(videos), on = await b.seen({ id: 'tt2', type: 'series', name: 'Show' }, ids, 'tt2:1:2', true)(raw.get('tt2')); assert.deepEqual([...await readMarks(on.state.watched, ids)], ['tt2:1:2']); assert.equal(on.state.timeOffset, 1);
  await assert.rejects(b.seen({ id: 'tt2' }, ids, 'tt2:1:2', true)({ ...raw.get('tt2'), state: { watched: 'tt99:1:1:4:zz' } })); const s = b.sits(raw, 'tt5'); assert.ok(s.next && s.pinned && !s.checkout); assert.deepEqual(s.lists, ['a']);
});
