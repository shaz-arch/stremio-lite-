// Cuts a film as the page does, into a file: node tests/cut.mjs <film> <out.mp4> [from]. For checking with ffmpeg.
import { createWriteStream } from 'node:fs';
import { ALL_FORMATS, EncodedPacketSink, FilePathSource, Input } from 'mediabunny';
import { Cutter, opening } from '../src/player/pieces.js';
const [, , film, to, from = 0] = process.argv, input = new Input({ formats: ALL_FORMATS, source: new FilePathSource(film) });
const track = await input.getPrimaryVideoTrack(), sink = new EncodedPacketSink(track), first = await sink.getKeyPacket(+from) ?? await sink.getFirstKeyPacket();
const o = await opening(await track.getCodec(), await track.getDecoderConfig(), first), out = createWriteStream(to), cut = new Cutter(o.scale, o.track);
out.write(o.bytes);
for (let p = first; p; p = await sink.getNextPacket(p)) { if (p.timestamp < first.timestamp) continue; const x = cut.add(p); if (x) out.write(x); }
for (const x of cut.rest()) out.write(x);
out.end(); console.log(cut.number, 'pieces from', first.timestamp);
