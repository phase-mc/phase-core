<script lang="ts">
  // «Моды»: сначала то, что установлено в выбранном профиле (включить, выключить, обновить, удалить, открыть папку),
  // рядом — «Найти на Modrinth»: моды, шейдеры, ресурспаки в профиль, модпаки — новым профилем.
  import { Check, ChevronDown, HardDrive, Image, Layers, Package, Search, Sparkles } from "@lucide/svelte";
  import { untrack } from "svelte";
  import ProfileIcon from "../components/ProfileIcon.svelte";
  import Popover from "../components/ui/Popover.svelte";
  import Segmented from "../components/ui/Segmented.svelte";
  import type { CatalogKind, ContentKind } from "../lib/api";
  import { CATALOG_KINDS } from "../lib/catalog";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { app, type ModsView } from "../lib/stores/app.svelte";
  import ModrinthSearch from "./mods/ModrinthSearch.svelte";
  import ContentList from "./profiles/ContentList.svelte";

  const ICONS: Record<CatalogKind, typeof Package> = { mod: Package, shader: Sparkles, resourcepack: Image, modpack: Layers };
  const CONTENT_KINDS: ContentKind[] = ["mod", "shader", "resourcepack"];

  let targetPop: Popover;
  let searchSeen = $state(false);

  const target = $derived(app.profileById(app.modsProfile) ?? app.activeProfile);
  const view = $derived(app.modsView);
  const installedKind = $derived<ContentKind>(app.modsKind === "modpack" ? "mod" : app.modsKind);
  const isPack = $derived(view === "search" && app.modsKind === "modpack");

  // Поиск на Modrinth собирается при первом открытии и дальше хранит свои результаты.
  $effect(() => {
    if (view === "search") searchSeen = true;
  });

  // Счётчики у типов: все три списка профиля в кэше, свежие — в фоне.
  $effect(() => {
    const id = target?.id;
    void app.contentVersion;
    if (!id) return;
    untrack(() => {
      for (const k of CONTENT_KINDS) app.loadContent(id, k).catch(() => {});
    });
  });

  const views = $derived<{ value: ModsView; label: string; icon: typeof Package }[]>([
    { value: "installed", label: t("mods.views.installed"), icon: HardDrive },
    { value: "search", label: t("mods.views.search"), icon: Search },
  ]);
  const kinds = $derived(
    (view === "search" ? CATALOG_KINDS : CONTENT_KINDS).map((k) => ({
      value: k,
      label: tk(`catalog.kind.${k}`),
      icon: ICONS[k],
      count: view === "installed" && target && k !== "modpack" ? (app.contentOf(target.id, k)?.length ?? null) : null,
    })),
  );
  const kindValue = $derived<CatalogKind>(view === "search" ? app.modsKind : installedKind);

  function setView(v: ModsView) {
    if (v === "installed" && app.modsKind === "modpack") app.modsKind = "mod";
    app.modsView = v;
  }
</script>

<section class="mods">
  <header class="head">
    <div class="htext">
      <div class="tline">
        <h1 class="page-title">{t("mods.title")}</h1>
        <span class="chip mono compat" title={t("catalog.compatHint", { v: target?.mcVersion ?? "" })}>Fabric {target?.mcVersion ?? ""}</span>
      </div>
      <p class="caption sub">{t("mods.lead")}</p>
    </div>
    {#if isPack}
      <span class="chip packnote"><Layers size={14} />{t("catalog.packNote")}</span>
    {:else if target}
      <button class="target" onclick={(e) => targetPop.toggle(e.currentTarget)} aria-haspopup="true" aria-expanded="false" title={t("mods.targetMenu")}>
        <ProfileIcon name={target.name} hue={target.hue} size={30} />
        <span class="tmeta">
          <span class="caption">{t("mods.target")}</span>
          <span class="tname truncate-1">{target.name}</span>
        </span>
        <ChevronDown size={15} />
      </button>
    {/if}
  </header>

  <div class="bar">
    <Segmented options={views} value={view} onchange={setView} label={t("mods.title")} />
    <span class="grow"></span>
    <Segmented options={kinds} value={kindValue} onchange={(k) => (app.modsKind = k)} label={t("mods.kinds")} />
  </div>

  <div class="body">
    {#if target}
      <div class="pane" class:shown={view === "installed"}>
        <ContentList profile={target} kind={installedKind} onsearch={() => setView("search")} />
      </div>
      {#if searchSeen}
        <div class="pane" class:shown={view === "search"}>
          <ModrinthSearch {target} />
        </div>
      {/if}
    {/if}
  </div>
</section>

<Popover bind:this={targetPop} placement="bottom-end" width={290} label={t("mods.targetMenu")}>
  {#snippet children(close)}
    <div class="menu">
      <div class="mhead">{t("mods.targetMenu")}</div>
      {#each app.profiles.profiles as p (p.id)}
        <button
          class="menu-item prow"
          onclick={() => {
            app.modsProfile = p.id;
            close();
          }}
        >
          <ProfileIcon name={p.name} hue={p.hue} size={28} />
          <span class="pmeta">
            <span class="truncate-1">{p.name}</span>
            <span class="caption"><span class="num">{p.mcVersion}</span> · {p.core ? tk(`presets.${p.fpsPreset}`) : t("profiles.noCore")}</span>
          </span>
          {#if p.id === target?.id}<span class="pcheck"><Check size={16} /></span>{/if}
        </button>
      {/each}
    </div>
  {/snippet}
</Popover>

<style>
  .mods {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-height: 0;
    padding: clamp(18px, 3.4vh, 32px) var(--gutter) 20px;
  }
  .head {
    display: flex;
    align-items: flex-end;
    justify-content: space-between;
    gap: 16px;
    padding-bottom: 18px;
  }
  .htext {
    min-width: 0;
  }
  .tline {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .compat {
    height: 22px;
    font-size: 11px;
  }
  .sub {
    margin: 4px 0 0;
    font-size: 13.5px;
  }
  .target {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 10px;
    min-width: 0;
    max-width: 300px;
    height: 48px;
    padding: 0 12px 0 8px;
    border: 1px solid var(--line);
    border-radius: var(--r-control);
    background: var(--surface-2);
    color: var(--bone);
    text-align: left;
    cursor: pointer;
    transition:
      border-color var(--dur) var(--ease),
      background-color var(--dur) var(--ease);
  }
  .target:hover,
  .target:global([aria-expanded="true"]) {
    border-color: var(--line-strong);
    background: var(--surface-3);
  }
  .target > :global(svg) {
    flex-shrink: 0;
    color: var(--ash);
  }
  .tmeta {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.25;
  }
  .tmeta .caption {
    font-size: 11.5px;
  }
  .tname {
    font-size: 14px;
    font-weight: 600;
  }
  .packnote {
    flex-shrink: 0;
    height: 32px;
    color: var(--acc-text);
  }
  .bar {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 10px;
    padding-bottom: 16px;
  }
  .grow {
    flex: 1;
  }
  .body {
    position: relative;
    display: flex;
    flex: 1;
    min-height: 0;
  }
  .pane {
    display: none;
    flex: 1;
    flex-direction: column;
    min-width: 0;
    min-height: 0;
  }
  .pane.shown {
    display: flex;
    animation: page-show 160ms var(--ease) backwards;
  }
  .mhead {
    padding: 8px 10px 6px;
    color: var(--ash);
    font-size: 12px;
    font-weight: 600;
  }
  .prow {
    min-height: 46px;
  }
  .pmeta {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;
    line-height: 1.3;
  }
  .pcheck {
    display: grid;
    color: var(--ok);
  }
</style>
