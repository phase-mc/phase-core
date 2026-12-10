<script lang="ts">
  // «Вид»: тема, акцент, фон «Играть», меньше движения. Применяется сразу, сохраняется в настройках.
  import { Check, Image, Moon as MoonIcon, Palette, Sun, Wind } from "@lucide/svelte";
  import Segmented from "../../components/ui/Segmented.svelte";
  import Switch from "../../components/ui/Switch.svelte";
  import { ACCENTS } from "../../lib/accents";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { app } from "../../lib/stores/app.svelte";
</script>

<div class="card rows">
  <div class="row">
    <span class="ricon"><Palette size={18} /></span>
    <div class="grow">
      <div class="rtitle">{t("settings.appearance.theme")}</div>
      <p class="caption">{t("settings.appearance.themeD")}</p>
    </div>
    <Segmented
      options={[
        { value: "dark", label: t("settings.appearance.dark"), icon: MoonIcon },
        { value: "light", label: t("settings.appearance.light"), icon: Sun },
      ]}
      value={app.settings.theme}
      onchange={(v) => app.updateSettings({ theme: v })}
      label={t("settings.appearance.theme")}
    />
  </div>

  <div class="row">
    <span class="ricon"><span class="swatch"></span></span>
    <div class="grow">
      <div class="rtitle">{t("settings.appearance.accent")}</div>
      <p class="caption">{t("settings.appearance.accentD")}</p>
    </div>
    <div class="accents" role="radiogroup" aria-label={t("settings.appearance.accent")}>
      {#each ACCENTS as a (a.id)}
        {@const on = app.settings.accent === a.id}
        <button
          class="acc"
          role="radio"
          aria-checked={on}
          aria-label={tk(`settings.appearance.accents.${a.id}`)}
          title={tk(`settings.appearance.accents.${a.id}`)}
          style:--c={a.color}
          onclick={() => app.updateSettings({ accent: a.id })}
        >
          {#if on}<Check size={14} strokeWidth={2.6} />{/if}
        </button>
      {/each}
    </div>
  </div>

  <div class="row">
    <span class="ricon"><Image size={18} /></span>
    <div class="grow">
      <div class="rtitle">{t("settings.appearance.backdrop")}</div>
      <p class="caption">{t("settings.appearance.backdropD")}</p>
    </div>
    <Segmented
      options={[
        { value: "screenshots", label: t("settings.appearance.shots") },
        { value: "moon", label: t("settings.appearance.moon") },
      ]}
      value={app.settings.backdrop}
      onchange={(v) => app.updateSettings({ backdrop: v })}
      label={t("settings.appearance.backdrop")}
    />
  </div>

  <div class="row">
    <span class="ricon"><Wind size={18} /></span>
    <div class="grow">
      <div class="rtitle">{t("settings.appearance.motion")}</div>
      <p class="caption">{t("settings.appearance.motionD")}</p>
    </div>
    <Switch checked={app.reducedMotion} onchange={(v) => app.setReducedMotion(v)} label={t("settings.appearance.motion")} />
  </div>
</div>

<style>
  .rows {
    display: flex;
    flex-direction: column;
    padding: 4px 20px;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 14px;
    min-height: 76px;
    padding: 12px 0;
  }
  .row + .row {
    border-top: 1px solid var(--line);
  }
  .ricon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-control);
    background: var(--fill-1);
    color: var(--dust);
  }
  .swatch {
    width: 14px;
    height: 14px;
    border-radius: 9999px;
    background: var(--acc);
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .rtitle {
    font-size: 14.5px;
    font-weight: 600;
  }
  .caption {
    margin: 2px 0 0;
  }
  .accents {
    display: flex;
    gap: 10px;
  }
  .acc {
    display: grid;
    place-items: center;
    width: 30px;
    height: 30px;
    border: 0;
    border-radius: 9999px;
    background: var(--c);
    color: #1a1307;
    cursor: pointer;
    box-shadow: inset 0 0 0 1px rgba(0, 0, 0, 0.12);
    transition:
      transform var(--dur) var(--ease),
      box-shadow var(--dur) var(--ease);
  }
  .acc:hover {
    transform: scale(1.08);
  }
  .acc[aria-checked="true"] {
    box-shadow:
      0 0 0 2px var(--surface-1),
      0 0 0 3.5px var(--c);
  }
</style>
