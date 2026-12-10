// Скриншоты игрока: списки по профилям и картинки (data URL) с кэшем на сессию.
import { api, type ScreenshotInfo } from "./api";

const lists = new Map<string, Promise<ScreenshotInfo[]>>();
const images = new Map<string, Promise<string>>();

/** Скриншоты профиля, новые первыми (до 200). */
export function profileShots(profileId: string): Promise<ScreenshotInfo[]> {
  let p = lists.get(profileId);
  if (!p) {
    p = api.profileScreenshots(profileId, 200).catch(() => {
      lists.delete(profileId);
      return [];
    });
    lists.set(profileId, p);
  }
  return p;
}

/** Картинка скриншота шириной до `maxWidth` (null — по умолчанию бэкенда, 1600). */
export function shotImage(profileId: string, file: string, maxWidth: number | null = null): Promise<string> {
  const key = `${profileId}\n${file}\n${maxWidth ?? ""}`;
  let p = images.get(key);
  if (!p) {
    p = api.screenshotImage(profileId, file, maxWidth).catch((e) => {
      images.delete(key);
      throw e;
    });
    images.set(key, p);
  }
  return p;
}

/** Первый скриншот профиля для обложки, или null. */
export async function coverOf(profileId: string, maxWidth = 640): Promise<string | null> {
  const list = await profileShots(profileId);
  if (!list.length) return null;
  try {
    return await shotImage(profileId, list[0].file, maxWidth);
  } catch {
    return null;
  }
}

/** После игры появились новые снимки — сбросить списки (картинки по имени файла не меняются). */
export function forgetShots(profileId?: string) {
  if (profileId) lists.delete(profileId);
  else lists.clear();
}

let backdrop: Promise<ScreenshotInfo[]> | null = null;
/** Какой снимок фона «Играть» показан — переживает смену раздела. */
export const backdropState = { index: 0 };

/** Снимки для фона «Играть» по всем профилям, новые первыми. */
export function backdropShots(): Promise<ScreenshotInfo[]> {
  backdrop ??= api.backdropScreenshots(24).catch(() => {
    backdrop = null;
    return [];
  });
  return backdrop;
}

/** Ширина картинки фона под экран: 1600 или 2560 (только два размера — меньше копий в кэше). */
export function backdropWidth(): number {
  return window.innerWidth * (window.devicePixelRatio || 1) > 1700 ? 2560 : 1600;
}

export function forgetBackdrop() {
  backdrop = null;
}
