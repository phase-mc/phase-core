<script lang="ts">
  // Подтверждения и ввод имени: <dialog> с фокусом внутри, Esc закрывает.
  import { t } from "../lib/i18n/index.svelte";
  import { app, type Dialog } from "../lib/stores/app.svelte";

  let el: HTMLDialogElement;
  let value = $state("");
  let error = $state<string | null>(null);
  let input = $state<HTMLInputElement | null>(null);
  let current: Dialog | null = null;

  $effect(() => {
    const d = app.dialog;
    if (d && d !== current) {
      current = d;
      value = d.kind === "prompt" ? d.value : "";
      error = null;
      if (!el.open) el.showModal();
      requestAnimationFrame(() => {
        if (d.kind === "prompt") {
          input?.focus();
          input?.select();
        }
      });
    } else if (!d && el?.open) {
      current = null;
      el.close();
    }
  });

  function cancel() {
    const d = app.dialog;
    if (!d) return;
    if (d.kind === "confirm") d.resolve(false);
    else d.resolve(null);
  }

  function submit(e: SubmitEvent) {
    e.preventDefault();
    const d = app.dialog;
    if (!d) return;
    if (d.kind === "confirm") {
      d.resolve(true);
      return;
    }
    const err = d.validate(value);
    if (err) {
      error = t(err);
      return;
    }
    d.resolve(value.trim());
  }
</script>

<dialog
  bind:this={el}
  class="modal"
  oncancel={(e) => {
    e.preventDefault();
    cancel();
  }}
  onclick={(e) => {
    if (e.target === el) cancel();
  }}
>
  {#if app.dialog}
    {@const d = app.dialog}
    <form class="body" onsubmit={submit}>
      <h2 class="title">{d.title}</h2>
      {#if d.kind === "confirm"}
        <p class="text">{d.body}</p>
      {:else}
        {#if d.lead}<p class="text">{d.lead}</p>{/if}
        <label class="lbl" for="dialog-input">{d.label}</label>
        <input
          id="dialog-input"
          class="field"
          bind:this={input}
          bind:value
          maxlength={d.maxLength}
          spellcheck="false"
          aria-invalid={error ? "true" : "false"}
          oninput={() => (error = null)}
        />
        {#if error}<div class="field-error">{error}</div>{/if}
      {/if}
      <div class="actions">
        <button type="button" class="btn btn-ghost" onclick={cancel}>{t("common.cancel")}</button>
        <button type="submit" class="btn {d.kind === 'confirm' && d.danger ? 'btn-danger-solid' : 'btn-primary btn-dialog'}">{d.confirmText}</button>
      </div>
    </form>
  {/if}
</dialog>

<style>
  .body {
    display: flex;
    flex-direction: column;
    padding: 24px 24px 20px;
  }
  .title {
    margin: 0 0 8px;
    font-family: var(--font-display);
    font-size: 18px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
  .text {
    margin: 0 0 16px;
    color: var(--dust);
    font-size: 14px;
    line-height: 1.55;
  }
  .lbl {
    margin: 4px 0 8px;
    color: var(--dust);
    font-size: 13px;
    font-weight: 500;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 20px;
  }
  .btn-dialog {
    height: 40px;
    padding: 0 18px;
    font-size: 14px;
  }
  .actions :global(.btn-danger-solid) {
    padding: 0 18px;
  }
</style>
