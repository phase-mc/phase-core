// Конфиги, звуки и друзья: проверки ввода до бэкенда и причины его отказов.
// Чистые функции — без Svelte, их проверяют тесты.
import type { ApiError } from "./api/types";

export const CODE_PREFIX = "PHASE1:";
/** Код длиннее — отказ (как в бэкенде). */
export const MAX_CODE_BYTES = 16 * 1024;
export const MAX_FRIENDS = 200;

/** Причины отказа, на которые у интерфейса есть свой текст. */
export type CodeProblem = "empty" | "prefix" | "too_long" | "chars";

/** Быстрая проверка кода конфига в поле ввода; остальное (распаковка, форма) проверит бэкенд. */
export function codeProblem(code: string): CodeProblem | null {
  const compact = code.replace(/\s+/g, "");
  if (!compact) return "empty";
  if (new TextEncoder().encode(compact).length > MAX_CODE_BYTES) return "too_long";
  if (!compact.startsWith(CODE_PREFIX)) return "prefix";
  if (!/^[A-Za-z0-9_-]+=*$/.test(compact.slice(CODE_PREFIX.length))) return "chars";
  return null;
}

/** Причина из ответа бэкенда (`invalid_input` с текстом `<причина>: …`) или null. */
export function reasonOf(e: ApiError | null | undefined): string | null {
  if (!e || e.code !== "invalid_input") return null;
  const m = /^([a-z_]+):\s/.exec(e.message);
  return m ? m[1] : null;
}

/** Код без пробелов и переносов — так его и отправляем. */
export function compactCode(code: string): string {
  return code.replace(/\s+/g, "");
}

const PLURAL_ORDER: Record<string, Intl.LDMLPluralRule[]> = {
  ru: ["one", "few", "many", "other"],
  en: ["one", "other"],
};

/**
 * Форма слова для числа: `forms` — формы через `|` в порядке правил языка
 * (ru: один|несколько|много|дробное, en: one|other). Не хватает форм — берётся последняя.
 */
export function plural(n: number, forms: string, lang: "ru" | "en"): string {
  const list = forms.split("|");
  const rule = new Intl.PluralRules(lang === "ru" ? "ru-RU" : "en-US").select(n);
  const idx = PLURAL_ORDER[lang].indexOf(rule);
  return list[Math.min(idx < 0 ? list.length - 1 : idx, list.length - 1)];
}
