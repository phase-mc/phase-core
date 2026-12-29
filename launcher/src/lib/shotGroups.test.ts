import { describe, expect, it } from "vitest";
import type { ScreenshotInfo } from "./api";
import { groupShots, neighbour } from "./shotGroups";

const shot = (file: string, takenAt: number): ScreenshotInfo => ({ profileId: "p", file, takenAt, width: 1, height: 1, sizeBytes: 1 });

describe("groupShots", () => {
  it("делит по месяцам, новые первыми", () => {
    const g = groupShots([shot("a", new Date(2026, 10, 2).getTime()), shot("b", new Date(2026, 11, 1).getTime()), shot("c", new Date(2026, 10, 20).getTime())]);
    expect(g.map((x) => x.shots.map((s) => s.file))).toEqual([["b"], ["c", "a"]]);
  });
  it("один и тот же месяц разных лет — разные группы", () => {
    expect(groupShots([shot("a", new Date(2025, 11, 5).getTime()), shot("b", new Date(2026, 11, 5).getTime())])).toHaveLength(2);
  });
  it("пусто — пусто", () => expect(groupShots([])).toEqual([]));
});

describe("neighbour", () => {
  const list = [shot("a", 3), shot("b", 2), shot("c", 1)];
  it("берёт следующий, у последнего — предыдущий", () => {
    expect(neighbour(list, "a")).toBe("b");
    expect(neighbour(list, "c")).toBe("b");
    expect(neighbour([list[0]], "a")).toBeNull();
  });
});
