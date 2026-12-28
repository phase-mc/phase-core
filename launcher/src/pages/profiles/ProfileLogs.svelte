<script lang="ts">
  // Логи профиля: во время игры — живой вывод, иначе — хвост logs/latest.log последнего запуска.
  import { Check, CircleAlert, Copy, FolderOpen, RefreshCw, ScrollText, Search } from "@lucide/svelte";
  import { tick } from "svelte";
  import { api, type Profile, type ProfileLog } from "../../lib/api";
  import { formatAgo, formatNumber } from "../../lib/format";
  import { t } from "../../lib/i18n/index.svelte";
  import { errorStarts, findLines, lineKind, nextOf } from "../../lib/logs";
  import { app, errorText } from "../../lib/stores/app.svelte";

  let { profile }: { profile: Profile } = $props();

  let saved = $state<ProfileLog | null>(null);
  let error = $state<string | null>(null);
  let loading = $state(false);
  let copied = $state(false);
  let box = $state<HTMLDivElement | null>(null);
  let follow = true;
  let query = $state("");
  let at = $state<number | null>(null);

  const live = $derived(app.game.phase === "running" && app.game.profileId === profile.id);
  const lines = $derived(live ? app.logs.map((l) => l.line) : (saved?.lines ?? []));

  async function load() {
    loading = true;
    error = null;
    try {
      saved = await api.profileLatestLog(profile.id);
    } catch (e) {
      error = errorText(e);
    } finally {
      loading = false;
    }
  }

  $effect(() => {
    void profile.id;
    // После выхода из игры перечитываем файл: в нём уже вся сессия.
    if (!live) void load();
  });

  $effect(() => {
    void lines.length;
    if (!follow || !box) return;
    tick().then(() => box && (box.scrollTop = box.scrollHeight));
  });

  function onscroll() {
    if (!box) return;
    follow = box.scrollHeight - box.scrollTop - box.clientHeight < 40;
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(lines.join("\n"));
      copied = true;
      setTimeout(() => (copied = false), 1600);
    } catch {
      app.toast("error", t("errors.unknown"));
    }
  }

  const errors = $derived(errorStarts(lines));
  const found = $derived(findLines(lines, query));

  /** К следующей строке списка: лог перестаёт прокручиваться сам, пока его не вернут в самый низ. */
  function jump(list: number[], back = false) {
    const next = nextOf(list, at, back);
    if (next === null || !box) return;
    at = next;
    follow = false;
    box.querySelector(`[data-i="${next}"]`)?.scrollIntoView({ block: "center" });
  }
</script>

<div class="pl">
  <div class="toolbar">
    <span class="state">
      {#if live}
        <span class="dot dot-ok"></span>{t("profiles.logs.live")}
      {:else if saved?.modifiedAt}
        <span class="dot"></span>{t("profiles.logs.last", { time: formatAgo(saved.modifiedAt) })}
      {:else if lines.length}
        <span class="dot"></span>{t("profiles.logs.lastUnknown")}
      {/if}
    </span>
    {#if lines.length}<span class="caption num">{t("profiles.logs.lines", { n: formatNumber(lines.length) })}</span>{/if}
    <span class="grow"></span>
    {#if errors.length}
      <button class="btn btn-secondary btn-sm" title={t("profiles.logs.toError")} onclick={() => jump(errors)}><CircleAlert size={14} />{t("profiles.logs.errors", { n: errors.length })}</button>
    {/if}
    {#if lines.length}
      <div class="field-icon find">
        <Search size={14} />
        <input
          class="field"
          placeholder={t("profiles.logs.find")}
          aria-label={t("profiles.logs.find")}
          spellcheck="false"
          bind:value={query}
          oninput={() => {
            at = null;
            jump(found);
          }}
          onkeydown={(e) => {
            if (e.key === "Enter") jump(found, e.shiftKey);
          }}
        />
        {#if query.trim()}<span class="hits caption num" aria-live="polite">{found.length && at !== null ? found.indexOf(at) + 1 : 0}/{found.length}</span>{/if}
      </div>
    {/if}
    {#if !live}
      <button class="btn btn-secondary btn-sm" disabled={loading} onclick={load}><RefreshCw size={14} />{t("profiles.logs.refresh")}</button>
    {/if}
    <button class="btn btn-secondary btn-sm" disabled={!lines.length} onclick={copy}>
      {#if copied}<Check size={14} />{t("profiles.logs.copied")}{:else}<Copy size={14} />{t("profiles.logs.copy")}{/if}
    </button>
    <button class="btn btn-secondary btn-sm" onclick={() => api.openFolder("logs", profile.id).catch((e) => app.fail(e))}>
      <FolderOpen size={14} />{t("profiles.logs.folder")}
    </button>
  </div>

  <div class="out mono selectable" bind:this={box} {onscroll}>
    {#if error}
      <div class="empty"><div class="etitle">{error}</div></div>
    {:else if lines.length === 0}
      <div class="empty">
        <span class="eicon"><ScrollText size={22} /></span>
        <div class="etitle">{t("profiles.logs.empty")}</div>
        <p class="caption">{t("profiles.logs.emptyD")}</p>
      </div>
    {:else}
      {#each lines as line, i (i)}
        <div class="line {lineKind(line)}" class:at={i === at} data-i={i}>{line}</div>
      {/each}
    {/if}
  </div>
</div>

<style>
  .pl {
    display: flex;
    flex-direction: column;
    gap: 12px;
    height: 100%;
    min-height: 0;
  }
  .toolbar {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .state {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    color: var(--bone);
    font-size: 13.5px;
    font-weight: 600;
  }
  .grow {
    flex: 1;
  }
  .pl {
    container-type: inline-size;
  }
  /* Узкий лист-инспектор: кнопки в две строки, поиск забирает остаток. */
  @container (max-width: 640px) {
    .toolbar {
      flex-wrap: wrap;
      gap: 8px;
    }
    .grow {
      flex: 1 0 100%;
      height: 0;
    }
    .toolbar .find {
      flex: 1;
      min-width: 150px;
    }
  }
  .find {
    position: relative;
    width: 190px;
  }
  .find .field {
    height: 32px;
    padding-right: 52px;
    font-size: 13px;
  }
  .hits {
    position: absolute;
    top: 50%;
    right: 10px;
    transform: translateY(-50%);
  }
  .line.at {
    background: var(--acc-tint);
  }
  .out {
    flex: 1;
    min-height: 0;
    padding: 12px 16px;
    overflow: auto;
    border: 1px solid var(--line);
    border-radius: var(--r-card);
    background: var(--night);
    font-size: 12px;
    line-height: 1.6;
  }
  .line {
    color: var(--bone);
    opacity: 0.86;
    white-space: pre-wrap;
    word-break: break-word;
  }
  .line.warn {
    color: var(--warn-text);
  }
  .line.err {
    color: var(--danger-text);
  }
  .empty {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    height: 100%;
    min-height: 220px;
    font-family: var(--font-ui);
    text-align: center;
  }
  .empty p {
    margin: 0;
  }
  .eicon {
    display: grid;
    place-items: center;
    width: 52px;
    height: 52px;
    border-radius: var(--r-card);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .etitle {
    font-size: 16px;
    font-weight: 600;
  }
</style>
