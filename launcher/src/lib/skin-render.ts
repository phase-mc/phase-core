// 2D-рендер скинов и плащей для карточек и аватаров (canvas, без сглаживания).
const cache = new Map<string, Promise<string>>();

export function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error("image"));
    img.src = src;
  });
}

function canvas(w: number, h: number) {
  const c = document.createElement("canvas");
  c.width = w;
  c.height = h;
  const ctx = c.getContext("2d")!;
  ctx.imageSmoothingEnabled = false;
  return { c, ctx };
}

function part(
  ctx: CanvasRenderingContext2D,
  img: HTMLImageElement,
  sx: number,
  sy: number,
  w: number,
  h: number,
  dx: number,
  dy: number,
  k: number,
  mirror = false,
) {
  if (mirror) {
    ctx.save();
    ctx.translate((dx + w) * k, dy * k);
    ctx.scale(-1, 1);
    ctx.drawImage(img, sx, sy, w, h, 0, 0, w * k, h * k);
    ctx.restore();
  } else {
    ctx.drawImage(img, sx, sy, w, h, dx * k, dy * k, w * k, h * k);
  }
}

function memo(key: string, make: () => Promise<string>) {
  let p = cache.get(key);
  if (!p) {
    p = make().catch((e) => {
      cache.delete(key);
      throw e;
    });
    cache.set(key, p);
  }
  return p;
}

/** Голова 8×8 со слоем шлема/шапки. */
export function headDataUrl(src: string, size = 64): Promise<string> {
  return memo(`head|${size}|${src.length}|${src.slice(-48)}`, async () => {
    const img = await loadImage(src);
    const { c, ctx } = canvas(size, size);
    const k = size / 8;
    part(ctx, img, 8, 8, 8, 8, 0, 0, k);
    part(ctx, img, 40, 8, 8, 8, 0, 0, k);
    return c.toDataURL("image/png");
  });
}

/** Персонаж спереди во весь рост (16×32 пикселей скина). */
export function frontDataUrl(src: string, slim: boolean, scale = 8): Promise<string> {
  return memo(`front|${slim}|${scale}|${src.length}|${src.slice(-48)}`, async () => {
    const img = await loadImage(src);
    const legacy = img.naturalHeight === 32;
    const { c, ctx } = canvas(16 * scale, 32 * scale);
    const aw = slim ? 3 : 4;
    // голова
    part(ctx, img, 8, 8, 8, 8, 4, 0, scale);
    // тело
    part(ctx, img, 20, 20, 8, 12, 4, 8, scale);
    // правая рука (слева на картинке)
    part(ctx, img, 44, 20, aw, 12, 4 - aw, 8, scale);
    // левая рука
    if (legacy) part(ctx, img, 44, 20, aw, 12, 12, 8, scale, true);
    else part(ctx, img, 36, 52, aw, 12, 12, 8, scale);
    // ноги
    part(ctx, img, 4, 20, 4, 12, 4, 20, scale);
    if (legacy) part(ctx, img, 4, 20, 4, 12, 8, 20, scale, true);
    else part(ctx, img, 20, 52, 4, 12, 8, 20, scale);
    // второй слой
    part(ctx, img, 40, 8, 8, 8, 4, 0, scale);
    if (!legacy) {
      part(ctx, img, 20, 36, 8, 12, 4, 8, scale);
      part(ctx, img, 44, 36, aw, 12, 4 - aw, 8, scale);
      part(ctx, img, 52, 52, aw, 12, 12, 8, scale);
      part(ctx, img, 4, 36, 4, 12, 4, 20, scale);
      part(ctx, img, 4, 52, 4, 12, 8, 20, scale);
    }
    return c.toDataURL("image/png");
  });
}

/** Лицевая сторона плаща (10×16 пикселей текстуры 64×32 или кратной). */
export function capeFrontDataUrl(src: string, scale = 8): Promise<string> {
  return memo(`cape|${scale}|${src.length}|${src.slice(-48)}`, async () => {
    const img = await loadImage(src);
    const k = img.naturalWidth / 64;
    const { c, ctx } = canvas(10 * scale, 16 * scale);
    ctx.drawImage(img, 1 * k, 1 * k, 10 * k, 16 * k, 0, 0, 10 * scale, 16 * scale);
    return c.toDataURL("image/png");
  });
}
