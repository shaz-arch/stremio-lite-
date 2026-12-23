/** What a stream says about itself, enough to choose one for a test. */
export function said(s) {
  const all = [s.name, s.title, s.description, s.behaviorHints?.filename].filter(Boolean).join(' ');
  const height = /2160p|\b4k\b|\buhd\b/i.test(all) ? '4K' : /1080p/i.test(all) ? '1080p' : /720p/i.test(all) ? '720p' : '';
  const picture = /\b(hevc|[xh][ .]?265)\b/i.test(all) ? 'HEVC' : /\bav1\b/i.test(all) ? 'AV1' : /\b(avc|[xh][ .]?264)\b/i.test(all) ? 'H.264' : '';
  const sound = /true-?hd/i.test(all) ? 'TrueHD' : /\bdts/i.test(all) ? 'DTS' : /\b(ddp|dd\+|e-?ac-?3|eac3)/i.test(all) ? 'Dolby Digital Plus' : /\b(dd ?[257]|ac-?3)/i.test(all) ? 'Dolby Digital' : /\baac/i.test(all) ? 'AAC' : '';
  const bytes = Number(s.behaviorHints?.videoSize) || 0;
  const rank = (height === '1080p' ? 4 : height === '720p' ? 2 : 0) + (picture === 'H.264' ? 3 : picture ? 1 : 0) + (/Dolby/.test(sound) ? 1 : 0);
  const head = [height, picture, sound, bytes && (bytes / 1e9).toFixed(1) + ' GB'].filter(Boolean).join(' · ') || String(s.name || 'Copy').split('\n')[0];
  return { head, rank, file: s.behaviorHints?.filename || String(s.description || s.title || s.name || '').split('\n')[0] };
}
