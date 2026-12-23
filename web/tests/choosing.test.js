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
