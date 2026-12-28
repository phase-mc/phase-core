export type LineKind = "err" | "warn" | "";

export function lineKind(line: string): LineKind {
  if (/\b(ERROR|FATAL)\b|Exception|Caused by/.test(line)) return "err";
  if (/\bWARN\b/.test(line)) return "warn";
  return "";
}

/** Строки, с которых начинаются ошибки: сообщение и его стек вызовов — одна ошибка, а не десятки. */
export function errorStarts(lines: string[]): number[] {
  const out: number[] = [];
  let inside = false;
  lines.forEach((line, i) => {
    const trace = /^\s+(at |\.\.\. \d+ more)|^Caused by/.test(line);
    const err = lineKind(line) === "err";
    // Новая запись журнала (со временем в начале) — новая ошибка, даже если прошлая строка тоже ошибка.
    if (err && (!inside || /^\[/.test(line))) out.push(i);
    inside = err || (inside && trace);
  });
  return out;
}

export function findLines(lines: string[], query: string): number[] {
  const q = query.trim().toLowerCase();
  if (!q) return [];
  const out: number[] = [];
  lines.forEach((line, i) => line.toLowerCase().includes(q) && out.push(i));
  return out;
}

/** Следующая строка из списка после текущей; за последней — снова первая. */
export function nextOf(list: number[], current: number | null, back = false): number | null {
  if (!list.length) return null;
  if (current === null) return back ? list[list.length - 1] : list[0];
  if (back) return [...list].reverse().find((i) => i < current) ?? list[list.length - 1];
  return list.find((i) => i > current) ?? list[0];
}
