// Ошибки запуска (ApiError.code) человеческим языком: заголовок, подсказка и одно действие.
import type { ErrorCode } from "./api/types";
import { AUTH_ACTIONS, isAuthCode, type AuthCode } from "./login";

/** `login` — окно входа, `site` — открыть minecraft.net. */
export type LaunchAction = "retry" | "menu" | "logs" | "login" | "site" | "accounts" | "folder" | "stop" | "mods" | "none";

export interface LaunchErrorView {
  code: ErrorCode;
  /** Ключи i18n: `launchErr.<code>.title` и `.hint`; для быстрого входа — `launchErr.<code>Quick.*`; для входа Microsoft — `authErr.<code>.*`. */
  titleKey: string;
  hintKey: string;
  action: LaunchAction;
}

/** Не про запуск: ник друга и скина, отмена входа, обновление лаунчера. */
type Foreign = "invalid_nick" | "nick_not_found" | "auth_cancelled" | "update_rejected";
type LaunchCode = Exclude<ErrorCode, Foreign>;

const ACTIONS: Record<LaunchCode, LaunchAction> = {
  ...(AUTH_ACTIONS satisfies Record<AuthCode, LaunchAction>),
  network: "retry",
  java: "retry",
  launch: "logs",
  mods_broken: "mods",
  busy: "none",
  game_running: "stop",
  io: "folder",
  not_found: "retry",
  invalid_input: "retry",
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
  const base = isAuthCode(c) ? `authErr.${c}` : `launchErr.${q ? `${c}Quick` : c}`;
  return { code: c, titleKey: `${base}.title`, hintKey: `${base}.hint`, action: q ? QUICK[c]! : ACTIONS[c] };
}

export const QUICK_CODES = Object.keys(QUICK) as ErrorCode[];
