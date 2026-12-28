<script lang="ts">
  // Другая версия Minecraft для готового профиля: сначала показываем, что станет с каждым модом, потом меняем.
  import { TriangleAlert } from "@lucide/svelte";
  import { api, type GameVersion, type VersionChangeItem } from "../lib/api";
  import { t } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";
  import { isOlder, suggestedVersion } from "../lib/versions";
  import VersionPicker from "./VersionPicker.svelte";

  let el: HTMLDialogElement;
  let version = $state("");
  let versions = $state<GameVersion[]>([]);
  let mods = $state<VersionChangeItem[] | null>(null);
  let unpinned = $state<string[]>([]);
  let error = $state<string | null>(null);
  let working = $state(false);
  let asked = 0;

  const profile = $derived(app.versionProfile ? app.profileById(app.versionProfile) : undefined);
  const same = $derived(!profile || version === profile.mcVersion);
  const count = (r: VersionChangeItem["result"]) => mods?.filter((m) => m.result === r).length ?? 0;
  const off = $derived(mods?.filter((m) => m.result === "disable") ?? []);
  const noMod = $derived(versions.find((v) => v.id === version)?.phaseMod === false);
  const pct = $derived(app.versionProgress && app.versionProgress.total > 0 ? app.versionProgress.current / app.versionProgress.total : 0);

  $effect(() => {
    if (profile && !el.open) {
      version = profile.mcVersion;
      error = null;
      mods = null;
      const from = profile.mcVersion;
      void api
        .listGameVersions()
        .then((list) => {
          versions = list;
          if (version === from) version = suggestedVersion(list);
        })
        .catch(() => {});
      el.showModal();
    } else if (!profile && el?.open) el.close();
  });

  $effect(() => {
    if (profile && !same) void check(profile.id, version);
  });

  async function check(id: string, v: string) {
    const n = ++asked;
    mods = null;
    error = null;
    try {
      const r = await api.profileVersionCheck(id, v);
      if (n !== asked) return;
      mods = r.mods;
      unpinned = r.unpinned;
    } catch (e) {
      if (n === asked) error = errorText(e);
    }
  }

  function close() {
    if (!working) app.versionProfile = null;
  }

  async function submit(e: SubmitEvent) {
    e.preventDefault();
    if (!profile || same || !mods || working) return;
    working = true;
    error = null;
    try {
      const r = await api.profileSetVersion(profile.id, version);
      app.profiles = r.profiles;
      app.overviewVersion++;
      app.versionProfile = null;
      app.toast("ok", t("profiles.change.done", { v: version }));
    } catch (er) {
      error = errorText(er);
    } finally {
      working = false;
      app.versionProgress = null;
    }
  }
</script>

<dialog
  bind:this={el}
  class="modal cv"
  aria-labelledby="cv-title"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el) close();
  }}
>
  {#if profile}
    <form class="body" onsubmit={submit}>
      <h2 class="title" id="cv-title">{t("profiles.change.title")}</h2>
      <p class="text">{t("profiles.change.lead", { v: profile.mcVersion })}</p>
      <div class="lbl" id="cv-version">{t("profiles.change.to")}</div>
      <VersionPicker bind:value={version} disabled={working} labelledby="cv-version" />
      {#if noMod && !same}<p class="caption vnote">{t("profiles.wizard.versionNoMod", { v: version })}</p>{/if}

      <div class="plan" aria-live="polite">
        {#if error}
          <div class="field-error">{error}</div>
          {#if !mods}<button type="button" class="btn btn-secondary btn-sm" onclick={() => check(profile.id, version)}>{t("common.retry")}</button>{/if}
        {:else if same}
          <p class="caption">{t("profiles.change.same")}</p>
        {:else if !mods}
          <span class="skeleton sk"></span>
          <p class="caption">{t("profiles.change.checking")}</p>
        {:else if !mods.length}
          <p class="caption">{t("profiles.change.noMods")}</p>
        {:else}
          <dl class="sum">
            <div><dt>{t("profiles.change.update")}</dt><dd class="num">{count("update")}</dd></div>
            <div><dt>{t("profiles.change.keep")}</dt><dd class="num">{count("keep")}</dd></div>
            <div><dt>{t("profiles.change.disable")}</dt><dd class="num">{off.length}</dd></div>
          </dl>
          {#if off.length}
            <p class="caption offt">{t("profiles.change.offList", { v: version })}</p>
            <ul class="files">
              {#each off as m (m.file)}<li class="truncate-1">{m.name}</li>{/each}
            </ul>
          {/if}
          {#if unpinned.length}<p class="caption offt">{t("profiles.change.unpinned", { list: unpinned.join(", ") })}</p>{/if}
        {/if}
      </div>

      {#if !same && isOlder(version, profile.mcVersion)}
        <p class="warn"><TriangleAlert size={16} />{t("profiles.change.older")}</p>
      {/if}
      {#if !same}
        <p class="caption worlds">{app.settings.backupWorlds ? t("profiles.change.worlds") : t("profiles.change.worldsOff")}</p>
      {/if}

      {#if working}
        <div class="progress bar"><span style:transform="scaleX({Math.max(0.03, pct)})"></span></div>
      {/if}
      <div class="actions">
        <button type="button" class="btn btn-ghost" disabled={working} onclick={close}>{t("common.cancel")}</button>
        <button type="submit" class="btn btn-primary" disabled={working || same || !mods || app.busy}>
          {working ? t("profiles.change.working") : same ? t("profiles.change.go") : t("profiles.change.goTo", { v: version })}
        </button>
      </div>
    </form>
  {/if}
</dialog>

<style>
  .cv {
    width: min(500px, calc(100vw - 48px));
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
  .lbl {
    margin: 0 0 8px;
    color: var(--dust);
    font-size: 13px;
    font-weight: 500;
  }
  .caption {
    margin: 0;
    line-height: 1.5;
  }
  .vnote {
    margin-top: 8px;
  }
  .plan {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
    min-height: 64px;
    margin: 16px 0;
  }
  .sk {
    width: 100%;
    height: 34px;
  }
  .sum {
    display: flex;
    gap: 28px;
    margin: 0;
  }
  .sum dt {
    color: var(--dust);
    font-size: 13px;
  }
  .sum dd {
    margin: 2px 0 0;
    font-size: 22px;
    font-weight: 600;
  }
  .offt {
    margin-top: 6px;
  }
  .files {
    width: 100%;
    max-height: 132px;
    margin: 0;
    padding: 6px 14px;
    overflow-y: auto;
    border-radius: var(--r-control);
    background: var(--fill-1);
    font-size: 13.5px;
    line-height: 1.9;
    list-style: none;
  }
  .warn {
    display: flex;
    gap: 10px;
    margin: 0;
    color: var(--acc-text);
    font-size: 13.5px;
    line-height: 1.5;
  }
  .warn :global(svg) {
    flex-shrink: 0;
    margin-top: 2px;
  }
  .worlds {
    margin-top: 8px;
  }
  .bar {
    margin-top: 16px;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 20px;
  }
</style>
