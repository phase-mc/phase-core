<script lang="ts">
  // Друзья: общий список для всех профилей (friends.json). В игре у них свой цвет и метки.
  import { UserMinus, UserPlus, UsersRound } from "@lucide/svelte";
  import { api, toApiError } from "../lib/api";
  import { MAX_FRIENDS, reasonOf } from "../lib/configs";
  import { shortId } from "../lib/format";
  import { t } from "../lib/i18n/index.svelte";
  import { app, errorText } from "../lib/stores/app.svelte";
  import { nickError } from "../lib/validate";

  let nick = $state("");
  let err = $state<string | null>(null);
  let adding = $state(false);
  let removing = $state<Record<string, boolean>>({});
  let input = $state<HTMLInputElement | null>(null);
  let card = $state<HTMLElement | null>(null);

  const list = $derived(app.friends.friends);
  const full = $derived(list.length >= MAX_FRIENDS);

  // Переход из палитры «Друзья» — карточка в поле зрения и фокус в поле ника.
  $effect(() => {
    if (app.pendingFocus !== "friendAdd" || !input || !card) return;
    app.pendingFocus = null;
    const el = input;
    const box = card;
    requestAnimationFrame(() => {
      box.scrollIntoView({ block: "nearest" });
      el.focus();
    });
  });

  async function add() {
    const name = nick.trim();
    const v = nickError(name);
    if (v) {
      err = t(v);
      return;
    }
    if (list.some((f) => f.name.toLowerCase() === name.toLowerCase())) {
      err = t("validate.friendDuplicate");
      return;
    }
    adding = true;
    err = null;
    try {
      app.friends = await api.friendsAdd(name);
      nick = "";
      app.toast("ok", t("network.friends.added", { name }));
    } catch (e) {
      err = reasonOf(toApiError(e)) === "limit" ? t("network.friends.limit") : errorText(e);
    } finally {
      adding = false;
    }
  }

  async function remove(name: string) {
    removing = { ...removing, [name]: true };
    try {
      app.friends = await api.friendsRemove(name);
      app.toast("info", t("network.friends.removed", { name }), {
        label: t("common.undo"),
        run: () => {
          api
            .friendsAdd(name)
            .then((l) => (app.friends = l))
            .catch((e) => app.fail(e));
        },
      });
    } catch (e) {
      app.fail(e);
    } finally {
      const { [name]: _, ...rest } = removing;
      removing = rest;
    }
  }
</script>

<div class="card card-pad fr" bind:this={card}>
  <div class="fhead">
    <span class="ficon"><UsersRound size={18} /></span>
    <h3 class="section-title">{t("network.friends.title")}</h3>
    <span class="grow"></span>
    <span class="caption num">{t("network.friends.count", { n: list.length })}</span>
  </div>
  <p class="caption flead">{t("network.friends.lead")}</p>

  <form
    class="add"
    onsubmit={(e) => {
      e.preventDefault();
      void add();
    }}
  >
    <input
      bind:this={input}
      bind:value={nick}
      class="field"
      maxlength={16}
      spellcheck="false"
      autocomplete="off"
      placeholder={t("network.friends.placeholder")}
      aria-label={t("network.friends.placeholder")}
      aria-invalid={err ? "true" : "false"}
      aria-describedby={err ? "friend-err" : undefined}
      disabled={full}
      oninput={() => (err = null)}
    />
    <button class="btn btn-secondary" type="submit" disabled={adding || full || !nick.trim()}>
      <UserPlus size={16} />{t("network.friends.add")}
    </button>
  </form>
  {#if err}<div class="field-error" id="friend-err" role="alert">{err}</div>{:else if full}<div class="caption limit">{t("network.friends.limit")}</div>{/if}

  {#if list.length === 0}
    <div class="empty">
      <div class="etitle">{t("network.friends.emptyTitle")}</div>
      <p class="caption">{t("network.friends.emptyBody")}</p>
    </div>
  {:else}
    <ul class="flist">
      {#each list as f (f.name)}
        <li class="friend">
          <span class="mono-tile" aria-hidden="true">{f.name.slice(0, 1).toUpperCase()}</span>
          <span class="who">
            <span class="nm truncate-1">{f.name}</span>
            {#if f.uuid}<span class="uid mono">{shortId(f.uuid)}</span>{/if}
          </span>
          <button
            class="icon-btn danger"
            disabled={removing[f.name]}
            onclick={() => remove(f.name)}
            title={t("network.friends.remove")}
            aria-label={`${t("network.friends.remove")}: ${f.name}`}
          >
            <UserMinus size={16} />
          </button>
        </li>
      {/each}
    </ul>
  {/if}
</div>

<style>
  .fhead {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .ficon {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 34px;
    height: 34px;
    border-radius: var(--r-control);
    background: var(--acc-tint);
    color: var(--acc-text);
  }
  .grow {
    flex: 1;
  }
  .flead {
    margin: 8px 0 14px;
  }
  .add {
    display: flex;
    gap: 8px;
  }
  .add .field {
    flex: 1;
    min-width: 0;
  }
  .limit {
    margin-top: 6px;
  }
  .empty {
    margin-top: 14px;
    padding: 16px;
    border-radius: var(--r-inner);
    background: var(--surface-2);
    text-align: center;
  }
  .etitle {
    font-size: 14px;
    font-weight: 600;
  }
  .empty p {
    margin: 4px 0 0;
  }
  .flist {
    display: flex;
    flex-direction: column;
    max-height: 320px;
    margin: 14px 0 0;
    padding: 0;
    overflow-y: auto;
    list-style: none;
  }
  .friend {
    display: flex;
    align-items: center;
    gap: 10px;
    min-height: 46px;
    padding: 4px 0;
    border-bottom: 1px solid var(--line);
  }
  .friend:last-child {
    border-bottom: 0;
  }
  .mono-tile {
    display: grid;
    flex-shrink: 0;
    place-items: center;
    width: 32px;
    height: 32px;
    border-radius: var(--r-inner);
    background: var(--surface-3);
    color: var(--bone);
    font: 600 13px var(--font-mono);
  }
  .who {
    display: flex;
    flex: 1;
    align-items: baseline;
    gap: 8px;
    min-width: 0;
  }
  .nm {
    font-size: 14px;
    font-weight: 600;
  }
  .uid {
    flex-shrink: 0;
    color: var(--ash);
    font-size: 11px;
  }
</style>
