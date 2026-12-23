// What this browser can be given: asked of the browser itself, never guessed from its name.

import { canDecodeAudio, canEncodeAudio } from 'mediabunny';

const g = globalThis;

/** The way films are handed over in pieces: the usual one, or Apple's on an iPhone. */
export function mediaSourceKind() {
  if (g.MediaSource) return { Source: g.MediaSource, managed: false };
  if (g.ManagedMediaSource) return { Source: g.ManagedMediaSource, managed: true };
  return null;
}

export const takes = (mime) => !!mediaSourceKind()?.Source.isTypeSupported(mime);

/** Sounds browsers mostly don't know, and what converts them: fetched only when a film has one. */
const EXTRA = {
  ac3: () => import('@mediabunny/ac3').then((m) => m.registerAc3Decoder()),
  dts: () => import('@mediabunny/dts').then((m) => m.registerDtsDecoder()),
  truehd: () => import('@mediabunny/truehd').then((m) => m.registerTrueHdDecoder()),
};
EXTRA.eac3 = EXTRA.ac3;
const loaded = new Map();
function withExtra(codec) {
  const get = EXTRA[codec]; if (!get) return Promise.resolve();
  if (!loaded.has(get)) loaded.set(get, get().catch((e) => { loaded.delete(get); throw e; }));
  return loaded.get(get);
}

const as = (param) => `audio/mp4; codecs="${param}"`;
/** What sound is converted to, best first. */
const INTO = [['opus', 'opus'], ['aac', 'mp4a.40.2']];

/** How one sound gets played here: { how: 'as it is' | 'converted', mime, to }, or null if it can't be. */
export async function soundPlan({ codec, param }, ask = false) {
  if (!codec) return null;
  if (param && takes(as(param))) return { how: 'as it is', mime: as(param) };
  // [ask]: only whether it could be, without fetching what converts it.
  if (!(ask && EXTRA[codec])) { await withExtra(codec); if (!await canDecodeAudio(codec).catch(() => false)) return null; }
  for (const [to, p] of INTO) {
    if (takes(as(p)) && await canEncodeAudio(to, { numberOfChannels: 2, sampleRate: 48_000, bitrate: 192_000 }).catch(() => false)) return { how: 'converted', mime: as(p), to };
  }
  return null;
}

const aside = /comment|descri|narrat|karaoke/i;

/** The sound to start with: English before others, the film's before a commentary, and only one that plays. */
export function pickSound(sounds) {
  const worth = (s) => (/^en/i.test(s.lang || '') ? 4 : !s.lang || s.lang === 'und' ? 2 : 0) + (aside.test(s.name || '') ? -8 : 0) + (s.plan.how === 'as it is' ? 0.5 : 0);
  return sounds.filter((s) => s.plan).sort((a, b) => worth(b) - worth(a))[0] ?? null;
}

const PICTURES = { avc: 'H.264', hevc: 'HEVC', av1: 'AV1', vp9: 'VP9', vp8: 'VP8' };
const SOUNDS = { aac: 'AAC', ac3: 'Dolby Digital', eac3: 'Dolby Digital Plus', dts: 'DTS', truehd: 'Dolby TrueHD', flac: 'FLAC', opus: 'Opus', mp3: 'MP3', vorbis: 'Vorbis' };
export const pictureName = (c) => PICTURES[c] || (c ? c.toUpperCase() : 'unknown');
export const soundName = (c) => SOUNDS[c] || (c ? c.toUpperCase() : 'unknown');
export const channels = (n) => n === 1 ? 'mono' : n === 2 ? 'stereo' : n === 6 ? '5.1' : n === 8 ? '7.1' : `${n} channels`;

/** The kinds of picture and sound this browser plays, for the report. */
export async function abilities() {
  const pictures = { 'H.264': 'avc1.640028', 'HEVC': 'hvc1.1.6.L120.90', 'HEVC 10-bit': 'hvc1.2.4.L153.B0', 'AV1': 'av01.0.08M.08' };
  const out = [];
  for (const [name, p] of Object.entries(pictures)) out.push([name, takes(`video/mp4; codecs="${p}"`) ? 'yes' : 'no']);
  for (const [codec, p] of [['aac', 'mp4a.40.2'], ['ac3', 'ac-3'], ['eac3', 'ec-3'], ['dts', 'dtsc'], ['truehd', 'mlpa']]) {
    const plan = await soundPlan({ codec, param: p }, true);
    out.push([soundName(codec), !plan ? 'no' : plan.how === 'as it is' ? 'yes' : 'converted']);
  }
  return out;
}
