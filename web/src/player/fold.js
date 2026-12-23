// Surround sound folded down to two speakers, with speech kept: it lives in the middle speaker, which the library
// folds in for 5.1 only (for 7.1 it keeps front left and right and drops the rest).

import { AudioSample } from 'mediabunny';

// How much of each speaker goes to [left, right], in the order decoders give them.
const BOTH = [0.7, 0.7], L = [0.7, 0], R = [0, 0.7], SL = [0.5, 0], SR = [0, 0.5], REAR = [0.35, 0.35], NONE = [0, 0];
const LAYOUTS = {
  3: [L, R, BOTH],
  4: [L, R, BOTH, REAR],
  5: [L, R, BOTH, SL, SR],
  6: [L, R, BOTH, NONE, SL, SR], // the fourth is the subwoofer, left out of stereo as usual
  7: [L, R, BOTH, NONE, REAR, SL, SR],
  8: [L, R, BOTH, NONE, SL, SR, SL, SR],
};

/** Loud moments, where every speaker adds up, are rounded off rather than cut flat. */
const soft = (x) => { const a = Math.abs(x); return a <= 0.9 ? x : Math.sign(x) * (0.9 + 0.1 * Math.tanh((a - 0.9) / 0.1)); };

/** [from]: samples side by side for [n] speakers. Two speakers' worth back. */
export function fold(from, n) {
  const frames = Math.floor(from.length / n), to = new Float32Array(frames * 2);
  const parts = Array.from({ length: n }, (_, c) => (LAYOUTS[n] || [])[c] || (c < 2 ? [L, R][c] : REAR));
  for (let i = 0; i < frames; i++) {
    let l = 0, r = 0;
    for (let c = 0; c < n; c++) { const v = from[i * n + c]; l += v * parts[c][0]; r += v * parts[c][1]; }
    to[i * 2] = soft(l); to[i * 2 + 1] = soft(r);
  }
  return to;
}

/** [sample] in stereo; the same one back if it has two speakers or fewer. The caller closes both. */
export function toStereo(sample) {
  const n = sample.numberOfChannels; if (n <= 2) return sample;
  const from = new Float32Array(sample.numberOfFrames * n);
  sample.copyTo(from, { planeIndex: 0, format: 'f32' });
  return new AudioSample({ format: 'f32', sampleRate: sample.sampleRate, numberOfChannels: 2, timestamp: sample.timestamp, data: fold(from, n) });
}
