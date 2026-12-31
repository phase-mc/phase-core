<script lang="ts">
  // Поиск на Modrinth внутри раздела «Моды»: моды, шейдеры, ресурспаки — в выбранный профиль,
  // модпаки — новым профилем. Обложки из галерей Modrinth, только совместимое с версией профиля.
  // Раздел живёт между переходами: результаты сохраняются, поиск запускается, только когда вид открыт.
  import { ArrowUpRight, Check, ChevronDown, Download, Image, Layers, Package, RefreshCw, Search, Sparkles } from "@lucide/svelte";
  import { untrack } from "svelte";
  import Popover from "../../components/ui/Popover.svelte";
  import { api, isTauri, type CatalogHit, type CatalogKind, type CatalogSort, type Profile } from "../../lib/api";
  import { CATEGORIES } from "../../lib/catalog";
  import { formatCompact, formatNumber } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";
  import ProjectDialog from "./ProjectDialog.svelte";

  let { target }: { target: Profile | undefined } = $props();

  const PAGE = 30;
  const SORTS: CatalogSort[] = ["relevance", "downloads", "follows", "updated", "newest"];
  const ICONS: Record<CatalogKind, typeof Package> = { mod: Package, shader: Sparkles, resourcepack: Image, modpack: Layers };

  let query = $state("");
  let sort = $state<CatalogSort>("relevance");
  let category = $state<string | null>(null);
  let hits = $state<CatalogHit[]>([]);
  let total = $state(0);
  let loading = $state(true);
  let loadingMore = $state(false);
  let error = $state<string | null>(null);
  let installing = $state<Record<string, boolean>>({});
  let sortPop: Popover;
  let seq = 0;
  let loadedKey = "";

  const kind = $derived(app.modsKind);
  const isPack = $derived(kind === "modpack");
  const active = $derived(app.page === "mods" && app.modsView === "search");
  const params = $derived(`${kind}|${category ?? ""}|${sort}|${target?.id ?? ""}`);
  const packPct = $derived(app.packProgress && app.packProgress.total > 0 ? Math.round((app.packProgress.current / app.packProgress.total) * 100) : 0);

  async function load(more = false) {
    const profile = target;
    if (!profile) return;
    const my = ++seq;
    if (more) loadingMore = true;
    else {
      loadedKey = `${params}|${query.trim()}`;
      loading = true;
      error = null;
    }
    try {
      const page = await api.catalogSearch(
        { query: query.trim(), kind, category, sort, offset: more ? hits.length : 0, limit: PAGE },
        profile.id,
      );
      if (my !== seq) return;
      hits = more ? [...hits, ...page.hits] : page.hits;
      total = page.total;
    } catch (e) {
      if (my !== seq) return;
      if (more) app.fail(e);
      else {
        error = errorText(e);
        hits = [];
        loadedKey = "";
      }
    } finally {
      if (my === seq) {
        loading = false;
        loadingMore = false;
      }
    }
  }

  // Тип, категория, сортировка или профиль сменились — новый поиск, но только когда вид открыт.
  let debounce: ReturnType<typeof setTimeout> | undefined;
  $effect(() => {
    const key = params;
    if (!active) return;
    untrack(() => {
      if (`${key}|${query.trim()}` === loadedKey) return;
      clearTimeout(debounce);
      void load();
    });
  });
  // Сменился тип — категории у него свои.
  let lastKind = untrack(() => app.modsKind);
  $effect(() => {
    const k = kind;
    if (k !== lastKind) {
      lastKind = k;
      category = null;
    }
  });
  // Запрос, с которым раздел открыли из другого места: например, недостающий мод.
  $effect(() => {
    const q = app.modsQuery;
    if (!active || q === null) return;
    untrack(() => {
      app.modsQuery = null;
      query = q;
      category = null;
      clearTimeout(debounce);
      void load();
    });
  });
  function onInput() {
    clearTimeout(debounce);
    debounce = setTimeout(() => load(), 350);
  }

  // Открытая страница проекта. Закрывается, если тип или профиль под ней сменились.
  let opened = $state<CatalogHit | null>(null);
  $effect(() => {
    void kind;
    void target?.id;
    if (!active) opened = null;
    return () => (opened = null);
  });

  function installStatus(id: string) {
    if (isPack && app.packProgress && app.packProgress.stage !== "download") return tk(`profiles.wizard.stage.${app.packProgress.stage}`);
    return `${t("catalog.installing")} ${pct(id)}%`;
  }

  async function install(hit: CatalogHit, versionId: string | null = null) {
    const profile = target;
    const k = kind;
    if (!profile || installing[hit.projectId]) return;
    // Модпак становится новым профилем на диске — в предпросмотре браузера это честно недоступно.
    if (k === "modpack" && !isTauri) {
      app.toast("info", t("common.previewOnly"));
      return;
    }
    installing = { ...installing, [hit.projectId]: true };
    try {
      if (k === "modpack") {
        const res = await api.catalogInstallModpack(hit.projectId, null, profile.mcVersion, versionId);
        app.profiles = res.profiles;
        app.profilesSelected = res.profileId;
        app.toast("ok", t("catalog.packToast", { name: hit.title }));
        if (res.skipped.length) app.toast("info", t("profiles.wizard.skippedToast", { n: res.skipped.length }));
      } else {
        app.setContent(profile.id, k, await api.catalogInstall(profile.id, hit.projectId, k, versionId));
        app.toast("ok", t("catalog.installedToast", { name: hit.title, profile: profile.name }), {
          label: t("mods.showInstalled"),
          run: () => app.openMods(profile.id, k, "installed"),
        });
      }
      hits = hits.map((h) => (h.projectId === hit.projectId ? { ...h, installed: true } : h));
    } catch (e) {
      app.fail(e);
    } finally {
      const { [hit.projectId]: _, ...rest } = installing;
      installing = rest;
      if (k === "modpack") app.packProgress = null;
    }
  }

  function pct(id: string) {
    if (kind === "modpack") return packPct;
    const p = app.contentProgress[id];
    if (!p || p.total <= 0) return 0;
    return Math.round((p.current / p.total) * 100);
  }

  const lockedByGame = $derived(!isPack && app.busy && app.game.profileId === target?.id);
</script>

<div class="layout">
  <aside class="cats" aria-label={t("catalog.categories")}>
    <div class="cats-head">{t("catalog.categories")}</div>
    <button class="catbtn" aria-pressed={category === null} onclick={() => (category = null)}>{t("catalog.all")}</button>
    {#each CATEGORIES[kind] as c (c)}
      <button class="catbtn" aria-pressed={category === c} onclick={() => (category = category === c ? null : c)}>{tk(`catalog.cat.${c}`)}</button>
    {/each}
  </aside>

  <div class="results">
    <div class="summary">
      <div class="field-icon search">
        <Search size={16} />
        <input class="field" placeholder={t("catalog.placeholder")} bind:value={query} oninput={onInput} spellcheck="false" maxlength={100} />
      </div>
      <span class="caption num truncate-1">
        {#if !loading && !error}
          {t("catalog.results", { n: formatNumber(total) })}{#if !isPack && target}
            · {t("catalog.forProfile", { name: target.name })}{/if}
        {/if}
      </span>
      <button class="btn btn-ghost btn-sm sortbtn" onclick={(e) => sortPop.toggle(e.currentTarget)} aria-haspopup="true" aria-expanded="false">
        {tk(`catalog.sort.${sort}`)}<ChevronDown size={14} />
      </button>
    </div>

    <div class="scroll">
      {#if error}
        <div class="empty">
          <div class="etitle">{t("catalog.offline")}</div>
          <p class="caption">{error}</p>
          <button class="btn btn-secondary" onclick={() => load()}><RefreshCw size={15} />{t("common.retry")}</button>
        </div>
      {:else if loading && hits.length === 0}
        <div class="grid">
          {#each Array.from({ length: 12 }) as _, i (i)}
            <div class="card hit"><div class="skeleton cover"></div><div class="hbody"><span class="skeleton sk1"></span><span class="skeleton sk2"></span><span class="skeleton sk3"></span></div></div>
          {/each}
        </div>
      {:else if hits.length === 0}
        <div class="empty">
          <span class="eicon"><Search size={22} /></span>
          <div class="etitle">{t("catalog.noResults")}</div>
          <p class="caption">{t("catalog.noResultsD")}</p>
        </div>
      {:else}
        {@const KindIcon = ICONS[kind]}
        <div class="grid" class:pack={isPack} class:stale={loading}>
          {#each hits as hit (hit.projectId)}
            <article class="card hit">
              <div class="cover" class:plain={!hit.galleryUrl}>
                {#if hit.galleryUrl}
                  <img src={hit.galleryUrl} alt="" loading="lazy" />
                {:else if hit.iconUrl}
                  <img class="ficon" src={hit.iconUrl} alt="" loading="lazy" />
                {/if}
              </div>
              <div class="hbody">
                <div class="htop">
                  <span class="hicon">
                    {#if hit.iconUrl}<img src={hit.iconUrl} alt="" loading="lazy" />{:else}<KindIcon size={18} />{/if}
                  </span>
                  <div class="htitle">
                    <h3 class="truncate-1" title={hit.title}><button class="open" onclick={() => (opened = hit)}>{hit.title}</button></h3>
                    <span class="caption truncate-1">{hit.author}</span>
                  </div>
                </div>
                <p class="desc clamp-2">{hit.description}</p>
                <div class="hfoot">
                  <span class="stat" title={t("catalog.downloads")}><Download size={13} />{formatCompact(hit.downloads)}</span>
                  <span class="grow"></span>
                  {#if hit.installed}
                    <span class="done"><Check size={15} />{isPack ? t("catalog.packInstalled") : t("catalog.installed")}</span>
                  {:else if installing[hit.projectId]}
                    <span class="installing num truncate-1">{installStatus(hit.projectId)}</span>
                  {:else}
                    <button
                      class="btn btn-accent btn-sm"
                      disabled={lockedByGame || (isPack && Object.keys(installing).length > 0)}
                      onclick={() => install(hit)}
                    >
                      <Download size={14} />{isPack ? t("catalog.installPack") : t("catalog.install")}
                    </button>
                  {/if}
                </div>
              </div>
            </article>
          {/each}
        </div>
        {#if hits.length < total}
          <div class="more">
            <button class="btn btn-secondary" disabled={loadingMore} onclick={() => load(true)}>
              {#if loadingMore}<RefreshCw size={15} />{:else}<ArrowUpRight size={15} />{/if}{t("common.showMore")}
            </button>
          </div>
        {/if}
      {/if}
    </div>
  </div>
</div>

{#if target}
  <ProjectDialog
    hit={opened}
    {kind}
    profile={target}
    busy={!!opened && !!installing[opened.projectId]}
    locked={lockedByGame || (isPack && Object.keys(installing).length > 0)}
    status={opened ? installStatus(opened.projectId) : ""}
    oninstall={install}
    onclose={() => (opened = null)}
  />
{/if}

<Popover bind:this={sortPop} placement="bottom-end" width={230}>
  {#snippet children(close)}
    <div class="menu">
      {#each SORTS as s (s)}
        <button
          class="menu-item"
          onclick={() => {
            sort = s;
            close();
          }}
        >
          <span class="grow">{tk(`catalog.sort.${s}`)}</span>
          {#if s === sort}<Check size={15} />{/if}
        </button>
      {/each}
    </div>
  {/snippet}
</Popover>

<style>
  .search {
    flex: 1;
    min-width: 200px;
    max-width: 420px;
  }
  .sortbtn {
    gap: 6px;
    margin-right: -6px;
  }
  .layout {
    display: grid;
    flex: 1;
    grid-template-columns: 196px minmax(0, 1fr);
    gap: 20px;
    min-height: 0;
  }
  .cats {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-height: 0;
    padding-right: 4px;
    overflow-y: auto;
  }
  .cats-head {
    padding: 2px 10px 8px;
    color: var(--ash);
    font-size: 12px;
    font-weight: 600;
  }
  .catbtn {
    flex-shrink: 0;
    height: 34px;
    padding: 0 10px;
    border: 0;
    border-radius: var(--r-inner);
    background: none;
    color: var(--dust);
    font-size: 13.5px;
    font-weight: 500;
    text-align: left;
    cursor: pointer;
    transition:
      background-color var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .catbtn:hover {
    background: var(--fill-1);
    color: var(--bone);
  }
  .catbtn[aria-pressed="true"] {
    background: var(--fill-2);
    box-shadow: inset 0 0 0 1px var(--line);
    color: var(--bone);
  }
  .results {
    display: flex;
    flex-direction: column;
    gap: 6px;
    min-width: 0;
    min-height: 0;
  }
  .summary {
    display: flex;
    align-items: center;
    gap: 12px;
    min-height: 40px;
    padding-bottom: 6px;
  }
  .summary .caption {
    flex: 1;
    min-width: 0;
  }
  .scroll {
    flex: 1;
    min-height: 0;
    margin-right: -6px;
    padding-right: 6px;
    overflow-y: auto;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(224px, 1fr));
    gap: 12px;
    padding-bottom: 8px;
  }
  /* Вся карточка открывает страницу проекта; кнопка установки лежит выше. */
  .open {
    padding: 0;
    border: 0;
    background: none;
    color: inherit;
    font: inherit;
    letter-spacing: inherit;
    text-align: left;
    cursor: pointer;
  }
  .open::after {
    position: absolute;
    inset: 0;
    border-radius: var(--r-card);
    content: "";
  }
  .open:focus-visible {
    outline: none;
  }
  .open:focus-visible::after {
    outline: 2px solid var(--acc);
    outline-offset: -2px;
  }
  .hfoot .btn {
    position: relative;
    z-index: 1;
  }
  .hit {
    position: relative;
    display: flex;
    flex-direction: column;
    overflow: hidden;
    transition:
      transform 300ms var(--ease),
      box-shadow var(--dur) var(--ease);
  }
  .hit:hover {
    box-shadow:
      var(--rim),
      inset 0 0 0 1px var(--line-strong);
    transform: translateY(-2px);
  }
  .cover {
    position: relative;
    height: 84px;
    overflow: hidden;
    background: linear-gradient(135deg, var(--surface-3), var(--night));
  }
  /* Нет картинки из галереи — иконка проекта на поверхности. */
  .cover.plain {
    display: grid;
    place-items: center;
    background:
      radial-gradient(160px 80px at 90% 0%, color-mix(in srgb, var(--acc) 12%, transparent), transparent 70%),
      var(--surface-2);
  }
  .cover .ficon {
    width: 56px;
    height: 56px;
    margin-top: -14px;
    border-radius: var(--r-control);
    object-fit: cover;
    opacity: 0.9;
  }
  .cover img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    transition: transform var(--dur-zoom) var(--ease);
  }
  .cover::after {
    content: "";
    position: absolute;
    inset: 0;
    background: linear-gradient(180deg, transparent 30%, color-mix(in srgb, var(--surface-1) 88%, transparent));
  }
  .hit:hover .cover img {
    transform: scale(1.04);
  }
  .hbody {
    display: flex;
    flex: 1;
    flex-direction: column;
    gap: 7px;
    padding: 0 12px 12px;
  }
  .htop {
    position: relative;
    z-index: 1;
    display: flex;
    align-items: flex-end;
    gap: 10px;
    margin-top: -20px;
  }
  .hicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 44px;
    height: 44px;
    overflow: hidden;
    border: 2px solid var(--surface-1);
    border-radius: var(--r-card);
    background: var(--surface-2);
    color: var(--dust);
  }
  .hicon img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .htitle {
    display: flex;
    flex-direction: column;
    min-width: 0;
    padding-bottom: 1px;
    line-height: 1.25;
  }
  .htitle h3 {
    margin: 0;
    font-size: 14.5px;
    font-weight: 600;
  }
  .desc {
    flex: 1;
    margin: 0;
    color: var(--dust);
    font-size: 12.5px;
    line-height: 1.45;
  }
  .hfoot {
    display: flex;
    align-items: center;
    gap: 8px;
    min-height: 32px;
  }
  .grid.pack {
    grid-template-columns: repeat(auto-fill, minmax(268px, 1fr));
  }
  .stat {
    display: inline-flex;
    flex-shrink: 1;
    align-items: center;
    gap: 4px;
    min-width: 0;
    overflow: hidden;
    color: var(--ash);
    font-size: 12px;
    white-space: nowrap;
  }
  .stat :global(svg) {
    flex-shrink: 0;
  }
  .grow {
    flex: 1;
  }
  .hfoot .btn,
  .done,
  .installing {
    flex-shrink: 0;
  }
  .done {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    color: var(--ok-text);
    font-size: 12.5px;
    font-weight: 600;
  }
  .installing {
    color: var(--acc-text);
    font-size: 12.5px;
    font-weight: 600;
  }
  .more {
    display: flex;
    justify-content: center;
    padding: 8px 0 12px;
  }
  .sk1 {
    width: 60%;
    height: 14px;
    margin-top: 12px;
  }
  .sk2 {
    width: 90%;
    height: 10px;
  }
  .sk3 {
    width: 70%;
    height: 10px;
  }
  .empty {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    min-height: 260px;
    text-align: center;
  }
  .empty p {
    margin: 0 0 8px;
  }
  .eicon {
    display: grid;
    place-items: center;
    width: 52px;
    height: 52px;
    border-radius: var(--r-card);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .etitle {
    font-size: 16px;
    font-weight: 600;
  }
  @media (max-width: 1180px) {
    .layout {
      grid-template-columns: 168px minmax(0, 1fr);
      gap: 14px;
    }
  }
  .grid.stale {
    opacity: 0.6;
    transition: opacity var(--dur) var(--ease);
  }
</style>
