<script lang="ts">
  // Время в игре по дням: период, профиль, три числа, столбцы и кто сколько сыграл.
  import { X } from "@lucide/svelte";
  import { api, type Playtime } from "../lib/api";
  import { formatDate, formatHours, formatNumber, formatPlayed } from "../lib/format";
  import { i18n, t } from "../lib/i18n/index.svelte";
  import { axis, byProfile, earlier, report, type PlayBucket, type PlayRange } from "../lib/playtime";
  import { app, errorText } from "../lib/stores/app.svelte";
  import Segmented from "./ui/Segmented.svelte";

  let el: HTMLDialogElement;
  let data = $state<Playtime | null>(null);
  let error = $state<string | null>(null);
  let now = $state(Date.now());
  let range = $state<PlayRange>("week");
  /** Столбец под курсором или выбранный стрелками. */
  let at = $state<number | null>(null);

  const id = $derived(app.playtimeProfile);
  const profiles = $derived(app.profiles.profiles);
  const r = $derived(data ? report(data, id, range, now) : null);
  const ticks = $derived(axis(Math.max(0, ...(r?.buckets.map((b) => b.sec) ?? []))));
  const top = $derived(ticks[ticks.length - 1]);
  const rows = $derived(data && id === null ? byProfile(data, profiles, range, now) : []);
  const before = $derived(data ? earlier(data, id === null ? profiles : profiles.filter((p) => p.id === id)) : 0);
  /** Точка в конце «2026 г.» совпадает с точкой предложения. */
  const since = $derived(formatDate(data?.since ?? now).replace(/\.$/, ""));
  /** Доля периода, когда учёт ещё не вёлся. */
  const unknown = $derived(r ? r.buckets.filter((b) => !b.known).length / r.buckets.length : 0);
  const ranges = $derived((["week", "month", "year"] as const).map((v) => ({ value: v, label: t(`playtime.${v}`) })));

  $effect(() => {
    if (app.playtimeOpen && !el.open) {
      at = null;
      el.showModal();
    } else if (!app.playtimeOpen && el?.open) el.close();
  });

  // Пока окно открыто, числа перечитываются тихо: игра идёт, закрылась или наступила полночь.
  $effect(() => {
    if (!app.playtimeOpen) return;
    void app.game.phase;
    void load();
    const timer = setInterval(load, 20_000);
    return () => clearInterval(timer);
  });

  async function load() {
    try {
      data = await api.playtimeGet();
      now = Date.now();
      error = null;
    } catch (e) {
      error = errorText(e);
    }
  }

  function close() {
    app.playtimeOpen = false;
  }

  const fmt = (ts: number, o: Intl.DateTimeFormatOptions) => new Intl.DateTimeFormat(i18n.locale, o).format(ts);

  /** Подпись под столбцом; у месяца — через четыре дня на пятый, считая от сегодня. */
  function label(b: PlayBucket, i: number, n: number): string {
    if (range === "year") return fmt(b.start, { month: "short" }).replace(".", "");
    if (range === "week") return i === n - 1 ? t("playtime.today") : fmt(b.start, { weekday: "short", day: "numeric" });
    return (n - 1 - i) % 5 === 0 ? fmt(b.start, { day: "numeric", month: "short" }) : "";
  }

  const full = (b: PlayBucket) =>
    range === "year" ? fmt(b.start, { month: "long", year: "numeric" }) : fmt(b.start, { weekday: "long", day: "numeric", month: "long" });
  const value = (b: PlayBucket) => (!b.known ? t("playtime.unknown") : b.sec ? formatPlayed(b.sec) : t("playtime.none"));

  function onkeydown(e: KeyboardEvent) {
    const n = r?.buckets.length ?? 0;
    const step = { ArrowLeft: -1, ArrowRight: 1, Home: -n, End: n }[e.key];
    if (!step || !n) return;
    e.preventDefault();
    at = Math.min(n - 1, Math.max(0, (at ?? n - 1) + step));
  }
</script>

<dialog
  bind:this={el}
  class="modal pt"
  aria-labelledby="pt-title"
  oncancel={(e) => {
    e.preventDefault();
    close();
  }}
  onclick={(e) => {
    if (e.target === el) close();
  }}
>
  <div class="head">
    <h2 class="title" id="pt-title">{t("playtime.title")}</h2>
    <button class="icon-btn" onclick={close} aria-label={t("common.close")}><X size={18} /></button>
  </div>

  <div class="body">
    <div class="filters">
      <Segmented
        options={ranges}
        value={range}
        label={t("playtime.range")}
        onchange={(v) => {
          range = v;
          at = null;
        }}
      />
      <select
        class="field who"
        aria-label={t("playtime.profile")}
        value={id ?? ""}
        onchange={(e) => {
          app.playtimeProfile = e.currentTarget.value || null;
          at = null;
        }}
      >
        <option value="">{t("playtime.all")}</option>
        {#each profiles as p (p.id)}<option value={p.id}>{p.name}</option>{/each}
      </select>
    </div>

    {#if error && !data}
      <p class="err">{error}</p>
    {/if}

    {#if r && data}
      <div class="figs">
        <div><div class="fv">{formatPlayed(r.sec)}</div><div class="fl">{t(`playtime.total.${range}`)}</div></div>
        <div><div class="fv">{formatNumber(r.days)}</div><div class="fl">{t("playtime.days")}</div></div>
        <div>
          <div class="fv">{r.best ? formatPlayed(r.best.sec) : "—"}</div>
          <div class="fl">{r.best ? t("playtime.bestAt", { date: fmt(r.best.start, { day: "numeric", month: "long" }) }) : t("playtime.best")}</div>
        </div>
      </div>

      <div class="chart">
        <div class="scale" aria-hidden="true">
          {#each ticks as s (s)}<span class="num" style:bottom="{(s / top) * 100}%">{formatHours(s)}</span>{/each}
        </div>
        <div
          class="plot"
          role="slider"
          tabindex="0"
          aria-label={t("playtime.chart")}
          aria-valuemin={0}
          aria-valuemax={r.buckets.length - 1}
          aria-valuenow={at ?? r.buckets.length - 1}
          aria-valuetext={`${full(r.buckets[at ?? r.buckets.length - 1])}: ${value(r.buckets[at ?? r.buckets.length - 1])}`}
          {onkeydown}
          onfocus={(e) => {
            if (e.currentTarget.matches(":focus-visible")) at ??= r.buckets.length - 1;
          }}
          onblur={() => (at = null)}
          onpointerleave={() => (at = null)}
        >
          {#each ticks as s (s)}<span class="line" style:bottom="{(s / top) * 100}%"></span>{/each}
          {#if unknown > 0}
            <span class="unknown" style:width="{unknown * 100}%">
              {#if unknown >= 0.4}<span class="caption">{t("playtime.sinceBand", { date: formatDate(data.since) })}</span>{/if}
            </span>
          {/if}
          {#each r.buckets as b, i (b.start)}
            <!-- svelte-ignore a11y_no_static_element_interactions -->
            <span class="slot" class:on={at === i} onpointerenter={() => (at = i)}>
              {#if b.sec}<span class="bar" style:height="{(b.sec / top) * 100}%"></span>{:else if b.known}<span class="zero"></span>{/if}
            </span>
          {/each}
          {#if at !== null && r.buckets[at]}
            {@const b = r.buckets[at]}
            {@const x = ((at + 0.5) / r.buckets.length) * 100}
            <span class="tip" style:left="{x}%" style:bottom="calc({(b.sec / top) * 100}% + 8px)" style:transform="translateX({-x}%)">
              <strong>{value(b)}</strong><span>{full(b)}</span>
              {#if b.partial}<span>{t("playtime.sinceBand", { date: formatDate(data.since) })}</span>{/if}
            </span>
          {/if}
        </div>
        <div class="days" aria-hidden="true">
          {#each r.buckets as b, i (b.start)}<span class:last={i === r.buckets.length - 1}>{label(b, i, r.buckets.length)}</span>{/each}
        </div>
      </div>

      {#if rows.length > 1 || rows[0]?.id === null}
        <h3 class="section-title">{t("playtime.byProfile")}</h3>
        <div class="rows">
          {#each rows as row (row.id)}
            {@const name = row.id === null ? t("playtime.deleted") : (app.profileById(row.id)?.name ?? "")}
            <button class="row" disabled={row.id === null} title={row.id === null ? undefined : t("playtime.only", { name })} onclick={() => (app.playtimeProfile = row.id)}>
              <span class="rname truncate-1">{name}</span>
              <span class="track"><span class="part" style:width="{(row.sec / rows[0].sec) * 100}%"></span></span>
              <span class="rsec num">{formatPlayed(row.sec)}</span>
            </button>
          {/each}
        </div>
      {/if}

      <p class="caption note">
        {t("playtime.since", { date: since })}
        {#if before >= 60}{t("playtime.earlier", { time: formatPlayed(before) })}{/if}
        {t("playtime.local")}
      </p>
    {/if}
  </div>
</dialog>

<style>
  dialog.pt {
    width: min(760px, calc(100vw - 48px));
  }
  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 18px 18px 0 26px;
  }
  .title {
    margin: 0;
    font: 600 18px/1.3 var(--font-display);
    letter-spacing: -0.02em;
  }
  .body {
    display: flex;
    flex-direction: column;
    gap: 18px;
    padding: 16px 26px 22px;
  }
  .filters {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 12px;
  }
  .who {
    width: 220px;
    height: 38px;
  }
  .err {
    margin: 0;
    color: var(--danger-text);
  }
  .figs {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 12px;
  }
  .fv {
    font-size: 24px;
    font-weight: 600;
    letter-spacing: -0.02em;
    line-height: 1.2;
  }
  .fl {
    margin-top: 2px;
    color: var(--ash);
    font-size: 12.5px;
  }
  .chart {
    display: grid;
    grid-template-columns: 52px minmax(0, 1fr);
    padding-top: 10px;
  }
  .scale {
    position: relative;
    height: 180px;
  }
  .scale span {
    position: absolute;
    right: 10px;
    color: var(--ash);
    font-size: 11.5px;
    line-height: 1;
    white-space: nowrap;
    transform: translateY(50%);
  }
  .plot {
    position: relative;
    display: flex;
    height: 180px;
    border-bottom: 1px solid var(--line-strong);
    border-radius: 2px;
    outline: none;
  }
  .plot:focus-visible {
    outline: 2px solid var(--acc);
    outline-offset: 4px;
  }
  .line {
    position: absolute;
    right: 0;
    left: 0;
    height: 1px;
    background: var(--line);
    pointer-events: none;
  }
  .unknown {
    position: absolute;
    top: 0;
    bottom: 0;
    left: 0;
    display: grid;
    padding: 0 16px;
    background: var(--fill-1);
    text-align: center;
    pointer-events: none;
    place-items: center;
  }
  .unknown .caption {
    padding: 3px 10px;
    border-radius: var(--r-inner);
    background: var(--surface-2);
  }
  .slot {
    position: relative;
    display: flex;
    flex: 1;
    align-items: flex-end;
    justify-content: center;
    min-width: 0;
    padding: 0 1px;
  }
  .bar {
    width: 100%;
    max-width: 24px;
    min-height: 3px;
    border-radius: 4px 4px 0 0;
    background: var(--acc-text);
    transform-origin: bottom;
    animation: grow 320ms var(--ease) backwards;
  }
  .zero {
    width: 100%;
    max-width: 24px;
    height: 2px;
    background: var(--track);
  }
  .slot.on {
    background: var(--fill-2);
  }
  @keyframes grow {
    from {
      transform: scaleY(0);
    }
  }
  .tip {
    position: absolute;
    z-index: 2;
    display: flex;
    flex-direction: column;
    padding: 7px 11px;
    border-radius: var(--r-control);
    background: var(--surface-3);
    color: var(--dust);
    font-size: 12px;
    line-height: 1.4;
    white-space: nowrap;
    box-shadow: 0 10px 24px -10px rgba(0, 0, 0, 0.5);
    pointer-events: none;
  }
  .tip strong {
    color: var(--bone);
    font-size: 13.5px;
    font-weight: 600;
  }
  .days {
    display: flex;
    grid-column: 2;
    padding-top: 7px;
  }
  .days span {
    display: flex;
    flex: 1;
    justify-content: center;
    width: 0;
    color: var(--ash);
    font-size: 11.5px;
    white-space: nowrap;
  }
  .days .last {
    color: var(--dust);
  }
  .rows {
    display: flex;
    flex-direction: column;
    margin: -10px -10px 0;
  }
  .row {
    display: grid;
    grid-template-columns: minmax(0, 180px) minmax(0, 1fr) 110px;
    align-items: center;
    gap: 14px;
    height: 36px;
    padding: 0 10px;
    border: 0;
    border-radius: var(--r-control);
    background: none;
    font-size: 13.5px;
    text-align: left;
    cursor: pointer;
    transition: background var(--dur) var(--ease);
  }
  .row:enabled:hover {
    background: var(--fill-2);
  }
  .row:disabled {
    color: var(--dust);
    cursor: default;
  }
  .track {
    height: 6px;
  }
  .part {
    display: block;
    height: 100%;
    min-width: 3px;
    border-radius: 0 3px 3px 0;
    background: var(--acc-text);
  }
  .rsec {
    color: var(--dust);
    text-align: right;
  }
  .note {
    margin: 0;
  }
</style>
