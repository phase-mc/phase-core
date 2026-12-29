// Комната Phase LAN: каким профилем войти в мир друга.
import type { LanSession, Profile } from "./api/types";

export type GuestSession = Extract<LanSession, { role: "guest" }>;
export type HostSession = Extract<LanSession, { role: "host" }>;

/**
 * Профиль с версией друга: активный, иначе тот, в который играли последним. Версия неизвестна —
 * активный; подходящего нет — null, тогда его нужно создать.
 */
export function friendProfile(room: GuestSession, profiles: Profile[], activeId: string): Profile | null {
  const active = profiles.find((p) => p.id === activeId) ?? null;
  if (!room.mcVersion || active?.mcVersion === room.mcVersion) return active;
  const same = profiles.filter((p) => p.mcVersion === room.mcVersion);
  return same.sort((a, b) => (b.lastPlayedAt ?? 0) - (a.lastPlayedAt ?? 0))[0] ?? null;
}
