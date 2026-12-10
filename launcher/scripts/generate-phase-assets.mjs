// Генератор собственных pixel-art ассетов Phase Core: 4 плаща «фазы луны» и стандартный скин Phase.
// Запуск: node scripts/generate-phase-assets.mjs [--preview <папка>]
// Результат: src/assets/capes/*.png (64×32), src/assets/skins/phase-default.png (64×64).
// Затем — перекраска в палитру «Реголит»: python scripts/recolor-regolith.py
import { deflateSync } from "node:zlib";
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");

// ---------------------------------------------------------------- PNG
const CRC = new Uint32Array(256).map((_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c >>> 0;
});
function crc32(buf) {
  let c = 0xffffffff;
  for (const b of buf) c = CRC[(c ^ b) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}
function chunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length);
  const td = Buffer.concat([Buffer.from(type, "ascii"), data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(td));
  return Buffer.concat([len, td, crc]);
}
function encodePng(img) {
  const { w, h, px } = img;
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) {
    raw[y * (w * 4 + 1)] = 0;
    for (let x = 0; x < w; x++) {
      const [r, g, b, a] = px[y * w + x];
      const o = y * (w * 4 + 1) + 1 + x * 4;
      raw[o] = r;
      raw[o + 1] = g;
      raw[o + 2] = b;
      raw[o + 3] = a;
    }
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8;
  ihdr[9] = 6;
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk("IHDR", ihdr),
    chunk("IDAT", deflateSync(raw, { level: 9 })),
    chunk("IEND", Buffer.alloc(0)),
  ]);
}

// ---------------------------------------------------------------- холст
const hex = (s) => {
  const v = s.replace("#", "");
  return [parseInt(v.slice(0, 2), 16), parseInt(v.slice(2, 4), 16), parseInt(v.slice(4, 6), 16), 255];
};
const mix = (a, b, t) => [0, 1, 2].map((i) => Math.round(a[i] + (b[i] - a[i]) * t)).concat(255);
const shade = (c, f) => [0, 1, 2].map((i) => Math.max(0, Math.min(255, Math.round(c[i] * f)))).concat(c[3]);
const CLEAR = [0, 0, 0, 0];

function canvas(w, h) {
  return { w, h, px: Array.from({ length: w * h }, () => CLEAR) };
}
function set(img, x, y, c) {
  if (x < 0 || y < 0 || x >= img.w || y >= img.h) return;
  img.px[y * img.w + x] = c;
}
function rect(img, x, y, w, h, fill) {
  for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) set(img, x + i, y + j, typeof fill === "function" ? fill(i, j) : fill);
}
/** Рисует маску из строк: символ → цвет, «.» — пропуск (фон остаётся). */
function mask(img, x, y, rows, pal) {
  rows.forEach((row, j) => {
    [...row].forEach((ch, i) => {
      if (ch !== "." && pal[ch]) set(img, x + i, y + j, pal[ch]);
    });
  });
}

// ---------------------------------------------------------------- плащи
const P = {
  s: hex("#FFFFFF"),
  t: hex("#8EA2D8"),
  r: hex("#3A4A7A"),
  R: hex("#C9D6FF"),
  k: hex("#04060C"),
  m: hex("#C9D6FF"),
  M: hex("#F1F4FF"),
  d: hex("#8496CC"),
  c: hex("#A7B6E4"),
  h: hex("#1A2550"),
  g: hex("#24336E"),
  o: hex("#24409E"),
  O: hex("#7D9BFF"),
  b: hex("#2F5BFF"),
  B: hex("#5A7DFF"),
};

const CAPES = {
  "new-moon": {
    top: "#0E1530",
    bottom: "#05070F",
    front: [
      "..........",
      "......t...",
      "...rrRR...",
      "..rkkkkR..",
      "..rkkkkR..",
      "..rkkkkR..",
      "..rkkkkR..",
      "...rrRR...",
      "..........",
      ".s........",
      "........t.",
      "....t.....",
      "..........",
      ".......s..",
      "bbbbbbbbbb",
      "..........",
    ],
  },
  crescent: {
    top: "#172462",
    bottom: "#070A1A",
    front: [
      "..........",
      ".....mm...",
      ".s...gmM..",
      "......gmM.",
      "......gmM.",
      "......gmM.",
      ".t...gmM..",
      ".....mm...",
      "..........",
      "...s......",
      "........t.",
      "..........",
      ".t....s...",
      "..........",
      "bbbbbbbbbb",
      "..........",
    ],
  },
  "full-moon": {
    top: "#0C1226",
    bottom: "#04060C",
    front: [
      "...hhhh...",
      "..hmMMMh..",
      ".hmmmMMMh.",
      ".hmcmmmMh.",
      ".hdmmmcmh.",
      ".hddmmmmh.",
      "..hdddmh..",
      "...hhhh...",
      "..........",
      "........s.",
      ".t........",
      "......s...",
      "...t......",
      "..........",
      "bbbbbbbbbb",
      "..........",
    ],
  },
  eclipse: {
    top: "#121A44",
    bottom: "#05070F",
    front: [
      "..........",
      "...oooo...",
      "..oOOOMo..",
      ".oOkkkkOo.",
      ".oOkkkkOo.",
      ".oOkkkkOo.",
      ".oOkkkkOo.",
      "..oOOOOo..",
      "...oooo...",
      "..........",
      ".s......t.",
      "..........",
      "....t.....",
      "........s.",
      "bbbbbbbbbb",
      "..........",
    ],
  },
};

function cape(def) {
  const img = canvas(64, 32);
  const top = hex(def.top);
  const bottom = hex(def.bottom);
  const grad = (j, rows) => mix(top, bottom, j / (rows - 1));
  const inner = hex("#0A0E1A");
  // края и торцы
  rect(img, 0, 1, 1, 16, (_, j) => shade(grad(j, 16), 0.8));
  rect(img, 11, 1, 1, 16, (_, j) => shade(grad(j, 16), 0.8));
  rect(img, 1, 0, 10, 1, shade(top, 0.9));
  rect(img, 11, 0, 10, 1, shade(bottom, 0.9));
  // лицевая сторона (видна со спины игрока)
  rect(img, 1, 1, 10, 16, (_, j) => grad(j, 16));
  mask(img, 1, 1, def.front, P);
  // внутренняя сторона
  rect(img, 12, 1, 10, 16, (_, j) => shade(inner, 1.1 - j * 0.015));
  rect(img, 12, 15, 10, 1, shade(P.b, 0.6));
  // элитры: тот же градиент, редкие звёзды и линия
  rect(img, 22, 0, 24, 22, (_, j) => grad(j, 22));
  for (const [x, y, c] of [[25, 4, "s"], [31, 2, "t"], [38, 6, "s"], [42, 3, "t"], [28, 11, "t"], [35, 13, "s"], [41, 15, "t"]]) set(img, x, y, P[c]);
  rect(img, 22, 19, 24, 1, P.b);
  return img;
}

// ---------------------------------------------------------------- скин Phase (64×64, Classic)
const S = {
  suit: hex("#1E2740"),
  suitLight: hex("#2A3452"),
  suitDark: hex("#141B2D"),
  seam: hex("#18203A"),
  helmet: hex("#2B3552"),
  helmetTop: hex("#36425F"),
  rim: hex("#3E4A6C"),
  rimTop: hex("#4A577D"),
  glove: hex("#0F1422"),
  cuff: hex("#3B4768"),
  boot: hex("#0E1320"),
  sole: hex("#2A3452"),
  pack: hex("#151C2E"),
  brand: hex("#2F5BFF"),
  brandLight: hex("#5A7DFF"),
  moon: hex("#C9D6FF"),
  v1: hex("#0A1230"),
  v2: hex("#12205A"),
  v3: hex("#1C3A9E"),
  v4: hex("#2F5BFF"),
  vh: hex("#C9D6FF"),
};

/** Грань с вертикальной светотенью: верх светлее, низ темнее. */
function face(img, x, y, w, h, base, opts = {}) {
  const top = opts.top ?? 1.08;
  const bottom = opts.bottom ?? 0.9;
  rect(img, x, y, w, h, (_, j) => shade(base, top + (bottom - top) * (h > 1 ? j / (h - 1) : 0)));
}

/** Кубоид по стандартной развёртке скина: u,v — левый верх, w×h×d — ширина, высота, глубина. */
function box(img, u, v, w, h, d, f) {
  // top, bottom
  f("top", u + d, v, w, d);
  f("bottom", u + d + w, v, w, d);
  // right, front, left, back
  f("right", u, v + d, d, h);
  f("front", u + d, v + d, w, h);
  f("left", u + d + w, v + d, d, h);
  f("back", u + d + w + d, v + d, w, h);
}

function skin() {
  const img = canvas(64, 64);

  // голова
  box(img, 0, 0, 8, 8, 8, (side, x, y, w, h) => {
    if (side === "top") face(img, x, y, w, h, S.helmetTop, { top: 1.05, bottom: 0.95 });
    else if (side === "bottom") face(img, x, y, w, h, S.suitDark, { top: 1, bottom: 1 });
    else face(img, x, y, w, h, S.helmet);
  });
  // визор на лице
  mask(img, 9, 10, [
    "aaabcH",
    "aabcHc",
    "abbccc",
    "bbcccd",
  ], { a: S.v1, b: S.v2, c: S.v3, d: S.v4, H: S.vh });
  // огоньки на «ушах»
  set(img, 3, 12, S.brand);
  set(img, 4, 12, S.brandLight);
  set(img, 19, 12, S.brandLight);
  set(img, 20, 12, S.brand);

  // слой шлема: рамка вокруг визора, гребень сверху
  box(img, 32, 0, 8, 8, 8, (side, x, y, w, h) => {
    if (side === "bottom") return;
    if (side === "top") {
      face(img, x, y, w, h, S.rimTop, { top: 1.05, bottom: 0.95 });
      rect(img, x + 3, y, 2, h, (_, j) => shade(S.brand, 1 - j * 0.04));
      return;
    }
    face(img, x, y, w, h, S.rim);
    if (side === "front") rect(img, x + 1, y + 2, 6, 4, CLEAR);
  });

  // тело
  box(img, 16, 16, 8, 12, 4, (side, x, y, w, h) => {
    if (side === "top") return face(img, x, y, w, h, S.suitLight, { top: 1, bottom: 1 });
    if (side === "bottom") return face(img, x, y, w, h, S.suitDark, { top: 1, bottom: 1 });
    face(img, x, y, w, h, side === "back" ? S.suit : S.suit);
    rect(img, x, y + 7, w, 1, S.glove); // пояс
  });
  // грудь: шов, нашивка Phase, пряжка
  rect(img, 23, 20, 1, 7, S.seam);
  rect(img, 25, 22, 2, 2, S.brand);
  set(img, 26, 22, S.moon);
  rect(img, 23, 27, 2, 1, S.brand);
  rect(img, 20, 20, 8, 1, S.suitLight);
  // спина: ранец с огнями
  rect(img, 33, 21, 6, 8, (_, j) => shade(S.pack, 1.1 - j * 0.03));
  rect(img, 34, 22, 4, 1, S.brand);
  set(img, 34, 27, S.brandLight);
  set(img, 37, 27, S.moon);

  // руки (правая и левая — одинаковые)
  const arm = (u, v) =>
    box(img, u, v, 4, 12, 4, (side, x, y, w, h) => {
      if (side === "top") return face(img, x, y, w, h, S.suitLight, { top: 1, bottom: 1 });
      if (side === "bottom") return face(img, x, y, w, h, S.glove, { top: 1, bottom: 1 });
      face(img, x, y, w, h, S.suit);
      rect(img, x, y + 3, w, 1, S.brand);
      rect(img, x, y + 9, w, 1, S.cuff);
      rect(img, x, y + 10, w, 2, S.glove);
    });
  arm(40, 16);
  arm(32, 48);

  // ноги
  const leg = (u, v) =>
    box(img, u, v, 4, 12, 4, (side, x, y, w, h) => {
      if (side === "top") return face(img, x, y, w, h, S.suitDark, { top: 1, bottom: 1 });
      if (side === "bottom") return face(img, x, y, w, h, S.sole, { top: 1, bottom: 1 });
      face(img, x, y, w, h, S.suit, { top: 1.02, bottom: 0.88 });
      if (side === "front") rect(img, x, y + 4, w, 2, S.suitLight);
      rect(img, x, y + 8, w, 1, S.cuff);
      rect(img, x, y + 9, w, 2, S.boot);
      rect(img, x, y + 11, w, 1, S.sole);
    });
  leg(0, 16);
  leg(16, 48);

  return img;
}

// ---------------------------------------------------------------- превью (для проверки глазами)
function upscale(img, k) {
  const out = canvas(img.w * k, img.h * k);
  for (let y = 0; y < out.h; y++) for (let x = 0; x < out.w; x++) out.px[y * out.w + x] = img.px[Math.floor(y / k) * img.w + Math.floor(x / k)];
  return out;
}
function blit(dst, src, sx, sy, w, h, dx, dy) {
  for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) {
    const c = src.px[(sy + j) * src.w + sx + i];
    if (c[3] > 0) set(dst, dx + i, dy + j, c);
  }
}

// ---------------------------------------------------------------- запись
const capesDir = join(root, "src", "assets", "capes");
const skinsDir = join(root, "src", "assets", "skins");
mkdirSync(capesDir, { recursive: true });
mkdirSync(skinsDir, { recursive: true });
const capeImgs = {};
for (const [id, def] of Object.entries(CAPES)) {
  capeImgs[id] = cape(def);
  writeFileSync(join(capesDir, `${id}.png`), encodePng(capeImgs[id]));
}
const skinImg = skin();
writeFileSync(join(skinsDir, "phase-default.png"), encodePng(skinImg));

const previewIdx = process.argv.indexOf("--preview");
if (previewIdx > 0) {
  const dir = process.argv[previewIdx + 1];
  mkdirSync(dir, { recursive: true });
  // лист: 4 лицевые стороны плащей + фронт и спина персонажа
  const sheet = canvas(80, 36);
  rect(sheet, 0, 0, 80, 36, hex("#06080E"));
  Object.values(capeImgs).forEach((c, i) => blit(sheet, c, 1, 1, 10, 16, 2 + i * 12, 2));
  // фронт персонажа: голова, тело, руки, ноги
  const fx = 52, fy = 2;
  blit(sheet, skinImg, 8, 8, 8, 8, fx + 4, fy);
  blit(sheet, skinImg, 40, 8, 8, 8, fx + 4, fy);
  blit(sheet, skinImg, 20, 20, 8, 12, fx + 4, fy + 8);
  blit(sheet, skinImg, 44, 20, 4, 12, fx, fy + 8);
  blit(sheet, skinImg, 36, 52, 4, 12, fx + 12, fy + 8);
  blit(sheet, skinImg, 4, 20, 4, 12, fx + 4, fy + 20);
  blit(sheet, skinImg, 20, 52, 4, 12, fx + 8, fy + 20);
  // спина
  const bx = 2, by = 20;
  blit(sheet, skinImg, 24, 8, 8, 8, bx + 4, by - 2);
  writeFileSync(join(dir, "phase-assets-preview.png"), encodePng(upscale(sheet, 10)));
  writeFileSync(join(dir, "phase-skin-raw.png"), encodePng(upscale(skinImg, 8)));
  console.log("preview:", dir);
}
console.log("ok: capes", Object.keys(CAPES).join(", "), "+ skin phase-default");
