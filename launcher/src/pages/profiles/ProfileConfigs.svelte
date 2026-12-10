<script lang="ts">
  // Вкладка «Конфиги»: наборы модулей из Пульта этого профиля, код обмена PHASE1:, копия в другой профиль.
  import { ChevronRight, ClipboardPaste, Copy, FolderInput, Gamepad2, Share2, ShieldCheck, SlidersHorizontal, Trash2 } from "@lucide/svelte";
  import ProfileIcon from "../../components/ProfileIcon.svelte";
  import Popover from "../../components/ui/Popover.svelte";
  import { ACCENTS } from "../../lib/accents";
  import { api, toApiError, type ConfigInfo, type Profile } from "../../lib/api";
  import { codeProblem, compactCode, plural, reasonOf } from "../../lib/configs";
  import { formatAgo } from "../../lib/format";
  import { hasKey, i18n, t, tk } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";

  let { profile }: { profile: Profile } = $props();

  let configs = $state<ConfigInfo[] | null>(null);
  let loadError = $state<string | null>(null);
  let pending = $state<Record<string, boolean>>({});
  let fresh = $state<string | null>(null);
  let code = $state("");
  let codeErr = $state<string | null>(null);
  let importing = $state(false);
  let codeBox = $state<HTMLTextAreaElement | null>(null);
  let copyPop: Popover;
  let copyFrom = $state<ConfigInfo | null>(null);

  const others = $derived(app.profiles.profiles.filter((p) => p.id !== profile.id));

  $effect(() => {
    const id = profile.id;
    let alive = true;
    configs = null;
    loadError = null;
    api
      .profileConfigs(id)
      .then((list) => alive && (configs = list))
      .catch((e) => alive && (loadError = errorText(e)));
    return () => {
      alive = false;
    };
  });

  // Переход из палитры «Импорт кода конфига» — фокус в поле, когда палитра вернёт свой.
  $effect(() => {
    if (app.pendingFocus !== "configImport" || !codeBox) return;
    app.pendingFocus = null;
    const el = codeBox;
    requestAnimationFrame(() => el.focus());
  });

  /** Текст ошибки: своя причина из бэкенда или общий текст по коду. */
  function reasonText(e: unknown, group: string): string {
    const r = reasonOf(toApiError(e));
    const key = `${group}.${r}`;
    return r && hasKey(key) ? tk(key) : errorText(e);
  }

  function accentColor(c: ConfigInfo) {
    return ACCENTS.find((a) => a.id === c.accent)?.color ?? null;
  }

  function meta(c: ConfigInfo) {
    const parts = [c.updatedAt ? t("profiles.configs.updated", { time: formatAgo(c.updatedAt) }) : t("profiles.configs.noDate")];
    parts.push(
      c.enabledModules > 0 ? `${c.enabledModules} ${plural(c.enabledModules, t("profiles.configs.modules"), i18n.lang)}` : t("profiles.configs.noModules"),
    );
    if (c.hudStyle) parts.push(t("profiles.configs.hudLabel", { style: tk(`profiles.configs.hud.${c.hudStyle}`) }));
    return parts.join(" · ");
  }

  function markFresh(before: ConfigInfo[] | null, after: ConfigInfo[]) {
    const known = new Set((before ?? []).map((c) => c.id));
    const added = after.find((c) => !known.has(c.id)) ?? null;
    fresh = added?.id ?? null;
    if (fresh) {
      const id = fresh;
      setTimeout(() => fresh === id && (fresh = null), 2400);
    }
    return added;
  }

  async function importCode() {
    const problem = codeProblem(code);
    if (problem) {
      codeErr = tk(`profiles.configs.errors.${problem}`);
      codeBox?.focus();
      return;
    }
    importing = true;
    codeErr = null;
    try {
      const before = configs;
      const list = await api.configImportCode(profile.id, compactCode(code));
      configs = list;
      const added = markFresh(before, list);
      code = "";
      app.toast("ok", t("profiles.configs.import.done", { name: added?.name ?? "", profile: profile.name }));
    } catch (e) {
      codeErr = reasonText(e, "profiles.configs.errors");
    } finally {
      importing = false;
    }
  }

  async function withPending(id: string, run: () => Promise<void>) {
    pending = { ...pending, [id]: true };
    try {
      await run();
    } finally {
      const { [id]: _, ...rest } = pending;
      pending = rest;
    }
  }

  function copyCode(c: ConfigInfo) {
    return withPending(c.id, async () => {
      let text: string;
      try {
        text = await api.configExportCode(profile.id, c.id);
      } catch (e) {
        app.toast("error", reasonText(e, "profiles.configs.errors"));
        return;
      }
      try {
        await navigator.clipboard.writeText(text);
        app.toast("ok", t("profiles.configs.copied", { name: c.name }));
      } catch {
        app.toast("error", t("profiles.configs.copyFailed"));
      }
    });
  }

  function openCopy(c: ConfigInfo, anchor: HTMLElement) {
    copyFrom = c;
    copyPop.toggle(anchor);
  }

  async function copyTo(target: Profile, close: () => void) {
    const c = copyFrom;
    close();
    if (!c) return;
    await withPending(c.id, async () => {
      try {
        await api.configCopy(profile.id, c.id, target.id);
        app.toast("ok", t("profiles.configs.copiedTo", { name: c.name, profile: target.name }));
      } catch (e) {
        app.toast("error", reasonText(e, "profiles.configs.errors"));
      }
    });
  }

  async function remove(c: ConfigInfo) {
    const ok = await app.confirm({ title: t("profiles.configs.deleteTitle", { name: c.name }), body: t("profiles.configs.deleteBody") });
    if (!ok) return;
    const pid = profile.id;
    // Код до удаления — чтобы «Вернуть» восстановил конфиг целиком.
    const backup = await api.configExportCode(pid, c.id).catch(() => null);
    try {
      configs = await api.configDelete(pid, c.id);
    } catch (e) {
      app.fail(e);
      return;
    }
    const undo = backup
      ? {
          label: t("common.undo"),
          run: () => {
            api
              .configImportCode(pid, backup)
              .then((list) => {
                if (profile.id !== pid) return;
                const before = configs;
                configs = list;
                markFresh(before, list);
              })
              .catch((e) => app.toast("error", reasonText(e, "profiles.configs.errors")));
          },
        }
      : null;
    app.toast("info", t("profiles.configs.deleted", { name: c.name }), undo);
  }
</script>

<div class="cfg">
  <section class="main">
    <header class="mhead">
      <div class="mtitle">
        <h2 class="section-title">{t("profiles.configs.title")}</h2>
        {#if configs}<span class="count">{configs.length}</span>{/if}
      </div>
      <p class="caption">{t("profiles.configs.lead")}</p>
    </header>

    <div class="list" aria-busy={!configs && !loadError}>
      {#if loadError}
        <div class="empty"><div class="etitle">{loadError}</div></div>
      {:else if !configs}
        {#each [0, 1, 2] as i (i)}
          <div class="row"><span class="skeleton sw"></span><span class="skeleton line"></span></div>
        {/each}
      {:else if configs.length === 0}
        <div class="empty">
          <span class="eicon"><SlidersHorizontal size={22} /></span>
          <div class="etitle">{t("profiles.configs.emptyTitle")}</div>
          <p class="path">
            <span>{t("profiles.configs.emptyLead")}</span>
            <kbd>Right Shift</kbd><ChevronRight size={14} />
            <span class="step">{t("profiles.configs.emptyPult")}</span><ChevronRight size={14} />
            <span class="step">{t("profiles.configs.emptySave")}</span>
          </p>
          <p class="caption">{t("profiles.configs.emptyHint")}</p>
        </div>
      {:else}
        {#each configs as c (c.id)}
          {@const color = accentColor(c)}
          <div class="row" class:fresh={fresh === c.id} class:fade-up={fresh === c.id}>
            <span
              class="sw"
              title={c.accent ? t("profiles.configs.accentLabel", { name: tk(`settings.appearance.accents.${c.accent}`) }) : t("profiles.configs.noAccent")}
            >
              <span class="adot" class:none={!color} style:--dot={color}></span>
            </span>
            <div class="info">
              <div class="name truncate-1">{c.name}</div>
              <div class="meta caption truncate-1">{meta(c)}</div>
            </div>
            <div class="acts">
              <button class="btn btn-secondary btn-sm" disabled={pending[c.id]} onclick={() => copyCode(c)}>
                <Copy size={15} /><span class="bl">{t("profiles.configs.copyCode")}</span>
              </button>
              <button
                class="icon-btn"
                disabled={pending[c.id]}
                onclick={(e) => openCopy(c, e.currentTarget)}
                title={t("profiles.configs.toProfile")}
                aria-label={t("profiles.configs.toProfile")}
                aria-haspopup="true"
                aria-expanded="false"
              >
                <FolderInput size={17} />
              </button>
              <button class="icon-btn danger" disabled={pending[c.id]} onclick={() => remove(c)} title={t("profiles.configs.delete")} aria-label={t("profiles.configs.delete")}>
                <Trash2 size={16} />
              </button>
            </div>
          </div>
        {/each}
      {/if}
    </div>
  </section>

  <aside class="side">
    <form
      class="card card-pad imp"
      onsubmit={(e) => {
        e.preventDefault();
        void importCode();
      }}
    >
      <div class="ihead">
        <span class="iicon"><ClipboardPaste size={17} /></span>
        <h3 class="section-title">{t("profiles.configs.import.title")}</h3>
      </div>
      <p class="caption ilead">{t("profiles.configs.import.lead")}</p>
      <textarea
        bind:this={codeBox}
        bind:value={code}
        class="field mono code"
        rows="4"
        spellcheck="false"
        autocomplete="off"
        placeholder={t("profiles.configs.import.placeholder")}
        aria-label={t("profiles.configs.import.label")}
        aria-invalid={codeErr ? "true" : "false"}
        aria-describedby={codeErr ? "cfg-code-err" : undefined}
        oninput={() => (codeErr = null)}
        onkeydown={(e) => {
          if (e.key === "Enter" && !e.shiftKey) {
            e.preventDefault();
            void importCode();
          }
        }}
      ></textarea>
      {#if codeErr}<div class="field-error" id="cfg-code-err" role="alert">{codeErr}</div>{/if}
      <button class="btn btn-accent btn-block go" type="submit" disabled={importing || !code.trim()}>
        {importing ? t("profiles.configs.import.working") : t("profiles.configs.import.action")}
      </button>
    </form>

    <div class="card card-pad how">
      <h3 class="section-title">{t("profiles.configs.howTitle")}</h3>
      <ul>
        <li><span class="hicon"><Gamepad2 size={15} /></span><span>{t("profiles.configs.how1")}</span></li>
        <li><span class="hicon"><Share2 size={15} /></span><span>{t("profiles.configs.how2")}</span></li>
        <li><span class="hicon"><ShieldCheck size={15} /></span><span>{t("profiles.configs.how3")}</span></li>
      </ul>
      <p class="caption note">{t("profiles.configs.builtIn")}</p>
    </div>
  </aside>
</div>

<Popover bind:this={copyPop} placement="bottom-end" width={260} label={t("profiles.configs.toProfileTitle")} onclose={() => (copyFrom = null)}>
  {#snippet children(close)}
    <div class="menu">
      <div class="ptitle caption truncate-1">{t("profiles.configs.toProfileTitle")}</div>
      {#each others as p (p.id)}
        <button class="menu-item" onclick={() => copyTo(p, close)}>
          <ProfileIcon name={p.name} hue={p.hue} size={24} />
          <span class="truncate-1">{p.name}</span>
        </button>
      {:else}
        <div class="pnone caption">{t("profiles.configs.noOther")}</div>
      {/each}
    </div>
  {/snippet}
</Popover>

<style>
  .cfg {
    display: grid;
    grid-template-columns: minmax(0, 1fr) clamp(300px, 26%, 360px);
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
  .mhead {
    display: flex;
    flex-direction: column;
    gap: 2px;
  }
  .mtitle {
    display: flex;
    align-items: center;
    gap: 8px;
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
    position: relative;
    display: flex;
    align-items: center;
    gap: 14px;
    min-height: 66px;
    padding: 10px 14px;
    border-bottom: 1px solid var(--line);
  }
  .row:last-child {
    border-bottom: 0;
  }
  /* наведение — слой с прозрачностью, анимируется только opacity */
  .row::before {
    content: "";
    position: absolute;
    inset: 0;
    background: var(--fill-1);
    opacity: 0;
    pointer-events: none;
    transition: opacity var(--dur) var(--ease);
  }
  .row:hover::before {
    opacity: 1;
  }
  .row.fresh {
    box-shadow: inset 2px 0 0 var(--acc);
  }
  .row > * {
    position: relative;
  }
  .sw {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 40px;
    height: 40px;
    border-radius: var(--r-inner);
    background: var(--fill-2);
  }
  .adot {
    width: 12px;
    height: 12px;
    border-radius: 9999px;
    background: var(--dot);
    box-shadow:
      0 0 0 4px color-mix(in srgb, var(--dot) 16%, transparent),
      inset 0 0 0 1px var(--line-strong);
  }
  .adot.none {
    background: none;
    box-shadow: inset 0 0 0 1.5px var(--faint);
  }
  .info {
    flex: 1;
    min-width: 0;
  }
  .name {
    font-size: 14.5px;
    font-weight: 600;
  }
  .meta {
    margin-top: 2px;
  }
  .acts {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 4px;
  }
  .acts .btn {
    margin-right: 4px;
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
    min-height: 260px;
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
  .path {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: center;
    gap: 6px;
    margin: 2px 0 0;
    color: var(--dust);
    font-size: 13.5px;
  }
  .path :global(svg) {
    color: var(--ash);
  }
  .step {
    color: var(--bone);
    font-weight: 600;
  }
  .empty .caption {
    max-width: 380px;
    margin: 0;
  }
  .side {
    display: flex;
    flex-direction: column;
    gap: 14px;
    min-width: 0;
    min-height: 0;
    overflow-y: auto;
  }
  .ihead {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .iicon,
  .hicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    border-radius: var(--r-inner);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .iicon {
    width: 32px;
    height: 32px;
  }
  .ilead {
    margin: 8px 0 12px;
  }
  .code {
    display: block;
    height: auto;
    min-height: 96px;
    padding: 10px 12px;
    line-height: 1.5;
    word-break: break-all;
    resize: none;
  }
  .go {
    margin-top: 12px;
  }
  .how ul {
    display: flex;
    flex-direction: column;
    gap: 10px;
    margin: 12px 0 0;
    padding: 0;
    list-style: none;
  }
  .how li {
    display: flex;
    align-items: flex-start;
    gap: 10px;
    color: var(--dust);
    font-size: 13px;
    line-height: 1.45;
  }
  .hicon {
    width: 26px;
    height: 26px;
    background: var(--fill-2);
    color: var(--dust);
  }
  .note {
    margin: 14px 0 0;
    padding-top: 12px;
    border-top: 1px solid var(--line);
  }
  .ptitle {
    padding: 6px 10px 4px;
  }
  .pnone {
    padding: 8px 10px 10px;
  }
  @media (max-width: 1180px) {
    .cfg {
      grid-template-columns: minmax(0, 1fr);
      overflow-y: auto;
    }
    .list {
      min-height: 280px;
    }
    .bl {
      display: none;
    }
    .acts .btn {
      width: 32px;
      padding: 0;
    }
  }
</style>
