<script lang="ts">
  // Свои звуки удара и победы профиля: копии .ogg в config/phase-core/sounds/{hit,kill}. Выбираются в игре.
  import { AudioLines, FileMusic, FolderOpen, Plus, X } from "@lucide/svelte";
  import { api, isTauri, pickOgg, toApiError, type Profile, type ProfileSounds, type SoundFile, type SoundKind } from "../../lib/api";
  import { reasonOf } from "../../lib/configs";
  import { formatBytes } from "../../lib/format";
  import { hasKey, t, tk } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";

  let { profile }: { profile: Profile } = $props();

  const KINDS: SoundKind[] = ["hit", "kill"];
  const MAX_FILES = 32;

  let sounds = $state<ProfileSounds | null>(null);
  let busy = $state<SoundKind | null>(null);
  let removing = $state<Record<string, boolean>>({});
  let errors = $state<Partial<Record<SoundKind, string>>>({});

  $effect(() => {
    const id = profile.id;
    let alive = true;
    sounds = null;
    api
      .profileSounds(id)
      .then((s) => alive && (sounds = s))
      .catch(() => alive && (sounds = { hit: [], kill: [] }));
    return () => {
      alive = false;
    };
  });

  function reasonText(e: unknown): string {
    const r = reasonOf(toApiError(e));
    const key = `profiles.sounds.errors.${r}`;
    return r && hasKey(key) ? tk(key) : errorText(e);
  }

  async function add(kind: SoundKind) {
    if (!isTauri) {
      app.toast("info", t("common.previewOnly"));
      return;
    }
    const path = await pickOgg(t("profiles.sounds.pickTitle"));
    if (!path) return;
    busy = kind;
    errors = { ...errors, [kind]: undefined };
    const before = new Set((sounds?.[kind] ?? []).map((s) => s.name));
    try {
      sounds = await api.soundAdd(profile.id, kind, path);
      const added = sounds[kind].find((s) => !before.has(s.name));
      app.toast("ok", t("profiles.sounds.added", { name: added?.name ?? "" }));
    } catch (e) {
      errors = { ...errors, [kind]: reasonText(e) };
    } finally {
      busy = null;
    }
  }

  async function remove(kind: SoundKind, file: SoundFile) {
    const key = `${kind}/${file.name}`;
    removing = { ...removing, [key]: true };
    try {
      sounds = await api.soundRemove(profile.id, kind, file.name);
      app.toast("info", t("profiles.sounds.removed", { name: file.name }));
    } catch (e) {
      app.fail(e);
    } finally {
      const { [key]: _, ...rest } = removing;
      removing = rest;
    }
  }
</script>

<div class="card card-pad snd">
  <div class="shead">
    <span class="sicon"><AudioLines size={17} /></span>
    <div class="stext">
      <div class="stitle">{t("profiles.sounds.title")}</div>
      <div class="caption">{t("profiles.sounds.lead")}</div>
    </div>
    <button
      class="icon-btn"
      onclick={() => api.openFolder("sounds", profile.id).catch((e) => app.fail(e))}
      title={t("profiles.sounds.folder")}
      aria-label={t("profiles.sounds.folder")}
    >
      <FolderOpen size={17} />
    </button>
  </div>

  {#each KINDS as kind (kind)}
    {@const list = sounds?.[kind] ?? []}
    <div class="kind">
      <div class="khead">
        <span class="ktitle">{tk(`profiles.sounds.${kind}`)}</span>
        {#if sounds}<span class="count">{list.length}</span>{/if}
        <span class="grow"></span>
        <button class="btn btn-accent btn-sm" disabled={busy !== null || list.length >= MAX_FILES} onclick={() => add(kind)}>
          <Plus size={15} />{t("profiles.sounds.add")}
        </button>
      </div>
      {#if !sounds}
        <span class="skeleton sk"></span>
      {:else if list.length === 0}
        <p class="caption kempty">{t("profiles.sounds.emptyKind")}</p>
      {:else}
        <ul class="files">
          {#each list as f (f.name)}
            <li class="file">
              <FileMusic size={15} />
              <span class="fname mono truncate-1" title={f.name}>{f.name}</span>
              <span class="caption num fsize">{formatBytes(f.bytes)}</span>
              <button
                class="icon-btn danger sm"
                disabled={removing[`${kind}/${f.name}`]}
                onclick={() => remove(kind, f)}
                title={t("profiles.sounds.remove")}
                aria-label={`${t("profiles.sounds.remove")} ${f.name}`}
              >
                <X size={15} />
              </button>
            </li>
          {/each}
        </ul>
      {/if}
      {#if errors[kind]}<div class="field-error" role="alert">{errors[kind]}</div>{/if}
    </div>
  {/each}
</div>

<style>
  .shead {
    display: flex;
    align-items: center;
    gap: 14px;
  }
  .sicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .stext {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;
  }
  .stitle {
    font-size: 14px;
    font-weight: 600;
  }
  .kind {
    margin-top: 16px;
    padding-top: 14px;
    border-top: 1px solid var(--line);
  }
  .khead {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .ktitle {
    font-size: 13.5px;
    font-weight: 600;
  }
  .grow {
    flex: 1;
  }
  .kempty {
    margin: 10px 0 0;
  }
  .sk {
    display: block;
    height: 36px;
    margin-top: 10px;
  }
  .files {
    display: flex;
    flex-direction: column;
    gap: 4px;
    margin: 10px 0 0;
    padding: 0;
    list-style: none;
  }
  .file {
    display: flex;
    align-items: center;
    gap: 10px;
    height: 38px;
    padding: 0 4px 0 12px;
    border-radius: var(--r-inner);
    background: var(--surface-2);
    color: var(--dust);
  }
  .fname {
    flex: 1;
    min-width: 0;
    color: var(--bone);
    font-size: 12.5px;
  }
  .fsize {
    flex-shrink: 0;
  }
  .icon-btn.sm {
    width: 30px;
    height: 30px;
  }
</style>
