<script lang="ts">
  import { CircleCheck, Info, X } from "@lucide/svelte";
  import { t } from "../lib/i18n/index.svelte";
  import { app } from "../lib/stores/app.svelte";
</script>

<div class="toasts" aria-live="polite">
  {#each app.toasts as toast (toast.id)}
    <div class="toast fade-up" data-kind={toast.kind} role={toast.kind === "error" ? "alert" : "status"}>
      {#if toast.kind === "ok"}<CircleCheck size={17} />{:else}<Info size={17} />{/if}
      <span class="text">{toast.text}</span>
      {#if toast.action}
        {@const action = toast.action}
        <button
          class="btn btn-sm act"
          onclick={() => {
            app.dismissToast(toast.id);
            action.run();
          }}>{action.label}</button
        >
      {/if}
      <button class="icon-btn x" onclick={() => app.dismissToast(toast.id)} aria-label={t("common.close")}><X size={14} /></button>
    </div>
  {/each}
</div>

<style>
  .toasts {
    position: fixed;
    right: 20px;
    bottom: 20px;
    z-index: 80;
    display: flex;
    flex-direction: column;
    align-items: flex-end;
    gap: 8px;
    pointer-events: none;
  }
  .toast {
    display: flex;
    align-items: center;
    gap: 10px;
    max-width: 380px;
    padding: 10px 8px 10px 14px;
    border: 1px solid var(--line);
    border-radius: var(--r-card);
    background: var(--surface-1);
    box-shadow:
      var(--shadow-pop),
      var(--rim);
    font-size: 13.5px;
    line-height: 1.4;
    pointer-events: auto;
  }
  .toast :global(svg) {
    flex-shrink: 0;
  }
  .toast[data-kind="ok"] > :global(svg:first-child) {
    color: var(--ok);
  }
  .toast[data-kind="info"] > :global(svg:first-child) {
    color: var(--acc-text);
  }
  .toast[data-kind="error"] {
    border-color: color-mix(in srgb, var(--danger) 35%, transparent);
  }
  .toast[data-kind="error"] > :global(svg:first-child) {
    color: var(--danger-text);
  }
  .text {
    flex: 1;
  }
  .x {
    width: 26px;
    height: 26px;
  }
  .act {
    height: 28px;
    padding: 0 10px;
    color: var(--acc-text);
  }
  .act:hover {
    background: var(--acc-tint);
  }
</style>
