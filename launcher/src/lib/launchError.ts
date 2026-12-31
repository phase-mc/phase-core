// Ошибки запуска (ApiError.code) человеческим языком: заголовок, подсказка и одно действие.
import type { ErrorCode } from "./api/types";

export type LaunchAction = "retry" | "menu" | "logs" | "accounts" | "folder" | "stop" | "mods" | "none";

export interface LaunchErrorView {
  code: ErrorCode;
  /** Ключи i18n: `launchErr.<code>.title` и `.hint`; для быстрого входа — `launchErr.<code>Quick.*`. */
  titleKey: string;
  hintKey: string;
  action: LaunchAction;
}

/** Ошибки входа Microsoft запуск не останавливают (игра стартует с предупреждением), обновление лаунчера к нему не относится. */
type LaunchCode = Exclude<ErrorCode, `auth_${string}` | "update_rejected">;

const ACTIONS: Record<LaunchCode, LaunchAction> = {
  network: "retry",
  java: "retry",
  launch: "logs",
  mods_broken: "mods",
  busy: "none",
  game_running: "stop",
  io: "folder",
  not_found: "retry",
  invalid_input: "retry",
  invalid_nick: "accounts",
  nick_not_found: "accounts",
  invalid_image: "none",
  last_profile: "none",
  unknown: "logs",
};

/** Коды, у которых при быстром входе свой текст: мира больше нет или адрес не годится — предлагаем главное меню. */
const QUICK: Partial<Record<ErrorCode, LaunchAction>> = { not_found: "menu", invalid_input: "menu" };

export const LAUNCH_CODES = Object.keys(ACTIONS) as ErrorCode[];

export function describeLaunchError(code: ErrorCode | string, quick: boolean): LaunchErrorView {
  const c = (code in ACTIONS ? code : "unknown") as LaunchCode;
  const q = quick && QUICK[c] !== undefined;
  const base = q ? `${c}Quick` : c;
  return { code: c, titleKey: `launchErr.${base}.title`, hintKey: `launchErr.${base}.hint`, action: q ? QUICK[c]! : ACTIONS[c] };
}

export const QUICK_CODES = Object.keys(QUICK) as ErrorCode[];
