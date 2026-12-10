<script lang="ts">
  import { Languages, Maximize2, Minimize2, Monitor } from "@lucide/svelte";
  import Segmented from "../../components/ui/Segmented.svelte";
  import Switch from "../../components/ui/Switch.svelte";
  import { t } from "../../lib/i18n/index.svelte";
  import { app } from "../../lib/stores/app.svelte";
  import { clampResolution } from "../../lib/validate";

  let width = $state(app.settings.window.width);
  let height = $state(app.settings.window.height);

  const PRESETS = [
    [1280, 720],
    [1600, 900],
    [1920, 1080],
    [2560, 1440],
  ] as const;

  function commit(w = width, h = height) {
    const r = clampResolution(Number(w), Number(h));
    width = r.width;
    height = r.height;
    const cur = app.settings.window;
    if (cur.width !== r.width || cur.height !== r.height) void app.updateSettings({ window: { ...cur, ...r } });
  }
</script>

<div class="card card-pad">
  <div class="head">
    <span class="hicon"><Monitor size={18} /></span>
    <div class="grow">
      <h2 class="section-title">{t("settings.game.resolution")}</h2>
      <p class="caption">{t("settings.game.resolutionD")}</p>
    </div>
  </div>
  <div class="res">
    <label class="dim">
      <span class="caption">{t("settings.game.width")}</span>
      <input class="field mono num" type="number" min="640" max="7680" bind:value={width} onchange={() => commit()} disabled={app.settings.window.fullscreen} />
    </label>
    <span class="x">×</span>
    <label class="dim">
      <span class="caption">{t("settings.game.height")}</span>
      <input class="field mono num" type="number" min="480" max="4320" bind:value={height} onchange={() => commit()} disabled={app.settings.window.fullscreen} />
    </label>
    <div class="chips">
      {#each PRESETS as [w, h] (w)}
        <button
          class="chip pchip mono"
          class:on={app.settings.window.width === w && app.settings.window.height === h}
          disabled={app.settings.window.fullscreen}
          onclick={() => commit(w, h)}>{w}×{h}</button
        >
      {/each}
    </div>
  </div>
</div>

<div class="card rows">
  <div class="row">
    <span class="ricon"><Maximize2 size={17} /></span>
    <div class="grow">
      <div class="rtitle">{t("settings.game.fullscreen")}</div>
      <div class="caption">{t("settings.game.fullscreenD")}</div>
    </div>
    <Switch
      checked={app.settings.window.fullscreen}
      label={t("settings.game.fullscreen")}
      onchange={(v) => app.updateSettings({ window: { ...app.settings.window, fullscreen: v } })}
    />
  </div>
  <div class="row">
    <span class="ricon"><Minimize2 size={17} /></span>
    <div class="grow">
      <div class="rtitle">{t("settings.game.minimize")}</div>
      <div class="caption">{t("settings.game.minimizeD")}</div>
    </div>
    <Switch checked={app.settings.minimizeOnLaunch} label={t("settings.game.minimize")} onchange={(v) => app.updateSettings({ minimizeOnLaunch: v })} />
  </div>
  <div class="row">
    <span class="ricon"><Languages size={17} /></span>
    <div class="grow">
      <div class="rtitle">{t("settings.game.language")}</div>
      <div class="caption">{t("settings.game.languageD")}</div>
    </div>
    <Segmented
      size="sm"
      options={[
        { value: "ru", label: "Русский" },
        { value: "en", label: "English" },
      ]}
      value={app.settings.language}
      onchange={(v) => app.setLanguage(v)}
      label={t("settings.game.language")}
    />
  </div>
</div>

<style>
  .head {
    display: flex;
    align-items: center;
    gap: 12px;
    margin-bottom: 16px;
  }
  .head p {
    margin: 2px 0 0;
  }
  .hicon,
  .ricon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .ricon {
    background: var(--fill-2);
    color: var(--bone);
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .res {
    display: flex;
    flex-wrap: wrap;
    align-items: flex-end;
    gap: 10px;
  }
  .dim {
    display: flex;
    flex-direction: column;
    gap: 6px;
    width: 120px;
  }
  .x {
    padding-bottom: 10px;
    color: var(--ash);
  }
  .chips {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    margin-left: 8px;
    padding-bottom: 6px;
  }
  .pchip {
    height: 28px;
    font-size: 11.5px;
    cursor: pointer;
    border: 0;
    transition:
      box-shadow var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .pchip:hover:not(:disabled) {
    box-shadow: inset 0 0 0 1px var(--line-strong);
    color: var(--bone);
  }
  .pchip.on {
    box-shadow: inset 0 0 0 1px var(--acc);
    color: var(--bone);
  }
  .pchip:disabled {
    cursor: default;
    opacity: 0.5;
  }
  input[type="number"]::-webkit-inner-spin-button {
    appearance: none;
  }
  .rows {
    display: flex;
    flex-direction: column;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 14px;
    padding: 16px 20px;
    border-bottom: 1px solid var(--line);
  }
  .row:last-child {
    border-bottom: 0;
  }
  .rtitle {
    font-size: 14px;
    font-weight: 600;
  }
</style>
