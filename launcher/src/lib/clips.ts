// Обложки клипов: кадр из самого видео, по два файла за раз, с кэшем на сессию.
import { api, type ClipInfo } from "./api";

const WIDTH = 480;
const PARALLEL = 2;
const TIMEOUT_MS = 10_000;

const posters = new Map<string, Promise<string>>();
const waiting: (() => void)[] = [];
let running = 0;

/** Кадр клипа как data URL. Не вышло — ошибка, следующий вызов попробует снова. */
export function clipPoster(c: ClipInfo): Promise<string> {
  const key = `${c.profileId}\n${c.file}\n${c.takenAt}`;
  let p = posters.get(key);
  if (!p) {
    p = turn(async () => grab(await api.clipUrl(c.profileId, c.file))).catch((e) => {
      posters.delete(key);
      throw e;
    });
    posters.set(key, p);
  }
  return p;
}

async function turn<T>(job: () => Promise<T>): Promise<T> {
  if (running >= PARALLEL) await new Promise<void>((go) => waiting.push(go));
  else running++;
  try {
    return await job();
  } finally {
    // Место сразу переходит следующему.
    const next = waiting.shift();
    if (next) next();
    else running--;
  }
}

/** Момент для обложки: клип сохраняют сразу после события, поэтому оно ближе к концу. */
export function posterTime(duration: number): number {
  return Number.isFinite(duration) && duration > 0 ? duration * 0.75 : 0;
}

function grab(url: string): Promise<string> {
  const video = document.createElement("video");
  return new Promise<string>((ok, no) => {
    const timer = setTimeout(() => no(new Error("timeout")), TIMEOUT_MS);
    const settle = (fn: () => void) => {
      clearTimeout(timer);
      fn();
    };
    video.onerror = () => settle(() => no(new Error("video")));
    video.onloadedmetadata = () => (video.currentTime = posterTime(video.duration));
    video.onseeked = () =>
      settle(() => {
        try {
          const c = document.createElement("canvas");
          c.width = Math.min(WIDTH, video.videoWidth);
          c.height = Math.round((c.width * video.videoHeight) / video.videoWidth);
          c.getContext("2d")!.drawImage(video, 0, 0, c.width, c.height);
          ok(c.toDataURL("image/jpeg", 0.82));
        } catch (e) {
          no(e);
        }
      });
    video.crossOrigin = "anonymous";
    video.muted = true;
    video.preload = "auto";
    video.src = url;
  }).finally(() => {
    // Иначе декодер живёт до сборки мусора.
    video.onerror = null;
    video.removeAttribute("src");
    video.load();
  });
}
