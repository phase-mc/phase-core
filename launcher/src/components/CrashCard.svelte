<script lang="ts">
  // Разбор краша профиля: что упало, подозреваемый мод, обратимое «Отключить мод» (.jar.disabled).
  // crash = null — отчёта нет, но запуск закрылся с ошибкой: честно отправляем в логи.
  import { X } from "@lucide/svelte";
  import { api, type CrashInfo, type SuspectMod } from "../lib/api";
  import { t } from "../lib/i18n/index.svelte";
  import { app } from "../lib/stores/app.svelte";
  import { startCulpritSearch } from "../pages/profiles/actions";

  let {
    profileId,
    crash,
    ondismiss,
  }: { profileId: string; crash: CrashInfo | null; ondismiss?: () => void } = $props();

  /** Файл выключенного нами мода — для «Вернуть». */
  let disabledFile = $state<string | null>(null);
  let working = $state(false);

  const suspect = $derived<SuspectMod | null>(crash?.suspects.find((s) => s.file) ?? crash?.suspects[0] ?? null);
  const suspectName = $derived(suspect ? (suspect.name ?? suspect.id) : "");
  const others = $derived(crash ? crash.suspects.filter((s) => s !== suspect).map((s) => s.name ?? s.id) : []);
  const locked = $derived(app.busy && app.game.profileId === profileId);

  async function disable() {
    if (!suspect?.file || working) return;
    working = true;
    const file = suspect.file;
    const name = suspectName;
    try {
      const list = await api.contentSetEnabled(profileId, "mod", file, false);
      const off = list.find((i) => i.fileName === `${file}.disabled`) ?? list.find((i) => !i.enabled && i.fileName.startsWith(file));
      disabledFile = off?.fileName ?? `${file}.disabled`;
      app.overviewVersion++;
      app.toast("ok", t("crash.disabledToast", { name }), { label: t("crash.undo"), run: () => void restore(name) });
    } catch (e) {
      app.fail(e);
    } finally {
      working = false;
    }
  }

  async function restore(name = suspectName) {
    const file = disabledFile;
    if (!file) return;
    try {
      await api.contentSetEnabled(profileId, "mod", file, true);
      disabledFile = null;
      app.overviewVersion++;
      app.toast("ok", t("crash.restoredToast", { name }));
    } catch (e) {
      app.fail(e);
    }
  }

  async function findCulprit() {
    if (working || !(await startCulpritSearch(profileId))) return;
    ondismiss?.();
  }

  function openFolder() {
    api.openFolder(crash?.reportFile ? "game" : "logs", profileId).catch((e) => app.fail(e));
  }
</script>

<div class="crash" role="status">
  <div class="chead">
    <span class="dot dot-danger"></span>
    <span class="ctitle">{t("crash.title")}</span>
    {#if ondismiss}
      <button class="icon-btn x" onclick={ondismiss} aria-label={t("crash.hide")} title={t("crash.hide")}><X size={15} /></button>
    {/if}
  </div>
  <p class="ctext">
    {#if disabledFile}
      {t("crash.disabledNote", { name: suspectName })}
    {:else if suspect && !suspect.enabled}
      {t("crash.alreadyOff", { name: suspectName })}
    {:else if suspect}
      {t("crash.suspectBefore")}<span class="mono mod">{suspectName}</span>{t("crash.suspectAfter")}
      {#if others.length}{t("crash.others", { mods: others.join(", ") })}{/if}
    {:else if crash?.description}
      <span class="mono mod">{crash.description}</span>. {t("crash.noSuspect")}
    {:else}
      {t("crash.noReport")}
    {/if}
  </p>
  {#if crash?.requirement && !disabledFile}
    <p class="req mono clamp-2" title={crash.requirement}>{crash.requirement}</p>
  {/if}
  <div class="cact">
    {#if disabledFile}
      <button class="btn btn-secondary btn-sm" onclick={() => restore()} disabled={locked}>{t("crash.undo")}</button>
    {:else if suspect?.file && suspect.enabled}
      <button class="btn btn-secondary btn-sm" onclick={disable} disabled={working || locked} title={locked ? t("crash.locked") : undefined}>{t("crash.disable")}</button>
    {/if}
    {#if !suspect && !crash?.requirement}
      <button class="btn btn-secondary btn-sm" onclick={findCulprit} disabled={working || locked} title={locked ? t("crash.locked") : undefined}>{t("culprit.start")}</button>
    {/if}
    {#if crash}
      <button class="btn btn-ghost btn-sm" onclick={openFolder}>{t("crash.folder")}</button>
    {/if}
    <button class="btn btn-ghost btn-sm" onclick={() => app.openProfile(profileId, "logs")}>{t("crash.logs")}</button>
  </div>
</div>

<style>
  .crash {
    padding: 16px 18px;
    border-radius: var(--r-card);
    background: color-mix(in srgb, var(--danger) 7%, var(--surface-1));
    box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--danger) 26%, transparent);
  }
  .chead {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .ctitle {
    flex: 1;
    font-weight: 600;
  }
  .x {
    width: 26px;
    height: 26px;
    margin: -4px -6px -4px 0;
  }
  .ctext {
    margin: 8px 0 0;
    color: var(--dust);
    font-size: 13.5px;
    line-height: 1.5;
  }
  .mod {
    color: var(--bone);
    font-size: 12.5px;
  }
  .req {
    margin: 6px 0 0;
    color: var(--ash);
    font-size: 11.5px;
    line-height: 1.45;
  }
  .cact {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    margin-top: 12px;
  }
  .cact .btn {
    height: 34px;
  }
</style>
