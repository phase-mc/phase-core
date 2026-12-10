import { describe, expect, it } from "vitest";
import { codeProblem, compactCode, MAX_CODE_BYTES, plural, reasonOf } from "./configs";

const VECTOR =
  "PHASE1:eNodTUEKwkAM_IrkvIqCp31FwQfIuk27i9tsaVKxlII37_7Ff9QfmW0gGTIzzMzAPmDnwJ4M3CPVYKEPjnHvMzWxBQPkOlR2_azf31v3taselfLOeyRRJXrUN4z1RaZUrG1yzEp1uR4TMtgZmn4DJHdLqCUyjGiAUSRSW6RlSyieJ9izgWm77F1JPB2O2kc-5EHjJffXhI3AovMHlJdCAw";

describe("codeProblem", () => {
  it("accepts the contract vector, also wrapped across lines", () => {
    expect(codeProblem(VECTOR)).toBeNull();
    expect(codeProblem(`  ${VECTOR.slice(0, 30)}\n${VECTOR.slice(30)}  `)).toBeNull();
    expect(compactCode(` ${VECTOR.slice(0, 30)}\n ${VECTOR.slice(30)}`)).toBe(VECTOR);
  });
  it("names the problem", () => {
    expect(codeProblem("")).toBe("empty");
    expect(codeProblem("  \n ")).toBe("empty");
    expect(codeProblem("hello")).toBe("prefix");
    expect(codeProblem("phase1:abc")).toBe("prefix");
    expect(codeProblem("PHASE1:ab+c/")).toBe("chars");
    expect(codeProblem("PHASE1:")).toBe("chars");
    expect(codeProblem(`PHASE1:${"A".repeat(MAX_CODE_BYTES)}`)).toBe("too_long");
  });
});

describe("reasonOf", () => {
  it("reads the backend reason only from invalid_input", () => {
    expect(reasonOf({ code: "invalid_input", message: "corrupt: Код повреждён" })).toBe("corrupt");
    expect(reasonOf({ code: "invalid_input", message: "Проверь ввод" })).toBeNull();
    expect(reasonOf({ code: "io", message: "corrupt: x" })).toBeNull();
    expect(reasonOf(null)).toBeNull();
  });
});

describe("plural", () => {
  it("picks Russian and English forms", () => {
    const ru = "модуль|модуля|модулей|модуля";
    expect([1, 2, 5, 11, 21, 22, 25, 0].map((n) => plural(n, ru, "ru"))).toEqual([
      "модуль", "модуля", "модулей", "модулей", "модуль", "модуля", "модулей", "модулей",
    ]);
    expect([1, 2, 0].map((n) => plural(n, "module|modules", "en"))).toEqual(["module", "modules", "modules"]);
    expect(plural(3, "x", "ru")).toBe("x");
  });
});
