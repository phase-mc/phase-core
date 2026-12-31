<script lang="ts">
  // Серверы профиля: слева список игры в её порядке, справа карточка выбранного или нового сервера.
  import { ArrowDown, ArrowUp, MonitorDown, Play, Plus, Server, Trash2 } from "@lucide/svelte";
  import { api, toApiError, type Profile, type ServerInfo, type ServerStatus } from "../../lib/api";
  import { t } from "../../lib/i18n/index.svelte";
  import { isTaken, neighbour, serverText, watchServers } from "../../lib/servers";
  import { app, errorText } from "../../lib/stores/app.svelte";
  import { addressError } from "../../lib/validate";
  import WorldsHead from "./WorldsHead.svelte";

  let { profile }: { profile: Profile } = $props();

  let all = $state<ServerInfo[] | null>(null);
  let loadError = $state<string | null>(null);
  /** Место выбранного сервера в файле; `null` — карточка нового. */
  let picked = $state<number | null>(null);
  let name = $state("");
  let address = $state("");
  let error = $state<string | null>(null);
  let busy = $state(false);
  let statuses = $state<Record<string, ServerStatus>>({});
  let nameField = $state<HTMLInputElement | null>(null);
  let addressField = $state<HTMLInputElement | null>(null);

  // Прямое подключение игра держит скрытой записью: у себя она её не показывает, и мы тоже.
  const servers = $derived((all ?? []).filter((s) => !s.hidden));
  const current = $derived(servers.find((s) => s.index === picked) ?? null);
  const playing = $derived(app.game.phase !== "idle" && app.game.profileId === profile.id);
  const locked = $derived(playing || busy);
  const changed = $derived(current ? name.trim() !== current.name || address.trim() !== current.address : !!address.trim());

  function pick(s: ServerInfo | null) {
    picked = s?.index ?? null;
    name = s?.name ?? "";
    address = s?.address ?? "";
    error = null;
  }

  function startNew() {
    pick(null);
    requestAnimationFrame(() => nameField?.focus());
  }

  let shown = "";
  // Список перечитывается и после игры: `contentVersion` растёт на выходе.
  $effect(() => {
    const id = profile.id;
    void app.contentVersion;
    let alive = true;
    loadError = null;
    if (shown !== id) {
      shown = id;
      all = null;
      statuses = {};
      pick(null);
    }
    api
      .profileServers(id)
      .then((list) => alive && show(list))
      .catch((e) => alive && (loadError = errorText(e)));
    return () => {
      alive = false;
    };
  });

  /** Новый список; выбранным остаётся тот же сервер, а если его нет — первый. */
  function show(list: ServerInfo[], keep: string | null = current?.address ?? null) {
    all = list;
    const visible = list.filter((s) => !s.hidden);
    pick(visible.find((s) => s.address === keep) ?? visible[0] ?? null);
  }

  const watched = $derived(servers.map((s) => s.address).join("\n"));
  $effect(() => {
    if (!watched || playing) return;
    return watchServers(profile.id, watched.split("\n"), (a, s) => {
      if (s) statuses[a] = s;
      else delete statuses[a];
    });
  });

  async function run(job: () => Promise<ServerInfo[]>, keep: string | null): Promise<boolean> {
    const pid = profile.id;
    busy = true;
    try {
      const list = await job();
      if (profile.id === pid) show(list, keep);
      void app.loadContinue(true);
      return true;
    } catch (e) {
      // Список успели изменить не здесь: показываем то, что в нём сейчас.
      if (toApiError(e).code === "not_found") {
        app.toast("error", t("profiles.servers.stale"));
        const list = await api.profileServers(pid).catch(() => null);
        if (list && profile.id === pid) show(list);
      } else app.fail(e);
      return false;
    } finally {
      busy = false;
    }
  }

  async function save(e: SubmitEvent) {
    e.preventDefault();
    if (locked || !changed) return;
    const bad = addressError(address);
    error = bad ? t(bad) : isTaken(servers, address, current?.index ?? null) ? t("validate.serverDuplicate") : null;
    if (error) {
      addressField?.focus();
      return;
    }
    const [pid, n, a, was] = [profile.id, name.trim(), address.trim(), current];
    const ok = await run(() => (was ? api.serverUpdate(pid, was.index, was.address, n, a) : api.serverAdd(pid, n, a)), a);
    if (ok) app.toast("ok", t(was ? "profiles.servers.saved" : "profiles.servers.added", { name: n || a }));
  }

  async function shift(s: ServerInfo, step: -1 | 1) {
    const to = neighbour(servers, s.index, step);
    if (to === null) return;
    // Недописанное в карточке порядок не сбрасывает.
    const draft = { fresh: !current, name, address };
    const ok = await run(() => api.serverMove(profile.id, s.index, s.address, to), current?.address ?? null);
    if (!ok) return;
    if (draft.fresh) picked = null;
    ({ name, address } = draft);
  }

  async function remove(s: ServerInfo) {
    const ok = await app.confirm({ title: t("profiles.servers.deleteTitle", { name: s.name }), body: t("profiles.servers.deleteBody"), confirmText: t("profiles.servers.deleteDo") });
    if (ok) await run(() => api.serverRemove(profile.id, s.index, s.address), null);
  }
</script>

<div class="servers">
  <section class="main">
    <WorldsHead lead={t("profiles.servers.lead")}>
      <button class="btn btn-secondary btn-sm" disabled={!all} onclick={startNew}><Plus size={15} />{t("profiles.servers.add")}</button>
    </WorldsHead>

    <div class="list" aria-busy={!all && !loadError}>
      {#if loadError}
        <div class="empty"><div class="etitle">{loadError}</div></div>
      {:else if !all}
        {#each [0, 1, 2] as i (i)}
          <div class="row"><span class="skeleton pic"></span><span class="skeleton line"></span></div>
        {/each}
      {:else if servers.length === 0}
        <div class="empty">
          <span class="eicon"><Server size={22} /></span>
          <div class="etitle">{t("profiles.servers.emptyTitle")}</div>
          <p class="caption">{t("profiles.servers.emptyLead")}</p>
        </div>
      {:else}
        {#each servers as s, i (s.address)}
          {@const status = statuses[s.address]}
          <div class="row" class:on={picked === s.index}>
            <button class="pick" aria-pressed={picked === s.index} onclick={() => pick(s)}>
              <span class="pic">
                {#if s.icon}<img src={s.icon} alt="" draggable="false" />{:else}<Server size={18} />{/if}
              </span>
              <span class="info">
                <span class="name truncate-1">{s.name}</span>
                <span class="caption truncate-1"><span class="mono">{s.address}</span></span>
              </span>
              <span class="caption state">
                {#if status}<span class="dot" class:up={status.online}></span>{serverText(status)}{/if}
              </span>
            </button>
            <button class="icon-btn" disabled={locked || i === 0} onclick={() => shift(s, -1)} title={t("profiles.servers.up")} aria-label={`${t("profiles.servers.up")}: ${s.name}`}><ArrowUp size={15} /></button>
            <button class="icon-btn" disabled={locked || i === servers.length - 1} onclick={() => shift(s, 1)} title={t("profiles.servers.down")} aria-label={`${t("profiles.servers.down")}: ${s.name}`}><ArrowDown size={15} /></button>
          </div>
        {/each}
      {/if}
    </div>
  </section>

  {#if all}
    <aside class="side">
      <form class="card card-pad" onsubmit={save}>
        <h3 class="section-title truncate-1">{current ? current.name : t("profiles.servers.newTitle")}</h3>
        {#if current}
          <div class="acts">
            <button type="button" class="btn btn-accent btn-sm" disabled={app.busy || busy} onclick={() => app.play({ kind: "server", target: current.address }, profile.id)}><Play size={15} />{t("play.joinServer")}</button>
            <button type="button" class="icon-btn" onclick={() => app.createShortcut(profile.id, current.quickPlay ? { kind: "server", target: current.address } : null, current.name)} title={t("shortcut.make")} aria-label={t("shortcut.make")}><MonitorDown size={16} /></button>
            <button type="button" class="icon-btn danger" disabled={locked} onclick={() => remove(current)} title={t("profiles.servers.delete")} aria-label={t("profiles.servers.delete")}><Trash2 size={16} /></button>
          </div>
          {#if !current.quickPlay}<p class="caption note">{t("profiles.servers.noDirect")}</p>{/if}
        {/if}

        <label class="lbl" for="server-name">{t("profiles.servers.name")}</label>
        <input id="server-name" class="field" bind:this={nameField} bind:value={name} maxlength={64} spellcheck="false" placeholder={address.trim() || t("profiles.servers.namePlaceholder")} disabled={locked} />
        <label class="lbl" for="server-address">{t("profiles.servers.address")}</label>
        <input
          id="server-address"
          class="field mono"
          bind:this={addressField}
          bind:value={address}
          maxlength={255}
          spellcheck="false"
          autocomplete="off"
          placeholder="play.example.com"
          aria-invalid={error ? "true" : "false"}
          disabled={locked}
          oninput={() => (error = null)}
        />
        {#if error}<div class="field-error">{error}</div>{/if}
        {#if playing}<p class="caption note">{t("profiles.servers.locked")}</p>{/if}
        <button type="submit" class="btn btn-block {current ? 'btn-secondary' : 'btn-accent'} go" disabled={locked || !changed}>{current ? t("common.save") : t("common.add")}</button>
      </form>
    </aside>
  {/if}
</div>

<style>
  .servers {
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
    gap: 4px;
    min-height: 66px;
    padding-right: 10px;
    border-bottom: 1px solid var(--line);
    transition: background var(--dur) var(--ease);
  }
  .row:last-child {
    border-bottom: 0;
  }
  .row:has(> .skeleton) {
    gap: 14px;
    padding: 10px 14px;
  }
  .row:has(> .pick:hover) {
    background: var(--fill-1);
  }
  .row.on {
    background: var(--fill-2);
    box-shadow: inset 2px 0 0 var(--acc);
  }
  .pick {
    display: flex;
    flex: 1;
    align-items: center;
    gap: 14px;
    min-width: 0;
    min-height: 66px;
    padding: 10px 8px 10px 14px;
    border: 0;
    background: none;
    color: inherit;
    font: inherit;
    text-align: left;
    cursor: pointer;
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
  .state {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 7px;
  }
  .dot {
    width: 7px;
    height: 7px;
    border-radius: 50%;
    background: var(--ash);
  }
  .dot.up {
    background: var(--ok);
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
    min-width: 0;
    min-height: 0;
    overflow-y: auto;
  }
  .acts {
    display: flex;
    align-items: center;
    gap: 6px;
    margin-top: 12px;
  }
  .acts .btn {
    flex: 1;
  }
  .lbl {
    display: block;
    margin: 14px 0 6px;
    color: var(--dust);
    font-size: 13px;
    font-weight: 500;
  }
  .note {
    margin: 10px 0 0;
  }
  .go {
    margin-top: 16px;
  }
  @media (max-width: 1080px) {
    .servers {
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
