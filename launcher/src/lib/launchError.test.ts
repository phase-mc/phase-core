import { describe, expect, it } from "vitest";
import { en } from "./i18n/en";
import { ru } from "./i18n/ru";
import { describeLaunchError, LAUNCH_CODES, QUICK_CODES } from "./launchError";

function lookup(dict: unknown, key: string): unknown {
  return key.split(".").reduce<unknown>((n, k) => (n && typeof n === "object" ? (n as Record<string, unknown>)[k] : undefined), dict);
}

describe("describeLaunchError", () => {
  it("has a title, a hint and an action label in both languages for every code", () => {
    for (const quick of [false, true]) {
      for (const code of LAUNCH_CODES) {
        const v = describeLaunchError(code, quick);
        for (const dict of [ru, en]) {
          expect(typeof lookup(dict, v.titleKey), `${v.titleKey}`).toBe("string");
          expect(typeof lookup(dict, v.hintKey), `${v.hintKey}`).toBe("string");
          if (v.action !== "none") expect(typeof lookup(dict, `launchErr.action.${v.action}`)).toBe("string");
        }
      }
    }
  });
  it("offers the main menu when a quick target is gone or invalid", () => {
    for (const code of QUICK_CODES) {
      expect(describeLaunchError(code, true).action).toBe("menu");
      expect(describeLaunchError(code, false).action).not.toBe("menu");
    }
    expect(describeLaunchError("not_found", true).titleKey).toBe("launchErr.not_foundQuick.title");
  });
  it("maps the usual failures to a useful action", () => {
    expect(describeLaunchError("network", false).action).toBe("retry");
    expect(describeLaunchError("launch", false).action).toBe("logs");
    expect(describeLaunchError("game_running", false).action).toBe("stop");
    expect(describeLaunchError("io", false).action).toBe("folder");
    expect(describeLaunchError("mods_broken", true).action).toBe("mods");
  });
  it("stops on sign-in errors and names the next step", () => {
    expect(describeLaunchError("no_account", false).action).toBe("login");
    expect(describeLaunchError("auth_expired", true).action).toBe("login");
    expect(describeLaunchError("auth_recheck", false).action).toBe("retry");
    expect(describeLaunchError("auth_no_game", false).action).toBe("site");
    expect(describeLaunchError("auth_no_profile", false).action).toBe("site");
    expect(describeLaunchError("auth_expired", false).titleKey).toBe("authErr.auth_expired.title");
  });
  it("treats unknown codes as unknown", () => {
    const v = describeLaunchError("weird", false);
    expect(v.code).toBe("unknown");
    expect(v.action).toBe("logs");
  });
});
