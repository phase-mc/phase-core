import type { CoreModStatus, Profile } from "../../lib/api";
import { t } from "../../lib/i18n/index.svelte";

export type CoreTone = "ok" | "pending" | "warn" | "off";

/** Мод ядра нужен только другому пресету: в этом профиле запуск его не поставит. */
export function notInPreset(c: CoreModStatus, preset: Profile["fpsPreset"]): boolean {
  return c.presetOnly !== null && c.presetOnly !== preset && (c.state === "missing" || c.state === "disabled");
}

/** Сводка FPS-ядра профиля для инспектора и обзора. */
export function coreSummary(profile: Profile, core: CoreModStatus[] | null): { text: string; tone: CoreTone } {
  if (!profile.core) return { text: t("profiles.inspector.coreOff"), tone: "off" };
  if (!core) return { text: "…", tone: "pending" };
  const relevant = core.filter((c) => c.state !== "disabled" && !notInPreset(c, profile.fpsPreset));
  const installed = relevant.filter((c) => c.state === "installed").length;
  if (installed === 0) return { text: t("profiles.inspector.corePending"), tone: "pending" };
  const unavailable = relevant.some((c) => c.state === "unavailable");
  return {
    text: t("profiles.inspector.coreReady", { n: installed, total: relevant.length }),
    tone: unavailable ? "warn" : installed === relevant.length ? "ok" : "pending",
  };
}
