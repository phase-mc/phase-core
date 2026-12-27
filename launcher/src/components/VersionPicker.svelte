<script lang="ts">
  // Выбор версии Minecraft: кнопка-поле и список с поиском. Сначала версии, под которые есть мод Phase Core,
  // ниже — остальные: там работают Fabric, FPS-ядро и моды с Modrinth, и список прямо об этом говорит.
  import { Check, ChevronDown, Search } from "@lucide/svelte";
  import { api, type GameVersion } from "../lib/api";
  import { t } from "../lib/i18n/index.svelte";
  import { errorText } from "../lib/stores/app.svelte";
  import { groupVersions, versionYear } from "../lib/versions";
  import Popover from "./ui/Popover.svelte";

  let { value = $bindable(), disabled = false, labelledby }: { value: string; disabled?: boolean; labelledby?: string } = $props();

  let pop: Popover;
  let search = $state<HTMLInputElement | null>(null);
  let list = $state<HTMLDivElement | null>(null);
  let versions = $state<GameVersion[] | null>(null);
  let error = $state<string | null>(null);
  let query = $state("");

  const groups = $derived(groupVersions(versions ?? [], query));
  const current = $derived(versions?.find((v) => v.id === value));

  async function load() {
    error = null;
    try {
      versions = await api.listGameVersions();
    } catch (e) {
      error = errorText(e);
    }
  }
  void load();

  function opened() {
    query = "";
    if (error) void load();
    requestAnimationFrame(() => {
      search?.focus();
      list?.querySelector('[aria-selected="true"]')?.scrollIntoView({ block: "center" });
    });
  }

  function choose(id: string) {
    value = id;
    pop.close();
  }

  /** Стрелки ходят по списку, Enter в поиске берёт первую найденную. */
  function onkeydown(e: KeyboardEvent) {
    const items = [...(list?.querySelectorAll<HTMLButtonElement>("button") ?? [])];
    const at = items.indexOf(document.activeElement as HTMLButtonElement);
    if (e.key === "ArrowDown") items[Math.min(at + 1, items.length - 1)]?.focus();
    else if (e.key === "ArrowUp") (at <= 0 ? search : items[at - 1])?.focus();
    else if (e.key === "Enter" && at < 0) items[0]?.click();
    else return;
    e.preventDefault();
  }
</script>

<button
  type="button"
  class="field pick"
  {disabled}
  aria-haspopup="listbox"
  aria-expanded="false"
  aria-labelledby={labelledby}
  onclick={(e) => pop.toggle(e.currentTarget)}
>
  <span class="num">{value}</span>
  {#if current}
    <span class="note" class:has={current.phaseMod}>{current.phaseMod ? t("versions.withMod") : t("versions.withoutMod")}</span>
  {/if}
  <ChevronDown size={15} />
</button>

<Popover bind:this={pop} placement="bottom-start" width={360} offset={6} label={t("versions.title")} onopen={opened}>
  <div class="box" {onkeydown} role="presentation">
    <div class="field-icon">
      <Search size={15} />
      <input class="field" bind:this={search} bind:value={query} spellcheck="false" placeholder={t("versions.search")} aria-label={t("versions.search")} />
    </div>
    <div class="list" bind:this={list} role="listbox" aria-label={t("versions.title")}>
      {#if error}
        <div class="empty">
          <span>{error}</span>
          <button type="button" class="btn btn-secondary btn-sm" onclick={load}>{t("common.retry")}</button>
        </div>
      {:else if !versions}
        {#each [0, 1, 2, 3] as i (i)}<span class="skeleton sk"></span>{/each}
      {:else if !groups.length}
        <div class="empty">{t("versions.none")}</div>
      {/if}
      {#each groups as g (g.phaseMod)}
        <div class="ghead">{g.phaseMod ? t("versions.groupMod") : t("versions.groupOther")}</div>
        {#each g.items as v (v.id)}
          <button type="button" class="menu-item" role="option" aria-selected={v.id === value} onclick={() => choose(v.id)}>
            <span class="num id">{v.id}</span>
            <span class="caption">{versionYear(v)}</span>
            {#if v.id === value}<Check size={15} />{/if}
          </button>
        {/each}
      {/each}
    </div>
  </div>
</Popover>

<style>
  .pick {
    display: flex;
    align-items: center;
    gap: 10px;
    text-align: left;
    cursor: pointer;
  }
  .pick:disabled {
    cursor: default;
  }
  .pick > :global(svg) {
    flex-shrink: 0;
    margin-left: auto;
    color: var(--ash);
  }
  .note {
    color: var(--ash);
    font-size: 13px;
  }
  .note.has {
    color: var(--acc-text);
  }
  .box {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }
  .list {
    display: flex;
    flex-direction: column;
    max-height: min(320px, 44vh);
    overflow-y: auto;
  }
  .ghead {
    padding: 10px 10px 6px;
    color: var(--ash);
    font-size: 12px;
    font-weight: 600;
    line-height: 1.4;
  }
  .id {
    min-width: 64px;
    font-weight: 600;
  }
  .menu-item {
    flex-shrink: 0;
  }
  .menu-item > :global(svg) {
    margin-left: auto;
    color: var(--acc-text);
  }
  .sk {
    height: 34px;
    margin: 3px 0;
  }
  .empty {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
    padding: 14px 10px;
    color: var(--dust);
    font-size: 13.5px;
  }
</style>
