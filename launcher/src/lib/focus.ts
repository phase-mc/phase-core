import { tick } from "svelte";

/** Окно закрылось, а кнопки, с которой его открыли, уже нет: фокус — на главную кнопку «Играть», если она на экране. */
export async function keepFocus() {
  await tick();
  const at = document.activeElement;
  if ((at && at !== document.body && !at.closest("dialog:not([open])")) || document.querySelector("dialog[open]")) return;
  const main = document.querySelector<HTMLElement>("[data-play-main]");
  if (main?.offsetParent) main.focus();
}
