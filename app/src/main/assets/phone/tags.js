"use strict";
/**
 * Reads a song's names and length from its file, on the phone, without sending the file (Upload songs, phase 7).
 * Only small parts of each file are read: the tags at the start, and what says how long it is.
 *
 * SongTags.read(file) gives { title, artist, id, seconds }; anything the file doesn't say is null. [id] is the song
 * list's id, which the companion writes into the tablet copies it makes. MP3, FLAC, M4A, Ogg Vorbis, Opus and WAV.
 */
const SongTags = (() => {
  const BLOCK = 64 * 1024;
  const MAX_TEXT = 64 * 1024;       // a text longer than this isn't a song's name
  const MAX_COMMENTS = 4 << 20;     // an Ogg file's tags with a cover picture in them

  /** Reads [length] bytes at [at] (fewer at the end of the file), a block at a time. */
  function reader(file) {
    let start = 0;
    let block = new Uint8Array(0);
    return async (at, length) => {
      if (at >= file.size || length <= 0) return new Uint8Array(0);
      if (at < start || at + length > start + block.length) {
        start = at;
        block = new Uint8Array(await file.slice(at, Math.min(file.size, at + Math.max(length, BLOCK))).arrayBuffer());
      }
      return block.subarray(at - start, Math.min(block.length, at - start + length));
    };
  }

  const latin = (b, from = 0, to = b.length) => { let s = ""; for (let i = from; i < to && i < b.length; i++) s += String.fromCharCode(b[i]); return s; };
  const be = (b, at, n) => { let v = 0; for (let i = 0; i < n; i++) v = v * 256 + b[at + i]; return v; };
  const le = (b, at, n) => { let v = 0; for (let i = n - 1; i >= 0; i--) v = v * 256 + b[at + i]; return v; };
  const synchsafe = (b, at) => (b[at] & 0x7f) * 0x200000 + (b[at + 1] & 0x7f) * 0x4000 + (b[at + 2] & 0x7f) * 0x80 + (b[at + 3] & 0x7f);
  const decode = (bytes, charset) => new TextDecoder(charset).decode(bytes);
  const tidy = (text) => (text || "").trim() || null;

  // ------------------------------------------------------------ MP3

  /** ID3's texts: a byte for the encoding, then one or more texts with a zero between them. */
  function id3Texts(data) {
    const charset = ["windows-1252", "utf-16", "utf-16be", "utf-8"][data[0]];
    if (!charset) return [];
    const body = data.subarray(1);
    if (data[0] !== 1) return decode(body, charset).split("\0");
    // UTF-16: each text has its own byte order mark, so they're read one by one.
    const texts = [];
    let from = 0;
    for (let i = 0; i + 1 <= body.length; i += 2) {
      const end = i + 1 >= body.length;
      if (!end && (body[i] || body[i + 1])) continue;
      const part = body.subarray(from, i);
      texts.push(part[0] === 0xfe && part[1] === 0xff ? decode(part.subarray(2), "utf-16be") : decode(part, "utf-16le"));
      from = i + 2;
      if (end) break;
    }
    if (from < body.length - 1) {
      const part = body.subarray(from);
      texts.push(part[0] === 0xfe && part[1] === 0xff ? decode(part.subarray(2), "utf-16be") : decode(part, "utf-16le"));
    }
    return texts.map((t) => t.replace(/^\uFEFF/, ""));
  }

  /** Takes out the zeros ID3 can put after 0xFF, so players don't mistake a tag for music. */
  function withoutPadding(b) {
    const out = new Uint8Array(b.length);
    let n = 0;
    for (let i = 0; i < b.length; i++) {
      out[n++] = b[i];
      if (b[i] === 0xff && b[i + 1] === 0) i++;
    }
    return out.subarray(0, n);
  }

  /** The ID3v2 tag at [at]: fills in [found] and gives where the music starts. */
  async function id3v2(read, at, found) {
    const head = await read(at, 10);
    if (head.length < 10 || latin(head, 0, 3) !== "ID3") return at;
    const version = head[3];
    const flags = head[5];
    const end = at + 10 + synchsafe(head, 6);
    const after = end + (version === 4 && flags & 0x10 ? 10 : 0);
    if (version < 2 || version > 4) return after;
    let bytes = read;
    let pos = at + 10;
    let stop = end;
    if (flags & 0x80 && version < 4) {
      // The whole tag has them: read it all (covers included) and take them out.
      const plain = withoutPadding(await read(pos, end - pos));
      const base = pos;
      bytes = async (p, n) => plain.subarray(p - base, p - base + n);
      stop = base + plain.length;
    }
    if (flags & 0x40 && version > 2) {
      const size = await bytes(pos, 4);
      pos += version === 4 ? synchsafe(size, 0) : 4 + be(size, 0, 4);
    }
    const header = version === 2 ? 6 : 10;
    const wanted = version === 2 ? { TT2: "title", TP1: "artist", TXX: "own" } : { TIT2: "title", TPE1: "artist", TXXX: "own" };
    const isName = (b) => (version === 2 ? /^[A-Z][A-Z0-9]{2}$/ : /^[A-Z][A-Z0-9]{3}$/).test(latin(b, 0, version === 2 ? 3 : 4));
    while (pos + header < stop) {
      const frame = await bytes(pos, header);
      if (frame.length < header || !isName(frame)) break;
      const name = latin(frame, 0, version === 2 ? 3 : 4);
      let size = version === 2 ? be(frame, 3, 3) : version === 3 ? be(frame, 4, 4) : synchsafe(frame, 4);
      if (version === 4 && size > 127) {
        // Some programs write 2.4 tags with 2.3's sizes: believe whichever leads to another frame.
        const plain = be(frame, 4, 4);
        const leads = async (n) => { const next = await bytes(pos + header + n, 4); return pos + header + n >= stop || next[0] === 0 || isName(next); };
        if (plain !== size && !(await leads(size)) && (await leads(plain))) size = plain;
      }
      const kind = wanted[name];
      if (kind && size > 1 && size <= MAX_TEXT && pos + header + size <= stop) {
        let data = await bytes(pos + header, size);
        if (version === 4) {
          if (frame[9] & 0x01) data = data.subarray(4);
          if (frame[9] & 0x02 || flags & 0x80) data = withoutPadding(data);
        }
        const texts = frame[9] & 0x0c && version === 4 ? [] : id3Texts(data);
        if (kind === "own") {
          if (texts[0] === "MUSICPLAYER_SONG_ID") found.id = tidy(texts[1]);
        } else if (!found[kind]) {
          found[kind] = tidy(texts[0]);
        }
      }
      pos += header + size;
    }
    return after;
  }

  const RATES = { 3: [44100, 48000, 32000], 2: [22050, 24000, 16000], 0: [11025, 12000, 8000] };
  const KBPS = {
    "1,1": [32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448],
    "1,2": [32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384],
    "1,3": [32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320],
    "2,1": [32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256],
    "2,2": [8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160],
    "2,3": [8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160],
  };

  /** An MP3 frame's header at [at] in [b], or null. */
  function mp3Frame(b, at) {
    if (at + 4 > b.length || b[at] !== 0xff || (b[at + 1] & 0xe0) !== 0xe0) return null;
    const version = (b[at + 1] >> 3) & 3;
    const layer = 4 - ((b[at + 1] >> 1) & 3);
    const kbps = (KBPS[(version === 3 ? 1 : 2) + "," + layer] || [])[(b[at + 2] >> 4) - 1];
    const rate = (RATES[version] || [])[(b[at + 2] >> 2) & 3];
    if (!kbps || !rate) return null;
    const padding = (b[at + 2] >> 1) & 1;
    const samples = layer === 1 ? 384 : layer === 2 || version === 3 ? 1152 : 576;
    const size = layer === 1 ? (Math.floor((12000 * kbps) / rate) + padding) * 4 : Math.floor(((samples / 8) * 1000 * kbps) / rate) + padding;
    return { kbps, rate, samples, size, side: version === 3 ? ((b[at + 3] >> 6) === 3 ? 17 : 32) : ((b[at + 3] >> 6) === 3 ? 9 : 17) };
  }

  /** From the count most MP3s have in their first frame, or the size when every frame has the same bit rate; else null. */
  async function mp3Seconds(read, from, end) {
    const b = await read(from, BLOCK);
    for (let at = 0; at < b.length - 4; at++) {
      const first = mp3Frame(b, at);
      if (!first || !mp3Frame(b, at + first.size)) continue;
      const xing = at + 4 + first.side;
      const word = latin(b, xing, xing + 4);
      if ((word === "Xing" || word === "Info") && b[xing + 7] & 1) return (be(b, xing + 8, 4) * first.samples) / first.rate;
      if (latin(b, at + 36, at + 40) === "VBRI") return (be(b, at + 50, 4) * first.samples) / first.rate;
      let steady = true;
      for (let p = at + first.size, f = mp3Frame(b, p); f; p += f.size, f = mp3Frame(b, p)) if (f.kbps !== first.kbps) { steady = false; break; }
      return steady ? ((end - from - at) * 8) / (first.kbps * 1000) : null;
    }
    return null;
  }

  async function mp3(file, read, found) {
    let at = 0;
    for (let i = 0; i < 4; i++) {
      const next = await id3v2(read, at, found);
      if (next === at) break;
      at = next;
    }
    const last = await reader(file)(Math.max(0, file.size - 128), 128);
    const old = latin(last, 0, 3) === "TAG";
    if (old) {
      const text = (from) => tidy(decode(last.subarray(from, from + 30), "windows-1252").split("\0")[0]);
      found.title = found.title || text(3);
      found.artist = found.artist || text(33);
    }
    found.seconds = await mp3Seconds(read, at, file.size - (old ? 128 : 0));
  }

  // ------------------------------------------------------------ FLAC, Ogg Vorbis and Opus ("Vorbis comments")

  function comments(b, found) {
    let at = 4 + le(b, 0, 4);
    const count = le(b, at, 4);
    at += 4;
    for (let i = 0; i < count && at + 4 <= b.length; i++) {
      const length = le(b, at, 4);
      at += 4;
      if (length <= MAX_TEXT && at + length <= b.length) {
        const line = decode(b.subarray(at, at + length), "utf-8");
        const name = line.slice(0, line.indexOf("=")).toUpperCase();
        const text = tidy(line.slice(line.indexOf("=") + 1));
        if (name === "TITLE" && !found.title) found.title = text;
        if (name === "ARTIST" && !found.artist) found.artist = text;
      }
      at += length;
    }
  }

  async function flac(read, start, found) {
    let at = start + 4;
    while (true) {
      const head = await read(at, 4);
      if (head.length < 4) return;
      const type = head[0] & 0x7f;
      const length = be(head, 1, 3);
      if (type === 0) {
        const info = await read(at + 4, 18);
        const rate = be(info, 10, 3) >> 4;
        const samples = (info[13] & 0x0f) * 2 ** 32 + be(info, 14, 4);
        if (rate && samples) found.seconds = samples / rate;
      } else if (type === 4) {
        comments(await read(at + 4, length), found);
        return;
      }
      if (head[0] & 0x80) return;
      at += 4 + length;
    }
  }

  async function ogg(file, read, found) {
    // The first packet says what's inside, the second has the tags; a packet can go on over several pages.
    const packets = [];
    let parts = [];
    let size = 0;
    let serial = null;
    let at = 0;
    while (packets.length < 2 && size < MAX_COMMENTS) {
      const head = await read(at, 27);
      if (latin(head, 0, 4) !== "OggS") break;
      const table = Uint8Array.from(await read(at + 27, head[26]));
      const own = serial === null || serial === le(head, 14, 4);
      if (serial === null) serial = le(head, 14, 4);
      let pos = at + 27 + table.length;
      for (const n of table) {
        if (own && packets.length < 2) {
          parts.push(Uint8Array.from(await read(pos, n)));
          size += n;
          if (n < 255) { packets.push(joined(parts)); parts = []; }
        }
        pos += n;
      }
      at = pos;
    }
    if (packets.length < 2 && parts.length) packets.push(joined(parts)); // a huge picture: the names usually come first
    const [first, second] = packets;
    if (!first || !second) return;
    let rate = 0;
    let skip = 0;
    if (latin(first, 1, 7) === "vorbis") {
      rate = le(first, 12, 4);
      comments(second.subarray(7), found);
    } else if (latin(first, 0, 8) === "OpusHead") {
      rate = 48000;
      skip = le(first, 10, 2);
      comments(second.subarray(8), found);
    }
    // The last page says how many samples there were.
    const tail = await reader(file)(Math.max(0, file.size - BLOCK), BLOCK);
    for (let i = tail.length - 27; rate && i >= 0; i--) {
      if (tail[i] !== 0x4f || latin(tail, i, i + 4) !== "OggS" || le(tail, i + 14, 4) !== serial) continue;
      found.seconds = (le(tail, i + 6, 8) - skip) / rate;
      break;
    }
  }

  function joined(parts) {
    const all = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
    let at = 0;
    for (const p of parts) { all.set(p, at); at += p.length; }
    return all;
  }

  // ------------------------------------------------------------ M4A

  /** The boxes between [from] and [to]: calls [visit] with each one's name and where its content is. */
  async function boxes(read, from, to, visit) {
    for (let at = from; at + 8 <= to; ) {
      const head = await read(at, 16);
      if (head.length < 8) return;
      let size = be(head, 0, 4);
      let inside = 8;
      if (size === 1) { size = be(head, 8, 8); inside = 16; }
      if (size === 0) size = to - at;
      if (size < inside) return;
      if ((await visit(latin(head, 4, 8), at + inside, Math.min(to, at + size))) === false) return;
      at += size;
    }
  }

  async function m4a(file, read, found) {
    await boxes(read, 0, file.size, async (name, from, to) => {
      if (name !== "moov") return true;
      await boxes(read, from, to, async (inner, a, z) => {
        if (inner === "mvhd") {
          const b = await read(a, 32);
          const long = b[0] === 1;
          const scale = be(b, long ? 20 : 12, 4);
          const length = long ? be(b, 24, 8) : be(b, 16, 4);
          if (scale && length) found.seconds = length / scale;
        } else if (inner === "udta") {
          await boxes(read, a, z, async (meta, c, d) => {
            if (meta !== "meta") return;
            const plain = latin(await read(c + 4, 4)) === "hdlr"; // QuickTime's has no version in front
            await boxes(read, plain ? c : c + 4, d, async (list, e, f) => {
              if (list !== "ilst") return;
              await boxes(read, e, f, async (item, g, h) => {
                const kind = item === "\u00a9nam" ? "title" : item === "\u00a9ART" ? "artist" : null;
                if (!kind || h - g > MAX_TEXT) return;
                await boxes(read, g, h, async (data, i, j) => { if (data === "data" && !found[kind]) found[kind] = tidy(decode(await read(i + 8, j - i - 8), "utf-8")); });
              });
            });
          });
        }
      });
      return false;
    });
  }

  // ------------------------------------------------------------ WAV: only its length, as its names are hardly ever there

  async function wav(file, read, found) {
    let rate = 0;
    for (let at = 12; at + 8 <= file.size; ) {
      const head = await read(at, 8);
      const name = latin(head, 0, 4);
      const size = le(head, 4, 4);
      if (name === "fmt ") rate = le(await read(at + 8, 16), 8, 4);
      if (name === "data") {
        if (rate) found.seconds = Math.min(size, file.size - at - 8) / rate;
        return;
      }
      at += 8 + size + (size & 1);
    }
  }

  async function read(file) {
    const found = { title: null, artist: null, id: null, seconds: null };
    const bytes = reader(file);
    try {
      const head = await bytes(0, 12);
      const word = latin(head, 0, 4);
      if (word === "fLaC") await flac(bytes, 0, found);
      else if (word === "OggS") await ogg(file, bytes, found);
      else if (word === "RIFF") await wav(file, bytes, found);
      else if (latin(head, 4, 8) === "ftyp") await m4a(file, bytes, found);
      else if (latin(head, 0, 3) === "ID3" && latin(await bytes(10 + synchsafe(head, 6), 4)) === "fLaC") await flac(bytes, 10 + synchsafe(head, 6), found);
      else await mp3(file, bytes, found);
    } catch (e) {
      if (e && e.name === "NotReadableError") throw e; // the phone won't let the page read the file any more
      // A damaged file: whatever was found so far.
    }
    found.seconds = found.seconds > 0 && Number.isFinite(found.seconds) ? Math.round(found.seconds) : null;
    return found;
  }

  return { read };
})();
if (typeof module !== "undefined") module.exports = SongTags;
