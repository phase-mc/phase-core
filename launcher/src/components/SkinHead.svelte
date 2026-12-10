<script lang="ts">
  import { headDataUrl } from "../lib/skin-render";
  import { app } from "../lib/stores/app.svelte";

  let { skinId = undefined, size = 24, rounded = 6 }: { skinId?: string | null; size?: number; rounded?: number } = $props();

  let src = $state<string | null>(null);
  const id = $derived(skinId === undefined ? (app.activeSkin?.id ?? null) : skinId);

  $effect(() => {
    const current = id;
    src = null;
    if (!current) return;
    let alive = true;
    app
      .skinTexture(current)
      .then((tex) => headDataUrl(tex, 64))
      .then((url) => {
        if (alive) src = url;
      })
      .catch(() => {});
    return () => {
      alive = false;
    };
  });
</script>

<span class="head" style:width="{size}px" style:height="{size}px" style:border-radius="{rounded}px">
  {#if src}<img {src} alt="" width={size} height={size} />{/if}
</span>

<style>
  .head {
    display: inline-block;
    flex-shrink: 0;
    overflow: hidden;
    background: var(--surface-3);
    box-shadow: inset 0 0 0 1px var(--line);
  }
  img {
    display: block;
    width: 100%;
    height: 100%;
    image-rendering: pixelated;
  }
</style>
