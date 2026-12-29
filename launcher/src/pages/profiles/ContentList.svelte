<script lang="ts">
  // Установленное в профиле: моды, ресурспаки или шейдеры. Включить, выключить, обновить с Modrinth, удалить, открыть папку.
  // Список живёт в кэше стора: при переходах виден сразу, свежий приходит в фоне без скелетонов.
  // Моды ядра Phase — отдельной группой: их ставит и обновляет сам лаунчер при запуске, кнопкой их не обновляют.
  import { ArrowRight, FolderOpen, Image, Package, Pin, PinOff, RefreshCw, Search, Sparkles, Trash2 } from "@lucide/svelte";
  import Switch from "../../components/ui/Switch.svelte";
  import { api, type ContentKind, type InstalledItem, type Profile, type UpdateItem } from "../../lib/api";
  import { formatBytes } from "../../lib/format";
  import { t } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";
  import ModGroups from "./ModGroups.svelte";

  // compact — в узком листе-инспекторе: без колонки размера, кнопки панели — иконками.
  // onsearch — «Найти на Modrinth»; по умолчанию открывает поиск раздела «Моды» для этого профиля.
  let {
    profile,
    kind,
    compact = false,
    onsearch,
  }: { profile: Profile; kind: ContentKind; compact?: boolean; onsearch?: () => void } = $props();

  let error = $state<string | null>(null);
  let updError = $state<string | null>(null);
  let filter = $state("");
  let pending = $state<Record<string, boolean>>({});
  let all = $state(false);

  const items = $derived(app.contentOf(profile.id, kind));
  const folderTarget = $derived(kind === "mod" ? "mods" : kind === "resourcepack" ? "resourcepacks" : "shaderpacks");
  const Icon = $derived(kind === "mod" ? Package : kind === "resourcepack" ? Image : Sparkles);
  const emptyKey = $derived(kind === "mod" ? "profiles.list.emptyMods" : kind === "resourcepack" ? "profiles.list.emptyResourcepacks" : "profiles.list.emptyShaders");
  const locked = $derived(app.busy && app.game.profileId === profile.id);

  // Обновления — только для модов: так их сверяет бэкенд (по sha1 и версии профиля).
  const withUpdates = $derived(kind === "mod" && !compact);
  const updates = $derived<UpdateItem[] | undefined>(kind === "mod" ? app.updates[profile.id] : undefined);
  const updateOf = $derived(new Map((updates ?? []).map((u) => [u.file, u])));
  const checking = $derived(!!app.updatesChecking[profile.id]);

  // Список перечитывается при смене профиля или типа и когда файлы могли поменяться снаружи.
  $effect(() => {
    const id = profile.id;
    const k = kind;
    void app.contentVersion;
    let alive = true;
    error = null;
    app.loadContent(id, k).catch((e) => alive && (error = errorText(e)));
    return () => {
      alive = false;
    };
  });

  const shown = $derived.by(() => {
    if (!items) return [];
    const q = filter.trim().toLowerCase();
    return q ? items.filter((i) => i.name.toLowerCase().includes(q) || i.fileName.toLowerCase().includes(q)) : items;
  });
  const own = $derived(shown.filter((i) => !i.managed));
  const core = $derived(shown.filter((i) => i.managed));
  const enabledCount = $derived(items?.filter((i) => i.enabled).length ?? 0);

  function search() {
    if (onsearch) onsearch();
    else app.openMods(profile.id, kind, "search");
  }

  async function toggle(item: InstalledItem, enabled: boolean) {
    pending = { ...pending, [item.fileName]: true };
    try {
      app.setContent(profile.id, kind, await api.contentSetEnabled(profile.id, kind, item.fileName, enabled));
    } catch (e) {
      app.fail(e);
    } finally {
      const { [item.fileName]: _, ...rest } = pending;
      pending = rest;
    }
  }

  async function pin(item: InstalledItem) {
    pending = { ...pending, [item.fileName]: true };
    try {
      app.setContent(profile.id, kind, await api.contentSetPinned(profile.id, item.fileName, !item.pinned));
      // Закреплённый мод больше не обновляют, открепленный снова сверяют с Modrinth.
      if (app.updates[profile.id]) await app.checkUpdates(profile.id);
    } catch (e) {
      app.fail(e);
    } finally {
      const { [item.fileName]: _, ...rest } = pending;
      pending = rest;
    }
  }

  async function remove(item: InstalledItem) {
    const ok = await app.confirm({
      title: t("profiles.list.deleteTitle", { name: item.name }),
      body: item.managed ? t("profiles.list.coreDeleteBody") : t("profiles.list.deleteBody"),
    });
    if (!ok) return;
    try {
      app.setContent(profile.id, kind, await api.contentDelete(profile.id, kind, item.fileName));
    } catch (e) {
      app.fail(e);
    }
  }

  async function check() {
    updError = null;
    try {
      await app.checkUpdates(profile.id);
    } catch (e) {
      updError = t("profiles.updates.error", { error: errorText(e) });
    }
  }

  async function updateOne(u: UpdateItem) {
    if (await app.updateMod(profile.id, u)) app.toast("ok", t("profiles.updates.done", { name: u.name, v: u.newVersion }));
  }

  async function updateAll() {
    all = true;
    let n = 0;
    for (const u of [...(updates ?? [])]) if (await app.updateMod(profile.id, u)) n++;
    all = false;
    if (n) app.toast("ok", t("profiles.updates.allDone", { n }));
  }
</script>

{#snippet row(item: InstalledItem)}
  {@const up = item.managed ? undefined : updateOf.get(item.fileName)}
  {@const busy = app.isUpdating(profile.id, item.fileName)}
  <div class="row" class:off={!item.enabled}>
    <span class="ic">
      {#if item.iconUrl}<img src={item.iconUrl} alt="" loading="lazy" />{:else}<Icon size={18} />{/if}
    </span>
    <div class="info">
      <div class="name">
        <span class="truncate-1">{item.name}</span>
        {#if item.version}<span class="ver mono truncate-1">{item.version}</span>{/if}
        {#if item.pinned}<span class="pinned">{t("profiles.list.pinned")}</span>{/if}
      </div>
      <div class="file mono truncate-1">{item.fileName}</div>
    </div>
    {#if up}
      <button class="btn btn-accent btn-sm upd" disabled={busy || all || locked} onclick={() => updateOne(up)} title={t("profiles.list.updateTo", { v: up.newVersion })}>
        {#if busy}
          <RefreshCw size={14} />{t("profiles.updates.updating")}
        {:else}
          <span class="mono newv truncate-1">{up.newVersion}</span><ArrowRight size={13} />{t("profiles.updates.update")}
        {/if}
      </button>
    {/if}
    {#if kind === "mod" && item.projectId && (!compact || item.pinned)}
      {@const hint = item.pinned ? t("profiles.list.unpin") : t("profiles.list.pin")}
      <button class="icon-btn pin" class:on={item.pinned} aria-pressed={item.pinned} disabled={pending[item.fileName] || locked} onclick={() => pin(item)} title={hint} aria-label={hint}>
        {#if item.pinned}<PinOff size={15} />{:else}<Pin size={15} />{/if}
      </button>
    {/if}
    <span class="size caption num">{formatBytes(item.sizeBytes)}</span>
    <Switch
      checked={item.enabled}
      disabled={pending[item.fileName] || locked}
      onchange={(v) => toggle(item, v)}
      label={item.enabled ? t("profiles.list.disable") : t("profiles.list.enable")}
    />
    <button class="icon-btn danger" disabled={locked} onclick={() => remove(item)} aria-label={t("common.delete")} title={t("common.delete")}>
      <Trash2 size={16} />
    </button>
  </div>
{/snippet}

<div class="cl" class:compact>
  <div class="toolbar">
    <div class="field-icon search">
      <Search size={16} />
      <input class="field" placeholder={t("profiles.list.filter")} bind:value={filter} spellcheck="false" />
    </div>
    {#if items}<span class="caption num count-line">{t("profiles.list.enabledOf", { n: enabledCount, total: items.length })}</span>{/if}
    <span class="grow"></span>
    {#if withUpdates && items && items.some((i) => !i.managed)}
      {#if updates && updates.length > 1}
        <button class="btn btn-accent btn-sm" disabled={all || locked} onclick={updateAll}>
          <RefreshCw size={14} />{t("profiles.list.updateAll", { n: updates.length })}
        </button>
      {:else if updates && updates.length === 0}
        <span class="caption fresh">{t("profiles.list.upToDate")}</span>
        <button class="icon-btn sm" onclick={check} disabled={checking} aria-label={t("profiles.updates.recheck")} title={t("profiles.updates.recheck")}>
          <RefreshCw size={14} />
        </button>
      {:else if !updates}
        <button class="btn btn-secondary btn-sm" onclick={check} disabled={checking} title={t("profiles.updates.hint")}>
          <RefreshCw size={14} />{checking ? t("profiles.updates.checking") : t("profiles.list.checkUpdates")}
        </button>
      {/if}
    {/if}
    <button
      class="btn btn-secondary btn-sm"
      onclick={() => api.openFolder(folderTarget, profile.id).catch((e) => app.fail(e))}
      title={t("common.openFolder")}
      aria-label={t("common.openFolder")}
    >
      <FolderOpen size={15} /><span class="bl">{t("common.openFolder")}</span>
    </button>
    {#if compact}
      <button class="btn btn-accent btn-sm" onclick={search} title={t("profiles.list.toModrinth")} aria-label={t("profiles.list.toModrinth")}>
        <Search size={15} />
      </button>
    {/if}
  </div>
  {#if updError}<p class="uerr">{updError}</p>{/if}
  {#if locked}<p class="caption lockline">{t("profiles.updates.locked")}</p>{/if}

  {#if kind === "mod" && !compact && items}<ModGroups {profile} {items} {locked} />{/if}

  <div class="list">
    {#if !items && error}
      <div class="empty">
        <div class="etitle">{error}</div>
        <button class="btn btn-secondary" onclick={() => app.loadContent(profile.id, kind).catch((e) => (error = errorText(e)))}>
          <RefreshCw size={15} />{t("common.retry")}
        </button>
      </div>
    {:else if !items}
      {#each [0, 1, 2, 3, 4] as i (i)}
        <div class="row"><span class="skeleton ic"></span><span class="skeleton line"></span></div>
      {/each}
    {:else if items.length === 0}
      <div class="empty">
        <span class="eicon"><Icon size={22} /></span>
        <div class="etitle">{t(emptyKey)}</div>
        <p class="caption">{t("profiles.list.emptyD")}</p>
        <button class="btn btn-secondary" onclick={search}><Search size={16} />{t("profiles.list.toModrinth")}</button>
      </div>
    {:else if shown.length === 0}
      <div class="empty"><div class="etitle">{t("profiles.list.noMatch")}</div></div>
    {:else}
      {#if kind === "mod" && core.length > 0 && own.length > 0}
        <div class="ghead">{t("profiles.list.yours")}<span class="count">{own.length}</span></div>
      {/if}
      {#each own as item (item.fileName)}
        {@render row(item)}
      {/each}
      {#if kind === "mod" && own.length === 0 && !filter.trim()}
        <div class="nothing">
          <span class="caption">{t("profiles.list.noOwn")}</span>
          <button class="link" onclick={search}>{t("profiles.list.toModrinth")}</button>
        </div>
      {/if}
      {#if core.length > 0}
        <div class="ghead core-head">
          <span>{t("profiles.list.coreGroup")}</span><span class="count">{core.length}</span>
          <span class="gnote truncate-1">{t("profiles.list.coreGroupD")}</span>
        </div>
        {#each core as item (item.fileName)}
          {@render row(item)}
        {/each}
      {/if}
    {/if}
  </div>
</div>

<style>
  .cl {
    display: flex;
    flex-direction: column;
    gap: 12px;
    min-height: 0;
    height: 100%;
  }
  .toolbar {
    display: flex;
    align-items: center;
    gap: 10px;
    min-height: 40px;
  }
  .search {
    width: min(300px, 36%);
  }
  .compact .search {
    flex: 1;
    width: auto;
  }
  .compact .toolbar .grow,
  .compact .bl,
  .compact .size,
  .compact .count-line {
    display: none;
  }
  .compact .toolbar .btn {
    width: 32px;
    padding: 0;
  }
  .compact .row {
    gap: 10px;
    padding: 8px 10px 8px 12px;
  }
  .compact .ver,
  .compact .gnote {
    display: none;
  }
  .grow {
    flex: 1;
  }
  .fresh {
    white-space: nowrap;
  }
  .icon-btn.sm {
    width: 30px;
    height: 30px;
  }
  .uerr {
    margin: -4px 0 0;
    color: var(--danger-text);
    font-size: 12.5px;
  }
  .lockline {
    margin: -4px 0 0;
  }
  .list {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    border: 1px solid var(--line);
    border-radius: var(--r-card);
    background: var(--surface-2);
    box-shadow: var(--rim);
  }
  .ghead {
    position: sticky;
    top: 0;
    z-index: 2;
    display: flex;
    align-items: center;
    gap: 8px;
    min-height: 38px;
    padding: 0 14px;
    border-bottom: 1px solid var(--line);
    background: color-mix(in srgb, var(--surface-2) 92%, var(--night));
    color: var(--dust);
    font-size: 12.5px;
    font-weight: 600;
  }
  .gnote {
    min-width: 0;
    margin-left: 4px;
    color: var(--ash);
    font-weight: 400;
  }
  .core-head {
    border-top: 1px solid var(--line);
  }
  .core-head:first-child {
    border-top: 0;
  }
  .nothing {
    display: flex;
    align-items: center;
    gap: 12px;
    min-height: 58px;
    padding: 8px 16px;
    border-bottom: 1px solid var(--line);
  }
  .link {
    padding: 4px 0;
    border: 0;
    background: none;
    color: var(--acc-text);
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 14px;
    min-height: 58px;
    padding: 8px 14px;
    border-bottom: 1px solid var(--line);
    transition: background-color var(--dur) var(--ease);
  }
  .row:last-child {
    border-bottom: 0;
  }
  .row:hover {
    background: var(--fill-1);
  }
  .row.off .info,
  .row.off .ic {
    opacity: 0.55;
  }
  .ic {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 38px;
    height: 38px;
    overflow: hidden;
    border-radius: var(--r-inner);
    background: var(--fill-2);
    color: var(--dust);
  }
  .ic img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .info {
    flex: 1;
    min-width: 0;
  }
  .name {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
    font-size: 14px;
    font-weight: 600;
  }
  .ver {
    flex-shrink: 1;
    max-width: 180px;
    color: var(--ash);
    font-size: 11.5px;
    font-weight: 400;
  }
  .file {
    margin-top: 2px;
    color: var(--ash);
    font-size: 11.5px;
  }
  .upd {
    max-width: 230px;
    gap: 6px;
  }
  .newv {
    min-width: 0;
    font-size: 12px;
    font-weight: 500;
  }
  .compact .upd {
    max-width: 120px;
  }
  .compact .upd .newv,
  .compact .upd :global(.lucide-arrow-right) {
    display: none;
  }
  .pinned {
    flex-shrink: 0;
    color: var(--acc-text);
    font-size: 11.5px;
    font-weight: 500;
  }
  .pin.on {
    color: var(--acc-text);
  }
  .size {
    flex-shrink: 0;
    width: 64px;
    text-align: right;
  }
  .line {
    flex: 1;
    height: 14px;
  }
  .empty {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    height: 100%;
    min-height: 240px;
    padding: 32px;
    text-align: center;
  }
  .eicon {
    display: grid;
    place-items: center;
    width: 52px;
    height: 52px;
    margin-bottom: 4px;
    border-radius: var(--r-card);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .etitle {
    font-size: 16px;
    font-weight: 600;
  }
  .empty p {
    max-width: 380px;
    margin: 0 0 8px;
  }
</style>
