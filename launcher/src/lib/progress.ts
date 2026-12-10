import type { InstallProgress, InstallStage } from "./api/types";

/** Доля каждого этапа в общем прогрессе подготовки (сумма — 100). */
const WEIGHTS: [InstallStage, number][] = [
  ["java", 10],
  ["version", 6],
  ["libraries", 18],
  ["assets", 36],
  ["fabric", 6],
  ["mods", 14],
  ["configs", 4],
  ["skin", 2],
  ["launch", 4],
];

/** Общий процент 0..100 по текущему этапу и его счётчику. */
export function overallPercent(p: InstallProgress | null): number {
  if (!p) return 0;
  let done = 0;
  for (const [stage, weight] of WEIGHTS) {
    if (stage === p.stage) {
      const part = p.total > 0 ? Math.min(1, Math.max(0, p.current / p.total)) : 0;
      return Math.min(100, Math.round(done + weight * part));
    }
    done += weight;
  }
  return Math.min(100, Math.round(done));
}
