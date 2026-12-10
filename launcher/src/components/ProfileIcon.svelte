<script lang="ts">
  import { initials } from "../lib/format";
  import { toneOf } from "../lib/tone";

  let { name, hue = 226, size = 36 }: { name: string; hue?: number; size?: number } = $props();
</script>

<span
  class="pi"
  style:width="{size}px"
  style:height="{size}px"
  style:font-size="{Math.round(size * 0.36)}px"
  style:border-radius="{Math.round(size * 0.26)}px"
  style:--tone={toneOf(hue)}
>
  {initials(name)}
</span>

<style>
  .pi {
    display: inline-grid;
    flex-shrink: 0;
    place-items: center;
    background: color-mix(in srgb, var(--tone) 16%, var(--surface-2));
    box-shadow:
      inset 0 0 0 1px color-mix(in srgb, var(--tone) 26%, transparent),
      inset -1px 0 0 color-mix(in srgb, var(--tone) 46%, transparent);
    color: color-mix(in srgb, var(--tone) 70%, var(--bone));
    font-weight: 600;
    letter-spacing: -0.02em;
  }
</style>
