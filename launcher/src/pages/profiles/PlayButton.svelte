<script lang="ts">
  // Запуск выбранного профиля: «Играть» делает его активным и стартует, во время игры — логи и стоп.
  // Прогресс подготовки — фаза луны в кнопке (от новолуния к полнолунию).
  import { ScrollText, Square } from "@lucide/svelte";
  import Moon from "../../components/ui/Moon.svelte";
  import type { Profile } from "../../lib/api";
  import { t } from "../../lib/i18n/index.svelte";
  import { overallPercent } from "../../lib/progress";
  import { app } from "../../lib/stores/app.svelte";

  let { profile, block = false }: { profile: Profile; block?: boolean } = $props();

  const mine = $derived(app.game.phase !== "idle" && app.game.profileId === profile.id);
  const percent = $derived(overallPercent(app.progress));
  const ring = "color-mix(in srgb, currentColor 40%, transparent)";
</script>

<div class="pb" class:block>
  {#if mine && app.game.phase === "running"}
    <button class="btn btn-secondary" onclick={() => (app.logsOpen = true)}><ScrollText size={16} />{t("play.logs")}</button>
    <button class="btn btn-danger" onclick={() => app.stop()}><Square size={14} />{t("play.stop")}</button>
  {:else if mine}
    <button class="btn btn-primary wide loading" disabled>
      <Moon phase={percent / 100} size={18} radius={7.8} dark="transparent" {ring} ringWidth={1.3} lit="currentColor" duration={360} />
      <span class="num">{t("play.preparing")} · {percent}%</span>
    </button>
    <button class="btn btn-danger stop" onclick={() => app.stop()} title={t("play.stop")} aria-label={t("play.stop")}><Square size={14} /></button>
  {:else}
    <button class="btn btn-primary wide" disabled={app.busy} onclick={() => app.playProfile(profile.id)}>
      <Moon phase={0.62} size={18} radius={7.8} dark="transparent" {ring} ringWidth={1.3} lit="currentColor" />
      {t("play.play")}
    </button>
  {/if}
</div>

<style>
  .pb {
    display: flex;
    gap: 8px;
  }
  .pb.block {
    width: 100%;
  }
  .pb.block .btn {
    flex: 1;
  }
  .wide {
    gap: 10px;
    min-width: 150px;
  }
  .wide.loading:disabled {
    opacity: 1;
    cursor: progress;
  }
  .pb.block .stop,
  .stop {
    flex: 0 0 48px;
    width: 48px;
    height: 48px;
    padding: 0;
  }
</style>
