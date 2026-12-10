<script lang="ts">
  // «Профили»: сетка карточек с обложками из скриншотов профиля (нет снимков — луна) и лист-инспектор справа.
  // Плитка «Перетащите сюда .mrpack» — настоящий импорт модпака новым профилем.
  import { Download, Ellipsis, Plus } from "@lucide/svelte";
  import { onMount } from "svelte";
  import ProfileArt from "../../components/ProfileArt.svelte";
  import Popover from "../../components/ui/Popover.svelte";
  import { isTauri, onFileDrop, pickMrpack, type Profile } from "../../lib/api";
  import { formatAgo, formatDuration } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { coverOf } from "../../lib/shots";
  import { app } from "../../lib/stores/app.svelte";
  import { importMrpack } from "./actions";
  import Inspector from "./Inspector.svelte";
  import ProfileActionsMenu from "./ProfileActionsMenu.svelte";

  let menuPop: Popover;
  let menuFor = $state<Profile | null>(null);
  let covers = $state<Record<string, string | null>>({});
  let dragging = $state(false);
  let importing = $state(false);

  const selected = $derived(app.profileById(app.profilesSelected) ?? app.activeProfile);
  const pack = $derived(app.packProgress);
  const packPct = $derived(pack && pack.total > 0 ? Math.round((pack.current / pack.total) * 100) : 0);

  // Обложки грузятся один раз на профиль; после игры (новые снимки) — перечитываются, прежние видны до замены.
  let coversFor = -1;
  $effect(() => {
    const version = app.shotsVersion;
    const fresh = version !== coversFor;
    coversFor = version;
    for (const p of app.profiles.profiles) {
      if (!fresh && p.id in covers) continue;
      if (!(p.id in covers)) covers = { ...covers, [p.id]: null };
      void coverOf(p.id, 640).then((url) => (covers = { ...covers, [p.id]: url ?? covers[p.id] ?? null }));
    }
  });

  onMount(() => {
    let off: (() => void) | undefined;
    let alive = true;
    void onFileDrop((e) => {
      // Раздел живёт и скрытым: файл, брошенный на другой раздел, модпаком не становится.
      if (app.page !== "profiles" || app.profileOpen) {
        dragging = false;
        return;
      }
      if (e.kind === "over") dragging = true;
      else if (e.kind === "leave") dragging = false;
      else {
        dragging = false;
        const path = e.paths.find((p) => p.toLowerCase().endsWith(".mrpack")) ?? e.paths[0];
        if (path) void runImport(path);
      }
    }).then((u) => (alive ? (off = u) : u()));
    return () => {
      alive = false;
      off?.();
    };
  });

  async function runImport(path: string) {
    if (importing) return;
    importing = true;
    await importMrpack(path);
    importing = false;
  }

  async function pick() {
    if (!isTauri) {
      app.toast("info", t("common.previewOnly"));
      return;
    }
    const path = await pickMrpack(t("profiles.wizard.pickTitle"));
    if (path) await runImport(path);
  }

  // В браузерном предпросмотре путей файлов нет — честно говорим об этом.
  function htmlDrop(e: DragEvent) {
    e.preventDefault();
    dragging = false;
    if (!isTauri) app.toast("info", t("common.previewOnly"));
  }

  function openMenu(e: MouseEvent, p: Profile) {
    e.stopPropagation();
    menuFor = p;
    menuPop.toggle(e.currentTarget as HTMLElement);
  }

  function running(p: Profile) {
    return app.game.phase !== "idle" && app.game.profileId === p.id;
  }

  function metaOf(p: Profile) {
    const parts = [p.mcVersion, formatDuration(p.playtimeSec)];
    parts.push(p.lastPlayedAt ? formatAgo(p.lastPlayedAt) : t("profiles.stats.never"));
    return parts.join(" · ");
  }
</script>

<section class="prof">
  <div class="main">
    <header class="head">
      <div class="htext">
        <h1 class="ptitle">{t("profiles.title")}</h1>
        <p class="sub">{t("profiles.leadShots")}</p>
      </div>
      <button class="btn btn-secondary newbtn" onclick={() => (app.newProfileOpen = true)}><Plus size={16} />{t("profiles.newProfile")}</button>
    </header>

    <div class="grid">
      {#each app.profiles.profiles as p (p.id)}
        {@const sel = p.id === selected?.id}
        <div class="pc" class:on={sel}>
          <button
            class="hit"
            aria-pressed={sel}
            aria-label={p.name}
            title={t("profiles.openHint")}
            onclick={() => (app.profilesSelected = p.id)}
            ondblclick={() => app.openProfile(p.id)}
          ></button>
          <div class="cv">
            {#if covers[p.id]}
              <img class="cimg" src={covers[p.id]} alt="" />
            {:else}
              <ProfileArt hue={p.hue} />
            {/if}
            <span class="tag">{p.core ? t("profiles.coreTag", { preset: tk(`presets.${p.fpsPreset}`) }) : "Fabric"}</span>
            {#if running(p)}
              <span class="state badge badge-ok">{t("profiles.runningBadge")}</span>
            {:else if p.id === app.profiles.activeId}
              <span class="state badge">{t("profiles.activeBadge")}</span>
            {/if}
          </div>
          <div class="body">
            <div class="btext">
              <div class="name truncate-1">{p.name}</div>
              <div class="meta mono truncate-1">{metaOf(p)}</div>
            </div>
            <button class="icon-btn more" onclick={(e) => openMenu(e, p)} aria-label={t("common.more")} aria-haspopup="true" aria-expanded="false">
              <Ellipsis size={18} />
            </button>
          </div>
        </div>
      {/each}
      <button
        class="drop"
        class:over={dragging}
        disabled={importing}
        onclick={pick}
        ondragover={(e) => {
          e.preventDefault();
          dragging = true;
        }}
        ondragleave={() => (dragging = false)}
        ondrop={htmlDrop}
      >
        <Download size={22} />
        {#if importing}
          <span class="num">{pack ? `${tk(`profiles.wizard.stage.${pack.stage}`)} · ${packPct}%` : t("profiles.wizard.importing")}</span>
        {:else if dragging}
          <span>{t("profiles.dropRelease")}</span>
        {:else}
          <span>{t("profiles.dropTile")}</span>
          <span class="dsub">{t("profiles.dropTileD")}</span>
        {/if}
      </button>
    </div>
  </div>

  {#if selected}
    <Inspector profile={selected} cover={covers[selected.id] ?? null} />
  {/if}
</section>

<Popover bind:this={menuPop} placement="bottom-end" width={230}>
  {#snippet children(close)}
    {#if menuFor}
      <ProfileActionsMenu profile={menuFor} {close} showOpen />
    {/if}
  {/snippet}
</Popover>

<style>
  .prof {
    position: relative;
    flex: 1;
    min-height: 0;
    background: radial-gradient(900px 600px at 78% -10%, color-mix(in srgb, var(--acc) 7%, transparent), transparent 60%);
  }
  .main {
    position: absolute;
    top: 0;
    right: 470px;
    bottom: 0;
    left: 0;
    overflow-y: auto;
    padding: 40px clamp(28px, 4.4vw, 62px) 32px clamp(32px, 5vw, 72px);
  }
  .head {
    display: flex;
    align-items: flex-end;
    gap: 16px;
  }
  .htext {
    flex: 1;
    min-width: 0;
  }
  .ptitle {
    margin: 0;
    font: 600 clamp(28px, 2.4vw, 34px) / 1.15 var(--font-display);
    letter-spacing: -0.015em;
  }
  .sub {
    margin: 8px 0 0;
    color: var(--dust);
    font-size: 14.5px;
  }
  .newbtn {
    height: 42px;
    padding: 0 16px;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
    gap: 18px;
    margin-top: 28px;
  }
  .pc {
    position: relative;
    overflow: hidden;
    border-radius: var(--r-card);
    background: var(--surface-1);
    box-shadow: inset 0 0 0 1px var(--line);
    transition:
      transform 300ms var(--ease),
      box-shadow var(--dur) var(--ease);
  }
  .pc:hover {
    transform: translateY(-2px);
    box-shadow: inset 0 0 0 1px var(--line-strong);
  }
  .pc.on {
    box-shadow:
      inset 0 0 0 1.5px var(--acc),
      0 16px 40px -20px color-mix(in srgb, var(--acc) 55%, transparent);
  }
  .pc::after {
    content: "";
    position: absolute;
    inset: 0;
    z-index: 3;
    border-radius: inherit;
    box-shadow: inset 0 0 0 1.5px transparent;
    pointer-events: none;
  }
  .pc.on::after {
    box-shadow: inset 0 0 0 1.5px var(--acc);
  }
  .hit {
    position: absolute;
    inset: 0;
    z-index: 1;
    border: 0;
    border-radius: inherit;
    background: none;
    cursor: pointer;
  }
  .cv {
    position: relative;
    height: 150px;
    overflow: hidden;
    background: var(--surface-2);
  }
  .cimg {
    width: 100%;
    height: 100%;
    object-fit: cover;
    transition: transform var(--dur-zoom) var(--ease);
  }
  .pc:hover .cimg,
  .pc:hover .cv :global(.pa-z) {
    transform: scale(1.04);
  }
  .tag {
    position: absolute;
    top: 10px;
    left: 10px;
    padding: 4px 7px;
    border-radius: var(--r-chip);
    background: rgba(11, 11, 13, 0.66);
    backdrop-filter: blur(6px);
    color: #ede9e1;
    font: 600 10px var(--font-mono);
    letter-spacing: 0.06em;
    text-transform: uppercase;
  }
  .state {
    position: absolute;
    top: 10px;
    right: 10px;
  }
  .body {
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 13px 8px 15px 15px;
  }
  .btext {
    flex: 1;
    min-width: 0;
  }
  .name {
    font-size: 15.5px;
    font-weight: 600;
  }
  .meta {
    margin-top: 5px;
    color: var(--dust);
    font-size: 11.5px;
  }
  .more {
    position: relative;
    z-index: 2;
  }
  .drop {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    min-height: 206px;
    padding: 16px;
    border: 1px dashed var(--line-strong);
    border-radius: var(--r-card);
    background: none;
    color: var(--dust);
    font-size: 13.5px;
    text-align: center;
    cursor: pointer;
    transition:
      border-color var(--dur) var(--ease),
      background-color var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .drop:hover:enabled,
  .drop.over {
    border-color: var(--acc);
    background: var(--acc-tint);
    color: var(--bone);
  }
  .drop:disabled {
    cursor: progress;
  }
  .dsub {
    color: var(--ash);
    font-size: 12.5px;
  }
</style>
