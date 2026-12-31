<script lang="ts">
  // Проверка до запуска: какие моды не дадут игре открыться и чем это исправить, по строке на проблему.
  import { ChevronDown, TriangleAlert } from "@lucide/svelte";
  import { api, toApiError, type InstalledItem, type ModProblem, type Profile } from "../lib/api";
  import { t, tk } from "../lib/i18n/index.svelte";
  import { describeProblem } from "../lib/modProblems";
  import { app } from "../lib/stores/app.svelte";

  let { profile }: { profile: Profile } = $props();

  const FIRST = 5;
  const words = { get or() { return t("modcheck.or"); }, newer: (v: string) => t("modcheck.newer", { v }) };

  let list = $state<ModProblem[]>([]);
  let working = $state<string | null>(null);
  let all = $state(false);
  let shownFor = "";

  const locked = $derived(working !== null || (app.busy && app.game.profileId === profile.id));
  const shown = $derived(all ? list : list.slice(0, FIRST));
  const keyOf = (p: ModProblem) => `${p.kind}|${p.file}|${p.need}`;

  $effect(() => {
    const id = profile.id;
    void app.overviewVersion;
    void app.contentVersion;
    void profile.mcVersion;
    void profile.core;
    const refused = !!app.modsRefused[id];
    let alive = true;
    if (shownFor !== id) {
      shownFor = id;
      list = [];
      all = false;
    }
    api
      .modsCheck(id, refused)
      .then((l) => {
        if (!alive) return;
        list = l;
        if (l.length === 0) app.modsFixed(id);
      })
      // Проверка помогает, но не обязательна: без неё профиль работает как раньше.
      .catch(() => alive && (list = []));
    return () => {
      alive = false;
    };
  });

  async function run(p: ModProblem, fn: (id: string) => Promise<InstalledItem[]>) {
    if (locked) return;
    const id = profile.id;
    working = keyOf(p);
    try {
      app.setContent(id, "mod", await fn(id));
    } catch (e) {
      const target = describeProblem(p, words).target;
      if (toApiError(e).code === "not_found" && target) {
        app.toast("info", t("modcheck.notFound", { need: target.need }), { label: t("modcheck.search"), run: () => app.searchMods(id, target.need) });
      } else app.fail(e);
    } finally {
      working = null;
    }
  }

  const turn = (p: ModProblem, file: string, on: boolean) => run(p, (id) => api.contentSetEnabled(id, "mod", file, on));

  function fix(p: ModProblem) {
    const v = describeProblem(p, words);
    if (v.fix === "enable" && p.fixFile) void turn(p, p.fixFile, true);
    else if (v.target) {
      const { need, wants, replace } = v.target;
      void run(p, (id) => api.modsInstallNeed(id, need, wants, replace));
    }
  }
</script>

{#if list.length}
  <div class="card chk" aria-live="polite">
    <div class="head">
      <span class="icon"><TriangleAlert size={18} /></span>
      <div class="grow">
        <h3 class="section-title">{t("modcheck.title")}</h3>
        <p class="caption">{t("modcheck.lead")}</p>
      </div>
    </div>
    <ul>
      {#each shown as p (keyOf(p))}
        {@const v = describeProblem(p, words)}
        <li>
          <div class="grow">
            <div class="name truncate-1" title={p.file}>{p.name}</div>
            <div class="caption why">{tk(`modcheck.${v.key}`, v.params)}</div>
          </div>
          <div class="acts">
            {#if v.fix}
              <button class="btn btn-accent btn-sm" disabled={locked} onclick={() => fix(p)}>
                {working === keyOf(p) ? t("modcheck.working") : tk(`modcheck.fix.${v.fix}`)}
              </button>
            {/if}
            {#if p.kind === "conflict" && p.needFile}
              <button class="btn btn-secondary btn-sm" disabled={locked} onclick={() => turn(p, p.needFile!, false)}>{t("modcheck.offNamed", { name: p.needName })}</button>
            {/if}
            <button class="btn btn-ghost btn-sm" disabled={locked} onclick={() => turn(p, p.file, false)}>
              {p.kind === "conflict" ? t("modcheck.offNamed", { name: p.name }) : t("modcheck.off")}
            </button>
          </div>
        </li>
      {/each}
    </ul>
    {#if list.length > FIRST}
      <button class="btn btn-ghost btn-sm more" aria-expanded={all} onclick={() => (all = !all)}>
        <span class="chev" class:up={all}><ChevronDown size={15} /></span>{all ? t("modcheck.less") : t("modcheck.more", { n: list.length - FIRST })}
      </button>
    {/if}
  </div>
{/if}

<style>
  .chk {
    container-type: inline-size;
    padding: 18px 20px 12px;
    box-shadow: var(--selected);
  }
  .head,
  li {
    display: flex;
    align-items: center;
    gap: 14px;
  }
  .icon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 38px;
    height: 38px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .grow {
    flex: 1;
    min-width: 0;
  }
  .grow .caption {
    margin: 3px 0 0;
  }
  ul {
    margin: 12px 0 0;
    padding: 0;
    list-style: none;
  }
  li {
    padding: 10px 0;
    border-top: 1px solid var(--line);
  }
  .name {
    font-size: 14px;
    font-weight: 600;
  }
  .why {
    overflow-wrap: anywhere;
  }
  .acts {
    display: flex;
    flex-shrink: 0;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 8px;
    max-width: 55%;
  }
  /* В листе профиля узко: кнопки под текстом, вторая подпись не сжимает первую. */
  @container (max-width: 520px) {
    li {
      flex-wrap: wrap;
      gap: 8px;
    }
    li .grow {
      flex-basis: 100%;
    }
    .acts {
      justify-content: flex-start;
      max-width: none;
    }
  }
  .more {
    margin-bottom: 4px;
  }
  .chev {
    display: inline-flex;
    transition: transform 0.2s;
  }
  .chev.up {
    transform: rotate(180deg);
  }
</style>
