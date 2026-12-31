// Список версий Minecraft для выбора: поиск и две группы — с модом Phase Core и без него.
import type { GameVersion } from "./api";

/** `a` раньше `b`: сравниваем числа, а не строки (1.21.9 раньше 1.21.11). */
export function isOlder(a: string, b: string): boolean {
  const [x, y] = [a, b].map((v) => v.split(".").map(Number));
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    const d = (x[i] ?? 0) - (y[i] ?? 0);
    if (d !== 0) return d < 0;
  }
  return false;
}

/** Мир записан версией новее профиля. У снимков (`25w14a`) номера релиза нет, о них предупреждаем всегда. */
export function worldIsNewer(world: string | null, profile: string): boolean {
  if (!world) return false;
  if (/^\d{2}w/.test(world)) return true;
  const number = /^\d+(\.\d+)+/.exec(world)?.[0];
  return !!number && isOlder(profile, number);
}

/** Версия, с которой создаётся профиль, пока игрок не выбрал другую. */
export const DEFAULT_VERSION = "1.21.1";

export interface VersionGroup {
  phaseMod: boolean;
  items: GameVersion[];
}

/** Порядок бэкенда (новые сверху) сохраняется; пустых групп нет. */
export function groupVersions(list: GameVersion[], query: string): VersionGroup[] {
  const q = query.trim();
  const found = q ? list.filter((v) => v.id.startsWith(q) || v.id.includes(`.${q}`)) : list;
  return [true, false]
    .map((phaseMod) => ({ phaseMod, items: found.filter((v) => v.phaseMod === phaseMod) }))
    .filter((g) => g.items.length > 0);
}

export function versionYear(v: GameVersion): string {
  return /^\d{4}/.exec(v.releaseTime)?.[0] ?? "";
}

/** Самая новая версия с модом Phase Core, иначе — версия по умолчанию. */
export function suggestedVersion(list: GameVersion[]): string {
  return list.find((v) => v.phaseMod)?.id ?? DEFAULT_VERSION;
}
