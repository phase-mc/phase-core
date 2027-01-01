import { describe, expect, it, vi } from "vitest";
import type { Account, ErrorCode, OldNick, Settings } from "./api/types";
import { en } from "./i18n/en";
import { ru } from "./i18n/ru";
import {
  AUTH_ACTIONS,
  createLogin,
  describeLoginError,
  isFirstRun,
  LOGIN_IDLE,
  pickOldNick,
  progressOutcome,
  shouldTellOldNicks,
  signInState,
  type LoginView,
} from "./login";

const account = (nick: string, needsLogin = false): Account => ({ nick, uuid: `u-${nick}`, addedAt: 0, needsLogin });
const old = (nick: string): OldNick => ({ nick, uuid: `o-${nick}` });

describe("signInState", () => {
  it("lets only a fresh license play", () => {
    expect(signInState(account("Alex"), true)).toBe("ok");
    expect(signInState(null, true)).toBe("none");
    expect(signInState(account("Alex", true), true)).toBe("expired");
  });
  it("says the build has no sign-in even when an account is saved", () => {
    expect(signInState(account("Alex"), false)).toBe("closed");
    expect(signInState(null, false)).toBe("closed");
  });
});

describe("first run and old nicknames", () => {
  it("greets only a new player and only once", () => {
    expect(isFirstRun({ accounts: [], oldNicks: [] }, false)).toBe(true);
    expect(isFirstRun({ accounts: [], oldNicks: [] }, true)).toBe(false);
    expect(isFirstRun({ accounts: [], oldNicks: [old("Steve")] }, false)).toBe(false);
    expect(isFirstRun({ accounts: [account("Alex")], oldNicks: [] }, false)).toBe(false);
  });
  it("tells about old nicknames once, after the sign-in", () => {
    const signed = { accounts: [account("Alex")], oldNicks: [old("Steve")] };
    expect(shouldTellOldNicks({ ...signed, accounts: [] }, false)).toBe(false);
    expect(shouldTellOldNicks(signed, false)).toBe(true);
    expect(shouldTellOldNicks(signed, true)).toBe(false);
    expect(shouldTellOldNicks({ ...signed, oldNicks: [] }, false)).toBe(false);
  });
  it("offers the namesake first", () => {
    expect(pickOldNick([old("Steve"), old("alex")], account("Alex"))).toBe("o-alex");
    expect(pickOldNick([old("Steve"), old("Mira")], account("Alex"))).toBe("o-Steve");
    expect(pickOldNick([], null)).toBe("");
  });
  it("names the result of the transfer", () => {
    expect(progressOutcome({ worlds: 3, skipped: 0 })).toBe("done");
    expect(progressOutcome({ worlds: 2, skipped: 1 })).toBe("partial");
    expect(progressOutcome({ worlds: 0, skipped: 2 })).toBe("failed");
    expect(progressOutcome({ worlds: 0, skipped: 0 })).toBe("empty");
  });
});

/** Бэкенд, у которого каждый вход завершается вручную. */
function rig() {
  const runs: { ok: (s: Settings) => void; no: (code: ErrorCode, message?: string) => void }[] = [];
  const done = vi.fn();
  const cancel = vi.fn(async () => {});
  let view: LoginView = LOGIN_IDLE;
  const login = createLogin({
    login: () =>
      new Promise<Settings>((ok, fail) => {
        runs.push({ ok, no: (code, message = "") => fail({ code, message }) });
      }),
    cancel,
    show: (v) => (view = v),
    done,
  });
  return { login, runs, done, cancel, view: () => view };
}

const settings = {} as Settings;

describe("createLogin", () => {
  it("follows the steps and drops the link after the browser", async () => {
    const r = rig();
    const job = r.login.start();
    expect(r.view()).toMatchObject({ phase: "waiting", step: "browser", url: null });
    r.login.step({ step: "browser", url: "https://login.example" });
    expect(r.view().url).toBe("https://login.example");
    r.login.step({ step: "xbox", url: null });
    expect(r.view()).toMatchObject({ step: "xbox", url: null });
    r.runs[0].ok(settings);
    await job;
    expect(r.view()).toEqual(LOGIN_IDLE);
    expect(r.done).toHaveBeenCalledWith(settings, false);
  });
  it("shows a failure and starts over from it", async () => {
    const r = rig();
    const job = r.login.start();
    r.runs[0].no("auth_no_game");
    await job;
    expect(r.view()).toMatchObject({ phase: "error", code: "auth_no_game" });
    expect(r.done).not.toHaveBeenCalled();
    void r.login.start();
    expect(r.view()).toMatchObject({ phase: "waiting", code: null });
  });
  it("treats a cancel as no error, in the launcher and on the Microsoft page", async () => {
    const r = rig();
    const job = r.login.start();
    await r.login.cancel();
    expect(r.view()).toEqual(LOGIN_IDLE);
    expect(r.cancel).toHaveBeenCalledOnce();
    r.runs[0].no("auth_cancelled");
    await job;
    expect(r.view()).toEqual(LOGIN_IDLE);

    const second = r.login.start();
    r.runs[1].no("auth_cancelled");
    await second;
    expect(r.view()).toEqual(LOGIN_IDLE);
  });
  it("ignores the answer of a cancelled attempt while a new one waits", async () => {
    const r = rig();
    const first = r.login.start();
    await r.login.cancel();
    void r.login.start();
    r.login.step({ step: "xbox", url: null });
    r.runs[0].no("network");
    await first;
    expect(r.view()).toMatchObject({ phase: "waiting", step: "xbox" });
  });
  it("keeps the account when the sign-in finished just before the cancel", async () => {
    const r = rig();
    const job = r.login.start();
    await r.login.cancel();
    r.runs[0].ok(settings);
    await job;
    expect(r.done).toHaveBeenCalledOnce();
    expect(r.view()).toEqual(LOGIN_IDLE);
  });
  it("starts the next attempt only after the cancel of the last one is through", async () => {
    const r = rig();
    void r.login.start();
    let through = () => {};
    r.cancel.mockImplementationOnce(() => new Promise<void>((ok) => (through = ok)));
    const cancelled = r.login.cancel();
    void r.login.start();
    expect(r.view().phase).toBe("waiting");
    expect(r.runs).toHaveLength(1);
    through();
    await cancelled;
    await vi.waitFor(() => expect(r.runs).toHaveLength(2));
    // Прошлая попытка всё же удалась: аккаунт принят, а новый вход идёт дальше.
    r.runs[0].ok(settings);
    await vi.waitFor(() => expect(r.done).toHaveBeenCalledWith(settings, true));
    expect(r.view().phase).toBe("waiting");
  });
  it("closing a shown failure does not call the backend, late steps change nothing", async () => {
    const r = rig();
    const job = r.login.start();
    r.runs[0].no("auth_failed", "HTTP 400");
    await job;
    expect(r.view().message).toBe("HTTP 400");
    await r.login.cancel();
    r.login.step({ step: "minecraft", url: null });
    expect(r.view()).toEqual(LOGIN_IDLE);
    expect(r.cancel).not.toHaveBeenCalled();
  });
});

describe("describeLoginError", () => {
  const text = (dict: unknown, key: string) => key.split(".").reduce<unknown>((n, k) => (n as Record<string, unknown> | undefined)?.[k], dict);

  it("has its own title and hint in both languages for every code", () => {
    for (const dict of [ru, en]) {
      const titles = [...(Object.keys(AUTH_ACTIONS) as ErrorCode[]), "network" as const].map((code) => {
        const v = describeLoginError(code);
        expect(text(dict, v.hintKey), v.hintKey).toBeTypeOf("string");
        return text(dict, v.titleKey);
      });
      expect(titles.every((x) => typeof x === "string")).toBe(true);
      expect(new Set(titles).size).toBe(titles.length);
    }
  });
  it("sends to minecraft.net only when the fix is there", () => {
    expect(describeLoginError("auth_no_game").site).toBe(true);
    expect(describeLoginError("auth_no_profile").site).toBe(true);
    expect(describeLoginError("auth_age").site).toBe(false);
    expect(describeLoginError("network").site).toBe(false);
  });
  it("falls back to the general failure", () => {
    expect(describeLoginError("io")).toEqual(describeLoginError("auth_failed"));
    expect(describeLoginError(null).generic).toBe(true);
  });
});
