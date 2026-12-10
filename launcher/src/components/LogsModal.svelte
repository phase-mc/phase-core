<script lang="ts">
  import { Check, Copy, FolderOpen, X } from "@lucide/svelte";
  import { tick } from "svelte";
  import { api } from "../lib/api";
  import { formatNumber } from "../lib/format";
  import { t } from "../lib/i18n/index.svelte";
  import { app } from "../lib/stores/app.svelte";
  import Switch from "./ui/Switch.svelte";

  let el: HTMLDialogElement;
  let box = $state<HTMLDivElement | null>(null);
  let onlyIssues = $state(false);
  let follow = true;
  let copied = $state(false);

  const ISSUE = /\b(WARN|ERROR|FATAL|Exception|Caused by)\b/;
  const lines = $derived(onlyIssues ? app.logs.filter((l) => l.stream === "err" || ISSUE.test(l.line)) : app.logs);

  $effect(() => {
    if (app.logsOpen && !el.open) {
      el.showModal();
      if (app.logs.length === 0)
        api
          .gameLogs()
          .then((ls) => {
            if (app.logs.length === 0 && ls.length) app.logs = ls.map((line) => ({ line, stream: "out", ts: 0 }));
          })
          .catch(() => {});
    } else if (!app.logsOpen && el?.open) el.close();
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
      await navigator.clipboard.writeText(lines.map((l) => l.line).join("\n"));
      copied = true;
      setTimeout(() => (copied = false), 1600);
    } catch {
      app.toast("error", t("errors.unknown"));
    }
  }

  function kind(line: string) {
    if (/\b(ERROR|FATAL)\b|Exception|Caused by/.test(line)) return "err";
    if (/\bWARN\b/.test(line)) return "warn";
    return "";
  }
</script>

<dialog
  bind:this={el}
  class="modal wide"
  oncancel={(e) => {
    e.preventDefault();
    app.logsOpen = false;
  }}
  onclick={(e) => {
    if (e.target === el) app.logsOpen = false;
  }}
>
  <div class="head">
    <div>
      <h2 class="title">{t("logs.title")}</h2>
      <div class="caption num">{t("logs.lines", { n: formatNumber(app.logs.length) })}</div>
    </div>
    <div class="tools">
      <label class="only">
        <Switch checked={onlyIssues} onchange={(v) => (onlyIssues = v)} label={t("logs.onlyIssues")} />
        <span>{t("logs.onlyIssues")}</span>
      </label>
      <button class="btn btn-secondary btn-sm" onclick={copy} disabled={lines.length === 0}>
        {#if copied}<Check size={15} />{t("common.copied")}{:else}<Copy size={15} />{t("logs.copy")}{/if}
      </button>
      <button class="btn btn-secondary btn-sm" onclick={() => api.openFolder("logs", app.game.profileId ?? app.profiles.activeId).catch((e) => app.fail(e))}>
        <FolderOpen size={15} />{t("logs.folder")}
      </button>
      <button class="icon-btn" onclick={() => (app.logsOpen = false)} aria-label={t("common.close")}><X size={18} /></button>
    </div>
  </div>
  <div class="log selectable mono" bind:this={box} {onscroll}>
    {#if lines.length === 0}
      <div class="empty">{t("logs.empty")}</div>
    {:else}
      {#each lines as l, i (i)}
        <div class="ln {kind(l.line)}">{l.line}</div>
      {/each}
    {/if}
  </div>
</dialog>

<style>
  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    padding: 18px 18px 14px 22px;
    border-bottom: 1px solid var(--line);
  }
  .title {
    margin: 0;
    font-family: var(--font-display);
    font-size: 18px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
  .tools {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .only {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-right: 6px;
    color: var(--dust);
    font-size: 12.5px;
    cursor: pointer;
  }
  .log {
    height: min(60vh, 520px);
    overflow: auto;
    padding: 12px 16px 16px;
    background: var(--night);
    font-size: 12px;
    line-height: 1.6;
  }
  .ln {
    color: var(--dust);
    white-space: pre-wrap;
    word-break: break-word;
  }
  .ln.warn {
    color: var(--warn-text);
  }
  .ln.err {
    color: var(--danger-text);
  }
  .empty {
    display: grid;
    height: 100%;
    place-items: center;
    color: var(--ash);
    font-family: var(--font-ui);
    font-size: 14px;
  }
</style>
