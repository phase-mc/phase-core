<script lang="ts">
  // Шапка 64px над левой панелью разделов: знак с фазой и словесный знак, по центру поиск-палитра Ctrl+K,
  // справа статус Phase LAN, аккаунт и кнопки окна. Разделы и «Настройки» — в левой панели (Rail).
  // Шапка прозрачная и тащит окно: пустые места помечены data-tauri-drag-region.
  import { Check, ChevronDown, Copy, Download, LogIn, LogOut, Plus, Search, Settings, UserRound } from "@lucide/svelte";
  import { onMount } from "svelte";
  import { onWindowResized, windowAction, windowIsMaximized } from "../lib/api";
  import { shortId } from "../lib/format";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { app } from "../lib/stores/app.svelte";
  import Logo from "./Logo.svelte";
  import SkinHead from "./SkinHead.svelte";
  import Popover from "./ui/Popover.svelte";

  // art — под шапкой скриншот-фон: текст светлый в обеих темах.
  let { markPhase = 0.68, art = false }: { markPhase?: number; art?: boolean } = $props();

  let accountPop: Popover;
  let maximized = $state(false);
  let copied = $state(false);

  const lanState = $derived(!app.lan ? "unknown" : app.lan.running ? "running" : app.lan.installed ? "installed" : "missing");

  onMount(() => {
    let off: (() => void) | undefined;
    windowIsMaximized().then((m) => (maximized = m));
    onWindowResized(async () => (maximized = await windowIsMaximized())).then((u) => (off = u));
    // Статус Phase LAN — при возвращении в окно, без фонового опроса.
    const onFocus = () => app.ready && void app.refreshLan();
    window.addEventListener("focus", onFocus);
    return () => {
      off?.();
      window.removeEventListener("focus", onFocus);
    };
  });

  async function copyId() {
    const id = app.activeAccount?.uuid;
    if (!id || !(await app.copyText(id))) return;
    copied = true;
    setTimeout(() => (copied = false), 1600);
  }

  /** Пока никто не вошёл, меню показывать нечего: кнопка сразу открывает вход. */
  function account(e: MouseEvent & { currentTarget: HTMLElement }) {
    if (app.activeAccount) accountPop.toggle(e.currentTarget);
    else app.openLogin("plain");
  }
</script>

<header class="hdr" class:on-art={art} data-tauri-drag-region>
  <div class="brand" data-tauri-drag-region>
    <Logo size={26} phase={markPhase} duration={600} />
    <span class="word" data-tauri-drag-region>PHASE <span class="core">CORE</span></span>
  </div>

  <div class="spacer" data-tauri-drag-region></div>

  {#if app.ready}
    <button class="search" onclick={() => (app.paletteOpen = true)} aria-haspopup="dialog" aria-keyshortcuts="Control+K" title={t("top.searchHint")}>
      <Search size={16} />
      <span class="slabel">{t("top.search")}</span>
      <span class="slabel short">{t("top.searchShort")}</span>
      <kbd>Ctrl K</kbd>
    </button>
  {/if}

  <div class="spacer" data-tauri-drag-region></div>

  {#if app.ready}

    {#if app.update}
      <button class="upd" disabled={app.updatePercent !== null || app.game.phase !== "idle"} onclick={() => app.installLauncherUpdate()}>
        <Download size={14} />
        {app.updatePercent !== null
          ? t("update.loading", { n: app.updatePercent })
          : t(app.update.canInstall ? "update.chip" : "update.chipPage", { v: app.update.version })}
      </button>
    {/if}
    <button class="lan" onclick={() => app.goto("network")} title={tk(`top.lan.${lanState}`)} aria-label={tk(`top.lan.${lanState}`)}>
      <span class="ldot" data-state={lanState}></span>
      <span class="ltext"><span class="lpre">Phase</span> LAN</span>
    </button>

    <button class="account" class:out={!app.activeAccount} onclick={account} aria-haspopup={app.activeAccount ? "true" : "dialog"} aria-expanded={app.activeAccount ? "false" : undefined} title={app.signIn === "expired" ? t("account.needsLogin") : t("top.account")}>
      {#if app.activeAccount}
        <SkinHead size={28} rounded={8} />
        <span class="nick truncate-1">{app.activeAccount.nick}</span>
        {#if app.signIn === "expired"}<span class="dot dot-warn"></span><span class="sr-only">{t("account.needsLogin")}</span>{/if}
        <ChevronDown size={14} />
      {:else}
        <LogIn size={16} />
        <span class="nick truncate-1">{t(app.signIn === "closed" ? "top.noLogin" : "top.signIn")}</span>
      {/if}
    </button>
  {/if}

  <div class="win" role="group">
    <button class="wbtn" onclick={() => windowAction("minimize")} aria-label={t("win.minimize")} title={t("win.minimize")}>
      <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true"><path d="M2 6h8" /></svg>
    </button>
    <button
      class="wbtn"
      onclick={() => windowAction("toggleMaximize")}
      aria-label={maximized ? t("win.restore") : t("win.maximize")}
      title={maximized ? t("win.restore") : t("win.maximize")}
    >
      <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true">
        {#if maximized}
          <rect x="1.6" y="3.6" width="6.8" height="6.8" rx="1.5" />
          <path d="M4.1 1.6h4.3a2 2 0 0 1 2 2v4.3" />
        {:else}
          <rect x="2" y="2" width="8" height="8" rx="1.5" />
        {/if}
      </svg>
    </button>
    <button class="wbtn close" onclick={() => windowAction("close")} aria-label={t("win.close")} title={t("win.close")}>
      <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true"><path d="M2.5 2.5l7 7M9.5 2.5l-7 7" /></svg>
    </button>
  </div>
</header>

<Popover bind:this={accountPop} placement="bottom-end" width={320} label={t("top.account")}>
  {#snippet children(close)}
    {#if app.activeAccount}
      {@const me = app.activeAccount}
      <div class="acc">
        <div class="acc-head">
          <SkinHead size={44} rounded={10} />
          <div class="acc-id">
            <div class="acc-nick truncate-1">{me.nick}</div>
            <div class="acc-sub">
              {#if me.needsLogin}<span class="badge badge-warn">{t("account.needsLogin")}</span>{/if}
              <button class="idcopy mono" onclick={copyId} title={t("account.copyId")}>
                {shortId(me.uuid)}
                {#if copied}<Check size={12} />{:else}<Copy size={12} />{/if}
              </button>
            </div>
          </div>
        </div>

        {#if app.signIn === "closed"}
          <p class="caption acc-note">{t("play.signInClosed")}</p>
        {:else if me.needsLogin}
          <div class="acc-again">
            <button
              class="btn btn-accent btn-sm btn-block"
              onclick={() => {
                close();
                app.openLogin("again", true);
              }}><LogIn size={15} />{t("account.signInAgain")}</button
            >
          </div>
        {/if}

        <div class="acc-section">
          <div class="menu-head">{t("account.accounts")}</div>
          <div class="acc-list">
            {#each app.settings.accounts as a (a.uuid)}
              {@const on = a.uuid === app.settings.activeAccount}
              <button class="menu-item" aria-pressed={on} onclick={() => app.accountSetActive(a.uuid)}>
                <span class="dot" class:dot-ok={on && !a.needsLogin} class:dot-warn={a.needsLogin}></span>
                <span class="truncate-1 grow">{a.nick}</span>
                {#if a.needsLogin}<span class="caption">{t("account.needsLogin")}</span>{/if}
                {#if on}<Check size={15} />{/if}
              </button>
            {/each}
          </div>
          {#if app.signIn !== "closed"}
            <button
              class="menu-item"
              onclick={() => {
                close();
                app.openLogin("add");
              }}
            >
              <Plus size={15} />{t("account.add")}
            </button>
          {/if}
        </div>

        <div class="menu acc-foot">
          <button
            class="menu-item"
            onclick={() => {
              app.openSettings("accounts");
              close();
            }}
          >
            <UserRound size={16} />{t("account.manage")}
          </button>
          <button
            class="menu-item"
            onclick={() => {
              app.openSettings();
              close();
            }}
          >
            <Settings size={16} />{t("account.settings")}
          </button>
          <button
            class="menu-item danger"
            onclick={() => {
              close();
              void app.signOut(me);
            }}
          >
            <LogOut size={16} />{t("account.signOut")}
          </button>
        </div>
      </div>
    {/if}
  {/snippet}
</Popover>

<style>
  .hdr {
    position: absolute;
    top: 0;
    right: 0;
    left: 0;
    z-index: 30;
    display: flex;
    align-items: center;
    gap: 10px;
    height: var(--top-h);
    /* Знак стоит ровно над центром левой панели. */
    padding: 0 12px 0 calc((var(--rail-w) - 26px) / 2);
    color: var(--bone);
    white-space: nowrap;
  }
  .brand {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 12px;
    width: 220px;
  }
  .word {
    font: 600 14px/1 var(--font-display);
    letter-spacing: 0.14em;
  }
  .core {
    color: var(--ash);
    font-weight: 500;
  }

  .spacer {
    flex: 1;
    align-self: stretch;
    min-width: 8px;
  }

  .search {
    display: flex;
    flex-shrink: 1;
    align-items: center;
    gap: 10px;
    width: 340px;
    min-width: 0;
    height: 38px;
    padding: 0 8px 0 13px;
    border: 0;
    border-radius: var(--r-control);
    background: color-mix(in srgb, var(--surface-1) 66%, transparent);
    box-shadow: inset 0 0 0 1px var(--line);
    backdrop-filter: blur(18px) saturate(1.1);
    color: var(--ash);
    font-size: 13.5px;
    text-align: left;
    cursor: pointer;
    transition:
      box-shadow var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .search:hover {
    color: var(--dust);
    box-shadow: inset 0 0 0 1px var(--line-strong);
  }
  .search :global(svg) {
    flex-shrink: 0;
  }
  .slabel {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .upd {
    display: flex;
    align-items: center;
    gap: 7px;
    height: 32px;
    padding: 0 11px;
    border: 0;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
    font-size: 13px;
    font-weight: 600;
    white-space: nowrap;
    cursor: pointer;
    transition: background-color var(--dur) var(--ease);
  }
  .upd:hover:not(:disabled) {
    background: color-mix(in srgb, var(--acc) 24%, transparent);
  }
  .upd:disabled {
    cursor: default;
    opacity: 0.7;
  }
  .lan {
    display: flex;
    align-items: center;
    gap: 8px;
    height: 38px;
    padding: 0 12px;
    border: 0;
    border-radius: var(--r-control);
    background: none;
    color: var(--dust);
    font-size: 13px;
    cursor: pointer;
    transition:
      background-color var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .lan:hover {
    background: var(--fill-2);
    color: var(--bone);
  }
  .ldot {
    width: 7px;
    height: 7px;
    border-radius: 9999px;
    background: var(--faint);
  }
  .ldot[data-state="running"] {
    background: var(--ok);
    box-shadow: 0 0 0 3px color-mix(in srgb, var(--ok) 16%, transparent);
  }
  .ldot[data-state="installed"] {
    background: var(--warn);
  }
  .ldot[data-state="missing"],
  .ldot[data-state="unknown"] {
    background: none;
    box-shadow: inset 0 0 0 1.5px var(--faint);
  }

  .account {
    display: flex;
    flex-shrink: 1;
    align-items: center;
    gap: 10px;
    min-width: 0;
    height: 40px;
    padding: 0 10px 0 6px;
    border: 0;
    border-radius: var(--r-control);
    background: none;
    color: var(--bone);
    font-size: 14px;
    font-weight: 600;
    cursor: pointer;
    transition: background-color var(--dur) var(--ease);
  }
  .account:hover,
  .account:global([aria-expanded="true"]) {
    background: var(--fill-2);
  }
  .account.out {
    padding: 0 14px 0 12px;
  }
  .account :global(svg) {
    flex-shrink: 0;
    color: var(--dust);
  }
  .nick {
    max-width: 140px;
  }

  .win {
    display: flex;
    flex-shrink: 0;
    margin-left: 4px;
  }
  .wbtn {
    display: grid;
    place-items: center;
    width: 44px;
    height: 32px;
    border: 0;
    border-radius: var(--r-inner);
    background: none;
    color: var(--dust);
    cursor: pointer;
    transition:
      background-color var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .wbtn svg {
    overflow: visible;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.3;
    stroke-linecap: round;
    stroke-linejoin: round;
  }
  .wbtn:hover {
    background: var(--fill-2);
    color: var(--bone);
  }
  .wbtn.close:hover {
    background: var(--close-hover);
    color: #fff;
  }

  .slabel.short {
    display: none;
  }

  /* Уже окно — компактнее: короткий поиск, «LAN» без «Phase»; ещё уже — поиск иконкой, без словесного знака. */
  @media (max-width: 1399px) {
    .brand {
      width: auto;
    }
    .search {
      width: 220px;
    }
    .slabel {
      display: none;
    }
    .slabel.short {
      display: block;
    }
    .lpre {
      display: none;
    }
    .lan {
      padding: 0 10px;
    }
    .nick {
      max-width: 120px;
    }
  }
  @media (max-width: 1099px) {
    .search {
      width: 38px;
      padding: 0;
      justify-content: center;
    }
    .slabel.short,
    .search kbd {
      display: none;
    }
  }
  @media (max-width: 1180px) {
    .nick {
      max-width: 84px;
    }
  }

  .menu-head {
    padding: 10px 10px 6px;
    color: var(--ash);
    font: 600 10.5px var(--font-mono);
    letter-spacing: 0.1em;
    text-transform: uppercase;
  }
  .acc-head {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 16px 16px 14px;
    border-bottom: 1px solid var(--line);
    background: radial-gradient(240px 120px at 100% 0%, var(--acc-tint), transparent 70%);
  }
  .acc-id {
    min-width: 0;
  }
  .acc-nick {
    font-size: 16px;
    font-weight: 600;
  }
  .acc-sub {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-top: 4px;
  }
  .idcopy {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    height: 22px;
    padding: 0 7px;
    border: 0;
    border-radius: var(--r-chip);
    background: var(--fill-1);
    color: var(--dust);
    font-size: 11.5px;
    cursor: pointer;
  }
  .idcopy:hover {
    background: var(--fill-2);
    color: var(--bone);
  }
  .acc-section {
    padding: 6px 8px 10px;
    border-bottom: 1px solid var(--line);
  }
  .acc-list {
    display: flex;
    flex-direction: column;
    max-height: 150px;
    overflow-y: auto;
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .acc-note {
    margin: 0;
    padding: 12px 16px;
    border-bottom: 1px solid var(--line);
  }
  .acc-again {
    padding: 12px 16px;
    border-bottom: 1px solid var(--line);
  }
  .acc-list .caption {
    font-weight: 400;
  }
  .acc-foot {
    padding: 6px;
  }
</style>
