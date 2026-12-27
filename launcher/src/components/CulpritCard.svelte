<script lang="ts">
  // Поиск виновного мода: шаг за шагом половина модов выключена, игрок отвечает, осталась ли проблема.
  import { Check, SearchCheck } from "@lucide/svelte";
  import { api, type CulpritSearch, type Profile } from "../lib/api";
  import { t } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";

  let { profile }: { profile: Profile } = $props();

  let search = $state<CulpritSearch | null>(null);
  let working = $state(false);
  let list = $state(false);
  let error = $state<string | null>(null);
  let shownFor = "";

  const locked = $derived(working || (app.busy && app.game.profileId === profile.id));
  const names = $derived(search?.found?.join(", ") ?? "");

  $effect(() => {
    const id = profile.id;
    void app.overviewVersion;
    let alive = true;
    if (shownFor !== id) {
      // Другой профиль: чужой поиск не показываем ни на миг.
      shownFor = id;
      search = null;
      list = false;
    }
    error = null;
    api
      .culpritState(id)
      .then((s) => alive && (search = s))
      .catch((e) => {
        if (!alive) return;
        search = null;
        error = errorText(e);
      });
    return () => {
      alive = false;
    };
  });

  async function run(fn: () => Promise<CulpritSearch | null | void>) {
    if (locked) return;
    const id = profile.id;
    working = true;
    try {
      const next = (await fn()) ?? null;
      if (profile.id === id) search = next;
      app.overviewVersion++;
    } catch (e) {
      app.fail(e);
    } finally {
      working = false;
    }
  }
</script>

{#if search}
  <div class="card cul" aria-live="polite">
    <div class="head">
      <span class="icon"><SearchCheck size={18} /></span>
      <div class="grow">
        <h3 class="section-title">{search.found ? t("culprit.foundTitle") : t("culprit.title")}</h3>
        <p class="caption">
          {#if search.found}
            {search.found.length > 1 ? t("culprit.foundMany", { names }) : t("culprit.foundOne", { name: names })}
          {:else}
            {t("culprit.step", { n: search.step, left: search.stepsLeft })}
          {/if}
        </p>
      </div>
    </div>
    {#if !search.found}
      <p class="ask">{t("culprit.ask")}</p>
      <div class="acts">
        <button class="btn btn-secondary btn-sm" disabled={locked} onclick={() => run(() => api.culpritAnswer(profile.id, true))}>{t("culprit.bad")}</button>
        <button class="btn btn-secondary btn-sm" disabled={locked} onclick={() => run(() => api.culpritAnswer(profile.id, false))}>{t("culprit.good")}</button>
        <button class="btn btn-ghost btn-sm" onclick={() => (list = !list)} aria-expanded={list}>{t("culprit.list")}</button>
        <button class="btn btn-ghost btn-sm stop" disabled={locked} onclick={() => run(() => api.culpritFinish(profile.id, false))}>{t("culprit.stop")}</button>
      </div>
      {#if list}
        <div class="cols">
          <div>
            <div class="caption ct">{t("culprit.on")}</div>
            {#each search.on as n, i (i)}<div class="truncate-1">{n}</div>{/each}
          </div>
          <div>
            <div class="caption ct">{t("culprit.off")}</div>
            {#each search.off as n, i (i)}<div class="truncate-1">{n}</div>{/each}
          </div>
        </div>
      {/if}
    {:else}
      <p class="ask">{t("culprit.check")}</p>
      <div class="acts">
        <button class="btn btn-accent btn-sm" disabled={locked} onclick={() => run(() => api.culpritFinish(profile.id, true))}><Check size={15} />{t("culprit.keepOff")}</button>
        <button class="btn btn-ghost btn-sm" disabled={locked} onclick={() => run(() => api.culpritFinish(profile.id, false))}>{t("culprit.turnOn")}</button>
      </div>
    {/if}
    {#if search.unread.length}<p class="caption unread">{t("culprit.unread", { names: search.unread.join(", ") })}</p>{/if}
  </div>
{:else if error}
  <div class="card card-pad ask">{error}</div>
{/if}

<style>
  .cul {
    padding: 18px 20px;
    box-shadow: var(--selected);
  }
  .head {
    display: flex;
    align-items: center;
    gap: 14px;
  }
  .icon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 38px;
    height: 38px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .grow .caption {
    margin: 3px 0 0;
  }
  .ask {
    margin: 14px 0 0;
    color: var(--dust);
    font-size: 14px;
    line-height: 1.55;
  }
  .card-pad {
    margin: 0;
  }
  .unread {
    margin: 12px 0 0;
  }
  .acts {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    margin-top: 12px;
  }
  .stop {
    margin-left: auto;
  }
  .cols {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 24px;
    max-height: 220px;
    margin-top: 14px;
    padding-top: 14px;
    overflow-y: auto;
    border-top: 1px solid var(--line);
    font-size: 13.5px;
    line-height: 1.8;
  }
  .cols > div {
    min-width: 0;
  }
  .ct {
    margin-bottom: 4px;
  }
</style>
