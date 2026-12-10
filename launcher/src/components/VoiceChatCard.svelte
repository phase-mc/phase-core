<script lang="ts">
  // Голосовой чат: мод Simple Voice Chat (Modrinth) в активном профиле. Ставится и убирается переключателем.
  import { Mic } from "@lucide/svelte";
  import { api, type InstalledItem, type Profile } from "../lib/api";
  import { t } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";
  import Switch from "./ui/Switch.svelte";

  /** Проект Simple Voice Chat на Modrinth (slug `simple-voice-chat`). */
  const VOICE_PROJECT = "9eGKb6K1";

  let { profile }: { profile: Profile } = $props();

  let item = $state<InstalledItem | null>(null);
  let loaded = $state(false);
  let working = $state(false);
  let error = $state<string | null>(null);

  const find = (list: InstalledItem[]) => list.find((i) => i.projectId === VOICE_PROJECT) ?? null;

  $effect(() => {
    const id = profile.id;
    void app.overviewVersion;
    let alive = true;
    api
      .contentList(id, "mod")
      .then((list) => {
        if (!alive) return;
        item = find(list);
        loaded = true;
      })
      .catch(() => alive && (loaded = true));
    return () => {
      alive = false;
    };
  });

  const progress = $derived(app.contentProgress[VOICE_PROJECT]);
  const pct = $derived(progress && progress.total > 0 ? Math.round((progress.current / progress.total) * 100) : 0);
  const locked = $derived(app.busy && app.game.profileId === profile.id);

  async function toggle(on: boolean) {
    working = true;
    error = null;
    try {
      if (on) {
        // Включаем уже установленный, но выключенный мод, иначе ставим актуальную версию с Modrinth.
        const list = item
          ? await api.contentSetEnabled(profile.id, "mod", item.fileName, true)
          : await api.catalogInstall(profile.id, VOICE_PROJECT, "mod");
        item = find(list);
        if (!item) {
          error = t("network.voiceMissing");
          return;
        }
        app.toast("ok", t("network.voiceOnToast", { name: profile.name }));
      } else if (item) {
        const list = await api.contentDelete(profile.id, "mod", item.fileName);
        item = find(list);
        app.toast("ok", t("network.voiceOffToast", { name: profile.name }));
      }
      app.overviewVersion++;
    } catch (e) {
      error = errorText(e);
    } finally {
      working = false;
    }
  }
</script>

<div class="card card-pad voice">
  <span class="vicon"><Mic size={20} /></span>
  <div class="vtext">
    <h3 class="section-title">{t("network.voiceTitle")}</h3>
    <p class="caption">{t("network.voiceD")}</p>
    <div class="vstatus">
      {#if working}
        <span class="dot dot-acc"></span><span class="num">{t("network.voiceInstalling")}{pct ? ` ${pct}%` : ""}</span>
      {:else if error}
        <span class="dot dot-warn"></span><span class="truncate-1">{t("network.voiceError", { error })}</span>
      {:else if !loaded}
        <span class="dot"></span><span>…</span>
      {:else if item?.enabled}
        <span class="dot dot-ok"></span><span class="truncate-1">{item.version ? t("network.voiceReady", { version: item.version }) : t("network.voiceReadyPlain")}</span>
      {:else if item}
        <span class="dot"></span><span>{t("network.voiceDisabled")}</span>
      {:else}
        <span class="dot"></span><span>{t("network.voiceNone")}</span>
      {/if}
    </div>
  </div>
  <label class="vtoggle">
    <span class="caption">{t("network.voiceToggle", { name: profile.name })}</span>
    <Switch
      checked={!!item?.enabled}
      disabled={!loaded || working || locked}
      label={t("network.voiceToggle", { name: profile.name })}
      onchange={toggle}
    />
  </label>
</div>

<style>
  .voice {
    display: grid;
    grid-template-columns: auto 1fr auto;
    align-items: center;
    gap: 16px;
  }
  .vicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 40px;
    height: 40px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .vtext {
    min-width: 0;
  }
  .vtext p {
    max-width: 560px;
    margin: 4px 0 8px;
  }
  .vstatus {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
    color: var(--dust);
    font-size: 12.5px;
  }
  .vtoggle {
    display: flex;
    flex-direction: column;
    align-items: flex-end;
    gap: 8px;
    max-width: 180px;
    text-align: right;
    cursor: pointer;
  }
</style>
