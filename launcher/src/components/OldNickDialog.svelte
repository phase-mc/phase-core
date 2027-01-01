<script lang="ts">
  // Прежние ники: один раз после первого входа рассказать, что их больше нет, и перенести прогресс в аккаунт.
  // То же окно открывает «Перенести прогресс» в настройках аккаунтов.
  import { tick, untrack } from "svelte";
  import { api, toApiError, type ErrorCode, type ProgressResult } from "../lib/api";
  import { keepFocus } from "../lib/focus";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { isAuthCode, pickOldNick, progressOutcome } from "../lib/login";
  import { app, errorText } from "../lib/stores/app.svelte";

  let el: HTMLDialogElement;
  let uuid = $state("");
  let profileId = $state("");
  let working = $state(false);
  let code = $state<ErrorCode | null>(null);
  let result = $state<ProgressResult | null>(null);

  const nick = $derived(app.settings.oldNicks.find((o) => o.uuid === uuid)?.nick ?? "");
  const profile = $derived(app.profileById(profileId));
  const outcome = $derived(result ? progressOutcome(result) : null);
  const title = $derived(
    outcome ? t(outcome === "failed" ? "oldNicks.failedTitle" : outcome === "empty" ? "oldNicks.emptyTitle" : "oldNicks.doneTitle") : t(app.bringNick?.intro ? "oldNicks.title" : "oldNicks.titleBring"),
  );
  const summary = $derived.by(() => {
    if (!result) return "";
    if (outcome === "done") return t("oldNicks.done", { n: result.worlds, nick, to: app.activeAccount?.nick ?? "" });
    if (outcome === "partial") return t("oldNicks.partial", { n: result.worlds, skipped: result.skipped });
    if (outcome === "failed") return t("oldNicks.failed", { skipped: result.skipped });
    return t("oldNicks.empty", { nick, profile: profile?.name ?? "" });
  });

  $effect(() => {
    const b = app.bringNick;
    if (b && !el.open) {
      untrack(() => {
        uuid = b.uuid ?? pickOldNick(app.settings.oldNicks, app.activeAccount);
        profileId = app.activeProfile?.id ?? "";
        code = null;
        result = null;
      });
      el.showModal();
    } else if (!b && el?.open) {
      el.close();
      void keepFocus();
    }
  });

  function close() {
    if (!working) app.bringNick = null;
  }

  function signIn() {
    app.bringNick = null;
    app.openLogin(app.signIn === "expired" ? "again" : "plain");
  }

  async function submit(e: SubmitEvent) {
    e.preventDefault();
    if (result) return close();
    if (working || !uuid || !profileId || app.busy) return;
    working = true;
    code = null;
    try {
      result = await api.accountBringProgress(uuid, profileId);
    } catch (er) {
      code = toApiError(er).code;
      if (code === "auth_expired") app.expireActive();
    } finally {
      working = false;
      app.backupProgress = null;
      // На время переноса всё выключено, и фокус пропал: вернуть его на главную кнопку.
      await tick();
      if (el.open) el.querySelector<HTMLElement>("[type=submit]")?.focus();
    }
  }
</script>

<dialog
  bind:this={el}
  class="modal od"
  aria-labelledby="od-title"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el) close();
  }}
>
  {#if app.bringNick}
    <form class="body" onsubmit={submit}>
      <h2 class="title" id="od-title">{title}</h2>
      {#if result}
        <p class="text" role="status">{summary}</p>
        <div class="actions">
          {#if app.profiles.profiles.length > 1}<button type="button" class="btn btn-ghost" onclick={() => (result = null)}>{t("oldNicks.more")}</button>{/if}
          <button type="submit" class="btn btn-primary">{t("common.close")}</button>
        </div>
      {:else}
        {#if app.bringNick.intro}<p class="text">{t("oldNicks.lead", { nick: app.activeAccount?.nick ?? "" })}</p>{/if}
        <p class="text">{t("oldNicks.what")}</p>
        <p class="text strong">{t("oldNicks.first")}</p>

        <div class="pick">
          <label class="lbl">
            <span>{t("oldNicks.from")}</span>
            <select class="field" bind:value={uuid} disabled={working}>
              {#each app.settings.oldNicks as o (o.uuid)}<option value={o.uuid}>{o.nick}</option>{/each}
            </select>
          </label>
          <label class="lbl">
            <span>{t("oldNicks.profile")}</span>
            <select class="field" bind:value={profileId} disabled={working}>
              {#each app.profiles.profiles as p (p.id)}<option value={p.id}>{p.name}</option>{/each}
            </select>
          </label>
        </div>

        <div class="state" aria-live="polite">
          {#if working}
            <span class="caption truncate-1">{app.backupProgress?.profileId === profileId ? t("oldNicks.copying", { name: app.backupProgress.world }) : t("oldNicks.working")}</span>
          {:else if code}
            <span class="field-error">{errorText({ code, message: "" })}</span>
            {#if isAuthCode(code)}<button type="button" class="link" onclick={signIn}>{t("launchErr.action.login")}</button>{/if}
          {:else if app.busy}
            <span class="caption">{t("errors.game_running")}</span>
          {/if}
        </div>

        <div class="actions">
          <button type="button" class="btn btn-ghost" disabled={working} onclick={close}>{app.bringNick.intro ? t("oldNicks.notNow") : t("common.cancel")}</button>
          <button type="submit" class="btn btn-primary" disabled={working || app.busy || !uuid || !profileId}>{working ? tk("oldNicks.working") : t("oldNicks.go")}</button>
        </div>
      {/if}
    </form>
  {/if}
</dialog>

<style>
  .od {
    width: min(500px, calc(100vw - 48px));
  }
  .body {
    display: flex;
    flex-direction: column;
    padding: 24px 24px 20px;
  }
  .title {
    margin: 0 0 12px;
    font-family: var(--font-display);
    font-size: 20px;
    font-weight: 600;
    line-height: 1.25;
    letter-spacing: -0.02em;
  }
  .text {
    margin: 0 0 10px;
    color: var(--dust);
    font-size: 14px;
    line-height: 1.55;
  }
  .strong {
    color: var(--bone);
  }
  .pick {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 12px;
    margin-top: 8px;
  }
  .lbl {
    display: flex;
    flex-direction: column;
    gap: 8px;
    color: var(--dust);
    font-size: 13px;
    font-weight: 500;
  }
  .state {
    display: flex;
    align-items: center;
    gap: 12px;
    min-height: 20px;
    margin-top: 12px;
  }
  .state .field-error {
    margin: 0;
  }
  .link {
    padding: 0;
    border: 0;
    background: none;
    color: var(--acc-text);
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 12px;
  }
  .actions .btn-primary {
    height: 40px;
    padding: 0 18px;
    font-size: 14px;
  }
</style>
