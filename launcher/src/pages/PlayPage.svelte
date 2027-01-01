<script lang="ts">
  // «Играть»: фон — скриншоты игрока под вуалью-терминатором (или луна), слева последний мир крупно
  // и «Продолжить» сразу в него (quickPlay), внизу ряд «Продолжить» — миры и серверы профиля.
  import { ChevronDown, ChevronLeft, ChevronRight, FolderOpen, ImagePlus, Images, MonitorDown, ScrollText, Server, SlidersHorizontal, Square } from "@lucide/svelte";
  import { onMount, untrack } from "svelte";
  import { fade } from "svelte/transition";
  import CrashCard from "../components/CrashCard.svelte";
  import ProfileArt from "../components/ProfileArt.svelte";
  import ProfileIcon from "../components/ProfileIcon.svelte";
  import ProfileMenu from "../components/ProfileMenu.svelte";
  import Moon from "../components/ui/Moon.svelte";
  import Popover from "../components/ui/Popover.svelte";
  import Segmented from "../components/ui/Segmented.svelte";
  import { api, type ContinueItem, type CrashInfo, type FpsPreset, type ScreenshotInfo, type ServerStatus } from "../lib/api";
  import { cardKey, continueCards, pickCurrent } from "../lib/continue";
  import { formatAgo, formatDuration, formatGb, formatNumber } from "../lib/format";
  import { serverText, watchServers } from "../lib/servers";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { overallPercent } from "../lib/progress";
  import { backdropShots, backdropState, backdropWidth, profileShots, shotImage } from "../lib/shots";
  import { app } from "../lib/stores/app.svelte";
  import { motion } from "../lib/ticker";

  let profilePop: Popover;
  let now = $state(Date.now());
  let selected = $state<string | null>(null);
  let shots = $state<ScreenshotInfo[]>([]);
  let shotsLoaded = $state(false);
  let bgIndex = $state(backdropState.index);
  let bgSrc = $state<string | null>(null);
  let covers = $state<string[]>([]);
  let crash = $state<CrashInfo | null | undefined>(undefined);
  let crashHidden = $state<string | null>(null);

  const profile = $derived(app.activeProfile);
  const phase = $derived(app.game.phase);
  const percent = $derived(overallPercent(app.progress));
  const cards = $derived(app.continueFor === profile?.id ? continueCards(app.continueItems) : []);
  const current = $derived(pickCurrent(cards, selected));
  const useShots = $derived(app.settings.backdrop === "screenshots" && shots.length > 0);
  const bgPos = $derived(shots.length ? (((bgIndex % shots.length) + shots.length) % shots.length) + 1 : 0);
  const art = $derived(useShots && bgSrc !== null);
  const ram = $derived(profile ? (profile.ramMb ?? app.settings.ramMb) : app.settings.ramMb);
  const failure = $derived(app.playFailure && app.playFailure.profileId === profile?.id ? app.playFailure : null);

  const presets = $derived<{ value: FpsPreset; label: string; title: string }[]>([
    { value: "max", label: t("presets.max"), title: t("presets.maxD") },
    { value: "balanced", label: t("presets.balanced"), title: t("presets.balancedD") },
    { value: "shaders", label: t("presets.shaders"), title: t("presets.shadersD") },
  ]);

  // Смена профиля — выбор карточки сбрасывается, список миров перечитывается.
  $effect(() => {
    void profile?.id;
    untrack(() => {
      selected = null;
      void app.loadContinue();
    });
  });

  $effect(() => {
    app.artBackdrop = art;
  });

  // Снимки для фона; после игры могли появиться новые — список перечитывается.
  $effect(() => {
    void app.shotsVersion;
    let alive = true;
    backdropShots().then((list) => {
      if (!alive) return;
      shots = list;
      shotsLoaded = true;
    });
    return () => {
      alive = false;
    };
  });

  onMount(() => {
    const timer = setInterval(() => (now = Date.now()), 30_000);
    return () => {
      clearInterval(timer);
      app.artBackdrop = false;
    };
  });

  // Фон: картинка готовится заранее (decode), затем плавно сменяет прежнюю.
  $effect(() => {
    if (!useShots) {
      bgSrc = null;
      return;
    }
    const i = ((bgIndex % shots.length) + shots.length) % shots.length;
    const s = shots[i];
    backdropState.index = i;
    let alive = true;
    shotImage(s.profileId, s.file, backdropWidth())
      .then(async (url) => {
        const img = new Image();
        img.src = url;
        await img.decode().catch(() => {});
        if (alive) bgSrc = url;
      })
      .catch(() => {});
    return () => {
      alive = false;
    };
  });

  // Обложки карточек без иконки мира — скриншоты профиля.
  $effect(() => {
    const id = profile?.id;
    void app.shotsVersion;
    covers = [];
    if (!id) return;
    let alive = true;
    profileShots(id).then(async (list) => {
      const urls = await Promise.all(list.slice(0, 5).map((s) => shotImage(id, s.file, 640).catch(() => null)));
      if (alive) covers = urls.filter((u): u is string => !!u);
    });
    return () => {
      alive = false;
    };
  });

  // Прошлый запуск этого профиля упал — разбор краша.
  $effect(() => {
    const id = profile?.id;
    const show = app.game.lastCrashed && app.game.lastProfileId === id && phase === "idle";
    crash = undefined;
    if (!id || !show) return;
    let alive = true;
    api
      .profileCrash(id)
      .then((c) => alive && (crash = c))
      .catch(() => alive && (crash = null));
    return () => {
      alive = false;
    };
  });

  const crashKey = $derived(profile ? `${profile.id}:${crash?.createdAt ?? app.game.lastExitCode ?? ""}` : "");

  function step(d: number) {
    bgIndex += d;
  }

  function quickOf(c: ContinueItem | null) {
    return c ? { kind: c.kind, target: c.target } : null;
  }

  function cover(c: ContinueItem, i: number): string | null {
    return c.cover ?? c.icon ?? (covers.length ? covers[i % covers.length] : null);
  }

  function metaOf(c: ContinueItem): string {
    if (c.kind === "server") return `${t("play.server")} · ${c.address ?? c.target}`;
    const parts = [t("play.single"), tk(`play.modes.${c.gameMode ?? 0}`)];
    if (c.hardcore) parts.push(t("play.hardcore"));
    if (c.day !== null) parts.push(t("play.day", { n: formatNumber(c.day) }));
    return parts.join(" · ");
  }

  // Живой статус серверов из ряда: пока раздел на экране, раз в минуту и только вне игры.
  let statuses = $state<Record<string, ServerStatus>>({});
  const watched = $derived(cards.filter((c) => c.kind === "server").map((c) => c.target).join("\n"));
  const watching = $derived(app.page === "play" && phase === "idle");
  $effect(() => {
    const id = profile?.id;
    const list = watched ? watched.split("\n") : [];
    if (!id || !list.length || !watching) return;
    return watchServers(id, list, (address, s) => {
      if (s) statuses[address] = s;
      else delete statuses[address];
    });
  });

  function whenOf(c: ContinueItem): string {
    if (c.lastPlayedAt) return formatAgo(c.lastPlayedAt, now);
    return c.kind === "server" ? t("play.notJoined") : "";
  }

  const eyebrow = $derived(
    current ? (current === cards[0] ? t("play.eyebrowLast") : current.kind === "world" ? t("play.eyebrowWorld") : t("play.eyebrowServer")) : t("play.eyebrow", { v: profile?.mcVersion ?? "" }),
  );
  // До 1.20 игра не умеет входить сразу в мир: кнопка честно открывает меню.
  const mainLabel = $derived(current && current.quickPlay !== false ? (current.kind === "world" ? t("play.continue") : t("play.joinServer")) : t("play.play"));
  const stageText = $derived(app.progress ? tk(`play.stage.${app.progress.stage}`) : t("play.preparing"));

  // До 1.20 прямого входа нет: ярлык ведёт в профиль, а не в мир.
  const direct = $derived(current && current.quickPlay !== false ? current : null);
  const shortcutHint = $derived(t("shortcut.hint", { name: direct?.name ?? profile?.name ?? "" }));

  function makeShortcut() {
    if (profile) void app.createShortcut(profile.id, quickOf(direct), direct?.name ?? profile.name);
  }

  /** Чего не хватает до игры. */
  const need = $derived(
    app.signIn === "closed"
      ? t("play.signInClosed")
      : app.signIn === "expired"
        ? t("play.signInAgain", { nick: app.activeAccount?.nick ?? "" })
        : t(app.settings.oldNicks.length ? "play.signInOld" : "play.signInFirst"),
  );

  function runAction() {
    const f = failure;
    if (!f) return;
    const a = f.view.action;
    if (a === "retry") void app.play(f.quick, f.profileId);
    else if (a === "menu") void app.play(null, f.profileId);
    else if (a === "logs") app.openProfile(f.profileId, "logs");
    else if (a === "login") app.openLogin("play");
    else if (a === "site") void app.openMinecraftSite();
    else if (a === "accounts") app.openSettings("accounts");
    else if (a === "mods") app.openProfile(f.profileId);
    else if (a === "folder") api.openFolder(f.view.code === "io" ? "data" : "game", f.profileId).catch((e) => app.fail(e));
    else if (a === "stop") void app.stop();
  }
</script>

<section class="play" class:on-art={art}>
  {#if useShots}
    <div class="bg" aria-hidden="true">
      {#key bgSrc}
        {#if bgSrc}
          <img class="shot" src={bgSrc} alt="" transition:fade={{ duration: motion.reduced ? 0 : 700 }} />
        {/if}
      {/key}
      <div class="veil"></div>
      <div class="veil2"></div>
    </div>
  {/if}

  <div class="hero">
    <div class="eyebrow fade-up">{eyebrow}</div>
    <h1 class="name fade-up" title={current?.name ?? profile?.name}>{current?.name ?? profile?.name ?? ""}</h1>
    <div class="meta fade-up">
      {#if current}
        <span>{metaOf(current)}</span>
        {#if current.kind === "server" && statuses[current.target]}
          {@const live = statuses[current.target]}
          <span class="live"><i class:up={live.online} aria-hidden="true"></i>{serverText(live)}</span>
        {/if}
        {#if whenOf(current)}<span class="when">{whenOf(current)}</span>{/if}
      {:else if profile}
        <span>{profile.core ? t("play.coreMeta", { preset: tk(`presets.${profile.fpsPreset}`) }) : t("play.noCore")}</span>
        <span class="when">{profile.lastPlayedAt ? formatAgo(profile.lastPlayedAt, now) : t("profiles.stats.never")}</span>
      {/if}
    </div>

    <div class="actions">
      {#if phase === "running"}
        <button class="btn big btn-danger" onclick={() => app.stop()}><Square size={16} />{t("play.stopGame")}</button>
        <button class="btn big btn-secondary ghost" onclick={() => (app.logsOpen = true)}><ScrollText size={17} />{t("play.logs")}</button>
      {:else if phase === "preparing"}
        <button class="btn big btn-primary loading" disabled aria-live="polite">
          <Moon phase={percent / 100} size={20} radius={8.6} dark="transparent" ring="color-mix(in srgb, currentColor 40%, transparent)" ringWidth={1.3} lit="currentColor" duration={360} />
          <span class="num">{t("play.launching", { n: percent })}</span>
        </button>
        <button class="btn big btn-danger square" onclick={() => app.stop()} title={t("play.stop")} aria-label={t("play.stop")}><Square size={16} /></button>
      {:else}
        <button
          class="btn big btn-primary"
          data-play-main
          aria-describedby={app.signIn === "ok" || failure ? undefined : "play-need"}
          onclick={() => app.play(quickOf(current))}
          disabled={!profile || app.signIn === "closed"}
        >
          <Moon phase={0.62} size={20} radius={8.6} dark="transparent" ring="color-mix(in srgb, currentColor 40%, transparent)" ringWidth={1.3} lit="currentColor" />
          {mainLabel}
        </button>
        {#if current}
          <button class="btn big btn-secondary ghost" onclick={() => app.play(null)} disabled={!profile || app.signIn === "closed"}>{t("play.mainMenu")}</button>
        {/if}
        {#if profile}
          <button class="btn big btn-secondary ghost square" onclick={makeShortcut} title={shortcutHint} aria-label={shortcutHint}><MonitorDown size={18} /></button>
        {/if}
      {/if}
    </div>

    <div class="status" aria-live="polite">
      {#if phase === "preparing"}
        <div class="sline mono">
          <span class="sdot"></span>
          <span>{stageText}</span>
          {#if app.progress && app.progress.total > 1}
            <span class="sep">·</span><span class="num">{t("play.progressOf", { current: formatNumber(app.progress.current), total: formatNumber(app.progress.total) })}</span>
          {/if}
          {#if app.progress?.detail}<span class="sep">·</span><span class="detail truncate-1">{app.progress.detail}</span>{/if}
        </div>
      {:else if phase === "running"}
        <div class="sline mono">
          <span class="sdot ok"></span>
          <span>{app.game.startedAt ? t("play.runningFor", { time: formatDuration((now - app.game.startedAt) / 1000) }) : t("play.running")}</span>
        </div>
        {#if app.withoutNetwork}<div class="sline"><span class="caption">{t("play.withoutNetwork")}</span></div>{/if}
      {:else if failure}
        <div class="fail">
          <div class="ftitle"><span class="dot dot-danger"></span>{tk(failure.view.titleKey)}</div>
          <p class="fhint">{tk(failure.view.hintKey)}</p>
          {#if failure.view.action !== "none"}
            <button class="link" onclick={runAction}>{tk(`launchErr.action.${failure.view.action}`)}</button>
          {/if}
          {#if failure.view.code === "mods_broken"}
            {@const f = failure}
            <button class="link quiet" onclick={() => app.play(f.quick, f.profileId, true)}>{t("modcheck.anyway")}</button>
          {/if}
        </div>
      {:else if app.signIn !== "ok"}
        <div class="sline need" id="play-need">
          <span class="sdot warn"></span>
          <span>{need}</span>
          {#if app.signIn === "expired"}<button class="link" onclick={() => app.openLogin("play", true)}>{t("account.signInAgain")}</button>{/if}
        </div>
      {:else if app.waitingIntent && app.profileById(app.waitingIntent.profileId)}
        {@const w = app.waitingIntent}
        <div class="sline">
          <span>{t("shortcut.waiting", { name: app.profileById(w.profileId)?.name ?? "" })}</span>
          <button class="link" onclick={() => app.play(w.quick, w.profileId)}>{t("shortcut.run")}</button>
          <button class="link quiet" onclick={() => (app.waitingIntent = null)}>{t("shortcut.forget")}</button>
        </div>
      {:else if app.lanSession?.role === "guest" && app.lanSession.online && app.game.phase === "idle"}
        <div class="sline">
          <span class="sdot ok"></span>
          <span>{t("play.friendWorld", { name: app.lanSession.world || t("network.room.friendWorld") })}</span>
          <button class="link" onclick={() => app.playFriend()}>{t("network.room.enter")}</button>
        </div>
      {:else if app.playNotice}
        <div class="sline"><span class="caption">{app.playNotice}</span></div>
      {/if}
    </div>

    {#if profile}
      <button class="pcard rim" onclick={(e) => profilePop.toggle(e.currentTarget)} aria-haspopup="true" aria-expanded="false" title={t("top.switchProfile")}>
        <ProfileIcon name={profile.name} hue={profile.hue} size={40} />
        <span class="pmeta">
          <span class="pname truncate-1">{profile.name}</span>
          <span class="pline mono truncate-1">
            {profile.mcVersion} · Fabric · {profile.core ? t("play.coreShort", { preset: tk(`presets.${profile.fpsPreset}`) }) : t("profiles.noCore")} · {formatGb(ram)}
          </span>
        </span>
        <span class="change">{t("play.change")}</span>
        <ChevronDown size={14} />
      </button>
    {/if}
  </div>

  {#if crash !== undefined && profile && crashHidden !== crashKey}
    <div class="crash-slot" transition:fade={{ duration: 200 }}>
      <CrashCard profileId={profile.id} {crash} ondismiss={() => (crashHidden = crashKey)} />
    </div>
  {/if}

  <div class="bottom">
    {#if cards.length}
      <section class="row" aria-label={t("play.row")}>
        <div class="rhead">
          <h2 class="rtitle">{t("play.row")}</h2>
          <span class="rhint">{t("play.rowHint")}</span>
        </div>
        <div class="cards">
          {#each cards as c, i (cardKey(c))}
            {@const on = current !== null && cardKey(current) === cardKey(c)}
            {@const src = cover(c, i)}
            {@const live = c.kind === "server" ? statuses[c.target] : undefined}
            <button
              class="ccard"
              class:on
              aria-pressed={on}
              title={t("play.cardHint")}
              disabled={app.busy && !on}
              onclick={() => (selected = cardKey(c))}
              ondblclick={() => !app.busy && app.play(quickOf(c))}
            >
              {#if src}
                <img class="cv" class:pixel={!c.cover && !!c.icon} {src} alt="" />
              {:else}
                <ProfileArt hue={(profile?.hue ?? 226) + i * 40} />
              {/if}
              <span class="shade"></span>
              <span class="kind">{#if c.kind === "server"}<Server size={11} />{/if}{c.kind === "world" ? t("play.kindWorld") : t("play.kindServer")}</span>
              <span class="cbody">
                <span class="cname truncate-1">{c.name}</span>
                {#if live}
                  <span class="cwhen live"><i class:up={live.online} aria-hidden="true"></i><span class="truncate-1">{serverText(live)}</span></span>
                {:else}
                  <span class="cwhen truncate-1">{whenOf(c) || metaOf(c)}</span>
                {/if}
              </span>
            </button>
          {/each}
        </div>
      </section>
    {/if}
  </div>

  <!-- Фон из скриншотов: стрелки — только когда есть что листать; один снимок или ни одного — подсказка и одно действие. -->
  {#if app.settings.backdrop === "screenshots" && shotsLoaded}
    {#if shots.length >= 2}
      <div class="bgctl on-art" class:lifted={cards.length > 0}>
        <button class="ib" onclick={() => step(-1)} aria-label={t("play.bgPrev")} title={t("play.bgPrev")}><ChevronLeft size={14} /></button>
        <span class="bglabel">{t("play.bgLabel")}</span>
        <span class="bgcount mono num">{t("play.bgCount", { i: bgPos, n: shots.length })}</span>
        <button class="ib" onclick={() => step(1)} aria-label={t("play.bgNext")} title={t("play.bgNext")}><ChevronRight size={14} /></button>
      </div>
    {:else}
      {@const one = shots.length === 1}
      <div class="bgnote on-art" class:lifted={cards.length > 0}>
        <span class="bgicon">{#if one}<Images size={16} />{:else}<ImagePlus size={16} />{/if}</span>
        <span class="bgtext">
          <span class="bgt">{one ? t("play.bgOne") : t("play.bgNone")}</span>
          <span class="bgh">{one ? t("play.bgOneHint") : t("play.bgNoneHint")}</span>
        </span>
        {#if one}
          <button class="bgact" onclick={() => api.openFolder("screenshots", shots[0].profileId).catch((e) => app.fail(e))}>
            <FolderOpen size={14} />{t("play.bgFolder")}
          </button>
        {:else}
          <button class="bgact" onclick={() => app.openSettings("appearance")}><SlidersHorizontal size={14} />{t("play.bgChoose")}</button>
        {/if}
      </div>
    {/if}
  {/if}
  <div class="ver mono">Phase Core {app.system.appVersion}</div>
</section>

<Popover bind:this={profilePop} placement="bottom-start" width={340} label={t("top.profileMenu")}>
  {#snippet children(close)}
    {#if profile}
      <div class="ppreset">
        <div class="phead">{t("play.presetLabel")}</div>
        {#if profile.core}
          <Segmented size="sm" stretch options={presets} value={profile.fpsPreset} onchange={(v) => app.setPreset(v)} disabled={app.busy} label={t("play.presetLabel")} />
        {:else}
          <div class="nocore">
            <span class="caption">{t("play.noCore")}</span>
            <button class="btn btn-secondary btn-sm" disabled={app.busy} onclick={() => app.profileAction(() => api.profileSetCore(profile.id, true))}>{t("play.enableCore")}</button>
          </div>
        {/if}
      </div>
      <div class="menu-sep"></div>
    {/if}
    <ProfileMenu {close} />
  {/snippet}
</Popover>

<style>
  .play {
    /* Раздел лежит под левой панелью: содержимое начинается правее неё. */
    --pad: clamp(28px, 4vw, 64px);
    --x: calc(var(--rail-w) + var(--pad));
    position: absolute;
    inset: 0;
    overflow: hidden;
    color: var(--bone);
  }

  /* ---------------------------------------------------------------- фон */
  .bg {
    position: absolute;
    inset: 0;
    background: #0b0b0d;
  }
  .shot {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
    object-fit: cover;
    object-position: 60% 40%;
  }
  /* Вуаль-терминатор: ночная сторона слева с тёплой кромкой, затемнение снизу под ряд и сверху под шапку. */
  .veil {
    position: absolute;
    inset: 0;
    background: radial-gradient(
      circle at -420px 52%,
      rgba(11, 11, 13, 0.93) 0,
      rgba(11, 11, 13, 0.86) 1130px,
      rgba(30, 22, 12, 0.42) 1215px,
      rgba(11, 11, 13, 0) 1300px
    );
  }
  .veil2 {
    position: absolute;
    inset: 0;
    background:
      linear-gradient(0deg, rgba(11, 11, 13, 0.95) 0%, rgba(11, 11, 13, 0.55) 26%, rgba(11, 11, 13, 0) 46%),
      linear-gradient(180deg, rgba(11, 11, 13, 0.62) 0, rgba(11, 11, 13, 0) 120px);
  }

  /* ---------------------------------------------------------------- герой */
  .hero {
    position: absolute;
    top: clamp(92px, 18vh, 164px);
    left: var(--x);
    display: flex;
    flex-direction: column;
    width: min(640px, calc(100% - var(--x) - var(--pad)));
  }
  .name {
    margin: clamp(10px, 2vh, 18px) 0 0;
    overflow: hidden;
    font: 600 clamp(38px, min(4vw, 6.6vh), 54px) / 1.06 var(--font-display);
    letter-spacing: -0.02em;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .meta {
    display: flex;
    flex-wrap: wrap;
    gap: 4px 18px;
    margin-top: clamp(10px, 1.8vh, 16px);
    color: var(--dust);
    font-size: 15px;
  }
  .when {
    color: var(--ash);
  }
  .actions {
    display: flex;
    align-items: center;
    gap: 12px;
    margin-top: clamp(20px, 3.8vh, 34px);
  }
  .btn.big {
    height: 52px;
    gap: 12px;
    padding: 0 26px 0 20px;
    font-size: 16px;
  }
  .btn.big.ghost {
    padding: 0 22px;
  }
  .btn.big.square {
    width: 52px;
    padding: 0;
    justify-content: center;
  }
  .btn.loading:disabled {
    opacity: 1;
    cursor: progress;
  }
  .status {
    min-height: 0;
  }
  .sline {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-top: 14px;
    color: var(--dust);
    font-size: 12.5px;
  }
  .sline.need {
    max-width: 560px;
    font-size: 13.5px;
    line-height: 1.5;
  }
  .sline.mono {
    min-width: 0;
  }
  .sdot {
    width: 6px;
    height: 6px;
    flex-shrink: 0;
    border-radius: 9999px;
    background: var(--acc);
  }
  .sdot.ok {
    background: var(--ok);
  }
  .sdot.warn {
    background: var(--warn);
  }
  .sep {
    color: var(--ash);
  }
  .detail {
    min-width: 0;
    max-width: 240px;
    color: var(--ash);
  }
  .fail {
    margin-top: 16px;
    max-width: 520px;
  }
  .ftitle {
    display: flex;
    align-items: center;
    gap: 10px;
    font-weight: 600;
  }
  .fhint {
    margin: 4px 0 0 18px;
    color: var(--dust);
    font-size: 13.5px;
    line-height: 1.5;
  }
  .link {
    margin-left: 18px;
    padding: 4px 0;
    border: 0;
    background: none;
    color: var(--acc-text);
    font-size: 13.5px;
    font-weight: 600;
    cursor: pointer;
  }
  .on-art .link {
    color: var(--acc);
  }
  .sline .link {
    margin-left: 0;
  }
  .link.quiet {
    color: inherit;
    font-weight: 500;
  }

  .pcard {
    display: flex;
    align-items: center;
    gap: 14px;
    width: min(440px, 100%);
    height: 64px;
    margin-top: clamp(20px, 3.8vh, 34px);
    padding: 0 16px 0 12px;
    border: 0;
    border-radius: var(--r-card);
    background: color-mix(in srgb, var(--surface-1) 66%, transparent);
    backdrop-filter: blur(18px) saturate(1.1);
    color: var(--bone);
    text-align: left;
    cursor: pointer;
    transition: background-color var(--dur) var(--ease);
  }
  .pcard:hover,
  .pcard:global([aria-expanded="true"]) {
    background: color-mix(in srgb, var(--surface-2) 80%, transparent);
  }
  .on-art .pcard {
    background: rgba(19, 19, 21, 0.66);
  }
  .on-art .pcard:hover {
    background: rgba(26, 26, 29, 0.8);
  }
  .pmeta {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;
  }
  .pname {
    font-size: 15px;
    font-weight: 600;
  }
  .pline {
    margin-top: 3px;
    color: var(--dust);
    font-size: 11.5px;
  }
  .change {
    color: var(--dust);
    font-size: 13px;
  }
  .pcard :global(svg) {
    flex-shrink: 0;
    color: var(--dust);
  }

  .crash-slot {
    position: absolute;
    top: 88px;
    right: 28px;
    width: min(380px, calc(100% - 760px));
    min-width: 300px;
  }

  /* ---------------------------------------------------------------- ряд «Продолжить» */
  .bottom {
    position: absolute;
    right: var(--pad);
    bottom: clamp(28px, 6.2vh, 56px);
    left: var(--x);
  }
  .rhead {
    display: flex;
    align-items: baseline;
    gap: 14px;
    margin-bottom: 14px;
    padding-right: 470px;
  }
  .rtitle {
    margin: 0;
    font-size: 15px;
    font-weight: 600;
  }
  .rhint {
    overflow: hidden;
    color: var(--ash);
    font-size: 13px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .cards {
    display: flex;
    gap: 16px;
  }
  .ccard {
    position: relative;
    flex: 0 1 250px;
    min-width: 150px;
    height: clamp(120px, 17.4vh, 156px);
    overflow: hidden;
    padding: 0;
    border: 0;
    border-radius: var(--r-card);
    background: var(--surface-2);
    box-shadow: inset 0 0 0 1px var(--line);
    color: #ede9e1;
    text-align: left;
    cursor: pointer;
    transition:
      transform 300ms var(--ease),
      box-shadow var(--dur) var(--ease),
      opacity var(--dur) var(--ease);
  }
  .ccard:hover:enabled {
    transform: translateY(-2px);
  }
  .ccard::after {
    content: "";
    position: absolute;
    inset: 0;
    z-index: 3;
    border-radius: inherit;
    box-shadow: inset 0 0 0 1px transparent;
    pointer-events: none;
    transition: box-shadow var(--dur) var(--ease);
  }
  .ccard:hover:enabled::after {
    box-shadow: inset 0 0 0 1px rgba(237, 233, 225, 0.2);
  }
  .ccard.on {
    box-shadow: 0 14px 40px -18px color-mix(in srgb, var(--acc) 60%, transparent);
  }
  .ccard.on::after {
    box-shadow: inset 0 0 0 1.5px var(--acc);
  }
  .ccard:disabled {
    opacity: 0.5;
    cursor: default;
  }
  .cv {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
    object-fit: cover;
    transition: transform var(--dur-zoom) var(--ease);
  }
  .cv.pixel {
    image-rendering: pixelated;
  }
  .ccard:hover:enabled .cv,
  .ccard:hover:enabled :global(.pa-z) {
    transform: scale(1.04);
  }
  .shade {
    position: absolute;
    inset: 0;
    z-index: 1;
    background: linear-gradient(0deg, rgba(11, 11, 13, 0.94) 0%, rgba(11, 11, 13, 0.5) 46%, rgba(11, 11, 13, 0) 76%);
  }
  .kind {
    position: absolute;
    top: 12px;
    left: 12px;
    z-index: 2;
    display: inline-flex;
    align-items: center;
    gap: 5px;
    padding: 4px 7px;
    border-radius: var(--r-chip);
    background: rgba(11, 11, 13, 0.62);
    backdrop-filter: blur(6px);
    font: 600 10px var(--font-mono);
    letter-spacing: 0.08em;
    text-transform: uppercase;
  }
  .cbody {
    position: absolute;
    right: 14px;
    bottom: 13px;
    left: 14px;
    z-index: 2;
    display: flex;
    flex-direction: column;
  }
  .cname {
    font-size: 15px;
    font-weight: 600;
  }
  .cwhen {
    margin-top: 3px;
    color: #c9c4bb;
    font-size: 12.5px;
  }
  .live {
    display: flex;
    align-items: center;
    gap: 6px;
    min-width: 0;
    font-variant-numeric: tabular-nums;
  }
  .live i {
    flex: none;
    width: 7px;
    height: 7px;
    border-radius: 50%;
    border: 1.5px solid currentColor;
  }
  .live i.up {
    border-color: transparent;
    background: var(--ok);
  }

  /* ---------------------------------------------------------------- фон: листание и версия */
  .bgctl {
    position: absolute;
    right: 28px;
    bottom: clamp(28px, 6.2vh, 56px);
    display: flex;
    align-items: center;
    gap: 4px;
    padding: 4px;
    border-radius: var(--r-control);
    background: rgba(19, 19, 21, 0.66);
    box-shadow: inset 0 0 0 1px rgba(237, 233, 225, 0.08);
    backdrop-filter: blur(18px) saturate(1.1);
  }
  .bgctl.lifted {
    bottom: calc(clamp(28px, 6.2vh, 56px) + clamp(120px, 17.4vh, 156px) + 8px);
  }
  .bglabel {
    padding: 0 2px 0 6px;
    color: var(--dust);
    font-size: 12.5px;
  }
  .bgcount {
    padding-right: 4px;
    color: var(--ash);
    font-size: 11.5px;
  }
  .bgnote {
    position: absolute;
    right: 28px;
    bottom: clamp(28px, 6.2vh, 56px);
    display: flex;
    align-items: center;
    gap: 12px;
    max-width: 440px;
    padding: 10px 10px 10px 12px;
    border-radius: var(--r-card);
    background: rgba(19, 19, 21, 0.72);
    box-shadow: inset 0 0 0 1px rgba(237, 233, 225, 0.08);
    backdrop-filter: blur(18px) saturate(1.1);
  }
  .bgnote.lifted {
    bottom: calc(clamp(28px, 6.2vh, 56px) + clamp(120px, 17.4vh, 156px) + 8px);
  }
  .bgicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 32px;
    height: 32px;
    border-radius: var(--r-inner);
    background: var(--fill-2);
    color: var(--acc);
  }
  .bgtext {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.35;
  }
  .bgt {
    font-size: 13px;
    font-weight: 600;
  }
  .bgh {
    color: var(--ash);
    font-size: 12px;
  }
  .bgact {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    gap: 6px;
    height: 32px;
    padding: 0 10px;
    border: 0;
    border-radius: var(--r-inner);
    background: var(--fill-2);
    color: var(--bone);
    font-size: 12.5px;
    font-weight: 600;
    white-space: nowrap;
    cursor: pointer;
    transition: background-color var(--dur) var(--ease);
  }
  .bgact:hover {
    background: var(--fill-3);
  }
  .ib {
    display: grid;
    place-items: center;
    width: 30px;
    height: 30px;
    border: 0;
    border-radius: var(--r-inner);
    background: none;
    color: var(--dust);
    cursor: pointer;
    transition:
      background-color var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .ib:hover:enabled {
    background: var(--fill-2);
    color: var(--bone);
  }
  .ib:disabled {
    opacity: 0.4;
    cursor: default;
  }
  .ver {
    position: absolute;
    right: 30px;
    bottom: clamp(8px, 2.4vh, 22px);
    color: var(--ash);
    font-size: 11px;
  }

  /* ---------------------------------------------------------------- поповер профиля */
  .ppreset {
    padding: 12px 12px 10px;
  }
  .phead {
    padding: 0 2px 8px;
    color: var(--ash);
    font: 600 10.5px var(--font-mono);
    letter-spacing: 0.1em;
    text-transform: uppercase;
  }
  .nocore {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }

  /* Низкое окно: причина отказа и профиль помещаются над рядом миров. */
  @media (max-height: 700px) {
    .hero {
      top: 92px;
    }
    .pcard {
      height: 56px;
      margin-top: 14px;
    }
    .fail {
      display: grid;
      grid-template-columns: auto auto 1fr;
      max-width: none;
      margin-top: 12px;
    }
    .ftitle {
      grid-area: 1 / 1;
    }
    .fail .link {
      grid-row: 1;
      justify-self: start;
      padding: 0;
    }
    .fhint {
      grid-row: 2;
      grid-column: 1 / -1;
      max-width: 560px;
    }
  }
  @media (max-width: 1180px) {
    .crash-slot {
      top: auto;
      right: 28px;
      bottom: calc(clamp(28px, 6.2vh, 56px) + clamp(120px, 17.4vh, 156px) + 60px);
    }
  }
</style>
