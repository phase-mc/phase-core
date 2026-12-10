// Категории каталога Modrinth по типу контента: короткий список того, что реально ищут для 1.21.1.
// Значения — слаги Modrinth (facet `categories:<slug>`), подписи — в словаре `catalog.cat.<slug>`.
import type { CatalogKind, ContentKind } from "./api";

export const CATALOG_KINDS: CatalogKind[] = ["mod", "shader", "resourcepack", "modpack"];

export const CATEGORIES: Record<CatalogKind, string[]> = {
  mod: [
    "optimization",
    "utility",
    "decoration",
    "adventure",
    "worldgen",
    "technology",
    "magic",
    "storage",
    "food",
    "game-mechanics",
    "transportation",
    "equipment",
    "mobs",
    "social",
    "management",
    "library",
  ],
  shader: [
    "vanilla-like",
    "semi-realistic",
    "realistic",
    "fantasy",
    "cartoon",
    "potato",
    "low",
    "medium",
    "high",
    "shadows",
    "reflections",
    "colored-lighting",
    "pbr",
    "path-tracing",
  ],
  resourcepack: [
    "vanilla-like",
    "realistic",
    "simplistic",
    "themed",
    "gui",
    "fonts",
    "audio",
    "blocks",
    "items",
    "entities",
    "combat",
    "tweaks",
    "utility",
    "16x",
    "32x",
  ],
  modpack: [
    "optimization",
    "lightweight",
    "adventure",
    "multiplayer",
    "technology",
    "magic",
    "quests",
    "combat",
    "kitchen-sink",
    "challenging",
  ],
};

/** Тип контента профиля для вкладки каталога; модпак в профиль не ставится. */
export function contentKindOf(kind: CatalogKind): ContentKind | null {
  return kind === "modpack" ? null : kind;
}
