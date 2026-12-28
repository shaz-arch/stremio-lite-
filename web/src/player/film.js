// Plays a film straight from its link, inside the page, whatever it's wrapped in.
//
// A browser won't open an MKV with Dolby sound by itself. So the file is read a piece at a time, its picture is
// passed on untouched, its sound is passed on if the browser takes it and converted if it doesn't, and both are
// handed to the browser's own player in the form it likes. Nothing but the piece around where you are is kept.

import {
  ALL_FORMATS, AppendOnlyStreamTarget, AudioSampleSink, AudioSampleSource, EncodedAudioPacketSource,
  EncodedPacketSink, EncodedVideoPacketSource, Input, Mp4OutputFormat, Output, UrlSource,
} from 'mediabunny';
import { toStereo } from './fold.js';
import { Link } from './link.js';
import { Cutter, opening } from './pieces.js';
import { mediaSourceKind, pickSound, pictureName, soundPlan, takes } from './takes.js';

/** Seconds of film kept ready ahead, and behind, of where it plays. Fewer ahead at first: a jump is often one of several. */
const AHEAD = 30, AT_FIRST = 8, BEHIND = 15;
/** How much of the file may be held while it's read (bytes). */
const HELD = 32 << 20;

/** Why a film can't be played here: [code] is 'blocked', 'gone', 'picture', 'sound', 'file' or 'browser'. */
export class FilmError extends Error {
  constructor(code, message) { super(message); this.code = code; }
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

export class Film {
  /** [video]: the page's <video>. [on]: told ('stopped', FilmError) if it can't go on. */
  constructor(video, on = () => {}) {
    this.video = video; this.on = on; this.run = 0; this.closed = false; this.notes = [];
    this.onSeek = () => this.#seeked();
  }

  /** Opens the link and says what's in it, without playing it. */
  async open(url, passing = null) {
    this.link = new Link(url, passing);
    this.input = new Input({
      formats: ALL_FORMATS,
      source: new UrlSource(url, { fetchFn: this.link.fetch, getRetryDelay: this.link.retry, maxCacheSize: HELD, handleUnhandledError: () => {} }),
    });
    const t0 = performance.now();
    try {
      const [picture] = await this.input.getVideoTracks();
      if (!picture) throw new FilmError('file', 'There is no picture in this file.');
      this.picture = { track: picture, codec: await picture.getCodec(), param: await picture.getCodecParameterString(), width: await picture.getDisplayWidth(), height: await picture.getDisplayHeight() };
      this.sounds = [];
      for (const track of await this.input.getAudioTracks()) {
        const codec = await track.getCodec();
        const s = { track, codec, param: codec && await track.getCodecParameterString(), channels: await track.getNumberOfChannels(), lang: await track.getLanguageCode(), name: await track.getName(), flagged: !!(await track.getDisposition().catch(() => null))?.visuallyImpaired };
        s.plan = await soundPlan(s);
        this.sounds.push(s);
      }
      this.length = await this.input.getDurationFromMetadata() ?? await this.input.computeDuration();
      this.sound = pickSound(this.sounds);
      this.kind = (await this.input.getFormat()).name;
    } catch (e) { throw this.#why(e); }
    this.openedIn = (performance.now() - t0) / 1000;
    this.picture.plays = !!this.picture.param && takes(`video/mp4; codecs="${this.picture.param}"`);
    return this;
  }

  /** What went wrong, in terms of the film rather than the machinery. */
  #why(e) {
    if (e instanceof FilmError) return e;
    if (!this.link.answered) {
      if (this.link.status) return new FilmError('gone', `The site holding the film answered ${this.link.status}.`);
      return new FilmError('blocked', 'The site holding the film won\'t let a web page read it, or didn\'t answer.');
    }
    if (this.link.lost) return new FilmError('lost', 'The connection to this copy was lost.');
    return new FilmError('file', 'Couldn\'t read this file: ' + (e && e.message || e));
  }

  /** Gets it ready in the <video> from [from] seconds; the page starts it with video.play(). */
  async load(from = 0) {
    const kind = mediaSourceKind();
    if (!kind) throw new FilmError('browser', 'This browser has no way to be handed a film in pieces.');
    if (!this.picture.plays) throw new FilmError('picture', `This browser can't show ${this.picture.codec ? pictureName(this.picture.codec) : 'this kind of'} pictures. Another copy may play.`);
    this.media = new kind.Source();
    if (kind.managed) this.video.disableRemotePlayback = true; // Safari's kind asks for this
    this.address = URL.createObjectURL(this.media);
    const opened = new Promise((r) => this.media.addEventListener('sourceopen', r, { once: true }));
    this.video.src = this.address;
    await opened;
    if (this.closed) return;
    this.media.duration = this.length;
    this.pictureIn = new Feed(this.media.addSourceBuffer(`video/mp4; codecs="${this.picture.param}"`), this);
    if (this.sound) this.soundIn = new Feed(this.media.addSourceBuffer(this.sound.plan.mime), this);
    this.video.addEventListener('seeking', this.onSeek);
    if (from > 0) this.video.currentTime = from; // its 'seeking' starts the reading
    this.#read(from);
  }

  /** Another of the film's sounds, from where it is. */
  async setSound(i) {
    const s = this.sounds[i];
    if (!s || !s.plan || s === this.sound || !this.soundIn) return;
    const mine = ++this.run;
    await this.#still();
    if (mine !== this.run) return;
    if (s.plan.mime !== this.sound.plan.mime) this.soundIn.buffer.changeType(s.plan.mime);
    this.sound = s;
    this.#read(this.video.currentTime, true);
  }

  #seeked() {
    const at = this.video.currentTime;
    // Already here, both picture and sound: the reading carries on as it was.
    if (this.reading != null && this.pictureIn.has(at) && (!this.soundIn || this.soundIn.has(at))) return;
    if (this.reading != null && Math.abs(this.reading - at) < 0.01) return;
    this.#read(at, true);
  }

  async #still() { for (const o of this.outs || []) if (o.state !== 'finalized' && o.state !== 'finalizing') o.cancel().catch(() => {}); this.outs = []; await Promise.all([this.pictureIn, this.soundIn].filter(Boolean).map((f) => f.still())); }

  /** Reads from [from] on, in place of whatever was being read. */
  async #read(from, clear = false) {
    const mine = ++this.run; this.reading = from; this.began = performance.now();
    const live = () => mine === this.run && !this.closed;
    try {
      await this.#still();
      if (!live()) return;
      if (clear) { await this.pictureIn.empty(); await this.soundIn?.empty(); }
      if (!live()) return;
      const sink = new EncodedPacketSink(this.picture.track);
      const first = await sink.getKeyPacket(from) ?? await sink.getFirstKeyPacket();
      if (!first) throw new FilmError('file', 'Couldn\'t find a place to start from in this film.');
      if (!live()) return;
      const parts = [this.#picture(sink, first, live)];
      if (this.sound) parts.push(this.#sound(Math.max(0, from), live));
      await Promise.all(parts);
      if (live() && this.media.readyState === 'open') {
        await Promise.all([this.pictureIn.last, this.soundIn?.last]);
        if (live()) this.media.endOfStream();
      }
    } catch (e) {
      if (!live()) return;
      this.run++;
      this.on('stopped', this.#why(e));
    }
  }

  #out(feed, live) {
    const out = new Output({
      format: new Mp4OutputFormat({ fastStart: 'fragmented', minimumFragmentDuration: 0.5 }),
      target: new AppendOnlyStreamTarget(new WritableStream({ write: (bytes) => feed.add(bytes, live) })),
    });
    this.outs.push(out);
    return out;
  }

  async #picture(sink, first, live) {
    const decoderConfig = await this.picture.track.getDecoderConfig();
    if (!/^(avc|hevc)$/.test(this.picture.codec) || !decoderConfig?.description) return this.#pictureByLibrary(sink, first, live);
    this.opening ??= await opening(this.picture.codec, decoderConfig, first);
    if (!live()) return;
    this.pictureIn.add(this.opening.bytes, live);
    const cut = new Cutter(this.opening.scale, this.opening.track);
    for (let p = first; p && live(); p = await sink.getNextPacket(p)) {
      // Pictures shown before the one it starts from need ones that were never read.
      if (p.timestamp < first.timestamp || p.timestamp < 0) continue;
      await this.#room(p.timestamp, live);
      if (!live()) return;
      const piece = cut.add(p); if (piece) await this.pictureIn.add(piece, live);
    }
    if (live()) for (const piece of cut.rest()) await this.pictureIn.add(piece, live);
  }

  /** The other kinds of picture (AV1, VP9), which need more doing to them than cutting. */
  async #pictureByLibrary(sink, first, live) {
    const out = this.#out(this.pictureIn, live), to = new EncodedVideoPacketSource(this.picture.codec);
    out.addVideoTrack(to);
    await out.start();
    const config = { decoderConfig: await this.picture.track.getDecoderConfig() };
    let meta = config;
    for (let p = first; p && live(); p = await sink.getNextPacket(p)) {
      // Pictures shown before the one it starts from need ones that were never read.
      if (p.timestamp < first.timestamp || p.timestamp < 0) continue;
      await this.#room(p.timestamp, live);
      if (!live()) return;
      await to.add(p, meta); meta = undefined;
    }
    if (live()) await out.finalize();
  }

  async #sound(from, live) {
    const s = this.sound, out = this.#out(this.soundIn, live);
    // Changing the rate gathers seconds of sound at a time, so only where it's needed (nearly every film is 48,000).
    const rate = await s.track.getSampleRate();
    if (s.plan.how === 'as it is') {
      const to = new EncodedAudioPacketSource(s.codec), sink = new EncodedPacketSink(s.track);
      out.addAudioTrack(to);
      await out.start();
      let meta = { decoderConfig: await s.track.getDecoderConfig() };
      for (let p = await sink.getPacket(from) ?? await sink.getFirstPacket(); p && live(); p = await sink.getNextPacket(p)) {
        if (p.timestamp < 0) continue;
        await this.#room(p.timestamp, live);
        if (!live()) return;
        await to.add(p, meta); meta = undefined;
      }
    } else {
      const to = new AudioSampleSource({ codec: s.plan.to, bitrate: 192_000, ...(rate === 48_000 ? {} : { transform: { sampleRate: 48_000 } }) });
      out.addAudioTrack(to);
      await out.start();
      for await (const sample of new AudioSampleSink(s.track).samples(from)) {
        try {
          if (!live()) return;
          if (sample.timestamp < 0) continue;
          await this.#room(sample.timestamp, live);
          if (!live()) return;
          const two = toStereo(sample);
          try { await to.add(two); } finally { if (two !== sample) two.close(); }
        } finally { sample.close(); }
      }
    }
    if (live()) await out.finalize();
  }

  /** Waits until [at] is no more than [AHEAD] seconds past where it plays. */
  async #room(at, live) { const ahead = () => Math.min(AHEAD, AT_FIRST + (performance.now() - this.began) / 1000);
    while (live() && at > Math.max(this.video.currentTime, this.reading) + ahead()) await sleep(200); }

  /** Seconds ready from where it plays, for both picture and sound. */
  get ready() {
    const at = this.video.currentTime;
    return Math.min(...[this.pictureIn, this.soundIn].filter(Boolean).map((f) => f.until(at) - at));
  }

  close() {
    this.closed = true; this.run++;
    for (const o of this.outs || []) if (o.state !== 'finalized' && o.state !== 'finalizing') o.cancel().catch(() => {});
    this.video.removeEventListener('seeking', this.onSeek);
    this.input?.dispose(); this.link?.drop();
    if (this.address) { this.video.removeAttribute('src'); this.video.load(); URL.revokeObjectURL(this.address); }
  }
}

/** One of the browser's two intakes (picture, sound): takes pieces one at a time, and lets go of what's been watched. */
class Feed {
  constructor(buffer, film) { this.buffer = buffer; this.film = film; this.last = Promise.resolve(); }

  #turn(work) { const next = this.last.then(work); this.last = next.catch(() => {}); return next; }

  #done() { return this.buffer.updating ? new Promise((r) => this.buffer.addEventListener('updateend', r, { once: true })) : Promise.resolve(); }

  add(bytes, live) {
    return this.#turn(async () => {
      for (;;) {
        if (!live()) return;
        await this.#done();
        const { video } = this.film;
        if (video.error) throw new FilmError('picture', 'The browser gave up on this film' + (video.error.message ? ': ' + video.error.message : '.'));
        await this.#forget(BEHIND);
        try { this.buffer.appendBuffer(bytes); await this.#done(); return; } catch (e) {
          if (e.name !== 'QuotaExceededError') throw e;
          // Full: let go of more of what's gone by, and wait for some to be watched.
          await this.#forget(2); await sleep(500);
        }
      }
    });
  }

  async #forget(behind) {
    const b = this.buffer.buffered, to = this.film.video.currentTime - behind;
    if (b.length && to - b.start(0) > 5) { this.buffer.remove(b.start(0), to); await this.#done(); }
  }

  /** Whatever was part-way in is dropped, ready for a new start. */
  still() { return this.#turn(async () => { await this.#done(); if (this.film.media.readyState === 'open') this.buffer.abort(); }); }

  empty() { return this.#turn(async () => { if (this.buffer.buffered.length) { this.buffer.remove(0, Infinity); await this.#done(); } }); }

  until(at) { const b = this.buffer.buffered; for (let i = 0; i < b.length; i++) if (b.start(i) <= at + 0.1 && b.end(i) > at) return b.end(i); return at; }
  has(at) { return this.until(at) > at + 0.2; }
}
