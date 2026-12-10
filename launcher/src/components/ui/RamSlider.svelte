<script lang="ts">
  // Слайдер памяти: шаг 512 МБ, полоса рекомендуемого диапазона, подписи делений.
  import { formatGb } from "../../lib/format";
  import { clampRam, RAM_MIN_MB, RAM_STEP_MB } from "../../lib/validate";

  let {
    value = $bindable(),
    max,
    recommended,
    label,
    disabled = false,
    onchange,
  }: {
    value: number;
    max: number;
    recommended: [number, number];
    label: string;
    disabled?: boolean;
    onchange: (mb: number) => void;
  } = $props();

  const top = $derived(Math.max(RAM_MIN_MB, max));

  const pos = (mb: number) => ((Math.min(top, Math.max(RAM_MIN_MB, mb)) - RAM_MIN_MB) / Math.max(1, top - RAM_MIN_MB)) * 100;
  const recFrom = $derived(Math.min(top, recommended[0]));
  const recTo = $derived(Math.min(top, recommended[1]));
  const ticks = $derived.by(() => {
    const out: number[] = [];
    const span = top - RAM_MIN_MB;
    const step = span > 12288 ? 4096 : span > 6144 ? 2048 : 1024;
    for (let v = RAM_MIN_MB; v <= top; v += step) out.push(v);
    if (out[out.length - 1] !== top) out.push(top);
    return out;
  });

  function commit() {
    value = clampRam(value, top);
    onchange(value);
  }
</script>

<div class="ram" class:disabled>
  <div class="slider">
    <div class="track">
      <span class="rec" style:left="{pos(recFrom)}%" style:width="{Math.max(1.5, pos(recTo) - pos(recFrom))}%"></span>
      <span class="fill" style:transform="scaleX({pos(value) / 100})"></span>
      <span class="thumb-run" style:transform="translateX({pos(value)}%)">
        <svg class="thumb" width="16" height="16" viewBox="0 0 16 16" aria-hidden="true">
          <circle cx="8" cy="8" r="7" />
          <path d="M8,1 A7,7 0 0 1 8,15 A2.5,7 0 0 1 8,1 Z" />
        </svg>
      </span>
    </div>
    <input
      type="range"
      min={RAM_MIN_MB}
      max={top}
      step={RAM_STEP_MB}
      bind:value
      {disabled}
      onchange={commit}
      aria-label={label}
      aria-valuetext={formatGb(value)}
    />
  </div>
  <div class="ticks num">
    {#each ticks as v (v)}<span style:left="{pos(v)}%">{formatGb(v)}</span>{/each}
  </div>
</div>

<style>
  /* Дорожка 2px, заполнение акцентом, бегунок — луна с освещённой половиной.
     Родной бегунок 16px прозрачен: свой рисуется по той же оси (дорожка сдвинута на половину бегунка). */
  .ram.disabled {
    opacity: 0.5;
  }
  .slider {
    position: relative;
    height: 22px;
  }
  .track {
    position: absolute;
    top: 10px;
    right: 8px;
    left: 8px;
    height: 2px;
    border-radius: 2px;
    background: var(--track);
  }
  .rec {
    position: absolute;
    top: -2px;
    bottom: -2px;
    border-radius: 2px;
    background: color-mix(in srgb, var(--bone) 14%, transparent);
  }
  .fill {
    position: absolute;
    inset: 0;
    border-radius: 2px;
    background: var(--acc);
    transform-origin: left center;
  }
  .thumb-run {
    position: absolute;
    inset: 0;
    pointer-events: none;
  }
  .thumb {
    position: absolute;
    top: -7px;
    left: -8px;
    transition: transform var(--dur) var(--ease);
  }
  .thumb circle {
    fill: var(--surface-2);
    stroke: var(--acc);
    stroke-width: 1.2;
  }
  .thumb path {
    fill: var(--acc);
  }
  input[type="range"] {
    position: absolute;
    inset: 0;
    width: 100%;
    margin: 0;
    background: none;
    cursor: pointer;
    appearance: none;
  }
  input[type="range"]:disabled {
    cursor: default;
  }
  input[type="range"]::-webkit-slider-runnable-track {
    height: 22px;
    background: transparent;
  }
  input[type="range"]::-webkit-slider-thumb {
    width: 16px;
    height: 16px;
    margin-top: 3px;
    border: 0;
    border-radius: 9999px;
    background: transparent;
    appearance: none;
  }
  input[type="range"]:focus-visible {
    outline: none;
  }
  input[type="range"]::-webkit-slider-thumb:active {
    cursor: grabbing;
  }
  .slider:has(input:active) .thumb {
    transform: scale(1.15);
  }
  .slider:has(input:focus-visible) .thumb {
    outline: 2px solid var(--acc);
    outline-offset: 2px;
    border-radius: 9999px;
  }
  .ticks {
    position: relative;
    height: 18px;
    margin: 6px 8px 0;
    color: var(--ash);
    font-size: 11px;
  }
  .ticks span {
    position: absolute;
    white-space: nowrap;
    transform: translateX(-50%);
  }
</style>
