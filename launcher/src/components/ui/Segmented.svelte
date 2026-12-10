<script lang="ts" generics="T extends string">
  // Сегменты: подложка — ночь, активный — подъём, скользящий прямоугольник (420ms).
  import type { Component } from "svelte";

  interface Option {
    value: T;
    label: string;
    icon?: Component<{ size?: number; strokeWidth?: number }>;
    title?: string;
    /** Число справа от подписи (например, сколько установлено). */
    count?: number | null;
  }

  let {
    options,
    value,
    onchange,
    size = "md",
    disabled = false,
    label,
    stretch = false,
  }: {
    options: Option[];
    value: T;
    onchange: (v: T) => void;
    size?: "sm" | "md" | "lg";
    disabled?: boolean;
    label?: string;
    stretch?: boolean;
  } = $props();

  let root: HTMLDivElement;
  let x = $state(0);
  let w = $state(0);
  let rw = $state(0);
  let ready = $state(false);
  // Подложка во всю ширину группы, вырезается clip-path (отступ 3px сверху и снизу) — анимируется только clip-path.
  const clip = $derived(`inset(3px ${Math.max(0, rw - x - w)}px 3px ${x}px round var(--r-inner))`);

  function measure() {
    if (!root) return;
    const btn = root.querySelector<HTMLButtonElement>(`button[data-value="${CSS.escape(value)}"]`);
    if (!btn) {
      w = 0;
      return;
    }
    x = btn.offsetLeft;
    w = btn.offsetWidth;
    rw = root.clientWidth;
    if (!ready) requestAnimationFrame(() => (ready = true));
  }

  $effect(() => {
    void value;
    void options.length;
    void options.map((o) => `${o.label}${o.count ?? ""}`).join();
    void label;
    measure();
  });

  $effect(() => {
    const ro = new ResizeObserver(() => measure());
    ro.observe(root);
    return () => ro.disconnect();
  });

  function onkeydown(e: KeyboardEvent) {
    if (e.key !== "ArrowLeft" && e.key !== "ArrowRight") return;
    e.preventDefault();
    const i = options.findIndex((o) => o.value === value);
    const next = options[(i + (e.key === "ArrowRight" ? 1 : options.length - 1)) % options.length];
    onchange(next.value);
    requestAnimationFrame(() => root.querySelector<HTMLButtonElement>(`button[data-value="${CSS.escape(next.value)}"]`)?.focus());
  }
</script>

<div class="seg seg-{size}" class:stretch role="radiogroup" aria-label={label} bind:this={root}>
  <span class="glider" class:ready class:none={w === 0} style:clip-path={clip}></span>
  {#each options as o (o.value)}
    <button
      type="button"
      role="radio"
      aria-checked={o.value === value}
      tabindex={o.value === value ? 0 : -1}
      data-value={o.value}
      title={o.title}
      {disabled}
      onclick={() => onchange(o.value)}
      {onkeydown}
    >
      {#if o.icon}<o.icon size={size === "sm" ? 14 : 16} strokeWidth={1.9} />{/if}
      <span>{o.label}</span>
      {#if o.count !== undefined && o.count !== null}<span class="cnt num">{o.count}</span>{/if}
    </button>
  {/each}
</div>

<style>
  .seg {
    position: relative;
    display: inline-flex;
    align-items: center;
    gap: 2px;
    padding: 3px;
    border-radius: var(--r-control);
    background: var(--night);
  }
  .seg.stretch {
    display: flex;
  }
  .seg.stretch button {
    flex: 1;
  }
  .glider {
    position: absolute;
    inset: 0;
    /* верхняя грань 1px на высоте выреза (3px) */
    background:
      linear-gradient(var(--line-top), var(--line-top)) 0 3px / 100% 1px no-repeat,
      var(--surface-3);
    pointer-events: none;
  }
  .glider.none {
    opacity: 0;
  }
  .glider.ready {
    transition: clip-path var(--dur-glider) var(--ease);
  }
  button {
    position: relative;
    z-index: 1;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 7px;
    height: 32px;
    padding: 0 14px;
    border: 0;
    border-radius: var(--r-inner);
    background: none;
    color: var(--dust);
    font-size: 13.5px;
    font-weight: 500;
    white-space: nowrap;
    cursor: pointer;
    transition: color var(--dur) var(--ease);
  }
  button:hover:not(:disabled),
  button[aria-checked="true"] {
    color: var(--bone);
    font-weight: 500;
  }
  button[aria-checked="true"] :global(svg) {
    color: var(--acc-text);
  }
  .cnt {
    margin-left: -1px;
    color: var(--ash);
    font: 500 11.5px var(--font-mono);
  }
  button[aria-checked="true"] .cnt {
    color: var(--dust);
  }
  button:disabled {
    cursor: default;
    opacity: 0.55;
  }
  .seg-sm button {
    height: 28px;
    padding: 0 11px;
    font-size: 12.5px;
  }
  .seg-lg button {
    height: 40px;
    padding: 0 16px;
    font-size: 14px;
  }
</style>
