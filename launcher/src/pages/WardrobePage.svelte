<script lang="ts">
  // «Гардероб»: крупная модель слева на сцене с луной, справа «Скины · Плащи · Маскоты».
  // Клик по карточке — примерка на модели, «Надеть» — сохранить выбор (skin.json для мода).
  import { Pencil, Plus, RotateCcw, Upload, UserRound, X } from "@lucide/svelte";
  import SkinViewer3D from "../components/SkinViewer3D.svelte";
  import Popover from "../components/ui/Popover.svelte";
  import Segmented from "../components/ui/Segmented.svelte";
  import { api, isTauri, pickPng, type CapeEntry, type Mascot, type SkinEntry } from "../lib/api";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { moonPath } from "../lib/moon";
  import { capeFrontDataUrl, frontDataUrl } from "../lib/skin-render";
  import { app, errorText } from "../lib/stores/app.svelte";
  import { nameError, nickError } from "../lib/validate";

  type Tab = "skins" | "capes" | "mascots";

  const MASCOTS: { id: Mascot; phase: number; light: string }[] = [
    { id: "sputnik", phase: 0.7, light: "#EDE9E1" },
    { id: "ember", phase: 0.35, light: "#F2B65A" },
    { id: "ice", phase: 1, light: "#9AD1FF" },
    { id: "none", phase: 0, light: "transparent" },
  ];

  let viewer: SkinViewer3D;
  let addPop: Popover;
  let tab = $state<Tab>("skins");
  let skinSrc = $state<string | null>(null);
  let capeSrc = $state<string | null>(null);
  let previews = $state<Record<string, string>>({});
  let nick = $state("");
  let nickErr = $state<string | null>(null);
  let adding = $state(false);
  let wearing = $state(false);

  // Примерка: null/undefined — без изменений относительно надетого.
  let pSkin = $state<string | null>(null);
  let pCape = $state<string | null | undefined>(undefined);
  let pMascot = $state<Mascot | undefined>(undefined);

  const skinId = $derived(pSkin ?? app.skins.activeId);
  const skin = $derived<SkinEntry | undefined>(app.skins.skins.find((s) => s.id === skinId) ?? app.activeSkin);
  const capeId = $derived(pCape === undefined ? app.capes.activeId : pCape);
  const cape = $derived<CapeEntry | null>(app.capes.capes.find((c) => c.id === capeId) ?? null);
  const mascot = $derived<Mascot>(pMascot ?? app.skins.mascot ?? "none");
  const mascotDef = $derived(MASCOTS.find((m) => m.id === mascot) ?? MASCOTS[3]);
  const dirty = $derived(
    (pSkin !== null && pSkin !== app.skins.activeId) ||
      (pCape !== undefined && pCape !== app.capes.activeId) ||
      (pMascot !== undefined && pMascot !== app.skins.mascot),
  );

  $effect(() => {
    const id = skin?.id;
    if (!id) return;
    let alive = true;
    app
      .skinTexture(id)
      .then((s) => alive && (skinSrc = s))
      .catch(() => {});
    return () => {
      alive = false;
    };
  });

  $effect(() => {
    const id = capeId;
    let alive = true;
    if (!id) {
      capeSrc = null;
      return;
    }
    app
      .capeTexture(id)
      .then((s) => alive && (capeSrc = s || null))
      .catch(() => alive && (capeSrc = null));
    return () => {
      alive = false;
    };
  });

  // Превью: фигура спереди для скинов, лицевая сторона для плащей.
  $effect(() => {
    for (const s of app.skins.skins) {
      const key = `s:${s.id}:${s.slim}`;
      if (previews[key]) continue;
      app
        .skinTexture(s.id)
        .then((tex) => frontDataUrl(tex, s.slim, 6))
        .then((url) => (previews = { ...previews, [key]: url }))
        .catch(() => {});
    }
  });
  $effect(() => {
    for (const c of app.capes.capes) {
      const key = `c:${c.id}`;
      if (previews[key]) continue;
      app
        .capeTexture(c.id)
        .then((tex) => (tex ? capeFrontDataUrl(tex, 8) : Promise.reject()))
        .then((url) => (previews = { ...previews, [key]: url }))
        .catch(() => {});
    }
  });

  async function wear() {
    if (!dirty || wearing) return;
    wearing = true;
    try {
      if (pSkin !== null && pSkin !== app.skins.activeId) app.skins = await api.skinSetActive(pSkin);
      if (pCape !== undefined && pCape !== app.capes.activeId) app.capes = await api.capeSetActive(pCape);
      if (pMascot !== undefined && pMascot !== app.skins.mascot) app.skins = await api.skinSetMascot(pMascot);
      pSkin = null;
      pCape = undefined;
      pMascot = undefined;
      app.toast("ok", t("wardrobe.wornToast"));
    } catch (e) {
      app.fail(e);
    } finally {
      wearing = false;
    }
  }

  async function addByNick(e: SubmitEvent, close: () => void) {
    e.preventDefault();
    const err = nickError(nick);
    if (err) {
      nickErr = t(err);
      return;
    }
    adding = true;
    try {
      app.skins = await api.skinAddNick(nick.trim());
      pSkin = null;
      app.toast("ok", t("wardrobe.addedToast", { name: nick.trim() }));
      nick = "";
      nickErr = null;
      close();
    } catch (er) {
      nickErr = errorText(er);
    } finally {
      adding = false;
    }
  }

  async function importSkin(close: () => void) {
    close();
    if (!isTauri) {
      app.toast("info", t("common.previewOnly"));
      return;
    }
    const path = await pickPng(t("wardrobe.skinTitle"));
    if (!path) return;
    try {
      app.skins = await api.skinImport(path, skin?.slim ?? false);
      pSkin = null;
      app.toast("ok", t("wardrobe.addedToast", { name: app.activeSkin?.name ?? "" }));
    } catch (e) {
      app.toast("error", errorText(e));
    }
  }

  async function importCape() {
    if (!isTauri) {
      app.toast("info", t("common.previewOnly"));
      return;
    }
    const path = await pickPng(t("wardrobe.capeTitle"));
    if (!path) return;
    try {
      app.capes = await api.capeImport(path);
      pCape = undefined;
      if (app.activeCape) app.toast("ok", t("wardrobe.capeToast", { name: app.capeName(app.activeCape) }));
    } catch (e) {
      app.toast("error", errorText(e));
    }
  }

  async function setModel(slim: boolean) {
    if (!skin || skin.slim === slim) return;
    try {
      app.skins = await api.skinSetModel(skin.id, slim);
    } catch (e) {
      app.fail(e);
    }
  }

  async function renameSkin(s: SkinEntry) {
    const name = await app.prompt({ title: t("wardrobe.renameTitle"), label: t("wardrobe.renameTitle"), value: s.name, validate: nameError });
    if (!name || name === s.name) return;
    try {
      app.skins = await api.skinRename(s.id, name);
    } catch (e) {
      app.fail(e);
    }
  }

  async function deleteSkin(s: SkinEntry) {
    if (!(await app.confirm({ title: t("wardrobe.deleteTitle", { name: s.name }), body: t("wardrobe.deleteBody") }))) return;
    try {
      app.skins = await api.skinDelete(s.id);
      app.forgetTexture("skin", s.id);
      if (pSkin === s.id) pSkin = null;
    } catch (e) {
      app.fail(e);
    }
  }

  async function deleteCape(c: CapeEntry) {
    if (!(await app.confirm({ title: t("wardrobe.deleteCapeTitle", { name: c.name }), body: t("wardrobe.deleteBody") }))) return;
    try {
      app.capes = await api.capeDelete(c.id);
      app.forgetTexture("cape", c.id);
      if (pCape === c.id) pCape = undefined;
    } catch (e) {
      app.fail(e);
    }
  }

  function sourceLabel(s: SkinEntry) {
    if (s.source === "mojang") return t("wardrobe.source.mojang", { nick: s.nick ?? s.name });
    if (s.source === "builtin") return t("wardrobe.source.builtin");
    return t("wardrobe.source.file");
  }

  const heroName = $derived(
    tab === "mascots" ? tk(`wardrobe.mascots.${mascot}`) : tab === "capes" ? (cape ? app.capeName(cape) : t("wardrobe.noCape")) : (skin?.name ?? "—"),
  );
  const heroMeta = $derived(
    tab === "mascots"
      ? mascot === "none"
        ? t("wardrobe.mascotNoneMeta")
        : t("wardrobe.mascotMeta")
      : tab === "capes"
        ? cape
          ? cape.kind === "builtin"
            ? t("wardrobe.phaseCape")
            : t("wardrobe.customCape")
          : t("wardrobe.noCapeD")
        : skin
          ? `${sourceLabel(skin)} · ${skin.slim ? t("wardrobe.slimLong") : t("wardrobe.classicLong")}`
          : "",
  );
  const moonD = moonPath(0.64, 100, 96);
</script>

{#snippet mascotArt(m: (typeof MASCOTS)[number], size: number)}
  <svg width={size} height={size} viewBox="0 0 64 64" aria-hidden="true">
    {#if m.id === "none"}
      <circle cx="32" cy="32" r="23" fill="none" stroke="var(--line-strong)" stroke-width="2" stroke-dasharray="4 4" />
    {:else}
      <circle cx="32" cy="32" r="24" fill="#2A2A2F" />
      <path d={moonPath(m.phase, 32, 24)} fill={m.light} />
      <circle cx="26" cy="30" r="3" fill="#1A1307" />
      <circle cx="38" cy="30" r="3" fill="#1A1307" />
    {/if}
  </svg>
{/snippet}

<section class="ward">
  <div class="stage">
    <svg class="bgmoon" viewBox="0 0 200 200" aria-hidden="true">
      <circle cx="100" cy="100" r="96" fill="var(--mark-dark)" />
      <path d={moonD} fill="var(--bone)" />
    </svg>
    <div class="glow" aria-hidden="true"></div>
    <div class="viewer">
      <SkinViewer3D bind:this={viewer} active={app.page === "wardrobe"} skin={skinSrc} cape={capeSrc} slim={skin?.slim ?? false} zoom={0.68} yaw={tab === "capes" ? Math.PI - 0.5 : -0.45} />
    </div>
    {#if mascot !== "none"}
      <div class="pet" aria-hidden="true">{@render mascotArt(mascotDef, 54)}</div>
    {/if}
    <div class="htext">
      <div class="eyebrow plain">{t("wardrobe.eyebrow")}</div>
      <div class="hname truncate-1">{heroName}</div>
      <div class="hmeta truncate-1">{heroMeta}</div>
    </div>
    <div class="rot">
      <button class="rotbtn" onclick={() => viewer?.resetView()} title={t("wardrobe.resetView")} aria-label={t("wardrobe.resetView")}><RotateCcw size={16} /></button>
      <span>{t("wardrobe.rotateHint")}</span>
    </div>
  </div>

  <div class="side">
    <Segmented
      options={[
        { value: "skins", label: t("wardrobe.skins") },
        { value: "capes", label: t("wardrobe.capes") },
        { value: "mascots", label: t("wardrobe.mascotsTab") },
      ]}
      value={tab}
      onchange={(v) => (tab = v)}
      label={t("wardrobe.title")}
    />

    <div class="lib">
      {#key tab}
        <div class="page-in">
          {#if tab === "skins"}
            <div class="skins">
              {#each app.skins.skins as s (s.id)}
                {@const on = s.id === skin?.id}
                <div class="th" class:on>
                  <button class="pick" onclick={() => (pSkin = s.id)} aria-pressed={on} aria-label={s.name}></button>
                  {#if previews[`s:${s.id}:${s.slim}`]}<img src={previews[`s:${s.id}:${s.slim}`]} alt="" />{:else}<span class="ph"></span>{/if}
                  <span class="nm truncate-1">{s.name}</span>
                  {#if s.id === app.skins.activeId}<span class="worn badge badge-soft">{t("wardrobe.wearingBadge")}</span>{/if}
                  <span class="tools">
                    <button class="icon-btn tb" onclick={() => renameSkin(s)} title={t("common.rename")} aria-label={t("common.rename")}><Pencil size={13} /></button>
                    {#if s.source !== "builtin"}
                      <button class="icon-btn tb danger" onclick={() => deleteSkin(s)} title={t("common.delete")} aria-label={t("common.delete")}><X size={14} /></button>
                    {/if}
                  </span>
                </div>
              {/each}
              <button class="add" onclick={(e) => addPop.toggle(e.currentTarget)} aria-haspopup="true" aria-expanded="false">
                <Plus size={20} />
                <span>{t("wardrobe.addTile1")}<br />{t("wardrobe.addTile2")}</span>
              </button>
            </div>
            <div class="model">
              <span class="mlabel">{t("wardrobe.modelLabel")}</span>
              <Segmented
                size="sm"
                options={[
                  { value: "classic", label: t("wardrobe.classicLong") },
                  { value: "slim", label: t("wardrobe.slimLong") },
                ]}
                value={skin?.slim ? "slim" : "classic"}
                onchange={(v) => setModel(v === "slim")}
                label={t("wardrobe.modelLabel")}
              />
            </div>
          {:else if tab === "capes"}
            <div class="capes">
              {#each app.capes.capes as c (c.id)}
                {@const on = c.id === capeId}
                <div class="cape" class:on>
                  <button class="pick" onclick={() => (pCape = c.id)} aria-pressed={on} aria-label={app.capeName(c)}></button>
                  <span class="sw">{#if previews[`c:${c.id}`]}<img src={previews[`c:${c.id}`]} alt="" />{/if}</span>
                  <span class="ctext">
                    <span class="cname truncate-1">{app.capeName(c)}{#if c.id === app.capes.activeId}<span class="worn badge badge-soft">{t("wardrobe.wearingBadge")}</span>{/if}</span>
                    <span class="cnote truncate-1">{c.kind === "builtin" ? tk(`wardrobe.capeNotes.${c.id}`) : t("wardrobe.customCape")}</span>
                  </span>
                  {#if c.kind === "custom"}
                    <button class="icon-btn tb danger del" onclick={() => deleteCape(c)} title={t("common.delete")} aria-label={t("common.delete")}><X size={14} /></button>
                  {/if}
                </div>
              {/each}
              <div class="cape" class:on={capeId === null}>
                <button class="pick" onclick={() => (pCape = null)} aria-pressed={capeId === null} aria-label={t("wardrobe.noCape")}></button>
                <span class="sw none"></span>
                <span class="ctext">
                  <span class="cname">{t("wardrobe.noCape")}{#if app.capes.activeId === null}<span class="worn badge badge-soft">{t("wardrobe.wearingBadge")}</span>{/if}</span>
                  <span class="cnote">{t("wardrobe.noCapeNote")}</span>
                </span>
              </div>
              <button class="cape addcape" onclick={importCape}><Upload size={17} />{t("wardrobe.addCape")}</button>
            </div>
          {:else}
            <div class="pets">
              {#each MASCOTS as m (m.id)}
                {@const on = m.id === mascot}
                <button class="th pet-tile" class:on onclick={() => (pMascot = m.id)} aria-pressed={on}>
                  {@render mascotArt(m, 64)}
                  <span class="nm">{tk(`wardrobe.mascots.${m.id}`)}</span>
                  {#if m.id === app.skins.mascot}<span class="worn badge badge-soft">{t("wardrobe.wearingBadge")}</span>{/if}
                </button>
              {/each}
            </div>
            <p class="petnote">{t("wardrobe.mascotD")}</p>
          {/if}
        </div>
      {/key}
    </div>

    <div class="foot">
      <p class="honest">{t("wardrobe.honest")}</p>
      <button class="btn btn-primary wear" onclick={wear} disabled={!dirty || wearing}>{dirty ? t("wardrobe.wear") : t("wardrobe.worn")}</button>
    </div>
  </div>
</section>

<Popover bind:this={addPop} placement="bottom-start" width={320} label={t("wardrobe.addSkin")} onclose={() => (nickErr = null)}>
  {#snippet children(close)}
    <div class="addpop">
      <form class="nickform" onsubmit={(e) => addByNick(e, close)}>
        <div class="field-icon">
          <UserRound size={16} />
          <input
            class="field"
            placeholder={t("wardrobe.nickPlaceholder")}
            bind:value={nick}
            maxlength={16}
            spellcheck="false"
            aria-label={t("wardrobe.nickPlaceholder")}
            aria-invalid={nickErr ? "true" : "false"}
            oninput={() => (nickErr = null)}
          />
        </div>
        <button class="btn btn-secondary" type="submit" disabled={adding}>{t("wardrobe.addByNick")}</button>
      </form>
      {#if nickErr}<div class="field-error">{nickErr}</div>{/if}
      <div class="menu-sep"></div>
      <button class="menu-item" onclick={() => importSkin(close)}><Upload size={16} />{t("wardrobe.importPng")}</button>
    </div>
  {/snippet}
</Popover>

<style>
  .ward {
    position: relative;
    display: grid;
    flex: 1;
    grid-template-columns: minmax(0, 1fr) minmax(420px, 608px);
    gap: clamp(24px, 5.5vw, 80px);
    min-height: 0;
    padding: clamp(20px, 4vh, 36px) clamp(32px, 5vw, 72px) clamp(24px, 4.4vh, 40px) clamp(24px, 4.2vw, 60px);
  }

  /* ---------------------------------------------------------------- сцена */
  .stage {
    position: relative;
    min-width: 0;
    min-height: 0;
  }
  .bgmoon {
    position: absolute;
    top: 6%;
    left: 50%;
    width: min(100%, 92vh);
    aspect-ratio: 1;
    opacity: 0.16;
    transform: translateX(-54%);
    pointer-events: none;
  }
  .glow {
    position: absolute;
    inset: 0;
    background:
      radial-gradient(38% 10% at 50% 82%, color-mix(in srgb, var(--acc) 16%, transparent), transparent 70%),
      radial-gradient(60% 60% at 50% 52%, color-mix(in srgb, var(--bone) 5%, transparent), transparent 70%);
    pointer-events: none;
  }
  .viewer {
    position: absolute;
    inset: clamp(72px, 11vh, 104px) 0 56px;
  }
  .pet {
    position: absolute;
    top: 24%;
    left: calc(50% + min(15vh, 120px));
    pointer-events: none;
  }
  .htext {
    position: absolute;
    top: 4px;
    left: 12px;
    max-width: 70%;
    pointer-events: none;
  }
  .eyebrow.plain::before {
    display: none;
  }
  .eyebrow.plain {
    font-size: 11px;
  }
  .hname {
    margin-top: 10px;
    font: 600 28px/1.2 var(--font-display);
    letter-spacing: -0.01em;
  }
  .hmeta {
    margin-top: 6px;
    color: var(--dust);
    font-size: 13.5px;
  }
  .rot {
    position: absolute;
    bottom: 0;
    left: 50%;
    display: flex;
    align-items: center;
    gap: 10px;
    color: var(--ash);
    font-size: 12.5px;
    transform: translateX(-50%);
    white-space: nowrap;
  }
  .rotbtn {
    display: grid;
    place-items: center;
    width: 40px;
    height: 40px;
    border: 0;
    border-radius: 9999px;
    background: var(--fill-2);
    box-shadow: inset 0 0 0 1px var(--line-strong);
    color: var(--dust);
    cursor: pointer;
    transition:
      background-color var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .rotbtn:hover {
    background: var(--fill-3);
    color: var(--bone);
  }

  /* ---------------------------------------------------------------- библиотека */
  .side {
    display: flex;
    flex-direction: column;
    min-width: 0;
    min-height: 0;
  }
  .lib {
    flex: 1;
    min-height: 0;
    margin-top: 22px;
    margin-right: -8px;
    padding: 2px 8px 8px 2px;
    overflow-y: auto;
  }
  .skins {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 14px;
  }
  .th {
    position: relative;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: flex-end;
    height: 172px;
    overflow: hidden;
    border: 0;
    border-radius: var(--r-card);
    background: var(--surface-1);
    box-shadow: inset 0 0 0 1px var(--line);
    color: var(--dust);
    cursor: pointer;
    transition:
      transform 300ms var(--ease),
      box-shadow var(--dur) var(--ease);
  }
  .th:hover {
    transform: translateY(-2px);
    box-shadow: inset 0 0 0 1px var(--line-strong);
  }
  .th.on {
    box-shadow: inset 0 0 0 1.5px var(--acc);
    color: var(--bone);
  }
  .pick {
    position: absolute;
    inset: 0;
    z-index: 1;
    border: 0;
    border-radius: inherit;
    background: none;
    cursor: pointer;
  }
  .th img {
    width: 118px;
    max-width: 90%;
    height: 132px;
    object-fit: contain;
    image-rendering: pixelated;
  }
  .ph {
    width: 60px;
    height: 120px;
    border-radius: var(--r-inner);
    background: var(--fill-1);
  }
  .nm {
    max-width: 100%;
    padding: 6px 10px 10px;
    font-size: 12.5px;
  }
  .worn {
    position: absolute;
    top: 8px;
    left: 8px;
    height: 18px;
    padding: 0 6px;
    font-size: 9.5px;
  }
  .tools {
    position: absolute;
    top: 6px;
    right: 6px;
    z-index: 2;
    display: flex;
    gap: 2px;
    opacity: 0;
    transition: opacity var(--dur) var(--ease);
  }
  .th:hover .tools,
  .th:focus-within .tools {
    opacity: 1;
  }
  .tb {
    width: 26px;
    height: 26px;
    background: color-mix(in srgb, var(--surface-1) 80%, transparent);
  }
  .add {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 8px;
    height: 172px;
    padding: 0 14px;
    border: 1px dashed var(--line-strong);
    border-radius: var(--r-card);
    background: none;
    color: var(--dust);
    font-size: 13px;
    line-height: 1.4;
    text-align: center;
    cursor: pointer;
    transition:
      border-color var(--dur) var(--ease),
      color var(--dur) var(--ease);
  }
  .add:hover,
  .add:global([aria-expanded="true"]) {
    border-color: var(--acc);
    color: var(--bone);
  }
  .model {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-top: 22px;
  }
  .mlabel {
    color: var(--dust);
    font-size: 13.5px;
  }

  .capes {
    display: flex;
    flex-direction: column;
    gap: 10px;
  }
  .cape {
    position: relative;
    display: flex;
    align-items: center;
    gap: 14px;
    height: 64px;
    padding: 0 16px;
    border: 0;
    border-radius: var(--r-btn);
    background: var(--surface-1);
    box-shadow: inset 0 0 0 1px var(--line);
    color: var(--bone);
    text-align: left;
    transition: box-shadow var(--dur) var(--ease);
  }
  .cape:hover {
    box-shadow: inset 0 0 0 1px var(--line-strong);
  }
  .cape.on {
    box-shadow: inset 0 0 0 1.5px var(--acc);
  }
  .sw {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 22px;
    height: 34px;
    overflow: hidden;
    border-radius: 4px;
    background: var(--surface-3);
  }
  .sw img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    image-rendering: pixelated;
  }
  .sw.none {
    background: none;
    box-shadow: inset 0 0 0 1px var(--line-strong);
  }
  .ctext {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;
  }
  .cname {
    display: flex;
    align-items: center;
    gap: 8px;
    font-weight: 600;
  }
  .cname .worn {
    position: static;
  }
  .cnote {
    margin-top: 2px;
    color: var(--dust);
    font-size: 12.5px;
  }
  .del {
    position: relative;
    z-index: 2;
  }
  .addcape {
    border: 1px dashed var(--line-strong);
    background: none;
    box-shadow: none;
    color: var(--dust);
    font-size: 14px;
    cursor: pointer;
  }
  .addcape:hover {
    border-color: var(--acc);
    color: var(--bone);
    box-shadow: none;
  }

  .pets {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 14px;
  }
  .pet-tile {
    justify-content: center;
    height: 150px;
  }
  .pet-tile .nm {
    padding-top: 12px;
  }
  .petnote {
    max-width: 520px;
    margin: 20px 0 0;
    color: var(--dust);
    font-size: 13.5px;
    line-height: 1.55;
  }

  .foot {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 14px;
    padding-top: 16px;
  }
  .honest {
    flex: 1;
    margin: 0;
    color: var(--ash);
    font-size: 13px;
    line-height: 1.5;
  }
  .wear {
    height: 50px;
    padding: 0 24px;
  }

  .addpop {
    padding: 12px;
  }
  .nickform {
    display: flex;
    gap: 8px;
  }
  .nickform .field-icon {
    flex: 1;
  }
  .addpop .field-error {
    margin-top: 6px;
  }
  .addpop .menu-item {
    margin-top: 2px;
  }

  @media (max-width: 1180px) {
    .skins,
    .pets {
      grid-template-columns: repeat(3, minmax(0, 1fr));
    }
  }
</style>
