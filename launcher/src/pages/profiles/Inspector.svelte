<script lang="ts">
  // Лист-инспектор профиля 470px: обложка, 4 числа, вкладки страницы профиля, разбор краша,
  // обновления с Modrinth и «Играть в «…»».
  import { ChartColumn, FolderOpen, PanelsTopLeft, ScrollText, SlidersHorizontal, Square } from "@lucide/svelte";
  import CrashCard from "../../components/CrashCard.svelte";
  import ModCheckCard from "../../components/ModCheckCard.svelte";
  import ProfileArt from "../../components/ProfileArt.svelte";
  import Moon from "../../components/ui/Moon.svelte";
  import Segmented from "../../components/ui/Segmented.svelte";
  import { api, type ContentKind, type CrashInfo, type Profile, type ProfileOverview } from "../../lib/api";
  import { formatAgo, formatBytes, formatDuration, formatGb, formatNumber } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { overallPercent } from "../../lib/progress";
  import { profileShots } from "../../lib/shots";
  import { app, type ProfileTab } from "../../lib/stores/app.svelte";
  import { openProfileFolder } from "./actions";
  import ContentList from "./ContentList.svelte";
  import { coreSummary } from "./core";
  import ProfileLogs from "./ProfileLogs.svelte";
  import ProfileSettings from "./ProfileSettings.svelte";
  import UpdatesPanel from "./UpdatesPanel.svelte";

  let { profile, cover = null }: { profile: Profile; cover?: string | null } = $props();

  let data = $state<ProfileOverview | null>(null);
  let shots = $state<number | null>(null);
  let worlds = $state<number | null>(null);
  let crash = $state<CrashInfo | null>(null);
  let tab = $state<ProfileTab>("overview");

  const TABS: ProfileTab[] = ["overview", "mods", "resourcepacks", "shaders", "logs"];
  const tabs = $derived(TABS.map((v) => ({ value: v, label: tk(`profiles.tabs.${v}`) })));
  const kindOf: Partial<Record<ProfileTab, ContentKind>> = { mods: "mod", resourcepacks: "resourcepack", shaders: "shader" };

  const ov = $derived(data?.profileId === profile.id ? data : null);
  const core = $derived(coreSummary(profile, ov?.core ?? null));
  const mine = $derived(app.game.phase !== "idle" && app.game.profileId === profile.id);
  const percent = $derived(overallPercent(app.progress));
  const ring = "color-mix(in srgb, currentColor 40%, transparent)";

  $effect(() => {
    void profile.id;
    tab = "overview";
  });

  $effect(() => {
    const id = profile.id;
    void app.overviewVersion;
    void profile.fpsPreset;
    void profile.core;
    void profile.ramMb;
    let alive = true;
    api
      .profileOverview(id)
      .then((d) => alive && (data = d))
      .catch(() => alive && (data = null));
    return () => {
      alive = false;
    };
  });

  $effect(() => {
    const id = profile.id;
    void app.game.phase;
    let alive = true;
    shots = null;
    worlds = null;
    crash = null;
    profileShots(id).then((l) => alive && (shots = l.length));
    api
      .profileWorlds(id)
      .then((l) => alive && (worlds = l.length))
      .catch(() => alive && (worlds = 0));
    if (app.game.phase === "idle")
      api
        .profileCrash(id)
        .then((c) => alive && (crash = c))
        .catch(() => {});
    return () => {
      alive = false;
    };
  });

  const nums = $derived([
    { v: ov ? formatNumber(ov.mods) : "…", l: t("profiles.nums.mods") },
    { v: ov ? formatGb(ov.ramMb) : "…", l: t("profiles.nums.memory") },
    { v: shots === null ? "…" : shots >= 200 ? "200+" : formatNumber(shots), l: t("profiles.nums.shots") },
    { v: worlds === null ? "…" : formatNumber(worlds), l: t("profiles.nums.worlds") },
  ]);
</script>

<aside class="insp" aria-label={profile.name}>
  <div class="cover">
    {#if cover}
      <img src={cover} alt="" />
    {:else}
      <ProfileArt hue={profile.hue} />
    {/if}
    <div class="cshade"></div>
    <div class="ctext">
      <h2 class="iname truncate-1" title={profile.name}>{profile.name}</h2>
      <div class="imeta mono truncate-1">
        {profile.mcVersion} · Fabric{profile.loaderVersion ? ` ${profile.loaderVersion}` : ""} · {profile.core ? tk(`presets.${profile.fpsPreset}`) : t("profiles.noCore")}
      </div>
    </div>
  </div>

  <div class="nums">
    {#each nums as n (n.l)}
      <div><div class="nv mono num">{n.v}</div><div class="nl">{n.l}</div></div>
    {/each}
  </div>

  <div class="tabs">
    <Segmented size="sm" options={tabs} value={tab} onchange={(v) => (tab = v)} label={profile.name} />
  </div>

  <div class="ibody">
    {#key tab}
      <div class="tab page-in" class:fill={tab !== "overview"}>
        {#if tab === "overview"}
          {#if crash}
            <CrashCard profileId={profile.id} {crash} />
          {/if}
          <ModCheckCard {profile} />
          <UpdatesPanel {profile} />
          <dl class="facts">
            <div>
              <dt>{t("profiles.inspector.core")}</dt>
              <dd>
                <span class="dot" class:dot-ok={core.tone === "ok"} class:dot-warn={core.tone === "warn"} class:dot-acc={core.tone === "pending"}></span>
                <span class="truncate-1">{core.text}</span>
              </dd>
            </div>
            <div>
              <dt>{t("profiles.inspector.playtime")}</dt>
              <dd class="num">
                {formatDuration(profile.playtimeSec)}
                <button class="btn btn-ghost btn-sm byday" onclick={() => app.openPlaytime(profile.id)}><ChartColumn size={14} />{t("profiles.inspector.byDay")}</button>
              </dd>
            </div>
            <div>
              <dt>{t("profiles.inspector.lastPlayed")}</dt>
              <dd>{profile.lastPlayedAt ? formatAgo(profile.lastPlayedAt) : t("profiles.stats.never")}</dd>
            </div>
            <div><dt>{t("profiles.inspector.size")}</dt><dd class="num">{ov ? formatBytes(ov.sizeBytes) : "…"}</dd></div>
            {#if profile.pack}
              <div>
                <dt>{t("profiles.inspector.pack")}</dt>
                <dd><span class="truncate-1">{profile.pack.name}{profile.pack.version ? ` ${profile.pack.version}` : ""}</span></dd>
              </div>
            {/if}
          </dl>
          <button class="btn btn-ghost btn-sm openfull" onclick={() => app.openProfile(profile.id)}><PanelsTopLeft size={15} />{t("profiles.openFull")}</button>
        {:else if tab === "logs"}
          <ProfileLogs {profile} />
        {:else if tab === "settings"}
          <ProfileSettings {profile} />
        {:else}
          <ContentList {profile} kind={kindOf[tab] ?? "mod"} compact />
        {/if}
      </div>
    {/key}
  </div>

  <div class="ifoot">
    {#if mine && app.game.phase === "running"}
      <button class="btn btn-danger grow" onclick={() => app.stop()}><Square size={14} />{t("play.stopGame")}</button>
      <button class="btn btn-secondary sq" onclick={() => (app.logsOpen = true)} title={t("play.logs")} aria-label={t("play.logs")}><ScrollText size={18} /></button>
    {:else if mine}
      <button class="btn btn-primary grow loading" disabled>
        <Moon phase={percent / 100} size={18} radius={7.8} dark="transparent" {ring} ringWidth={1.3} lit="currentColor" duration={360} />
        <span class="num">{t("play.launching", { n: percent })}</span>
      </button>
      <button class="btn btn-danger sq" onclick={() => app.stop()} title={t("play.stop")} aria-label={t("play.stop")}><Square size={14} /></button>
    {:else}
      <button class="btn btn-primary grow" disabled={app.busy} onclick={() => app.playProfile(profile.id)}>
        <Moon phase={0.62} size={18} radius={7.8} dark="transparent" {ring} ringWidth={1.3} lit="currentColor" />
        <span class="truncate-1">{t("profiles.playIn", { name: profile.name })}</span>
      </button>
      <button class="btn btn-secondary sq" onclick={() => openProfileFolder(profile.id)} title={t("profiles.actions.folder")} aria-label={t("profiles.actions.folder")}>
        <FolderOpen size={18} />
      </button>
      <button
        class="btn btn-secondary sq"
        class:on={tab === "settings"}
        onclick={() => (tab = tab === "settings" ? "overview" : "settings")}
        title={t("profiles.settingsTab")}
        aria-label={t("profiles.settingsTab")}
        aria-pressed={tab === "settings"}
      >
        <SlidersHorizontal size={18} />
      </button>
    {/if}
  </div>
</aside>

<style>
  .insp {
    position: absolute;
    top: 0;
    right: 0;
    bottom: 0;
    display: flex;
    flex-direction: column;
    width: 470px;
    background: var(--surface-1);
    box-shadow: inset 1px 0 0 var(--line);
  }
  .cover {
    position: relative;
    flex-shrink: 0;
    height: clamp(150px, 24vh, 220px);
    overflow: hidden;
  }
  .cover img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .cshade {
    position: absolute;
    inset: 0;
    background: linear-gradient(0deg, var(--surface-1) 0%, color-mix(in srgb, var(--surface-1) 40%, transparent) 50%, transparent 100%);
  }
  .ctext {
    position: absolute;
    right: 28px;
    bottom: 18px;
    left: 28px;
  }
  .iname {
    margin: 0;
    font: 600 26px/1.2 var(--font-display);
    letter-spacing: -0.01em;
  }
  .imeta {
    margin-top: 6px;
    color: var(--dust);
    font-size: 12px;
  }
  .nums {
    display: grid;
    flex-shrink: 0;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 10px;
    padding: 6px 28px 0;
  }
  .nv {
    font-size: 18px;
    font-weight: 500;
  }
  .nl {
    margin-top: 2px;
    color: var(--ash);
    font-size: 12px;
  }
  .tabs {
    flex-shrink: 0;
    padding: clamp(14px, 2.4vh, 22px) 28px 0;
  }
  .ibody {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-height: 0;
    padding: 18px 28px 0;
    overflow-y: auto;
  }
  .tab {
    display: flex;
    flex-direction: column;
    gap: 16px;
    padding-bottom: 18px;
  }
  .tab.fill {
    flex: 1;
    min-height: 0;
  }
  .facts {
    display: flex;
    flex-direction: column;
    margin: 0;
  }
  .facts > div {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    min-height: 36px;
    border-top: 1px solid var(--line);
  }
  .byday {
    height: 28px;
    margin-right: -10px;
    padding: 0 10px;
    font-size: 12.5px;
  }
  dt {
    flex-shrink: 0;
    color: var(--ash);
    font-size: 12.5px;
  }
  dd {
    display: flex;
    align-items: center;
    gap: 7px;
    min-width: 0;
    margin: 0;
    font-size: 13px;
    font-weight: 500;
  }
  .openfull {
    align-self: flex-start;
    margin: -8px 0 0 -10px;
  }
  .ifoot {
    display: flex;
    flex-shrink: 0;
    gap: 10px;
    padding: 18px 28px 24px;
    box-shadow: inset 0 1px 0 var(--line);
  }
  .ifoot .btn {
    height: 48px;
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .sq {
    width: 48px;
    padding: 0;
  }
  .sq.on {
    background: var(--fill-3);
  }
  .loading:disabled {
    opacity: 1;
    cursor: progress;
  }
</style>
