<script lang="ts">
  import { onMount, type Component } from "svelte";
  import Backdrop from "./components/Backdrop.svelte";
  import Dialogs from "./components/Dialogs.svelte";
  import Header from "./components/Header.svelte";
  import LoginDialog from "./components/LoginDialog.svelte";
  import Logo from "./components/Logo.svelte";
  import LogsModal from "./components/LogsModal.svelte";
  import PlaytimeDialog from "./components/PlaytimeDialog.svelte";
  import BringDialog from "./components/BringDialog.svelte";
  import DropZone from "./components/DropZone.svelte";
  import ChangeVersionDialog from "./components/ChangeVersionDialog.svelte";
  import ExportDialog from "./components/ExportDialog.svelte";
  import NewProfileDialog from "./components/NewProfileDialog.svelte";
  import OldNickDialog from "./components/OldNickDialog.svelte";
  import Onboarding from "./components/Onboarding.svelte";
  import Palette from "./components/Palette.svelte";
  import Rail from "./components/Rail.svelte";
  import TextMenu from "./components/TextMenu.svelte";
  import Toasts from "./components/Toasts.svelte";
  import { installAppGuards } from "./lib/appWindow";
  import { t } from "./lib/i18n/index.svelte";
  import { overallPercent } from "./lib/progress";
  import { app, PAGES, type Page } from "./lib/stores/app.svelte";
  import ModsPage from "./pages/ModsPage.svelte";
  import NetworkPage from "./pages/NetworkPage.svelte";
  import PlayPage from "./pages/PlayPage.svelte";
  import ProfilesPage from "./pages/ProfilesPage.svelte";
  import SettingsPage from "./pages/SettingsPage.svelte";
  import WardrobePage from "./pages/WardrobePage.svelte";

  // Знак при загрузке растёт от новолуния; при запуске игры — вместе с подготовкой, в игре — полнолуние.
  let bootPhase = $state(0);
  const markPhase = $derived(
    app.game.phase === "preparing" ? Math.max(0.04, overallPercent(app.progress) / 100) : app.game.phase === "running" ? 1 : bootPhase,
  );

  // Разделы собираются при первом открытии и дальше живут, пока открыто окно: переход между ними
  // не пересоздаёт раздел и не грузит его данные заново — скрытый раздел просто не показывается.
  const PAGE_VIEWS: Record<Page, Component> = {
    play: PlayPage,
    mods: ModsPage,
    profiles: ProfilesPage,
    wardrobe: WardrobePage,
    network: NetworkPage,
    settings: SettingsPage,
  };
  const ORDER: Page[] = [...PAGES, "settings"];
  let visited = $state<Partial<Record<Page, boolean>>>({});
  $effect(() => {
    if (app.ready && !visited[app.page]) visited[app.page] = true;
  });

  let textMenu: TextMenu;
  const art = $derived(app.page === "play" && app.artBackdrop);

  // Комната Phase LAN: файл маленький, читается раз в две секунды, пока раздел с ней на экране.
  $effect(() => {
    if (!app.ready) return;
    void app.page;
    void app.refreshRoom();
    const timer = setInterval(() => void app.refreshRoom(), 2000);
    return () => clearInterval(timer);
  });

  onMount(() => {
    requestAnimationFrame(() => (bootPhase = 0.68));
    void app.init();
    const offGuards = installAppGuards({
      devtools: import.meta.env.DEV,
      onTextMenu: (x, y, area) => textMenu.openAt(x, y, area),
    });
    const onKey = (e: KeyboardEvent) => {
      if (!(e.ctrlKey || e.metaKey) || e.altKey || e.shiftKey || !app.ready) return;
      // Ctrl+K и Ctrl+F — «Найти или запустить».
      if (e.code === "KeyK" || e.code === "KeyF") {
        e.preventDefault();
        app.paletteOpen = e.code === "KeyF" ? true : !app.paletteOpen;
        return;
      }
      if (e.code === "Comma") {
        e.preventDefault();
        app.openSettings();
        return;
      }
      const n = Number(e.key);
      if (n >= 1 && n <= PAGES.length) {
        e.preventDefault();
        app.goto(PAGES[n - 1]);
      }
    };
    // Окно снова в фокусе — файлы профиля могли поменять в проводнике: списки перечитаются тихо.
    const onFocus = () => {
      if (app.ready) app.contentVersion++;
    };
    window.addEventListener("keydown", onKey);
    window.addEventListener("focus", onFocus);
    return () => {
      offGuards();
      window.removeEventListener("keydown", onKey);
      window.removeEventListener("focus", onFocus);
    };
  });
</script>

<Backdrop mode={app.page === "play" ? "scene" : app.page === "wardrobe" ? "plain" : "service"} />

<div class="shell">
  <main class="host">
    {#if !app.ready}
      <div class="boot">
        <Logo size={56} phase={bootPhase} duration={900} />
        {#if app.bootError}
          <div class="boot-title">{t("app.bootError")}</div>
          <div class="caption">{app.bootError}</div>
          <button class="btn btn-secondary" onclick={() => app.init()}>{t("common.retry")}</button>
        {:else}
          <div class="boot-title">{t("app.bootLoading")}</div>
        {/if}
      </div>
    {:else}
      {#each ORDER as p (p)}
        {#if app.page === p || visited[p]}
          {@const View = PAGE_VIEWS[p]}
          <div class="page" data-page={p} class:shown={app.page === p}>
            <View />
          </div>
        {/if}
      {/each}
    {/if}
  </main>
  {#if app.ready}
    <Rail {art} />
  {/if}
  <Header {markPhase} {art} />
</div>

<Onboarding />
<Palette />
<Toasts />
<Dialogs />
<LoginDialog />
<OldNickDialog />
<LogsModal />
<PlaytimeDialog />
<NewProfileDialog />
<ExportDialog />
<ChangeVersionDialog />
<BringDialog />
<DropZone />
<TextMenu bind:this={textMenu} />

<style>
  .shell {
    position: relative;
    z-index: 1;
    height: 100vh;
  }
  .host {
    position: absolute;
    inset: 0;
    overflow: hidden;
  }
  /* Шапка и левая панель лежат поверх разделов; «Играть» уходит фоном под них, остальные начинаются правее и ниже. */
  .page {
    position: absolute;
    inset: 0;
    z-index: 1;
    display: none;
    flex-direction: column;
    min-height: 0;
    padding: var(--top-h) 0 0 var(--rail-w);
  }
  .page.shown {
    display: flex;
    animation: page-show 180ms var(--ease) backwards;
  }
  .page[data-page="play"] {
    padding: 0;
  }
  .boot {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 14px;
    height: 100%;
    padding-bottom: var(--top-h);
    text-align: center;
  }
  .boot-title {
    font-family: var(--font-display);
    font-size: 17px;
    font-weight: 600;
    letter-spacing: -0.01em;
  }
</style>
