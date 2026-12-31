import type { TKey } from "./i18n/index.svelte";

export const NICK_RE = /^[A-Za-z0-9_]{3,16}$/;

/** Ключ текста ошибки или null, если ник корректен. */
export function nickError(nick: string): TKey | null {
  const n = nick.trim();
  if (n.length === 0) return "validate.nickEmpty";
  if (n.length < 3) return "validate.nickShort";
  if (n.length > 16) return "validate.nickLong";
  if (!NICK_RE.test(n)) return "validate.nickChars";
  return null;
}

export function nameError(name: string): TKey | null {
  const n = name.trim();
  if (n.length === 0) return "validate.nameEmpty";
  if ([...n].length > 32) return "validate.nameLong";
  return null;
}

export function worldNameError(name: string): TKey | null {
  const n = name.trim();
  if (n.length === 0) return "validate.nameEmpty";
  if ([...n].length > 64) return "validate.nameLong64";
  return null;
}

/** Адрес сервера: имя (можно не латиницей), IPv4 или IPv6 в скобках, и порт. */
export function addressError(address: string): TKey | null {
  const a = address.trim();
  if (!a) return "validate.addressEmpty";
  const m = /^(?:\[([0-9a-f:.]+)\]|([\p{L}\p{N}_][\p{L}\p{N}._-]*))(?::(\d{1,5}))?$/iu.exec(a);
  if (!m || a.length > 255 || m[2]?.includes("..")) return "validate.addressBad";
  if (m[1] && !URL.canParse(`http://[${m[1]}]`)) return "validate.addressBad";
  const port = m[3] === undefined ? 1 : Number(m[3]);
  return port >= 1 && port <= 65535 ? null : "validate.addressBad";
}

export function jvmArgsError(args: string): TKey | null {
  if (args.length > 1000) return "validate.jvmLong";
  if (/(^|\s)-Xm[xs]/i.test(args)) return "validate.jvmXmx";
  return null;
}

export const GB = 1024;
export const RAM_STEP_MB = 512;
export const RAM_MIN_MB = 2 * GB;

export function clampRam(valueMb: number, maxMb: number): number {
  const stepped = Math.round(valueMb / RAM_STEP_MB) * RAM_STEP_MB;
  return Math.min(Math.max(RAM_MIN_MB, maxMb), Math.max(RAM_MIN_MB, stepped));
}

/** Размер текстуры скина: 64×64 или 64×32. */
export function isValidSkinSize(w: number, h: number): boolean {
  return w === 64 && (h === 64 || h === 32);
}

/** Плащ: соотношение 2:1, ширина 64..512. */
export function isValidCapeSize(w: number, h: number): boolean {
  return w >= 64 && w <= 512 && w === h * 2;
}

/** Разрешение окна игры. */
export function clampResolution(w: number, h: number): { width: number; height: number } {
  const width = Math.min(7680, Math.max(640, Math.round(w) || 1280));
  const height = Math.min(4320, Math.max(480, Math.round(h) || 720));
  return { width, height };
}
