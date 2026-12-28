import { prefs } from '../player/prefs.js';

/** What a stream says about itself, enough to choose one for a test. */
export function said(s) {
  const all = [s.name, s.title, s.description, s.behaviorHints?.filename].filter(Boolean).join(' ');
  const height = /2160p|\b4k\b|\buhd\b/i.test(all) ? '4K' : /1080p/i.test(all) ? '1080p' : /720p/i.test(all) ? '720p' : '';
  const picture = /\b(hevc|[xh][ .]?265)\b/i.test(all) ? 'HEVC' : /\bav1\b/i.test(all) ? 'AV1' : /\b(avc|[xh][ .]?264)\b/i.test(all) ? 'H.264' : '';
  const sound = /true-?hd/i.test(all) ? 'TrueHD' : /\bdts/i.test(all) ? 'DTS' : /\b(ddp|dd\+|e-?ac-?3|eac3)/i.test(all) ? 'Dolby Digital Plus' : /\b(dd ?[257]|ac-?3)/i.test(all) ? 'Dolby Digital' : /\baac/i.test(all) ? 'AAC' : '';
  const bytes = Number(s.behaviorHints?.videoSize) || 0;
  const rank = (height === '1080p' ? 4 : height === '720p' ? 2 : 0) + (picture === 'H.264' ? 3 : picture ? 1 : 0) + (/Dolby/.test(sound) ? 1 : 0) - (bytes > 25e9 ? 2 : 0)
    // Few copies say they have audio description; the ones that do go down the list, or up it if that's what you want.
    + (/audio[ ._-]?descri|descriptive[ ._-]?audio|described[ ._-]?(video|audio)/i.test(all) ? (prefs.get('described') ? 2 : -2) : 0);
  const head = [height, picture, sound, bytes && (bytes / 1e9).toFixed(1) + ' GB'].filter(Boolean).join(' · ') || String(s.name || 'Copy').split('\n')[0];
  return { head, rank, file: s.behaviorHints?.filename || String(s.description || s.title || s.name || '').split('\n')[0] };
}

/** Torrentio's links turn web pages away (seen 23 Dec 2026), though the same files from AIOStreams don't. */
export const shut = (c) => Number(/(^|\.)torrentio\.strem\.fun$/.test(new URL(c.s.url).hostname));

/** Copies in the order to try them. After [last]: the same release first, then the same size and kind of picture. */
export function inOrder(found, last = null) {
  const group = last?.s.behaviorHints?.bingeGroup, team = (c) => /-([a-z0-9]{2,})(?:\.\w{2,4})?$/i.exec(c.file || '')?.[1]?.toLowerCase(), look = (c) => c.head.split(' · ').slice(0, 2).join();
  const near = (c) => !last ? 0 : (group && c.s.behaviorHints?.bingeGroup === group ? 8 : 0) + (c.from === last.from ? 1 : 0) + (look(c) === look(last) ? 2 : 0) + (team(c) && team(c) === team(last) ? 2 : 0);
  return [...found].sort((a, b) => shut(a) - shut(b) || near(b) - near(a) || b.rank - a.rank);
}

let hevc; /** Whether this browser shows HEVC, asked once. */
const showsHevc = () => hevc ??= !!(globalThis.MediaSource || globalThis.ManagedMediaSource)?.isTypeSupported('video/mp4; codecs="hvc1.1.6.L120.90"');
/** The ones this browser can be expected to play, in the order to try them. */
export const playable = (found, last) => inOrder(found.filter((c) => !shut(c) && (showsHevc() || !c.head.includes('HEVC'))), last);
