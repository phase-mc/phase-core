import type { WorldBackup, WorldInfo } from "./api";

export interface WorldRow {
  folder: string;
  name: string;
  /** `null` — мира в папке уже нет, остались только копии. */
  world: WorldInfo | null;
  /** Новые сверху. */
  backups: WorldBackup[];
}

/** Миры в порядке списка, за ними удалённые миры, у которых остались копии. */
export function groupBackups(worlds: WorldInfo[], backups: WorldBackup[]): WorldRow[] {
  const byWorld = new Map<string, WorldBackup[]>();
  for (const b of [...backups].sort((a, z) => z.createdAt - a.createdAt)) {
    byWorld.set(b.world, [...(byWorld.get(b.world) ?? []), b]);
  }
  const rows: WorldRow[] = worlds.map((w) => ({ folder: w.folder, name: w.name, world: w, backups: byWorld.get(w.folder) ?? [] }));
  const known = new Set(worlds.map((w) => w.folder));
  for (const [folder, list] of byWorld) if (!known.has(folder)) rows.push({ folder, name: folder, world: null, backups: list });
  return rows;
}
