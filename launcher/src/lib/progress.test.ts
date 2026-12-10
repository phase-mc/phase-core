import { describe, expect, it } from "vitest";
import { overallPercent } from "./progress";

describe("overallPercent", () => {
  it("is 0 without progress", () => {
    expect(overallPercent(null)).toBe(0);
  });
  it("counts finished stages and the current part", () => {
    expect(overallPercent({ profileId: "p", stage: "java", current: 0, total: 1, detail: null })).toBe(0);
    expect(overallPercent({ profileId: "p", stage: "libraries", current: 9, total: 18, detail: null })).toBe(25);
    expect(overallPercent({ profileId: "p", stage: "launch", current: 1, total: 1, detail: null })).toBe(100);
  });
  it("tolerates zero totals and overflow", () => {
    expect(overallPercent({ profileId: "p", stage: "assets", current: 5, total: 0, detail: null })).toBe(34);
    expect(overallPercent({ profileId: "p", stage: "assets", current: 99, total: 10, detail: null })).toBe(70);
  });
});
