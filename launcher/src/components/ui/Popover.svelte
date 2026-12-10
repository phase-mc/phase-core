<script lang="ts">
  // Поповер на Popover API: открытие кликом, закрытие Esc и кликом мимо, всегда внутри окна.
  import type { Snippet } from "svelte";

  type Placement = "bottom-start" | "bottom-end" | "top-start" | "top-end" | "right-start" | "right-end";

  let {
    children,
    placement = "bottom-end",
    width = 280,
    offset = 8,
    label,
    onopen,
    onclose,
  }: {
    children: Snippet<[() => void]>;
    placement?: Placement;
    width?: number;
    offset?: number;
    label?: string;
    onopen?: () => void;
    onclose?: () => void;
  } = $props();

  let el: HTMLDivElement;
  let anchor: HTMLElement | null = null;
  let isOpen = $state(false);

  function place() {
    if (!anchor || !el) return;
    const r = anchor.getBoundingClientRect();
    const pw = el.offsetWidth;
    const ph = el.offsetHeight;
    let left = r.left;
    let top = r.bottom + offset;
    if (placement === "bottom-end") left = r.right - pw;
    if (placement === "top-start" || placement === "top-end") {
      top = r.top - ph - offset;
      left = placement === "top-end" ? r.right - pw : r.left;
    }
    if (placement === "right-start" || placement === "right-end") {
      left = r.right + offset;
      top = placement === "right-end" ? r.bottom - ph : r.top;
    }
    if (top + ph > window.innerHeight - 8 && placement.startsWith("bottom")) top = r.top - ph - offset;
    left = Math.max(8, Math.min(left, window.innerWidth - pw - 8));
    top = Math.max(8, Math.min(top, window.innerHeight - ph - 8));
    el.style.left = `${Math.round(left)}px`;
    el.style.top = `${Math.round(top)}px`;
  }

  export function toggle(a: HTMLElement) {
    if (isOpen && anchor === a) {
      close();
      return;
    }
    anchor = a;
    if (!el.matches(":popover-open")) el.showPopover();
    place();
  }

  export function close() {
    if (el?.matches(":popover-open")) el.hidePopover();
  }

  function ontoggle(e: Event) {
    const open = (e as ToggleEvent).newState === "open";
    isOpen = open;
    anchor?.setAttribute("aria-expanded", String(open));
    if (open) {
      place();
      onopen?.();
    } else {
      onclose?.();
    }
  }

  $effect(() => {
    if (!isOpen) return;
    const re = () => place();
    window.addEventListener("resize", re);
    return () => window.removeEventListener("resize", re);
  });
</script>

<div bind:this={el} popover="auto" class="popover" style:width="{width}px" aria-label={label} {ontoggle}>
  {@render children(close)}
</div>
