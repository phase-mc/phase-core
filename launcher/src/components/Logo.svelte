<script lang="ts">
  // Знак Phase Core: диск, рассечённый терминатором. `phase` 0..1 — от новолуния к полнолунию.
  import Moon from "./ui/Moon.svelte";

  let {
    size = 26,
    phase = 0.68,
    wordmark = false,
    duration = 0,
  }: { size?: number; phase?: number; wordmark?: boolean; duration?: number } = $props();
</script>

{#if wordmark}
  <span class="logo">
    <Moon {phase} {size} radius={(size * 11.5) / 26} dark="var(--mark-dark)" lit="var(--bone)" {duration} />
    <span class="word">PHASE <span class="core">CORE</span></span>
  </span>
{:else}
  <Moon {phase} {size} radius={(size * 11.5) / 26} dark="var(--mark-dark)" lit="var(--bone)" {duration} />
{/if}

<style>
  .logo {
    display: inline-flex;
    align-items: center;
    gap: 11px;
  }
  .word {
    color: var(--bone);
    font: 600 14px/1 var(--font-display);
    letter-spacing: 0.14em;
    white-space: nowrap;
  }
  .core {
    color: var(--ash);
  }
</style>
