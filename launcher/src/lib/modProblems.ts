// Проверка модов до запуска: одна строка о проблеме и что с ней можно сделать.
import type { ModProblem } from "./api/types";

/** `install` — поставить недостающее, `pick` — подобрать подходящую версию, `enable` — включить выключенный мод. */
export type ProblemFix = "install" | "pick" | "enable" | null;

export interface ProblemView {
  /** Ключ i18n внутри `modcheck.` и его подстановки. */
  key: string;
  params: Record<string, string>;
  fix: ProblemFix;
  /** Что ставить: сам мод, если он для другой версии игры, иначе то, что ему нужно. */
  target: { need: string; wants: string[]; replace: string | null } | null;
}

/** Слова для версий: «или» между вариантами и «{v} или новее». */
export interface VersionWords {
  or: string;
  newer: (v: string) => string;
}

/** Условие Fabric (`>=2.0`, `~1.21-`) человеческим языком; сложные оставляем как есть. */
export function humanVersion(want: string, words: VersionWords): string {
  const m = /^(>=|~|\^|=)?\s*(\d[\w.+]*(?:-[\w.+]+)*)-?$/.exec(want.trim());
  if (!m) return want;
  return m[1] === ">=" ? words.newer(m[2]) : m[2];
}

export function describeProblem(p: ModProblem, words: VersionWords): ProblemView {
  const v = p.wants.map((w) => humanVersion(w, words)).join(words.or);
  const params = { need: p.needName, v, found: p.found ?? "" };
  switch (p.kind) {
    case "missing":
      return { key: v ? "missingV" : "missing", params, fix: "install", target: { need: p.need, wants: p.wants, replace: null } };
    case "disabled":
      return { key: "disabled", params, fix: p.fixFile ? "enable" : null, target: null };
    case "version":
      return { key: "version", params, fix: "pick", target: { need: p.need, wants: p.wants, replace: p.needFile } };
    case "game":
      return { key: "game", params, fix: "pick", target: { need: p.id, wants: [], replace: p.file } };
    case "conflict":
      return { key: "conflict", params, fix: null, target: null };
    case "loader":
      return { key: "loader", params, fix: null, target: null };
    case "java":
      return { key: "java", params, fix: null, target: null };
  }
}
