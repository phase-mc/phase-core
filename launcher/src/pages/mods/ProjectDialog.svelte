<script lang="ts">
  // Страница проекта Modrinth: снимки, описание текстом и версии под профиль — любую можно поставить.
  import { ArrowLeft, ArrowRight, Check, Download, Heart, Image, Layers, Package, RefreshCw, Sparkles, X } from "@lucide/svelte";
  import Segmented from "../../components/ui/Segmented.svelte";
  import { api, type CatalogHit, type CatalogKind, type Profile, type ProjectPage } from "../../lib/api";
  import { formatBytes, formatCompact, formatDate } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { parseMarkdown, type Span } from "../../lib/markdown";
  import { errorText } from "../../lib/stores/app.svelte";

  let {
    hit,
    kind,
    profile,
    busy,
    locked,
    status,
    oninstall,
    onclose,
  }: {
    hit: CatalogHit | null;
    kind: CatalogKind;
    profile: Profile;
    /** Ставится прямо сейчас. */
    busy: boolean;
    /** Менять файлы профиля нельзя: идёт игра или другая установка. */
    locked: boolean;
    status: string;
    oninstall: (hit: CatalogHit, versionId: string | null) => Promise<void>;
    onclose: () => void;
  } = $props();

  type View = "about" | "versions";
  const ICONS: Record<CatalogKind, typeof Package> = { mod: Package, shader: Sparkles, resourcepack: Image, modpack: Layers };
  const FIRST = 8;

  let el: HTMLDialogElement;
  let page = $state<ProjectPage | null>(null);
  let error = $state<string | null>(null);
  let view = $state<View>("about");
  let shot = $state(0);
  let all = $state(false);
  let seq = 0;

  const KindIcon = $derived(ICONS[kind]);
  const isPack = $derived(kind === "modpack");
  const blocks = $derived(page ? parseMarkdown(page.body) : []);
  const versions = $derived(page?.versions ?? []);
  const shown = $derived(all ? versions : versions.slice(0, FIRST));
  const best = $derived(versions[0]);
  const upToDate = $derived(!isPack && !!best?.installed);
  const views = $derived([
    { value: "about" as View, label: t("catalog.page.about") },
    { value: "versions" as View, label: t("catalog.page.versions"), count: page ? versions.length : null },
  ]);

  async function load(id: string, quiet = false) {
    const my = ++seq;
    if (!quiet) page = null;
    error = null;
    try {
      const p = await api.catalogProject(profile.id, id, kind);
      if (my === seq) page = p;
    } catch (e) {
      if (my === seq && !quiet) error = errorText(e);
    }
  }

  let openFor = "";
  $effect(() => {
    const id = hit?.projectId ?? "";
    if (id === openFor) return;
    openFor = id;
    if (!id) {
      seq++;
      if (el.open) el.close();
      return;
    }
    view = "about";
    shot = 0;
    all = false;
    if (!el.open) el.showModal();
    void load(id);
  });

  async function install(versionId: string | null) {
    if (!hit || busy || locked) return;
    const id = hit.projectId;
    await oninstall(hit, versionId);
    if (hit?.projectId === id && !isPack) await load(id, true);
  }

  function turn(step: number) {
    const n = page?.shots.length ?? 0;
    if (n > 1) shot = (shot + step + n) % n;
  }
</script>

{#snippet words(spans: Span[])}
  {#each spans as s, i (i)}{#if s.code}<code>{s.text}</code>{:else if s.bold && s.italic}<b><i>{s.text}</i></b>{:else if s.bold}<b>{s.text}</b>{:else if s.italic}<i>{s.text}</i>{:else}{s.text}{/if}{/each}
{/snippet}

<dialog
  bind:this={el}
  class="modal pd"
  aria-labelledby="pd-title"
  oncancel={(e) => {
    e.preventDefault();
    onclose();
  }}
  onclick={(e) => {
    if (e.target === el) onclose();
  }}
>
  {#if hit}
    <header>
      <span class="icon">{#if hit.iconUrl}<img src={hit.iconUrl} alt="" />{:else}<KindIcon size={24} />{/if}</span>
      <div class="who">
        <h2 id="pd-title" class="truncate-1" title={hit.title}>{hit.title}</h2>
        <div class="caption facts">
          <span class="truncate-1">{hit.author}</span>
          <span class="num"><Download size={13} />{formatCompact(hit.downloads)}</span>
          <span class="num"><Heart size={13} />{formatCompact(hit.follows)}</span>
          {#if page?.updated}<span>{t("catalog.page.updated", { date: formatDate(Date.parse(page.updated)) })}</span>{/if}
        </div>
      </div>
      {#if busy}
        <span class="busy num">{status}</span>
      {:else if upToDate}
        <span class="done"><Check size={16} />{t("catalog.installed")}</span>
      {:else}
        <button class="btn btn-primary" disabled={locked || !best} onclick={() => install(null)}>
          <Download size={16} />{isPack ? t("catalog.installPack") : t("catalog.install")}
        </button>
      {/if}
      <button class="icon-btn" onclick={onclose} title={t("common.close")} aria-label={t("common.close")}><X size={18} /></button>
    </header>

    <div class="scroll">
      {#if error}
        <div class="empty">
          <div class="etitle">{t("catalog.offline")}</div>
          <p class="caption">{error}</p>
          <button class="btn btn-secondary" onclick={() => hit && load(hit.projectId)}><RefreshCw size={15} />{t("common.retry")}</button>
        </div>
      {:else}
        <p class="lead">{hit.description}</p>
        {#if page?.shots.length}
          {@const s = page.shots[shot]}
          <figure>
            <img src={s.url} alt={s.title ?? ""} />
            {#if page.shots.length > 1}
              <figcaption>
                <button class="icon-btn" onclick={() => turn(-1)} title={t("catalog.page.prev")} aria-label={t("catalog.page.prev")}><ArrowLeft size={16} /></button>
                <span class="num">{t("catalog.page.shot", { n: shot + 1, total: page.shots.length })}</span>
                <button class="icon-btn" onclick={() => turn(1)} title={t("catalog.page.next")} aria-label={t("catalog.page.next")}><ArrowRight size={16} /></button>
              </figcaption>
            {/if}
          </figure>
        {/if}
        <div class="tabs"><Segmented options={views} value={view} onchange={(v) => (view = v)} label={hit.title} /></div>

        {#if !page}
          <div class="sk">{#each [92, 100, 84, 96, 60] as w (w)}<span class="skeleton" style:width="{w}%"></span>{/each}</div>
        {:else if view === "about"}
          <div class="md">
            {#each blocks as b, i (i)}
              {#if b.kind === "heading"}
                <h3 class="h{b.level}">{@render words(b.spans)}</h3>
              {:else if b.kind === "text"}
                <p>{@render words(b.spans)}</p>
              {:else if b.kind === "code"}
                <pre>{b.text}</pre>
              {:else}
                <svelte:element this={b.ordered ? "ol" : "ul"}>
                  {#each b.items as item, j (j)}<li>{@render words(item)}</li>{/each}
                </svelte:element>
              {/if}
            {:else}
              <p class="caption">{t("catalog.page.noText")}</p>
            {/each}
            {#if page.license}<p class="caption lic">{t("catalog.page.license", { name: page.license })}</p>{/if}
          </div>
        {:else if versions.length === 0}
          <p class="caption">{t("catalog.page.noVersions", { v: profile.mcVersion })}</p>
        {:else}
          <p class="caption vnote">{isPack ? t("catalog.page.packNote") : kind === "mod" ? t("catalog.page.modNote", { v: profile.mcVersion }) : t("catalog.page.fileNote", { v: profile.mcVersion })}</p>
          <ul class="vers">
            {#each shown as v, i (v.id)}
              <li>
                <div class="vmain">
                  <span class="mono vnum truncate-1" title={v.number}>{v.number}</span>
                  {#if i === 0}<span class="chip">{t("catalog.page.best")}</span>{/if}
                  {#if v.channel === "beta" || v.channel === "alpha"}<span class="chip">{tk(`catalog.page.${v.channel}`)}</span>{/if}
                </div>
                <span class="caption num">{formatDate(Date.parse(v.published))}</span>
                <span class="caption num size">{v.sizeBytes ? formatBytes(v.sizeBytes) : ""}</span>
                {#if v.installed && !isPack}
                  <span class="done small"><Check size={15} />{t("catalog.page.current")}</span>
                {:else}
                  <button class="btn btn-secondary btn-sm" disabled={busy || locked} onclick={() => install(v.id)}>{t("catalog.install")}</button>
                {/if}
              </li>
            {/each}
          </ul>
          {#if versions.length > FIRST}
            <button class="btn btn-ghost btn-sm" aria-expanded={all} onclick={() => (all = !all)}>{all ? t("modcheck.less") : t("modcheck.more", { n: versions.length - FIRST })}</button>
          {/if}
        {/if}
      {/if}
    </div>
  {/if}
</dialog>

<style>
  .pd {
    width: min(820px, calc(100vw - 48px));
    height: min(760px, calc(100vh - 64px));
    overflow: hidden;
  }
  .pd[open] {
    display: flex;
    flex-direction: column;
  }
  header {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 14px;
    padding: 20px 20px 16px 24px;
    border-bottom: 1px solid var(--line);
  }
  .icon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 52px;
    height: 52px;
    overflow: hidden;
    border-radius: var(--r-control);
    background: var(--fill-1);
    color: var(--dust);
  }
  .icon img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .who {
    flex: 1;
    min-width: 0;
  }
  h2 {
    margin: 0 0 4px;
    font-family: var(--font-display);
    font-size: 20px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
  .facts {
    display: flex;
    gap: 14px;
    white-space: nowrap;
  }
  .facts .num {
    display: inline-flex;
    align-items: center;
    gap: 5px;
  }
  .done,
  .busy {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    color: var(--acc-text);
    font-size: 14px;
    font-weight: 600;
    white-space: nowrap;
  }
  .done.small {
    font-size: 13px;
  }
  .scroll {
    flex: 1;
    min-height: 0;
    padding: 18px 24px 24px;
    overflow-y: auto;
  }
  .lead {
    margin: 0 0 16px;
    font-size: 15px;
    line-height: 1.55;
  }
  figure {
    margin: 0 0 18px;
  }
  figure img {
    display: block;
    width: 100%;
    height: 290px;
    border-radius: var(--r-card);
    background: var(--fill-1);
    object-fit: contain;
  }
  figcaption {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 10px;
    margin-top: 8px;
    color: var(--dust);
    font-size: 13px;
  }
  .tabs {
    display: flex;
    margin-bottom: 16px;
  }
  .sk {
    display: grid;
    gap: 12px;
  }
  .sk .skeleton {
    height: 14px;
  }
  .md {
    color: var(--dust);
    font-size: 14px;
    line-height: 1.6;
    overflow-wrap: anywhere;
  }
  .md p {
    margin: 0 0 12px;
    white-space: pre-line;
  }
  .md h3 {
    margin: 20px 0 8px;
    color: var(--bone);
    font-size: 15px;
    font-weight: 600;
    line-height: 1.35;
  }
  .md h3:first-child {
    margin-top: 0;
  }
  .md h3.h1 {
    font-size: 18px;
  }
  .md h3.h2 {
    font-size: 16.5px;
  }
  .md ul,
  .md ol {
    margin: 0 0 12px;
    padding-left: 22px;
  }
  .md ul {
    list-style: disc;
  }
  .md ol {
    list-style: decimal;
  }
  .md li {
    margin-bottom: 4px;
  }
  .md b {
    color: var(--bone);
    font-weight: 600;
  }
  code,
  pre {
    border-radius: 6px;
    background: var(--fill-1);
    font-family: var(--font-mono);
    font-size: 12.5px;
  }
  code {
    padding: 1px 5px;
  }
  pre {
    margin: 0 0 12px;
    padding: 12px 14px;
    overflow-x: auto;
    white-space: pre;
  }
  .lic {
    margin-top: 18px;
  }
  .vnote {
    margin: 0 0 8px;
  }
  .vers {
    margin: 0 0 8px;
    padding: 0;
    list-style: none;
  }
  .vers li {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto 72px 128px;
    align-items: center;
    gap: 16px;
    min-height: 52px;
    border-bottom: 1px solid var(--line);
  }
  .vers li > :last-child {
    justify-self: end;
  }
  .size {
    text-align: right;
  }
  .vmain {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
  }
  .vnum {
    font-size: 13px;
  }
  .empty {
    padding: 60px 0;
    text-align: center;
  }
  .etitle {
    font-weight: 600;
  }
</style>
