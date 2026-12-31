import { describe, expect, it } from "vitest";
import type { Playtime, PlaySpan } from "./api/types";
import { axis, byProfile, earlier, edges, fill, report } from "./playtime";

const at = (d: number, h = 0, min = 0, month = 11) => new Date(2026, month, d, h, min).getTime();
const span = (profileId: string, start: number, end: number): PlaySpan => ({ profileId, start, end });
const NOW = at(31, 20);
const data = (spans: PlaySpan[], since = at(1)): Playtime => ({ since, spans, live: false });

describe("границы", () => {
  it("последний день — сегодня, полночь местная", () => {
    const w = edges("week", NOW);
    expect(w).toHaveLength(8);
    expect(w[0]).toBe(at(25));
    expect(w[6]).toBe(at(31));
    expect(w[7]).toBe(new Date(2027, 0, 1).getTime());
    expect(edges("month", NOW)[0]).toBe(at(2));
  });
  it("год — двенадцать месяцев с текущим", () => {
    const y = edges("year", NOW);
    expect(y).toHaveLength(13);
    expect(y[0]).toBe(new Date(2026, 0, 1).getTime());
    expect(y[12]).toBe(new Date(2027, 0, 1).getTime());
  });
});

describe("отчёт", () => {
  it("игра через полночь делится между днями", () => {
    const r = report(data([span("a", at(29, 23, 30), at(30, 1))]), null, "week", NOW);
    expect(r.buckets.map((b) => b.sec)).toEqual([0, 0, 0, 0, 1800, 3600, 0]);
    expect([r.sec, r.days]).toEqual([5400, 2]);
    expect(r.best).toEqual({ start: at(30), sec: 3600 });
  });
  it("начавшееся до периода считается только внутри него", () => {
    expect(report(data([span("a", at(24, 23), at(25, 2))]), null, "week", NOW).sec).toBe(7200);
  });
  it("один профиль — без чужого времени", () => {
    const d = data([span("a", at(30, 1), at(30, 2)), span("b", at(30, 3), at(30, 5))]);
    expect(report(d, "a", "week", NOW).sec).toBe(3600);
    expect(report(d, null, "week", NOW).sec).toBe(10_800);
  });
  it("дни до начала учёта неизвестны, а не пусты", () => {
    const r = report(data([], at(29, 15)), null, "week", NOW);
    expect(r.buckets.map((b) => b.known)).toEqual([false, false, false, false, true, true, true]);
    expect(r.buckets.map((b) => b.partial)).toEqual([false, false, false, false, true, false, false]);
    expect([r.sec, r.days, r.best]).toEqual([0, 0, null]);
  });
  it("за год столбцы — месяцы, а дни и лучший день — по дням", () => {
    const d = data([span("a", at(3, 10, 0, 10), at(3, 12, 0, 10)), span("a", at(4, 10, 0, 10), at(4, 11, 0, 10)), span("a", at(30, 1), at(30, 2))], 1);
    const r = report(d, null, "year", NOW);
    expect(r.buckets.map((b) => b.sec)).toEqual([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 10_800, 3600]);
    expect(r.days).toBe(3);
    expect(r.best).toEqual({ start: at(3, 0, 0, 10), sec: 7200 });
  });
  it("короткие отрезки не теряют секунды по одной", () => {
    const parts = Array.from({ length: 10 }, (_, i) => span("a", at(30) + i * 2000, at(30) + i * 2000 + 1500));
    expect(fill(parts, [at(30), at(31)])).toEqual([15]);
  });
});

describe("профили", () => {
  const d = data([span("a", at(30, 1), at(30, 2)), span("gone", at(30, 3), at(30, 6)), span("", at(29, 3), at(29, 4)), span("a", at(1, 1), at(1, 2))]);
  it("больше — выше, удалённые вместе", () => {
    expect(byProfile(d, [{ id: "b" }, { id: "a" }], "week", NOW)).toEqual([
      { id: null, sec: 14_400 },
      { id: "a", sec: 3600 },
    ]);
  });
  it("до учёта — сумма профиля без посчитанного по дням", () => {
    expect(earlier(d, [{ id: "a", playtimeSec: 10_000 }, { id: "b", playtimeSec: 50 }])).toBe(2850);
    expect(earlier(d, [{ id: "a", playtimeSec: 100 }])).toBe(0);
  });
  it("идущая игра в сумму профиля ещё не вошла", () => {
    expect(earlier({ ...d, live: true }, [{ id: "a", playtimeSec: 10_000 }])).toBe(6400);
  });
});

describe("шкала", () => {
  it("ровные отметки, не больше четырёх, выше столбца", () => {
    expect(axis(0)).toEqual([900]);
    expect(axis(3000)).toEqual([900, 1800, 2700, 3600]);
    expect(axis(3 * 3600 + 1)).toEqual([3600, 7200, 10_800, 14_400]);
    for (const s of [1, 5000, 40_000, 86_400, 900_000, 9_000_000]) {
      const a = axis(s);
      expect(a.length).toBeLessThanOrEqual(4);
      expect(a[a.length - 1]).toBeGreaterThanOrEqual(s);
    }
  });
});
