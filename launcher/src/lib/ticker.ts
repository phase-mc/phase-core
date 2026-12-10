// Один общий тикер для всего живого (звёзды, 3D-персонаж): полная частота в фокусе,
// 30 к/с без фокуса, стоп в свёрнутом или скрытом окне. Подписчики получают dt в секундах.
type Tick = (dt: number, time: number) => void;

const subs = new Set<Tick>();
let raf = 0;
let last = 0;
let focused = typeof document === "undefined" ? true : document.hasFocus();
let hidden = typeof document === "undefined" ? false : document.hidden;

const reducedQuery = typeof matchMedia === "undefined" ? null : matchMedia("(prefers-reduced-motion: reduce)");
let systemReduced = reducedQuery?.matches ?? false;
let userReduced = false;
/** Меньше движения: системная настройка или выбор в «Настройки → Вид». */
export const motion = { reduced: systemReduced };

function syncMotion() {
  motion.reduced = systemReduced || userReduced;
  if (typeof document !== "undefined") document.documentElement.dataset.motion = motion.reduced ? "reduced" : "full";
}
reducedQuery?.addEventListener("change", (e) => {
  systemReduced = e.matches;
  syncMotion();
});

/** Выбор пользователя «Меньше движения» поверх системной настройки. */
export function setUserReducedMotion(on: boolean) {
  userReduced = on;
  syncMotion();
}

function frame(now: number) {
  raf = 0;
  if (hidden || subs.size === 0) return;
  const minStep = focused ? 0 : 1000 / 30;
  const dt = now - last;
  if (dt >= minStep - 1) {
    last = now;
    const step = Math.min(dt, 100) / 1000;
    for (const s of subs) s(step, now / 1000);
  }
  raf = requestAnimationFrame(frame);
}

function start() {
  if (raf || hidden || subs.size === 0) return;
  last = performance.now();
  raf = requestAnimationFrame(frame);
}

export function addTick(fn: Tick): () => void {
  subs.add(fn);
  start();
  return () => {
    subs.delete(fn);
  };
}

if (typeof window !== "undefined") {
  window.addEventListener("focus", () => {
    focused = true;
  });
  window.addEventListener("blur", () => {
    focused = false;
  });
  document.addEventListener("visibilitychange", () => {
    hidden = document.hidden;
    if (!hidden) start();
  });
}
