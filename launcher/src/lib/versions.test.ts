import { describe, expect, it } from "vitest";
import type { GameVersion } from "./api";
import { groupVersions, isOlder, suggestedVersion, versionYear, worldIsNewer } from "./versions";

const v = (id: string, phaseMod = false): GameVersion => ({ id, phaseMod, recommended: phaseMod, releaseTime: "2024-08-08T12:00:00+00:00" });
const LIST = [v("26.4.1"), v("1.21.11"), v("1.21.1", true), v("1.20.1")];

describe("game versions", () => {
  it("tells a world written by a newer game", () => {
    expect(worldIsNewer("1.21.8", "1.21.1")).toBe(true);
    expect(worldIsNewer("1.21.1", "1.21.11")).toBe(false);
    expect(worldIsNewer("1.21.1 Release", "1.21.1")).toBe(false);
    expect(worldIsNewer("26.4-pre1", "1.21.11")).toBe(true);
    expect(worldIsNewer("25w14a", "26.4.1")).toBe(true);
    expect(worldIsNewer(null, "1.16.5")).toBe(false);
  });

  it("puts versions with the Phase mod first and keeps the order inside", () => {
    const g = groupVersions(LIST, "");
    expect(g.map((x) => x.items.map((i) => i.id))).toEqual([["1.21.1"], ["26.4.1", "1.21.11", "1.20.1"]]);
  });
  it("finds by the beginning and by a later part, without empty groups", () => {
    expect(groupVersions(LIST, " 1.21 ").flatMap((x) => x.items.map((i) => i.id))).toEqual(["1.21.1", "1.21.11"]);
    expect(groupVersions(LIST, "20").flatMap((x) => x.items.map((i) => i.id))).toEqual(["1.20.1"]);
    expect(groupVersions(LIST, "9.9")).toEqual([]);
  });
  it("suggests the newest version that has the mod", () => {
    expect(suggestedVersion(LIST)).toBe("1.21.1");
    expect(suggestedVersion([v("26.4.1")])).toBe("1.21.1");
    expect(versionYear(LIST[0])).toBe("2024");
  });
});

describe("isOlder", () => {
  it("compares versions as numbers", () => {
    expect(isOlder("1.21.9", "1.21.11")).toBe(true);
    expect(isOlder("1.21.11", "26.1")).toBe(true);
    expect(isOlder("1.21", "1.21.1")).toBe(true);
    expect(isOlder("1.21.1", "1.21.1")).toBe(false);
    expect(isOlder("26.4.1", "26.4")).toBe(false);
  });
});
