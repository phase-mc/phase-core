import { describe, expect, it } from "vitest";
import { TONES, toneOf } from "./tone";

describe("toneOf", () => {
  it("maps hues onto the Regolith accent tones", () => {
    expect(toneOf(10)).toBe(TONES.coral);
    expect(toneOf(350)).toBe(TONES.coral);
    expect(toneOf(40)).toBe(TONES.sun);
    expect(toneOf(160)).toBe(TONES.mint);
    expect(toneOf(226)).toBe(TONES.ice);
  });
  it("keeps lilac hues neutral", () => {
    expect(toneOf(268)).toBe(TONES.bone);
    expect(toneOf(300)).toBe(TONES.bone);
  });
  it("wraps and tolerates bad input", () => {
    expect(toneOf(-320)).toBe(toneOf(40));
    expect(toneOf(Number.NaN)).toBe(TONES.coral);
  });
});
