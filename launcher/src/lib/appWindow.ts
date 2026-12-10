// Окно Phase Core ведёт себя как приложение, а не как страница: без меню браузера по правому клику,
// перезагрузки, печати, поиска по странице, зума и перетаскивания картинок.
// В полях ввода остаётся системное меню (вырезать, копировать, вставить); в выделяемом тексте
// (логи, пути) — своё маленькое меню. В окне Tauri те же клавиши выключены и на уровне WebView2
// (`browserAcceleratorKeys: false` в tauri.conf.json), здесь — защита для предпросмотра и запасной слой.

export interface KeyLike {
  key: string;
  code: string;
  ctrlKey: boolean;
  metaKey: boolean;
  shiftKey: boolean;
  altKey: boolean;
}

/** Клавиши браузера без модификаторов: обновить, найти, каретка, навигация. */
const BARE = new Set(["F1", "F3", "F5", "F7", "BrowserRefresh", "BrowserBack", "BrowserForward", "BrowserSearch", "BrowserHome", "BrowserFavorites"]);

/** Ctrl+<буква>: перезагрузка, печать, поиск, сохранение, открытие, исходник, загрузки, история, новые окна и вкладки. */
const CTRL_LETTERS = new Set(["KeyR", "KeyP", "KeyF", "KeyG", "KeyS", "KeyO", "KeyU", "KeyJ", "KeyH", "KeyN", "KeyT", "KeyW", "KeyD", "KeyE", "KeyL"]);

/** Ctrl+плюс, минус, ноль — зум страницы. */
const ZOOM_CODES = new Set(["Equal", "Minus", "Digit0", "Numpad0", "NumpadAdd", "NumpadSubtract"]);

/**
 * Сочетание, которое в окне браузера что-то делает со страницей, а в приложении должно молчать.
 * `devtools` — в сборке для разработки инструменты разработчика оставляем (F12, Ctrl+Shift+I/J/C).
 */
export function isBrowserShortcut(e: KeyLike, devtools = false): boolean {
  if (BARE.has(e.key)) return true;
  if (e.key === "F12") return !devtools;
  // Alt+стрелки и Alt+Home — назад, вперёд, домой.
  if (e.altKey && !e.ctrlKey && (e.key === "ArrowLeft" || e.key === "ArrowRight" || e.key === "Home")) return true;
  const mod = e.ctrlKey || e.metaKey;
  if (!mod) return false;
  if (e.shiftKey && (e.code === "KeyI" || e.code === "KeyJ" || e.code === "KeyC")) return !devtools;
  if (e.shiftKey && (e.code === "KeyR" || e.code === "Delete" || e.code === "KeyB" || e.code === "KeyO")) return true;
  if (ZOOM_CODES.has(e.code)) return true;
  if (e.code === "F5") return true;
  return CTRL_LETTERS.has(e.code);
}

const EDITABLE = [
  "textarea",
  "input:not([type=checkbox]):not([type=radio]):not([type=range]):not([type=button]):not([type=submit]):not([type=reset]):not([type=file]):not([type=color])",
  "[contenteditable='']",
  "[contenteditable='true']",
].join(",");

/** Поле, где пользователь печатает: там работают Ctrl+A/C/V/X/Z и системное меню. */
export function editableOf(target: EventTarget | null): HTMLElement | null {
  return target instanceof Element ? (target.closest<HTMLElement>(EDITABLE) ?? null) : null;
}

/** Выделяемый текст интерфейса (логи, пути) — для своего меню «Копировать». */
export function selectableOf(target: EventTarget | null): HTMLElement | null {
  return target instanceof Element ? (target.closest<HTMLElement>(".selectable") ?? null) : null;
}

/** Выделить весь текст элемента. */
export function selectContents(el: HTMLElement) {
  const sel = document.getSelection();
  if (!sel) return;
  const range = document.createRange();
  range.selectNodeContents(el);
  sel.removeAllRanges();
  sel.addRange(range);
}

export interface GuardOptions {
  /** Правый клик по выделяемому тексту: показать своё меню. */
  onTextMenu?: (x: number, y: number, area: HTMLElement) => void;
  devtools?: boolean;
}

/** Ставит защиту на окно; возвращает функцию снятия. */
export function installAppGuards(opts: GuardOptions = {}): () => void {
  const devtools = opts.devtools ?? false;
  const offs: (() => void)[] = [];
  const add = <K extends keyof WindowEventMap>(type: K, fn: (e: WindowEventMap[K]) => void, options: AddEventListenerOptions = { capture: true }) => {
    window.addEventListener(type, fn, options);
    offs.push(() => window.removeEventListener(type, fn, options));
  };

  add("contextmenu", (e) => {
    if (editableOf(e.target)) return;
    e.preventDefault();
    const area = selectableOf(e.target);
    if (area) opts.onTextMenu?.(e.clientX, e.clientY, area);
  });

  add("keydown", (e) => {
    if (isBrowserShortcut(e, devtools)) {
      e.preventDefault();
      return;
    }
    // Ctrl+A вне полей выделял бы всю страницу: в логах и путях выделяем только их текст, иначе — ничего.
    if ((e.ctrlKey || e.metaKey) && e.code === "KeyA" && !editableOf(e.target)) {
      e.preventDefault();
      const area = selectableOf(document.getSelection()?.anchorNode?.parentElement ?? null);
      if (area) selectContents(area);
    }
  });

  // Ctrl+колесо и щипок на тачпаде — зум страницы.
  add(
    "wheel",
    (e) => {
      if (e.ctrlKey) e.preventDefault();
    },
    { capture: true, passive: false },
  );

  // Картинки, ссылки и значки не тащатся; перетаскивать можно только то, что помечено draggable="true".
  add("dragstart", (e) => {
    const el = e.target instanceof HTMLElement ? e.target : null;
    if (!el || el.getAttribute("draggable") !== "true") e.preventDefault();
  });
  // Брошенный в окно файл не открывается вместо приложения (свои зоны сброса ловят его сами).
  add("dragover", (e) => e.preventDefault(), { capture: false });
  add("drop", (e) => e.preventDefault(), { capture: false });

  // Боковые кнопки мыши (назад, вперёд) и средний клик по ссылке.
  add("mouseup", (e) => {
    if (e.button === 3 || e.button === 4) e.preventDefault();
  });
  add("auxclick", (e) => {
    if (e.button !== 2) e.preventDefault();
  });

  return () => offs.forEach((off) => off());
}
