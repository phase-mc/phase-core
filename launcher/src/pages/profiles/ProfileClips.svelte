<script lang="ts">
  // «Клипы»: видео, которые мод сохраняет по клавише.
  import { Clapperboard, Play, Smartphone } from "@lucide/svelte";
  import ClipPlayer from "../../components/ClipPlayer.svelte";
  import VerticalDialog from "../../components/VerticalDialog.svelte";
  import { api, type ClipInfo, type Profile } from "../../lib/api";
  import { clipPoster } from "../../lib/clips";
  import { formatBytes, formatLength } from "../../lib/format";
  import { t } from "../../lib/i18n/index.svelte";
  import { app } from "../../lib/stores/app.svelte";
  import MediaGallery from "./MediaGallery.svelte";

  let { profile }: { profile: Profile } = $props();

  /** Бэкенд отдаёт не больше стольких клипов. */
  const LIMIT = 200;

  let clips = $state<ClipInfo[] | null>(null);
  let open = $state<string | null>(null);
  let busy = $state(false);
  /** Клип, из которого делают вертикальную копию. */
  let source = $state<ClipInfo | null>(null);

  const total = $derived((clips ?? []).reduce((sum, c) => sum + c.sizeBytes, 0));
  const lead = $derived.by(() => {
    if (!clips?.length) return t("profiles.clips.lead");
    return clips.length >= LIMIT ? t("profiles.clips.limit", { n: LIMIT }) : t("profiles.clips.size", { size: formatBytes(total) });
  });

  // Клип могли сохранить, пока окно было свёрнуто: `contentVersion` растёт и на возврате фокуса.
  let shown = "";
  $effect(() => {
    const id = profile.id;
    void app.contentVersion;
    let alive = true;
    if (shown !== id) {
      shown = id;
      clips = null;
      open = null;
    }
    api
      .profileClips(id, LIMIT)
      .then((list) => alive && (clips = list))
      .catch((e) => {
        if (!alive) return;
        clips ??= [];
        app.fail(e);
      });
    return () => {
      alive = false;
    };
  });

  /** Новая копия появляется в списке сразу. */
  async function made() {
    const id = profile.id;
    const list = await api.profileClips(id, LIMIT).catch(() => null);
    if (list && id === profile.id) clips = list;
  }

  function removed(c: ClipInfo) {
    clips = (clips ?? []).filter((x) => x.file !== c.file);
  }
</script>

<MediaGallery
  kind="clips"
  profileId={profile.id}
  items={clips}
  {lead}
  emptyIcon={Clapperboard}
  bind:open
  bind:busy
  thumb={clipPoster}
  reveal={(c) => api.clipReveal(c.profileId, c.file)}
  remove={(c) => api.clipDelete(c.profileId, c.file)}
  {removed}
>
  {#snippet badge(c: ClipInfo)}
    <span class="length num"><Play size={11} fill="currentColor" />{c.durationMs ? formatLength(c.durationMs / 1000) : ""}</span>
  {/snippet}
  {#snippet tools(c: ClipInfo)}
    {#if c.width > c.height}
      <button class="btn btn-secondary btn-sm" onclick={() => (source = c)}><Smartphone size={15} />{t("profiles.clips.vertical.open")}</button>
    {/if}
  {/snippet}
  {#snippet stage(c: ClipInfo)}
    <ClipPlayer clip={c} hold={source !== null} />
  {/snippet}
</MediaGallery>

<VerticalDialog clip={source} onclose={() => (source = null)} onmade={made} />

<style>
  .length {
    display: flex;
    align-items: center;
    gap: 5px;
    height: 22px;
    padding: 0 8px;
    border-radius: 6px;
    background: rgba(var(--art-shade), 0.72);
    color: var(--on-art);
    font-size: 12px;
    font-weight: 500;
  }
</style>
