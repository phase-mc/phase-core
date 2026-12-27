<script lang="ts">
  // «Обновления с Modrinth»: проверка по кнопке (кэш на сессию), «Обновить» по одному и «Обновить все».
  // Те же данные и действия, что в списке модов раздела «Моды», — общий стор.
  import { ArrowRight, RefreshCw } from "@lucide/svelte";
  import type { Profile, UpdateItem } from "../../lib/api";
  import { t } from "../../lib/i18n/index.svelte";
  import { app, errorText } from "../../lib/stores/app.svelte";

  let { profile }: { profile: Profile } = $props();

  let error = $state<string | null>(null);
  let all = $state(false);

  const list = $derived<UpdateItem[] | undefined>(app.updates[profile.id]);
  const checking = $derived(!!app.updatesChecking[profile.id]);
  const locked = $derived(app.busy && app.game.profileId === profile.id);

  async function check() {
    error = null;
    try {
      await app.checkUpdates(profile.id);
    } catch (e) {
      error = errorText(e);
    }
  }

  async function updateOne(u: UpdateItem) {
    if (await app.updateMod(profile.id, u)) app.toast("ok", t("profiles.updates.done", { name: u.name, v: u.newVersion }));
  }

  async function updateAll() {
    all = true;
    let n = 0;
    for (const u of [...(list ?? [])]) if (await app.updateMod(profile.id, u)) n++;
    all = false;
    if (n) app.toast("ok", t("profiles.updates.allDone", { n }));
  }
</script>

<section class="upd">
  <div class="uhead">
    <h3 class="section-title">{t("profiles.updates.title")}</h3>
    <span class="grow"></span>
    {#if list && list.length > 1}
      <button class="link" onclick={updateAll} disabled={all || locked}>{t("profiles.updates.updateAll")}</button>
    {:else if list}
      <button class="icon-btn sm" onclick={check} disabled={checking} aria-label={t("profiles.updates.recheck")} title={t("profiles.updates.recheck")}>
        <RefreshCw size={14} />
      </button>
    {/if}
  </div>

  {#if !list}
    <div class="intro">
      <p class="caption">{t("profiles.updates.hint")}</p>
      <button class="btn btn-secondary btn-sm" onclick={check} disabled={checking}>
        {#if checking}{t("profiles.updates.checking")}{:else}{t("profiles.updates.check")}{/if}
      </button>
    </div>
    {#if error}<p class="err">{t("profiles.updates.error", { error })}</p>{/if}
  {:else if list.length === 0}
    <p class="caption fresh">{t("profiles.updates.none")}</p>
  {:else}
    {#if app.backupProgress?.profileId === profile.id}<p class="caption">{t("profiles.updates.backup", { name: app.backupProgress.world })}</p>{/if}
    {#if locked}<p class="caption">{t("profiles.updates.locked")}</p>{/if}
    <ul class="rows">
      {#each list as u (u.file)}
        <li class="row">
          <span class="name truncate-1" title={u.file}>{u.name}</span>
          <span class="ver mono">
            {#if u.currentVersion}<span class="old truncate-1">{u.currentVersion}</span><ArrowRight size={12} />{/if}
            <span class="new truncate-1">{u.newVersion}</span>
          </span>
          <button class="btn btn-ghost btn-sm upbtn" onclick={() => updateOne(u)} disabled={app.isUpdating(profile.id, u.file) || all || locked}>
            {app.isUpdating(profile.id, u.file) ? t("profiles.updates.updating") : t("profiles.updates.update")}
          </button>
        </li>
      {/each}
    </ul>
  {/if}
</section>

<style>
  .uhead {
    display: flex;
    align-items: center;
    min-height: 32px;
    margin-bottom: 4px;
  }
  .grow {
    flex: 1;
  }
  .link {
    padding: 4px 0;
    border: 0;
    background: none;
    color: var(--acc-text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }
  .link:disabled {
    opacity: 0.5;
    cursor: default;
  }
  .icon-btn.sm {
    width: 28px;
    height: 28px;
  }
  .intro {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .intro .caption {
    flex: 1;
    margin: 0;
  }
  .fresh {
    margin: 2px 0 0;
  }
  .err {
    margin: 8px 0 0;
    color: var(--danger-text);
    font-size: 12.5px;
  }
  .rows {
    margin: 0;
    padding: 0;
    list-style: none;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 12px;
    height: 40px;
    border-top: 1px solid var(--line);
    font-size: 13.5px;
  }
  .name {
    flex: 1;
    min-width: 0;
  }
  .ver {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    max-width: 46%;
    color: var(--dust);
    font-size: 12px;
  }
  .old {
    color: var(--ash);
  }
  .new {
    color: var(--bone);
  }
  .upbtn {
    height: 28px;
    padding: 0 10px;
  }
</style>
