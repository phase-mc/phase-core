<script lang="ts">
  import { ExternalLink, FolderOpen, HardDrive, Heart, Trash2 } from "@lucide/svelte";
  import { onMount } from "svelte";
  import Logo from "../../components/Logo.svelte";
  import { api } from "../../lib/api";
  import { formatBytes } from "../../lib/format";
  import { t } from "../../lib/i18n/index.svelte";
  import { app } from "../../lib/stores/app.svelte";

  let cache = $state<number | null>(null);
  let clearing = $state(false);

  const profile = $derived(app.activeProfile);

  onMount(() => {
    api
      .cacheInfo()
      .then((c) => (cache = c.bytes))
      .catch(() => (cache = 0));
    api
      .systemInfo()
      .then((s) => {
        app.system = s;
      })
      .catch(() => {});
  });

  async function clear() {
    clearing = true;
    try {
      cache = (await api.cacheClear()).bytes;
      app.toast("ok", t("settings.files.cleared"));
    } catch (e) {
      app.fail(e);
    } finally {
      clearing = false;
    }
  }
</script>

<div class="card rows">
  {#if profile}
    <div class="row">
      <span class="ricon"><FolderOpen size={17} /></span>
      <div class="grow">
        <div class="rtitle">{t("settings.files.gameDir")}</div>
        <div class="caption">{t("settings.files.gameDirD", { name: profile.name })}</div>
        <div class="path mono truncate-1 selectable" title={profile.gameDir}>{profile.gameDir}</div>
      </div>
      <button class="btn btn-secondary btn-sm" onclick={() => api.openFolder("game", profile.id).catch((e) => app.fail(e))}>{t("common.openFolder")}</button>
    </div>
  {/if}
  <div class="row">
    <span class="ricon"><HardDrive size={17} /></span>
    <div class="grow">
      <div class="rtitle">{t("settings.files.dataDir")}</div>
      <div class="caption">{t("settings.files.dataDirD")}</div>
      <div class="path mono truncate-1 selectable" title={app.system.dataDir}>{app.system.dataDir}</div>
    </div>
    <button class="btn btn-secondary btn-sm" onclick={() => api.openFolder("data", null).catch((e) => app.fail(e))}>{t("common.openFolder")}</button>
  </div>
  <div class="row">
    <span class="ricon"><Trash2 size={17} /></span>
    <div class="grow">
      <div class="rtitle">{t("settings.files.cache")}</div>
      <div class="caption num">{t("settings.files.cacheD", { size: cache === null ? "…" : formatBytes(cache) })}</div>
    </div>
    <button class="btn btn-secondary btn-sm" disabled={clearing || !cache || app.busy} onclick={clear}>{t("settings.files.clear")}</button>
  </div>
</div>

<div class="card about">
  <div class="brand">
    <Logo size={44} />
    <div>
      <div class="wm">PHASE <span class="core">CORE</span></div>
      <div class="caption">{t("settings.files.madeBy")}</div>
    </div>
  </div>
  <dl class="facts">
    <div><dt>{t("settings.files.version")}</dt><dd class="mono">{app.system.appVersion}</dd></div>
    <div><dt>{t("settings.files.minecraft")}</dt><dd class="mono">{profile?.mcVersion ?? "—"}</dd></div>
    <div><dt>{t("settings.files.loader")}</dt><dd class="mono">{profile?.loaderVersion ?? t("settings.files.notYet")}</dd></div>
    <div><dt>{t("settings.files.java")}</dt><dd class="mono">{app.system.javaVersion ?? t("settings.files.notYet")}</dd></div>
  </dl>
  <button class="btn btn-secondary btn-sm site" onclick={() => api.lanOpenSite().catch((e) => app.fail(e))}>
    {t("settings.files.site")}<ExternalLink size={14} />
  </button>
  {#if app.supportReady}
    <div class="support">
      <span class="caption">{t("settings.files.support")}</span>
      <button class="btn btn-secondary btn-sm" title={t("nav.supportHint")} onclick={() => api.supportOpen().catch((e) => app.fail(e))}>
        <Heart size={14} />{t("nav.support")}
      </button>
    </div>
  {/if}
</div>

<style>
  .rows {
    display: flex;
    flex-direction: column;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 14px;
    padding: 16px 20px;
    border-bottom: 1px solid var(--line);
  }
  .row:last-child {
    border-bottom: 0;
  }
  .ricon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-control);
    background: var(--fill-2);
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .rtitle {
    font-size: 14px;
    font-weight: 600;
  }
  .path {
    margin-top: 6px;
    color: var(--dust);
    font-size: 11.5px;
  }
  .about {
    display: flex;
    flex-direction: column;
    gap: 16px;
    padding: 20px;
    background:
      radial-gradient(360px 160px at 100% 0%, color-mix(in srgb, var(--acc) 10%, transparent), transparent 70%),
      var(--surface-1);
  }
  .brand {
    display: flex;
    align-items: center;
    gap: 14px;
  }
  .wm {
    font: 600 15px/1.3 var(--font-display);
    letter-spacing: 0.14em;
  }
  .wm .core {
    color: var(--ash);
    font-weight: 500;
  }
  .facts {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 10px;
    margin: 0;
  }
  .facts div {
    padding: 10px 12px;
    border: 1px solid var(--line);
    border-radius: var(--r-control);
    background: var(--fill-1);
  }
  dt {
    color: var(--ash);
    font-size: 12px;
  }
  dd {
    margin: 4px 0 0;
    overflow: hidden;
    font-size: 12.5px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .site {
    align-self: flex-start;
  }
  .support {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 14px;
    padding-top: 16px;
    border-top: 1px solid var(--line);
  }
</style>
