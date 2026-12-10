// Значок Phase Core из знака «Терминатор» (docs/design-system.md, раздел «Знак»; та же геометрия,
// что у фавикона сайта и у Logo.svelte): графитовая подложка, диск — ночная сторона костью 16 %,
// освещённая — костью, фаза 0.6; справа по краю подложки — тёплая кромка света «Солнце» #F2B65A.
//
//   node scripts/generate-app-icons.mjs
//   npx tauri icon src-tauri/icons/icon-source.png -o <временная папка>   → нужные файлы в src-tauri/icons/
//
// Пишет исходник 1024 px (src-tauri/icons/icon-source.png) и значок мода 128 px
// (../mod/src/main/resources/assets/phase-core/icon.png). Сглаживание — суперсэмплинг.
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { deflateSync } from "node:zlib";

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
  const body = Buffer.concat([Buffer.from(type, "ascii"), data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(body));
  return Buffer.concat([len, body, crc]);
}
function png(size, rgba) {
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0);
  ihdr.writeUInt32BE(size, 4);
  ihdr[8] = 8;
  ihdr[9] = 6;
  const raw = Buffer.alloc(size * (size * 4 + 1));
  for (let y = 0; y < size; y++) {
    raw[y * (size * 4 + 1)] = 0;
    rgba.copy(raw, y * (size * 4 + 1) + 1, y * size * 4, (y + 1) * size * 4);
  }
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk("IHDR", ihdr),
    chunk("IDAT", deflateSync(raw, { level: 9 })),
    chunk("IEND", Buffer.alloc(0)),
  ]);
}

// ---------------------------------------------------------------- палитра «Реголит»
const hex = (h) => [parseInt(h.slice(1, 3), 16), parseInt(h.slice(3, 5), 16), parseInt(h.slice(5, 7), 16)];
const mix = (a, b, t) => a.map((v, i) => v + (b[i] - v) * Math.min(1, Math.max(0, t)));

const PLATE_TOP = hex("#161618");
const PLATE_BOTTOM = hex("#0B0B0D");
const BONE = hex("#EDE9E1");
const SUN = hex("#F2B65A");

// Геометрия в долях подложки (сетка фавикона 32: радиус угла 8, диск r = 11.5, фаза 0.6).
const CORNER = 8 / 32;
const R = 11.5 / 32;
const PHASE = 0.6;
const RX = R * Math.abs(1 - 2 * PHASE);
const NIGHT_ALPHA = 0.16;
const RIM_W = 0.016;

/** Расстояние до края скруглённого квадрата (< 0 — внутри) и нормаль наружу. */
function plate(u, v) {
  const px = u - 0.5;
  const py = v - 0.5;
  const qx = Math.abs(px) - (0.5 - CORNER);
  const qy = Math.abs(py) - (0.5 - CORNER);
  const ox = Math.max(qx, 0);
  const oy = Math.max(qy, 0);
  const d = Math.hypot(ox, oy) + Math.min(Math.max(qx, qy), 0) - CORNER;
  let nx;
  if (qx > 0 && qy > 0) nx = (ox / Math.hypot(ox, oy)) * Math.sign(px);
  else nx = qx > qy ? Math.sign(px) : 0;
  return { d, nx };
}

/** Цвет и покрытие точки (u, v ∈ 0..1). */
function sample(u, v) {
  const { d, nx } = plate(u, v);
  if (d > 0) return null;
  let color = mix(PLATE_TOP, PLATE_BOTTOM, v);
  // Свет сбоку: тёплая кромка на правой (освещённой) стороне подложки.
  if (-d < RIM_W && nx > 0) color = mix(color, SUN, 0.8 * nx * (1 - (-d / RIM_W) ** 2));

  const x = u - 0.5;
  const y = v - 0.5;
  if (x * x + y * y <= R * R) {
    // Освещённая часть при фазе > 0.5: правая половина диска и левая половина эллипса rx × r.
    const lit = x >= 0 || (x / RX) ** 2 + (y / R) ** 2 <= 1;
    color = lit ? mix(BONE, hex("#F6EEDF"), x / R) : mix(color, BONE, NIGHT_ALPHA);
  }
  return color;
}

function render(size) {
  const ss = size <= 64 ? 8 : size <= 256 ? 4 : 3;
  const buf = Buffer.alloc(size * size * 4);
  for (let py = 0; py < size; py++) {
    for (let px = 0; px < size; px++) {
      let r = 0;
      let g = 0;
      let b = 0;
      let a = 0;
      for (let sy = 0; sy < ss; sy++) {
        for (let sx = 0; sx < ss; sx++) {
          const c = sample((px + (sx + 0.5) / ss) / size, (py + (sy + 0.5) / ss) / size);
          if (!c) continue;
          r += c[0];
          g += c[1];
          b += c[2];
          a += 1;
        }
      }
      const i = (py * size + px) * 4;
      if (a > 0) {
        buf[i] = Math.round(r / a);
        buf[i + 1] = Math.round(g / a);
        buf[i + 2] = Math.round(b / a);
      }
      buf[i + 3] = Math.round((a / (ss * ss)) * 255);
    }
  }
  return png(size, buf);
}

const source = join(root, "src-tauri", "icons", "icon-source.png");
const modIcon = resolve(root, "..", "mod", "src", "main", "resources", "assets", "phase-core", "icon.png");
mkdirSync(dirname(source), { recursive: true });
mkdirSync(dirname(modIcon), { recursive: true });
writeFileSync(source, render(1024));
writeFileSync(modIcon, render(128));
console.log(`Исходник: ${source}\nЗначок мода: ${modIcon}`);
