<script lang="ts">
  // Вкладка «Снимки»: скриншоты профиля по месяцам, просмотр крупно, копирование, папка, корзина.
  import { Camera, Check, ChevronLeft, ChevronRight, Copy, FolderOpen, FolderSearch, Trash2, X } from "@lucide/svelte";
  import { api, type Profile, type ScreenshotInfo } from "../../lib/api";
  import { formatBytes, formatDateTime } from "../../lib/format";
  import { i18n, t } from "../../lib/i18n/index.svelte";
  import { groupShots, neighbour } from "../../lib/shotGroups";
  import { forgetBackdrop, forgetShots, profileShots, shotImage } from "../../lib/shots";
  import { app } from "../../lib/stores/app.svelte";

  let { profile }: { profile: Profile } = $props();

  /** Бэкенд отдаёт не больше стольких снимков. */
  const LIMIT = 200;

  let shots = $state<ScreenshotInfo[] | null>(null);
  let open = $state<string | null>(null);
  let big = $state<{ file: string; url: string } | null>(null);
  let failed = $state<string | null>(null);
  let copied = $state(false);
  let busy = $state(false);
  let viewer = $state<HTMLDialogElement | null>(null);

  const groups = $derived(groupShots(shots ?? []));
  const flat = $derived(groups.flatMap((g) => g.shots));
  const index = $derived(flat.findIndex((s) => s.file === open));
  const current = $derived(index >= 0 ? flat[index] : null);

  let shown = "";
  $effect(() => {
    const id = profile.id;
    void app.shotsVersion;
    let alive = true;
    if (shown !== id) {
      shown = id;
      shots = null;
      open = null;
    }
    profileShots(id).then((list) => alive && (shots = list));
    return () => {
      alive = false;
    };
  });

  $effect(() => {
    if (!viewer) return;
    if (current && !viewer.open) viewer.showModal();
    else if (!current && viewer.open) viewer.close();
  });

  // Крупная картинка: пока грузится, видна прежняя миниатюра.
  $effect(() => {
    const s = current;
    failed = null;
    if (!s) {
      big = null;
      return;
    }
    let alive = true;
    shotImage(s.profileId, s.file, 2560)
      .then((url) => alive && (big = { file: s.file, url }))
      .catch(() => alive && (failed = s.file));
    return () => {
      alive = false;
    };
  });

  /** Миниатюра грузится, только когда плитка подошла к видимой области. */
  function lazy(img: HTMLImageElement, s: ScreenshotInfo) {
    const io = new IntersectionObserver(
      ([e]) => {
        if (!e.isIntersecting) return;
        io.disconnect();
        shotImage(s.profileId, s.file, 480)
          .then((url) => {
            img.src = url;
            img.classList.add("in");
          })
          .catch(() => {});
      },
      { rootMargin: "240px" },
    );
    io.observe(img);
    return { destroy: () => io.disconnect() };
  }

  function month(ts: number): string {
    const s = new Intl.DateTimeFormat(i18n.locale, { month: "long", year: "numeric" }).format(ts);
    return s.charAt(0).toUpperCase() + s.slice(1);
  }

  function step(d: number) {
    const next = flat[index + d];
    if (next) open = next.file;
  }

  function onkeydown(e: KeyboardEvent) {
    if (e.key === "ArrowLeft") step(-1);
    else if (e.key === "ArrowRight") step(1);
    else if (e.key === "Delete" && current) void remove(current);
    else return;
    e.preventDefault();
  }

  /** В буфер кладём PNG: его принимают все чаты и редакторы. */
  async function png(s: ScreenshotInfo): Promise<Blob> {
    const img = new Image();
    img.src = await shotImage(s.profileId, s.file, 3840);
    await img.decode();
    const c = document.createElement("canvas");
    c.width = img.naturalWidth;
    c.height = img.naturalHeight;
    c.getContext("2d")!.drawImage(img, 0, 0);
    return new Promise((ok, no) => c.toBlob((b) => (b ? ok(b) : no(new Error("png"))), "image/png"));
  }

  async function copy(s: ScreenshotInfo) {
    busy = true;
    try {
      await navigator.clipboard.write([new ClipboardItem({ "image/png": await png(s) })]);
      copied = true;
      setTimeout(() => (copied = false), 1600);
    } catch {
      app.toast("error", t("profiles.shots.copyFailed"));
    } finally {
      busy = false;
    }
  }

  async function remove(s: ScreenshotInfo) {
    if (busy) return;
    const ok = await app.confirm({ title: t("profiles.shots.deleteTitle"), body: t("profiles.shots.deleteBody", { name: s.file }) });
    if (!ok) return;
    busy = true;
    try {
      await api.screenshotDelete(s.profileId, s.file);
      const next = neighbour(flat, s.file);
      shots = (shots ?? []).filter((x) => x.file !== s.file);
      if (open === s.file) open = next;
      forgetShots(s.profileId);
      forgetBackdrop();
      app.shotsVersion++;
    } catch (e) {
      app.fail(e);
    } finally {
      busy = false;
    }
  }
</script>

<div class="shots">
  <header>
    <div>
      <h2 class="section-title">{t("profiles.shots.title")}</h2>
      <p class="caption">{shots && shots.length >= LIMIT ? t("profiles.shots.limit", { n: LIMIT }) : t("profiles.shots.lead")}</p>
    </div>
    <button class="btn btn-secondary btn-sm" onclick={() => api.openFolder("screenshots", profile.id).catch((e) => app.fail(e))}><FolderOpen size={15} />{t("common.openFolder")}</button>
  </header>

  {#if !shots}
    <div class="grid">{#each [0, 1, 2, 3, 4, 5] as i (i)}<span class="skeleton tile"></span>{/each}</div>
  {:else if shots.length === 0}
    <div class="empty">
      <span class="eicon"><Camera size={22} /></span>
      <div class="etitle">{t("profiles.shots.emptyTitle")}</div>
      <p class="caption">{t("profiles.shots.emptyLead")}</p>
    </div>
  {:else}
    {#each groups as g (g.key)}
      <section>
        <h3 class="month">{month(g.at)} <span class="caption num">{g.shots.length}</span></h3>
        <div class="grid">
          {#each g.shots as s (s.file)}
            <button class="tile" onclick={() => (open = s.file)} aria-label={t("profiles.shots.openOne", { time: formatDateTime(s.takenAt) })}>
              <img use:lazy={s} alt="" draggable="false" />
              <span class="when">{formatDateTime(s.takenAt)}</span>
            </button>
          {/each}
        </div>
      </section>
    {/each}
  {/if}
</div>

<dialog
  bind:this={viewer}
  class="modal viewer"
  aria-label={t("profiles.shots.title")}
  {onkeydown}
  oncancel={(e) => {
    e.preventDefault();
    open = null;
  }}
  onclick={(e) => {
    if (e.target === viewer) open = null;
  }}
>
  {#if current}
    <div class="vhead">
      <div class="vmeta">
        <div class="vtitle">{formatDateTime(current.takenAt)}</div>
        <div class="caption num truncate-1">{index + 1} / {flat.length}{current.width ? ` · ${current.width}×${current.height}` : ""} · {formatBytes(current.sizeBytes)}</div>
      </div>
      <button class="btn btn-secondary btn-sm" disabled={busy} onclick={() => copy(current)}>
        {#if copied}<Check size={15} />{t("common.copied")}{:else}<Copy size={15} />{t("common.copy")}{/if}
      </button>
      <button class="btn btn-secondary btn-sm" onclick={() => api.screenshotReveal(current.profileId, current.file).catch((e) => app.fail(e))}><FolderSearch size={15} />{t("profiles.shots.reveal")}</button>
      <button class="icon-btn danger" disabled={busy} onclick={() => remove(current)} title={t("common.delete")} aria-label={t("common.delete")}><Trash2 size={16} /></button>
      <button class="icon-btn" onclick={() => (open = null)} aria-label={t("common.close")}><X size={18} /></button>
    </div>
    <div class="stage">
      {#if failed === current.file}
        <p class="caption">{t("profiles.shots.broken")}</p>
      {:else if big}
        <img src={big.url} class:stale={big.file !== current.file} alt="" draggable="false" />
      {:else}
        <span class="skeleton fill"></span>
      {/if}
      {#if index > 0}<button class="nav prev" onclick={() => step(-1)} aria-label={t("profiles.shots.prev")}><ChevronLeft size={22} /></button>{/if}
      {#if index < flat.length - 1}<button class="nav next" onclick={() => step(1)} aria-label={t("profiles.shots.next")}><ChevronRight size={22} /></button>{/if}
    </div>
  {/if}
</dialog>

<style>
  .shots {
    display: flex;
    flex-direction: column;
    gap: 20px;
    height: 100%;
    padding: 2px 4px 20px 2px;
    overflow-y: auto;
  }
  header {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 16px;
  }
  header .caption {
    margin: 2px 0 0;
  }
  header .btn {
    flex-shrink: 0;
  }
  .month {
    margin: 0 0 10px;
    font-size: 14px;
    font-weight: 600;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(210px, 1fr));
    gap: 12px;
  }
  .tile {
    position: relative;
    display: block;
    aspect-ratio: 16 / 9;
    padding: 0;
    overflow: hidden;
    border: 0;
    border-radius: var(--r-card);
    background: var(--surface-2);
    box-shadow: var(--rim);
    color: var(--on-art);
    font: inherit;
    cursor: pointer;
  }
  .tile img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    opacity: 0;
    transition:
      opacity 260ms var(--ease),
      transform 450ms var(--ease);
  }
  .tile img:global(.in) {
    opacity: 1;
  }
  .tile:hover img {
    transform: scale(1.03);
  }
  .tile:focus-visible {
    outline: 2px solid var(--acc);
    outline-offset: 3px;
  }
  .when {
    position: absolute;
    inset: auto 0 0;
    padding: 22px 12px 9px;
    background: linear-gradient(transparent, rgba(var(--art-shade), 0.72));
    font-size: 12px;
    text-align: left;
    opacity: 0;
    transition: opacity var(--dur) var(--ease);
  }
  .tile:hover .when,
  .tile:focus-visible .when {
    opacity: 1;
  }
  .empty {
    display: grid;
    flex: 1;
    place-content: center;
    justify-items: center;
    gap: 6px;
    text-align: center;
  }
  .eicon {
    color: var(--dust);
  }
  .etitle {
    font-weight: 600;
  }
  .empty .caption {
    max-width: 380px;
    margin: 0;
  }
  dialog.viewer {
    width: min(1180px, calc(100vw - 48px));
    overflow: hidden;
  }
  .vhead {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 12px 12px 12px 18px;
  }
  .vmeta {
    flex: 1;
    min-width: 0;
  }
  .vtitle {
    font-weight: 600;
  }
  .stage {
    position: relative;
    display: grid;
    place-items: center;
    height: min(calc(100vh - 150px), 640px);
    background: var(--night);
  }
  .stage img {
    max-width: 100%;
    max-height: min(calc(100vh - 150px), 640px);
    object-fit: contain;
    transition: opacity var(--dur) var(--ease);
  }
  .stage img.stale {
    opacity: 0.4;
  }
  .fill {
    width: 100%;
    height: 100%;
  }
  .nav {
    position: absolute;
    top: 50%;
    display: grid;
    width: 44px;
    height: 44px;
    margin-top: -22px;
    place-items: center;
    border: 0;
    border-radius: var(--r-control);
    background: rgba(var(--art-shade), 0.55);
    color: var(--on-art);
    cursor: pointer;
  }
  .nav:hover {
    background: rgba(var(--art-shade), 0.78);
  }
  .nav:focus-visible {
    outline: 2px solid var(--acc);
    outline-offset: 2px;
  }
  .prev {
    left: 14px;
  }
  .next {
    right: 14px;
  }
</style>
