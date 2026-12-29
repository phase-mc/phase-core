import { describe, expect, it } from "vitest";
import type { Profile } from "./api/types";
import { friendProfile, type GuestSession } from "./room";

const profile = (id: string, mcVersion: string, lastPlayedAt: number | null = null) => ({ id, mcVersion, lastPlayedAt }) as Profile;
const room = (mcVersion: string | null): GuestSession => ({ role: "guest", online: true, address: "127.0.0.1:25570", world: "Мир", mcVersion, hostName: null });

describe("профиль для мира друга", () => {
  const list = [profile("a", "1.21.1", 5), profile("b", "26.3", 1), profile("c", "26.3", 9), profile("d", "26.3")];

  it("активный, если версия совпала, даже когда в другой играли позже", () => {
    expect(friendProfile(room("26.3"), list, "b")?.id).toBe("b");
  });
  it("иначе последний, в который играли с этой версией", () => {
    expect(friendProfile(room("26.3"), list, "a")?.id).toBe("c");
  });
  it("нет профиля с версией друга", () => {
    expect(friendProfile(room("1.20.1"), list, "a")).toBeNull();
  });
  it("версия неизвестна: активный", () => {
    expect(friendProfile(room(null), list, "a")?.id).toBe("a");
    expect(friendProfile(room(null), [], "a")).toBeNull();
  });
  it("порядок профилей не меняется", () => {
    friendProfile(room("26.3"), list, "a");
    expect(list.map((p) => p.id)).toEqual(["a", "b", "c", "d"]);
  });
});
