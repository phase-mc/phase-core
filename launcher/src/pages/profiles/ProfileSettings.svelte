<script lang="ts">
  import { Check, Copy, FileArchive, FolderOpen, Gauge, MemoryStick, Package, Puzzle, Scale, Sparkles, Trash2 } from "@lucide/svelte";
  import RamSlider from "../../components/ui/RamSlider.svelte";
  import Segmented from "../../components/ui/Segmented.svelte";
  import Switch from "../../components/ui/Switch.svelte";
  import { api, type FpsPreset, type Profile } from "../../lib/api";
  import { formatGb } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { untrack } from "svelte";
  import { app } from "../../lib/stores/app.svelte";
  import { clampRam, nameError, RAM_MIN_MB } from "../../lib/validate";
  import { canDelete, deleteProfile, duplicateProfile, openProfileFolder } from "./actions";
  import SoundsCard from "./SoundsCard.svelte";

  let { profile }: { profile: Profile } = $props();

  // Страница профиля пересоздаётся при смене профиля, поэтому начальных значений достаточно.
  let name = $state(untrack(() => profile.name));
  let nameErr = $state<string | null>(null);
  let nameSaved = $state(false);
  const max = $derived(Math.max(RAM_MIN_MB, app.system.maxRamMb));
  let ram = $state(untrack(() => clampRam(profile.ramMb ?? app.settings.ramMb, Math.max(RAM_MIN_MB, app.system.maxRamMb))));

  const presets = $derived<{ value: FpsPreset; label: string; icon: typeof Gauge; title: string }[]>([
    { value: "max", label: t("presets.max"), icon: Gauge, title: t("presets.maxD") },
    { value: "balanced", label: t("presets.balanced"), icon: Scale, title: t("presets.balancedD") },
    { value: "shaders", label: t("presets.shaders"), icon: Sparkles, title: t("presets.shadersD") },
  ]);

  async function saveName() {
    const err = nameError(name);
    nameErr = err ? t(err) : null;
    if (err || name.trim() === profile.name) return;
    if (await app.profileAction(() => api.profileRename(profile.id, name.trim()))) {
      nameSaved = true;
      setTimeout(() => (nameSaved = false), 1600);
    }
  }

  function setRamMode(own: boolean) {
    if (own === (profile.ramMb !== null)) return;
    void app.profileAction(() => api.profileSetRam(profile.id, own ? clampRam(ram, max) : null));
  }

  function commitRam(v: number) {
    if (v !== profile.ramMb) void app.profileAction(() => api.profileSetRam(profile.id, v));
  }
</script>

<div class="ps">
  <div class="col">
    <div class="card card-pad">
      <div class="ghead">
        <h2 class="section-title">{t("profiles.settings.general")}</h2>
      </div>
      <div class="row">
        <div class="rtext">
          <div class="rtitle">{t("profiles.settings.name")}</div>
          <div class="caption">{t("profiles.settings.nameD")}</div>
        </div>
        <div class="namebox">
          <input
            class="field"
            bind:value={name}
            maxlength={32}
            spellcheck="false"
            aria-label={t("profiles.settings.name")}
            aria-invalid={nameErr ? "true" : "false"}
            oninput={() => (nameErr = null)}
            onkeydown={(e) => e.key === "Enter" && saveName()}
            onblur={saveName}
          />
          {#if nameSaved}<span class="saved"><Check size={15} /></span>{/if}
        </div>
      </div>
      {#if nameErr}<div class="field-error">{nameErr}</div>{/if}
      <div class="row">
        <div class="rtext">
          <div class="rtitle">{t("profiles.settings.version")}</div>
          <div class="caption">{t("profiles.settings.compat", { v: profile.mcVersion })}</div>
        </div>
        <button class="btn btn-secondary btn-sm" disabled={app.busy} onclick={() => (app.versionProfile = profile.id)}>{t("profiles.change.open")}</button>
      </div>
      {#if profile.pack}
        <div class="row">
          <span class="ricon"><Package size={17} /></span>
          <div class="rtext">
            <div class="rtitle">{t("profiles.settings.pack")}</div>
            <div class="caption truncate-1">{t("profiles.settings.packD", { name: `${profile.pack.name}${profile.pack.version ? ` ${profile.pack.version}` : ""}` })}</div>
          </div>
        </div>
      {/if}
    </div>

    <div class="card card-pad">
      <div class="row first">
        <span class="ricon brand"><Gauge size={17} /></span>
        <div class="rtext">
          <div class="rtitle">{t("profiles.settings.core")}</div>
          <div class="caption">{t("profiles.settings.coreD")}</div>
        </div>
        <Switch
          checked={profile.core}
          disabled={app.busy}
          label={t("profiles.settings.core")}
          onchange={(v) => app.profileAction(() => api.profileSetCore(profile.id, v))}
        />
      </div>
      <div class="block" class:dim={!profile.core}>
        <div class="rtitle">{t("profiles.settings.preset")}</div>
        <div class="caption">{profile.core ? t("profiles.settings.presetD") : t("profiles.settings.presetOff")}</div>
        <div class="seg">
          <Segmented
            options={presets}
            value={profile.fpsPreset}
            stretch
            disabled={app.busy || !profile.core}
            onchange={(v) => app.setPreset(v, profile.id)}
            label={t("profiles.settings.preset")}
          />
        </div>
        {#if profile.core}<p class="caption pdesc">{tk(`presets.${profile.fpsPreset}D`)}</p>{/if}
      </div>
    </div>

    <SoundsCard {profile} />
  </div>

  <div class="col">
    <div class="card card-pad">
      <div class="row first">
        <span class="ricon brand"><MemoryStick size={17} /></span>
        <div class="rtext">
          <div class="rtitle">{t("profiles.settings.memory")}</div>
          <div class="caption">{t("profiles.settings.memoryD")}</div>
        </div>
        <Segmented
          size="sm"
          options={[
            { value: "shared", label: t("profiles.settings.memoryShared") },
            { value: "own", label: t("profiles.settings.memoryOwn") },
          ]}
          value={profile.ramMb !== null ? "own" : "shared"}
          onchange={(v) => setRamMode(v === "own")}
          label={t("profiles.settings.memory")}
        />
      </div>
      <div class="block">
        <div class="ramval">
          <span class="num big">{formatGb(profile.ramMb !== null ? ram : app.settings.ramMb)}</span>
          <span class="caption">{t("profiles.settings.memoryValue", { size: formatGb(profile.ramMb !== null ? ram : app.settings.ramMb), max: formatGb(max) })}</span>
        </div>
        {#if profile.ramMb !== null}
          <RamSlider bind:value={ram} {max} recommended={app.system.recommendedRamMb} label={t("profiles.settings.memory")} onchange={commitRam} />
        {/if}
      </div>
    </div>

    <div class="card card-pad">
      <div class="row first">
        <span class="ricon"><Puzzle size={17} /></span>
        <div class="rtext">
          <div class="rtitle">{t("profiles.settings.companion")}</div>
          <div class="caption">{t("profiles.settings.companionD")}</div>
        </div>
        <Switch
          checked={profile.companion}
          disabled={app.busy}
          label={t("profiles.settings.companion")}
          onchange={(v) => app.profileAction(() => api.profileSetCompanion(profile.id, v))}
        />
      </div>
    </div>

    <div class="card manage">
      <h2 class="section-title mtitle">{t("profiles.settings.manage")}</h2>
      <button class="mrow" onclick={() => openProfileFolder(profile.id)}>
        <span class="ricon"><FolderOpen size={17} /></span>
        <span class="rtext"><span class="rtitle">{t("profiles.settings.folder")}</span><span class="caption">{t("profiles.settings.folderD")}</span></span>
      </button>
      <button class="mrow" onclick={() => duplicateProfile(profile)}>
        <span class="ricon"><Copy size={17} /></span>
        <span class="rtext"><span class="rtitle">{t("profiles.settings.duplicate")}</span><span class="caption">{t("profiles.settings.duplicateD")}</span></span>
      </button>
      <button class="mrow" onclick={() => (app.exportProfile = profile.id)}>
        <span class="ricon"><FileArchive size={17} /></span>
        <span class="rtext"><span class="rtitle">{t("profiles.export.menu")}</span><span class="caption">{t("profiles.export.menuD")}</span></span>
      </button>
      <button class="mrow danger" disabled={!canDelete(profile)} onclick={() => deleteProfile(profile)}>
        <span class="ricon"><Trash2 size={17} /></span>
        <span class="rtext">
          <span class="rtitle">{t("profiles.settings.delete")}</span>
          <span class="caption">{app.profiles.profiles.length > 1 ? t("profiles.settings.deleteD") : t("profiles.settings.lastProfile")}</span>
        </span>
      </button>
    </div>
  </div>
</div>

<style>
  .ps {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    align-items: start;
    gap: 14px;
    height: 100%;
    min-height: 0;
    padding-right: 4px;
    overflow-y: auto;
  }
  .col {
    display: flex;
    flex-direction: column;
    gap: 14px;
    min-width: 0;
  }
  .ghead {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 14px;
    margin-top: 14px;
  }
  .row.first {
    margin-top: 0;
  }
  .rtext {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;
  }
  .rtitle {
    font-size: 14px;
    font-weight: 600;
  }
  .ricon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-control);
    background: var(--fill-2);
    color: var(--bone);
  }
  .ricon.brand {
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .namebox {
    position: relative;
    display: flex;
    align-items: center;
    gap: 8px;
    width: min(320px, 55%);
  }
  .saved {
    display: grid;
    flex-shrink: 0;
    color: var(--ok-text);
  }
  .block {
    margin-top: 16px;
    padding-top: 14px;
    border-top: 1px solid var(--line);
    transition: opacity var(--dur) var(--ease);
  }
  .block.dim {
    opacity: 0.6;
  }
  .seg {
    margin-top: 12px;
  }
  .pdesc {
    margin: 10px 0 0;
  }
  .ramval {
    display: flex;
    align-items: baseline;
    gap: 10px;
    margin-bottom: 12px;
  }
  .big {
    font-variant-numeric: tabular-nums;
    font-size: 24px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
  .manage {
    display: flex;
    flex-direction: column;
    padding: 8px;
  }
  .mtitle {
    padding: 10px 12px 6px;
  }
  .mrow {
    display: flex;
    align-items: center;
    gap: 14px;
    padding: 10px 12px;
    border: 0;
    border-radius: var(--r-control);
    background: none;
    color: inherit;
    text-align: left;
    cursor: pointer;
    transition: background-color var(--dur) var(--ease);
  }
  .mrow:hover:not(:disabled) {
    background: var(--fill-1);
  }
  .mrow:disabled {
    cursor: default;
    opacity: 0.55;
  }
  .mrow.danger .rtitle,
  .mrow.danger .ricon {
    color: var(--danger-text);
  }
  .mrow.danger .ricon {
    background: color-mix(in srgb, var(--danger) 10%, transparent);
  }
  @media (max-width: 1180px) {
    .ps {
      grid-template-columns: minmax(0, 1fr);
    }
  }
</style>
