import { describe, expect, it } from "vitest";
import type { ContinueItem } from "./api/types";
import { cardKey, continueCards, isQuickAddress, pickCurrent } from "./continue";

const world = (target: string, lastPlayedAt: number | null): ContinueItem => ({
  kind: "world",
  target,
  name: target,
  icon: null,
  cover: null,
  lastPlayedAt,
  gameMode: 0,
  hardcore: false,
  day: 1,
  version: "1.21.1",
  address: null,
});
const server = (target: string, lastPlayedAt: number | null): ContinueItem => ({
  ...world(target, lastPlayedAt),
  kind: "server",
  gameMode: null,
  hardcore: null,
  day: null,
  version: null,
  address: target,
});

describe("isQuickAddress", () => {
  it("accepts host and host:port like the backend", () => {
    expect(isQuickAddress("play.example.org")).toBe(true);
    expect(isQuickAddress("192.168.1.24:25565")).toBe(true);
    expect(isQuickAddress("home.lan:1")).toBe(true);
  });
  it("rejects bad characters, ports and lengths", () => {
    expect(isQuickAddress("")).toBe(false);
    expect(isQuickAddress("bad host")).toBe(false);
    expect(isQuickAddress("host:0")).toBe(false);
    expect(isQuickAddress("host:65536")).toBe(false);
    expect(isQuickAddress("-host")).toBe(false);
    expect(isQuickAddress("a".repeat(256))).toBe(false);
  });
});

describe("continueCards", () => {
  it("sorts by time, keeps servers without time last in backend order and limits to five", () => {
    const items = [
      server("lan.one", null),
      world("Old", 100),
      world("New", 900),
      server("srv.two", 500),
      server("lan.three", null),
      world("Mid", 300),
      world("Oldest", 50),
    ];
    expect(continueCards(items).map((c) => c.target)).toEqual(["New", "srv.two", "Mid", "Old", "Oldest"]);
    expect(continueCards(items, 7).map((c) => c.target).slice(-2)).toEqual(["lan.one", "lan.three"]);
  });
  it("drops duplicates and servers that cannot be joined directly", () => {
    const items = [world("A", 5), world("A", 4), server("bad address", 9), server("ok.host:25565", 1)];
    expect(continueCards(items).map(cardKey)).toEqual(["world:A", "server:ok.host:25565"]);
  });
  it("keeps a world and a server with the same target apart", () => {
    expect(continueCards([world("same", 2), server("same", 1)]).length).toBe(2);
  });
});

describe("pickCurrent", () => {
  const cards = [world("A", 3), world("B", 2)];
  it("follows the selection while it exists and falls back to the first card", () => {
    expect(pickCurrent(cards, "world:B")?.target).toBe("B");
    expect(pickCurrent(cards, "world:Gone")?.target).toBe("A");
    expect(pickCurrent(cards, null)?.target).toBe("A");
    expect(pickCurrent([], "world:A")).toBeNull();
  });
});
