<script lang="ts">
  // Миры и серверы из другой установки Minecraft: выбрать источник, отметить миры, скопировать. Исходная папка не меняется.
  import { Check, FolderOpen, Globe, TriangleAlert } from "@lucide/svelte";
  import { api, pickFolder, type BringResult, type BringSource } from "../lib/api";
  import { formatAgo, formatBytes } from "../lib/format";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";

  let el: HTMLDialogElement;
  let sources = $state<BringSource[] | null>(null);
  let sourceId = $state("");
  let picked = $state<string[]>([]);
  let servers = $state(false);
  let error = $state<string | null>(null);
  let working = $state(false);
  let result = $state<BringResult | null>(null);
  let asked = 0;

  const id = $derived(app.bringProfile);
  const profile = $derived(id ? app.profileById(id) : undefined);
  const source = $derived(sources?.find((s) => s.id === sourceId) ?? null);
  const newer = $derived(source?.worlds.some((w) => w.newer && picked.includes(w.folder)) ?? false);
  const failed = $derived(result?.worlds.filter((w) => w.error) ?? []);
  const copied = $derived(result ? result.worlds.length - failed.length : 0);
  const pct = $derived(app.bringProgress && app.bringProgress.total > 0 ? app.bringProgress.current / app.bringProgress.total : 0);
  const nothing = $derived(picked.length === 0 && !servers);

  $effect(() => {
    if (id && !el.open) {
      sources = null;
      result = null;
      el.showModal();
      void load(id, null);
    } else if (!id && el?.open) {
      asked++;
      el.close();
    }
  });

  async function load(pid: string, folder: string | null) {
    const n = ++asked;
    error = null;
    if (!folder) sources = null;
    try {
      const list = await api.bringSources(pid, folder);
      if (n !== asked) return;
      sources = list;
      choose(list[0] ?? null);
    } catch (e) {
      if (n !== asked) return;
      sources ??= [];
      error = folder ? t("profiles.bring.badFolder") : errorText(e);
    }
  }

  function choose(s: BringSource | null) {
    sourceId = s?.id ?? "";
    picked = [];
    servers = false;
    error = null;
  }

  function toggle(folder: string, on: boolean) {
    picked = on ? [...picked, folder] : picked.filter((f) => f !== folder);
  }

  async function browse() {
    const pid = id;
    const folder = await pickFolder(t("profiles.bring.pickTitle")).catch(() => null);
    if (folder && pid && pid === app.bringProfile) void load(pid, folder);
  }

  function close() {
    if (!working) app.bringProfile = null;
  }

  function sourceName(s: BringSource): string {
    const kind = s.origin ?? tk(`profiles.bring.kinds.${s.kind}`);
    return s.kind === "official" || !s.name ? kind : `${kind} · ${s.name}`;
  }

  async function submit(e: SubmitEvent) {
    e.preventDefault();
    if (result) return close();
    if (!id || !source || nothing || working) return;
    working = true;
    error = null;
    app.bringProgress = null;
    try {
      result = await api.bringCopy(id, source.id, picked, servers);
      app.contentVersion++;
      app.overviewVersion++;
      void app.loadContinue(true);
    } catch (er) {
      error = errorText(er);
    } finally {
      working = false;
      app.bringProgress = null;
    }
  }
</script>

<dialog
  bind:this={el}
  class="modal br"
  aria-labelledby="br-title"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el) close();
  }}
>
  {#if profile}
    <form class="body" onsubmit={submit}>
      {#if result}
        <h2 class="title" id="br-title">{copied || result.serversAdded || !failed.length ? t("profiles.bring.done") : t("profiles.bring.none")}</h2>
        <p class="text">{t("profiles.bring.doneD", { worlds: copied, servers: result.serversAdded })}</p>
        {#if failed.length}
          <div class="lbl">{t("profiles.bring.failed")}</div>
          <ul class="files">
            {#each failed as f (f.folder)}<li class="truncate-1">{source?.worlds.find((w) => w.folder === f.folder)?.name ?? f.folder}</li>{/each}
          </ul>
          <p class="caption">{t("profiles.bring.failedD")}</p>
        {/if}
        <div class="actions">
          <button type="submit" class="btn btn-primary"><Check size={16} />{t("common.close")}</button>
        </div>
      {:else}
        <h2 class="title" id="br-title">{t("profiles.bring.title")}</h2>
        <p class="text">{t("profiles.bring.lead", { name: profile.name })}</p>

        <div class="from">
          <select
            class="field"
            aria-label={t("profiles.bring.from")}
            value={sourceId}
            disabled={working || !sources?.length}
            onchange={(e) => choose(sources?.find((s) => s.id === e.currentTarget.value) ?? null)}
          >
            {#each sources ?? [] as s (s.id)}<option value={s.id}>{sourceName(s)}</option>{/each}
            {#if sources && !sources.length}<option value="">{t("profiles.bring.noSources")}</option>{/if}
            {#if !sources}<option value="">{t("profiles.bring.looking")}</option>{/if}
          </select>
          <button type="button" class="btn btn-secondary" disabled={working} onclick={browse}><FolderOpen size={16} />{t("profiles.bring.folder")}</button>
        </div>

        <div class="worlds" aria-busy={!sources}>
          {#if !sources}
            {#each [0, 1, 2] as i (i)}<div class="row"><span class="skeleton pic"></span><span class="skeleton line"></span></div>{/each}
          {:else if !source}
            <p class="caption none">{t("profiles.bring.noSourcesD")}</p>
          {:else if !source.worlds.length}
            <p class="caption none">{t(source.servers ? "profiles.bring.noWorlds" : "profiles.bring.badFolder")}</p>
          {:else}
            {#each source.worlds as w (w.folder)}
              <label class="row">
                <input type="checkbox" checked={picked.includes(w.folder)} disabled={working} onchange={(e) => toggle(w.folder, e.currentTarget.checked)} />
                <span class="pic">{#if w.icon}<img src={w.icon} alt="" draggable="false" />{:else}<Globe size={16} />{/if}</span>
                <span class="info">
                  <span class="name truncate-1">{w.name}</span>
                  <span class="caption truncate-1">
                    {[w.version, w.lastPlayed ? formatAgo(w.lastPlayed) : null, w.sizeBytes === null ? null : formatBytes(w.sizeBytes)].filter(Boolean).join(" · ")}
                  </span>
                </span>
                {#if w.newer}<span class="new" role="img" aria-label={t("profiles.bring.newer", { v: profile.mcVersion })} title={t("profiles.bring.newer", { v: profile.mcVersion })}><TriangleAlert size={15} /></span>{/if}
              </label>
            {/each}
          {/if}
        </div>

        {#if source?.servers}
          <label class="srv">
            <input type="checkbox" bind:checked={servers} disabled={working} />
            <span>{t("profiles.bring.servers", { n: source.servers })}</span>
          </label>
        {/if}
        {#if newer}<p class="warn"><TriangleAlert size={16} />{t("profiles.bring.newer", { v: profile.mcVersion })}</p>{/if}
        {#if error}<div class="field-error" role="alert">{error}</div>{/if}
        {#if working}
          <div class="progress bar" role="progressbar" aria-label={t("profiles.bring.working")} aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(pct * 100)}>
            <span style:transform="scaleX({Math.max(0.03, pct)})"></span>
          </div>
          <p class="caption stay">{t("profiles.bring.stay")}</p>
        {/if}

        {#if app.busy && !working}<p class="caption stay">{t("errors.game_running")}</p>{/if}

        <div class="actions">
          <button type="button" class="btn btn-ghost" disabled={working} onclick={close}>{t("common.cancel")}</button>
          <button type="submit" class="btn btn-primary" disabled={working || nothing || app.busy}>
            {working ? t("profiles.bring.working") : t("profiles.bring.go")}
          </button>
        </div>
      {/if}
    </form>
  {/if}
</dialog>

<style>
  .br {
    width: min(560px, calc(100vw - 48px));
  }
  .body {
    display: flex;
    flex-direction: column;
    padding: 24px 24px 20px;
  }
  .title {
    margin: 0 0 6px;
    font-family: var(--font-display);
    font-size: 20px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
  .text {
    margin: 0 0 16px;
    color: var(--dust);
    font-size: 14px;
    line-height: 1.55;
  }
  .lbl {
    margin: 0 0 8px;
    color: var(--dust);
    font-size: 13px;
    font-weight: 500;
  }
  .from {
    display: flex;
    gap: 8px;
  }
  .from select {
    flex: 1;
    min-width: 0;
  }
  .worlds {
    height: 264px;
    margin-top: 12px;
    overflow-y: auto;
    border-radius: var(--r-control);
    background: var(--fill-1);
  }
  .row {
    display: flex;
    align-items: center;
    gap: 12px;
    min-height: 58px;
    padding: 8px 14px;
    border-bottom: 1px solid var(--line);
    transition: background-color var(--dur) var(--ease);
  }
  .row:last-child {
    border-bottom: 0;
  }
  label.row,
  .srv {
    cursor: pointer;
  }
  label.row:hover {
    background: var(--fill-1);
  }
  input[type="checkbox"] {
    flex-shrink: 0;
    width: 17px;
    height: 17px;
    margin: 0;
    accent-color: var(--acc);
    cursor: inherit;
  }
  .pic {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 38px;
    height: 38px;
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
    font-size: 14px;
    font-weight: 600;
  }
  .new {
    display: grid;
    flex-shrink: 0;
    color: var(--acc-text);
  }
  .line {
    flex: 1;
    height: 14px;
  }
  .none {
    margin: 0;
    padding: 20px 16px;
    line-height: 1.5;
  }
  .srv {
    display: flex;
    align-items: center;
    gap: 12px;
    margin-top: 14px;
    padding: 0 14px;
    font-size: 14px;
  }
  .warn {
    display: flex;
    gap: 10px;
    margin: 14px 0 0;
    color: var(--acc-text);
    font-size: 13.5px;
    line-height: 1.5;
  }
  .warn :global(svg) {
    flex-shrink: 0;
    margin-top: 2px;
  }
  .files {
    max-height: 168px;
    margin: 0 0 10px;
    padding: 6px 14px;
    overflow-y: auto;
    border-radius: var(--r-control);
    background: var(--fill-1);
    font-size: 13.5px;
    line-height: 1.9;
    list-style: none;
  }
  .caption {
    margin: 0;
  }
  .field-error {
    margin-top: 12px;
  }
  .stay {
    margin-top: 10px;
  }
  .bar {
    margin-top: 16px;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 20px;
  }
</style>
