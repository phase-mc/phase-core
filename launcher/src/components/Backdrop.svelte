<script lang="ts">
  // Полотно окна — «ночная сторона»: ночь, тёплая дымка у правого края и процедурная луна-терминатор.
  // Всё статично (без тикера). На служебных разделах луна уходит под плотную вуаль.
  import { moonPath } from "../lib/moon";

  // plain — без луны (у «Гардероба» своя сцена с луной за моделью).
  let { mode = "scene" }: { mode?: "scene" | "service" | "plain" } = $props();

  const C = 100;
  const R = 96;
  const PHASE = 0.64;

  function rng(seed: number) {
    return () => {
      seed = (seed * 1664525 + 1013904223) >>> 0;
      return seed / 4294967296;
    };
  }

  // Точка внутри диска (с запасом от края), чтобы пятна не вылезали за лимб.
  function inside(rand: () => number, margin: number) {
    const a = rand() * Math.PI * 2;
    const d = Math.sqrt(rand()) * (R - margin);
    return { x: C + Math.cos(a) * d, y: C + Math.sin(a) * d };
  }

  const rand = rng(20261203);
  const maria = Array.from({ length: 8 }, () => {
    const rx = 14 + rand() * 24;
    const p = inside(rand, rx * 0.6);
    return { ...p, rx, ry: rx * (0.55 + rand() * 0.35), rot: rand() * 180, a: 0.22 + rand() * 0.2 };
  });
  const craters = Array.from({ length: 40 }, () => {
    const r = 0.8 + Math.pow(rand(), 2.4) * 4.2;
    const p = inside(rand, r + 2);
    return { ...p, r, a: 0.18 + rand() * 0.22 };
  });

  const lit = moonPath(PHASE, C, R);
</script>

<div class="backdrop" data-mode={mode} aria-hidden="true">
  <div class="haze"></div>
  <svg class="moon" viewBox="0 0 200 200">
    <defs>
      <radialGradient id="bd-shade" cx="0.7" cy="0.38" r="0.8">
        <stop offset="0" stop-color="#e9e3d8" />
        <stop offset="0.6" stop-color="#c9c1b3" />
        <stop offset="1" stop-color="#8d8577" />
      </radialGradient>
      <radialGradient id="bd-mare">
        <stop offset="0" stop-color="#3f3a32" stop-opacity="1" />
        <stop offset="0.7" stop-color="#3f3a32" stop-opacity="0.55" />
        <stop offset="1" stop-color="#3f3a32" stop-opacity="0" />
      </radialGradient>
      <radialGradient id="bd-pit" cx="0.42" cy="0.45">
        <stop offset="0" stop-color="#4c463d" stop-opacity="1" />
        <stop offset="0.75" stop-color="#4c463d" stop-opacity="0.6" />
        <stop offset="1" stop-color="#4c463d" stop-opacity="0" />
      </radialGradient>
      <filter id="bd-soft" x="-10%" y="-10%" width="120%" height="120%">
        <feGaussianBlur stdDeviation="3.2" />
      </filter>
      <mask id="bd-lit" maskUnits="userSpaceOnUse" x="0" y="0" width="200" height="200">
        <path d={lit} fill="#fff" filter="url(#bd-soft)" />
      </mask>
      <clipPath id="bd-disc"><circle cx={C} cy={C} r={R} /></clipPath>
    </defs>
    <!-- ночная сторона: едва заметный пепельный свет -->
    <circle class="night-side" cx={C} cy={C} r={R} />
    <g clip-path="url(#bd-disc)" mask="url(#bd-lit)">
      <circle cx={C} cy={C} r={R} fill="url(#bd-shade)" />
      {#each maria as m, i (i)}
        <ellipse cx={m.x} cy={m.y} rx={m.rx} ry={m.ry} transform="rotate({m.rot} {m.x} {m.y})" fill="url(#bd-mare)" opacity={m.a} />
      {/each}
      {#each craters as k, i (i)}
        <circle cx={k.x} cy={k.y} r={k.r} fill="url(#bd-pit)" opacity={k.a} />
      {/each}
    </g>
  </svg>
  <div class="shade"></div>
  <div class="veil"></div>
</div>

<style>
  .backdrop {
    --d: min(78vh, 56vw);
    position: fixed;
    inset: 0;
    z-index: 0;
    overflow: hidden;
    background: var(--night);
    pointer-events: none;
  }
  .haze {
    position: absolute;
    inset: 0;
    background:
      radial-gradient(70vw 90vh at 104% 42%, rgba(242, 182, 90, 0.085), rgba(242, 182, 90, 0.025) 48%, transparent 72%),
      radial-gradient(40vw 40vh at 100% 100%, rgba(242, 182, 90, 0.04), transparent 70%);
  }
  .moon {
    position: absolute;
    top: calc(46% - var(--d) / 2);
    right: calc(var(--d) * -0.22);
    width: var(--d);
    height: var(--d);
    opacity: 0.52;
    transition:
      opacity 500ms var(--ease),
      transform 700ms var(--ease);
  }
  .night-side {
    fill: rgba(237, 233, 225, 0.035);
  }
  /* затемнение к контенту: слева под заголовком и снизу под карточками */
  .shade {
    position: absolute;
    inset: 0;
    background:
      linear-gradient(90deg, var(--night) 18%, color-mix(in srgb, var(--night) 55%, transparent) 46%, transparent 72%),
      linear-gradient(0deg, var(--night) 0%, color-mix(in srgb, var(--night) 60%, transparent) 22%, transparent 48%),
      linear-gradient(180deg, color-mix(in srgb, var(--night) 62%, transparent) 0, transparent 120px);
  }
  .veil {
    position: absolute;
    inset: 0;
    background: color-mix(in srgb, var(--night) 82%, transparent);
    opacity: 0;
    transition: opacity 400ms var(--ease);
  }
  [data-mode="service"] .veil,
  [data-mode="plain"] .veil {
    opacity: 1;
  }
  [data-mode="plain"] .moon {
    opacity: 0;
    transform: translateX(8%) scale(0.94);
  }
  [data-mode="service"] .moon {
    opacity: 0.4;
    transform: translateX(4%) scale(0.96);
  }
  :global([data-theme="light"]) .moon {
    opacity: 0.32;
  }
</style>
