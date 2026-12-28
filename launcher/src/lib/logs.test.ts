import { describe, expect, it } from "vitest";
import { errorStarts, findLines, nextOf } from "./logs";

const LOG = [
  "[12:00:00] [main/INFO]: Loading",
  "[12:00:01] [main/ERROR]: Mod failed",
  "java.lang.RuntimeException: boom",
  "\tat a.b.C.d(C.java:1)",
  "Caused by: java.lang.NullPointerException",
  "\t... 12 more",
  "[12:00:02] [main/WARN]: careful",
  "[12:00:03] [main/ERROR]: Second",
  "[12:00:04] [main/ERROR]: Third",
];

describe("logs", () => {
  it("counts an error with its stack trace once", () => {
    expect(errorStarts(LOG)).toEqual([1, 7, 8]);
    expect(errorStarts([])).toEqual([]);
  });
  it("finds lines without regard to case", () => {
    expect(findLines(LOG, " MAIN/warn ")).toEqual([6]);
    expect(findLines(LOG, "  ")).toEqual([]);
  });
  it("goes round the list both ways", () => {
    expect(nextOf([1, 7, 8], null)).toBe(1);
    expect(nextOf([1, 7, 8], 1)).toBe(7);
    expect(nextOf([1, 7, 8], 8)).toBe(1);
    expect(nextOf([1, 7, 8], 1, true)).toBe(8);
    expect(nextOf([], null)).toBeNull();
  });
});
