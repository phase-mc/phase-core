// Время в игре по дням: раскладывает отрезки из бэкенда по местным суткам и месяцам.
// Чистые функции — без Svelte, их проверяют тесты.
import type { Playtime, PlaySpan, Profile } from "./api/types";

export type PlayRange = "week" | "month" | "year";

export interface PlayBucket {
  /** Местная полночь дня или первого числа месяца. */
  start: number;
  end: number;
  sec: number;
  /** false — учёт тогда ещё не вёлся, ноль здесь ничего не значит. */
  known: boolean;
  /** Учёт начался внутри промежутка: сыгранное раньше в него не попало. */
  partial: boolean;
}

export interface PlayReport {
  buckets: PlayBucket[];
  sec: number;
  days: number;
  best: { start: number; sec: number } | null;
}

const DAYS: Record<PlayRange, number> = { week: 7, month: 30, year: 0 };
const MONTHS = 12;

/** Границы дней (или месяцев), от старых к новым; последний включает сейчас. Сутки бывают и по 23 часа. */
export function edges(range: PlayRange, now: number): number[] {
  const d = new Date(now);
  const [y, m, day] = [d.getFullYear(), d.getMonth(), d.getDate()];
  const n = range === "year" ? MONTHS : DAYS[range];
  return Array.from({ length: n + 1 }, (_, i) =>
    range === "year" ? new Date(y, m - n + 1 + i, 1).getTime() : new Date(y, m, day - n + 1 + i).getTime(),
  );
}

/** Полуночи от первого до последнего дня включительно с концом. */
function dayEdges(from: number, to: number): number[] {
  const out: number[] = [];
  const d = new Date(from);
  for (let i = 0; ; i++) {
    const at = new Date(d.getFullYear(), d.getMonth(), d.getDate() + i).getTime();
    out.push(at);
    if (at >= to) return out;
  }
}

/** Сколько секунд отрезков попало в каждый промежуток между соседними границами. */
export function fill(spans: PlaySpan[], at: number[]): number[] {
  const ms = new Array<number>(Math.max(0, at.length - 1)).fill(0);
  for (const s of spans) {
    // Первый промежуток, который кончается позже начала отрезка: границы по возрастанию.
    let lo = 0;
    let hi = ms.length;
    while (lo < hi) {
      const mid = (lo + hi) >> 1;
      if (at[mid + 1] > s.start) hi = mid;
      else lo = mid + 1;
    }
    for (let i = lo; i < ms.length && at[i] < s.end; i++) ms[i] += Math.min(s.end, at[i + 1]) - Math.max(s.start, at[i]);
  }
  return ms.map((v) => Math.floor(v / 1000));
}

const ofProfile = (data: Playtime, id: string | null) => (id === null ? data.spans : data.spans.filter((s) => s.profileId === id));

/** Отчёт за период: по всем профилям (`id` = null) или по одному. */
export function report(data: Playtime, id: string | null, range: PlayRange, now: number): PlayReport {
  const at = edges(range, now);
  const spans = ofProfile(data, id).filter((s) => s.end > at[0]);
  const secs = fill(spans, at);
  const buckets = secs.map((sec, i) => ({ start: at[i], end: at[i + 1], sec, known: at[i + 1] > data.since, partial: at[i] < data.since && at[i + 1] > data.since }));
  const days = range === "year" ? dayEdges(at[0], at[at.length - 1]) : at;
  const perDay = range === "year" ? fill(spans, days) : secs;
  let best: PlayReport["best"] = null;
  perDay.forEach((sec, i) => {
    if (sec > (best?.sec ?? 0)) best = { start: days[i], sec };
  });
  return { buckets, sec: secs.reduce((a, b) => a + b, 0), days: perDay.filter((s) => s > 0).length, best };
}

/** Кто сколько сыграл за период, больше первыми. `null` — удалённые профили. */
export function byProfile(data: Playtime, profiles: Pick<Profile, "id">[], range: PlayRange, now: number): { id: string | null; sec: number }[] {
  const at = edges(range, now);
  const whole = [at[0], at[at.length - 1]];
  const known = new Set(profiles.map((p) => p.id));
  const rows = profiles.map((p) => ({ id: p.id as string | null, sec: fill(ofProfile(data, p.id), whole)[0] }));
  rows.push({ id: null, sec: fill(data.spans.filter((s) => !known.has(s.profileId)), whole)[0] });
  return rows.filter((r) => r.sec > 0).sort((a, b) => b.sec - a.sec);
}

/** Наиграно до начала учёта по дням: в сумме профиля есть, по дням не разложить. */
export function earlier(data: Playtime, profiles: Pick<Profile, "id" | "playtimeSec">[]): number {
  const done = data.live ? { ...data, spans: data.spans.slice(0, -1) } : data;
  return profiles.reduce((sum, p) => {
    const counted = ofProfile(done, p.id).reduce((a, s) => a + Math.floor((s.end - s.start) / 1000), 0);
    return sum + Math.max(0, p.playtimeSec - counted);
  }, 0);
}

const STEPS = [15, 30, 60, 120, 180, 240, 360, 720, 1440, 3000, 6000, 12_000, 30_000].map((m) => m * 60);

/** Отметки шкалы: ровный шаг, не больше четырёх, верхняя не ниже самого высокого столбца. */
export function axis(maxSec: number): number[] {
  const step = STEPS.find((s) => maxSec <= s * 4) ?? Math.ceil(maxSec / 4 / 3600) * 3600;
  const n = Math.max(1, Math.ceil(maxSec / step));
  return Array.from({ length: n }, (_, i) => step * (i + 1));
}
