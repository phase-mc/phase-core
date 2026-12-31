// Ровно столько MP4, сколько нужно клипам мода: достать закодированные кадры и собрать новый файл.
// Кадры в клипах идут по порядку (без `ctts`), по одной дорожке картинки и звука.

export interface Sample {
  offset: number;
  size: number;
  /** Длительность в единицах дорожки. */
  duration: number;
  /** С этого кадра плеер может начать. */
  key: boolean;
}

export interface Track {
  kind: "vide" | "soun";
  scale: number;
  width: number;
  height: number;
  /** Блок `stsd` целиком: по нему декодер понимает кадры. */
  description: Uint8Array;
  samples: Sample[];
}

/** Кадр для записи: сами байты вместо места в файле. */
export interface Frame {
  data: Uint8Array;
  duration: number;
  key: boolean;
}

export interface NewTrack {
  kind: "vide" | "soun";
  scale: number;
  width: number;
  height: number;
  description: Uint8Array;
  frames: Frame[];
}

const MOVIE_SCALE = 1000;
const bad = (why: string) => new Error(`mp4: ${why}`);

// ---- чтение

class Box {
  readonly view: DataView;
  constructor(readonly bytes: Uint8Array) {
    this.view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  }
  u32(at: number): number {
    return this.view.getUint32(at);
  }
  /** Вложенные блоки этого типа, без заголовков. */
  all(kind: string): Box[] {
    const out: Box[] = [];
    let at = 0;
    while (at + 8 <= this.bytes.length) {
      let size = this.u32(at);
      let head = 8;
      if (size === 1) {
        if (at + 16 > this.bytes.length) break;
        size = this.u32(at + 8) * 2 ** 32 + this.u32(at + 12);
        head = 16;
      } else if (size === 0) size = this.bytes.length - at;
      if (size < head || at + size > this.bytes.length) throw bad("box size");
      if (text(this.bytes, at + 4) === kind) out.push(new Box(this.bytes.subarray(at + head, at + size)));
      at += size;
    }
    return out;
  }
  one(kind: string): Box {
    const found = this.all(kind)[0];
    if (!found) throw bad(`no ${kind}`);
    return found;
  }
}

const text = (b: Uint8Array, at: number) => String.fromCharCode(b[at], b[at + 1], b[at + 2], b[at + 3]);

/** Дорожки файла. Порченый или чужой файл — ошибка. */
export function readTracks(file: Uint8Array): { video: Track; sound: Track | null } {
  try {
    const tracks = new Box(file).one("moov").all("trak").map((t) => readTrack(t, file.length));
    const video = tracks.find((t) => t?.kind === "vide");
    if (!video) throw bad("no video");
    return { video, sound: tracks.find((t) => t?.kind === "soun") ?? null };
  } catch (e) {
    throw e instanceof RangeError ? bad("broken") : e;
  }
}

function readTrack(trak: Box, length: number): Track | null {
  const media = trak.one("mdia");
  const kind = text(media.one("hdlr").bytes, 8);
  if (kind !== "vide" && kind !== "soun") return null;
  const head = media.one("mdhd");
  const scale = head.u32(head.bytes[0] === 1 ? 20 : 12);
  if (!scale) throw bad("scale");
  const place = trak.one("tkhd");
  const table = media.one("minf").one("stbl");
  if (table.all("ctts").length) throw bad("reordered frames");

  const sizes = table.one("stsz");
  const same = sizes.u32(4);
  const count = sizes.u32(8);
  if (count > length) throw bad("frame count");
  const samples: Sample[] = [];
  for (let i = 0; i < count; i++) samples.push({ offset: 0, size: same || sizes.u32(12 + i * 4), duration: 0, key: true });

  const times = table.one("stts");
  for (let i = 0, n = 0; i < times.u32(4) && n < count; i++) {
    const to = Math.min(count, n + times.u32(8 + i * 8));
    for (; n < to; n++) samples[n].duration = times.u32(12 + i * 8);
  }
  const keys = table.all("stss")[0];
  if (keys) {
    for (const s of samples) s.key = false;
    for (let i = 0; i < keys.u32(4); i++) {
      const s = samples[keys.u32(8 + i * 4) - 1];
      if (s) s.key = true;
    }
  }

  const long = table.all("co64")[0];
  const offsets = long ?? table.one("stco");
  const runs = table.one("stsc");
  let n = 0;
  let run = 0;
  for (let chunk = 0; chunk < offsets.u32(4) && n < count; chunk++) {
    while (run + 1 < runs.u32(4) && runs.u32(8 + (run + 1) * 12) <= chunk + 1) run++;
    let at = long ? offsets.u32(8 + chunk * 8) * 2 ** 32 + offsets.u32(12 + chunk * 8) : offsets.u32(8 + chunk * 4);
    for (let i = runs.u32(8 + run * 12 + 4); i > 0 && n < count; i--, n++) {
      samples[n].offset = at;
      at += samples[n].size;
      if (at > length) throw bad("frame outside the file");
    }
  }
  if (n !== count) throw bad("missing frames");
  return {
    kind,
    scale,
    width: place.u32(place.bytes.length - 8) >>> 16,
    height: place.u32(place.bytes.length - 4) >>> 16,
    description: box("stsd", table.one("stsd").bytes),
    samples,
  };
}

/** Настройка H.264 для WebCodecs: строка кодека и `avcC`. */
export function avcConfig(track: Track): { codec: string; description: Uint8Array } {
  // stsd: 8 байт счётчика, затем запись avc1: 8 байт заголовка и 78 байт полей до вложенных блоков.
  const entry = track.description.subarray(16);
  if (text(entry, 4) !== "avc1") throw bad("not H.264");
  const avcC = new Box(entry.subarray(86, new Box(entry).u32(0))).one("avcC").bytes;
  const hex = [avcC[1], avcC[2], avcC[3]].map((b) => b.toString(16).padStart(2, "0")).join("");
  return { codec: `avc1.${hex}`, description: avcC };
}

// ---- запись

/** `stsd` для H.264 по `avcC`, который отдал кодировщик. */
export function avcDescription(avcC: Uint8Array, width: number, height: number): Uint8Array {
  const fields = new Uint8Array(78);
  const v = new DataView(fields.buffer);
  v.setUint16(6, 1);
  v.setUint16(24, width);
  v.setUint16(26, height);
  v.setUint32(28, 0x480000);
  v.setUint32(32, 0x480000);
  v.setUint16(40, 1);
  v.setUint16(74, 0x18);
  v.setUint16(76, 0xffff);
  // Цвет BT.709, обычный диапазон: без метки плееры телефонов гадают.
  const colr = box("colr", ascii("nclx"), u16(1, 1, 1), new Uint8Array([0]));
  return box("stsd", u32(0, 1), box("avc1", fields, box("avcC", avcC), colr));
}

/** Файл, который играет с начала загрузки: `moov` стоит перед кадрами. */
export function writeMp4(tracks: NewTrack[]): Uint8Array<ArrayBuffer>[] {
  const ftyp = box("ftyp", ascii("isom"), u32(0x200), ascii("isomiso2avc1mp41"));
  const lengths = tracks.map((t) => t.frames.reduce((n, f) => n + f.data.length, 0));
  const total = lengths.reduce((a, b) => a + b, 0);
  if (total > 0xf0000000) throw bad("too long");
  const movie = (start: number) => {
    let at = start;
    const traks = tracks.map((t, i) => {
      const out = trak(t, i + 1, at);
      at += lengths[i];
      return out;
    });
    const longest = Math.max(...tracks.map((t) => Math.round((duration(t) * MOVIE_SCALE) / t.scale)));
    const mvhd = box("mvhd", u32(0, 0, 0, MOVIE_SCALE, longest, 0x10000), u16(0x100, 0), u32(0, 0), MATRIX, new Uint8Array(24), u32(tracks.length + 1));
    return box("moov", mvhd, ...traks);
  };
  // Размер `moov` от смещений не зависит: первый проход только измеряет.
  const moov = movie(ftyp.length + movie(0).length + 8);
  return [ftyp, moov, concat(u32(total + 8), ascii("mdat")), ...tracks.flatMap((t) => t.frames.map((f) => f.data as Uint8Array<ArrayBuffer>))];
}

const duration = (t: NewTrack) => t.frames.reduce((n, f) => n + f.duration, 0);

function trak(t: NewTrack, id: number, start: number): Uint8Array {
  const video = t.kind === "vide";
  const units = duration(t);
  const tkhd = box("tkhd", u32(3, 0, 0, id, 0, Math.round((units * MOVIE_SCALE) / t.scale), 0, 0), u16(0, 0, video ? 0 : 0x100, 0), MATRIX, u32(t.width * 65536, t.height * 65536));
  const mdhd = box("mdhd", u32(0, 0, 0, t.scale, units), u16(0x55c4, 0));
  const hdlr = box("hdlr", u32(0, 0), ascii(t.kind), new Uint8Array(12), ascii(video ? "Video" : "Sound"), new Uint8Array(1));
  const head = video ? box("vmhd", u32(1), new Uint8Array(8)) : box("smhd", u32(0, 0));
  const dinf = box("dinf", box("dref", u32(0, 1), box("url ", u32(1))));

  const runs: number[] = [];
  for (const f of t.frames) {
    if (runs.at(-1) === f.duration) runs[runs.length - 2]++;
    else runs.push(1, f.duration);
  }
  const keys = t.frames.flatMap((f, i) => (f.key ? [i + 1] : []));
  const parts = [
    t.description,
    box("stts", u32(0, runs.length / 2, ...runs)),
    ...(keys.length < t.frames.length ? [box("stss", list([0, keys.length], keys))] : []),
    box("stsc", u32(0, 1, 1, t.frames.length, 1)),
    box("stsz", list([0, 0, t.frames.length], t.frames.map((f) => f.data.length))),
    box("stco", u32(0, 1, start)),
  ];
  return box("trak", tkhd, box("mdia", mdhd, hdlr, box("minf", head, dinf, box("stbl", ...parts))));
}

function box(kind: string, ...parts: Uint8Array[]): Uint8Array<ArrayBuffer> {
  return concat(u32(8 + parts.reduce((n, p) => n + p.length, 0)), ascii(kind), ...parts);
}

export function concat(...parts: Uint8Array[]): Uint8Array<ArrayBuffer> {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let at = 0;
  for (const p of parts) {
    out.set(p, at);
    at += p.length;
  }
  return out;
}

const ascii = (s: string) => Uint8Array.from(s, (c) => c.charCodeAt(0));
const u32 = (...v: number[]) => list(v, []);
function list(head: number[], rest: number[]): Uint8Array<ArrayBuffer> {
  const out = new DataView(new ArrayBuffer((head.length + rest.length) * 4));
  head.forEach((v, i) => out.setUint32(i * 4, v));
  rest.forEach((v, i) => out.setUint32((head.length + i) * 4, v));
  return new Uint8Array(out.buffer);
}
function u16(...v: number[]): Uint8Array {
  const out = new DataView(new ArrayBuffer(v.length * 2));
  v.forEach((x, i) => out.setUint16(i * 2, x));
  return new Uint8Array(out.buffer);
}
const MATRIX = u32(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000);
