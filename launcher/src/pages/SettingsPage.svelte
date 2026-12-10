<script lang="ts">
  import { FolderCog, Gauge, Monitor, Palette, UserRound } from "@lucide/svelte";
  import type { Component } from "svelte";
  import { t, type TKey } from "../lib/i18n/index.svelte";
  import { app, type SettingsSection } from "../lib/stores/app.svelte";
  import Accounts from "./settings/Accounts.svelte";
  import Appearance from "./settings/Appearance.svelte";
  import Files from "./settings/Files.svelte";
  import GameWindow from "./settings/GameWindow.svelte";
  import Performance from "./settings/Performance.svelte";

  const SECTIONS: { id: SettingsSection; label: TKey; icon: Component<{ size?: number }> }[] = [
    { id: "accounts", label: "settings.sections.accounts", icon: UserRound },
    { id: "appearance", label: "settings.sections.appearance", icon: Palette },
    { id: "performance", label: "settings.sections.performance", icon: Gauge },
    { id: "game", label: "settings.sections.game", icon: Monitor },
    { id: "files", label: "settings.sections.files", icon: FolderCog },
  ];

  let nav: HTMLElement;
  let y = $state(0);
  let ready = $state(false);

  $effect(() => {
    const el = nav?.querySelector<HTMLElement>(`[data-id="${app.settingsSection}"]`);
    if (!el) return;
    y = el.offsetTop;
    if (!ready) requestAnimationFrame(() => (ready = true));
  });
</script>

<section class="set">
  <header class="head">
    <h1 class="page-title">{t("settings.title")}</h1>
  </header>
  <div class="cols">
    <aside class="side">
      <nav class="subnav" bind:this={nav} aria-label={t("settings.title")}>
        <span class="glider" class:ready style:transform="translateY({y}px)"></span>
        {#each SECTIONS as s (s.id)}
          <button class="sub" data-id={s.id} aria-current={app.settingsSection === s.id ? "page" : undefined} onclick={() => (app.settingsSection = s.id)}>
            <s.icon size={17} />{t(s.label)}
          </button>
        {/each}
      </nav>
    </aside>

    <div class="content">
      {#key app.settingsSection}
        <div class="inner page-in">
          {#if app.settingsSection === "accounts"}
            <Accounts />
          {:else if app.settingsSection === "appearance"}
            <Appearance />
          {:else if app.settingsSection === "performance"}
            <Performance />
          {:else if app.settingsSection === "game"}
            <GameWindow />
          {:else}
            <Files />
          {/if}
        </div>
      {/key}
    </div>
  </div>
</section>

<style>
  /* Раздел «Настройки»: подразделы слева, колонка до 980px. */
  .set {
    display: flex;
    flex: 1;
    flex-direction: column;
    width: 100%;
    max-width: calc(1180px + 2 * var(--gutter));
    min-height: 0;
    padding: clamp(18px, 3.4vh, 32px) var(--gutter) 0;
  }
  .head {
    padding-bottom: 18px;
  }
  .cols {
    display: grid;
    flex: 1;
    grid-template-columns: 200px minmax(0, 980px);
    gap: 28px;
    min-height: 0;
  }
  .side {
    display: flex;
    flex-direction: column;
    gap: 18px;
  }
  .subnav {
    position: relative;
    display: flex;
    flex-direction: column;
    gap: 2px;
  }
  .glider {
    position: absolute;
    top: 0;
    left: 0;
    width: 100%;
    height: 40px;
    border-radius: var(--r-control);
    background: var(--fill-2);
    box-shadow: inset 0 1px 0 var(--line-top);
    pointer-events: none;
  }
  .glider.ready {
    transition: transform var(--dur-glider) var(--ease);
  }
  .sub {
    position: relative;
    z-index: 1;
    display: flex;
    align-items: center;
    gap: 10px;
    height: 40px;
    padding: 0 12px;
    border: 0;
    border-radius: var(--r-control);
    background: none;
    color: var(--dust);
    font-size: 14px;
    font-weight: 500;
    text-align: left;
    cursor: pointer;
    transition: color var(--dur) var(--ease);
  }
  .sub:hover,
  .sub[aria-current="page"] {
    color: var(--bone);
  }
  .sub[aria-current="page"] :global(svg) {
    color: var(--acc-text);
  }
  .content {
    min-width: 0;
    min-height: 0;
    padding: 0 6px 28px 0;
    overflow-y: auto;
  }
  .inner {
    display: flex;
    flex-direction: column;
    gap: 14px;
    padding-top: 2px;
  }
</style>
