import { expect, test } from "vitest";
import type { WorldBackup, WorldInfo } from "./api";
import { groupBackups } from "./backups";

const world = (folder: string): WorldInfo => ({ folder, name: folder.toUpperCase(), lastPlayed: 1, gameMode: 0, hardcore: false, day: 1, version: null, icon: null });
const copy = (w: string, createdAt: number): WorldBackup => ({ world: w, id: `${createdAt}-manual`, createdAt, kind: "manual", sizeBytes: 1 });

test("копии ложатся к своим мирам, новые сверху", () => {
  const rows = groupBackups([world("a"), world("b")], [copy("a", 1), copy("a", 3), copy("b", 2)]);
  expect(rows.map((r) => [r.name, r.backups.map((b) => b.createdAt)])).toEqual([
    ["A", [3, 1]],
    ["B", [2]],
  ]);
});

test("копии удалённого мира не теряются", () => {
  const rows = groupBackups([world("a")], [copy("gone", 5)]);
  expect(rows[1]).toMatchObject({ folder: "gone", name: "gone", world: null });
  expect(rows[1].backups).toHaveLength(1);
});
