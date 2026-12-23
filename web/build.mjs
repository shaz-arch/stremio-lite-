// Builds the site into dist/: plain files, nothing to run on a server.
import { build } from 'esbuild';
import { cp, mkdir, rm, writeFile } from 'node:fs/promises';

await rm('dist', { recursive: true, force: true });
await mkdir('dist/player-test', { recursive: true });
await build({ entryPoints: ['src/player-test/main.js'], outdir: 'dist/player-test', splitting: true, chunkNames: 'part-[hash]', bundle: true, minify: true, format: 'esm', target: ['chrome107', 'safari16.4'], legalComments: 'linked' });
await cp('src/player-test/index.html', 'dist/player-test/index.html');
await cp('src/style.css', 'dist/style.css');
await cp('public', 'dist', { recursive: true });
// Until the app itself is here, the front door leads to the test.
await writeFile('dist/index.html', '<!doctype html><html lang="en"><meta charset="utf-8"><title>Stremonino Web</title><meta http-equiv="refresh" content="0; url=player-test/"><a href="player-test/">Player test</a></html>\n');
await writeFile('dist/.nojekyll', '');
