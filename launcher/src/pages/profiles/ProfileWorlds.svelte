<script lang="ts">
  // Вкладка «Миры»: копии миров профиля. Слева миры, справа копии выбранного: сделать, вернуть, удалить.
  import { FolderInput, Globe, History, RotateCcw, Save, ShieldCheck, Trash2 } from "@lucide/svelte";
  import Switch from "../../components/ui/Switch.svelte";
  import { api, type Profile, type WorldBackup, type WorldInfo } from "../../lib/api";
  import { groupBackups } from "../../lib/backups";
  import { formatAgo, formatBytes, formatDateTime } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";

  let { profile }: { profile: Profile } = $props();

  let worlds = $state<WorldInfo[] | null>(null);
  let backups = $state<WorldBackup[]>([]);
  let loadError = $state<string | null>(null);
  let picked = $state<string | null>(null);
  let busy = $state<{ world: string; id: string | null } | null>(null);

  const rows = $derived(groupBackups(worlds ?? [], backups));
  const current = $derived(rows.find((r) => r.folder === picked) ?? rows[0] ?? null);
  const playing = $derived(app.game.phase !== "idle" && app.game.profileId === profile.id);
  const locked = $derived(playing || !!busy);
  const percent = $derived(
    app.backupProgress && app.backupProgress.profileId === profile.id && app.backupProgress.total > 0
      ? Math.floor((app.backupProgress.current / app.backupProgress.total) * 100)
      : null,
  );

  let shown = "";
  // Список перечитывается и после игры: `contentVersion` растёт на выходе.
  $effect(() => {
    const id = profile.id;
    void app.contentVersion;
    let alive = true;
    loadError = null;
    if (shown !== id) {
      shown = id;
      worlds = null;
      backups = [];
      picked = null;
    }
    Promise.all([api.profileWorlds(id), api.worldBackups(id)])
      .then(([w, b]) => {
        if (!alive) return;
        worlds = w;
        backups = b;
      })
      .catch((e) => alive && (loadError = errorText(e)));
    return () => {
      alive = false;
    };
  });

  async function run(world: string, id: string | null, job: () => Promise<WorldBackup[]>): Promise<boolean> {
    const pid = profile.id;
    busy = { world, id };
    try {
      const list = await job();
      if (profile.id === pid) backups = list;
      return true;
    } catch (e) {
      app.fail(e);
      return false;
    } finally {
      busy = null;
      app.backupProgress = null;
    }
  }

  async function make(folder: string, name: string) {
    if (await run(folder, null, () => api.worldBackupCreate(profile.id, folder))) app.toast("ok", t("profiles.worlds.made", { name }));
  }

  async function restore(b: WorldBackup, name: string, exists: boolean) {
    const ok = await app.confirm({
      title: t("profiles.worlds.restoreTitle", { name }),
      body: exists ? t("profiles.worlds.restoreBody", { time: formatDateTime(b.createdAt) }) : t("profiles.worlds.restoreGone"),
      confirmText: t("profiles.worlds.restore"),
      danger: false,
    });
    if (!ok) return;
    const pid = profile.id;
    if (!(await run(b.world, b.id, () => api.worldBackupRestore(pid, b.world, b.id)))) return;
    app.toast("ok", t("profiles.worlds.restored", { name }));
    const list = await api.profileWorlds(pid).catch(() => null);
    if (list && profile.id === pid) worlds = list;
    void app.loadContinue(true);
  }

  async function remove(b: WorldBackup) {
    const ok = await app.confirm({ title: t("profiles.worlds.deleteTitle"), body: t("profiles.worlds.deleteBody", { time: formatDateTime(b.createdAt) }) });
    if (ok) await run(b.world, b.id, () => api.worldBackupDelete(profile.id, b.world, b.id));
  }

  function meta(w: WorldInfo): string {
    const parts = [tk(`play.modes.${w.gameMode}`)];
    if (w.hardcore) parts.push(t("play.hardcore"));
    parts.push(t("play.day", { n: w.day }), formatAgo(w.lastPlayed));
    return parts.join(" · ");
  }
</script>

<div class="worlds">
  <section class="main">
    <header>
      <div>
        <h2 class="section-title">{t("profiles.worlds.title")}</h2>
        <p class="caption">{t("profiles.worlds.lead")}</p>
      </div>
      <button class="btn btn-secondary btn-sm" disabled={locked} onclick={() => (app.bringProfile = profile.id)}><FolderInput size={15} />{t("profiles.bring.open")}</button>
    </header>

    <div class="list" aria-busy={!worlds && !loadError}>
      {#if loadError}
        <div class="empty"><div class="etitle">{loadError}</div></div>
      {:else if !worlds}
        {#each [0, 1, 2] as i (i)}
          <div class="row"><span class="skeleton pic"></span><span class="skeleton line"></span></div>
        {/each}
      {:else if rows.length === 0}
        <div class="empty">
          <span class="eicon"><Globe size={22} /></span>
          <div class="etitle">{t("profiles.worlds.emptyTitle")}</div>
          <p class="caption">{t("profiles.worlds.emptyLead")}</p>
        </div>
      {:else}
        {#each rows as r (r.folder)}
          <button class="row pick" class:on={current?.folder === r.folder} aria-pressed={current?.folder === r.folder} onclick={() => (picked = r.folder)}>
            <span class="pic">
              {#if r.world?.icon}<img src={r.world.icon} alt="" draggable="false" />{:else}<Globe size={18} />{/if}
            </span>
            <span class="info">
              <span class="name truncate-1">{r.name}</span>
              <span class="caption truncate-1">{r.world ? meta(r.world) : t("profiles.worlds.gone")}</span>
            </span>
            <span class="last caption">
              {r.backups.length ? t("profiles.worlds.last", { time: formatAgo(r.backups[0].createdAt) }) : t("profiles.worlds.never")}
            </span>
          </button>
        {/each}
      {/if}
    </div>
  </section>

  <aside class="side">
    {#if current}
      <div class="card card-pad copies">
        <h3 class="section-title truncate-1">{current.name}</h3>
        {#if current.world}
          <button class="btn btn-accent btn-block go" disabled={locked} onclick={() => make(current.folder, current.name)}>
            {#if busy && busy.world === current.folder && !busy.id}
              {percent === null ? t("profiles.worlds.making") : t("profiles.worlds.makingP", { n: percent })}
            {:else}
              <Save size={16} />{t("profiles.worlds.make")}
            {/if}
          </button>
        {/if}
        {#if playing}<p class="caption lock">{t("profiles.worlds.locked")}</p>{/if}

        {#if current.backups.length === 0}
          <p class="caption none">{t("profiles.worlds.noCopies")}</p>
        {:else}
          <ul>
            {#each current.backups as b (b.id)}
              <li>
                <span class="kind" title={tk(`profiles.worlds.kinds.${b.kind}`)}>
                  {#if b.kind === "manual"}<Save size={15} />{:else if b.kind === "auto"}<ShieldCheck size={15} />{:else}<History size={15} />{/if}
                </span>
                <span class="info">
                  <span class="when truncate-1">{formatDateTime(b.createdAt)}</span>
                  <span class="caption truncate-1">{tk(`profiles.worlds.kinds.${b.kind}`)} · {formatBytes(b.sizeBytes)}</span>
                </span>
                <button class="btn btn-secondary btn-sm" disabled={locked} onclick={() => restore(b, current.name, !!current.world)}>
                  {#if busy?.id === b.id}{percent === null ? "…" : `${percent}%`}{:else}<RotateCcw size={14} />{t("profiles.worlds.restore")}{/if}
                </button>
                <button class="icon-btn danger" disabled={locked} onclick={() => remove(b)} title={t("profiles.worlds.delete")} aria-label={t("profiles.worlds.delete")}>
                  <Trash2 size={15} />
                </button>
              </li>
            {/each}
          </ul>
        {/if}
      </div>
    {/if}

    <div class="card card-pad auto">
      <div class="aline">
        <h3 class="section-title">{t("profiles.worlds.autoTitle")}</h3>
        <Switch checked={app.settings.backupWorlds} label={t("profiles.worlds.autoTitle")} onchange={(v) => app.updateSettings({ backupWorlds: v })} />
      </div>
      <p class="caption">{t("profiles.worlds.autoLead")}</p>
    </div>
  </aside>
</div>

<style>
  .worlds {
    display: grid;
    grid-template-columns: minmax(0, 1fr) clamp(340px, 36%, 460px);
    gap: 16px;
    height: 100%;
    min-height: 0;
  }
  .main {
    display: flex;
    flex-direction: column;
    gap: 12px;
    min-width: 0;
    min-height: 0;
  }
  .main header {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 16px;
  }
  .main header .btn {
    flex-shrink: 0;
  }
  .main header .caption {
    margin: 2px 0 0;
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
  .row {
    display: flex;
    align-items: center;
    gap: 14px;
    width: 100%;
    min-height: 66px;
    padding: 10px 14px;
    border: 0;
    border-bottom: 1px solid var(--line);
    background: none;
    color: inherit;
    font: inherit;
    text-align: left;
  }
  .row:last-child {
    border-bottom: 0;
  }
  .pick {
    cursor: pointer;
    transition: background var(--dur) var(--ease);
  }
  .pick:hover {
    background: var(--fill-1);
  }
  .pick.on {
    background: var(--fill-2);
    box-shadow: inset 2px 0 0 var(--acc);
  }
  .pick:focus-visible {
    outline-offset: -3px;
  }
  .pic {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 44px;
    height: 44px;
    overflow: hidden;
    border-radius: var(--r-inner);
    background: var(--fill-2);
    color: var(--ash);
  }
  .pic img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    image-rendering: pixelated;
  }
  .info {
    display: flex;
    flex: 1;
    flex-direction: column;
    gap: 2px;
    min-width: 0;
  }
  .name {
    font-size: 14.5px;
    font-weight: 600;
  }
  .last {
    flex-shrink: 0;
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
    min-height: 220px;
    padding: 32px;
    text-align: center;
  }
  .empty .caption {
    max-width: 360px;
    margin: 0;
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
  .side {
    display: flex;
    flex-direction: column;
    gap: 14px;
    min-width: 0;
    min-height: 0;
    overflow-y: auto;
  }
  .go {
    margin-top: 12px;
  }
  .lock,
  .none {
    margin: 12px 0 0;
  }
  ul {
    margin: 12px 0 0;
    padding: 0;
    list-style: none;
  }
  li {
    display: flex;
    align-items: center;
    gap: 10px;
    min-height: 54px;
    border-top: 1px solid var(--line);
  }
  .kind {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 28px;
    height: 28px;
    border-radius: var(--r-inner);
    background: var(--fill-2);
    color: var(--dust);
  }
  .when {
    font-size: 13.5px;
    font-weight: 500;
  }
  .aline {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }
  .auto .caption {
    margin: 6px 0 0;
  }
  @media (max-width: 1080px) {
    .worlds {
      grid-template-columns: minmax(0, 1fr);
      align-content: start;
      overflow-y: auto;
    }
    .main {
      min-height: auto;
    }
    .list {
      flex: none;
      overflow: visible;
    }
    .side {
      overflow: visible;
    }
  }
</style>
