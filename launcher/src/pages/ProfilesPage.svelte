<script lang="ts">
  import { app } from "../lib/stores/app.svelte";
  import ProfileDetail from "./profiles/ProfileDetail.svelte";
  import ProfilesGrid from "./profiles/ProfilesGrid.svelte";

  const opened = $derived(app.profileById(app.profileOpen));

  // Профиль удалён, пока его страница была открыта, — возвращаемся к сетке.
  $effect(() => {
    if (app.profileOpen && !opened) app.profileOpen = null;
  });
</script>

{#key opened?.id ?? "grid"}
  <div class="view page-in">
    {#if opened}
      <ProfileDetail profile={opened} />
    {:else}
      <ProfilesGrid />
    {/if}
  </div>
{/key}

<style>
  /* Ниже шапки и правее панели разделов: абсолютный слой не учитывает отступы .page. */
  .view {
    position: absolute;
    inset: var(--top-h) 0 0 var(--rail-w);
    display: flex;
    flex-direction: column;
    min-height: 0;
  }
</style>
