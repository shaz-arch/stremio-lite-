// Where a page is let in, and where it's turned away: the same link asked in the different ways a player could.

const host = (u) => { try { return new URL(u).hostname; } catch { return ''; } };

async function asked(url, init = {}) {
  const stop = new AbortController(), late = setTimeout(() => stop.abort(), 20_000);
  try { const r = await fetch(url, { credentials: 'omit', signal: stop.signal, ...init }); return { ok: r.ok, status: r.status, type: r.type, at: host(r.url) }; }
  catch (e) { return { ok: false, status: 0, late: e.name === 'AbortError' }; } finally { clearTimeout(late); stop.abort(); }
}

/** { from, at, part, whole, sentOn, there }: which site has the link and where it led, and what a page may read of it. */
export async function reach(url) {
  const part = await asked(url, { headers: { Range: 'bytes=0-' } });
  const whole = part.ok ? null : await asked(url);
  const out = { from: host(url), at: part.at || whole?.at || '', part, whole, sentOn: null, there: null };
  if (part.ok || whole.ok) return out;
  // Neither can be read. Does the link lead on to another site, and is there an answer at all?
  out.sentOn = (await asked(url, { redirect: 'manual' })).type === 'opaqueredirect';
  out.there = (await asked(url, { mode: 'no-cors' })).type === 'opaque';
  return out;
}

export function reachSays(r) {
  const to = r.at && r.at !== r.from ? ` → ${r.at}` : '';
  if (r.part.ok) return `${r.from}${to}: a page can read it${r.part.status === 206 ? ', in parts' : ', but only from the start'}`;
  if (r.whole.ok) return `${r.from}${to}: a page can read the whole file but not a part of it`;
  if (r.part.status || r.whole.status) return `${r.from}${to}: answered ${r.part.status || r.whole.status}`;
  if (!r.there) return `${r.from}: no answer`;
  return `${r.from}: it answers, but ${r.sentOn ? 'the site it sends you on to won\'t let a page read it' : 'won\'t let a page read it'}`;
}

/** A few copies that stand for the rest: two from each add-on and site, leaving out any that would start a download. */
export function sample(copies, most = 8) {
  const seen = new Map();
  return copies.filter((c) => {
    if (/⏳|⬇|uncached|\bdownload\b/i.test([c.s.name, c.s.title, c.s.description].join(' '))) return false;
    const k = `${c.from}|${host(c.s.url)}|${c.head.includes('4K')}`, n = seen.get(k) || 0; seen.set(k, n + 1); return n < 2;
  }).slice(0, most);
}
