import crescent from "../assets/capes/crescent.png";
import eclipse from "../assets/capes/eclipse.png";
import fullMoon from "../assets/capes/full-moon.png";
import newMoon from "../assets/capes/new-moon.png";
import phaseDefault from "../assets/skins/phase-default.png";

/** Встроенные плащи Phase (те же файлы встраивает бэкенд). */
export const BUILTIN_CAPES: Record<string, string> = {
  "new-moon": newMoon,
  crescent,
  "full-moon": fullMoon,
  eclipse,
};

export const BUILTIN_CAPE_IDS = ["new-moon", "crescent", "full-moon", "eclipse"] as const;
export type BuiltinCapeId = (typeof BUILTIN_CAPE_IDS)[number];

export const BUILTIN_SKIN_ID = "phase-default";
export const BUILTIN_SKIN = phaseDefault;
