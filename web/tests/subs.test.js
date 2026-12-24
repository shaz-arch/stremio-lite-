import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { choose, cue, lettering, readFile, Subtitles } from '../src/player/subs.js';

const SRT = '1\r\n00:00:01,000 --> 00:00:03,500\r\n<font color="#fff"><i>Hello</i></font> there\r\nsecond line\r\n\r\n2\r\n00:00:04,000 --> 00:00:05,000\r\n{\\an8}Up here\r\n';
test('SubRip, WebVTT and ASS', () => {
  assert.deepEqual(readFile(SRT), [{ from: 1, to: 3.5, text: '<i>Hello</i> there\nsecond line', top: false }, { from: 4, to: 5, text: 'Up here', top: true }]);
  assert.equal(readFile('WEBVTT\n\nx\n01:02.500 --> 01:04.000 align:middle\nTom &amp; Jerry\n')[0].text, 'Tom & Jerry');
  const a = readFile('[Script Info]\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:02.50,0:00:04.00,D,,0,0,0,,Well, {\\i1}yes{\\i0}\\Nno\n');
  assert.deepEqual(a, [{ from: 2.5, to: 4, text: 'Well, <i>yes</i>\nno', top: false }]);
  assert.equal(cue(0, 1, '{\\p1}m 0 0 l 1 1', 'ass').text, '');
});
test('Old lettering and packed files', async () => {
  assert.equal(await lettering(new Uint8Array([0x63, 0x61, 0x66, 0xe9])), 'café');
  const { gzipSync } = await import('node:zlib'); assert.equal(await lettering(new Uint8Array(gzipSync('café'))), 'café');
});
test('Which to start with', () => {
  const forced = { lang: 'eng', words: true, forced: true, name: '' }, full = { lang: 'en', words: true, name: '' }, sdh = { lang: 'en', words: true, name: 'SDH' }, pic = { lang: 'eng', words: false, name: '' }, file = { lang: 'eng', words: true, file: true, from: 'OS', name: '' }, fr = { lang: 'fre', words: true, name: '' };
  assert.equal(choose([forced, sdh, full, file]), full); assert.equal(choose([forced, pic, fr, file]), file); assert.equal(choose([full, file], 'off'), null); assert.equal(choose([full, file], 'file:OS'), file); assert.equal(choose([fr]), null);
});
test('Inside an MKV, in any size of piece, and from the middle', { skip: !existsSync('/usr/bin/ffmpeg') && 'needs ffmpeg' }, async () => {
  const dir = mkdtempSync(join(tmpdir(), 'subs')), t = (s) => `00:00:${String(s).padStart(2, '0')},000`;
  writeFileSync(join(dir, 'a.srt'), Array.from({ length: 19 }, (_, i) => `${i + 1}\n${t(i + 1)} --> ${t(i + 2)}\nLine ${i + 1}\n`).join('\n'));
  for (const kind of ['srt', 'ass']) {
    execFileSync('ffmpeg', ['-y', '-v', 'error', '-f', 'lavfi', '-i', 'testsrc2=s=320x180:r=24', '-i', join(dir, 'a.srt'), '-t', '20', '-map', '0', '-map', '1', '-c:v', 'mpeg4', '-b:v', '3M', '-c:s', kind, '-metadata:s:s:0', 'language=eng', '-cluster_time_limit', '2000', join(dir, kind + '.mkv')]);
    const film = new Uint8Array(readFileSync(join(dir, kind + '.mkv')));
    for (const size of [1, 777, 65536, film.length]) {
      const s = new Subtitles(() => {}); s.start(undefined); s.last = null;
      for (let at = 0; at < film.length; at += size) s.film.feed(at, film.subarray(at, at + size));
      s.start(null); assert.deepEqual(s.on.cues.map((c) => c.text), Array.from({ length: 19 }, (_, i) => `Line ${i + 1}`), `${kind} in pieces of ${size}`);
      assert.deepEqual(s.now(5.5).map((c) => c.text), ['Line 5']); s.delay = 1; assert.deepEqual(s.now(5.5).map((c) => c.text), ['Line 4']);
    }
    // The start, then a jump to the middle, then the first part again: every line once.
    const s = new Subtitles(() => {}); s.start(null); s.film.feed(0, film.subarray(0, 60_000)); const mid = film.length >> 1; s.film.feed(mid, film.subarray(mid)); s.film.feed(0, film.subarray(0, mid + 9_000_0));
    const got = s.on.cues.map((c) => +c.text.slice(5)); assert.deepEqual(got, [...new Set(got)].sort((a, b) => a - b)); assert.ok(got.length >= 17, got.join());
  }
});
