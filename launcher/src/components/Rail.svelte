<script lang="ts">
  // Левая панель разделов: значок и подпись у каждого, скользящая подложка (420ms), «Настройки» внизу.
  // Панель начинается под шапкой; знак и словесный знак лежат в шапке над ней.
  import { Heart, Layers, Play, Puzzle, Settings, Shirt, UsersRound } from "@lucide/svelte";
  import type { Component } from "svelte";
  import { api } from "../lib/api";
  import { t, type TKey } from "../lib/i18n/index.svelte";
  import { app, PAGES, type Page } from "../lib/stores/app.svelte";

  // art — под панелью скриншот-фон «Играть»: текст светлый в обеих темах.
  let { art = false }: { art?: boolean } = $props();

  const ITEMS: Record<Page, { icon: Component<{ size?: number; strokeWidth?: number }>; label: TKey; key: string }> = {
    play: { icon: Play, label: "nav.play", key: "Ctrl+1" },
    mods: { icon: Puzzle, label: "nav.mods", key: "Ctrl+2" },
    profiles: { icon: Layers, label: "nav.profiles", key: "Ctrl+3" },
    wardrobe: { icon: Shirt, label: "nav.wardrobe", key: "Ctrl+4" },
    network: { icon: UsersRound, label: "nav.network", key: "Ctrl+5" },
    settings: { icon: Settings, label: "nav.settings", key: "Ctrl+," },
  };
  const ORDER: Page[] = [...PAGES, "settings"];

  let list = $state<HTMLElement | null>(null);
  let y = $state(0);
  let ready = $state(false);
  // При смене размера окна подложка встаёт на место сразу, без скольжения.
  let instant = $state(false);

  function measure() {
    const el = list?.querySelector<HTMLElement>(`[data-page="${app.page}"]`);
    if (!el) return;
    y = el.offsetTop;
    if (!ready) requestAnimationFrame(() => (ready = true));
  }

  $effect(() => {
    void app.page;
    void t("nav.play");
    measure();
  });

  $effect(() => {
    if (!list) return;
    const ro = new ResizeObserver(() => {
      instant = true;
      measure();
      requestAnimationFrame(() => (instant = false));
    });
    ro.observe(list);
    return () => ro.disconnect();
  });

  // Стрелки вверх и вниз — соседний раздел, Home и End — первый и последний.
  function onkeydown(e: KeyboardEvent) {
    const i = ORDER.indexOf(app.page);
    let next: Page | null = null;
    if (e.key === "ArrowDown") next = ORDER[(i + 1) % ORDER.length];
    else if (e.key === "ArrowUp") next = ORDER[(i + ORDER.length - 1) % ORDER.length];
    else if (e.key === "Home") next = ORDER[0];
    else if (e.key === "End") next = ORDER[ORDER.length - 1];
    if (!next) return;
    e.preventDefault();
    app.goto(next);
    list?.querySelector<HTMLElement>(`[data-page="${next}"]`)?.focus();
  }
</script>

{#snippet item(page: Page)}
  {@const it = ITEMS[page]}
  <button
    class="item"
    data-page={page}
    aria-current={app.page === page ? "page" : undefined}
    tabindex={app.page === page ? 0 : -1}
    title="{t(it.label)} · {it.key}"
    onclick={() => app.goto(page)}
    {onkeydown}
  >
    <span class="icon">
      <it.icon size={20} strokeWidth={1.75} />
      {#if page === "play" && app.game.phase !== "idle"}
        <span class="live" class:running={app.game.phase === "running"}></span>
      {/if}
    </span>
    <span class="label">{t(it.label)}</span>
  </button>
{/snippet}

<nav class="rail" class:on-art={art} aria-label={t("nav.main")}>
  <div class="items" bind:this={list}>
    <span class="glider" class:ready={ready && !instant} style:transform="translateY({y}px)"></span>
    {#each PAGES as page (page)}
      {@render item(page)}
    {/each}
    <span class="grow"></span>
    {#if app.supportReady}
      <button class="item support" title={t("nav.supportHint")} onclick={() => api.supportOpen().catch((e) => app.fail(e))}>
        <span class="icon"><Heart size={20} strokeWidth={1.75} /></span>
        <span class="label">{t("nav.support")}</span>
      </button>
    {/if}
    {@render item("settings")}
  </div>
</nav>

<style>
  .rail {
    position: absolute;
    top: var(--top-h);
    bottom: 0;
    left: 0;
    z-index: 20;
    display: flex;
    width: var(--rail-w);
    padding: 6px 0 14px;
    color: var(--bone);
  }
  .items {
    position: relative;
    display: flex;
    flex: 1;
    flex-direction: column;
    align-items: center;
    gap: 4px;
  }
  .grow {
    flex: 1;
  }
  .glider {
    position: absolute;
    top: 0;
    left: 50%;
    width: var(--rail-item);
    height: var(--rail-item-h);
    margin-left: calc(var(--rail-item) / -2);
    border-radius: var(--r-btn);
    background: color-mix(in srgb, var(--bone) 8%, transparent);
    box-shadow: inset 0 1px 0 var(--line-top);
    pointer-events: none;
  }
  .glider.ready {
    transition: transform var(--dur-glider) var(--ease);
  }
  .item {
    position: relative;
    z-index: 1;
    display: flex;
    flex-shrink: 0;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 5px;
    width: var(--rail-item);
    height: var(--rail-item-h);
    padding: 0;
    border: 0;
    border-radius: var(--r-btn);
    background: none;
    color: var(--dust);
    cursor: pointer;
    transition:
      color var(--dur) var(--ease),
      background-color var(--dur) var(--ease);
  }
  /* Подпись длиннее остальных: место берём у полей панели. */
  .support {
    width: calc(var(--rail-w) - 2px);
  }
  .support .label {
    max-width: none;
    font-size: 11px;
  }
  .item:hover {
    color: var(--bone);
    background: color-mix(in srgb, var(--bone) 4%, transparent);
  }
  .item[aria-current="page"] {
    color: var(--bone);
    background: none;
  }
  .item[aria-current="page"] .icon {
    color: var(--acc-text);
  }
  .on-art .item[aria-current="page"] .icon {
    color: var(--acc);
  }
  .icon {
    position: relative;
    display: grid;
    place-items: center;
    transition: color var(--dur) var(--ease);
  }
  .label {
    max-width: calc(var(--rail-item) - 6px);
    overflow: hidden;
    font-size: 11.5px;
    font-weight: 500;
    line-height: 1.1;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .live {
    position: absolute;
    top: -2px;
    right: -5px;
    width: 7px;
    height: 7px;
    border-radius: 9999px;
    background: var(--acc);
    box-shadow: 0 0 0 2px var(--night);
  }
  .live.running {
    background: var(--ok);
  }
  .on-art .live {
    box-shadow: 0 0 0 2px #0b0b0d;
  }
</style>
