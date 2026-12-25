import test from 'node:test';
import assert from 'node:assert/strict';
import * as r from '../src/account/rows.js';

const cat = (type, id, name, more = {}) => ({ type, id, name, ...more }), addon = (id, name, catalogs, url = `https://${name.toLowerCase()}.test/stremio/x/manifest.json`) => ({ transportUrl: url, manifest: { id, name, resources: ['catalog'], catalogs } });
const list = r.addonsOf([
  addon('com.linvo.cinemeta', 'Cinemeta', [cat('movie', 'top', 'Popular', { extra: [{ name: 'search' }, { name: 'skip' }] })]), { transportUrl: 'http://127.0.0.1:1/manifest.json', manifest: { id: 'local', catalogs: [cat('movie', 'l', 'Local')] } },
  addon('aiometadata', 'AIOMetadata', [cat('movie', 'n.m', 'Netflix Films'), cat('series', 'n.s', 'Netflix Shows'), cat('movie', 'g.h', 'Genres: Horror'), cat('movie', 'g.w', 'Genres > Old: Western'), cat('movie', 'one', 'UK TV: BBC'), cat('movie', 'need', 'Crime picks', { extra: [{ name: 'genre', isRequired: true }] }), cat('movie', 'find', 'Search', { extra: [{ name: 'search', isRequired: true }] }), cat('movie', 'dir', 'Great Directors'), cat('movie', 'nolan', 'Nolan'), cat('movie', 'gone', 'Hidden')]),
]), filing = { browse: [{ name: 'Netflix', parts: ['n.m|movie', 'n.s|series'], folder: 'Streaming > Combined' }, { name: 'Horror', parts: ['g.h|movie'] }, { name: 'None', parts: ['zz|movie'] }], refile: { 'nolan|movie': 'Directors > Individual' } }, K = (t, id) => `AIOMetadata|${t}|${id}`, hidden = new Set([K('movie', 'gone')]);
const make = (o = {}) => { const d = r.layoutOf(JSON.stringify(o)), e = r.entriesOf(list, hidden, d, filing); return { front: r.frontOf(e, d), tree: r.treeOf(e, d), names: r.frontOf(e, d).map((x) => x.name) }; };

test('Rows filed by themselves: Browse, folders, combined rows', () => {
  const m = make(); assert.deepEqual(m.names, ['Netflix Films', 'Netflix Shows', 'UK TV: BBC', 'Great Directors', 'Netflix', 'Horror']); const at = (p) => r.findIn(m.tree, p)?.rows.map((x) => x.name);
  assert.deepEqual(at('Genres'), ['Horror', 'Crime picks']); assert.deepEqual(at('Genres > Old'), ['Western']); assert.deepEqual(at('Cinemeta'), ['Popular']); assert.deepEqual(at('Directors > Individual'), ['Nolan']); assert.deepEqual(at('Directors'), ['Great Directors']); assert.deepEqual(at('Streaming > Combined'), ['Netflix']);
  assert.equal(r.findIn(m.tree, 'Genres').count, 3); assert.equal(m.front[4].parts.length, 2); assert.equal(m.front[4].catalog.type, 'all'); assert.equal(at('Nowhere'), undefined); assert.deepEqual(list.map((a) => a.name), ['Cinemeta', 'AIOMetadata']);
});
test('Your own arrangement on top', () => {
  const m = make({ folder: { [K('movie', 'dir')]: 'Mine', [K('movie', 'nolan')]: '' }, name: { [K('movie', 'nolan')]: 'Christopher Nolan' }, order: { [r.FRONT]: ['r:' + K('movie', 'nolan'), 'r:Stremonino Browse|all|d:Netflix'], '': ['f:Mine'] }, hidden: ['Cinemeta'], hideBrowse: [K('movie', 'one')], copies: [K('movie', 'g.w')], combos: [{ id: 'x', name: 'Mix', parts: [K('movie', 'gone'), K('movie', 'g.h')], browse: true, index: true }] });
  assert.deepEqual(m.names, ['Christopher Nolan', 'Netflix', 'Netflix Films', 'Netflix Shows', 'Horror', 'Mix', 'Old · Western']); assert.equal(m.tree.folders[0].name, 'Mine'); assert.equal(r.findIn(m.tree, 'Cinemeta'), null); assert.equal(m.front[5].parts.length, 2); assert.deepEqual(r.findIn(m.tree, 'My combined rows').rows.map((x) => x.name), ['Mix']);
  assert.deepEqual(r.findIn(m.tree, 'Mine').rows.map((x) => x.name), ['Great Directors']); assert.ok(r.findIn(m.tree, 'New & Latest') === null); assert.deepEqual(r.placesFor('wes', m.tree, m.front).map((p) => p.where), ['row · Index › Genres › Old', 'row · Browse']); assert.equal(r.placesFor('genres', m.tree, m.front)[0].path, 'Genres'); assert.doesNotThrow(() => r.layoutOf('spoilt'));
});
test('Titles: read, taken in turn, sorted, and search results grouped', () => {
  const m = r.metasOf({ metas: [{ id: 'a', type: 'movie', name: 'The Zoo', releaseInfo: '1999', imdbRating: '7.1' }, { id: 'a', type: 'movie' }, null, { id: 'b', type: 'movie', name: 'Apple', released: '2020-05-01T00:00:00Z', imdbRating: 'N/A', releaseInfo: '2020' }, { id: 'c', type: 'series', name: 'Cat', releaseInfo: '1970' }] }); assert.deepEqual(m.map((x) => x.id), ['a', 'b', 'c']); assert.equal(m[1].rating, ''); assert.equal(m[2].year, '');
  const s = (h) => r.sortMetas(m, h).map((x) => x.id).join(''); assert.deepEqual([s('match'), s('name'), s('newest'), s('oldest'), s('rating')], ['abc', 'bca', 'bac', 'abc', 'abc']); assert.deepEqual(r.inTurn([[{ id: 1 }, { id: 2 }], [{ id: 2 }, { id: 3 }]]).map((x) => x.id), [1, 2, 3]);
  const f = (id, name, type = 'movie', addon = 'A', year = '2000') => ({ meta: { id, name, type, year }, addon, kind: type }), g = r.groupFound([f(1, 'A Heat Wave'), f(2, 'Heat'), f(3, 'Heat', 'series'), f(4, 'Heat Collection', 'movie', 'A', '1990-1999')], 'heat'); assert.deepEqual(g.best.map((x) => x.id), [2, 3, 4]); assert.deepEqual(g.films.map((x) => x.id), [2, 1]); assert.deepEqual(g.collections.map((x) => x.id), [4]);
});
