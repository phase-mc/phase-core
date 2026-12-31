<script lang="ts">
  import { ArrowLeft, Ellipsis, FolderOpen, Plus } from "@lucide/svelte";
  import ProfileArt from "../../components/ProfileArt.svelte";
  import ProfileIcon from "../../components/ProfileIcon.svelte";
  import Popover from "../../components/ui/Popover.svelte";
  import Segmented from "../../components/ui/Segmented.svelte";
  import type { ContentKind, Profile } from "../../lib/api";
  import { formatAgo } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { app, type ProfileTab } from "../../lib/stores/app.svelte";
  import { openProfileFolder } from "./actions";
  import ContentList from "./ContentList.svelte";
  import Overview from "./Overview.svelte";
  import ProfileConfigs from "./ProfileConfigs.svelte";
  import PlayButton from "./PlayButton.svelte";
  import ProfileActionsMenu from "./ProfileActionsMenu.svelte";
  import ProfileLogs from "./ProfileLogs.svelte";
  import ProfileClips from "./ProfileClips.svelte";
  import ProfileServers from "./ProfileServers.svelte";
  import ProfileShots from "./ProfileShots.svelte";
  import ProfileSettings from "./ProfileSettings.svelte";
  import ProfileWorlds from "./ProfileWorlds.svelte";

  let { profile }: { profile: Profile } = $props();

  let menuPop: Popover;

  const TABS: ProfileTab[] = ["overview", "mods", "resourcepacks", "shaders", "worlds", "shots", "configs", "logs", "settings"];
  const tabs = $derived(TABS.map((v) => ({ value: v, label: tk(`profiles.tabs.${v}`) })));
  const kindOf: Partial<Record<ProfileTab, ContentKind>> = { mods: "mod", resourcepacks: "resourcepack", shaders: "shader" };
  const isActive = $derived(profile.id === app.profiles.activeId);
  const running = $derived(app.game.phase !== "idle" && app.game.profileId === profile.id);
</script>

<section class="detail">
  <div class="crumbs">
    <button class="btn btn-ghost btn-sm back" onclick={() => (app.profileOpen = null)}><ArrowLeft size={16} />{t("profiles.back")}</button>
  </div>

  <header class="hero">
    <ProfileArt hue={profile.hue} />
    <div class="hero-in on-art">
      <span class="hicon"><ProfileIcon name={profile.name} hue={profile.hue} size={64} /></span>
      <div class="htitle">
        <div class="tline">
          <h1 class="page-title truncate-1">{profile.name}</h1>
          {#if running}
            <span class="badge badge-ok">{t("profiles.runningBadge")}</span>
          {:else if isActive}
            <span class="badge">{t("profiles.activeBadge")}</span>
          {/if}
        </div>
        <div class="chips">
          <span class="chip mono">{profile.mcVersion} · Fabric{profile.loaderVersion ? ` ${profile.loaderVersion}` : ""}</span>
          <span class="chip">{profile.core ? tk(`presets.${profile.fpsPreset}`) : t("profiles.noCore")}</span>
          {#if profile.pack}<span class="chip truncate-1">{t("profiles.fromPack")} · {profile.pack.name}</span>{/if}
          <span class="chip">{profile.lastPlayedAt ? t("profiles.stats.lastPlayed", { time: formatAgo(profile.lastPlayedAt) }) : t("profiles.stats.never")}</span>
        </div>
      </div>
      <div class="hactions">
        <button class="btn btn-accent add" onclick={() => app.openMods(profile.id, kindOf[app.profileTab] ?? "mod", "search")}>
          <Plus size={16} />{t("profiles.addContent")}
        </button>
        <PlayButton {profile} />
        <button class="icon-btn" onclick={() => openProfileFolder(profile.id)} title={t("profiles.actions.folder")} aria-label={t("profiles.actions.folder")}>
          <FolderOpen size={18} />
        </button>
        <button class="icon-btn" onclick={(e) => menuPop.toggle(e.currentTarget)} title={t("common.more")} aria-label={t("common.more")} aria-haspopup="true" aria-expanded="false">
          <Ellipsis size={18} />
        </button>
      </div>
    </div>
  </header>

  <div class="tabs">
    <Segmented options={tabs} value={app.profileTab} onchange={(v) => (app.profileTab = v)} label={profile.name} />
  </div>

  <div class="body">
    {#key app.profileTab}
      <div class="tab page-in">
        {#if app.profileTab === "overview"}
          <Overview {profile} />
        {:else if app.profileTab === "worlds"}
          {#if app.worldsView === "servers"}<ProfileServers {profile} />{:else}<ProfileWorlds {profile} />{/if}
        {:else if app.profileTab === "shots"}
          {#if app.mediaView === "clips"}<ProfileClips {profile} />{:else}<ProfileShots {profile} />{/if}
        {:else if app.profileTab === "configs"}
          <ProfileConfigs {profile} />
        {:else if app.profileTab === "logs"}
          <ProfileLogs {profile} />
        {:else if app.profileTab === "settings"}
          <ProfileSettings {profile} />
        {:else}
          <ContentList {profile} kind={kindOf[app.profileTab] ?? "mod"} />
        {/if}
      </div>
    {/key}
  </div>
</section>

<Popover bind:this={menuPop} placement="bottom-end" width={230}>
  {#snippet children(close)}
    <ProfileActionsMenu {profile} {close} />
  {/snippet}
</Popover>

<style>
  .detail {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-height: 0;
    padding: clamp(16px, 3vh, 28px) var(--gutter) 20px;
  }
  .crumbs {
    display: flex;
    padding-bottom: 8px;
  }
  .back {
    margin-left: -10px;
    gap: 6px;
  }
  .hero {
    position: relative;
    flex-shrink: 0;
    overflow: hidden;
    border-radius: var(--r-card);
    box-shadow: var(--rim);
  }
  .hero::after {
    content: "";
    position: absolute;
    inset: 0;
    background: linear-gradient(90deg, rgba(var(--art-shade), 0.84) 0%, rgba(var(--art-shade), 0.56) 55%, rgba(var(--art-shade), 0.22) 100%);
  }
  .hero-in {
    position: relative;
    z-index: 1;
    display: flex;
    align-items: center;
    gap: 18px;
    padding: 18px 20px;
  }
  .hicon {
    display: grid;
    flex-shrink: 0;
  }
  .htitle {
    flex: 1;
    min-width: 0;
  }
  .tline {
    display: flex;
    align-items: center;
    gap: 10px;
    min-width: 0;
  }
  .chips {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    margin-top: 8px;
  }
  .chips .chip {
    max-width: 280px;
    background: rgba(var(--art-shade), 0.45);
  }
  .hactions {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 8px;
  }
  .add {
    height: 46px;
  }
  .tabs {
    padding: 16px 0 14px;
  }
  .body {
    position: relative;
    flex: 1;
    min-height: 0;
  }
  .tab {
    position: absolute;
    inset: 0;
    display: flex;
    flex-direction: column;
    min-height: 0;
  }
  @media (max-width: 1180px) {
    .hero-in {
      flex-wrap: wrap;
    }
    .hactions {
      width: 100%;
      justify-content: flex-end;
    }
  }
</style>
