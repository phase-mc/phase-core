// Вертикальная копия клипа (9:16) для TikTok и Shorts. Кадры раскодирует, рисует и снова кодирует само окно
// (WebCodecs, обычно на видеокарте), звук переносится байт в байт. Клип никуда не отправляется.
import { avcConfig, avcDescription, readTracks, writeMp4, type Frame, type Track } from "./mp4";

export const WIDTH = 1080;
export const HEIGHT = 1920;
/** Пересекать блок целиком незачем: площадки всё равно пережимают видео. */
const BITRATE = 14_000_000;
const KEY_EVERY = 2_000_000;
const SCALE = 90_000;
/** Кадров в работе одновременно: каждый раскодированный занимает видеопамять. */
const IN_FLIGHT = 8;
const CODECS = ["avc1.64002a", "avc1.4d002a", "avc1.42002a"];
/** Самый короткий отрезок, секунд. */
export const MIN_LENGTH = 1;

/** `fit` — весь кадр на размытом фоне, `fill` — крупно, с обрезкой по бокам. */
export type Framing = "fit" | "fill";

export interface VerticalOptions {
  framing: Framing;
  /** Что видно при `fill`: 0 — левый край кадра, 1 — правый. */
  focus: number;
  /** Отрезок клипа, секунды. */
  from: number;
  to: number;
  sound: boolean;
}

export interface Rect {
  x: number;
  y: number;
  w: number;
  h: number;
}

/** Часть исходного кадра, которая закроет поле `w`×`h` целиком. */
export function cover(sw: number, sh: number, w: number, h: number, focus = 0.5): Rect {
  const k = Math.min(sw / w, sh / h);
  const cw = w * k;
  const ch = h * k;
  return { x: (sw - cw) * Math.min(1, Math.max(0, focus)), y: (sh - ch) / 2, w: cw, h: ch };
}

/** Место, где кадр помещается целиком. */
export function contain(sw: number, sh: number, w: number, h: number): Rect {
  const k = Math.min(w / sw, h / sh);
  return { x: (w - sw * k) / 2, y: (h - sh * k) / 2, w: sw * k, h: sh * k };
}

type Canvas2D = CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D;
let small: OffscreenCanvas | null = null;

/** Рисует вертикальный кадр; одинаково для просмотра и для файла. */
export function paint(ctx: Canvas2D, image: CanvasImageSource, sw: number, sh: number, w: number, h: number, o: Pick<VerticalOptions, "framing" | "focus">) {
  ctx.imageSmoothingEnabled = true;
  ctx.imageSmoothingQuality = "high";
  if (o.framing === "fill") {
    const c = cover(sw, sh, w, h, o.focus);
    ctx.drawImage(image, c.x, c.y, c.w, c.h, 0, 0, w, h);
    return;
  }
  // Размытие: кадр сжимается до крошечного и растягивается обратно — это в разы быстрее фильтра.
  small ??= new OffscreenCanvas(18, 32);
  const tiny = small.getContext("2d")!;
  tiny.imageSmoothingQuality = "high";
  const b = cover(sw, sh, small.width, small.height);
  tiny.drawImage(image, b.x, b.y, b.w, b.h, 0, 0, small.width, small.height);
  ctx.drawImage(small, 0, 0, w, h);
  ctx.fillStyle = "rgba(11, 11, 13, 0.42)";
  ctx.fillRect(0, 0, w, h);
  const p = contain(sw, sh, w, h);
  ctx.drawImage(image, p.x, p.y, p.w, p.h);
}

/** Начало каждого кадра в микросекундах; в конце — общая длина. */
export function starts(track: Pick<Track, "scale" | "samples">): number[] {
  const out = [0];
  let at = 0;
  for (const s of track.samples) out.push(((at += s.duration) * 1e6) / track.scale);
  return out;
}

/** Кадры отрезка: с какого показывать, на каком закончить и с какого начать раскодировать. */
export function cut(track: Pick<Track, "scale" | "samples">, from: number, to: number) {
  const at = starts(track);
  const n = track.samples.length;
  let first = 0;
  while (first + 1 < n && at[first + 1] <= from * 1e6) first++;
  let end = first + 1;
  while (end < n && at[end] < to * 1e6) end++;
  let decodeFrom = first;
  while (decodeFrom > 0 && !track.samples[decodeFrom].key) decodeFrom--;
  return { at, first, end, decodeFrom };
}

/** Умеет ли это окно кодировать H.264 нужного размера. */
export async function verticalConfig(fps: number): Promise<VideoEncoderConfig | null> {
  if (typeof VideoEncoder === "undefined" || typeof VideoDecoder === "undefined") return null;
  for (const codec of CODECS) {
    const config: VideoEncoderConfig = { codec, width: WIDTH, height: HEIGHT, bitrate: BITRATE, framerate: fps, avc: { format: "avc" } };
    const ok = await VideoEncoder.isConfigSupported(config).catch(() => null);
    if (ok?.supported) return config;
  }
  return null;
}

export class VerticalUnsupported extends Error {}

/** Собирает вертикальный MP4. `progress` — от 0 до 1; отмена — через `signal`. */
export async function makeVertical(file: Uint8Array, o: VerticalOptions, progress: (p: number) => void, signal: AbortSignal): Promise<Uint8Array<ArrayBuffer>[]> {
  const { video, sound } = readTracks(file);
  const { at, first, end, decodeFrom } = cut(video, o.from, o.to);
  const count = end - first;
  const fps = Math.min(60, Math.max(1, Math.round((count * 1e6) / (at[end] - at[first]))));
  const config = await verticalConfig(fps);
  const source = avcConfig(video);
  const input: VideoDecoderConfig = { codec: source.codec, description: source.description, codedWidth: video.width, codedHeight: video.height };
  if (!config || !(await VideoDecoder.isConfigSupported(input).catch(() => null))?.supported) throw new VerticalUnsupported("H.264");

  const canvas = new OffscreenCanvas(WIDTH, HEIGHT);
  const ctx = canvas.getContext("2d", { alpha: false })!;
  const chunks: { data: Uint8Array; time: number; key: boolean }[] = [];
  let avcC: Uint8Array | null = null;
  let failed: unknown = null;
  let drawn = 0;
  let keyAt = -Infinity;
  let wake = () => {};
  const fail = (e: unknown) => {
    failed ??= e;
    wake();
  };

  const encoder = new VideoEncoder({
    output: (chunk, meta) => {
      const d = meta?.decoderConfig?.description;
      if (d && !avcC) avcC = ArrayBuffer.isView(d) ? new Uint8Array(d.buffer, d.byteOffset, d.byteLength).slice() : new Uint8Array(d).slice();
      const data = new Uint8Array(chunk.byteLength);
      chunk.copyTo(data);
      chunks.push({ data, time: chunk.timestamp, key: chunk.type === "key" });
      progress(chunks.length / count);
      wake();
    },
    error: fail,
  });
  const decoder = new VideoDecoder({
    output: (frame) => {
      try {
        // Кадры до начала отрезка нужны только декодеру.
        if (failed || frame.timestamp < Math.floor(at[first])) return;
        paint(ctx, frame, frame.displayWidth, frame.displayHeight, WIDTH, HEIGHT, o);
        const time = frame.timestamp - Math.floor(at[first]);
        const out = new VideoFrame(canvas, { timestamp: time, duration: frame.duration ?? undefined });
        const keyFrame = time - keyAt >= KEY_EVERY;
        if (keyFrame) keyAt = time;
        encoder.encode(out, { keyFrame });
        out.close();
        drawn++;
      } catch (e) {
        fail(e);
      } finally {
        frame.close();
        wake();
      }
    },
    error: fail,
  });
  const check = () => {
    signal.throwIfAborted();
    if (failed) throw failed;
  };
  // Ждём события кодировщика; секунда — страховка, если он промолчит.
  const settle = () =>
    new Promise<void>((go) => {
      const timer = setTimeout(go, 1000);
      wake = () => {
        clearTimeout(timer);
        go();
      };
    });
  signal.addEventListener("abort", () => wake());

  try {
    encoder.configure(config);
    decoder.configure(input);
    for (let i = decodeFrom; i < end; i++) {
      const s = video.samples[i];
      decoder.decode(
        new EncodedVideoChunk({
          type: s.key ? "key" : "delta",
          timestamp: Math.floor(at[i]),
          duration: Math.floor(at[i + 1] - at[i]),
          data: file.subarray(s.offset, s.offset + s.size),
        }),
      );
      while (decoder.decodeQueueSize + encoder.encodeQueueSize > IN_FLIGHT) {
        check();
        await settle();
      }
      check();
    }
    await race(decoder.flush(), signal);
    check();
    await race(encoder.flush(), signal);
    check();
  } finally {
    if (decoder.state !== "closed") decoder.close();
    if (encoder.state !== "closed") encoder.close();
  }
  if (!avcC || chunks.length === 0 || chunks.length !== drawn) throw new Error("encoder");

  const total = at[end] - at[first];
  const frames: Frame[] = chunks.map((c, i) => ({ data: c.data, key: c.key, duration: units(chunks[i + 1]?.time ?? total) - units(c.time) }));
  if (frames.some((f) => f.duration <= 0)) throw new Error("frame order");
  const tracks = [{ kind: "vide" as const, scale: SCALE, width: WIDTH, height: HEIGHT, description: avcDescription(avcC, WIDTH, HEIGHT), frames }];
  const heard = o.sound && sound ? soundFrames(file, sound, at[first] / 1e6, at[end] / 1e6) : [];
  return writeMp4(sound && heard.length ? [...tracks, { ...sound, kind: "soun" as const, frames: heard }] : tracks);
}

const units = (us: number) => Math.round((us * SCALE) / 1e6);

/** Звук отрезка: целые пакеты AAC (по 21 мс), поэтому расхождение с картинкой не больше половины пакета. */
export function soundFrames(file: Uint8Array, track: Track, from: number, to: number): Frame[] {
  const at = starts(track);
  const out: Frame[] = [];
  track.samples.forEach((s, i) => {
    const middle = (at[i] + at[i + 1]) / 2e6;
    if (middle >= from && middle < to) out.push({ data: file.subarray(s.offset, s.offset + s.size), duration: s.duration, key: true });
  });
  return out;
}

function race<T>(job: Promise<T>, signal: AbortSignal): Promise<T> {
  return new Promise((ok, no) => {
    signal.addEventListener("abort", () => no(signal.reason), { once: true });
    job.then(ok, no);
  });
}

/** Файл клипа целиком: лаунчер отдаёт его кусками. */
export async function loadClip(url: string, size: number, signal: AbortSignal): Promise<Uint8Array> {
  const out = new Uint8Array(size);
  for (let at = 0; at < size; ) {
    const r = await fetch(url, { headers: { Range: `bytes=${at}-` }, signal });
    if (!r.ok) throw new Error(`clip ${r.status}`);
    const part = new Uint8Array(await r.arrayBuffer());
    if (!part.length || at + part.length > size) throw new Error("clip size");
    out.set(part, at);
    at += part.length;
  }
  return out;
}
