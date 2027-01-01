<script lang="ts">
  // Вход Microsoft: что нужно, ход входа по шагам или ошибка со следующим шагом. Стоит в окне входа и в первом запуске.
  import { Check, Copy, ExternalLink } from "@lucide/svelte";
  import { tick } from "svelte";
  import { i18n, t, tk } from "../lib/i18n/index.svelte";
  import { describeLoginError, LOGIN_STEPS } from "../lib/login";
  import { app } from "../lib/stores/app.svelte";
  import Moon from "./ui/Moon.svelte";

  let {
    lead,
    note = null,
    sheet = false,
    later,
    onlater,
  }: { lead: string; note?: string | null; sheet?: boolean; later: string; onlater: () => void } = $props();

  let root: HTMLElement;
  let copied = $state(false);

  const view = $derived(app.login);
  const at = $derived(LOGIN_STEPS.indexOf(view.step));
  const failure = $derived(view.phase === "error" ? describeLoginError(view.code) : null);

  // Кнопка, по которой нажали, сменилась другим видом: фокус остаётся здесь, а не теряется.
  let before = app.login.phase;
  $effect(() => {
    const now = view.phase;
    if (now === before) return;
    before = now;
    void tick().then(() => (now === "waiting" ? root : root?.querySelector<HTMLElement>("[data-first]"))?.focus());
  });

  async function copyLink() {
    if (!view.url || !(await app.copyText(view.url))) return;
    copied = true;
    setTimeout(() => (copied = false), 1600);
  }
</script>

{#snippet acts(label: string, login: boolean)}
  <div class="acts">
    {#if !sheet}<button type="button" class="btn btn-ghost" onclick={onlater}>{later}</button>{/if}
    <button type="button" class="btn btn-primary" data-first onclick={() => app.startLogin()}>{#if login}<ExternalLink size={16} />{/if}{label}</button>
    {#if sheet}<button type="button" class="btn btn-ghost" onclick={onlater}>{later}</button>{/if}
  </div>
{/snippet}

<div class="lp" class:sheet bind:this={root} tabindex="-1">
  {#if app.signIn === "closed"}
    <p class="text selectable">{t("login.closed")}</p>
    <div class="acts">
      <button type="button" class="btn btn-primary" data-first onclick={onlater}>{later}</button>
    </div>
  {:else if view.phase === "waiting"}
    <p class="sr-only" role="status">{tk(`login.step.${view.step}`)}</p>
    <ol class="steps">
      {#each LOGIN_STEPS as s, i (s)}
        <li class="step" class:now={i === at} class:next={i > at} aria-current={i === at ? "step" : undefined}>
          <span class="moon"><Moon phase={i < at ? 1 : i === at ? 0.5 : 0} size={18} radius={8} dark="var(--mark-dark)" lit={i <= at ? "var(--acc)" : "var(--bone)"} duration={320} /></span>
          <span class="stext">
            <span class="sname">{tk(`login.step.${s}`)}</span>
            {#if s === "browser" && i === at}
              <span class="caption">{t("login.browserHint")}</span>
              {#if view.url}
                <span class="caption nopage">
                  {t("login.noPage")}
                  <button type="button" class="link" onclick={copyLink}>
                    {#if copied}<Check size={13} />{t("login.copied")}{:else}<Copy size={13} />{t("login.copyLink")}{/if}
                  </button>
                </span>
              {/if}
            {/if}
          </span>
        </li>
      {/each}
    </ol>
    <div class="acts">
      <button type="button" class="btn btn-secondary" onclick={() => app.cancelLogin()}>{t("login.cancel")}</button>
    </div>
  {:else if failure}
    <div class="fail" role="alert">
      <div class="ftitle"><span class="dot dot-danger"></span>{tk(failure.titleKey)}</div>
      <p class="fhint selectable">{tk(failure.hintKey)}</p>
      <!-- Ответ службы лаунчер присылает только по-русски. -->
      {#if failure.generic && view.message && i18n.lang === "ru"}<p class="caption fhint selectable">{view.message}</p>{/if}
      {#if failure.site}
        <button type="button" class="link site" onclick={() => app.openMinecraftSite()}><ExternalLink size={13} />{t("launchErr.action.site")}</button>
      {/if}
    </div>
    {@render acts(t("login.retry"), false)}
  {:else}
    <p class="text">{lead}</p>
    {#if note}<p class="text">{note}</p>{/if}
    {@render acts(t("login.ms"), true)}
  {/if}
</div>

<style>
  .lp {
    display: flex;
    flex-direction: column;
    outline: none;
  }
  .text {
    margin: 0 0 10px;
    color: var(--dust);
    font-size: 14px;
    line-height: 1.55;
  }
  .acts {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 14px;
  }
  .acts .btn {
    height: 40px;
    padding: 0 18px;
    font-size: 14px;
  }

  .steps {
    display: flex;
    flex-direction: column;
    gap: 14px;
    min-height: 152px;
    margin: 4px 0 0;
    padding: 0;
    list-style: none;
  }
  .step {
    display: flex;
    gap: 12px;
  }
  .moon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    height: 22px;
  }
  .stext {
    display: flex;
    flex-direction: column;
    gap: 4px;
    min-width: 0;
  }
  .sname {
    color: var(--dust);
    font-size: 14.5px;
    line-height: 22px;
  }
  .step.now .sname {
    color: var(--bone);
    font-weight: 600;
  }
  .step.next .sname {
    color: var(--ash);
  }
  .nopage {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 2px 8px;
  }
  .link {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 2px 0;
    border: 0;
    background: none;
    color: var(--acc-text);
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
  }

  .ftitle {
    display: flex;
    align-items: baseline;
    gap: 10px;
    font-size: 15px;
    font-weight: 600;
  }
  .fhint {
    margin: 6px 0 0 18px;
    font-size: 14px;
    line-height: 1.55;
  }
  p.fhint:not(.caption) {
    color: var(--dust);
  }
  .caption.fhint {
    font-size: 12.5px;
    overflow-wrap: anywhere;
  }
  .site {
    margin: 10px 0 0 18px;
  }

  /* Лист первого запуска: крупнее, главная кнопка слева. */
  .sheet .text {
    margin: 14px 0 0;
    font-size: 15px;
    line-height: 1.6;
  }
  .sheet .steps,
  .sheet .fail {
    margin-top: 28px;
  }
  .sheet .acts {
    justify-content: flex-start;
    gap: 10px;
    margin-top: 32px;
  }
  .sheet .acts .btn-primary {
    height: 48px;
    padding: 0 22px;
    font-size: 15px;
  }
  .sheet .acts .btn-ghost,
  .sheet .acts .btn-secondary {
    height: 48px;
  }
</style>
