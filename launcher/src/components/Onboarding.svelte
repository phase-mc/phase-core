<script lang="ts">
  // Первый запуск (нет ников): лист из трёх шагов — ник, акцент, готово → «Играть».
  import { ArrowLeft, Check, UserRound, X } from "@lucide/svelte";
  import { tick } from "svelte";
  import { expoOut } from "svelte/easing";
  import { fade } from "svelte/transition";
  import { ACCENTS } from "../lib/accents";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";
  import { motion } from "../lib/ticker";
  import MicrosoftLogin from "./MicrosoftLogin.svelte";
  import { nickError } from "../lib/validate";
  import Moon from "./ui/Moon.svelte";

  let step = $state(1);
  let nick = $state("");
  let nickErr = $state<string | null>(null);
  let saving = $state(false);
  let input = $state<HTMLInputElement | null>(null);
  let sheet = $state<HTMLElement | null>(null);

  const profile = $derived(app.activeProfile);

  function slide(_node: HTMLElement) {
    if (motion.reduced) return { duration: 160, css: (k: number) => `opacity: ${k}` };
    return { duration: 320, easing: expoOut, css: (k: number) => `transform: translateX(${(1 - k) * 48}px); opacity: ${Math.min(1, k * 1.6)}` };
  }

  $effect(() => {
    if (!app.onboardingOpen) return;
    void step;
    void tick().then(() => (step === 1 ? input?.focus() : sheet?.focus()));
  });

  function close() {
    app.onboardingOpen = false;
    void app.takeIntent();
  }

  async function submitNick(e: SubmitEvent) {
    e.preventDefault();
    const err = nickError(nick);
    if (err) {
      nickErr = t(err);
      return;
    }
    const n = nick.trim();
    saving = true;
    try {
      if (!app.settings.accounts.some((a) => a.nick.toLowerCase() === n.toLowerCase())) await app.accountAdd(n);
      await app.accountSetActive(app.settings.accounts.find((a) => a.nick.toLowerCase() === n.toLowerCase())?.nick ?? n);
      nickErr = null;
      step = 2;
    } catch (er) {
      nickErr = errorText(er);
    } finally {
      saving = false;
    }
  }

  function play() {
    close();
    app.goto("play");
    void app.play();
  }

  function onkeydown(e: KeyboardEvent) {
    if (e.key === "Escape") {
      e.stopPropagation();
      close();
    }
  }
</script>

{#if app.onboardingOpen}
  <div class="scrim" role="presentation" transition:fade={{ duration: 180 }}></div>
  <div class="sheet" role="dialog" aria-modal="true" aria-labelledby="ob-title" tabindex="-1" bind:this={sheet} transition:slide {onkeydown}>
    <header class="ohead">
      <div class="steps" aria-label={t("onboarding.step", { n: step })}>
        {#each [1, 2, 3] as n (n)}
          <Moon phase={n < step ? 1 : n === step ? 0.5 : 0} size={14} radius={6} dark="var(--mark-dark)" lit={n <= step ? "var(--acc)" : "var(--bone)"} duration={320} />
        {/each}
        <span class="mono stepn">{t("onboarding.step", { n: step })}</span>
      </div>
      <button class="icon-btn" onclick={close} aria-label={t("onboarding.later")} title={t("onboarding.later")}><X size={18} /></button>
    </header>

    {#key step}
      <div class="body" in:fade={{ duration: 200 }}>
        {#if step === 1}
          <div class="eyebrow">{t("onboarding.eyebrow")}</div>
          <h2 class="title" id="ob-title">{t("onboarding.s1Title")}</h2>
          <p class="lead">{t("onboarding.s1Lead")}</p>
          <form class="nickform" onsubmit={submitNick}>
            <div class="field-icon">
              <UserRound size={16} />
              <input
                bind:this={input}
                class="field big"
                bind:value={nick}
                placeholder={t("onboarding.nickPlaceholder")}
                maxlength={16}
                spellcheck="false"
                autocomplete="off"
                aria-label={t("onboarding.nickPlaceholder")}
                aria-invalid={nickErr ? "true" : "false"}
                oninput={() => (nickErr = null)}
              />
            </div>
            {#if nickErr}<div class="field-error">{nickErr}</div>{/if}
            <MicrosoftLogin wide onDone={() => (step = 2)} />
            <p class="caption">{t("settings.accounts.note")}</p>
            <div class="actions">
              <button class="btn btn-primary" type="submit" disabled={saving}>{t("onboarding.next")}</button>
            </div>
          </form>
        {:else if step === 2}
          <div class="eyebrow">{t("onboarding.eyebrow")}</div>
          <h2 class="title" id="ob-title">{t("onboarding.s2Title")}</h2>
          <p class="lead">{t("onboarding.s2Lead")}</p>
          <div class="accents" role="radiogroup" aria-label={t("settings.appearance.accent")}>
            {#each ACCENTS as a (a.id)}
              {@const on = app.settings.accent === a.id}
              <button class="acc" class:on role="radio" aria-checked={on} style:--c={a.color} onclick={() => app.updateSettings({ accent: a.id })}>
                <span class="sw">{#if on}<Check size={16} strokeWidth={2.6} />{/if}</span>
                <span class="an">{tk(`settings.appearance.accents.${a.id}`)}</span>
              </button>
            {/each}
          </div>
          <div class="actions">
            <button class="btn btn-ghost" onclick={() => (step = 1)}><ArrowLeft size={16} />{t("onboarding.back")}</button>
            <button class="btn btn-primary" onclick={() => (step = 3)}>{t("onboarding.next")}</button>
          </div>
        {:else}
          <div class="eyebrow">{t("onboarding.eyebrow")}</div>
          <h2 class="title" id="ob-title">{t("onboarding.s3Title", { nick: app.activeAccount?.nick ?? "" })}</h2>
          <p class="lead">{t("onboarding.s3Lead", { profile: profile?.name ?? "" })}</p>
          <div class="actions">
            <button class="btn btn-ghost" onclick={() => (step = 2)}><ArrowLeft size={16} />{t("onboarding.back")}</button>
            <span class="grow"></span>
            <button class="btn btn-secondary" onclick={close}>{t("onboarding.look")}</button>
            <button class="btn btn-primary" onclick={play} disabled={!profile || app.busy}>
              <Moon phase={0.68} size={20} radius={8.6} dark="transparent" ring="color-mix(in srgb, currentColor 40%, transparent)" ringWidth={1.3} lit="currentColor" />
              {t("play.play")}
            </button>
          </div>
        {/if}
      </div>
    {/key}
  </div>
{/if}

<style>
  .scrim {
    position: fixed;
    inset: var(--top-h) 0 0 0;
    z-index: 50;
    background: var(--scrim);
  }
  .sheet {
    position: fixed;
    top: var(--top-h);
    right: 0;
    bottom: 0;
    z-index: 51;
    display: flex;
    flex-direction: column;
    width: min(560px, calc(100vw - 64px));
    outline: none;
    background: var(--surface-1);
    box-shadow:
      var(--shadow-pop),
      inset 1px 0 0 var(--line);
  }
  .ohead {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 20px 20px 0 40px;
  }
  .steps {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .stepn {
    margin-left: 6px;
    color: var(--ash);
    font-size: 11.5px;
    letter-spacing: 0.06em;
  }
  .body {
    display: flex;
    flex-direction: column;
    padding: 12vh 40px 32px;
  }
  .title {
    margin: 16px 0 0;
    font: 600 34px/1.12 var(--font-display);
    letter-spacing: -0.02em;
  }
  .lead {
    margin: 14px 0 0;
    color: var(--dust);
    font-size: 15px;
    line-height: 1.6;
  }
  .nickform {
    display: flex;
    flex-direction: column;
    gap: 10px;
    margin-top: 28px;
  }
  .field.big {
    height: 48px;
    font-size: 16px;
  }
  .actions {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-top: 32px;
  }
  .nickform .actions {
    margin-top: 18px;
  }
  .grow {
    flex: 1;
  }
  .accents {
    display: grid;
    grid-template-columns: repeat(5, minmax(0, 1fr));
    gap: 10px;
    margin-top: 28px;
  }
  .acc {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 10px;
    padding: 16px 4px 12px;
    border: 0;
    border-radius: var(--r-card);
    background: var(--surface-2);
    color: var(--dust);
    font-size: 13px;
    cursor: pointer;
    transition:
      box-shadow var(--dur) var(--ease),
      transform var(--dur) var(--ease);
  }
  .acc:hover {
    transform: translateY(-2px);
  }
  .acc.on {
    color: var(--bone);
    box-shadow: inset 0 0 0 1.5px var(--c);
  }
  .sw {
    display: grid;
    place-items: center;
    width: 34px;
    height: 34px;
    border-radius: 9999px;
    background: var(--c);
    color: #1a1307;
  }
</style>
