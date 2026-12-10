import type { Language } from "../api/types";
import { en } from "./en";
import { ru } from "./ru";

type Leaves<T, P extends string = ""> = {
  [K in keyof T & string]: T[K] extends string ? `${P}${K}` : Leaves<T[K], `${P}${K}.`>;
}[keyof T & string];

export type TKey = Leaves<typeof ru>;
type Params = Record<string, string | number>;

const dicts: Record<Language, typeof ru> = { ru, en };

class I18n {
  lang = $state<Language>("ru");
  get locale() {
    return this.lang === "ru" ? "ru-RU" : "en-US";
  }
}

export const i18n = new I18n();

function lookup(dict: unknown, key: string): string | undefined {
  let node = dict;
  for (const part of key.split(".")) {
    if (node && typeof node === "object" && part in node) node = (node as Record<string, unknown>)[part];
    else return undefined;
  }
  return typeof node === "string" ? node : undefined;
}

export function format(template: string, params?: Params): string {
  if (!params) return template;
  return template.replace(/\{(\w+)\}/g, (_, k: string) => (k in params ? String(params[k]) : `{${k}}`));
}

/** Перевод по ключу: текущий язык, затем русский как запасной. */
export function t(key: TKey, params?: Params): string {
  const raw = lookup(dicts[i18n.lang], key) ?? lookup(ru, key) ?? key;
  return format(raw, params);
}

/** Перевод по динамическому ключу (например, имя этапа из бэкенда). */
export function tk(key: string, params?: Params): string {
  const raw = lookup(dicts[i18n.lang], key) ?? lookup(ru, key) ?? key;
  return format(raw, params);
}

export function hasKey(key: string): boolean {
  return lookup(ru, key) !== undefined;
}
