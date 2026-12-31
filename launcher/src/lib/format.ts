import { i18n, t } from "./i18n/index.svelte";

export function formatNumber(n: number): string {
  return new Intl.NumberFormat(i18n.locale).format(n);
}

export function formatCompact(n: number): string {
  return new Intl.NumberFormat(i18n.locale, { notation: "compact", maximumFractionDigits: 1 }).format(n);
}

export function formatBytes(bytes: number): string {
  const units = i18n.lang === "ru" ? ["Б", "КБ", "МБ", "ГБ"] : ["B", "KB", "MB", "GB"];
  let v = bytes;
  let u = 0;
  while (v >= 1024 && u < units.length - 1) {
    v /= 1024;
    u++;
  }
  const digits = v >= 100 || u === 0 ? 0 : 1;
  return `${new Intl.NumberFormat(i18n.locale, { maximumFractionDigits: digits }).format(v)} ${units[u]}`;
}

/** Мегабайты ОЗУ → «4 ГБ» / «4,5 ГБ». */
export function formatGb(mb: number): string {
  const gb = mb / 1024;
  const n = new Intl.NumberFormat(i18n.locale, { maximumFractionDigits: 1 }).format(gb);
  return t("common.gb", { n });
}

export function formatDuration(sec: number): string {
  sec = Math.max(0, sec);
  const h = Math.floor(sec / 3600);
  const m = Math.floor((sec % 3600) / 60);
  return h > 0 ? t("time.hm", { h, m }) : t("time.m", { m });
}

/** Время в игре: меньше минуты — словами, а не «0 мин». */
export function formatPlayed(sec: number): string {
  return sec > 0 && sec < 60 ? t("time.underMinute") : formatDuration(sec);
}

/** Отметка шкалы: «3 ч», «30 мин». */
export function formatHours(sec: number): string {
  return sec % 3600 ? formatDuration(sec) : t("time.h", { h: formatNumber(sec / 3600) });
}

/** Секунды → «0:07», «1:02» (доли отбрасываются, как на часах плеера). */
export function formatLength(sec: number): string {
  const s = Math.floor(Math.max(0, sec));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

export function formatAgo(ts: number, now = Date.now()): string {
  const diff = Math.max(0, now - ts);
  const min = Math.floor(diff / 60_000);
  if (min < 1) return t("time.justNow");
  if (min < 60) return t("time.minutesAgo", { n: min });
  const h = Math.floor(min / 60);
  if (h < 24) return t("time.hoursAgo", { n: h });
  return t("time.daysAgo", { n: Math.floor(h / 24) });
}

export function formatClock(ts: number): string {
  return new Intl.DateTimeFormat(i18n.locale, { hour: "2-digit", minute: "2-digit" }).format(ts);
}

/** «27 дек., 21:40»; год — только если он другой. */
export function formatDateTime(ts: number, now = Date.now()): string {
  const year = new Date(ts).getFullYear() === new Date(now).getFullYear() ? undefined : "numeric";
  return new Intl.DateTimeFormat(i18n.locale, { day: "numeric", month: "short", year, hour: "2-digit", minute: "2-digit" }).format(ts);
}

/** «27 дек. 2026 г.» */
export function formatDate(ts: number): string {
  return Number.isFinite(ts) ? new Intl.DateTimeFormat(i18n.locale, { day: "numeric", month: "short", year: "numeric" }).format(ts) : "";
}

/** Короткий вид UUID: первые 8 символов. */
export function shortId(uuid: string): string {
  return uuid.replace(/-/g, "").slice(0, 8);
}

export function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return "P";
  if (parts.length === 1) return [...parts[0]].slice(0, 2).join("").toUpperCase();
  return (parts[0][0] + parts[1][0]).toUpperCase();
}
