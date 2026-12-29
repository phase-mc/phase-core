<script lang="ts">
  // Мастер нового профиля: версия Minecraft и основа — пресет Phase, чистый Fabric или .mrpack.
  import { Check, FileArchive, Gauge, Package } from "@lucide/svelte";
  import { api, isTauri, pickMrpack, type GameVersion, type PackImportResult } from "../lib/api";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";
  import { nameError } from "../lib/validate";
  import { DEFAULT_VERSION, suggestedVersion } from "../lib/versions";
  import VersionPicker from "./VersionPicker.svelte";

  type Base = "phase" | "fabric" | "mrpack";

  let el: HTMLDialogElement;
  let input = $state<HTMLInputElement | null>(null);
  let base = $state<Base>("phase");
  let name = $state("");
  let file = $state<string | null>(null);
  let error = $state<string | null>(null);
  let working = $state(false);
  let version = $state(DEFAULT_VERSION);
  let versions = $state<GameVersion[]>([]);

  const fileName = $derived(file ? (file.split(/[\\/]/).pop() ?? file) : null);
  const noMod = $derived(versions.find((v) => v.id === version)?.phaseMod === false);
  const pack = $derived(app.packProgress);
  const packPct = $derived(pack && pack.total > 0 ? Math.round((pack.current / pack.total) * 100) : 0);

  const OPTIONS: { value: Base; icon: typeof Gauge; title: "profiles.wizard.phase" | "profiles.wizard.fabric" | "profiles.wizard.mrpack"; desc: "profiles.wizard.phaseD" | "profiles.wizard.fabricD" | "profiles.wizard.mrpackD" }[] = [
    { value: "phase", icon: Gauge, title: "profiles.wizard.phase", desc: "profiles.wizard.phaseD" },
    { value: "fabric", icon: Package, title: "profiles.wizard.fabric", desc: "profiles.wizard.fabricD" },
    { value: "mrpack", icon: FileArchive, title: "profiles.wizard.mrpack", desc: "profiles.wizard.mrpackD" },
  ];

  $effect(() => {
    if (app.newProfileOpen && !el.open) {
      base = "phase";
      name = "";
      file = null;
      error = null;
      const wanted = app.newProfileVersion;
      app.newProfileVersion = null;
      version = wanted ?? DEFAULT_VERSION;
      void api
        .listGameVersions()
        .then((list) => {
          versions = list;
          if (wanted ? !list.some((v) => v.id === version) : version === DEFAULT_VERSION) version = suggestedVersion(list);
        })
        .catch(() => {});
      el.showModal();
      requestAnimationFrame(() => input?.focus());
    } else if (!app.newProfileOpen && el?.open) el.close();
  });

  function close() {
    if (working) return;
    app.newProfileOpen = false;
  }

  async function pick() {
    if (!isTauri) {
      app.toast("info", t("common.previewOnly"));
      return;
    }
    const path = await pickMrpack(t("profiles.wizard.pickTitle"));
    if (path) {
      file = path;
      error = null;
    }
  }

  function done(id: string, skipped: string[] = []) {
    const p = app.profileById(id);
    app.profilesSelected = id;
    app.overviewVersion++;
    if (p) app.toast("ok", t("profiles.wizard.createdToast", { name: p.name }));
    if (skipped.length) app.toast("info", t("profiles.wizard.skippedToast", { n: skipped.length }));
    working = false;
    app.newProfileOpen = false;
  }

  async function submit(e: SubmitEvent) {
    e.preventDefault();
    if (working) return;
    const trimmed = name.trim();
    if (base !== "mrpack" || trimmed) {
      const err = nameError(trimmed);
      if (err) {
        error = t(err);
        input?.focus();
        return;
      }
    }
    if (base === "mrpack" && !file) {
      await pick();
      return;
    }
    working = true;
    error = null;
    try {
      if (base === "mrpack") {
        const res: PackImportResult = await api.profileImportMrpack(file!, trimmed || null);
        app.profiles = res.profiles;
        done(res.profileId, res.skipped);
      } else {
        app.profiles = await api.profileCreate(trimmed, base, version);
        done(app.profiles.activeId);
      }
    } catch (er) {
      error = errorText(er);
      working = false;
    } finally {
      app.packProgress = null;
    }
  }
</script>

<dialog
  bind:this={el}
  class="modal np"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el) close();
  }}
>
  {#if app.newProfileOpen}
    <form class="body" onsubmit={submit}>
      <h2 class="title">{t("profiles.wizard.title")}</h2>
      <p class="text">{t("profiles.wizard.lead")}</p>

      <div class="lbl" id="np-base">{t("profiles.wizard.base")}</div>
      <div class="opts" role="radiogroup" aria-labelledby="np-base">
        {#each OPTIONS as o (o.value)}
          <button
            type="button"
            class="opt"
            class:on={base === o.value}
            role="radio"
            aria-checked={base === o.value}
            disabled={working}
            onclick={() => {
              base = o.value;
              error = null;
            }}
          >
            <span class="oicon"><o.icon size={18} /></span>
            <span class="otext">
              <span class="otitle">
                {t(o.title)}
                {#if o.value === "phase"}<span class="badge badge-soft">{t("profiles.wizard.recommended")}</span>{/if}
              </span>
              <span class="caption">{t(o.desc)}</span>
            </span>
            <span class="radio">{#if base === o.value}<Check size={12} strokeWidth={3} />{/if}</span>
          </button>
        {/each}
      </div>

      {#if base === "mrpack"}
        <div class="filerow">
          <span class="fname" class:none={!fileName}>
            <FileArchive size={16} /><span class="truncate-1">{fileName ?? t("profiles.wizard.noFile")}</span>
          </span>
          <button type="button" class="btn btn-secondary btn-sm" disabled={working} onclick={pick}>
            {fileName ? t("profiles.wizard.pickAgain") : t("profiles.wizard.pick")}
          </button>
        </div>
      {/if}

      {#if base !== "mrpack"}
        <div class="lbl" id="np-version">{t("profiles.wizard.version")}</div>
        <div class="ver">
          <VersionPicker bind:value={version} disabled={working} labelledby="np-version" />
          {#if noMod}<p class="caption vnote">{t("profiles.wizard.versionNoMod", { v: version })}</p>{/if}
        </div>
      {/if}

      <label class="lbl" for="np-name">{t("profiles.profileName")}</label>
      <input
        id="np-name"
        class="field"
        bind:this={input}
        bind:value={name}
        maxlength={32}
        spellcheck="false"
        disabled={working}
        placeholder={base === "mrpack" ? t("profiles.wizard.namePack") : ""}
        aria-invalid={error ? "true" : "false"}
        oninput={() => (error = null)}
      />
      {#if error}<div class="field-error">{error}</div>{/if}

      {#if working && base === "mrpack"}
        <div class="prog" aria-live="polite">
          <div class="ptext">
            <span>{pack ? tk(`profiles.wizard.stage.${pack.stage}`) : t("profiles.wizard.importing")}</span>
            {#if pack && pack.total > 1}<span class="num caption">{t("play.progressOf", { current: pack.current, total: pack.total })}</span>{/if}
          </div>
          <div class="progress"><span style:transform="scaleX({Math.max(0.03, packPct / 100)})"></span></div>
        </div>
      {/if}

      <div class="actions">
        <button type="button" class="btn btn-ghost" disabled={working} onclick={close}>{t("common.cancel")}</button>
        <button type="submit" class="btn btn-primary" disabled={working}>
          {base === "mrpack" ? t("profiles.wizard.import") : t("profiles.wizard.create")}
        </button>
      </div>
    </form>
  {/if}
</dialog>

<style>
  .np {
    width: min(560px, calc(100vw - 48px));
  }
  .body {
    display: flex;
    flex-direction: column;
    padding: 24px 24px 20px;
  }
  .title {
    font-family: var(--font-display);
    margin: 0 0 6px;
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
  .opts {
    display: flex;
    flex-direction: column;
    gap: 8px;
    margin-bottom: 16px;
  }
  .opt {
    display: flex;
    align-items: center;
    gap: 14px;
    padding: 10px 14px;
    border: 1px solid var(--line);
    border-radius: var(--r-card);
    background: var(--fill-1);
    color: inherit;
    text-align: left;
    cursor: pointer;
    transition:
      border-color var(--dur) var(--ease),
      background-color var(--dur) var(--ease);
  }
  .opt:hover:not(:disabled) {
    border-color: var(--line-strong);
    background: var(--fill-2);
  }
  .opt.on {
    border-color: transparent;
    background: color-mix(in srgb, var(--acc) 6%, transparent);
    box-shadow: var(--selected);
  }
  .opt:disabled {
    cursor: default;
  }
  .oicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 38px;
    height: 38px;
    border-radius: var(--r-control);
    background: var(--fill-2);
    color: var(--bone);
  }
  .opt.on .oicon {
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .otext {
    display: flex;
    flex: 1;
    flex-direction: column;
    gap: 2px;
    min-width: 0;
  }
  .otitle {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 14px;
    font-weight: 600;
  }
  .radio {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 18px;
    height: 18px;
    border: 1.5px solid var(--line-strong);
    border-radius: 9999px;
    color: var(--on-acc);
  }
  .opt.on .radio {
    border-color: var(--acc);
    background: var(--acc);
  }
  .filerow {
    display: flex;
    align-items: center;
    gap: 10px;
    margin: -4px 0 16px;
    padding: 8px 8px 8px 12px;
    border: 1px dashed var(--line-strong);
    border-radius: var(--r-control);
  }
  .fname {
    display: flex;
    flex: 1;
    align-items: center;
    gap: 8px;
    min-width: 0;
    font-size: 13.5px;
    font-weight: 500;
  }
  .fname.none {
    color: var(--ash);
  }
  .ver {
    margin-bottom: 16px;
  }
  .vnote {
    margin: 8px 0 0;
    line-height: 1.5;
  }
  .prog {
    display: flex;
    flex-direction: column;
    gap: 8px;
    margin-top: 16px;
  }
  .ptext {
    display: flex;
    justify-content: space-between;
    gap: 10px;
    font-size: 13px;
    font-weight: 600;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 20px;
  }
</style>
