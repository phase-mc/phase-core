import { describe, expect, it } from "vitest";
import type { Track } from "./mp4";
import { contain, cover, cut, soundFrames, starts } from "./vertical";

const track = (scale: number, durations: number[], keys: number[] = []): Track => ({
  kind: "vide",
  scale,
  width: 1920,
  height: 1080,
  description: new Uint8Array(),
  samples: durations.map((duration, i) => ({ offset: i, size: 1, duration, key: keys.includes(i) })),
});

describe("vertical", () => {
  it("крупный план берёт полосу 9:16 и слушается сдвига", () => {
    expect(cover(1920, 1080, 1080, 1920)).toEqual({ x: 656.25, y: 0, w: 607.5, h: 1080 });
    expect(cover(1920, 1080, 1080, 1920, 0).x).toBe(0);
    expect(cover(1920, 1080, 1080, 1920, 5).x).toBe(1312.5);
  });

  it("целый кадр встаёт по центру", () => {
    expect(contain(1920, 1080, 1080, 1920)).toEqual({ x: 0, y: 656.25, w: 1080, h: 607.5 });
  });

  it("отрезок начинается с нужного кадра, а раскодирование — с ключевого перед ним", () => {
    const t = track(10, [1, 1, 1, 1, 1, 1], [0, 3]);
    expect(starts(t)).toEqual([0, 100000, 200000, 300000, 400000, 500000, 600000]);
    expect(cut(t, 0, 0.6)).toMatchObject({ first: 0, end: 6, decodeFrom: 0 });
    expect(cut(t, 0.25, 0.5)).toMatchObject({ first: 2, end: 5, decodeFrom: 0 });
    expect(cut(t, 0.4, 99)).toMatchObject({ first: 4, end: 6, decodeFrom: 3 });
    expect(cut(t, 99, 0)).toMatchObject({ first: 5, end: 6, decodeFrom: 3 });
  });

  it("звук берётся целыми пакетами того же отрезка", () => {
    const t = track(1000, [100, 100, 100, 100]);
    const got = soundFrames(new Uint8Array([1, 2, 3, 4]), t, 0.1, 0.3).map((f) => f.data[0]);
    expect(got).toEqual([2, 3]);
  });
});
