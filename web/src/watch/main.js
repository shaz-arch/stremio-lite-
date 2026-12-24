// This was the player's page until the app was here; it's kept for testing at ?plain.
if (!location.search.includes('plain')) location.replace('../');

import { finder } from '../find/finder.js';
import { play } from '../player/screen.js';
import { sitting } from './sitting.js';

const $ = (id) => document.getElementById(id);

const find = finder($('finder'), { advice: 'The copies at the top suit most browsers best.', picked: async (url, what) => {
  const got = await play(sitting(what.title, what.id, what.copy)); await got.saving; find.refresh();
} });
$('linkForm').onsubmit = (e) => { e.preventDefault(); const u = $('link').value.trim(); if (/^https?:/.test(u)) play({ url: u, title: 'Your link' }); };
