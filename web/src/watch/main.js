import { subtitles } from '../account/stremio.js';
import { finder } from '../find/finder.js';
import { play } from '../player/screen.js';
import { clock } from '../player/words.js';

const $ = (id) => document.getElementById(id);
/** Where each was left, until the page is closed; the account keeps it once the title pages are here. */
const left = new Map();

async function watch(url, what) {
  const got = await play({
    url, title: what?.name || 'Your link', id: what?.id || '', type: what?.type || '', from: left.get(what?.id || url) || 0, another: !!what,
    subtitles: what && ((found, trouble) => subtitles(what.type, what.id, (name, list, error) => { if (list.length) found(list); if (error) trouble(`${name} ${error}`); }).then(() => found([])).catch((e) => trouble(e.message))),
  });
  if (got.length && got.at > 10 && got.at < got.length * 0.95) { left.set(what?.id || url, got.at); $('intro').textContent = `${what?.name || 'Your link'}: left at ${clock(got.at)}. It carries on from there while this page is open.`; }
}

finder($('finder'), { picked: watch, advice: 'The copies at the top suit most browsers best.' });
$('linkForm').onsubmit = (e) => { e.preventDefault(); const u = $('link').value.trim(); if (/^https?:/.test(u)) watch(u); };
