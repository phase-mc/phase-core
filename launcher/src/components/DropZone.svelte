<script lang="ts">
  // Файлы, брошенные на окно: моды, ресурспаки, шейдеры, миры — в профиль, модпак — новым профилем, скин — в Гардероб.
  // Сначала показываем, что это и куда встанет, потом ставим. Исходные файлы остаются на месте.
  import { Check, CircleAlert, FileQuestion, Globe, Image, Layers, Package, Shirt, Sparkles, TriangleAlert, Upload } from "@lucide/svelte";
  import { onMount } from "svelte";
  import { api, onFileDrop, type DropItem } from "../lib/api";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";
  import { importMrpack } from "../pages/profiles/actions";

  type Line = { path: string; name: string; error: string | null };

  const ICONS = { mod: Package, resourcepack: Image, shader: Sparkles, world: Globe, modpack: Layers, skin: Shirt, unknown: FileQuestion };

  let el: HTMLDialogElement;
  let over = $state(false);
  let paths = $state<string[]>([]);
  let items = $state<DropItem[] | null>(null);
  let profileId = $state("");
  let error = $state<string | null>(null);
  let working = $state(false);
  let failed = $state<Line[] | null>(null);
  let asked = 0;

  const open = $derived(paths.length > 0);
  const usable = $derived(items?.filter((i) => i.kind !== "unknown") ?? []);
  const intoProfile = $derived(usable.filter((i) => i.kind !== "modpack" && i.kind !== "skin"));
  const locked = $derived(app.busy && app.game.profileId === profileId);

  onMount(() => {
    let off: (() => void) | undefined;
    let alive = true;
    void onFileDrop((e) => {
      // Открытое окно важнее: пока игрок отвечает на вопрос, новые файлы не принимаем.
      const free = app.ready && !document.querySelector("dialog[open]");
      if (e.kind === "over") over = free;
      else {
        over = false;
        if (e.kind === "drop" && free && e.paths.length) void take(e.paths);
      }
    }).then((u) => (alive ? (off = u) : u()));
    return () => {
      alive = false;
      off?.();
    };
  });

  $effect(() => {
    if (open && !el.open) el.showModal();
    else if (!open && el?.open) el.close();
  });

  async function take(list: string[]) {
    if (list.length === 1 && list[0].toLowerCase().endsWith(".mrpack")) {
      app.page = "profiles";
      app.profileOpen = null;
      await importMrpack(list[0]);
      return;
    }
    failed = null;
    paths = list;
    profileId = (app.page === "profiles" && app.profileOpen) || app.activeProfile?.id || "";
    await inspect();
  }

  async function inspect() {
    const n = ++asked;
    items = null;
    error = null;
    try {
      const list = await api.dropInspect(profileId, paths);
      if (n === asked) items = list;
    } catch (e) {
      if (n === asked) error = errorText(e);
    }
  }

  function close() {
    if (working) return;
    asked++;
    paths = [];
  }

  function reason(code: string | null): string {
    const key = `drop.errors.${code}`;
    const text = tk(key);
    return !code || text === key ? t("drop.errors.other") : text;
  }

  async function submit(e: SubmitEvent) {
    e.preventDefault();
    if (failed) return close();
    if (!usable.length || working || (locked && intoProfile.length)) return;
    working = true;
    const bad: Line[] = [];
    const nameOf = (path: string) => items?.find((i) => i.path === path)?.name ?? path;
    try {
      if (intoProfile.length) {
        const r = await api.dropInstall(
          profileId,
          intoProfile.map((i) => i.path),
        );
        for (const i of r.items) if (i.error) bad.push({ path: i.path, name: nameOf(i.path), error: i.error });
        app.contentVersion++;
        app.overviewVersion++;
        void app.loadContinue(true);
      }
      for (const i of usable.filter((x) => x.kind === "skin")) {
        try {
          app.skins = await api.skinImport(i.path, false);
        } catch {
          bad.push({ path: i.path, name: i.name, error: null });
        }
      }
      for (const i of usable.filter((x) => x.kind === "modpack")) await importMrpack(i.path);
      const done = usable.length - bad.length;
      if (done) app.toast("ok", t("drop.done", { n: done }));
      if (bad.length) failed = bad;
      else paths = [];
    } catch (er) {
      error = errorText(er);
    } finally {
      working = false;
    }
  }
</script>

{#if over}
  <div class="veil" aria-hidden="true">
    <div class="hint">
      <span class="hicon"><Upload size={26} /></span>
      <div class="htitle">{t("drop.release")}</div>
      <p>{t("drop.releaseD")}</p>
    </div>
  </div>
{/if}

<dialog
  bind:this={el}
  class="modal dz"
  aria-labelledby="dz-title"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el) close();
  }}
>
  {#if open}
    <form class="body" onsubmit={submit}>
      <h2 class="title" id="dz-title">{failed ? t("drop.failed") : t("drop.title")}</h2>
      {#if failed}
        <ul class="files">
          {#each failed as f (f.path)}
            <li><span class="ic bad"><CircleAlert size={17} /></span><span class="info"><span class="name truncate-1">{f.name}</span><span class="caption">{reason(f.error)}</span></span></li>
          {/each}
        </ul>
        <div class="actions"><button type="submit" class="btn btn-primary"><Check size={16} />{t("common.close")}</button></div>
      {:else}
        <p class="text">{t("drop.lead")}</p>
        <ul class="files" aria-busy={!items && !error}>
          {#if !items && !error}
            <li><span class="skeleton ic"></span><span class="skeleton line"></span></li>
          {/if}
          {#each items ?? [] as i (i.path)}
            {@const Icon = ICONS[i.kind]}
            <li class:off={i.kind === "unknown"}>
              <span class="ic"><Icon size={17} /></span>
              <span class="info">
                <span class="name truncate-1">{i.title ?? i.name}</span>
                <span class="caption truncate-1">
                  {i.kind === "unknown" ? reason(i.error) : [tk(`drop.kinds.${i.kind}`), i.version].filter(Boolean).join(" · ")}
                </span>
              </span>
              {#if i.mcOk === false}<span class="warn"><TriangleAlert size={14} />{t("drop.otherVersion")}</span>{/if}
            </li>
          {/each}
        </ul>
        {#if intoProfile.length}
          <label class="lbl" for="dz-profile">{t("drop.profile")}</label>
          <select id="dz-profile" class="field" bind:value={profileId} disabled={working} onchange={inspect}>
            {#each app.profiles.profiles as p (p.id)}<option value={p.id}>{p.name} · {p.mcVersion}</option>{/each}
          </select>
          {#if locked}<p class="caption note">{t("errors.game_running")}</p>{/if}
        {/if}
        {#if error}<div class="field-error" role="alert">{error}</div>{/if}
        <div class="actions">
          <button type="button" class="btn btn-ghost" disabled={working} onclick={close}>{t("common.cancel")}</button>
          <button type="submit" class="btn btn-primary" disabled={working || !usable.length || (locked && intoProfile.length > 0)}>
            {working ? t("drop.working") : t("drop.go")}
          </button>
        </div>
      {/if}
    </form>
  {/if}
</dialog>

<style>
  .veil {
    position: fixed;
    inset: 0;
    z-index: 60;
    display: grid;
    place-items: center;
    background: color-mix(in srgb, var(--night) 93%, transparent);
    pointer-events: none;
  }
  .hint {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 8px;
    max-width: 460px;
    padding: 24px;
    text-align: center;
  }
  .hicon {
    display: grid;
    place-items: center;
    width: 64px;
    height: 64px;
    margin-bottom: 8px;
    border-radius: var(--r-card);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .htitle {
    font-family: var(--font-display);
    font-size: 24px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
  .hint p {
    margin: 0;
    color: var(--dust);
    font-size: 14px;
    line-height: 1.55;
  }
  .dz {
    width: min(520px, calc(100vw - 48px));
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
  .files {
    max-height: 290px;
    margin: 0;
    padding: 0;
    overflow-y: auto;
    border-radius: var(--r-control);
    background: var(--fill-1);
    list-style: none;
  }
  li {
    display: flex;
    align-items: center;
    gap: 12px;
    min-height: 56px;
    padding: 8px 14px;
    border-bottom: 1px solid var(--line);
  }
  li:last-child {
    border-bottom: 0;
  }
  li.off .ic,
  li.off .name {
    opacity: 0.55;
  }
  .ic {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-inner);
    background: var(--fill-2);
    color: var(--dust);
  }
  .ic.bad {
    color: var(--danger-text);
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
  .line {
    flex: 1;
    height: 14px;
  }
  .warn {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 6px;
    color: var(--acc-text);
    font-size: 12.5px;
  }
  .lbl {
    margin: 16px 0 8px;
    color: var(--dust);
    font-size: 13px;
    font-weight: 500;
  }
  .note {
    margin: 8px 0 0;
  }
  .field-error {
    margin-top: 12px;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 20px;
  }
</style>
