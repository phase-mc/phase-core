// Вход Microsoft: состояние аккаунта, ход входа и тексты ошибок. Без Svelte и бэкенда, чтобы проверять тестами.
import { toApiError } from "./api";
import type { Account, ErrorCode, LoginStep, OldNick, ProgressResult, Settings } from "./api/types";

/** Где купить игру и создать ник. Открывать ссылку лаунчер пока не умеет, поэтому адрес копируется. */
export const MINECRAFT_SITE = "https://www.minecraft.net";

// ------------------------------------------------------------------ что нужно сделать до игры
/** `ok` — можно играть, `none` — никто не вошёл, `expired` — войти ещё раз, `closed` — в сборке нет входа. */
export type SignIn = "ok" | "none" | "expired" | "closed";

export function signInState(account: Account | null, available: boolean): SignIn {
  if (!available) return "closed";
  if (!account) return "none";
  return account.needsLogin ? "expired" : "ok";
}

type Owned = Pick<Settings, "accounts" | "oldNicks">;

/** Знакомство — только новому игроку: у обновившегося уже есть аккаунт или прежние ники. */
export function isFirstRun(s: Owned, done: boolean): boolean {
  return !done && s.accounts.length === 0 && s.oldNicks.length === 0;
}

/** Рассказ о прежних никах — один раз и только после входа: без аккаунта переносить прогресс некуда. */
export function shouldTellOldNicks(s: Owned, told: boolean): boolean {
  return !told && s.accounts.length > 0 && s.oldNicks.length > 0;
}

/** Прежний ник, который предложить первым: тёзка аккаунта, иначе первый в списке. */
export function pickOldNick(oldNicks: OldNick[], account: Account | null): string {
  const same = oldNicks.find((o) => o.nick.toLowerCase() === account?.nick.toLowerCase());
  return (same ?? oldNicks[0])?.uuid ?? "";
}

/** `empty` — в мирах профиля нет файлов этого ника. */
export function progressOutcome(r: ProgressResult): "done" | "partial" | "failed" | "empty" {
  if (r.worlds > 0) return r.skipped > 0 ? "partial" : "done";
  return r.skipped > 0 ? "failed" : "empty";
}

// ------------------------------------------------------------------ ход входа
export const LOGIN_STEPS: LoginStep["step"][] = ["browser", "xbox", "minecraft"];

export interface LoginView {
  phase: "idle" | "waiting" | "error";
  step: LoginStep["step"];
  /** Страница Microsoft: копируется, если браузер не открылся. */
  url: string | null;
  code: ErrorCode | null;
  message: string;
}

export const LOGIN_IDLE: LoginView = { phase: "idle", step: "browser", url: null, code: null, message: "" };

export interface LoginDeps {
  login: () => Promise<Settings>;
  cancel: () => Promise<void>;
  /** Новое состояние для экрана. */
  show: (v: LoginView) => void;
  /** Вход удался, даже если его успели отменить: аккаунт уже сохранён. `more` — уже идёт следующий вход, его окно не закрывать. */
  done: (s: Settings, more: boolean) => void;
}

/** Один вход за раз. Ответ отменённой или прошлой попытки экран новой не трогает. */
export function createLogin(deps: LoginDeps) {
  let view = LOGIN_IDLE;
  let run = 0;
  let cancelling: Promise<void> | null = null;

  function set(v: LoginView) {
    view = v;
    deps.show(v);
  }

  return {
    async start(): Promise<void> {
      const my = ++run;
      set({ ...LOGIN_IDLE, phase: "waiting" });
      // Отмена прошлой попытки должна дойти раньше, иначе она оборвёт новую.
      if (cancelling) {
        await cancelling;
        if (my !== run) return;
      }
      try {
        const settings = await deps.login();
        if (my === run) set(LOGIN_IDLE);
        deps.done(settings, view.phase === "waiting");
      } catch (e) {
        if (my !== run) return;
        const { code, message } = toApiError(e);
        set(code === "auth_cancelled" ? LOGIN_IDLE : { ...LOGIN_IDLE, phase: "error", code, message });
      }
    },
    step(s: LoginStep): void {
      if (view.phase === "waiting") set({ ...view, step: s.step, url: s.url });
    },
    /** Закрыть экран входа: идущий вход отменяется, показанная ошибка забывается. */
    async cancel(): Promise<void> {
      const waiting = view.phase === "waiting";
      if (view.phase !== "idle") set(LOGIN_IDLE);
      if (!waiting) return;
      run++;
      const job = deps.cancel().catch(() => {});
      cancelling = job;
      await job;
      if (cancelling === job) cancelling = null;
    },
  };
}

// ------------------------------------------------------------------ ошибки
/** Ошибки со своим текстом `authErr.<код>` и следующим шагом при запуске игры. */
export const AUTH_ACTIONS = {
  no_account: "login",
  auth_expired: "login",
  auth_timeout: "login",
  auth_recheck: "retry",
  auth_no_game: "site",
  auth_no_profile: "site",
  auth_no_xbox: "retry",
  auth_age: "retry",
  auth_region: "accounts",
  auth_not_approved: "retry",
  auth_failed: "retry",
} as const satisfies Partial<Record<ErrorCode, string>>;

export type AuthCode = keyof typeof AUTH_ACTIONS;

export function isAuthCode(code: string): code is AuthCode {
  return Object.hasOwn(AUTH_ACTIONS, code);
}

export interface LoginErrorView {
  titleKey: string;
  hintKey: string;
  /** Следующий шаг — на minecraft.net: показать ссылку. */
  site: boolean;
  /** Своих слов для этой ошибки нет: стоит показать ответ лаунчера. */
  generic: boolean;
}

export function describeLoginError(code: ErrorCode | null): LoginErrorView {
  const c = code === "network" ? "network" : code && isAuthCode(code) ? code : "auth_failed";
  return {
    titleKey: `authErr.${c}.title`,
    hintKey: `authErr.${c}.hint`,
    site: c !== "network" && AUTH_ACTIONS[c] === "site",
    generic: c === "auth_failed",
  };
}
