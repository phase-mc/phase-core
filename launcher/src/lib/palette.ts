// Палитра Ctrl+K: нечёткий поиск по пунктам (миры, профили, разделы, настройки, каталог).
// Чистые функции — без Svelte, их проверяют тесты.

export type PaletteGroup = "worlds" | "profiles" | "actions" | "sections" | "settings" | "catalog";

/** Порядок групп в выдаче. */
export const GROUP_ORDER: PaletteGroup[] = ["worlds", "actions", "profiles", "sections", "settings", "catalog"];

/** Сколько пунктов группы показывать при непустом запросе. */
export const GROUP_LIMIT: Record<PaletteGroup, number> = { worlds: 5, profiles: 5, actions: 4, sections: 6, settings: 6, catalog: 8 };

const SEP = /[\s«»"'()\-—–·.,:/_]/;

/** Нижний регистр, «ё» как «е», схлопнутые пробелы. */
export function normalize(s: string): string {
  return s.toLowerCase().replace(/ё/g, "е").replace(/\s+/g, " ").trim();
}

const wordStart = (t: string, i: number) => i === 0 || SEP.test(t[i - 1]);

/**
 * Насколько текст подходит под запрос: null — не подходит, больше — лучше.
 * Подстрока всегда сильнее, чем разрозненные буквы; начало слова и полное совпадение — бонус.
 */
export function fuzzyScore(query: string, text: string): number | null {
  const q = normalize(query);
  if (!q) return 0;
  const t = normalize(text);
  if (!t) return null;

  const idx = t.indexOf(q);
  if (idx >= 0) return 1000 + (t === q ? 400 : 0) + (wordStart(t, idx) ? 200 : 0) - Math.min(idx, 100);

  const words = q.split(" ");
  if (words.length > 1 && words.every((w) => t.includes(w))) {
    return 700 + words.filter((w) => wordStart(t, t.indexOf(w))).length * 20;
  }

  // Буквы запроса по порядку, с бонусом за соседние и за начало слова.
  const letters = q.replace(/ /g, "");
  let from = 0;
  let prev = -2;
  let first = -1;
  let bonus = 0;
  for (const ch of letters) {
    const at = t.indexOf(ch, from);
    if (at < 0) return null;
    if (first < 0) first = at;
    bonus += at === prev + 1 ? 6 : wordStart(t, at) ? 4 : 0;
    prev = at;
    from = at + 1;
  }
  const spread = prev - first + 1 - letters.length;
  return Math.max(1, Math.min(499, 200 + bonus * 4 - spread * 3 - first));
}

export interface Searchable {
  title: string;
  /** Дополнительные слова для поиска (синонимы, английские названия). */
  keywords?: string;
}

/** Пункты, подходящие под запрос, лучшие первыми; при равенстве — исходный порядок. Пустой запрос — всё как есть. */
export function filterItems<T extends Searchable>(items: T[], query: string): T[] {
  if (!normalize(query)) return items.slice();
  const scored: { item: T; score: number; i: number }[] = [];
  items.forEach((item, i) => {
    const a = fuzzyScore(query, item.title);
    const b = item.keywords ? fuzzyScore(query, item.keywords) : null;
    // Ключевые слова — набор синонимов: без бонуса за полное совпадение и всегда чуть слабее названия.
    const best = Math.max(a ?? -1, b === null ? -1 : Math.min(b, 1000) - 50);
    if (best >= 0) scored.push({ item, score: best, i });
  });
  return scored.sort((x, y) => y.score - x.score || x.i - y.i).map((s) => s.item);
}

// Одни и те же клавиши русской и английской раскладок.
const RU = "йцукенгшщзхъфывапролджэячсмитьбю";
const EN = "qwertyuiop[]asdfghjkl;'zxcvbnm,.";

/** Тот же запрос, набранный в другой раскладке: «yfcnhjqrb» — «настройки». */
export function otherLayout(query: string): string {
  return [...query.toLowerCase()]
    .map((c) => {
      const ru = RU.indexOf(c);
      const en = EN.indexOf(c);
      return ru >= 0 ? EN[ru] : en >= 0 ? RU[en] : c;
    })
    .join("");
}

/** Следующий индекс при навигации стрелками: по кругу, пустой список — -1. */
export function stepIndex(current: number, delta: number, length: number): number {
  if (length <= 0) return -1;
  if (current < 0) return delta > 0 ? 0 : length - 1;
  return (((current + delta) % length) + length) % length;
}
