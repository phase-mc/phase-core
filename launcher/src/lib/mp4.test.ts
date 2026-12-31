import { describe, expect, it } from "vitest";
import { avcConfig, avcDescription, concat, readTracks, writeMp4, type NewTrack } from "./mp4";

const avcC = new Uint8Array([1, 0x64, 0, 0x2a, 0xff, 0xe1, 0, 1, 0x67, 1, 0, 1, 0x68]);
const video: NewTrack = {
  kind: "vide",
  scale: 90000,
  width: 1080,
  height: 1920,
  description: avcDescription(avcC, 1080, 1920),
  frames: [
    { data: new Uint8Array([1, 2, 3]), duration: 1500, key: true },
    { data: new Uint8Array([4]), duration: 1500, key: false },
    { data: new Uint8Array([5, 6]), duration: 3000, key: true },
  ],
};
const sound: NewTrack = {
  kind: "soun",
  scale: 48000,
  width: 0,
  height: 0,
  description: new Uint8Array([0, 0, 0, 16, 0x73, 0x74, 0x73, 0x64, 0, 0, 0, 0, 0, 0, 0, 0]),
  frames: [
    { data: new Uint8Array([9, 9]), duration: 1024, key: true },
    { data: new Uint8Array([8, 8, 8]), duration: 1024, key: true },
  ],
};

describe("mp4", () => {
  it("читает то, что записал", () => {
    const file = concat(...writeMp4([video, sound]));
    const got = readTracks(file);
    const bytes = (t: typeof got.video) => t.samples.map((s) => [...file.subarray(s.offset, s.offset + s.size)]);
    expect(bytes(got.video)).toEqual([[1, 2, 3], [4], [5, 6]]);
    expect(got.video.samples.map((s) => [s.duration, s.key])).toEqual([[1500, true], [1500, false], [3000, true]]);
    expect([got.video.scale, got.video.width, got.video.height]).toEqual([90000, 1080, 1920]);
    expect(bytes(got.sound!)).toEqual([[9, 9], [8, 8, 8]]);
    expect(got.sound!.samples.every((s) => s.key && s.duration === 1024)).toBe(true);
    expect(got.sound!.description).toEqual(sound.description);
  });

  it("достаёт настройку H.264", () => {
    const cfg = avcConfig(readTracks(concat(...writeMp4([video]))).video);
    expect(cfg.codec).toBe("avc1.64002a");
    expect(cfg.description).toEqual(avcC);
  });

  it("порченый файл — ошибка, а не зависание", () => {
    const good = concat(...writeMp4([video, sound]));
    for (let n = 0; n < good.length - 11; n += 7) expect(() => readTracks(good.slice(0, n))).toThrow();
    for (let at = 0; at < good.length; at += 3) {
      const file = good.slice();
      file[at] ^= 0xff;
      try {
        readTracks(file);
      } catch (e) {
        expect(e).toBeInstanceOf(Error);
      }
    }
  });
});
