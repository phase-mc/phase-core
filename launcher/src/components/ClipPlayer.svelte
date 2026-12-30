<script module lang="ts">
  // Громкость общая для всех клипов, пока открыт лаунчер.
  const sound = $state({ volume: 1, muted: false });
</script>

<script lang="ts">
  // Плеер клипа. Пробел — пуск и пауза, M — звук, F — на весь экран; на полосе времени стрелки мотают по секунде.
  import { Maximize, Minimize, Pause, Play, RotateCcw, Volume2, VolumeX } from "@lucide/svelte";
  import { untrack } from "svelte";
  import { api, type ClipInfo } from "../lib/api";
  import { clipPoster } from "../lib/clips";
  import { formatLength } from "../lib/format";
  import { t } from "../lib/i18n/index.svelte";

  let { clip }: { clip: ClipInfo } = $props();

  let root: HTMLDivElement;
  let video = $state<HTMLVideoElement | null>(null);
  let src = $state<string | null>(null);
  let poster = $state<string | null>(null);
  let failed = $state(false);
  let paused = $state(true);
  let ended = $state(false);
  let time = $state(0);
  let duration = $state(0);
  let full = $state(false);
  let idle = $state(false);

  const silent = $derived(sound.muted || sound.volume === 0);
  const length = $derived(Number.isFinite(duration) && duration > 0 ? duration : clip.durationMs / 1000);
  // Список обновляется и во время просмотра: плеер замечает только смену самого файла.
  const file = $derived(`${clip.profileId}\n${clip.file}\n${clip.takenAt}`);

  $effect(() => {
    void file;
    const c = untrack(() => clip);
    let alive = true;
    src = null;
    poster = null;
    failed = false;
    ended = false;
    time = 0;
    duration = 0;
    api.clipUrl(c.profileId, c.file).then(
      (url) => alive && (src = url),
      () => alive && (failed = true),
    );
    clipPoster(c).then(
      (url) => alive && (poster = url),
      () => {},
    );
    return () => {
      alive = false;
    };
  });

  function toggle() {
    if (!video) return;
    if (video.paused) void video.play().catch(() => {});
    else video.pause();
  }

  function seek(to: number) {
    time = Math.min(length, Math.max(0, to));
  }

  function mute() {
    if (sound.volume === 0) sound.volume = 1;
    else sound.muted = !sound.muted;
  }

  function toggleFull() {
    if (document.fullscreenElement) void document.exitFullscreen();
    else void root.requestFullscreen().catch(() => {});
  }

  function onkeydown(e: KeyboardEvent) {
    if (full) wake();
    if (e.ctrlKey || e.altKey || e.metaKey || !root.closest("dialog")?.contains(e.target as Node)) return;
    // Пробел на кнопке нажимает её саму.
    if (e.code === "Space" && !(e.target as Element).closest("button")) toggle();
    else if (e.code === "KeyM") mute();
    else if (e.code === "KeyF") toggleFull();
    // Первый Esc только возвращает в окно, просмотр остаётся открытым.
    else if (e.key === "Escape" && full) {
      if (document.fullscreenElement) void document.exitFullscreen();
    }
    else return;
    e.preventDefault();
  }

  /** Стрелки на ползунке двигают его, а не листают клипы. */
  function slide(e: KeyboardEvent, by: (d: number) => void) {
    const d = { ArrowLeft: -1, ArrowDown: -1, ArrowRight: 1, ArrowUp: 1 }[e.key];
    if (!d) return;
    e.preventDefault();
    e.stopPropagation();
    by(d);
  }

  // На весь экран полоса прячется, когда мышь замерла.
  let timer: ReturnType<typeof setTimeout> | undefined;
  function wake() {
    idle = false;
    clearTimeout(timer);
    timer = setTimeout(() => (idle = true), 2200);
  }
  $effect(() => () => clearTimeout(timer));
</script>

<svelte:window {onkeydown} />
<svelte:document
  onfullscreenchange={() => {
    full = document.fullscreenElement === root;
    if (full) wake();
  }}
/>

<!-- svelte-ignore a11y_no_static_element_interactions -->
<div class="player" class:full class:idle={full && idle && !paused} bind:this={root} onpointermove={wake}>
  <div class="screen">
    {#if failed}
      <p class="caption">{t("profiles.clips.broken")}</p>
    {:else if src}
      <!-- svelte-ignore a11y_media_has_caption, a11y_click_events_have_key_events -->
      <video
        bind:this={video}
        {src}
        {poster}
        autoplay
        disablepictureinpicture
        bind:paused
        bind:ended
        bind:currentTime={time}
        bind:duration
        bind:volume={sound.volume}
        bind:muted={sound.muted}
        onclick={toggle}
        ondblclick={toggleFull}
        onerror={() => (failed = true)}
      ></video>
    {/if}
  </div>
  <div class="bar">
    <button class="icon-btn" data-focus onclick={toggle} aria-label={t(paused ? "profiles.clips.play" : "profiles.clips.pause")}>
      {#if ended}<RotateCcw size={18} />{:else if paused}<Play size={18} fill="currentColor" />{:else}<Pause size={18} fill="currentColor" />{/if}
    </button>
    <span class="clock num">{formatLength(time)} / {formatLength(length)}</span>
    <input
      class="slide"
      type="range"
      min="0"
      max={length || 1}
      step="any"
      value={time}
      disabled={failed}
      style:--p="{length ? Math.min(100, (time / length) * 100) : 0}%"
      oninput={(e) => seek(e.currentTarget.valueAsNumber)}
      onkeydown={(e) => slide(e, (d) => seek(time + d))}
      aria-label={t("profiles.clips.position")}
      aria-valuetext={formatLength(time)}
    />
    <button class="icon-btn" onclick={mute} title={t(silent ? "profiles.clips.unmute" : "profiles.clips.mute")} aria-label={t(silent ? "profiles.clips.unmute" : "profiles.clips.mute")}>
      {#if silent}<VolumeX size={18} />{:else}<Volume2 size={18} />{/if}
    </button>
    <input
      class="slide volume"
      type="range"
      min="0"
      max="1"
      step="any"
      value={silent ? 0 : sound.volume}
      style:--p="{silent ? 0 : sound.volume * 100}%"
      oninput={(e) => {
        sound.volume = e.currentTarget.valueAsNumber;
        sound.muted = false;
      }}
      onkeydown={(e) =>
        slide(e, (d) => {
          sound.volume = Math.min(1, Math.max(0, (sound.muted ? 0 : sound.volume) + d / 10));
          sound.muted = false;
        })}
      aria-label={t("profiles.clips.volume")}
    />
    <button class="icon-btn" onclick={toggleFull} title={t(full ? "profiles.clips.window" : "profiles.clips.full")} aria-label={t(full ? "profiles.clips.window" : "profiles.clips.full")}>
      {#if full}<Minimize size={18} />{:else}<Maximize size={18} />{/if}
    </button>
  </div>
</div>

<style>
  .player {
    position: relative;
    display: flex;
    flex-direction: column;
    width: 100%;
    height: 100%;
    min-height: 0;
    background: var(--night);
  }
  .screen {
    display: grid;
    flex: 1;
    min-height: 0;
    place-items: center;
  }
  video {
    width: 100%;
    height: 100%;
    min-height: 0;
    object-fit: contain;
  }
  .bar {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 8px;
    height: 52px;
    padding: 0 12px;
  }
  .clock {
    min-width: 78px;
    color: var(--dust);
    font-size: 12.5px;
  }
  .full {
    background: rgb(var(--art-shade));
  }
  .full .bar {
    position: absolute;
    inset: auto 0 0;
    height: 64px;
    padding: 0 20px;
    background: linear-gradient(transparent, rgba(var(--art-shade), 0.8));
    color: var(--on-art);
    transition: opacity var(--dur) var(--ease);
  }
  .full .bar .icon-btn,
  .full .clock {
    color: var(--on-art);
  }
  .idle {
    cursor: none;
  }
  .idle .bar {
    opacity: 0;
  }
  .slide {
    flex: 1;
    min-width: 0;
    height: 24px;
    margin: 0;
    background: none;
    cursor: pointer;
    appearance: none;
  }
  .slide:disabled {
    cursor: default;
    opacity: 0.4;
  }
  .volume {
    flex: 0 0 84px;
  }
  .slide::-webkit-slider-runnable-track {
    height: 4px;
    border-radius: 2px;
    background: linear-gradient(90deg, var(--acc) var(--p), var(--track) var(--p));
  }
  .full .slide::-webkit-slider-runnable-track {
    background: linear-gradient(90deg, var(--acc) var(--p), color-mix(in srgb, var(--on-art) 28%, transparent) var(--p));
  }
  .slide::-webkit-slider-thumb {
    width: 14px;
    height: 14px;
    margin-top: -5px;
    border: 0;
    border-radius: 9999px;
    background: var(--acc);
    appearance: none;
  }
  .slide:focus-visible {
    outline: none;
  }
  .slide:focus-visible::-webkit-slider-thumb {
    outline: 2px solid var(--acc);
    outline-offset: 2px;
  }
</style>
