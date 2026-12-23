// Builds the site into dist/: plain files, nothing to run on a server.
import { build } from 'esbuild';
import { createHash } from 'node:crypto';
import { cp, mkdir, readFile, rm, writeFile } from 'node:fs/promises';

await rm('dist', { recursive: true, force: true });
await mkdir('dist/player-test', { recursive: true });
await build({ entryPoints: ['src/player-test/main.js'], outdir: 'dist/player-test', splitting: true, chunkNames: 'part-[hash]', bundle: true, minify: true, format: 'esm', target: ['chrome107', 'safari16.4'], legalComments: 'linked' });
// Each build's files are asked for by what's in them, so a browser never mixes a new page with an old script it kept.
const mark = async (f) => createHash('sha256').update(await readFile(f)).digest('hex').slice(0, 10);
const page = (await readFile('src/player-test/index.html', 'utf8'))
  .replace('src="main.js"', `src="main.js?${await mark('dist/player-test/main.js')}"`)
  .replace('href="../style.css"', `href="../style.css?${await mark('src/style.css')}"`);
await writeFile('dist/player-test/index.html', page);
await cp('src/style.css', 'dist/style.css');
await cp('public', 'dist', { recursive: true });
// Until the app itself is here, the front door leads to the test.
await writeFile('dist/index.html', '<!doctype html><html lang="en"><meta charset="utf-8"><title>Stremonino Web</title><meta http-equiv="refresh" content="0; url=player-test/"><a href="player-test/">Player test</a></html>\n');
await writeFile('dist/.nojekyll', '');
