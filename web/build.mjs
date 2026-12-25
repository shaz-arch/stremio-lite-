// Builds the site into dist/: plain files, nothing to run on a server.
import { build } from 'esbuild';
import { createHash } from 'node:crypto';
import { cp, mkdir, readFile, rm, writeFile } from 'node:fs/promises';

const PAGES = ['watch', 'player-test'];
await rm('dist', { recursive: true, force: true });
await cp('public', 'dist', { recursive: true });
await cp('src/style.css', 'dist/style.css');
await cp('src/player/player.css', 'dist/player.css');
await cp('src/app/app.css', 'dist/app.css');
// How the catalogue files its rows: the apps' own list (core/), so there's one copy of it.
const catalogue = JSON.parse(await readFile('../core/src/main/resources/stremonino-catalogue.json', 'utf8'));
const filing = { name: 'filing', setup(b) { b.onResolve({ filter: /^filing$/ }, () => ({ path: 'filing', namespace: 'filing' })); b.onLoad({ filter: /.*/, namespace: 'filing' }, () => ({ contents: JSON.stringify({ browse: catalogue.browse, refile: catalogue.refile }), loader: 'json' })); } };
await build({ plugins: [filing], entryPoints: ['app', ...PAGES].map((p) => `src/${p}/main.js`), outdir: 'dist', outbase: 'src', splitting: true, chunkNames: 'parts/[hash]', bundle: true, minify: true, format: 'esm', target: ['chrome107', 'firefox115', 'safari16.4'], legalComments: 'linked' });

// Each build's files are asked for by what's in them, so a browser never mixes a new page with an old script it kept.
const mark = async (f) => createHash('sha256').update(await readFile(f)).digest('hex').slice(0, 10);
const css = { 'style.css': await mark('dist/style.css'), 'player.css': await mark('dist/player.css'), 'app.css': await mark('dist/app.css') };
for (const p of PAGES) {
  await mkdir(`dist/${p}`, { recursive: true });
  let page = (await readFile(`src/${p}/index.html`, 'utf8')).replace('src="main.js"', `src="main.js?${await mark(`dist/${p}/main.js`)}"`);
  for (const [f, m] of Object.entries(css)) page = page.replace(`href="../${f}"`, `href="../${f}?${m}"`);
  await writeFile(`dist/${p}/index.html`, page);
}
// The front door is the app.
let door = (await readFile('src/app/index.html', 'utf8')).replace('src="app/main.js"', `src="app/main.js?${await mark('dist/app/main.js')}"`);
for (const [f, m] of Object.entries(css)) door = door.replace(`href="${f}"`, `href="${f}?${m}"`);
await writeFile('dist/index.html', door);
await writeFile('dist/.nojekyll', '');
