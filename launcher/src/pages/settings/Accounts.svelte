<script lang="ts">
  import { Check, Copy, Info, Plus, Trash2, UserRound } from "@lucide/svelte";
  import MicrosoftLogin from "../../components/MicrosoftLogin.svelte";
  import { formatAgo } from "../../lib/format";
  import { t } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";
  import { toneOf } from "../../lib/tone";
  import { nickError } from "../../lib/validate";

  let nick = $state("");
  let error = $state<string | null>(null);
  let copied = $state<string | null>(null);

  async function add(e: SubmitEvent) {
    e.preventDefault();
    const err = nickError(nick);
    if (err) {
      error = t(err);
      return;
    }
    if (app.settings.accounts.some((a) => a.nick.toLowerCase() === nick.trim().toLowerCase())) {
      error = t("validate.nickDuplicate");
      return;
    }
    try {
      await app.accountAdd(nick);
      nick = "";
      error = null;
    } catch (er) {
      error = errorText(er);
    }
  }

  async function remove(n: string, licensed: boolean) {
    const texts = licensed
      ? { title: t("settings.accounts.removeMsTitle", { nick: n }), body: t("settings.accounts.removeMsBody"), confirmText: t("settings.accounts.signOut") }
      : { title: t("settings.accounts.removeTitle", { nick: n }), body: t("settings.accounts.removeBody") };
    if (!(await app.confirm(texts))) return;
    await app.accountRemove(n);
  }

  async function copy(uuid: string) {
    try {
      await navigator.clipboard.writeText(uuid);
      copied = uuid;
      setTimeout(() => (copied = null), 1500);
    } catch {
      app.toast("error", t("errors.unknown"));
    }
  }

  const hue = (s: string) => [...s].reduce((h, c) => (h * 31 + c.charCodeAt(0)) % 360, 7);
  const tone = (s: string) => toneOf(hue(s));
</script>

<div class="card card-pad">
  <h2 class="section-title">{t("settings.sections.accounts")}</h2>
  <p class="caption lead2">{t(app.microsoftAvailable ? "settings.accounts.lead" : "settings.accounts.leadOffline")}</p>

  <form class="add" onsubmit={add}>
    <div class="field-icon grow">
      <UserRound size={16} />
      <input
        class="field"
        placeholder={t("settings.accounts.placeholder")}
        bind:value={nick}
        maxlength={16}
        spellcheck="false"
        aria-invalid={error ? "true" : "false"}
        oninput={() => (error = null)}
      />
    </div>
    <button class="btn btn-secondary" type="submit"><Plus size={16} />{t("settings.accounts.add")}</button>
  </form>
  {#if error}<div class="field-error">{error}</div>{/if}
  <div class="mslogin"><MicrosoftLogin /></div>

  <div class="list">
    {#if app.settings.accounts.length === 0}
      <div class="empty">
        <div class="etitle">{t("settings.accounts.empty")}</div>
        <div class="caption">{t("settings.accounts.emptyD")}</div>
      </div>
    {:else}
      {#each app.settings.accounts as a (a.nick)}
        {@const active = a.nick === app.settings.activeAccount}
        <div class="row" class:active>
          <span class="avatar" style:--tone={tone(a.nick)}>{a.nick.slice(0, 1).toUpperCase()}</span>
          <div class="info">
            <div class="name">
              <span class="truncate-1">{a.nick}</span>
              {#if a.kind === "microsoft"}<span class="badge badge-soft">{t("account.license")}</span>{/if}
              {#if active}<span class="badge badge-ok">{t("common.active")}</span>{/if}
            </div>
            <button class="uuid mono" onclick={() => copy(a.uuid)} title={t("account.copyId")}>
              <span class="uuid-text">{a.kind === "microsoft" ? "UUID" : t("settings.accounts.uuid")}: {a.uuid}</span>
              {#if copied === a.uuid}<Check size={12} />{:else}<Copy size={12} />{/if}
            </button>
          </div>
          <span class="caption when">{formatAgo(a.addedAt)}</span>
          {#if !active}
            <button class="btn btn-secondary btn-sm" onclick={() => app.accountSetActive(a.nick)}>{t("common.makeActive")}</button>
          {/if}
          <button class="icon-btn danger" onclick={() => remove(a.nick, a.kind === "microsoft")} aria-label={t("common.delete")} title={t("common.delete")}><Trash2 size={16} /></button>
        </div>
      {/each}
    {/if}
  </div>

  <div class="note caption"><Info size={14} />{t("settings.accounts.note")}</div>
</div>

<style>
  .lead2 {
    margin: 4px 0 16px;
  }
  .add {
    display: flex;
    gap: 8px;
  }
  .mslogin {
    margin-top: 8px;
  }
  .mslogin:empty {
    display: none;
  }
  .grow {
    flex: 1;
  }
  .list {
    display: flex;
    flex-direction: column;
    margin-top: 16px;
    border: 1px solid var(--line);
    border-radius: var(--r-card);
    overflow: hidden;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 12px;
    min-height: 62px;
    padding: 10px 12px;
    border-bottom: 1px solid var(--line);
  }
  .row:last-child {
    border-bottom: 0;
  }
  .row.active {
    background: color-mix(in srgb, var(--acc) 6%, transparent);
    box-shadow: inset 2px 0 0 var(--acc);
  }
  .avatar {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-control);
    background: color-mix(in srgb, var(--tone) 16%, var(--surface-2));
    box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--tone) 28%, transparent);
    color: color-mix(in srgb, var(--tone) 70%, var(--bone));
    font-weight: 600;
  }
  .info {
    flex: 1;
    min-width: 0;
  }
  .name {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 14.5px;
    font-weight: 600;
  }
  .uuid {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    max-width: 100%;
    margin-top: 2px;
    padding: 0;
    overflow: hidden;
    border: 0;
    background: none;
    color: var(--ash);
    font-size: 11px;
    white-space: nowrap;
    text-overflow: ellipsis;
    cursor: pointer;
  }
  .uuid :global(svg) {
    flex-shrink: 0;
  }
  .uuid-text {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .uuid:hover {
    color: var(--dust);
  }
  .when {
    flex-shrink: 0;
  }
  .empty {
    padding: 28px;
    text-align: center;
  }
  .etitle {
    font-size: 15px;
    font-weight: 600;
  }
  .note {
    display: flex;
    align-items: center;
    gap: 6px;
    margin-top: 14px;
  }
</style>
