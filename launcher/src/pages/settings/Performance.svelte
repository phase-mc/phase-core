<script lang="ts">
  import { Check, Cpu, Gauge, MemoryStick, Scale, Sparkles } from "@lucide/svelte";
  import type { FpsPreset, GcMode } from "../../lib/api";
  import { formatGb } from "../../lib/format";
  import { t, tk } from "../../lib/i18n/index.svelte";
  import { app } from "../../lib/stores/app.svelte";
  import RamSlider from "../../components/ui/RamSlider.svelte";
  import { clampRam, jvmArgsError, RAM_MIN_MB } from "../../lib/validate";

  const sys = $derived(app.system);
  const max = $derived(Math.max(RAM_MIN_MB, sys.maxRamMb));
  let ram = $state(app.settings.ramMb);
  let jvm = $state(app.settings.extraJvmArgs);
  let jvmErr = $state<string | null>(null);
  let jvmSaved = $state(false);

  const recFrom = $derived(Math.min(max, sys.recommendedRamMb[0]));
  const recTo = $derived(Math.min(max, sys.recommendedRamMb[1]));

  function commitRam(v = clampRam(ram, max)) {
    ram = v;
    if (v !== app.settings.ramMb) void app.updateSettings({ ramMb: v });
  }

  function setGc(gc: GcMode) {
    if (gc !== app.settings.gc) void app.updateSettings({ gc });
  }

  async function saveJvm() {
    const err = jvmArgsError(jvm);
    jvmErr = err ? t(err) : null;
    if (err || jvm.trim() === app.settings.extraJvmArgs) return;
    if (await app.updateSettings({ extraJvmArgs: jvm.trim() })) {
      jvmSaved = true;
      setTimeout(() => (jvmSaved = false), 1600);
    }
  }

  const presets: { value: FpsPreset; icon: typeof Gauge }[] = [
    { value: "max", icon: Gauge },
    { value: "balanced", icon: Scale },
    { value: "shaders", icon: Sparkles },
  ];
  const gcs: { value: GcMode; title: TKeyLite; desc: TKeyLite; rec: boolean }[] = [
    { value: "g1", title: "settings.perf.g1", desc: "settings.perf.g1d", rec: true },
    { value: "zgc", title: "settings.perf.zgc", desc: "settings.perf.zgcd", rec: false },
  ];
  type TKeyLite = "settings.perf.g1" | "settings.perf.g1d" | "settings.perf.zgc" | "settings.perf.zgcd";
</script>

<div class="card card-pad">
  <div class="head">
    <span class="hicon"><MemoryStick size={18} /></span>
    <div class="grow">
      <h2 class="section-title">{t("settings.perf.memory")}</h2>
      <p class="caption">{t("settings.perf.memoryLead")}</p>
    </div>
    <div class="value num">{formatGb(ram)}</div>
  </div>

  <RamSlider bind:value={ram} {max} recommended={[recFrom, recTo]} label={t("settings.perf.memory")} onchange={(v) => commitRam(v)} />

  <div class="ram-foot">
    <span class="caption">
      {sys.totalMemoryMb > 0 ? t("settings.perf.system", { n: formatGb(sys.totalMemoryMb) }) : t("settings.perf.systemUnknown")}
    </span>
    <span class="rec-text">
      <span class="dot dot-acc"></span>{t("settings.perf.recommended", { from: formatGb(recFrom), to: formatGb(recTo) })}
      {#if ram < recFrom || ram > recTo}
        <button
          class="link"
          onclick={() => {
            commitRam(clampRam(recTo, max));
          }}>{t("settings.perf.applyRec")}</button
        >
      {/if}
    </span>
  </div>
</div>

<div class="card card-pad">
  <div class="head">
    <span class="hicon"><Cpu size={18} /></span>
    <div class="grow"><h2 class="section-title">{t("settings.perf.gc")}</h2></div>
  </div>
  <div class="options two">
    {#each gcs as g (g.value)}
      <button class="opt" class:on={app.settings.gc === g.value} aria-pressed={app.settings.gc === g.value} onclick={() => setGc(g.value)}>
        <span class="otop">
          <span class="radio">{#if app.settings.gc === g.value}<Check size={12} strokeWidth={3} />{/if}</span>
          <span class="otitle">{t(g.title)}</span>
          {#if g.rec}<span class="badge badge-soft">{t("settings.perf.recommendedBadge")}</span>{/if}
        </span>
        <span class="caption">{t(g.desc)}</span>
      </button>
    {/each}
  </div>
</div>

{#if app.activeProfile}
  {@const profile = app.activeProfile}
  <div class="card card-pad">
    <div class="head">
      <span class="hicon"><Gauge size={18} /></span>
      <div class="grow">
        <h2 class="section-title">{t("settings.perf.preset", { name: profile.name })}</h2>
        <p class="caption">{t("presets.applyNote")}</p>
      </div>
    </div>
    <div class="options three">
      {#each presets as p (p.value)}
        <button
          class="opt"
          class:on={profile.fpsPreset === p.value}
          aria-pressed={profile.fpsPreset === p.value}
          disabled={app.busy}
          onclick={() => app.setPreset(p.value)}
        >
          <span class="otop">
            <span class="pic"><p.icon size={16} /></span>
            <span class="otitle">{tk(`presets.${p.value}`)}</span>
          </span>
          <span class="caption">{tk(`presets.${p.value}D`)}</span>
        </button>
      {/each}
    </div>
  </div>
{/if}

<div class="card card-pad">
  <h2 class="section-title">{t("settings.perf.jvm")}</h2>
  <p class="caption jl">{t("settings.perf.jvmLead")}</p>
  <div class="jrow">
    <input
      class="field mono"
      bind:value={jvm}
      placeholder="-XX:+UseStringDeduplication"
      spellcheck="false"
      maxlength={1000}
      aria-invalid={jvmErr ? "true" : "false"}
      oninput={() => (jvmErr = null)}
      onkeydown={(e) => e.key === "Enter" && saveJvm()}
      onblur={saveJvm}
    />
    {#if jvmSaved}<span class="saved"><Check size={15} />{t("settings.perf.saved")}</span>{/if}
  </div>
  {#if jvmErr}<div class="field-error">{jvmErr}</div>{/if}
</div>

<style>
  .head {
    display: flex;
    align-items: center;
    gap: 12px;
    margin-bottom: 16px;
  }
  .head p {
    margin: 2px 0 0;
  }
  .hicon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .value {
    font-variant-numeric: tabular-nums;
    font-size: 26px;
    font-weight: 600;
    letter-spacing: -0.02em;
  }
  .ram-foot {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    margin-top: 12px;
  }
  .rec-text {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    color: var(--dust);
    font-size: 12.5px;
  }
  .link {
    padding: 0;
    border: 0;
    background: none;
    color: var(--acc-text);
    font-size: 12.5px;
    font-weight: 600;
    cursor: pointer;
  }
  .link:hover {
    text-decoration: underline;
    text-underline-offset: 3px;
  }
  .options {
    display: grid;
    gap: 10px;
  }
  .options.two {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .options.three {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .opt {
    display: flex;
    flex-direction: column;
    gap: 6px;
    padding: 14px;
    border: 1px solid var(--line);
    border-radius: var(--r-card);
    background: var(--fill-1);
    color: inherit;
    text-align: left;
    cursor: pointer;
    transition:
      border-color var(--dur) var(--ease),
      background-color var(--dur) var(--ease);
  }
  .opt:hover:not(:disabled) {
    border-color: var(--line-strong);
    background: var(--fill-2);
  }
  .opt.on {
    border-color: transparent;
    background: color-mix(in srgb, var(--acc) 6%, transparent);
    box-shadow: var(--selected);
  }
  .opt:disabled {
    cursor: default;
    opacity: 0.6;
  }
  .otop {
    display: flex;
    align-items: center;
    gap: 9px;
  }
  .otitle {
    font-size: 14px;
    font-weight: 600;
  }
  .radio {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 18px;
    height: 18px;
    border: 1.5px solid var(--line-strong);
    border-radius: 9999px;
    color: var(--on-acc);
  }
  .opt.on .radio {
    border-color: var(--acc);
    background: var(--acc);
  }
  .pic {
    display: grid;
    place-items: center;
    color: var(--dust);
  }
  .opt.on .pic {
    color: var(--acc-text);
  }
  .jl {
    margin: 4px 0 12px;
  }
  .jrow {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .saved {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    gap: 5px;
    color: var(--ok-text);
    font-size: 12.5px;
    font-weight: 600;
  }
</style>
