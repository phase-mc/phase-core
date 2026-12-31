import { describe, expect, it } from "vitest";
import { addressError, clampRam, clampResolution, isValidCapeSize, isValidSkinSize, jvmArgsError, nameError, nickError } from "./validate";

describe("nickError", () => {
  it("accepts valid nicknames", () => {
    expect(nickError("Notch")).toBeNull();
    expect(nickError("a_b")).toBeNull();
    expect(nickError("Phase_Player_123")).toBeNull();
  });
  it("rejects bad nicknames", () => {
    expect(nickError("")).toBe("validate.nickEmpty");
    expect(nickError("ab")).toBe("validate.nickShort");
    expect(nickError("a".repeat(17))).toBe("validate.nickLong");
    expect(nickError("../x")).toBe("validate.nickChars");
    expect(nickError("ник")).toBe("validate.nickChars");
  });
});

describe("nameError", () => {
  it("checks profile names", () => {
    expect(nameError("PvP")).toBeNull();
    expect(nameError("   ")).toBe("validate.nameEmpty");
    expect(nameError("x".repeat(33))).toBe("validate.nameLong");
  });
});

describe("addressError", () => {
  it("принимает те же адреса, что и лаунчер", () => {
    for (const ok of ["a.net", " a_b.net:1 ", "127.0.0.1:65535", "[::1]", "[::1]:25565", "сервер.рф", "localhost"]) expect(addressError(ok), ok).toBeNull();
    expect(addressError("  ")).toBe("validate.addressEmpty");
    for (const bad of ["a b", "a.net:", "a.net:0", "a.net:65536", "a:b:c", "-a.net", "a..b", ".a", "[::1", "[12]", "[1:2]", "[::1]x", "http://a.net"]) {
      expect(addressError(bad), bad).toBe("validate.addressBad");
    }
  });
});

describe("jvmArgsError", () => {
  it("forbids memory flags and long input", () => {
    expect(jvmArgsError("-XX:+UseStringDeduplication")).toBeNull();
    expect(jvmArgsError("-Xmx8G")).toBe("validate.jvmXmx");
    expect(jvmArgsError("-Dfoo=1 -Xms2G")).toBe("validate.jvmXmx");
    expect(jvmArgsError("a".repeat(1001))).toBe("validate.jvmLong");
  });
});

describe("ram and sizes", () => {
  it("clamps RAM to the 512 MB step and the allowed range", () => {
    expect(clampRam(4100, 14336)).toBe(4096);
    expect(clampRam(1000, 14336)).toBe(2048);
    expect(clampRam(30000, 14336)).toBe(14336);
  });
  it("validates skin and cape sizes", () => {
    expect(isValidSkinSize(64, 64)).toBe(true);
    expect(isValidSkinSize(64, 32)).toBe(true);
    expect(isValidSkinSize(128, 128)).toBe(false);
    expect(isValidCapeSize(64, 32)).toBe(true);
    expect(isValidCapeSize(128, 64)).toBe(true);
    expect(isValidCapeSize(64, 64)).toBe(false);
  });
  it("clamps the game window size", () => {
    expect(clampResolution(100, 100)).toEqual({ width: 640, height: 480 });
    expect(clampResolution(1920, 1080)).toEqual({ width: 1920, height: 1080 });
  });
});
