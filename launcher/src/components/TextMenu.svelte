<script lang="ts">
  // Маленькое меню по правому клику в выделяемом тексте (логи, пути): «Копировать» и «Выделить всё».
  // В остальном окне меню браузера нет, в полях ввода — системное (вырезать, копировать, вставить).
  import { Copy, ScanText } from "@lucide/svelte";
  import { selectContents } from "../lib/appWindow";
  import { t } from "../lib/i18n/index.svelte";
  import { app } from "../lib/stores/app.svelte";

  let el: HTMLDivElement;
  let area: HTMLElement | null = null;
  let text = $state("");

  /** Открыть меню у курсора для области `target`. */
  export function openAt(x: number, y: number, target: HTMLElement) {
    area = target;
    const sel = document.getSelection();
    text = sel && !sel.isCollapsed && target.contains(sel.anchorNode) ? sel.toString() : "";
    if (el.matches(":popover-open")) el.hidePopover();
    el.showPopover();
    const w = el.offsetWidth;
    const h = el.offsetHeight;
    el.style.left = `${Math.round(Math.max(8, Math.min(x, window.innerWidth - w - 8)))}px`;
    el.style.top = `${Math.round(Math.max(8, Math.min(y, window.innerHeight - h - 8)))}px`;
    el.querySelector<HTMLButtonElement>("button:enabled")?.focus();
  }

  function close() {
    if (el.matches(":popover-open")) el.hidePopover();
  }

  async function copy() {
    const value = text;
    close();
    try {
      await navigator.clipboard.writeText(value);
    } catch {
      app.toast("error", t("errors.unknown"));
    }
  }

  function selectAll() {
    close();
    if (area) selectContents(area);
  }
</script>

<div bind:this={el} popover="auto" class="popover ctx" role="menu" aria-label={t("ctx.label")}>
  <div class="menu">
    <button class="menu-item" role="menuitem" disabled={!text} onclick={copy}>
      <Copy size={15} /><span class="grow">{t("ctx.copy")}</span><kbd>Ctrl C</kbd>
    </button>
    <button class="menu-item" role="menuitem" onclick={selectAll}>
      <ScanText size={15} /><span class="grow">{t("ctx.selectAll")}</span><kbd>Ctrl A</kbd>
    </button>
  </div>
</div>

<style>
  .ctx {
    width: 216px;
  }
  .menu {
    padding: 5px;
  }
  .grow {
    flex: 1;
  }
  .menu-item:disabled kbd {
    opacity: 0.5;
  }
</style>
