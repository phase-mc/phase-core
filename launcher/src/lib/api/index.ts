// Фасад API лаунчера. В окне Tauri — настоящие команды бэкенда.
// В обычном браузере (только `npm run dev`) — адаптер предпросмотра из ./mock для проверки вёрстки.
import type {
  ApiError,
  Bootstrap,
  CacheInfo,
  CapeLibrary,
  CatalogPage,
  CatalogQuery,
  ClipInfo,
  ConfigInfo,
  ContentKind,
  ContinueItem,
  CoreModStatus,
  CrashInfo,
  CulpritSearch,
  CatalogKind,
  ModProblem,
  ProjectPage,
  EventMap,
  FolderTarget,
  FpsPreset,
  FriendList,
  GameState,
  GameVersion,
  InstalledItem,
  LanSession,
  LanStatus,
  LaunchIntent,
  LauncherUpdate,
  ModGroup,
  ModGroupToggle,
  PackExportResult,
  BringResult,
  BringSource,
  DropItem,
  DropResult,
  VersionChange,
  VersionChangeResult,
  Mascot,
  PackImportResult,
  PlayResult,
  Playtime,
  ProgressResult,
  ProfileBase,
  ProfileLog,
  ProfileOverview,
  ProfileSounds,
  ProfilesState,
  QuickPlay,
  ScreenshotInfo,
  ServerInfo,
  ServerStatus,
  Settings,
  SettingsPatch,
  SkinLibrary,
  SoundKind,
  SystemInfo,
  UpdateItem,
  WorldBackup,
  WorldInfo,
} from "./types";

export * from "./types";

type Invoke = <T>(cmd: string, args?: Record<string, unknown> | Uint8Array, options?: { headers: Record<string, string> }) => Promise<T>;
type Listen = <E extends keyof EventMap>(event: E, cb: (payload: EventMap[E]) => void) => Promise<() => void>;

export const isTauri = typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;

type ClipUrl = (profileId: string, file: string) => string | Promise<string>;

let backend: Promise<{ invoke: Invoke; listen: Listen; clipUrl: ClipUrl }> | null = null;

function load() {
  if (!backend) {
    backend = isTauri
      ? Promise.all([import("@tauri-apps/api/core"), import("@tauri-apps/api/event")]).then(([core, event]) => ({
          invoke: core.invoke as Invoke,
          listen: (async (name, cb) => event.listen(name, (e) => cb(e.payload as never))) as Listen,
          clipUrl: (profileId, file) => core.convertFileSrc(`${profileId}/${file}`, "clip"),
        }))
      : import("./mock").then((m) => {
          if (!import.meta.env.DEV) throw new Error("Phase Core запускается только в своём окне");
          return { invoke: m.mockInvoke as Invoke, listen: m.mockListen as Listen, clipUrl: (_, file) => m.mockClip(file) };
        });
  }
  return backend;
}

async function call<T>(cmd: string, args?: Record<string, unknown> | Uint8Array, options?: { headers: Record<string, string> }): Promise<T> {
  const b = await load();
  try {
    return await b.invoke<T>(cmd, args, options);
  } catch (e) {
    throw toApiError(e);
  }
}

export async function on<E extends keyof EventMap>(event: E, cb: (payload: EventMap[E]) => void) {
  const b = await load();
  return b.listen(event, cb);
}

export function toApiError(e: unknown): ApiError {
  if (e && typeof e === "object" && "code" in e && "message" in e) return e as ApiError;
  if (typeof e === "string") return { code: "unknown", message: e };
  if (e instanceof Error) return { code: "unknown", message: e.message };
  return { code: "unknown", message: "" };
}

export const api = {
  /** `refused` — запуск уже отказал: проверка без скидок на то, что лаунчер ставит сам. */
  modsCheck: (profileId: string, refused: boolean) => call<ModProblem[]>("mods_check", { profileId, refused }),
  /** Ставит с Modrinth мод по id из `fabric.mod.json`; нет точного совпадения — `not_found`. */
  modsInstallNeed: (profileId: string, need: string, wants: string[], replace: string | null) =>
    call<InstalledItem[]>("mods_install_need", { profileId, need, wants, replace }),
  culpritState: (profileId: string) => call<CulpritSearch | null>("culprit_state", { profileId }),
  culpritStart: (profileId: string) => call<CulpritSearch>("culprit_start", { profileId }),
  /** `broken` — проблема осталась с тем, что включено сейчас. */
  culpritAnswer: (profileId: string, broken: boolean) => call<CulpritSearch>("culprit_answer", { profileId, broken }),
  culpritFinish: (profileId: string, keepOff: boolean) => call<void>("culprit_finish", { profileId, keepOff }),
  profileVersionCheck: (id: string, mcVersion: string) => call<VersionChange>("profile_version_check", { id, mcVersion }),
  profileSetVersion: (id: string, mcVersion: string) => call<VersionChangeResult>("profile_set_version", { id, mcVersion }),
  profileExportMrpack: (profileId: string, path: string, name: string, version: string, configs: boolean) =>
    call<PackExportResult>("profile_export_mrpack", { profileId, path, name, version, configs }),
  launcherUpdateCheck: () => call<LauncherUpdate | null>("launcher_update_check"),
  /** Скачать, проверить подпись, установить; лаунчер закроется и откроется снова. */
  launcherUpdateInstall: (version: string) => call<void>("launcher_update_install", { version }),
  launcherUpdatePage: (version: string) => call<void>("launcher_update_page", { version }),
  bootstrap: () => call<Bootstrap>("app_bootstrap"),

  settingsUpdate: (patch: SettingsPatch) => call<Settings>("settings_update", { patch }),
  accountRemove: (uuid: string) => call<Settings>("account_remove", { uuid }),
  /** Отвечает, когда игрок закончил вход в браузере; отмена — ошибка `auth_cancelled`. */
  accountMsLogin: () => call<Settings>("account_ms_login"),
  accountMsCancel: () => call<void>("account_ms_cancel"),
  accountSetActive: (uuid: string) => call<Settings>("account_set_active", { uuid }),
  /** Тихая проверка активного аккаунта: ошибкой не отвечает. */
  accountRefresh: () => call<Settings>("account_refresh"),
  /** Прогресс прежнего ника в мирах профиля — активному аккаунту. */
  accountBringProgress: (oldUuid: string, profileId: string) =>
    call<ProgressResult>("account_bring_progress", { oldUuid, profileId }),
  oldNickForget: (uuid: string) => call<Settings>("old_nick_forget", { uuid }),

  profilesList: () => call<ProfilesState>("profiles_list"),
  listGameVersions: () => call<GameVersion[]>("list_game_versions"),
  profileCreate: (name: string, base: ProfileBase, mcVersion: string | null = null) =>
    call<ProfilesState>("profile_create", { name, base, mcVersion }),
  profileImportMrpack: (path: string, name: string | null) =>
    call<PackImportResult>("profile_import_mrpack", { path, name }),
  profileRename: (id: string, name: string) => call<ProfilesState>("profile_rename", { id, name }),
  profileDuplicate: (id: string, name: string) => call<ProfilesState>("profile_duplicate", { id, name }),
  profileDelete: (id: string) => call<ProfilesState>("profile_delete", { id }),
  profileSetActive: (id: string) => call<ProfilesState>("profile_set_active", { id }),
  profileSetPreset: (id: string, preset: FpsPreset) => call<ProfilesState>("profile_set_preset", { id, preset }),
  profileSetCompanion: (id: string, enabled: boolean) =>
    call<ProfilesState>("profile_set_companion", { id, enabled }),
  profileSetCore: (id: string, enabled: boolean) => call<ProfilesState>("profile_set_core", { id, enabled }),
  profileSetRam: (id: string, ramMb: number | null) => call<ProfilesState>("profile_set_ram", { id, ramMb }),
  profileOverview: (id: string) => call<ProfileOverview>("profile_overview", { id }),
  playtimeGet: () => call<Playtime>("playtime_get"),
  profileLatestLog: (id: string) => call<ProfileLog>("profile_latest_log", { id }),
  openFolder: (target: FolderTarget, profileId: string | null) => call<void>("open_folder", { target, profileId }),
  profileWorlds: (profileId: string) => call<WorldInfo[]>("profile_worlds", { profileId }),
  worldBackups: (profileId: string) => call<WorldBackup[]>("world_backups", { profileId }),
  worldBackupCreate: (profileId: string, world: string) => call<WorldBackup[]>("world_backup_create", { profileId, world }),
  worldBackupRestore: (profileId: string, world: string, id: string) =>
    call<WorldBackup[]>("world_backup_restore", { profileId, world, id }),
  worldBackupDelete: (profileId: string, world: string, id: string) =>
    call<WorldBackup[]>("world_backup_delete", { profileId, world, id }),
  /** Копия мира в профиль `to`, можно в тот же. Ответ — папка копии. */
  worldCopy: (profileId: string, world: string, to: string) => call<string>("world_copy", { profileId, world, to }),
  worldRename: (profileId: string, world: string, name: string) => call<WorldInfo[]>("world_rename", { profileId, world, name }),
  worldExport: (profileId: string, world: string, path: string) => call<void>("world_export", { profileId, world, path }),
  /** В корзину; копии мира остаются. */
  worldDelete: (profileId: string, world: string) => call<WorldInfo[]>("world_delete", { profileId, world }),
  profileServers: (profileId: string) => call<ServerInfo[]>("profile_servers", { profileId }),
  serverAdd: (profileId: string, name: string, address: string) => call<ServerInfo[]>("server_add", { profileId, name, address }),
  serverUpdate: (profileId: string, index: number, was: string, name: string, address: string) =>
    call<ServerInfo[]>("server_update", { profileId, index, was, name, address }),
  serverRemove: (profileId: string, index: number, was: string) => call<ServerInfo[]>("server_remove", { profileId, index, was }),
  /** `to` — место в файле, на которое встанет запись. */
  serverMove: (profileId: string, index: number, was: string, to: number) => call<ServerInfo[]>("server_move", { profileId, index, was, to }),
  serverStatus: (profileId: string, address: string) => call<ServerStatus>("server_status", { profileId, address }),
  continueList: (profileId: string) => call<ContinueItem[]>("continue_list", { profileId }),
  profileScreenshots: (profileId: string, limit: number) =>
    call<ScreenshotInfo[]>("profile_screenshots", { profileId, limit }),
  backdropScreenshots: (limit: number) => call<ScreenshotInfo[]>("backdrop_screenshots", { limit }),
  screenshotImage: (profileId: string, file: string, maxWidth: number | null = null) =>
    call<string>("screenshot_image", { profileId, file, maxWidth }),
  profileCrash: (profileId: string) => call<CrashInfo | null>("profile_crash", { profileId }),

  contentList: (profileId: string, kind: ContentKind) => call<InstalledItem[]>("content_list", { profileId, kind }),
  contentSetEnabled: (profileId: string, kind: ContentKind, fileName: string, enabled: boolean) =>
    call<InstalledItem[]>("content_set_enabled", { profileId, kind, fileName, enabled }),
  contentDelete: (profileId: string, kind: ContentKind, fileName: string) =>
    call<InstalledItem[]>("content_delete", { profileId, kind, fileName }),
  contentSetPinned: (profileId: string, fileName: string, pinned: boolean) =>
    call<InstalledItem[]>("content_set_pinned", { profileId, fileName, pinned }),
  modGroups: (profileId: string) => call<ModGroup[]>("mod_groups", { profileId }),
  /** `id === null` — новый набор; состав заменяется целиком. */
  modGroupSave: (profileId: string, id: string | null, name: string, files: string[]) =>
    call<ModGroup[]>("mod_group_save", { profileId, id, name, files }),
  modGroupDelete: (profileId: string, id: string) => call<ModGroup[]>("mod_group_delete", { profileId, id }),
  modGroupSetEnabled: (profileId: string, id: string, enabled: boolean) =>
    call<ModGroupToggle>("mod_group_set_enabled", { profileId, id, enabled }),
  bringSources: (profileId: string, folder: string | null = null) =>
    call<BringSource[]>("bring_sources", { profileId, folder }),
  bringCopy: (profileId: string, source: string, worlds: string[], servers: boolean) =>
    call<BringResult>("bring_copy", { profileId, source, worlds, servers }),
  /** Только читает: что это за файлы. */
  dropInspect: (profileId: string, paths: string[]) => call<DropItem[]>("drop_inspect", { profileId, paths }),
  /** Ставит моды, паки, шейдеры и миры; модпаки и скины — своими командами. */
  dropInstall: (profileId: string, paths: string[]) => call<DropResult>("drop_install", { profileId, paths }),
  contentUpdates: (profileId: string) => call<UpdateItem[]>("content_updates", { profileId }),
  contentUpdate: (profileId: string, file: string) => call<InstalledItem[]>("content_update", { profileId, file }),
  catalogSearch: (query: CatalogQuery, profileId: string | null, mcVersion: string | null = null) =>
    call<CatalogPage>("catalog_search", { query, profileId, mcVersion }),
  catalogProject: (profileId: string, projectId: string, kind: CatalogKind) => call<ProjectPage>("catalog_project", { profileId, projectId, kind }),
  /** `versionId` — выбранная игроком версия; не самая подходящая закрепится. */
  catalogInstall: (profileId: string, projectId: string, kind: ContentKind, versionId: string | null = null) =>
    call<InstalledItem[]>("catalog_install", { profileId, projectId, kind, versionId }),
  catalogInstallModpack: (projectId: string, name: string | null, mcVersion: string | null = null, versionId: string | null = null) =>
    call<PackImportResult>("catalog_install_modpack", { projectId, name, mcVersion, versionId }),
  coreStatus: (profileId: string) => call<CoreModStatus[]>("core_status", { profileId }),

  profileConfigs: (profileId: string) => call<ConfigInfo[]>("profile_configs", { profileId }),
  configImportCode: (profileId: string, code: string) => call<ConfigInfo[]>("config_import_code", { profileId, code }),
  configExportCode: (profileId: string, id: string) => call<string>("config_export_code", { profileId, id }),
  configCopy: (fromProfileId: string, id: string, toProfileId: string) =>
    call<ConfigInfo[]>("config_copy", { fromProfileId, id, toProfileId }),
  configDelete: (profileId: string, id: string) => call<ConfigInfo[]>("config_delete", { profileId, id }),

  friendsGet: () => call<FriendList>("friends_get"),
  friendsAdd: (name: string) => call<FriendList>("friends_add", { name }),
  friendsRemove: (name: string) => call<FriendList>("friends_remove", { name }),

  profileSounds: (profileId: string) => call<ProfileSounds>("profile_sounds", { profileId }),
  soundAdd: (profileId: string, kind: SoundKind, path: string) => call<ProfileSounds>("sound_add", { profileId, kind, path }),
  soundRemove: (profileId: string, kind: SoundKind, name: string) =>
    call<ProfileSounds>("sound_remove", { profileId, kind, name }),

  skinsList: () => call<SkinLibrary>("skins_list"),
  skinAddNick: (nick: string) => call<SkinLibrary>("skin_add_nick", { nick }),
  skinImport: (path: string, slim: boolean) => call<SkinLibrary>("skin_import", { path, slim }),
  skinSetActive: (id: string) => call<SkinLibrary>("skin_set_active", { id }),
  skinSetModel: (id: string, slim: boolean) => call<SkinLibrary>("skin_set_model", { id, slim }),
  skinSetMascot: (mascot: Mascot) => call<SkinLibrary>("skin_set_mascot", { mascot }),
  skinRename: (id: string, name: string) => call<SkinLibrary>("skin_rename", { id, name }),
  skinDelete: (id: string) => call<SkinLibrary>("skin_delete", { id }),
  skinTexture: (id: string) => call<string>("skin_texture", { id }),

  capesList: () => call<CapeLibrary>("capes_list"),
  capeImport: (path: string) => call<CapeLibrary>("cape_import", { path }),
  capeSetActive: (id: string | null) => call<CapeLibrary>("cape_set_active", { id }),
  capeDelete: (id: string) => call<CapeLibrary>("cape_delete", { id }),
  capeTexture: (id: string) => call<string>("cape_texture", { id }),

  systemInfo: () => call<SystemInfo>("system_info"),
  cacheInfo: () => call<CacheInfo>("cache_info"),
  cacheClear: () => call<CacheInfo>("cache_clear"),

  /** `anyway` — запустить, даже если проверка модов против. */
  gamePlay: (profileId: string, quick: QuickPlay | null = null, anyway = false) => call<PlayResult>("game_play", { profileId, quick, anyway }),
  /** Снимок — в корзину Windows. */
  screenshotDelete: (profileId: string, file: string) => call<void>("screenshot_delete", { profileId, file }),
  /** Проводник с выделенным снимком. */
  screenshotReveal: (profileId: string, file: string) => call<void>("screenshot_reveal", { profileId, file }),
  /** Клипы профиля, новые первыми. */
  profileClips: (profileId: string, limit: number) => call<ClipInfo[]>("profile_clips", { profileId, limit }),
  /** Клип — в корзину Windows. */
  clipDelete: (profileId: string, file: string) => call<void>("clip_delete", { profileId, file }),
  /** Проводник с выделенным клипом. */
  /** Кладёт готовую вертикальную копию рядом с клипом и отдаёт имя файла. */
  clipSaveVertical: (profileId: string, file: string, data: Uint8Array) =>
    call<string>("clip_save_vertical", data, { headers: { "x-profile": encodeURIComponent(profileId), "x-file": encodeURIComponent(file) } }),
  clipReveal: (profileId: string, file: string) => call<void>("clip_reveal", { profileId, file }),
  /** Адрес видео для `<video>`: файл отдаёт бэкенд кусками. */
  clipUrl: async (profileId: string, file: string) => (await load()).clipUrl(profileId, file),
  gameStop: () => call<void>("game_stop"),
  /** Ярлык на рабочем столе: профиль, а с целью — сразу мир или сервер. */
  shortcutCreate: (profileId: string, target: QuickPlay | null, name: string) => call<{ fileName: string }>("shortcut_create", { profileId, target, name }),
  /** Просьба ярлыка о запуске: отдаётся один раз. */
  launchIntent: () => call<LaunchIntent | null>("launch_intent"),
  gameState: () => call<GameState>("game_state"),
  gameLogs: () => call<string[]>("game_logs"),

  lanStatus: () => call<LanStatus>("lan_status"),
  lanLaunch: () => call<LanStatus>("lan_launch"),
  lanSession: () => call<LanSession | null>("lan_session"),
  lanJoin: (invite: string) => call<void>("lan_join", { invite }),
  lanOpenSite: () => call<void>("lan_open_site"),
  /** Официальный сайт Minecraft в браузере. */
  minecraftSiteOpen: () => call<void>("minecraft_site_open"),
  /** Страница добровольной поддержки в браузере; адрес знает лаунчер. */
  supportOpen: () => call<void>("support_open"),
};

/** Выбор файла .png через системный диалог. В предпросмотре в браузере — null. */
export async function pickPng(title: string): Promise<string | null> {
  if (!isTauri) return null;
  const { open } = await import("@tauri-apps/plugin-dialog");
  const picked = await open({ title, multiple: false, directory: false, filters: [{ name: "PNG", extensions: ["png"] }] });
  return typeof picked === "string" ? picked : null;
}

/** Выбор звука .ogg через системный диалог. В предпросмотре в браузере — null. */
export async function pickOgg(title: string): Promise<string | null> {
  if (!isTauri) return null;
  const { open } = await import("@tauri-apps/plugin-dialog");
  const picked = await open({ title, multiple: false, directory: false, filters: [{ name: "Ogg Vorbis", extensions: ["ogg"] }] });
  return typeof picked === "string" ? picked : null;
}

/** Выбор папки через системный диалог. В предпросмотре в браузере — условный путь. */
export async function pickFolder(title: string): Promise<string | null> {
  if (!isTauri) return "D:\\Minecraft";
  const { open } = await import("@tauri-apps/plugin-dialog");
  const picked = await open({ title, multiple: false, directory: true });
  return typeof picked === "string" ? picked : null;
}

/** Выбор модпака .mrpack через системный диалог. В предпросмотре в браузере — null. */
export async function pickMrpack(title: string): Promise<string | null> {
  if (!isTauri) return null;
  const { open } = await import("@tauri-apps/plugin-dialog");
  const picked = await open({ title, multiple: false, directory: false, filters: [{ name: "Modrinth", extensions: ["mrpack"] }] });
  return typeof picked === "string" ? picked : null;
}

/** Куда сохранить файл. В предпросмотре в браузере — условный путь. */
async function saveAs(title: string, fileName: string, kind: string, extension: string): Promise<string | null> {
  if (!isTauri) return `C:\\${fileName}`;
  const { save } = await import("@tauri-apps/plugin-dialog");
  return save({ title, defaultPath: fileName, filters: [{ name: kind, extensions: [extension] }] });
}

export const saveMrpack = (title: string, fileName: string) => saveAs(title, fileName, "Modrinth", "mrpack");
export const saveZip = (title: string, fileName: string) => saveAs(title, fileName, "ZIP", "zip");

/** Файлы, перетащенные на окно (Tauri): пути и фаза перетаскивания. */
export async function onFileDrop(cb: (e: { kind: "over" | "drop" | "leave"; paths: string[] }) => void): Promise<() => void> {
  if (!isTauri) {
    // Предпросмотр: обычное перетаскивание браузера, вместо путей — имена файлов.
    const names = (e: DragEvent) => [...(e.dataTransfer?.files ?? [])].map((f) => f.name);
    const over = (e: DragEvent) => {
      e.preventDefault();
      cb({ kind: "over", paths: [] });
    };
    const leave = (e: DragEvent) => !e.relatedTarget && cb({ kind: "leave", paths: [] });
    const drop = (e: DragEvent) => {
      e.preventDefault();
      cb({ kind: "drop", paths: names(e) });
    };
    addEventListener("dragover", over);
    addEventListener("dragleave", leave);
    addEventListener("drop", drop);
    return () => {
      removeEventListener("dragover", over);
      removeEventListener("dragleave", leave);
      removeEventListener("drop", drop);
    };
  }
  const { getCurrentWebview } = await import("@tauri-apps/api/webview");
  return getCurrentWebview().onDragDropEvent((e) => {
    const p = e.payload;
    if (p.type === "enter") cb({ kind: "over", paths: p.paths });
    else if (p.type === "over") cb({ kind: "over", paths: [] });
    else if (p.type === "drop") cb({ kind: "drop", paths: p.paths });
    else cb({ kind: "leave", paths: [] });
  });
}

/** Управление безрамочным окном. */
export async function windowAction(action: "minimize" | "toggleMaximize" | "close" | "startDragging") {
  if (!isTauri) return;
  const { getCurrentWindow } = await import("@tauri-apps/api/window");
  const w = getCurrentWindow();
  if (action === "minimize") await w.minimize();
  else if (action === "toggleMaximize") await w.toggleMaximize();
  else if (action === "close") await w.close();
  else await w.startDragging();
}

export async function windowIsMaximized(): Promise<boolean> {
  if (!isTauri) return false;
  const { getCurrentWindow } = await import("@tauri-apps/api/window");
  return getCurrentWindow().isMaximized();
}

export async function onWindowResized(cb: () => void): Promise<() => void> {
  if (!isTauri) {
    window.addEventListener("resize", cb);
    return () => window.removeEventListener("resize", cb);
  }
  const { getCurrentWindow } = await import("@tauri-apps/api/window");
  return getCurrentWindow().onResized(cb);
}
