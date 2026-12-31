<script lang="ts">
  import { ChartColumn, FolderOpen, Gauge, Image, MemoryStick, Package, Plus, ScrollText, SlidersHorizontal, Sparkles } from "@lucide/svelte";
  import CulpritCard from "../../components/CulpritCard.svelte";
  import ModCheckCard from "../../components/ModCheckCard.svelte";
  import { api, type Profile, type ProfileOverview } from "../../lib/api";
  import { formatBytes, formatDuration, formatGb, formatNumber } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";
  import { notInPreset } from "./core";

  let { profile }: { profile: Profile } = $props();

  let data = $state<ProfileOverview | null>(null);
  let error = $state<string | null>(null);

  $effect(() => {
    const id = profile.id;
    void app.overviewVersion;
    void profile.fpsPreset;
    void profile.core;
    void profile.ramMb;
    let alive = true;
    error = null;
    api
      .profileOverview(id)
      .then((d) => alive && (data = d))
      .catch((e) => alive && (error = errorText(e)));
    return () => {
      alive = false;
    };
  });

  const stats = $derived(
    data
      ? [
          { icon: Package, value: formatNumber(data.mods), label: t("profiles.stats.mods"), tab: "mods" as const },
          { icon: Image, value: formatNumber(data.resourcepacks), label: t("profiles.stats.resourcepacks"), tab: "resourcepacks" as const },
          { icon: Sparkles, value: formatNumber(data.shaders), label: t("profiles.stats.shaders"), tab: "shaders" as const },
        ]
      : [],
  );

  const coreState = (s: string) =>
    s === "installed" ? "profiles.core.installed" : s === "missing" ? "profiles.core.missing" : s === "disabled" ? "profiles.core.disabled" : "profiles.core.unavailable";
</script>

<div class="ov">
  {#if error}
    <div class="card card-pad err">{error}</div>
  {/if}

  <CulpritCard {profile} />
  <ModCheckCard {profile} />

  <div class="stats">
    {#if data}
      {#each stats as s (s.label)}
        <button class="card card-hover stat" onclick={() => (app.profileTab = s.tab)}>
          <span class="sicon"><s.icon size={18} /></span>
          <span class="sval num">{s.value}</span>
          <span class="slabel">{s.label}</span>
        </button>
      {/each}
      <button class="card card-hover stat" onclick={() => (app.profileTab = "settings")}>
        <span class="sicon"><MemoryStick size={18} /></span>
        <span class="sval num">{formatGb(data.ramMb)}</span>
        <span class="slabel">{t("profiles.stats.memory")}</span>
      </button>
    {:else}
      {#each [0, 1, 2, 3] as i (i)}<div class="card stat"><span class="skeleton sk-a"></span><span class="skeleton sk-b"></span></div>{/each}
    {/if}
  </div>

  <div class="meta caption">
    <button class="link" onclick={() => app.openPlaytime(profile.id)} title={t("playtime.title")}><ChartColumn size={14} />{t("profiles.stats.playtime", { time: formatDuration(profile.playtimeSec) })}</button>
    {#if data}<span>·</span><span>{t("profiles.stats.size", { size: formatBytes(data.sizeBytes) })}</span>{/if}
    <span>·</span><span class="mono truncate-1 dir">{profile.gameDir}</span>
  </div>

  <h3 class="section-title sec">{t("profiles.actions.title")}</h3>
  <div class="actions">
    <button class="card card-hover act" onclick={() => api.openFolder("game", profile.id).catch((e) => app.fail(e))}>
      <span class="aicon"><FolderOpen size={18} /></span>
      <span class="atext"><span>{t("profiles.actions.folder")}</span><span class="caption">{t("profiles.actions.folderD")}</span></span>
    </button>
    <button class="card card-hover act" onclick={() => (app.profileTab = "logs")}>
      <span class="aicon"><ScrollText size={18} /></span>
      <span class="atext"><span>{t("profiles.actions.logs")}</span><span class="caption">{t("profiles.actions.logsD")}</span></span>
    </button>
    <button class="card card-hover act" onclick={() => app.openMods(profile.id, "mod")}>
      <span class="aicon"><Plus size={18} /></span>
      <span class="atext"><span>{t("profiles.actions.mods")}</span><span class="caption">{t("profiles.actions.modsD")}</span></span>
    </button>
    <button class="card card-hover act" onclick={() => (app.profileTab = "settings")}>
      <span class="aicon"><SlidersHorizontal size={18} /></span>
      <span class="atext"><span>{t("profiles.actions.memory")}</span><span class="caption">{t("profiles.actions.memoryD")}</span></span>
    </button>
  </div>

  {#if profile.core}
    <div class="card core">
      <div class="core-head">
        <div>
          <h3 class="section-title">{t("profiles.core.title")}</h3>
          <p class="caption">{t("profiles.core.lead")}</p>
        </div>
        <span class="chip">{tk(`presets.${profile.fpsPreset}`)}</span>
      </div>
      <div class="core-list">
        {#if data}
          {#each data.core as c (c.slug)}
            <div class="crow">
              <span
                class="dot"
                class:dot-ok={c.state === "installed"}
                class:dot-warn={c.state === "unavailable"}
                class:dot-acc={c.state === "missing" && !notInPreset(c, profile.fpsPreset)}
              ></span>
              <span class="cname truncate-1">{c.name}</span>
              <span class="cstate truncate-1">
                {#if c.state === "installed" && c.version}
                  <span class="mono">{c.version}</span>
                {:else if notInPreset(c, profile.fpsPreset)}
                  {t("profiles.core.onlyShaders")}
                {:else}
                  {tk(coreState(c.state))}
                {/if}
              </span>
            </div>
          {/each}
        {:else}
          {#each Array.from({ length: 8 }) as _, i (i)}<div class="crow"><span class="skeleton sk-row"></span></div>{/each}
        {/if}
      </div>
    </div>
  {:else}
    <div class="card core off">
      <span class="aicon"><Gauge size={18} /></span>
      <div class="grow">
        <h3 class="section-title">{t("profiles.core.offTitle")}</h3>
        <p class="caption">{t("profiles.core.offD")}</p>
      </div>
      <button class="btn btn-secondary btn-sm" disabled={app.busy} onclick={() => app.profileAction(() => api.profileSetCore(profile.id, true))}>
        {t("profiles.core.enable")}
      </button>
    </div>
  {/if}
</div>

<style>
  .ov {
    display: flex;
    flex-direction: column;
    gap: 14px;
    min-height: 0;
    padding-right: 4px;
    overflow-y: auto;
  }
  .err {
    color: var(--danger-text);
  }
  .stats {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 12px;
  }
  .stat {
    display: grid;
    grid-template-columns: auto 1fr;
    align-items: center;
    gap: 2px 12px;
    min-height: 78px;
    padding: 12px 16px;
    color: inherit;
    text-align: left;
    cursor: pointer;
  }
  .sicon {
    display: grid;
    grid-row: span 2;
    place-items: center;
    width: 38px;
    height: 38px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .sval {
    font-variant-numeric: tabular-nums;
    font-size: 24px;
    font-weight: 600;
    letter-spacing: -0.02em;
    line-height: 1.1;
  }
  .slabel {
    color: var(--dust);
    font-size: 12.5px;
  }
  .sk-a {
    width: 60%;
    height: 22px;
  }
  .sk-b {
    width: 40%;
    height: 12px;
  }
  .meta {
    display: flex;
    gap: 6px;
    min-width: 0;
    padding: 0 2px;
  }
  .link {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    gap: 6px;
    padding: 0;
    border: 0;
    background: none;
    color: var(--dust);
    cursor: pointer;
    transition: color var(--dur) var(--ease);
  }
  .link:hover {
    color: var(--bone);
  }
  .dir {
    min-width: 0;
    font-size: 11.5px;
  }
  .sec {
    margin-top: 4px;
  }
  .actions {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
    gap: 10px;
  }
  .act {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 12px 14px;
    color: inherit;
    text-align: left;
    cursor: pointer;
  }
  .aicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-control);
    background: var(--fill-2);
    color: var(--bone);
  }
  .atext {
    display: flex;
    flex-direction: column;
    min-width: 0;
    font-size: 13.5px;
    font-weight: 600;
    line-height: 1.35;
  }
  .core {
    padding: 16px 18px 12px;
  }
  .core-head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 10px;
  }
  .core-head p {
    margin: 4px 0 0;
  }
  .core-list {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
    gap: 0 28px;
  }
  .core.off {
    display: flex;
    align-items: center;
    gap: 14px;
    padding: 16px 18px;
  }
  .core.off p {
    margin: 4px 0 0;
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .crow {
    display: flex;
    align-items: center;
    gap: 10px;
    min-width: 0;
    height: 36px;
    border-bottom: 1px solid var(--line);
  }
  .cname {
    flex: 1;
    font-size: 13.5px;
    font-weight: 500;
  }
  .cstate {
    max-width: 55%;
    color: var(--ash);
    font-size: 12px;
  }
  .cstate .mono {
    font-size: 11.5px;
  }
  .sk-row {
    width: 100%;
    height: 14px;
  }
</style>
