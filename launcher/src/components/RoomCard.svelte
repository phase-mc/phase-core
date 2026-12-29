<script lang="ts">
  // Игра с другом: своя открытая комната, мир друга или поле для приглашения.
  import { AppWindow, Copy, LogIn, Plus, UsersRound } from "@lucide/svelte";
  import { api, toApiError } from "../lib/api";
  import { t } from "../lib/i18n/index.svelte";
  import { friendProfile } from "../lib/room";
  import { app, errorText } from "../lib/stores/app.svelte";

  let invite = $state("");
  let err = $state<string | null>(null);
  let opening = $state(false);

  const room = $derived(app.lanSession);
  const mine = $derived(room?.role === "guest" ? friendProfile(room, app.profiles.profiles, app.profiles.activeId) : null);

  async function open() {
    opening = true;
    err = null;
    try {
      await api.lanJoin(invite.trim());
      invite = "";
      app.toast("ok", t("network.room.opened"));
      void app.refreshLan();
    } catch (e) {
      const { code } = toApiError(e);
      err = code === "invalid_input" ? t("network.room.notInvite") : code === "not_found" ? t("network.room.noLan") : errorText(e);
    } finally {
      opening = false;
    }
  }

  async function copy(link: string) {
    try {
      await navigator.clipboard.writeText(link);
      app.toast("ok", t("network.room.copied"));
    } catch {
      app.toast("error", t("network.room.copyFailed"));
    }
  }

  function showLan() {
    api.lanLaunch().then((s) => (app.lan = s)).catch((e) => app.fail(e));
  }
</script>

<div class="card card-pad room" class:live={room !== null}>
  {#if room?.role === "host"}
    <div class="text">
      <h2 class="title"><span class="dot" class:dot-ok={room.worldOpen} class:dot-warn={!room.worldOpen}></span>{room.worldOpen ? t("network.room.hostTitle") : t("network.room.closedTitle")}</h2>
      <p class="muted">{!room.worldOpen ? t("network.room.closed") : room.link ? t("network.room.hostD") : room.invite === "off" ? t("network.room.off") : room.invite === "unavailable" ? t("network.room.unavailable") : t("network.room.pending")}</p>
      <div class="facts caption">
        {#if room.code}<span class="code mono selectable">{room.code}</span>{/if}
        <span class="num">{room.maxPlayers ? t("network.room.players", { n: room.players, max: room.maxPlayers }) : t("network.room.playersOnly", { n: room.players })}</span>
      </div>
      {#if room.waiting}<p class="wait" role="status">{t("network.room.waiting", { n: room.waiting })}</p>{/if}
    </div>
    <div class="acts">
      {#if room.link}
        {@const link = room.link}
        <button class="btn" class:btn-primary={!room.waiting} class:btn-secondary={room.waiting > 0} onclick={() => copy(link)}><Copy size={16} />{t("network.room.copy")}</button>
      {/if}
      <button class="btn" class:btn-primary={room.waiting > 0} class:btn-secondary={!room.waiting} onclick={showLan}><AppWindow size={16} />{t("network.room.show")}</button>
    </div>
  {:else if room?.role === "guest"}
    <div class="text">
      <h2 class="title"><span class="dot" class:dot-ok={room.online} class:dot-warn={!room.online}></span><span class="truncate-1">{room.world || t("network.room.friendWorld")}</span></h2>
      <p class="muted">
        {#if !room.online}{t("network.room.lost")}
        {:else if app.game.phase !== "idle"}{t("network.room.inList")}
        {:else if !mine}{t("network.room.needProfile", { v: room.mcVersion ?? "" })}
        {:else}{t("network.room.ready", { name: mine.name })}{/if}
      </p>
      <div class="facts caption">
        {#if room.hostName}<span>{t("network.room.host", { name: room.hostName })}</span>{/if}
        {#if room.mcVersion}<span class="mono">Minecraft {room.mcVersion}</span>{/if}
      </div>
    </div>
    <div class="acts">
      {#if mine}
        <button class="btn btn-primary" disabled={!room.online || app.game.phase !== "idle"} onclick={() => app.playFriend()}><LogIn size={16} />{t("network.room.enter")}</button>
      {:else}
        <button class="btn btn-primary" onclick={() => app.newProfile(room.mcVersion)}><Plus size={16} />{t("network.room.create", { v: room.mcVersion ?? "" })}</button>
      {/if}
    </div>
  {:else}
    <div class="text">
      <h2 class="title"><UsersRound size={19} />{t("network.room.inviteTitle")}</h2>
      <p class="muted">{t("network.room.inviteD")}</p>
    </div>
    <form
      class="join"
      onsubmit={(e) => {
        e.preventDefault();
        if (invite.trim()) void open();
      }}
    >
      <input
        bind:value={invite}
        class="field"
        maxlength={200}
        spellcheck="false"
        autocomplete="off"
        placeholder={t("network.room.placeholder")}
        aria-label={t("network.room.placeholder")}
        aria-invalid={err ? "true" : "false"}
        aria-describedby={err ? "room-err" : undefined}
        oninput={() => (err = null)}
      />
      <button class="btn btn-secondary" type="submit" disabled={opening || !invite.trim()}><LogIn size={16} />{t("network.room.open")}</button>
      {#if err}<div class="field-error" id="room-err" role="alert">{err}</div>{/if}
    </form>
  {/if}
</div>

<style>
  .room {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    align-items: center;
    gap: 16px 24px;
  }
  .room.live {
    background:
      radial-gradient(420px 220px at 100% 50%, color-mix(in srgb, var(--acc) 9%, transparent), transparent 70%),
      var(--surface-1);
  }
  .text {
    min-width: 0;
  }
  .title {
    display: flex;
    align-items: center;
    gap: 10px;
    margin: 0;
    font: 600 19px/1.3 var(--font-display);
    letter-spacing: -0.02em;
  }
  .text p {
    max-width: 560px;
    margin: 6px 0 0;
    font-size: 14px;
  }
  .text .wait {
    color: var(--acc-text);
    font-weight: 600;
  }
  .facts {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    gap: 4px 14px;
    margin-top: 10px;
  }
  .code {
    color: var(--bone);
    font-size: 17px;
    letter-spacing: 0.06em;
  }
  .acts {
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
  }
  .join {
    display: grid;
    grid-column: 1 / -1;
    grid-template-columns: minmax(0, 1fr) auto;
    gap: 8px;
  }
  .join .field-error {
    grid-column: 1 / -1;
  }
</style>
