<script lang="ts">
  import { Check, Layers } from "@lucide/svelte";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { app } from "../lib/stores/app.svelte";
  import ProfileIcon from "./ProfileIcon.svelte";

  let { close }: { close: () => void } = $props();
</script>

<div class="menu">
  <div class="head">{t("top.profileMenu")}</div>
  {#each app.profiles.profiles as p (p.id)}
    <button
      class="menu-item row"
      disabled={app.busy && p.id !== app.profiles.activeId}
      onclick={async () => {
        await app.setActiveProfile(p.id);
        close();
      }}
    >
      <ProfileIcon name={p.name} hue={p.hue} size={30} />
      <span class="meta">
        <span class="truncate-1">{p.name}</span>
        <span class="caption">{p.core ? tk(`presets.${p.fpsPreset}`) : t("profiles.noCore")} · <span class="mono">{p.mcVersion}</span></span>
      </span>
      {#if p.id === app.profiles.activeId}<span class="check"><Check size={16} /></span>{/if}
    </button>
  {/each}
  <div class="menu-sep"></div>
  <button
    class="menu-item"
    onclick={() => {
      app.profileOpen = null;
      app.goto("profiles");
      close();
    }}
  >
    <Layers size={16} />{t("top.allProfiles")}
  </button>
</div>

<style>
  .head {
    padding: 10px 10px 6px;
    color: var(--ash);
    font: 600 10.5px var(--font-mono);
    letter-spacing: 0.1em;
    text-transform: uppercase;
  }
  .row {
    min-height: 48px;
  }
  .meta {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;
    line-height: 1.3;
  }
  .check {
    display: grid;
    color: var(--ok);
  }
</style>
