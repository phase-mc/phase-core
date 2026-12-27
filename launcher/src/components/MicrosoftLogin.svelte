<script lang="ts">
  // Вход Microsoft в браузере игрока. В сборке без идентификатора приложения кнопки нет вовсе.
  import { ExternalLink } from "@lucide/svelte";
  import { t } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";
  import { toApiError } from "../lib/api";

  let { onDone, wide = false }: { onDone?: () => void; wide?: boolean } = $props();

  let waiting = $state(false);
  let error = $state<string | null>(null);

  async function login() {
    waiting = true;
    error = null;
    try {
      await app.microsoftLogin();
      app.toast("ok", t("account.msDone", { nick: app.activeAccount?.nick ?? "" }));
      onDone?.();
    } catch (e) {
      if (toApiError(e).code !== "auth_cancelled") error = errorText(e);
    } finally {
      waiting = false;
    }
  }

  // Ушли с экрана — ждать ответа больше некому.
  $effect(() => () => {
    if (waiting) void app.microsoftCancel();
  });
</script>

{#if app.microsoftAvailable}
  <div class="ms" class:wide>
    {#if waiting}
      <span class="caption" role="status">{t("account.msWaiting")}</span>
      <button type="button" class="btn btn-ghost" onclick={() => app.microsoftCancel()}>{t("common.cancel")}</button>
    {:else}
      <button type="button" class="btn btn-secondary" class:btn-block={wide} onclick={login}><ExternalLink size={16} />{t("account.msLogin")}</button>
    {/if}
  </div>
  {#if error}<div class="field-error" role="alert">{error}</div>{/if}
{/if}

<style>
  .ms {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    min-height: 40px;
  }
</style>
