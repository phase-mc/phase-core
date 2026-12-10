<script lang="ts">
  // Обложка профиля (пока нет скриншотов профиля): ночь, дымка в тоне профиля и луна-терминатор.
  // Заполняет родителя. Зум при наведении задаёт родитель: `.card:hover :global(.pa-z) { transform: scale(1.04) }`.
  import { moonPath } from "../lib/moon";
  import { toneOf } from "../lib/tone";

  let { hue = 226 }: { hue?: number } = $props();

  // Фаза — от оттенка, чтобы у профилей были разные луны.
  const phase = $derived(0.3 + ((((Math.round(hue) % 360) + 360) % 360) / 360) * 0.55);
  const lit = $derived(moonPath(phase, 50, 46));
</script>

<span class="pa" style:--tone={toneOf(hue)} aria-hidden="true">
  <span class="sky pa-z"></span>
  <svg class="moon pa-z" viewBox="0 0 100 100">
    <circle cx="50" cy="50" r="46" class="dark" />
    {#if lit}<path d={lit} class="lit" />{/if}
  </svg>
</span>

<style>
  .pa {
    position: absolute;
    inset: 0;
    overflow: hidden;
    background: #0b0b0d;
    pointer-events: none;
  }
  .sky,
  .moon {
    position: absolute;
    transition: transform var(--dur-zoom) var(--ease);
  }
  .sky {
    inset: 0;
    background:
      radial-gradient(90% 120% at 100% 20%, color-mix(in srgb, var(--tone) 16%, transparent), transparent 62%),
      linear-gradient(160deg, #1a1a1d, #0b0b0d 78%);
  }
  .moon {
    top: 14%;
    right: 9%;
    width: 30%;
    aspect-ratio: 1;
  }
  .dark {
    fill: rgba(237, 233, 225, 0.06);
  }
  .lit {
    fill: color-mix(in srgb, var(--tone) 30%, #ede9e1);
    opacity: 0.9;
  }
</style>
