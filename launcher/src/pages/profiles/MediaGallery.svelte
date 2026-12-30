<script lang="ts" generics="T extends MediaItem">
  // Галерея профиля: снимки или клипы по месяцам, просмотр крупно, папка, корзина.
  import { ChevronLeft, ChevronRight, FolderOpen, FolderSearch, Trash2, X } from "@lucide/svelte";
  import { tick, type Component, type Snippet } from "svelte";
  import Segmented from "../../components/ui/Segmented.svelte";
  import { api, type MediaItem } from "../../lib/api";
  import { formatBytes, formatDateTime } from "../../lib/format";
  import { i18n, t, tk } from "../../lib/i18n/index.svelte";
  import { groupShots, neighbour } from "../../lib/shotGroups";
  import { app } from "../../lib/stores/app.svelte";

  let {
    kind,
    profileId,
    items,
    lead,
    emptyIcon: EmptyIcon,
    open = $bindable(),
    busy = $bindable(),
    thumb,
    reveal,
    remove,
    removed,
    badge,
    tools,
    stage,
  }: {
    kind: "shots" | "clips";
    profileId: string;
    /** `null` — ещё читаются. */
    items: T[] | null;
    lead: string;
    emptyIcon: Component<{ size?: number }>;
    /** Файл, открытый крупно. */
    open: string | null;
    busy: boolean;
    /** Картинка плитки. */
    thumb: (item: T) => Promise<string>;
    reveal: (item: T) => Promise<void>;
    /** Убирает файл в корзину. */
    remove: (item: T) => Promise<void>;
    /** Файла больше нет: убрать его из `items`. */
    removed: (item: T) => void;
    /** Метка в углу плитки. */
    badge?: Snippet<[T]>;
    /** Кнопки просмотра перед «Показать в папке». */
    tools?: Snippet<[T]>;
    stage: Snippet<[T]>;
  } = $props();

  let viewer = $state<HTMLDialogElement | null>(null);

  const text = (key: string, vars?: Record<string, string | number>) => tk(`profiles.${kind}.${key}`, vars);
  const views = $derived((["shots", "clips"] as const).map((value) => ({ value, label: tk(`profiles.${value}.title`) })));
  const groups = $derived(groupShots(items ?? []));
  const flat = $derived(groups.flatMap((g) => g.shots));
  const index = $derived(flat.findIndex((s) => s.file === open));
  const current = $derived(index >= 0 ? flat[index] : null);

  $effect(() => {
    if (!viewer) return;
    if (current && !viewer.open) {
      viewer.showModal();
      // У плеера фокус на «Пуск»: иначе пробел нажал бы первую кнопку шапки.
      viewer.querySelector<HTMLElement>("[data-focus]")?.focus();
    } else if (!current && viewer.open) viewer.close();
  });

  // У крайнего файла стрелка исчезает вместе с фокусом, и клавиши перестали бы доходить до просмотра.
  $effect(() => {
    if (!current) return;
    void tick().then(() => {
      if (viewer?.open && document.activeElement === document.body) (viewer.querySelector<HTMLElement>("[data-focus]") ?? viewer).focus();
    });
  });

  /** Миниатюра грузится, только когда плитка подошла к видимой области. */
  function lazy(img: HTMLImageElement, item: T) {
    const io = new IntersectionObserver(
      ([e]) => {
        if (!e.isIntersecting) return;
        io.disconnect();
        thumb(item)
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
    else if (e.key === "Delete" && current) void ask(current);
    else return;
    e.preventDefault();
  }

  async function ask(item: T) {
    if (busy) return;
    const ok = await app.confirm({ title: text("deleteTitle"), body: text("deleteBody", { name: item.file }) });
    if (!ok) return;
    busy = true;
    try {
      await remove(item);
      // Сначала следующий файл, потом список: иначе просмотр на миг закроется и выйдет из полного экрана.
      if (open === item.file) open = neighbour(flat, item.file);
      removed(item);
    } catch (e) {
      app.fail(e);
    } finally {
      busy = false;
    }
  }
</script>

<div class="media">
  <header>
    <div>
      <Segmented size="sm" options={views} value={kind} onchange={(v) => (app.mediaView = v)} label={t("profiles.tabs.shots")} />
      <p class="caption">{lead}</p>
    </div>
    <button class="btn btn-secondary btn-sm" onclick={() => api.openFolder(kind === "clips" ? "clips" : "screenshots", profileId).catch((e) => app.fail(e))}><FolderOpen size={15} />{t("common.openFolder")}</button>
  </header>

  {#if !items}
    <div class="grid">{#each [0, 1, 2, 3, 4, 5] as i (i)}<span class="skeleton tile"></span>{/each}</div>
  {:else if items.length === 0}
    <div class="empty">
      <span class="eicon"><EmptyIcon size={22} /></span>
      <div class="etitle">{text("emptyTitle")}</div>
      <p class="caption">{text("emptyLead")}</p>
    </div>
  {:else}
    {#each groups as g (g.key)}
      <section>
        <h3 class="month">{month(g.at)} <span class="caption num">{g.shots.length}</span></h3>
        <div class="grid">
          {#each g.shots as s (s.file)}
            <button class="tile" onclick={() => (open = s.file)} aria-label={text("openOne", { time: formatDateTime(s.takenAt) })}>
              <img use:lazy={s} alt="" draggable="false" />
              <span class="when">{formatDateTime(s.takenAt)}</span>
              {#if badge}<span class="badge-at">{@render badge(s)}</span>{/if}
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
  tabindex="-1"
  aria-label={text("title")}
  {onkeydown}
  oncancel={(e) => {
    e.preventDefault();
    if (document.fullscreenElement) void document.exitFullscreen();
    else open = null;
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
      {@render tools?.(current)}
      <button class="btn btn-secondary btn-sm" onclick={() => reveal(current).catch((e) => app.fail(e))}><FolderSearch size={15} />{text("reveal")}</button>
      <button class="icon-btn danger" disabled={busy} onclick={() => ask(current)} title={t("common.delete")} aria-label={t("common.delete")}><Trash2 size={16} /></button>
      <button class="icon-btn" onclick={() => (open = null)} aria-label={t("common.close")}><X size={18} /></button>
    </div>
    <div class="stage">
      {@render stage(current)}
      {#if index > 0}<button class="nav prev" onclick={() => step(-1)} aria-label={text("prev")}><ChevronLeft size={22} /></button>{/if}
      {#if index < flat.length - 1}<button class="nav next" onclick={() => step(1)} aria-label={text("next")}><ChevronRight size={22} /></button>{/if}
    </div>
  {/if}
</dialog>

<style>
  .media {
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
  .badge-at {
    position: absolute;
    right: 8px;
    bottom: 8px;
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
    max-width: 420px;
    margin: 0;
  }
  dialog.viewer {
    outline: none;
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
