// Ряд «Продолжить» на «Играть»: какие миры и серверы показать и какой выбран.
import type { ContinueItem } from "./api/types";

export const MAX_CONTINUE = 5;

export const cardKey = (c: Pick<ContinueItem, "kind" | "target">) => `${c.kind}:${c.target}`;

/** `host[:port]`: только `[A-Za-z0-9.-]`, порт 1–65535, до 255 символов — как проверяет бэкенд. */
export function isQuickAddress(addr: string): boolean {
  if (!addr || addr.length > 255) return false;
  const m = /^([A-Za-z0-9.-]+)(?::(\d{1,5}))?$/.exec(addr);
  if (!m || m[1].startsWith(".") || m[1].startsWith("-")) return false;
  if (m[2] === undefined) return true;
  const port = Number(m[2]);
  return port >= 1 && port <= 65535;
}

/**
 * Карточки ряда: без дублей, серверы — только с адресом для быстрого входа,
 * по времени (новые первыми, без времени — в конце, порядок бэкенда сохраняется), не больше `max`.
 */
export function continueCards(items: ContinueItem[], max = MAX_CONTINUE): ContinueItem[] {
  const seen = new Set<string>();
  const ok = items.filter((c) => {
    const key = cardKey(c);
    if (seen.has(key) || !c.target) return false;
    seen.add(key);
    return c.kind === "world" || isQuickAddress(c.target);
  });
  return ok
    .map((c, i) => ({ c, i }))
    .sort((a, b) => {
      const x = a.c.lastPlayedAt;
      const y = b.c.lastPlayedAt;
      if (x !== null && y !== null && x !== y) return y - x;
      if (x !== null && y === null) return -1;
      if (x === null && y !== null) return 1;
      return a.i - b.i;
    })
    .slice(0, Math.max(0, max))
    .map((e) => e.c);
}

/** Выбранная карточка: по ключу, если она ещё в ряду, иначе первая. */
export function pickCurrent(cards: ContinueItem[], selected: string | null): ContinueItem | null {
  if (cards.length === 0) return null;
  return (selected && cards.find((c) => cardKey(c) === selected)) || cards[0];
}
