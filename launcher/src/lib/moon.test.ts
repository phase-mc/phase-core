import { describe, expect, it } from "vitest";
import { easeOutCubic, moonPath } from "./moon";

describe("moonPath", () => {
  it("is empty at new moon", () => {
    expect(moonPath(0, 13, 11.5)).toBe("");
    expect(moonPath(-1, 13, 11.5)).toBe("");
    expect(moonPath(Number.NaN, 13, 11.5)).toBe("");
  });
  it("is a full disc at full moon", () => {
    expect(moonPath(1, 13, 11.5)).toBe("M13,1.5 A11.5,11.5 0 1 1 13,24.5 A11.5,11.5 0 1 1 13,1.5 Z");
    expect(moonPath(2, 13, 11.5)).toBe(moonPath(1, 13, 11.5));
  });
  it("draws a crescent before the half and a gibbous moon after it", () => {
    expect(moonPath(0.25, 10, 8)).toBe("M10,2 A8,8 0 0 1 10,18 A4,8 0 0 0 10,2 Z");
    expect(moonPath(0.75, 10, 8)).toBe("M10,2 A8,8 0 0 1 10,18 A4,8 0 0 1 10,2 Z");
    expect(moonPath(0.5, 10, 8)).toBe("M10,2 A8,8 0 0 1 10,18 A0,8 0 0 0 10,2 Z");
  });
});

describe("easeOutCubic", () => {
  it("is clamped and monotonic", () => {
    expect(easeOutCubic(-1)).toBe(0);
    expect(easeOutCubic(0)).toBe(0);
    expect(easeOutCubic(1)).toBe(1);
    expect(easeOutCubic(3)).toBe(1);
    expect(easeOutCubic(0.5)).toBeGreaterThan(0.5);
  });
});
