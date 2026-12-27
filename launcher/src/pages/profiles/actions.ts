// Действия над профилем, общие для сетки, инспектора и страницы профиля.
import { api, type Profile } from "../../lib/api";
import { t } from "../../lib/i18n/index.svelte";
import { app } from "../../lib/stores/app.svelte";
import { nameError } from "../../lib/validate";

export async function renameProfile(p: Profile) {
  const name = await app.prompt({
    title: t("profiles.renameTitle"),
    label: t("profiles.profileName"),
    value: p.name,
    validate: nameError,
  });
  if (name && name.trim() !== p.name) await app.profileAction(() => api.profileRename(p.id, name.trim()));
}

export async function duplicateProfile(p: Profile) {
  const name = await app.prompt({
    title: t("profiles.duplicateTitle"),
    lead: t("profiles.duplicateLead"),
    label: t("profiles.profileName"),
    value: [...t("profiles.duplicateName", { name: p.name })].slice(0, 32).join(""),
    confirmText: t("common.duplicate"),
    validate: nameError,
  });
  if (!name) return;
  if (await app.profileAction(() => api.profileDuplicate(p.id, name.trim()))) {
    app.profilesSelected = app.profiles.activeId;
  }
}

export async function deleteProfile(p: Profile) {
  const ok = await app.confirm({ title: t("profiles.deleteTitle", { name: p.name }), body: t("profiles.deleteBody") });
  if (!ok) return;
  if (await app.profileAction(() => api.profileDelete(p.id))) {
    if (app.profilesSelected === p.id) app.profilesSelected = null;
    if (app.profileOpen === p.id) app.profileOpen = null;
    if (app.modsProfile === p.id) app.modsProfile = null;
  }
}

/** Поиск виновного мода: спрашивает, запускает и открывает обзор профиля, где идёт поиск. */
export async function startCulpritSearch(id: string): Promise<boolean> {
  const ok = await app.confirm({ title: t("culprit.startTitle"), body: t("culprit.startBody"), confirmText: t("culprit.go"), danger: false });
  if (!ok) return false;
  try {
    await api.culpritStart(id);
  } catch (e) {
    app.fail(e);
    return false;
  }
  app.overviewVersion++;
  app.openProfile(id, "overview");
  return true;
}

export function openProfileFolder(id: string) {
  api.openFolder("game", id).catch((e) => app.fail(e));
}

export function canDelete(p: Profile) {
  return app.profiles.profiles.length > 1 && !(app.busy && app.game.profileId === p.id);
}

/** Импорт модпака .mrpack новым профилем (плитка «Перетащите сюда» и выбор файла). */
export async function importMrpack(path: string): Promise<boolean> {
  if (!path.toLowerCase().endsWith(".mrpack")) {
    app.toast("error", t("profiles.dropOnlyMrpack"));
    return false;
  }
  try {
    const res = await api.profileImportMrpack(path, null);
    app.profiles = res.profiles;
    app.profilesSelected = res.profileId;
    app.overviewVersion++;
    const p = app.profileById(res.profileId);
    if (p) app.toast("ok", t("profiles.wizard.createdToast", { name: p.name }));
    if (res.skipped.length) app.toast("info", t("profiles.wizard.skippedToast", { n: res.skipped.length }));
    return true;
  } catch (e) {
    app.fail(e);
    return false;
  } finally {
    app.packProgress = null;
  }
}
