// Reads the link, following it to where the file really is once rather than for every piece.

/** How long a connection that was put down is kept in case the reading carries on from there. */
const KEEP = 10_000;
/** How far on the reading may pick up on the same connection, passing over what's between (bytes). */
const SKIP = 1 << 20;

export class Link {
  /** [passing]: shown every byte as it arrives, with where in the file it's from. */
  constructor(url, passing = null) { this.passing = passing; this.url = url; this.at = url; this.bytes = 0; this.asks = 0; this.drops = 0; this.answered = false; this.status = 0; this.kept = null; this.total = 0; /** Its connection has dropped and is being tried again. */ this.lost = false; }

  async #ask(headers) {
    const go = () => fetch(this.at, { headers, credentials: 'omit' });
    this.asks++; const at = this.at;
    let r = await go().catch((e) => { if (at === this.url) throw e; return null; });
    // Where it led has run out (a refusal there often reaches a page only as "network error"): ask the link itself again.
    if (at !== this.url && (!r || (!r.ok && r.status !== 416))) { r?.body?.cancel().catch(() => {}); this.at = this.url; r = await go(); }
    return r;
  }

  /** For the library: as fetch(), but a reading that carries on where the last left off does so on the same connection. */
  fetch = async (_ignored, init = {}) => {
    const headers = new Headers(init.headers), from = Number(/^bytes=(\d+)-/.exec(headers.get('range') || '')?.[1] ?? 0);
    init.signal?.throwIfAborted();
    const k = this.kept;
    if (k && headers.has('range') && from >= k.at && from - k.at <= SKIP) { this.#unkeep(); return this.#hand(k, from, init.signal); }
    this.drop();
    const r = await this.#ask(headers);
    this.status = r.status;
    if (init.signal?.aborted) { r.body?.cancel().catch(() => {}); init.signal.throwIfAborted(); }
    if (!r.ok || !r.body) return r;
    this.answered = true;
    if (r.redirected && r.url) this.at = r.url;
    const c = { reader: r.body.getReader(), at: r.status === 206 ? from : 0, status: r.status, headers: r.headers, total: Number(/\/(\d+)$/.exec(r.headers.get('content-range') || '')?.[1]) || (Number(r.headers.get('content-length')) || 0) + (r.status === 206 ? from : 0), parted: r.status === 206 };
    this.total ||= c.total; return this.#hand(c, from, init.signal);
  };

  #hand(c, from, signal) {
    const link = this; let over = false;
    // Put down, not hung up: it may be wanted again in a moment.
    const put = () => { if (over) return; over = true; link.drop(); if (!c.parted) { c.reader.cancel().catch(() => {}); return; } link.kept = c; c.timer = setTimeout(() => { if (link.kept === c) link.drop(); }, KEEP); };
    const body = new ReadableStream({
      async pull(to) {
        try {
          for (;;) {
            // One read at a time on a connection: if it was put down in the middle of one, that one is what comes next.
            c.next ??= c.reader.read(); const { done, value } = await c.next; if (over) return; c.next = null;
            if (done) { over = true; return to.close(); }
            link.lost = false; link.bytes += value.byteLength; const start = c.at; c.at += value.byteLength; link.passing?.(start, value);
            if (c.at <= from) continue;
            return to.enqueue(start < from ? value.subarray(from - start) : value);
          }
        } catch (e) { if (!over) { over = true; to.error(e); } }
      },
      cancel: put,
    }, { highWaterMark: 0 });
    signal?.addEventListener('abort', put, { once: true });
    const headers = new Headers(c.headers);
    if (c.parted && c.total) { headers.set('content-range', `bytes ${from}-${c.total - 1}/${c.total}`); headers.set('content-length', String(c.total - from)); }
    return new Response(body, { status: c.status, headers });
  }

  /** Just these bytes, on a connection of their own: for the small pictures. */
  async bit(from, length, signal) {
    for (let go = 0; ; go++) {
      const at = go ? this.url : this.at, r = await fetch(at, { headers: { range: `bytes=${from}-${from + length - 1}` }, credentials: 'omit', signal: AbortSignal.any ? AbortSignal.any([signal, AbortSignal.timeout(20_000)]) : signal }).catch((e) => { if (at === this.url || signal.aborted) throw e; return null; });
      if (!r) continue;
      if (r.status === 206) { this.total ||= Number(/\/(\d+)$/.exec(r.headers.get('content-range') || '')?.[1]) || 0; return new Uint8Array(await r.arrayBuffer()); }
      r.body?.cancel().catch(() => {}); if (go || this.at === this.url) throw new Error(`the site answered ${r.status} for a part of the file`);
    }
  }
  /** How long the file is (bytes), 0 if it isn't said. */
  async size() { return this.total; }

  #unkeep() { clearTimeout(this.kept?.timer); this.kept = null; }
  drop() { const k = this.kept; if (!k) return; this.#unkeep(); k.next?.catch(() => {}); k.reader.cancel().catch(() => {}); }

  /** A dropped connection is tried again, waiting longer each time; one that never answered isn't. */
  retry = (before) => { if (!this.answered || before >= 6) return null; this.drops++; this.lost = true; return Math.min(8, 0.5 * 2 ** before); };
}
