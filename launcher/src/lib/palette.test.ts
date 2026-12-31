import { describe, expect, it } from "vitest";
import { filterItems, fuzzyScore, normalize, otherLayout, stepIndex } from "./palette";

describe("fuzzyScore", () => {
  it("matches substrings, letters in order and nothing else", () => {
    expect(fuzzyScore("роща", "Берёзовая роща")).not.toBeNull();
    expect(fuzzyScore("брз", "Берёзовая роща")).not.toBeNull();
    expect(fuzzyScore("зб", "Берёзовая роща")).toBeNull();
    expect(fuzzyScore("xyz", "Профили")).toBeNull();
  });
  it("treats ё as е and ignores case", () => {
    expect(normalize("  Берёзовая   РОЩА ")).toBe("березовая роща");
    expect(fuzzyScore("берез", "Берёзовая роща")).not.toBeNull();
  });
  it("ranks substring above scattered letters and word start above the middle", () => {
    const sub = fuzzyScore("бер", "Берёзовая роща")!;
    const scattered = fuzzyScore("бвр", "Берёзовая роща")!;
    expect(sub).toBeGreaterThan(scattered);
    expect(fuzzyScore("ро", "Берёзовая роща")!).toBeGreaterThan(fuzzyScore("ро", "Кроны")!);
    expect(fuzzyScore("сеть", "Сеть")!).toBeGreaterThan(fuzzyScore("сеть", "Сетевая игра · Сеть")!);
  });
  it("accepts every word of a multi-word query in any order", () => {
    expect(fuzzyScore("роща берез", "Берёзовая роща")).not.toBeNull();
  });
  it("returns 0 for an empty query", () => {
    expect(fuzzyScore("  ", "Что угодно")).toBe(0);
  });
});

describe("otherLayout", () => {
  it("читает запрос в другой раскладке", () => {
    expect(otherLayout("yfcnhjqrb")).toBe("настройки");
    expect(otherLayout("Ыщвшгь 5")).toBe("sodium 5");
    expect(otherLayout("ё«»")).toBe("ё«»");
  });
});

describe("filterItems", () => {
  const items = [
    { title: "Играть" },
    { title: "Профили" },
    { title: "Каталог", keywords: "catalog modrinth моды" },
    { title: "Гардероб", keywords: "skins скины плащи" },
    { title: "Сеть", keywords: "phase lan" },
  ];
  it("keeps the original order for an empty query", () => {
    expect(filterItems(items, "").map((i) => i.title)).toEqual(items.map((i) => i.title));
  });
  it("drops non-matching items and sorts the best first", () => {
    expect(filterItems(items, "про").map((i) => i.title)).toEqual(["Профили"]);
    expect(filterItems(items, "скины").map((i) => i.title)).toEqual(["Гардероб"]);
    expect(filterItems(items, "lan").map((i) => i.title)).toEqual(["Сеть"]);
  });
  it("prefers a title hit over a keyword hit", () => {
    const list = [{ title: "Моды профиля" }, { title: "Каталог", keywords: "моды" }];
    expect(filterItems(list, "моды").map((i) => i.title)).toEqual(["Моды профиля", "Каталог"]);
  });
});

describe("stepIndex", () => {
  it("wraps around and handles an empty list", () => {
    expect(stepIndex(-1, 1, 3)).toBe(0);
    expect(stepIndex(-1, -1, 3)).toBe(2);
    expect(stepIndex(2, 1, 3)).toBe(0);
    expect(stepIndex(0, -1, 3)).toBe(2);
    expect(stepIndex(0, 1, 0)).toBe(-1);
  });
});
