import test from 'node:test';
import assert from 'node:assert/strict';
import { pickSound } from '../src/player/takes.js';
import { said } from '../src/player-test/copies.js';

const s = (lang, name, how) => ({ lang, name, plan: how ? { how } : null });
test('English sound first, not the commentary, and only one that plays', () => {
  const fr = s('fre', null, 'as it is'), talk = s('eng', 'Director\'s commentary', 'as it is'), film = s('eng', null, 'converted'), no = s('eng', null, null);
  assert.equal(pickSound([fr, talk, no, film]), film);
  assert.equal(pickSound([fr, no]), fr);
  assert.equal(pickSound([no]), null);
});
test('What a copy says about itself', () => {
  const c = said({ name: 'x', behaviorHints: { filename: 'A.Film.2024.1080p.WEB-DL.DDP5.1.H.264-X.mkv', videoSize: 6.2e9 } });
  assert.equal(c.head, '1080p · H.264 · Dolby Digital Plus · 6.2 GB');
  assert.ok(c.rank > said({ name: 'A Film 2160p x265 TrueHD' }).rank);
  assert.equal(said({ name: 'Copy one\nmore' }).head, 'Copy one');
});
import { reachSays, sample } from '../src/player-test/reach.js';
test('A few copies stand for the rest, none that would start a download', () => {
  const c = (from, url, name = '') => ({ from, head: '1080p', s: { url, name } });
  assert.equal(sample([c('A', 'https://a.x/1'), c('A', 'https://a.x/2'), c('A', 'https://a.x/3'), c('B', 'https://b.x/1', 'TB download'), c('B', 'https://b.x/2')]).length, 3);
  assert.match(reachSays({ from: 'a.x', at: '', part: { ok: false, status: 0 }, whole: { ok: false, status: 0 }, sentOn: true, there: true }), /on the way/);
});
import { fold } from '../src/player/fold.js';
test('Speech in the middle speaker is heard on both sides, whatever the layout', () => {
  for (const n of [3, 4, 5, 6, 7, 8]) { const f = new Float32Array(n); f[2] = 0.5; const [l, r] = fold(f, n); assert.ok(l > 0.3 && l === r, `${n} speakers`); }
  for (const n of [5, 6, 7, 8]) for (let c = 0; c < n; c++) { const f = new Float32Array(n); f[c] = 0.5; const [l, r] = fold(f, n); assert.equal(l + r > 0, !(n > 5 && c === 3), `speaker ${c} of ${n}`); }
  assert.ok(Math.max(...fold(new Float32Array(8).fill(1), 8)) <= 1);
});
