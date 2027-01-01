<script lang="ts">
  // Палитра Ctrl+K: миры и серверы активного профиля (сразу в игру), профили, разделы, настройки
  // и поиск на Modrinth (от 2 символов; Enter — установка в активный профиль). ↑/↓, Enter, Esc.
  import { ChartColumn, Clapperboard, ClipboardPaste, Compass, Download, Layers, Search, Server, SlidersHorizontal, UserRound, UsersRound } from "@lucide/svelte";
  import { tick, untrack } from "svelte";
  import { fade } from "svelte/transition";
  import { api, type CatalogHit, type ContentKind } from "../lib/api";
  import { cardKey, continueCards } from "../lib/continue";
  import { formatDuration } from "../lib/format";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { filterItems, GROUP_LIMIT, GROUP_ORDER, normalize, otherLayout, stepIndex, type PaletteGroup } from "../lib/palette";
  import { app, PAGES, type SettingsSection } from "../lib/stores/app.svelte";
  import Moon from "./ui/Moon.svelte";

  interface Item {
    id: string;
    group: PaletteGroup;
    title: string;
    keywords?: string;
    hint: string;
    icon: "moon" | "server" | "profile" | "section" | "settings" | "catalog" | "code" | "clips" | "friends" | "playtime" | "account";
    disabled?: boolean;
    run: () => void;
  }

  let input = $state<HTMLInputElement | null>(null);
  let list = $state<HTMLElement | null>(null);
  let query = $state("");
  let active = $state(0);
  let hits = $state<{ hit: CatalogHit; kind: ContentKind }[]>([]);
  let catalog = $state<"idle" | "loading" | "error">("idle");
  let installing = $state<Record<string, boolean>>({});
  let returnFocus: HTMLElement | null = null;
  let seq = 0;

  const profile = $derived(app.activeProfile);
  const locked = $derived(app.busy);
  const q = $derived(normalize(query));

  $effect(() => {
    if (!app.paletteOpen) return;
    untrack(() => {
      returnFocus = document.activeElement as HTMLElement | null;
      query = "";
      active = 0;
      hits = [];
      catalog = "idle";
      void app.loadContinue();
    });
    void tick().then(() => input?.focus());
    return () => {
      returnFocus?.focus?.();
    };
  });

  // Каталог: от 2 символов, с задержкой, только последний запрос.
  $effect(() => {
    const text = q;
    const pid = profile?.id;
    if (!app.paletteOpen || text.length < 2 || !pid) {
      hits = [];
      catalog = "idle";
      return;
    }
    const my = ++seq;
    catalog = "loading";
    const timer = setTimeout(async () => {
      const kinds: [ContentKind, number][] = [
        ["mod", 4],
        ["resourcepack", 2],
        ["shader", 2],
      ];
      try {
        const pages = await Promise.all(
          kinds.map(([kind, limit]) => api.catalogSearch({ query: text, kind, category: null, sort: "relevance", offset: 0, limit }, pid)),
        );
        if (my !== seq) return;
        hits = pages.flatMap((p, i) => p.hits.map((hit) => ({ hit, kind: kinds[i][0] })));
        catalog = "idle";
      } catch {
        if (my === seq) catalog = "error";
      }
    }, 260);
    return () => clearTimeout(timer);
  });

  function close() {
    app.paletteOpen = false;
  }

  function act(fn: () => void) {
    return () => {
      close();
      fn();
    };
  }

  async function install(hit: CatalogHit, kind: ContentKind) {
    const p = profile;
    if (!p) return;
    installing = { ...installing, [hit.projectId]: true };
    close();
    app.toast("info", t("palette.installStarted", { name: hit.title, profile: p.name }));
    try {
      app.setContent(p.id, kind, await api.catalogInstall(p.id, hit.projectId, kind));
      app.toast("ok", t("catalog.installedToast", { name: hit.title, profile: p.name }), {
        label: t("mods.showInstalled"),
        run: () => app.openMods(p.id, kind, "installed"),
      });
    } catch (e) {
      app.fail(e);
    } finally {
      const { [hit.projectId]: _, ...rest } = installing;
      installing = rest;
    }
  }

  const SETTINGS: { key: string; section: SettingsSection; keywords: string }[] = [
    { key: "theme", section: "appearance", keywords: "theme dark light тема тёмная светлая" },
    { key: "accent", section: "appearance", keywords: "accent color цвет акцент солнце лёд мята коралл кость" },
    { key: "backdrop", section: "appearance", keywords: "backdrop background screenshots фон скриншоты луна" },
    { key: "motion", section: "appearance", keywords: "motion animation анимации движение" },
    { key: "accounts", section: "accounts", keywords: "account microsoft license sign in аккаунт лицензия вход" },
    { key: "memory", section: "performance", keywords: "ram memory озу память" },
    { key: "jvm", section: "performance", keywords: "jvm java gc аргументы" },
    { key: "window", section: "game", keywords: "window resolution fullscreen окно разрешение" },
    { key: "language", section: "game", keywords: "language english язык русский" },
    { key: "files", section: "files", keywords: "cache folder about version кэш папка версия" },
  ];

  function settingValue(key: string): string {
    const s = app.settings;
    if (key === "theme") return tk(`settings.appearance.${s.theme}`);
    if (key === "accent") return tk(`settings.appearance.accents.${s.accent}`);
    if (key === "backdrop") return s.backdrop === "moon" ? t("settings.appearance.moon") : t("settings.appearance.shots");
    if (key === "motion") return app.reducedMotion ? t("palette.on") : t("palette.off");
    if (key === "language") return s.language === "ru" ? "Русский" : "English";
    return "";
  }

  const items = $derived.by<Item[]>(() => {
    const out: Item[] = [];
    if (app.continueFor === profile?.id) {
      for (const c of continueCards(app.continueItems, 8)) {
        out.push({
          id: `w:${cardKey(c)}`,
          group: "worlds",
          title: c.kind === "world" ? t("palette.continueWorld", { name: c.name }) : t("palette.joinServer", { name: c.name }),
          keywords: `${c.name} ${c.target}`,
          hint: "Enter",
          icon: c.kind === "world" ? "moon" : "server",
          disabled: locked,
          run: act(() => {
            app.goto("play");
            void app.play({ kind: c.kind, target: c.target });
          }),
        });
      }
    }
    for (const p of app.profiles.profiles) {
      out.push({
        id: `p:${p.id}`,
        group: "profiles",
        title: t("palette.profileLine", { name: p.name, preset: p.core ? t("palette.core", { preset: tk(`presets.${p.fpsPreset}`) }) : t("profiles.noCore") }),
        keywords: p.name,
        hint: t("palette.open"),
        icon: "profile",
        run: act(() => {
          app.goto("profiles");
          app.profileOpen = null;
          app.profilesSelected = p.id;
        }),
      });
    }
    // Без входа играть нельзя: он первый в списке. «Добавить аккаунт» — последним.
    let login: Item | null = null;
    if (app.signIn !== "closed") {
      const nick = app.activeAccount?.nick ?? "";
      const [title, reason] = {
        none: [t("login.ms"), "plain"] as const,
        expired: [t("account.signInAgain"), "again"] as const,
        ok: [t("account.add"), "add"] as const,
      }[app.signIn];
      login = {
        id: "a:login",
        group: "actions",
        title,
        keywords: t("palette.loginKeywords"),
        hint: nick || t("palette.toLogin"),
        icon: "account",
        run: act(() => app.openLogin(reason)),
      };
    }
    if (login && app.signIn !== "ok") out.push(login);
    if (profile) {
      out.push({
        id: "a:config-import",
        group: "actions",
        title: t("palette.importCode"),
        keywords: t("palette.importCodeKeywords"),
        hint: t("palette.importCodeHint", { profile: profile.name }),
        icon: "code",
        run: act(() => app.openConfigImport()),
      });
      out.push({
        id: "a:clips",
        group: "actions",
        title: t("palette.clips"),
        keywords: t("palette.clipsKeywords"),
        hint: t("palette.clipsHint", { profile: profile.name }),
        icon: "clips",
        run: act(() => {
          app.mediaView = "clips";
          app.openProfile(profile.id, "shots");
        }),
      });
      out.push({
        id: "a:servers",
        group: "actions",
        title: t("palette.servers"),
        keywords: t("palette.serversKeywords"),
        hint: t("palette.clipsHint", { profile: profile.name }),
        icon: "server",
        run: act(() => {
          app.worldsView = "servers";
          app.openProfile(profile.id, "worlds");
        }),
      });
    }
    out.push({
      id: "a:playtime",
      group: "actions",
      title: t("playtime.title"),
      keywords: t("palette.playtimeKeywords"),
      hint: t("palette.playtimeHint", { time: formatDuration(app.profiles.profiles.reduce((a, p) => a + p.playtimeSec, 0)) }),
      icon: "playtime",
      run: act(() => app.openPlaytime()),
    });
    out.push({
      id: "a:friends",
      group: "actions",
      title: t("palette.friends"),
      keywords: t("palette.friendsKeywords"),
      hint: t("palette.friendsHint", { n: app.friends.friends.length }),
      icon: "friends",
      run: act(() => app.openFriends()),
    });
    if (login && app.signIn === "ok") out.push(login);
    PAGES.forEach((pg, i) => {
      out.push({
        id: `s:${pg}`,
        group: "sections",
        title: tk(`nav.${pg}`),
        keywords: tk(`palette.sectionKeywords.${pg}`),
        hint: `Ctrl ${i + 1}`,
        icon: "section",
        run: act(() => app.goto(pg)),
      });
    });
    out.push({
      id: "s:settings",
      group: "sections",
      title: t("nav.settings"),
      keywords: "settings",
      hint: "Ctrl ,",
      icon: "settings",
      run: act(() => app.openSettings()),
    });
    for (const s of SETTINGS) {
      const value = settingValue(s.key);
      out.push({
        id: `o:${s.key}`,
        group: "settings",
        title: value ? t("palette.settingValue", { name: tk(`palette.settings.${s.key}`), value }) : tk(`palette.settings.${s.key}`),
        keywords: s.keywords,
        hint: t("palette.toSettings"),
        icon: "settings",
        run: act(() => app.openSettings(s.section)),
      });
    }
    for (const { hit, kind } of hits) {
      const blocked = hit.installed || installing[hit.projectId] || (locked && app.game.profileId === profile?.id);
      out.push({
        id: `c:${hit.projectId}`,
        group: "catalog",
        title: `${hit.title} — ${tk(`palette.kind.${kind}`)}`,
        keywords: `${hit.title} ${hit.slug}`,
        hint: hit.installed ? t("palette.installed") : t("palette.installTo", { profile: profile?.name ?? "" }),
        icon: "catalog",
        disabled: blocked,
        run: () => void install(hit, kind),
      });
    }
    return out;
  });

  // Своего ничего не нашлось — возможно, забыли сменить раскладку.
  const asked = $derived.by(() => {
    const own = items.filter((i) => i.group !== "catalog");
    return filterItems(own, query).length ? query : otherLayout(query);
  });
  const groups = $derived.by(() =>
    GROUP_ORDER.map((g) => {
      const own = items.filter((i) => i.group === g);
      // Каталог уже отфильтрован Modrinth — порядок релевантности сохраняем.
      const found = g === "catalog" ? own : filterItems(own, asked);
      const limit = q ? GROUP_LIMIT[g] : g === "settings" ? 4 : GROUP_LIMIT[g];
      return { group: g, items: found.slice(0, limit) };
    }).filter((g) => g.items.length > 0),
  );
  const flat = $derived(groups.flatMap((g) => g.items));

  // Новый запрос — к первому пункту; пришли результаты каталога — выделение остаётся в пределах списка.
  $effect(() => {
    void q;
    active = untrack(() => flat.length) ? 0 : -1;
  });
  $effect(() => {
    const n = flat.length;
    untrack(() => {
      if (active >= n) active = n - 1;
      else if (active < 0 && n > 0) active = 0;
    });
  });

  $effect(() => {
    const id = flat[active]?.id;
    if (!id || !list) return;
    list.querySelector<HTMLElement>(`[data-id="${CSS.escape(id)}"]`)?.scrollIntoView({ block: "nearest" });
  });

  function onkeydown(e: KeyboardEvent) {
    if (e.key === "ArrowDown" || e.key === "ArrowUp") {
      e.preventDefault();
      active = stepIndex(active, e.key === "ArrowDown" ? 1 : -1, flat.length);
    } else if (e.key === "Enter") {
      e.preventDefault();
      const it = flat[active];
      if (it && !it.disabled) it.run();
    } else if (e.key === "Escape") {
      e.preventDefault();
      e.stopPropagation();
      close();
    } else if (e.key === "Tab") {
      e.preventDefault();
    }
  }

  const optId = (i: number) => `pal-opt-${i}`;
</script>

{#if app.paletteOpen}
  <div class="scrim" role="presentation" transition:fade={{ duration: 160 }} onclick={close}></div>
  <div class="pal" role="dialog" aria-modal="true" aria-label={t("palette.label")} transition:fade={{ duration: 140 }}>
    <div class="qrow">
      <Search size={18} />
      <input
        bind:this={input}
        bind:value={query}
        class="qin"
        type="text"
        role="combobox"
        aria-expanded="true"
        aria-controls="pal-list"
        aria-autocomplete="list"
        aria-activedescendant={active >= 0 && flat[active] ? optId(active) : undefined}
        aria-label={t("palette.label")}
        placeholder={t("palette.placeholder")}
        spellcheck="false"
        autocomplete="off"
        maxlength={100}
        {onkeydown}
      />
      <kbd>Esc</kbd>
    </div>
    <div class="list" id="pal-list" role="listbox" aria-label={t("palette.label")} bind:this={list}>
      {#each groups as g (g.group)}
        <div class="grp" id="pal-g-{g.group}" role="presentation">{tk(`palette.groups.${g.group}`)}</div>
        <div role="group" aria-labelledby="pal-g-{g.group}">
          {#each g.items as it (it.id)}
            {@const idx = flat.indexOf(it)}
            <div
              class="row"
              class:hi={idx === active}
              class:off={it.disabled}
              id={optId(idx)}
              data-id={it.id}
              role="option"
              tabindex="-1"
              aria-selected={idx === active}
              aria-disabled={it.disabled || undefined}
              onmousemove={() => (active = idx)}
              onclick={() => !it.disabled && it.run()}
              onkeydown={() => {}}
            >
              <span class="ic">
                {#if it.icon === "moon"}
                  <Moon phase={0.68} size={16} radius={7.2} dark="transparent" ring="var(--dust)" ringWidth={1.3} lit="var(--bone)" />
                {:else if it.icon === "server"}<Server size={16} />
                {:else if it.icon === "profile"}<Layers size={16} />
                {:else if it.icon === "section"}<Compass size={16} />
                {:else if it.icon === "settings"}<SlidersHorizontal size={16} />
                {:else if it.icon === "code"}<ClipboardPaste size={16} />
                {:else if it.icon === "clips"}<Clapperboard size={16} />
                {:else if it.icon === "friends"}<UsersRound size={16} />
                {:else if it.icon === "playtime"}<ChartColumn size={16} />
                {:else if it.icon === "account"}<UserRound size={16} />
                {:else}<Download size={16} />{/if}
              </span>
              <span class="title truncate-1">{it.title}</span>
              {#if idx === active && !it.disabled && it.hint === "Enter"}
                <kbd>Enter</kbd>
              {:else}
                <span class="hint">{it.hint}</span>
              {/if}
            </div>
          {/each}
        </div>
      {/each}
      {#if q.length >= 2 && catalog === "loading" && hits.length === 0}
        <div class="note">{t("palette.searching")}</div>
      {:else if catalog === "error"}
        <div class="note">{t("palette.catalogError")}</div>
      {:else if q.length === 1}
        <div class="note">{t("palette.minChars")}</div>
      {/if}
      {#if flat.length === 0 && catalog !== "loading"}
        <div class="empty">{t("palette.empty")}</div>
      {/if}
    </div>
  </div>
{/if}

<style>
  .scrim {
    position: fixed;
    inset: 0;
    z-index: 70;
    background: var(--scrim);
    backdrop-filter: blur(4px);
  }
  .pal {
    position: fixed;
    top: 104px;
    left: 50%;
    z-index: 71;
    display: flex;
    flex-direction: column;
    width: min(640px, calc(100vw - 48px));
    max-height: calc(100vh - 160px);
    padding: 6px 6px 10px;
    border-radius: var(--r-pop);
    background: var(--surface-1);
    box-shadow:
      var(--shadow-pop),
      inset 0 0 0 1px var(--line),
      var(--rim);
    transform: translateX(-50%);
  }
  .qrow {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 12px;
    height: 54px;
    padding: 0 14px;
    border-bottom: 1px solid var(--line);
    color: var(--dust);
  }
  .qin {
    flex: 1;
    min-width: 0;
    height: 100%;
    border: 0;
    outline: none;
    background: none;
    color: var(--bone);
    font: 400 16px var(--font-ui);
    caret-color: var(--acc);
  }
  .qin::placeholder {
    color: var(--ash);
  }
  .list {
    min-height: 0;
    overflow-y: auto;
  }
  .grp {
    padding: 14px 14px 6px;
    color: var(--ash);
    font: 600 10.5px var(--font-mono);
    letter-spacing: 0.1em;
    text-transform: uppercase;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 12px;
    height: 44px;
    padding: 0 14px;
    border-radius: var(--r-control);
    color: var(--bone);
    cursor: pointer;
  }
  .row.hi {
    background: var(--fill-2);
    box-shadow: inset 2px 0 0 var(--acc);
  }
  .row.off {
    color: var(--ash);
    cursor: default;
  }
  .ic {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 16px;
    color: var(--dust);
  }
  .title {
    flex: 1;
    min-width: 0;
    font-size: 14px;
  }
  .hint {
    flex-shrink: 0;
    color: var(--ash);
    font-size: 12.5px;
  }
  .note,
  .empty {
    padding: 12px 14px 4px;
    color: var(--ash);
    font-size: 13px;
  }
  .empty {
    padding: 22px 14px 14px;
    text-align: center;
  }
</style>
