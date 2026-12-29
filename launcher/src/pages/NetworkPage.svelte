<script lang="ts">
  import { Check, Download, ExternalLink, Gamepad2, Play, Puzzle, RefreshCw, Send, UsersRound } from "@lucide/svelte";
  import { untrack } from "svelte";
  import FriendsCard from "../components/FriendsCard.svelte";
  import RoomCard from "../components/RoomCard.svelte";
  import Switch from "../components/ui/Switch.svelte";
  import VoiceChatCard from "../components/VoiceChatCard.svelte";
  import { api, type LanStatus } from "../lib/api";
  import { formatClock } from "../lib/format";
  import { t } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";

  let status = $state<LanStatus | null>(null);
  let loading = $state(true);
  let launching = $state(false);
  let error = $state<string | null>(null);

  const profile = $derived(app.activeProfile);

  async function refresh() {
    loading = true;
    error = null;
    try {
      status = await api.lanStatus();
      app.lan = status;
    } catch (e) {
      error = errorText(e);
    } finally {
      loading = false;
    }
  }

  async function launch() {
    launching = true;
    try {
      status = await api.lanLaunch();
    } catch (e) {
      app.fail(e);
    } finally {
      launching = false;
    }
  }

  // Статус перечитывается тихо, когда раздел открывают и когда окно возвращается в фокус;
  // прежний статус остаётся на экране, скелетон — только при самой первой загрузке.
  const shown = $derived(app.page === "network");
  $effect(() => {
    if (!shown) return;
    untrack(() => void refresh());
    const onFocus = () => void refresh();
    window.addEventListener("focus", onFocus);
    return () => window.removeEventListener("focus", onFocus);
  });

  const lanState = $derived(!status ? "loading" : status.running || app.lanSession ? "running" : status.installed ? "installed" : "missing");
  const gameRunning = $derived(app.game.phase === "running");
  const hosting = $derived(app.lanSession?.role === "host" && app.lanSession.worldOpen);
  const joined = $derived(app.lanSession?.role === "host" && app.lanSession.players > 1);
</script>

<section class="net">
  <div class="wrap">
    <header class="nhead">
      <h1 class="page-title">{t("network.title")}</h1>
      <p class="lead sub">{t("network.lead")}</p>
    </header>

  <div class="cols">
  <div class="col">
    <RoomCard />

    <div class="hero card" data-state={lanState}>
      <div class="orb" aria-hidden="true">
        <span class="o-ring"></span>
        <span class="o-ring r2"></span>
        <span class="o-core"><UsersRound size={26} /></span>
      </div>
      <div class="hero-text">
        {#if !status}
          <span class="skeleton sk-t"></span>
          <span class="skeleton sk-s"></span>
        {:else}
          <div class="hstate">
            <span class="dot" class:dot-ok={lanState === "running"} class:installed={lanState === "installed"}></span>
            <h2>{lanState === "running" ? t("network.running") : lanState === "installed" ? t("network.installed") : t("network.missing")}</h2>
          </div>
          <p class="muted">{lanState === "running" ? t("network.runningD") : lanState === "installed" ? t("network.installedD") : t("network.missingD")}</p>
          <div class="hmeta caption">
            {#if status.version}<span class="mono">{t("network.version", { v: status.version })}</span><span>·</span>{/if}
            <span>{t("network.checkedAt", { time: formatClock(status.checkedAt) })}</span>
          </div>
        {/if}
        {#if error}<div class="field-error">{error}</div>{/if}
      </div>
      <div class="hero-actions">
        {#if lanState === "installed"}
          <button class="btn btn-primary" disabled={launching} onclick={launch}><Play size={17} fill="currentColor" />{t("network.launch")}</button>
        {:else if lanState === "missing"}
          <button class="btn btn-primary" onclick={() => api.lanOpenSite().catch((e) => app.fail(e))}><Download size={17} />{t("network.download")}</button>
        {/if}
        <button class="btn btn-secondary" disabled={loading} onclick={refresh}><RefreshCw size={15} />{t("network.recheck")}</button>
      </div>
    </div>

    {#if profile}
      <div class="card card-pad comp">
        <span class="cicon"><Puzzle size={20} /></span>
        <div class="ctext">
          <h3 class="section-title">{t("network.companionTitle")}</h3>
          <p class="caption">{t("network.companionD")}</p>
          {#if status}
            <div class="cstatus">
              {#if status.companion.available && status.companion.fileName}
                <span class="dot dot-ok"></span><span class="mono truncate-1">{t("network.companionReady", { file: status.companion.fileName })}</span>
              {:else if status.companion.error}
                <span class="dot dot-warn"></span><span class="truncate-1">{t("network.companionError", { error: status.companion.error })}</span>
              {:else}
                <span class="dot"></span><span>{t("network.companionNone", { v: profile.mcVersion })}</span>
              {/if}
            </div>
          {/if}
        </div>
        <label class="ctoggle">
          <span class="caption">{t("network.companionToggle", { name: profile.name })}</span>
          <Switch
            checked={profile.companion}
            disabled={app.busy}
            label={t("network.companionToggle", { name: profile.name })}
            onchange={(v) => app.profileAction(() => api.profileSetCompanion(profile.id, v))}
          />
        </label>
      </div>
      <VoiceChatCard {profile} />
    {/if}

    <div class="card facts-card">
      <h3 class="section-title">{t("network.summary")}</h3>
      <dl class="facts">
        <div>
          <dt>Phase LAN</dt>
          <dd>
            <span class="dot" class:dot-ok={lanState === "running"} class:installed={lanState === "installed"}></span>
            {lanState === "running" ? t("network.factRunning") : lanState === "installed" ? t("network.factInstalled") : lanState === "missing" ? t("network.factMissing") : "…"}
            {#if status?.version}<span class="mono dim">{status.version}</span>{/if}
          </dd>
        </div>
        <div>
          <dt>{t("network.factPath")}</dt>
          <dd><span class="mono truncate-1 selectable path" title={status?.exePath ?? ""}>{status?.exePath ?? "—"}</span></dd>
        </div>
        <div>
          <dt>{t("network.companionTitle")}</dt>
          <dd>
            {#if status?.companion.available && status.companion.version}
              <span class="dot dot-ok"></span><span class="mono">{status.companion.version}</span>
            {:else if status?.companion.error}
              <span class="dot dot-warn"></span>{t("network.factCompanionError")}
            {:else}
              <span class="dot"></span>{status ? t("network.factCompanionNone", { v: app.activeProfile?.mcVersion ?? "" }) : "…"}
            {/if}
          </dd>
        </div>
        <div>
          <dt>{t("network.factGame")}</dt>
          <dd>
            {#if gameRunning}
              <span class="dot dot-ok"></span><span class="truncate-1">{t("network.factGameOn", { name: app.profileById(app.game.profileId)?.name ?? "" })}</span>
            {:else}
              <span class="dot"></span>{t("network.gameIdle")}
            {/if}
          </dd>
        </div>
        {#if profile}
          <div>
            <dt>{t("network.factProfile")}</dt>
            <dd><span class="truncate-1">{profile.name}</span><span class="dim">· {profile.companion ? t("network.factCompanionOn") : t("network.factCompanionOff")}</span></dd>
          </div>
        {/if}
      </dl>
    </div>
  </div>

  <aside class="side">
    <FriendsCard />
    <h3 class="section-title steps-title">{t("network.stepsTitle")}</h3>
    <ol class="steps">
      <li class="card step" class:done={hosting}>
        <span class="sicon">{#if hosting}<Check size={18} />{:else}<Gamepad2 size={18} />{/if}</span>
        <div>
          <div class="stitle">{t("network.s1")}</div>
          <p class="caption">{t("network.s1d")}</p>
          {#if hosting}<span class="sstate ok">{t("network.done")}</span>{/if}
        </div>
      </li>
      <li class="card step">
        <span class="sicon"><Send size={18} /></span>
        <div>
          <div class="stitle">{t("network.s2")}</div>
          <p class="caption">{t("network.s2d")}</p>
        </div>
      </li>
      <li class="card step" class:done={joined}>
        <span class="sicon">{#if joined}<Check size={18} />{:else}<UsersRound size={18} />{/if}</span>
        <div>
          <div class="stitle">{t("network.s3")}</div>
          <p class="caption">{t("network.s3d")}</p>
          <button class="slink" onclick={() => api.lanOpenSite().catch((e) => app.fail(e))}>phase.yeskendir.com <ExternalLink size={12} /></button>
        </div>
      </li>
    </ol>
  </aside>
  </div>
  </div>
</section>

<style>
  .net {
    flex: 1;
    min-height: 0;
    padding: clamp(20px, 4vh, 36px) var(--gutter) 24px;
    overflow-y: auto;
  }
  .wrap {
    display: flex;
    flex-direction: column;
    gap: 18px;
    width: 100%;
    max-width: 1240px;
    margin: 0 auto;
  }
  .cols {
    display: grid;
    grid-template-columns: minmax(0, 1fr) clamp(300px, 28%, 380px);
    align-items: start;
    gap: 20px;
  }
  .col,
  .side {
    display: flex;
    flex-direction: column;
    gap: 16px;
    min-width: 0;
  }
  .facts-card {
    padding: 18px 20px 8px;
  }
  .facts {
    display: flex;
    flex-direction: column;
    margin: 10px 0 0;
  }
  .facts > div {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    min-height: 40px;
    border-bottom: 1px solid var(--line);
  }
  .facts > div:last-child {
    border-bottom: 0;
  }
  .facts dt {
    flex-shrink: 0;
    color: var(--ash);
    font-size: 13px;
  }
  .facts dd {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
    margin: 0;
    font-size: 13.5px;
    font-weight: 500;
  }
  .facts .mono {
    font-size: 12px;
  }
  .dim {
    color: var(--ash);
  }
  .path {
    max-width: 420px;
    color: var(--dust);
  }
  .sub {
    margin-top: 6px;
    font-size: 14.5px;
  }
  .hero {
    position: relative;
    display: grid;
    grid-template-columns: auto 1fr auto;
    align-items: center;
    gap: 22px;
    padding: 24px 24px;
    overflow: hidden;
    border-radius: var(--r-card);
    background:
      radial-gradient(420px 220px at 100% 50%, color-mix(in srgb, var(--acc) 9%, transparent), transparent 70%),
      var(--surface-1);
  }
  .orb {
    position: relative;
    display: grid;
    width: 92px;
    height: 92px;
    place-items: center;
  }
  .o-ring {
    position: absolute;
    inset: 0;
    border: 1px solid var(--line-strong);
    border-radius: 50%;
  }
  .o-ring.r2 {
    inset: 12px;
    border-color: var(--acc-line);
  }
  .o-core {
    display: grid;
    width: 52px;
    height: 52px;
    place-items: center;
    border-radius: 50%;
    background: var(--acc);
    box-shadow: var(--shadow-primary);
    color: var(--on-acc);
  }
  [data-state="missing"] .o-core {
    background: var(--surface-3);
    box-shadow: none;
    color: var(--dust);
  }
  .hero-text {
    min-width: 0;
  }
  .hstate {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .hstate h2 {
    font-family: var(--font-display);
    margin: 0;
    font-size: 21px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
  .dot.installed {
    background: var(--acc-text);
  }
  .hero-text p {
    margin: 6px 0 8px;
    font-size: 14px;
  }
  .hmeta {
    display: flex;
    gap: 6px;
  }
  .hero-actions {
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 8px;
  }
  .sk-t {
    display: block;
    width: 220px;
    height: 20px;
    margin-bottom: 10px;
  }
  .sk-s {
    display: block;
    width: 320px;
    height: 12px;
  }
  .comp {
    display: grid;
    grid-template-columns: auto 1fr auto;
    align-items: center;
    gap: 16px;
  }
  .cicon,
  .sicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 40px;
    height: 40px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .ctext {
    min-width: 0;
  }
  .ctext p {
    max-width: 560px;
    margin: 4px 0 8px;
  }
  .cstatus {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
    color: var(--dust);
    font-size: 12.5px;
  }
  .cstatus .mono {
    font-size: 11.5px;
  }
  .ctoggle {
    display: flex;
    flex-direction: column;
    align-items: flex-end;
    gap: 8px;
    max-width: 180px;
    text-align: right;
    cursor: pointer;
  }
  .steps-title {
    margin: 2px 0 -4px;
  }
  .steps {
    display: flex;
    flex-direction: column;
    gap: 10px;
    margin: 0;
    padding: 0;
    list-style: none;
  }
  .step {
    display: flex;
    gap: 12px;
    padding: 16px;
  }
  .step.done {
    box-shadow:
      var(--rim),
      inset 0 0 0 1px color-mix(in srgb, var(--ok) 35%, transparent);
  }
  .step.done .sicon {
    background: color-mix(in srgb, var(--ok) 14%, transparent);
    color: var(--ok-text);
  }
  .stitle {
    font-size: 14px;
    font-weight: 600;
  }
  .step p {
    margin: 4px 0 8px;
  }
  .sstate {
    color: var(--ash);
    font-size: 12px;
    font-weight: 600;
  }
  .sstate.ok {
    color: var(--ok-text);
  }
  .slink {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    padding: 0;
    border: 0;
    background: none;
    color: var(--acc-text);
    font-size: 12.5px;
    font-weight: 600;
    cursor: pointer;
  }
  .slink:hover {
    text-decoration: underline;
    text-underline-offset: 3px;
  }
  @media (max-width: 1240px) {
    .hero {
      grid-template-columns: auto 1fr;
    }
    .hero-actions {
      flex-direction: row;
      grid-column: 1 / -1;
    }
  }
</style>
