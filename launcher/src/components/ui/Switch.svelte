<script lang="ts">
  // Фазовый переключатель: бегунок — луна. Выкл — новолуние с кольцом, вкл — полнолуние; фаза доводится за 320 мс.
  import Moon from "./Moon.svelte";

  let {
    checked,
    onchange,
    disabled = false,
    label,
  }: { checked: boolean; onchange: (v: boolean) => void; disabled?: boolean; label?: string } = $props();
</script>

<button
  type="button"
  role="switch"
  class="switch"
  aria-checked={checked}
  aria-label={label}
  {disabled}
  onclick={(e) => {
    e.stopPropagation();
    onchange(!checked);
  }}
>
  <span class="knob">
    <Moon
      phase={checked ? 1 : 0}
      size={18}
      radius={8.2}
      dark="var(--night)"
      lit="var(--switch-lit)"
      ring="var(--switch-ring)"
      ringWidth={1.2}
      ringFade
      duration={320}
    />
  </span>
</button>

<style>
  .switch {
    position: relative;
    flex-shrink: 0;
    width: 44px;
    height: 24px;
    padding: 0;
    border: 0;
    border-radius: 9999px;
    background: var(--surface-3);
    box-shadow: inset 0 0 0 1px var(--line);
    cursor: pointer;
    transition:
      background-color var(--dur) var(--ease),
      box-shadow var(--dur) var(--ease);
  }
  .switch[aria-checked="true"] {
    background: color-mix(in srgb, var(--acc) 30%, transparent);
    box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--acc) 55%, transparent);
  }
  .switch:disabled {
    cursor: default;
    opacity: 0.45;
  }
  .knob {
    position: absolute;
    top: 3px;
    left: 3px;
    width: 18px;
    height: 18px;
    transition: transform var(--dur-knob) var(--ease);
  }
  .switch[aria-checked="true"] .knob {
    transform: translateX(20px);
  }
</style>
