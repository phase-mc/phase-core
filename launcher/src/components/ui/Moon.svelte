<script lang="ts">
  // Диск луны с освещённой частью по фазе (0 — новолуние, 1 — полнолуние, свет справа).
  // Смена фазы плавно доводится общим тикером за `duration` мс; при reduced motion — сразу.
  import { untrack } from "svelte";
  import { easeOutCubic, moonPath } from "../../lib/moon";
  import { addTick, motion } from "../../lib/ticker";

  let {
    phase = 0.68,
    size = 20,
    radius,
    dark = "rgba(237, 233, 225, 0.13)",
    lit = "var(--bone)",
    ring,
    ringWidth = 1.2,
    ringFade = false,
    duration = 0,
  }: {
    phase?: number;
    size?: number;
    /** Радиус диска в единицах viewBox (по умолчанию — чуть меньше половины размера). */
    radius?: number;
    dark?: string;
    lit?: string;
    ring?: string;
    ringWidth?: number;
    /** Кольцо гаснет по мере роста фазы (фазовый переключатель). */
    ringFade?: boolean;
    duration?: number;
  } = $props();

  let shown = $state(untrack(() => phase));

  $effect(() => {
    const to = phase;
    const from = untrack(() => shown);
    if (duration <= 0 || motion.reduced || Math.abs(from - to) < 0.001) {
      shown = to;
      return;
    }
    let ms = 0;
    const stop = addTick((dt) => {
      ms += dt * 1000;
      const k = easeOutCubic(ms / duration);
      shown = from + (to - from) * k;
      if (k >= 1) stop();
    });
    return stop;
  });

  const c = $derived(size / 2);
  const r = $derived(radius ?? size / 2 - (ring ? ringWidth / 2 + 0.4 : 0.4));
  const d = $derived(moonPath(shown, c, r));
</script>

<svg class="moon" width={size} height={size} viewBox="0 0 {size} {size}" aria-hidden="true">
  <circle cx={c} cy={c} {r} style:fill={dark} />
  {#if ring}
    <circle
      cx={c}
      cy={c}
      {r}
      fill="none"
      stroke-width={ringWidth}
      style:stroke={ring}
      style:opacity={ringFade ? Math.max(0, 1 - shown * 1.6) : 1}
    />
  {/if}
  {#if d}<path {d} style:fill={lit} />{/if}
</svg>

<style>
  .moon {
    display: block;
    flex-shrink: 0;
    overflow: visible;
  }
</style>
