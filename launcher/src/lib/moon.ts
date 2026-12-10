// Фаза луны — фирменный приём «Терминатор». f: 0 — новолуние, 1 — полнолуние, свет справа.
// Путь освещённой части диска радиуса r с центром (c, c).

const fix = (n: number) => Number(n.toFixed(2));

export function moonPath(f: number, c: number, r: number): string {
  const p = Number.isFinite(f) ? Math.min(1, Math.max(0, f)) : 0;
  const top = fix(c - r);
  const bottom = fix(c + r);
  const cc = fix(c);
  if (p <= 0.01) return "";
  if (p >= 0.99) return `M${cc},${top} A${r},${r} 0 1 1 ${cc},${bottom} A${r},${r} 0 1 1 ${cc},${top} Z`;
  const rx = fix(r * Math.abs(1 - 2 * p));
  return `M${cc},${top} A${r},${r} 0 0 1 ${cc},${bottom} A${rx},${r} 0 0 ${p > 0.5 ? 1 : 0} ${cc},${top} Z`;
}

/** Плавное приближение к цели по ease-out cubic: доля пройденного пути за время t из d. */
export function easeOutCubic(t: number): number {
  const x = Math.min(1, Math.max(0, t));
  return 1 - Math.pow(1 - x, 3);
}
