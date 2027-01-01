<script lang="ts">
  // Окно входа Microsoft: открывается кнопкой «Играть» без аккаунта, из меню аккаунта, настроек и палитры.
  import { tick } from "svelte";
  import { keepFocus } from "../lib/focus";
  import { t } from "../lib/i18n/index.svelte";
  import { app } from "../lib/stores/app.svelte";
  import LoginPanel from "./LoginPanel.svelte";

  let el: HTMLDialogElement;

  const again = $derived(app.loginFor === "again" || (app.loginFor === "play" && app.signIn === "expired"));
  const title = $derived(
    app.signIn === "closed" ? t("login.titleClosed") : again ? t("login.titleAgain") : app.loginFor === "add" ? t("login.titleAdd") : t("login.title"),
  );
  const lead = $derived(
    again
      ? t("login.again", { nick: app.loginNick })
      : app.loginFor === "add"
        ? t("login.add")
        : app.settings.oldNicks.length && app.signIn === "none"
          ? t("play.signInOld")
          : app.loginFor === "play"
            ? t("login.play")
            : null,
  );

  $effect(() => {
    if (app.loginFor && !el.open) {
      el.showModal();
      void tick().then(() => el.querySelector<HTMLElement>("[data-first]")?.focus());
    } else if (!app.loginFor && el?.open) {
      el.close();
      void keepFocus();
    }
  });
</script>

<dialog
  bind:this={el}
  class="modal ld"
  aria-labelledby="ld-title"
  oncancel={(e) => {
    e.preventDefault();
    app.closeLogin();
  }}
  onclick={(e) => {
    // Мимо окна легко попасть, возвращаясь из браузера: идущий вход от этого не отменяется.
    if (e.target === el && app.login.phase !== "waiting") app.closeLogin();
  }}
>
  {#if app.loginFor}
    <div class="body">
      <h2 class="title" id="ld-title">{title}</h2>
      <LoginPanel
        lead={lead ?? t("login.need")}
        note={lead && !again ? t("login.need") : null}
        later={app.signIn === "closed" ? t("login.gotIt") : t("login.later")}
        onlater={() => app.closeLogin()}
      />
    </div>
  {/if}
</dialog>

<style>
  .ld {
    width: min(460px, calc(100vw - 48px));
  }
  .body {
    padding: 24px 24px 20px;
  }
  .title {
    margin: 0 0 12px;
    font-family: var(--font-display);
    font-size: 20px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
</style>
