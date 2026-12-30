// Снимки и клипы по месяцам: новые первыми, порядок внутри месяца не меняется.
import type { MediaItem } from "./api";

export interface ShotGroup<T> {
  key: string;
  /** Любой момент этого месяца — для подписи. */
  at: number;
  shots: T[];
}

export function groupShots<T extends MediaItem>(shots: T[]): ShotGroup<T>[] {
  const groups: ShotGroup<T>[] = [];
  for (const s of [...shots].sort((a, b) => b.takenAt - a.takenAt)) {
    const d = new Date(s.takenAt);
    const key = `${d.getFullYear()}-${d.getMonth()}`;
    const last = groups[groups.length - 1];
    if (last?.key === key) last.shots.push(s);
    else groups.push({ key, at: s.takenAt, shots: [s] });
  }
  return groups;
}

/** Какой снимок показать после удаления `file`: следующий, у последнего — предыдущий. */
export function neighbour(shots: MediaItem[], file: string): string | null {
  const i = shots.findIndex((s) => s.file === file);
  if (i < 0) return shots[0]?.file ?? null;
  return (shots[i + 1] ?? shots[i - 1])?.file ?? null;
}
