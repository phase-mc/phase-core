import { describe, expect, it } from "vitest";
import type { ModProblem, ModProblemKind } from "./api/types";
import { en } from "./i18n/en";
import { ru } from "./i18n/ru";
import { describeProblem, humanVersion } from "./modProblems";

const WORDS = { or: " / ", newer: (v: string) => `${v}+` };
const KINDS: ModProblemKind[] = ["missing", "disabled", "version", "conflict", "game", "loader", "java"];
const problem = (kind: ModProblemKind, more: Partial<ModProblem> = {}): ModProblem => ({
  kind,
  file: "a.jar",
  id: "a",
  name: "A",
  need: "lib",
  needName: "Lib",
  wants: [">=2"],
  found: null,
  needFile: null,
  fixFile: null,
  ...more,
});

describe("describeProblem", () => {
  it("has a text in both languages for every kind and fills all its places", () => {
    for (const kind of KINDS) {
      for (const wants of [[], [">=2", "<1"]]) {
        const v = describeProblem(problem(kind, { wants }), WORDS);
        for (const dict of [ru, en]) {
          const text = (dict.modcheck as unknown as Record<string, string>)[v.key];
          expect(typeof text, `${v.key}`).toBe("string");
          for (const [, name] of text.matchAll(/\{(\w+)\}/g)) expect(name in v.params, `${v.key}: ${name}`).toBe(true);
        }
      }
    }
  });
  it("installs what is missing and replaces the file of a wrong version", () => {
    expect(describeProblem(problem("missing"), WORDS).target).toEqual({ need: "lib", wants: [">=2"], replace: null });
    expect(describeProblem(problem("version", { needFile: "lib-1.jar" }), WORDS).target).toEqual({ need: "lib", wants: [">=2"], replace: "lib-1.jar" });
  });
  it("looks for the mod itself when it is made for another game version", () => {
    expect(describeProblem(problem("game", { need: "minecraft" }), WORDS).target).toEqual({ need: "a", wants: [], replace: "a.jar" });
  });
  it("turns on a disabled mod only when its file is known", () => {
    expect(describeProblem(problem("disabled"), WORDS).fix).toBeNull();
    expect(describeProblem(problem("disabled", { fixFile: "lib.jar.disabled" }), WORDS).fix).toBe("enable");
  });
  it("says versions in plain words and leaves complex ones alone", () => {
    const say = (w: string) => humanVersion(w, WORDS);
    expect(["1.2", ">=2.0", ">=1.21-", "~1.21.1", "^3", "0.9.x", ">=1.0.0-beta.2"].map(say)).toEqual(["1.2", "2.0+", "1.21+", "1.21.1", "3", "0.9.x", "1.0.0-beta.2+"]);
    expect([">=1 <2", "<=3", "*"].map(say)).toEqual([">=1 <2", "<=3", "*"]);
  });
});
