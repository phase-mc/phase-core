import { describe, expect, it } from "vitest";
import type { ServerInfo } from "./api";
import { addressKey, isTaken, neighbour } from "./servers";

const server = (index: number, address: string): ServerInfo => ({ index, address, name: address, icon: null, lastJoinedAt: null, quickPlay: true, hidden: false });
// Место 1 занято скрытой записью: в списке её нет.
const list = [server(0, "Play.Example.com"), server(2, "b.net:25570"), server(3, "c.net")];

describe("серверы", () => {
  it("адрес сравнивается без регистра и порта по умолчанию", () => {
    expect(addressKey(" PLAY.example.com:25565 ")).toBe("play.example.com");
    expect(isTaken(list, "play.example.com:25565", null)).toBe(true);
    expect(isTaken(list, "play.example.com:25565", 0)).toBe(false);
    expect(isTaken(list, "b.net", null)).toBe(false);
  });

  it("соседнее место берётся из видимого списка", () => {
    expect(neighbour(list, 0, 1)).toBe(2);
    expect(neighbour(list, 2, -1)).toBe(0);
    expect(neighbour(list, 0, -1)).toBeNull();
    expect(neighbour(list, 3, 1)).toBeNull();
    expect(neighbour(list, 9, 1)).toBeNull();
  });
});
