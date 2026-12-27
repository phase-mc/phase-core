import { describe, expect, it } from "vitest";
import type { CoreModStatus, Profile } from "../../lib/api";
import { coreSummary, notInPreset } from "./core";

const mod = (slug: string, state: CoreModStatus["state"], presetOnly: CoreModStatus["presetOnly"] = null) =>
  ({ slug, name: slug, state, version: null, presetOnly }) as CoreModStatus;
const profile = (fpsPreset: Profile["fpsPreset"]) => ({ core: true, fpsPreset }) as Profile;

describe("мод ядра только для одного пресета", () => {
  const core = [mod("sodium", "installed"), mod("iris", "missing", "shaders")];

  it("не ждёт установки в другом пресете", () => {
    expect(notInPreset(core[1], "balanced")).toBe(true);
    expect(coreSummary(profile("balanced"), core).tone).toBe("ok");
  });

  it("ждёт установки в своём", () => {
    expect(notInPreset(core[1], "shaders")).toBe(false);
    expect(coreSummary(profile("shaders"), core).tone).toBe("pending");
  });
});
