<script lang="ts">
  // Профиль — файлом .mrpack: имя, настройки модов и честный итог, что ушло ссылками, а что лежит внутри.
  import { Check } from "@lucide/svelte";
  import { api, saveMrpack, type PackExportResult } from "../lib/api";
  import { t } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";
  import { nameError } from "../lib/validate";
  import Switch from "./ui/Switch.svelte";

  let el: HTMLDialogElement;
  let input = $state<HTMLInputElement | null>(null);
  let name = $state("");
  let configs = $state(false);
  let working = $state(false);
  let error = $state<string | null>(null);
  let result = $state<PackExportResult | null>(null);

  const id = $derived(app.exportProfile);

  $effect(() => {
    if (id && !el.open) {
      name = app.profileById(id)?.name ?? "";
      configs = false;
      error = null;
      result = null;
      el.showModal();
      requestAnimationFrame(() => input?.select());
    } else if (!id && el?.open) el.close();
  });

  function close() {
    if (!working) app.exportProfile = null;
  }

  /** Дата вместо номера: каждый новый файл модпака сам отличается от прошлого. */
  function today() {
    const d = new Date();
    return `${d.getFullYear()}.${d.getMonth() + 1}.${d.getDate()}`;
  }

  async function submit(e: SubmitEvent) {
    e.preventDefault();
    if (result) return close();
    const bad = nameError(name);
    error = bad ? t(bad) : null;
    if (bad || !id || working) return;
    const file = `${name.trim().replace(/[<>:"/\\|?*]/g, "").trim() || "modpack"}.mrpack`;
    const path = await saveMrpack(t("profiles.export.pickTitle"), file).catch(() => null);
    if (!path) return;
    working = true;
    try {
      result = await api.profileExportMrpack(id, path, name.trim(), today(), configs);
    } catch (er) {
      error = errorText(er);
    } finally {
      working = false;
    }
  }
</script>

<dialog
  bind:this={el}
  class="modal ex"
  aria-labelledby="ex-title"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el) close();
  }}
>
  {#if id}
    <form class="body" onsubmit={submit}>
      {#if result}
        <h2 class="title" id="ex-title">{t("profiles.export.done")}</h2>
        <p class="text">{t("profiles.export.linked", { n: result.linked })}</p>
        {#if result.inside.length}
          <div class="lbl">{t("profiles.export.inside")}</div>
          <ul class="files">
            {#each result.inside as f, i (i)}<li class="truncate-1">{f}</li>{/each}
          </ul>
          <p class="caption note">{t("profiles.export.insideD")}</p>
        {/if}
        {#if result.skipped.length}
          <div class="lbl">{t("profiles.export.skipped")}</div>
          <ul class="files">
            {#each result.skipped as f, i (i)}<li class="truncate-1">{f}</li>{/each}
          </ul>
        {/if}
        <div class="actions">
          <button type="submit" class="btn btn-primary"><Check size={16} />{t("common.close")}</button>
        </div>
      {:else}
        <h2 class="title" id="ex-title">{t("profiles.export.title")}</h2>
        <p class="text">{t("profiles.export.lead")}</p>
        <label class="lbl" for="ex-name">{t("profiles.export.name")}</label>
        <input
          id="ex-name"
          class="field"
          bind:this={input}
          bind:value={name}
          maxlength={32}
          spellcheck="false"
          disabled={working}
          aria-invalid={error ? "true" : "false"}
          oninput={() => (error = null)}
        />
        {#if error}<div class="field-error">{error}</div>{/if}
        <div class="opt">
          <div>
            <div class="otitle">{t("profiles.export.configs")}</div>
            <div class="caption">{t("profiles.export.configsD")}</div>
          </div>
          <Switch checked={configs} disabled={working} label={t("profiles.export.configs")} onchange={(v) => (configs = v)} />
        </div>
        <div class="actions">
          <button type="button" class="btn btn-ghost" disabled={working} onclick={close}>{t("common.cancel")}</button>
          <button type="submit" class="btn btn-primary" disabled={working}>{working ? t("profiles.export.working") : t("profiles.export.save")}</button>
        </div>
      {/if}
    </form>
  {/if}
</dialog>

<style>
  .ex {
    width: min(500px, calc(100vw - 48px));
  }
  .body {
    display: flex;
    flex-direction: column;
    padding: 24px 24px 20px;
  }
  .title {
    margin: 0 0 6px;
    font-family: var(--font-display);
    font-size: 20px;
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
    margin: 0 0 8px;
    color: var(--dust);
    font-size: 13px;
    font-weight: 500;
  }
  .opt {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 20px;
    margin-top: 18px;
  }
  .otitle {
    margin-bottom: 2px;
    font-size: 14px;
    font-weight: 600;
  }
  .files {
    max-height: 168px;
    margin: 0 0 10px;
    padding: 6px 14px;
    overflow-y: auto;
    border-radius: var(--r-control);
    background: var(--fill-1);
    font-size: 13.5px;
    line-height: 1.9;
    list-style: none;
  }
  .note {
    margin: 0;
    line-height: 1.5;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 22px;
  }
</style>
