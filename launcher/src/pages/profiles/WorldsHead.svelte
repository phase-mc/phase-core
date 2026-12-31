<script lang="ts">
  // Шапка вкладки «Миры»: переключатель «Миры / Серверы», пояснение и действия справа.
  import type { Snippet } from "svelte";
  import Segmented from "../../components/ui/Segmented.svelte";
  import { t } from "../../lib/i18n/index.svelte";
  import { app } from "../../lib/stores/app.svelte";

  let { lead, children }: { lead: string; children: Snippet } = $props();

  const views = $derived([
    { value: "worlds" as const, label: t("profiles.worlds.title") },
    { value: "servers" as const, label: t("profiles.servers.title") },
  ]);
</script>

<header>
  <div>
    <Segmented size="sm" options={views} value={app.worldsView} onchange={(v) => (app.worldsView = v)} label={t("profiles.tabs.worlds")} />
    <p class="caption">{lead}</p>
  </div>
  {@render children()}
</header>

<style>
  header {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 16px;
  }
  header > :global(.btn) {
    flex-shrink: 0;
  }
  .caption {
    margin: 8px 0 0;
  }
</style>
