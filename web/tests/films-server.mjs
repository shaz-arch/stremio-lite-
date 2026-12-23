// Stands in for the site that holds films: another origin, sends you on to the real place, answers in pieces.
// /go/<file> redirects; /closed/<file> doesn't let web pages in; ?drop=1 cuts each answer after 8 MB.
// /onward/ lets pages in but sends them on to a site that doesn't; /whole/ lets them read all of a file, not a part.
import { createServer } from 'node:http';
import { createReadStream, statSync } from 'node:fs';
import { join, basename } from 'node:path';
export function filmsServer(dir) {
  const seen = { asks: 0, bytes: 0 };
  const server = createServer((q, a) => {
    const u = new URL(q.url, 'http://x'), [, way, name] = u.pathname.split('/'); seen.asks++;
    const open = way === 'closed' || way === 'whole' && q.headers.range ? {} : { 'access-control-allow-origin': '*' };
    if (way === 'go') { a.writeHead(302, { ...open, location: `/file/${name}${u.search}` }); return a.end(); }
    if (way === 'onward') { a.writeHead(302, { ...open, location: `http://localhost:${server.address().port}/closed/${name}` }); return a.end(); }
    if (way === 'missing') { a.writeHead(404, open); return a.end(); }
    let size; const path = join(dir, basename(name || '')); try { size = statSync(path).size; } catch { a.writeHead(404, open); return a.end(); }
    const m = /^bytes=(\d+)-(\d*)$/.exec(q.headers.range || ''), from = m ? +m[1] : 0; let to = m && m[2] ? +m[2] : size - 1;
    a.writeHead(m ? 206 : 200, { ...open, 'content-type': 'application/octet-stream', 'content-length': to - from + 1, ...(m ? { 'content-range': `bytes ${from}-${to}/${size}` } : {}) });
    const s = createReadStream(path, { start: from, end: to }); let sent = 0;
    s.on('data', (d) => { seen.bytes += d.length; sent += d.length; if (u.searchParams.has('drop') && sent > 8 << 20) { s.destroy(); q.socket.destroy(); } });
    s.on('error', () => a.destroy()); a.on('close', () => s.destroy()); s.pipe(a);
  });
  return { server, seen };
}
