<script lang="ts">
  // Вертикальная копия клипа: слева то, что получится, справа кадр, отрезок и звук.
  import { Check, FolderSearch } from "@lucide/svelte";
  import { onDestroy } from "svelte";
  import { api, type ClipInfo } from "../lib/api";
  import { formatLength } from "../lib/format";
  import { t } from "../lib/i18n/index.svelte";
  import { app } from "../lib/stores/app.svelte";
  import { concat } from "../lib/mp4";
  import { loadClip, makeVertical, MIN_LENGTH, paint, VerticalUnsupported, type Framing } from "../lib/vertical";
  import Segmented from "./ui/Segmented.svelte";
  import Switch from "./ui/Switch.svelte";

  let { clip, onclose, onmade }: { clip: ClipInfo | null; onclose: () => void; onmade: () => void } = $props();

  let el: HTMLDialogElement;
  let video = $state<HTMLVideoElement | null>(null);
  let canvas = $state<HTMLCanvasElement | null>(null);
  let src = $state<string | null>(null);
  let framing = $state<Framing>("fit");
  let focus = $state(0.5);
  let from = $state(0);
  let to = $state(0);
  let sound = $state(true);
  let percent = $state<number | null>(null);
  let error = $state<string | null>(null);
  let result = $state<string | null>(null);
  let stop: AbortController | null = null;
  onDestroy(() => stop?.abort());

  const length = $derived((clip?.durationMs ?? 0) / 1000);
  const working = $derived(percent !== null);

  $effect(() => {
    if (clip && !el.open) {
      framing = "fit";
      focus = 0.5;
      from = 0;
      to = clip.durationMs / 1000;
      sound = true;
      error = null;
      result = null;
      percent = null;
      src = null;
      const c = clip;
      api.clipUrl(c.profileId, c.file).then((url) => {
        if (clip === c) src = url;
      });
      el.showModal();
    } else if (!clip && el?.open) el.close();
  });

  // Просмотр: видео крутится по выбранному отрезку, каждый его кадр рисуется так же, как попадёт в файл.
  $effect(() => {
    const v = video;
    const ctx = canvas?.getContext("2d", { alpha: false });
    if (!v || !ctx) return;
    let id = 0;
    const draw = () => {
      if (v.videoWidth) paint(ctx, v, v.videoWidth, v.videoHeight, ctx.canvas.width, ctx.canvas.height, { framing, focus });
      if (v.currentTime >= to || v.currentTime < from - 0.25) v.currentTime = from;
      id = v.requestVideoFrameCallback(draw);
    };
    draw();
    return () => v.cancelVideoFrameCallback(id);
  });
  $effect(() => {
    if (working) video?.pause();
    else void video?.play().catch(() => {});
  });

  function close() {
    stop?.abort();
    onclose();
  }

  async function make() {
    if (!clip || !src || working) return;
    const c = clip;
    const job = (stop = new AbortController());
    percent = 0;
    error = null;
    try {
      const file = await loadClip(src, c.sizeBytes, job.signal);
      const parts = await makeVertical(file, { framing, focus, from, to, sound }, (p) => (percent = Math.floor(p * 100)), job.signal);
      job.signal.throwIfAborted();
      result = await api.clipSaveVertical(c.profileId, c.file, concat(...parts));
      onmade();
    } catch (e) {
      if (!job.signal.aborted) error = t(e instanceof VerticalUnsupported ? "profiles.clips.vertical.unsupported" : "profiles.clips.vertical.failed");
    } finally {
      if (stop === job) {
        stop = null;
        percent = null;
      }
    }
  }

  function setFrom(v: number) {
    from = Math.max(0, Math.min(v, to - MIN_LENGTH));
    if (video) video.currentTime = from;
  }
  function setTo(v: number) {
    to = Math.min(length, Math.max(v, from + MIN_LENGTH));
    if (video) video.currentTime = Math.max(from, to - 1);
  }
</script>

<dialog
  bind:this={el}
  class="modal vert"
  aria-labelledby="vert-title"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el && !working) close();
  }}
>
  {#if clip}
    <div class="look">
      <canvas bind:this={canvas} width="540" height="960" aria-hidden="true"></canvas>
      {#if src}
        <!-- svelte-ignore a11y_media_has_caption -->
        <video bind:this={video} {src} crossorigin="anonymous" muted autoplay loop playsinline onerror={() => (error = t("profiles.clips.broken"))}></video>
      {/if}
    </div>
    <div class="side">
      <h2 class="title" id="vert-title">{t("profiles.clips.vertical.title")}</h2>
      <p class="caption">{t("profiles.clips.vertical.lead")}</p>

      {#if result}
        <p class="ok"><Check size={16} /><span>{t("profiles.clips.vertical.done", { name: result })}</span></p>
        <div class="actions">
          <button class="btn btn-ghost" onclick={() => (result = null)}>{t("profiles.clips.vertical.again")}</button>
          <button class="btn btn-primary" onclick={() => clip && result && api.clipReveal(clip.profileId, result).catch((e) => app.fail(e))}><FolderSearch size={16} />{t("profiles.clips.vertical.reveal")}</button>
        </div>
      {:else}
        <div class="row">
          <span class="lbl">{t("profiles.clips.vertical.framing")}</span>
          <Segmented
            size="sm"
            disabled={working}
            options={[
              { value: "fit", label: t("profiles.clips.vertical.fit") },
              { value: "fill", label: t("profiles.clips.vertical.fill") },
            ]}
            value={framing}
            onchange={(v) => (framing = v)}
            label={t("profiles.clips.vertical.framing")}
          />
        </div>
        {#if framing === "fill"}
          <label class="line">
            <span class="lbl">{t("profiles.clips.vertical.focus")}</span>
            <input class="slide" style:--p="{focus * 100}%" type="range" min="0" max="1" step="0.01" bind:value={focus} disabled={working} />
          </label>
        {/if}
        {#if length > MIN_LENGTH}
          <label class="line">
            <span class="lbl">{t("profiles.clips.vertical.from")}<b class="num">{formatLength(from)}</b></span>
            <input class="slide" style:--p="{(from / length) * 100}%" type="range" min="0" max={length} step="0.1" value={from} disabled={working} oninput={(e) => { setFrom(e.currentTarget.valueAsNumber); e.currentTarget.value = String(from); }} />
          </label>
          <label class="line">
            <span class="lbl">{t("profiles.clips.vertical.to")}<b class="num">{formatLength(to)}</b></span>
            <input class="slide" style:--p="{(to / length) * 100}%" type="range" min="0" max={length} step="0.1" value={to} disabled={working} oninput={(e) => { setTo(e.currentTarget.valueAsNumber); e.currentTarget.value = String(to); }} />
          </label>
        {/if}
        <div class="row">
          <span class="lbl">{t("profiles.clips.vertical.sound")}</span>
          <Switch checked={sound} disabled={working} label={t("profiles.clips.vertical.sound")} onchange={(v) => (sound = v)} />
        </div>
        {#if error}<p class="field-error" role="alert">{error}</p>{/if}
        <div class="actions">
          <button class="btn btn-ghost" onclick={() => (working ? stop?.abort() : close())}>{working ? t("profiles.clips.vertical.stop") : t("common.cancel")}</button>
          <button class="btn btn-primary" onclick={make} disabled={working || !src}>{percent !== null ? t("profiles.clips.vertical.making", { n: percent }) : t("profiles.clips.vertical.make")}</button>
        </div>
        {#if percent !== null}<div class="progress" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow={percent}><i style:transform="scaleX({percent / 100})"></i></div>{/if}
      {/if}
    </div>
  {/if}
</dialog>

<style>
  dialog.vert {
    width: min(760px, calc(100vw - 48px));
    overflow: hidden;
  }
  dialog.vert[open] {
    display: grid;
    grid-template-columns: auto minmax(0, 1fr);
  }
  .look {
    position: relative;
    background: var(--night);
  }
  canvas {
    display: block;
    height: min(520px, calc(100vh - 96px));
    aspect-ratio: 9 / 16;
  }
  /* Видео только кормит холст: скрытое через display Chromium перестал бы раскодировать. */
  video {
    position: absolute;
    left: 0;
    bottom: 0;
    width: 2px;
    height: 2px;
    opacity: 0;
    pointer-events: none;
  }
  .side {
    display: flex;
    position: relative;
    flex-direction: column;
    gap: 16px;
    min-width: 0;
    padding: 24px;
    overflow-y: auto;
  }
  .title,
  .side .caption,
  .ok {
    margin: 0;
  }
  .row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    min-height: 34px;
  }
  .line {
    display: grid;
    gap: 6px;
  }
  .lbl {
    display: flex;
    justify-content: space-between;
    color: var(--dust);
    font-size: 13px;
  }
  .lbl b {
    color: var(--bone);
    font-weight: 500;
  }
  .slide {
    width: 100%;
  }
  .ok {
    display: flex;
    align-items: flex-start;
    gap: 8px;
    color: var(--ok-text);
    font-size: 14px;
    overflow-wrap: anywhere;
  }
  .ok :global(svg) {
    flex: none;
    margin-top: 2px;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: auto;
  }
  .progress {
    position: absolute;
    inset: auto 0 0;
    height: 3px;
    background: var(--track);
  }
  .progress i {
    display: block;
    height: 100%;
    background: var(--acc);
    transform-origin: left;
  }
</style>
