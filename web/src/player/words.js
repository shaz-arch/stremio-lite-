/** 0:07, 12:07 or 2:12:07, as the apps show it. */
export const clock = (s) => { s = Math.max(0, Math.floor(s || 0)); const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, p = (n) => String(n).padStart(2, '0'); return h ? `${h}:${p(m)}:${p(s % 60)}` : `${m}:${p(s % 60)}`; };
export const ofDay = (ms) => new Date(ms).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });

const NAMES = typeof Intl.DisplayNames === 'function' ? new Intl.DisplayNames(['en'], { type: 'language' }) : null;
const THREE = { ger: 'de', deu: 'de', fre: 'fr', fra: 'fr', dut: 'nl', nld: 'nl', gre: 'el', ell: 'el', chi: 'zh', zho: 'zh', cze: 'cs', ces: 'cs', per: 'fa', fas: 'fa', rum: 'ro', ron: 'ro', slo: 'sk', slk: 'sk', alb: 'sq', sqi: 'sq', arm: 'hy', hye: 'hy', baq: 'eu', eus: 'eu', bur: 'my', mya: 'my', geo: 'ka', kat: 'ka', ice: 'is', isl: 'is', mac: 'mk', mkd: 'mk', may: 'ms', msa: 'ms', tib: 'bo', bod: 'bo', wel: 'cy', cym: 'cy', pob: 'pt-BR' };
/** A language's name in English ("eng" → English); nothing for one that isn't said. */
export function language(code) {
  code = (code || '').trim(); if (!code || /^(und|zxx|mis|mul)$/i.test(code)) return '';
  if (!/^[a-z]{2,3}([-_][a-z0-9]+)*$/i.test(code)) return code;
  try { return NAMES?.of(THREE[code.toLowerCase()] || code.replace(/_/g, '-')) || code; } catch { return code; }
}
