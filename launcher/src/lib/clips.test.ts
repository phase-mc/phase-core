import { describe, expect, it } from "vitest";
import { posterTime } from "./clips";
import { formatLength } from "./format";

describe("клипы", () => {
  it("длина — минуты и секунды, доли отбрасываются", () => {
    expect([0, 7.9, 30.4, 62, 600].map(formatLength)).toEqual(["0:00", "0:07", "0:30", "1:02", "10:00"]);
    expect(formatLength(-1)).toBe("0:00");
  });
  it("обложка — ближе к концу, без длины — первый кадр", () => {
    expect(posterTime(30)).toBe(22.5);
    expect([0, NaN, Infinity].map(posterTime)).toEqual([0, 0, 0]);
  });
});
