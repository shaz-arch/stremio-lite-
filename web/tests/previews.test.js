import test from 'node:test';
import assert from 'node:assert/strict';
import { added, cleared, ID, listed } from '../src/account/moments.js';
import { MkvIndex } from '../src/player/mkvindex.js';

const id = (n) => { const o = []; for (; n; n = Math.floor(n / 256)) o.unshift(n % 256); return o; };
const box = (i, ...body) => { const b = body.flat(); return [...id(i), 0x10 | b.length >> 24 & 15, b.length >> 16 & 255, b.length >> 8 & 255, b.length & 255, ...b]; };
const n = (i, v) => box(i, id(v).length ? id(v) : [0]), text = (i, s) => box(i, [...Buffer.from(s)]);

test('An MKV\'s index: key frames, one read alone, and chapters', async () => {
  const frame = (k) => Array(300).fill(k + 1), cluster = (k) => box(0x1F43B675, n(0xE7, k * 10000), box(0xA3, [0x82, 0, 0, 0x80, 9]), k % 2 ? box(0xA0, box(0xA1, [0x81, 0, 0, 0, ...frame(k)])) : box(0xA3, [0x81, 0, 0, 0x80, ...frame(k)]));
  const info = box(0x1549A966, n(0x2AD7B1, 1e6)), tracks = box(0x1654AE6B, box(0xAE, n(0xD7, 2), n(0x83, 2)), box(0xAE, n(0xD7, 1), n(0x83, 1)));
  const chapters = box(0x1043A770, box(0x45B9, box(0xB6, n(0x91, 0), box(0x80, text(0x85, 'Start'))), box(0xB6, n(0x91, 2e10), n(0x98, 1)), box(0xB6, n(0x91, 3e10), box(0x80, text(0x85, 'Café')))));
  const seek = (cues, chap) => box(0x114D9B74, ...[[0x1C53BB6B, cues], [0x1043A770, chap]].map(([w, at]) => box(0x4DBB, box(0x53AB, id(w)), box(0x53AC, [at >> 24 & 255, at >> 16 & 255, at >> 8 & 255, at & 255])))), first = seek(0, 0).length + info.length + tracks.length;
  const clusters = [0, 1, 2, 3, 4].map(cluster), at = []; let p = first; for (const c of clusters) { at.push(p); p += c.length; }
  const cues = box(0x1C53BB6B, ...at.map((c, k) => box(0xBB, n(0xB3, k * 10000), box(0xB7, n(0xF7, 1), n(0xF1, c), ...(k < 3 ? [n(0xF0, clusters[k].length - (k % 2 ? 314 : 309) - 5 + (k % 2 ? 0 : 0) - 0)] : [])))));
  const film = Uint8Array.from([...box(0x1A45DFA3, n(0x4286, 1)), ...box(0x18538067, seek(p + chapters.length, p), info, tracks, ...clusters, chapters, cues)]); let reads = 0;
  const m = await new MkvIndex(async (from, length) => { reads++; return film.slice(from, from + length); }).open(), keys = await m.keys(); assert.deepEqual(keys.map((k) => k.at), [0, 10, 20, 30, 40]);
  assert.deepEqual(await m.names(), [{ at: 0, name: 'Start' }, { at: 30, name: 'Café' }]);
  for (const k of [3, 4]) assert.deepEqual([...await m.picture(keys[k])], frame(k)); m.guess = 20; assert.deepEqual([...await m.picture(keys[4])], frame(4)); assert.ok(reads < 14);
  await assert.rejects(new MkvIndex(async () => new Uint8Array(200)).open());
});
test('Moments: the apps\' record', () => {
  const when = new Date('2026-12-24T09:00:00Z'), a = added(null, 'tt1:1:2', 61.2, 'Show · S01E02', when); assert.equal(a._id, ID); assert.deepEqual([a.type, a.removed, a.temp], ['other', true, false]); assert.deepEqual(JSON.parse(a.name), [{ id: 'tt1:1:2@61200', type: '', name: 'Show · S01E02', year: '2026-12-24' }]);
  const b = added(added(a, 'tt2', 5, 'Film', when), 'tt1:1:2', 64, 'x', when); assert.deepEqual(listed(b, 'tt1:1:2'), [{ at: 64, day: '2026-12-24' }]); assert.equal(listed(cleared(b, 'tt1:1:2'), 'tt2').length, 1); assert.throws(() => added({ ...a, name: 'spoilt' }, 'tt1', 1, ''));
});
