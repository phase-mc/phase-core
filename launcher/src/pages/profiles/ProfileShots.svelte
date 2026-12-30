<script lang="ts">
  // «Снимки»: скриншоты профиля, просмотр и копирование.
  import { Camera, Check, Copy } from "@lucide/svelte";
  import { api, type Profile, type ScreenshotInfo } from "../../lib/api";
  import { t } from "../../lib/i18n/index.svelte";
  import { forgetBackdrop, forgetShots, profileShots, shotImage } from "../../lib/shots";
  import { app } from "../../lib/stores/app.svelte";
  import MediaGallery from "./MediaGallery.svelte";

  let { profile }: { profile: Profile } = $props();

  /** Бэкенд отдаёт не больше стольких снимков. */
  const LIMIT = 200;

  let shots = $state<ScreenshotInfo[] | null>(null);
  let open = $state<string | null>(null);
  let big = $state<{ file: string; url: string } | null>(null);
  let failed = $state<string | null>(null);
  let copied = $state(false);
  let busy = $state(false);

  let shown = "";
  $effect(() => {
    const id = profile.id;
    void app.shotsVersion;
    let alive = true;
    if (shown !== id) {
      shown = id;
      shots = null;
      open = null;
    }
    profileShots(id).then((list) => alive && (shots = list));
    return () => {
      alive = false;
    };
  });

  // Крупная картинка: пока грузится, видна прежняя.
  $effect(() => {
    const file = open;
    const id = profile.id;
    failed = null;
    if (!file) {
      big = null;
      return;
    }
    let alive = true;
    shotImage(id, file, 2560)
      .then((url) => alive && (big = { file, url }))
      .catch(() => alive && (failed = file));
    return () => {
      alive = false;
    };
  });

  /** В буфер кладём PNG: его принимают все чаты и редакторы. */
  async function png(s: ScreenshotInfo): Promise<Blob> {
    const img = new Image();
    img.src = await shotImage(s.profileId, s.file, 3840);
    await img.decode();
    const c = document.createElement("canvas");
    c.width = img.naturalWidth;
    c.height = img.naturalHeight;
    c.getContext("2d")!.drawImage(img, 0, 0);
    return new Promise((ok, no) => c.toBlob((b) => (b ? ok(b) : no(new Error("png"))), "image/png"));
  }

  async function copy(s: ScreenshotInfo) {
    busy = true;
    try {
      // Картинку отдаём обещанием: запись должна начаться сразу по нажатию, иначе WebView спросит разрешение.
      await navigator.clipboard.write([new ClipboardItem({ "image/png": png(s) })]);
      copied = true;
      setTimeout(() => (copied = false), 1600);
    } catch {
      app.toast("error", t("profiles.shots.copyFailed"));
    } finally {
      busy = false;
    }
  }

  function removed(s: ScreenshotInfo) {
    shots = (shots ?? []).filter((x) => x.file !== s.file);
    forgetShots(s.profileId);
    forgetBackdrop();
    app.shotsVersion++;
  }
</script>

<MediaGallery
  kind="shots"
  profileId={profile.id}
  items={shots}
  lead={shots && shots.length >= LIMIT ? t("profiles.shots.limit", { n: LIMIT }) : t("profiles.shots.lead")}
  emptyIcon={Camera}
  bind:open
  bind:busy
  thumb={(s) => shotImage(s.profileId, s.file, 480)}
  reveal={(s) => api.screenshotReveal(s.profileId, s.file)}
  remove={(s) => api.screenshotDelete(s.profileId, s.file)}
  {removed}
>
  {#snippet tools(s: ScreenshotInfo)}
    <button class="btn btn-secondary btn-sm" disabled={busy} onclick={() => copy(s)}>
      {#if copied}<Check size={15} />{t("common.copied")}{:else}<Copy size={15} />{t("common.copy")}{/if}
    </button>
  {/snippet}
  {#snippet stage(s: ScreenshotInfo)}
    {#if failed === s.file}
      <p class="caption">{t("profiles.shots.broken")}</p>
    {:else if big}
      <img src={big.url} class:stale={big.file !== s.file} alt="" draggable="false" />
    {:else}
      <span class="skeleton fill"></span>
    {/if}
  {/snippet}
</MediaGallery>

<style>
  img {
    max-width: 100%;
    max-height: min(calc(100vh - 150px), 640px);
    object-fit: contain;
    transition: opacity var(--dur) var(--ease);
  }
  img.stale {
    opacity: 0.4;
  }
  .fill {
    width: 100%;
    height: 100%;
  }
</style>
