<script lang="ts">
  // Аккаунты Microsoft: вход, переключение, выход. Ниже — прежние ники, пока их прогресс не перенесён или не забыт.
  import { Check, Copy, LogIn, LogOut, Plus, X } from "@lucide/svelte";
  import { formatAgo } from "../../lib/format";
  import { t } from "../../lib/i18n/index.svelte";
  import { app } from "../../lib/stores/app.svelte";
  import { toneOf } from "../../lib/tone";

  let copied = $state<string | null>(null);

  async function copy(uuid: string) {
    if (!(await app.copyText(uuid))) return;
    copied = uuid;
    setTimeout(() => (copied = null), 1500);
  }

  const hue = (s: string) => [...s].reduce((h, c) => (h * 31 + c.charCodeAt(0)) % 360, 7);
  const tone = (s: string) => toneOf(hue(s));
  const closed = $derived(app.signIn === "closed");
</script>

<div class="card card-pad">
  <div class="top">
    <div class="ttext">
      <h2 class="section-title">{t("settings.sections.accounts")}</h2>
      <p class="caption lead2">{t(closed ? "login.closed" : "settings.accounts.lead")}</p>
    </div>
    {#if app.settings.accounts.length && !closed}
      <button class="btn btn-secondary" onclick={() => app.openLogin("add")}><Plus size={16} />{t("account.add")}</button>
    {/if}
  </div>

  {#if app.settings.accounts.length || !closed}
    <div class="list">
      {#if app.settings.accounts.length === 0}
        <div class="empty">
          <div class="etitle">{t("settings.accounts.empty")}</div>
          <div class="caption">{t("settings.accounts.emptyD")}</div>
          <button class="btn btn-primary" onclick={() => app.openLogin("plain", true)}><LogIn size={16} />{t("login.ms")}</button>
        </div>
      {/if}
      {#each app.settings.accounts as a (a.uuid)}
        {@const active = a.uuid === app.settings.activeAccount}
        <div class="row" class:active>
          <span class="avatar" style:--tone={tone(a.nick)}>{a.nick.slice(0, 1).toUpperCase()}</span>
          <div class="info">
            <div class="name">
              <span class="truncate-1">{a.nick}</span>
              {#if a.needsLogin}<span class="badge badge-warn">{t("account.needsLogin")}</span>{:else if active}<span class="badge badge-ok">{t("common.active")}</span>{/if}
            </div>
            <button class="uuid mono" onclick={() => copy(a.uuid)} title={t("account.copyId")}>
              <span class="uuid-text">UUID: {a.uuid}</span>
              {#if copied === a.uuid}<Check size={12} />{:else}<Copy size={12} />{/if}
            </button>
          </div>
          {#if !a.needsLogin}<span class="caption when">{formatAgo(a.addedAt)}</span>{/if}
          {#if a.needsLogin && !closed}
            <button class="btn btn-accent btn-sm" onclick={() => app.openLogin("again", true, a.nick)}>{t("account.signInAgain")}</button>
          {/if}
          {#if !active}
            <button class="btn btn-secondary btn-sm" onclick={() => app.accountSetActive(a.uuid)}>{t("common.makeActive")}</button>
          {/if}
          <button class="icon-btn danger" onclick={() => app.signOut(a)} aria-label="{t("account.signOut")}: {a.nick}" title={t("account.signOut")}><LogOut size={16} /></button>
        </div>
      {/each}
    </div>
  {/if}
</div>

{#if app.settings.oldNicks.length}
  <div class="card card-pad old">
    <h2 class="section-title">{t("oldNicks.section")}</h2>
    <p class="caption lead2">{t(app.activeAccount ? "oldNicks.sectionLead" : "oldNicks.sectionSignIn")}</p>
    <div class="list">
      {#each app.settings.oldNicks as o (o.uuid)}
        <div class="row slim">
          <span class="name grow"><span class="truncate-1">{o.nick}</span></span>
          {#if app.activeAccount}
            <button class="btn btn-secondary btn-sm" onclick={() => (app.bringNick = { intro: false, uuid: o.uuid })}>{t("oldNicks.go")}</button>
          {/if}
          <button class="icon-btn danger" onclick={() => app.forgetOldNick(o.uuid, o.nick)} aria-label="{t("oldNicks.forget")}: {o.nick}" title={t("oldNicks.forget")}><X size={16} /></button>
        </div>
      {/each}
    </div>
  </div>
{/if}

<style>
  .top {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 16px;
  }
  .lead2 {
    margin: 4px 0 0;
  }
  .old {
    margin-top: 16px;
  }
  .grow {
    flex: 1;
    min-width: 0;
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
  .row.slim {
    min-height: 52px;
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
  .empty .btn {
    margin-top: 16px;
  }
</style>
