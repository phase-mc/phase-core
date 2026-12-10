import { describe, expect, it } from "vitest";
import { isBrowserShortcut, type KeyLike } from "./appWindow";

const key = (k: Partial<KeyLike> & { key: string }): KeyLike => ({
  code: "",
  ctrlKey: false,
  metaKey: false,
  shiftKey: false,
  altKey: false,
  ...k,
});

describe("isBrowserShortcut", () => {
  it("блокирует перезагрузку, печать, поиск и сохранение страницы", () => {
    expect(isBrowserShortcut(key({ key: "F5", code: "F5" }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "r", code: "KeyR", ctrlKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "R", code: "KeyR", ctrlKey: true, shiftKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "p", code: "KeyP", ctrlKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "f", code: "KeyF", ctrlKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "F3", code: "F3" }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "s", code: "KeyS", ctrlKey: true }))).toBe(true);
  });

  it("блокирует зум и навигацию назад-вперёд", () => {
    expect(isBrowserShortcut(key({ key: "=", code: "Equal", ctrlKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "-", code: "Minus", ctrlKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "0", code: "Digit0", ctrlKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "ArrowLeft", code: "ArrowLeft", altKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "BrowserBack", code: "BrowserBack" }))).toBe(true);
  });

  it("оставляет правку текста и свои сочетания лаунчера", () => {
    for (const code of ["KeyA", "KeyC", "KeyV", "KeyX", "KeyZ", "KeyY", "KeyK", "Comma"]) {
      expect(isBrowserShortcut(key({ key: code.slice(-1).toLowerCase(), code, ctrlKey: true }))).toBe(false);
    }
    for (const n of [1, 2, 3, 4, 5]) {
      expect(isBrowserShortcut(key({ key: String(n), code: `Digit${n}`, ctrlKey: true }))).toBe(false);
    }
    expect(isBrowserShortcut(key({ key: "ArrowLeft", code: "ArrowLeft" }))).toBe(false);
    expect(isBrowserShortcut(key({ key: "Escape", code: "Escape" }))).toBe(false);
  });

  it("инструменты разработчика — только в сборке для разработки", () => {
    expect(isBrowserShortcut(key({ key: "F12", code: "F12" }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "F12", code: "F12" }), true)).toBe(false);
    expect(isBrowserShortcut(key({ key: "I", code: "KeyI", ctrlKey: true, shiftKey: true }))).toBe(true);
    expect(isBrowserShortcut(key({ key: "I", code: "KeyI", ctrlKey: true, shiftKey: true }), true)).toBe(false);
  });
});
