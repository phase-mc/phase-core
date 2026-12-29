<script lang="ts">
  import { Check, Copy, FileArchive, FolderOpen, MonitorDown, PanelsTopLeft, Pencil, SearchCheck, Trash2 } from "@lucide/svelte";
  import type { Profile } from "../../lib/api";
  import { t } from "../../lib/i18n/index.svelte";
  import { app } from "../../lib/stores/app.svelte";
  import { canDelete, deleteProfile, duplicateProfile, openProfileFolder, renameProfile, startCulpritSearch } from "./actions";

  let { profile, close, showOpen = false }: { profile: Profile; close: () => void; showOpen?: boolean } = $props();

  function run(fn: () => unknown) {
    close();
    fn();
  }
</script>

<div class="menu">
  {#if showOpen}
    <button class="menu-item" onclick={() => run(() => app.openProfile(profile.id))}><PanelsTopLeft size={16} />{t("profiles.open")}</button>
  {/if}
  {#if profile.id !== app.profiles.activeId}
    <button class="menu-item" disabled={app.busy} onclick={() => run(() => app.setActiveProfile(profile.id))}><Check size={16} />{t("common.makeActive")}</button>
  {/if}
  <button class="menu-item" onclick={() => run(() => renameProfile(profile))}><Pencil size={16} />{t("common.rename")}</button>
  <button class="menu-item" onclick={() => run(() => duplicateProfile(profile))}><Copy size={16} />{t("common.duplicate")}</button>
  <button class="menu-item" onclick={() => run(() => (app.exportProfile = profile.id))}><FileArchive size={16} />{t("profiles.export.menu")}</button>
  <button class="menu-item" onclick={() => run(() => app.createShortcut(profile.id, null, profile.name))}><MonitorDown size={16} />{t("shortcut.make")}</button>
  <button class="menu-item" onclick={() => run(() => openProfileFolder(profile.id))}><FolderOpen size={16} />{t("common.openFolder")}</button>
  <button class="menu-item" disabled={app.busy && app.game.profileId === profile.id} onclick={() => run(() => startCulpritSearch(profile.id))}><SearchCheck size={16} />{t("culprit.start")}</button>
  <div class="menu-sep"></div>
  <button class="menu-item danger" disabled={!canDelete(profile)} onclick={() => run(() => deleteProfile(profile))}><Trash2 size={16} />{t("common.delete")}</button>
</div>
