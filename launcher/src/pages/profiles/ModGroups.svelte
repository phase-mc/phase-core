<script lang="ts">
  // Наборы модов: несколько модов игрока под одним переключателем. Набор хранится в профиле, моды ядра в него не входят.
  import { Check, Package, Pencil, Plus, Search, Trash2 } from "@lucide/svelte";
  import Switch from "../../components/ui/Switch.svelte";
  import { api, type InstalledItem, type ModGroup, type Profile } from "../../lib/api";
  import { t } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";

  let { profile, items, locked }: { profile: Profile; items: InstalledItem[]; locked: boolean } = $props();

  // Наборы помнят, чьи они: после смены профиля чужие не показываем и не трогаем.
  let loaded = $state<{ id: string; list: ModGroup[] } | null>(null);
  let failed = $state<string | null>(null);
  let retry = $state(0);
  const ready = $derived(loaded?.id === profile.id);
  const groups = $derived(loaded && loaded.id === profile.id ? loaded.list : []);
  let busy = $state<string | null>(null);

  // Диалог: id === null — новый набор.
  let el: HTMLDialogElement;
  let input = $state<HTMLInputElement | null>(null);
  let editing = $state<{ profile: string; id: string | null; missing: number } | null>(null);
  let name = $state("");
  let filter = $state("");
  let picked = $state<Set<string>>(new Set());
  let error = $state<string | null>(null);
  let saving = $state(false);

  const base = (file: string) => file.replace(/\.disabled$/, "");
  const own = $derived(items.filter((i) => !i.managed));
  const shown = $derived.by(() => {
    const q = filter.trim().toLowerCase();
    return q ? own.filter((i) => i.name.toLowerCase().includes(q) || i.fileName.toLowerCase().includes(q)) : own;
  });

  // Счёт «сколько включено» меняется вместе со списком модов.
  $effect(() => {
    const id = profile.id;
    void items;
    void retry;
    let alive = true;
    failed = null;
    api.modGroups(id).then(
      (list) => alive && (loaded = { id, list }),
      (e) => alive && (failed = errorText(e)),
    );
    return () => {
      alive = false;
    };
  });

  async function toggle(g: ModGroup, enabled: boolean) {
    busy = g.id;
    const id = profile.id;
    try {
      const r = await api.modGroupSetEnabled(id, g.id, enabled);
      app.setContent(id, "mod", r.items);
      if (id === profile.id) loaded = { id, list: r.groups };
    } catch (e) {
      app.fail(e);
      app.loadContent(id, "mod").catch(() => {});
    } finally {
      busy = null;
    }
  }

  function open(g: ModGroup | null) {
    editing = { profile: profile.id, id: g?.id ?? null, missing: g?.missing ?? 0 };
    name = g?.name ?? "";
    picked = new Set(g?.files.map(base) ?? []);
    filter = "";
    error = null;
    el.showModal();
    requestAnimationFrame(() => input?.focus());
  }

  function close() {
    if (saving) return;
    editing = null;
    el.close();
  }

  function pick(item: InstalledItem) {
    const next = new Set(picked);
    const key = base(item.fileName);
    if (!next.delete(key)) next.add(key);
    picked = next;
    error = null;
  }

  async function submit(e: SubmitEvent) {
    e.preventDefault();
    if (!editing || saving) return;
    error = null;
    const clean = name.trim();
    const files = own.filter((i) => picked.has(base(i.fileName))).map((i) => i.fileName);
    if (!clean) error = t("groups.needName");
    else if (groups.some((g) => g.id !== editing?.id && g.name.toLowerCase() === clean.toLowerCase())) error = t("groups.taken");
    else if (!files.length) error = t("groups.needMods");
    if (error) return;
    saving = true;
    try {
      const id = editing.profile;
      loaded = { id, list: await api.modGroupSave(id, editing.id, clean, files) };
      saving = false;
      close();
    } catch (er) {
      error = errorText(er);
    } finally {
      saving = false;
    }
  }

  async function remove() {
    if (!editing?.id || saving) return;
    saving = true;
    try {
      const id = editing.profile;
      loaded = { id, list: await api.modGroupDelete(id, editing.id) };
      saving = false;
      close();
    } catch (er) {
      error = errorText(er);
    } finally {
      saving = false;
    }
  }
</script>

{#if failed && !ready}
  <div class="bad">
    <span>{t("groups.failed", { error: failed })}</span>
    <button class="btn btn-secondary btn-sm" onclick={() => retry++}>{t("common.retry")}</button>
  </div>
{:else if ready && (own.length > 1 || groups.length)}
  <div class="groups" role="group" aria-label={t("groups.title")}>
    {#each groups as g (g.id)}
      {@const total = g.files.length}
      {@const on = total > 0 && g.enabled === total}
      <div class="g" class:on class:part={g.enabled > 0 && !on}>
        <button class="gopen" onclick={() => open(g)} title={t("groups.edit")}>
          <span class="gname truncate-1">{g.name}</span>
          <span class="gcount num">{total ? t("groups.count", { n: g.enabled, total }) : t("groups.gone")}</span>
          <span class="gpen"><Pencil size={13} /></span>
        </button>
        <Switch
          checked={on}
          disabled={locked || busy !== null || total === 0}
          onchange={(v) => toggle(g, v)}
          label={on ? t("groups.off", { name: g.name }) : t("groups.on", { name: g.name })}
        />
      </div>
    {/each}
    <button class="new" onclick={() => open(null)}>
      <Plus size={15} />{t("groups.create")}
      {#if groups.length === 0}<span class="hint">{t("groups.hint")}</span>{/if}
    </button>
  </div>
{/if}

<dialog
  bind:this={el}
  class="modal gd"
  aria-labelledby="gd-title"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el) close();
  }}
>
  {#if editing}
    <form class="body" onsubmit={submit}>
      <h2 class="title" id="gd-title">{editing.id ? t("groups.edit") : t("groups.create")}</h2>
      <p class="text">{t("groups.lead")}</p>
      <label class="lbl" for="gd-name">{t("groups.name")}</label>
      <input id="gd-name" class="field" bind:this={input} bind:value={name} maxlength={32} spellcheck="false" placeholder={t("groups.placeholder")} disabled={saving} oninput={() => (error = null)} />
      <div class="mhead">
        <span class="lbl">{t("groups.mods")}<span class="num sel">{picked.size}</span></span>
        {#if own.length > 7}
          <div class="field-icon find">
            <Search size={15} />
            <input class="field" bind:value={filter} placeholder={t("profiles.list.filter")} aria-label={t("profiles.list.filter")} spellcheck="false" />
          </div>
        {/if}
      </div>
      <div class="picks">
        {#each shown as item (item.fileName)}
          {@const sel = picked.has(base(item.fileName))}
          <button type="button" class="pick" class:sel role="checkbox" aria-checked={sel} disabled={saving} onclick={() => pick(item)}>
            <span class="ic">{#if item.iconUrl}<img src={item.iconUrl} alt="" loading="lazy" />{:else}<Package size={16} />{/if}</span>
            <span class="pname truncate-1">{item.name}</span>
            {#if !item.enabled}<span class="caption">{t("groups.isOff")}</span>{/if}
            <span class="box">{#if sel}<Check size={13} strokeWidth={3} />{/if}</span>
          </button>
        {:else}
          <p class="caption none">{t("profiles.list.noMatch")}</p>
        {/each}
      </div>
      {#if editing.missing}<p class="caption lost">{t("groups.missing", { n: editing.missing })}</p>{/if}
      {#if error}<div class="field-error">{error}</div>{/if}
      <div class="actions">
        {#if editing.id}
          <button type="button" class="btn btn-ghost del" disabled={saving} onclick={remove} title={t("groups.deleteD")}><Trash2 size={15} />{t("groups.delete")}</button>
          <span class="grow"></span>
        {/if}
        <button type="button" class="btn btn-ghost" disabled={saving} onclick={close}>{t("common.cancel")}</button>
        <button type="submit" class="btn btn-primary" disabled={saving}>{t("common.save")}</button>
      </div>
    </form>
  {/if}
</dialog>

<style>
  .groups {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }
  .g {
    display: flex;
    align-items: center;
    gap: 12px;
    height: 48px;
    padding-right: 12px;
    border-radius: var(--r-control);
    background: var(--surface-2);
    box-shadow: var(--rim);
    transition: background-color var(--dur) var(--ease);
  }
  .g:hover {
    background: var(--surface-3);
  }
  .gopen {
    display: grid;
    grid-template-columns: minmax(0, auto) 13px;
    column-gap: 8px;
    align-content: center;
    height: 100%;
    max-width: 210px;
    padding: 0 0 0 14px;
    border: 0;
    border-radius: var(--r-control);
    background: none;
    color: var(--bone);
    text-align: left;
    cursor: pointer;
  }
  .gname {
    font-size: 13.5px;
    font-weight: 600;
    line-height: 1.3;
  }
  .gcount {
    grid-row: 2;
    color: var(--ash);
    font-size: 11.5px;
    line-height: 1.3;
  }
  .on .gcount,
  .part .gcount {
    color: var(--acc-text);
  }
  .gpen {
    display: grid;
    grid-row: 1 / 3;
    grid-column: 2;
    align-self: center;
    color: var(--ash);
    opacity: 0;
    transition: opacity var(--dur) var(--ease);
  }
  .g:hover .gpen,
  .gopen:focus-visible .gpen {
    opacity: 1;
  }
  .bad {
    display: flex;
    align-items: center;
    gap: 12px;
    color: var(--danger-text);
    font-size: 12.5px;
  }
  .lost {
    margin: 10px 0 0;
  }
  .new {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    height: 48px;
    padding: 0 16px 0 14px;
    border: 1px dashed var(--line-strong);
    border-radius: var(--r-control);
    background: none;
    color: var(--dust);
    font-size: 13.5px;
    font-weight: 600;
    cursor: pointer;
    transition:
      color var(--dur) var(--ease),
      background-color var(--dur) var(--ease);
  }
  .new:hover {
    background: var(--fill-1);
    color: var(--bone);
  }
  .hint {
    margin-left: 4px;
    color: var(--ash);
    font-weight: 400;
  }
  .gd {
    width: min(520px, calc(100vw - 48px));
  }
  .body {
    display: flex;
    flex-direction: column;
    max-height: calc(100vh - 80px);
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
  .mhead {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    min-height: 40px;
    margin-top: 16px;
  }
  .mhead .lbl {
    margin: 0;
  }
  .sel.num {
    margin-left: 8px;
    color: var(--acc-text);
  }
  .find {
    width: 210px;
  }
  .picks {
    min-height: 120px;
    max-height: 300px;
    margin-top: 8px;
    padding: 4px;
    overflow-y: auto;
    border-radius: var(--r-control);
    background: var(--fill-1);
  }
  .pick {
    display: flex;
    align-items: center;
    gap: 10px;
    width: 100%;
    height: 42px;
    padding: 0 10px 0 6px;
    border: 0;
    border-radius: var(--r-inner);
    background: none;
    color: var(--bone);
    text-align: left;
    cursor: pointer;
  }
  .pick:hover {
    background: var(--fill-2);
  }
  .ic {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 30px;
    height: 30px;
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
  .pname {
    flex: 1;
    min-width: 0;
    font-size: 13.5px;
    font-weight: 500;
  }
  .box {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 20px;
    height: 20px;
    border: 1.5px solid var(--line-strong);
    border-radius: 6px;
    color: var(--on-acc, var(--night));
  }
  .pick.sel .box {
    border-color: var(--acc);
    background: var(--acc);
  }
  .none {
    margin: 0;
    padding: 20px;
    text-align: center;
  }
  .field-error {
    margin-top: 10px;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 20px;
  }
  .grow {
    flex: 1;
  }
</style>
