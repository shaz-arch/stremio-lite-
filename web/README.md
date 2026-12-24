# Stremonino Web

Modern for a browser: Chrome first, then Safari. Plain pages, nothing to run on a server.

- `src/player/`: plays a film straight from its link. MKV is repackaged and Dolby, DTS and TrueHD sound converted inside the page (mediabunny); the picture is never converted, so a copy has to be in a form the browser shows.
- `src/account/`: the Stremio account, asked straight from the page.
- `src/player-test/`: tries a real film in this browser and says how it went.
- `node tests/cut.mjs <film> <out.mp4>` cuts a film as the page does, to check the pieces with ffmpeg.
- `npm ci && npm test && npm run build` makes `dist/`. `tests/films-server.mjs` stands in for the site that holds films (another origin, redirects, dropped connections).

`main` is published to the `gh-pages` branch by `.github/workflows/web.yml`.
