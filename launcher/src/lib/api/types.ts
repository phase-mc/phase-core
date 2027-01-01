// Типы API лаунчера — зеркало docs/contract.md (раздел 3). Меняется только вместе с контрактом.

export type Language = "ru" | "en";
export type FpsPreset = "max" | "balanced" | "shaders";
export type GcMode = "g1" | "zgc";
export type ContentKind = "mod" | "resourcepack" | "shader";
/** Тип поиска в каталоге: всё, что ставится в профиль, плюс модпак (становится новым профилем). */
export type CatalogKind = ContentKind | "modpack";
/** Основа нового профиля: пресет Phase с FPS-ядром или чистый Fabric. */
export type ProfileBase = "phase" | "fabric";
/** Тема «Терминатора»: ночная (по умолчанию) или дневная сторона. */
export type Theme = "dark" | "light";
/** Тема акцента: Солнце, Лёд, Мята, Коралл, Кость. */
export type Accent = "sun" | "ice" | "mint" | "coral" | "bone";
/** Фон раздела «Играть»: скриншоты игрока или процедурная луна. */
export type BackdropMode = "screenshots" | "moon";
/** Маскот у плеча игрока (рисует мод). */
export type Mascot = "none" | "sputnik" | "ember" | "ice";

export type ErrorCode =
  | "invalid_nick"
  | "nick_not_found"
  | "network"
  | "io"
  | "invalid_image"
  | "invalid_input"
  | "not_found"
  | "busy"
  | "last_profile"
  | "game_running"
  | "java"
  | "launch"
  | "mods_broken"
  /** Нет ни одного аккаунта: сначала вход Microsoft. */
  | "no_account"
  | "auth_cancelled"
  | "auth_expired"
  | "auth_failed"
  | "auth_no_game"
  /** Игра куплена, но ник ещё не создан. */
  | "auth_no_profile"
  | "auth_no_xbox"
  | "auth_age"
  | "auth_region"
  | "auth_timeout"
  | "auth_not_approved"
  /** Нет связи, а лицензию подтверждали больше 30 дней назад. */
  | "auth_recheck"
  | "update_rejected"
  | "unknown";

export interface ApiError {
  code: ErrorCode;
  message: string;
}

/** Лицензия Minecraft, вход через Microsoft. */
export interface Account {
  nick: string;
  uuid: string;
  addedAt: number;
  /** Вход устарел: играть можно после повторного. */
  needsLogin: boolean;
}

/** Ник из версий до перехода на лицензии: нужен только для переноса прогресса. */
export interface OldNick {
  nick: string;
  uuid: string;
}

/** Шаг идущего входа; `url` — страница Microsoft, есть только у шага `browser`. */
export interface LoginStep {
  step: "browser" | "xbox" | "minecraft";
  url: string | null;
}

/** Перенос прогресса прежнего ника: миры с переносом и миры, которые не удалось обработать. */
export interface ProgressResult {
  worlds: number;
  skipped: number;
}

export interface WindowSettings {
  width: number;
  height: number;
  fullscreen: boolean;
}

export interface Settings {
  language: Language;
  accounts: Account[];
  /** UUID аккаунта. */
  activeAccount: string | null;
  oldNicks: OldNick[];
  ramMb: number;
  gc: GcMode;
  extraJvmArgs: string;
  window: WindowSettings;
  minimizeOnLaunch: boolean;
  /** Копировать миры перед обновлением модов. */
  backupWorlds: boolean;
  /** ramMb уже приведена к безопасному значению или выбрана вручную. */
  ramReviewed: boolean;
  theme: Theme;
  accent: Accent;
  backdrop: BackdropMode;
}

export type SettingsPatch = Partial<
  Pick<
    Settings,
    "language" | "ramMb" | "gc" | "extraJvmArgs" | "window" | "minimizeOnLaunch" | "backupWorlds" | "theme" | "accent" | "backdrop"
  >
>;

export interface Profile {
  id: string;
  name: string;
  mcVersion: string;
  loader: "fabric";
  loaderVersion: string | null;
  fpsPreset: FpsPreset;
  companion: boolean;
  createdAt: number;
  lastPlayedAt: number | null;
  playtimeSec: number;
  gameDir: string;
  hue: number;
  /** FPS-ядро Phase включено. */
  core: boolean;
  /** Своя память профиля; null — общая из настроек. */
  ramMb: number | null;
  /** Модпак, из которого создан профиль. */
  pack: PackSource | null;
}

/** Релиз Minecraft, который умеет запускать лаунчер. */
export interface GameVersion {
  id: string;
  /** ISO 8601, как в манифесте Mojang. */
  releaseTime: string;
  recommended: boolean;
  /** Есть подходящий мод Phase Core. */
  phaseMod: boolean;
}

/** Ответ `game_play`: `quickPlay: false` при заданной цели — версия не умеет прямой вход. */
export interface PlayResult {
  quickPlay: boolean;
  /** Нет связи: игра идёт по ранее подтверждённой лицензии. */
  withoutNetwork: boolean;
}

export interface PackSource {
  name: string;
  version: string | null;
  projectId: string | null;
}

export interface ProfilesState {
  profiles: Profile[];
  activeId: string;
}

export type CoreState = "installed" | "missing" | "disabled" | "unavailable";

export interface CoreModStatus {
  slug: string;
  name: string;
  state: CoreState;
  version: string | null;
  presetOnly: FpsPreset | null;
}

/** Отрезок игры, мс от эпохи. Пустой `profileId` — профиль удалён. */
export interface PlaySpan {
  profileId: string;
  start: number;
  end: number;
}

/** Время в игре: `since` — с какого момента ведётся учёт; `live` — последний отрезок ещё идёт, в `playtimeSec` его нет. */
export interface Playtime {
  since: number;
  spans: PlaySpan[];
  live: boolean;
}

export interface ProfileOverview {
  profileId: string;
  mods: number;
  resourcepacks: number;
  shaders: number;
  ramMb: number;
  sizeBytes: number;
  core: CoreModStatus[];
  /** Под версию профиля есть мод Phase Core. */
  phaseMod: boolean;
  /** Версия умеет прямой вход в мир и на сервер. */
  quickPlay: boolean;
}

export interface InstalledItem {
  fileName: string;
  name: string;
  version: string | null;
  enabled: boolean;
  managed: boolean;
  projectId: string | null;
  iconUrl: string | null;
  sizeBytes: number;
  /** Версия закреплена: мод не обновляется. */
  pinned: boolean;
}

/** Набор модов: переключается целиком. Моды лаунчера (`InstalledItem.managed`) в него не входят. */
export interface ModGroup {
  id: string;
  name: string;
  /** Имена файлов в `mods/`, какие они сейчас (выключенные — с `.disabled`). */
  files: string[];
  /** Сколько участников нет в `mods/`. */
  missing: number;
  /** Сколько из `files` включено. */
  enabled: number;
}

export interface ModGroupToggle {
  items: InstalledItem[];
  groups: ModGroup[];
}

export type CatalogSort = "relevance" | "downloads" | "follows" | "updated" | "newest";

export interface CatalogQuery {
  query: string;
  kind: CatalogKind;
  category: string | null;
  sort: CatalogSort;
  offset: number;
  limit: number;
}

export interface CatalogHit {
  projectId: string;
  slug: string;
  title: string;
  author: string;
  description: string;
  downloads: number;
  follows: number;
  iconUrl: string | null;
  galleryUrl: string | null;
  categories: string[];
  installed: boolean;
}

export interface ProjectVersion {
  id: string;
  number: string;
  channel: "release" | "beta" | "alpha";
  published: string;
  sizeBytes: number | null;
  installed: boolean;
}

/** Страница проекта: `body` — чужой Markdown (показываем только текст), версии — подходящие профилю, первая советуется. */
export interface ProjectPage {
  body: string;
  shots: { url: string; title: string | null }[];
  license: string | null;
  updated: string | null;
  versions: ProjectVersion[];
}

export interface CatalogPage {
  hits: CatalogHit[];
  total: number;
  offset: number;
  limit: number;
}

export interface SkinEntry {
  id: string;
  name: string;
  source: "mojang" | "file" | "builtin";
  nick: string | null;
  slim: boolean;
  addedAt: number;
}

export interface SkinLibrary {
  skins: SkinEntry[];
  activeId: string | null;
  mascot: Mascot;
}

export interface CapeEntry {
  id: string;
  name: string;
  kind: "builtin" | "custom";
  addedAt: number;
}

export interface CapeLibrary {
  capes: CapeEntry[];
  activeId: string | null;
}

export interface SystemInfo {
  appVersion: string;
  os: string;
  arch: string;
  totalMemoryMb: number;
  maxRamMb: number;
  recommendedRamMb: [number, number];
  dataDir: string;
  javaVersion: string | null;
}

export type GamePhase = "idle" | "preparing" | "running";

export interface GameState {
  phase: GamePhase;
  profileId: string | null;
  pid: number | null;
  startedAt: number | null;
  lastExitCode: number | null;
  /** Прошлый запуск упал (код ≠ 0 без «Стоп»). */
  lastCrashed: boolean;
  /** Профиль прошлого запуска. */
  lastProfileId: string | null;
}

export interface WorldInfo {
  folder: string;
  name: string;
  lastPlayed: number;
  /** 0 выживание, 1 творческий, 2 приключение, 3 наблюдатель. */
  gameMode: 0 | 1 | 2 | 3;
  hardcore: boolean;
  day: number;
  version: string | null;
  icon: string | null;
}

/** `manual` — сделал игрок, `auto` — перед обновлением модов, `restore` — состояние перед откатом. */
export type BackupKind = "manual" | "auto" | "restore";

export interface WorldBackup {
  /** Папка мира в `saves/`; самого мира может уже не быть. */
  world: string;
  id: string;
  createdAt: number;
  kind: BackupKind;
  sizeBytes: number;
}

/** Поиск виновного мода: шаг, подозреваемые (включённые и выключенные сейчас) и ответ. */
export interface CulpritSearch {
  step: number;
  stepsLeft: number;
  on: string[];
  off: string[];
  found: string[] | null;
  /** Файлы без читаемого описания: в поиске не участвуют. */
  unread: string[];
}

export type ModProblemKind = "missing" | "disabled" | "version" | "conflict" | "game" | "loader" | "java";

/** Причина, по которой Fabric остановит запуск: мод `name` и то, что ему нужно или мешает (`need`). */
export interface ModProblem {
  kind: ModProblemKind;
  file: string;
  id: string;
  name: string;
  need: string;
  needName: string;
  /** Подходящие версии; пусто — любая. */
  wants: string[];
  found: string | null;
  needFile: string | null;
  /** Выключенный файл, который достаточно включить. */
  fixFile: string | null;
}

/** Что станет с модом на другой версии Minecraft. */
export interface VersionChangeItem {
  file: string;
  name: string;
  iconUrl: string | null;
  result: "keep" | "update" | "disable";
  newVersion: string | null;
}

export interface VersionChange {
  mods: VersionChangeItem[];
  /** Закреплённые моды: смена версии снимет закрепление. */
  unpinned: string[];
}

export interface VersionChangeResult {
  profiles: ProfilesState;
  updated: number;
  disabled: string[];
  unpinned: string[];
}

/** `launcher` — сборка другого лаунчера, `folder` — папка, выбранная игроком. */
export type BringSourceKind = "official" | "launcher" | "folder";

export interface BringWorld {
  folder: string;
  name: string;
  version: string | null;
  lastPlayed: number;
  /** null — файлов слишком много, чтобы считать ради списка. */
  sizeBytes: number | null;
  icon: string | null;
  /** Мир новее версии профиля. */
  newer: boolean;
}

export interface BringSource {
  id: string;
  kind: BringSourceKind;
  name: string;
  /** Папка программы, в которой нашлась сборка: по ней игрок узнаёт свой лаунчер. */
  origin: string | null;
  worlds: BringWorld[];
  servers: number;
}

export interface BringResult {
  /** target — папка в профиле; null — не скопирован, причина в error. */
  worlds: { folder: string; target: string | null; error: string | null }[];
  serversAdded: number;
}

/** Что это за брошенный на окно файл. */
export type DropKind = "mod" | "resourcepack" | "shader" | "world" | "modpack" | "skin" | "unknown";

/** Почему файл не распознан или не поставлен; тексты — в i18n. */
export type DropError =
  | "forge"
  | "not_fabric"
  | "unreadable"
  | "too_big"
  | "unsafe"
  | "unsupported"
  | "same"
  | "pinned"
  | "core"
  | "busy"
  | "game_running"
  | "no_space"
  | "backup"
  | "io";

export interface DropItem {
  path: string;
  /** Имя файла или папки. */
  name: string;
  kind: DropKind;
  title: string | null;
  version: string | null;
  /** Только для мода: подходит ли он версии игры профиля. */
  mcOk: boolean | null;
  error: DropError | null;
}

export interface DropResult {
  /** target — имя файла или папки мира в профиле; null — не поставлен, причина в error. */
  items: { path: string; kind: DropKind; target: string | null; error: DropError | null }[];
}

export interface VersionProgress {
  profileId: string;
  current: number;
  total: number;
}

/** Экспорт модпака: сколько файлов ссылками на Modrinth, какие лежат внутри и какие не попали. */
export interface PackExportResult {
  linked: number;
  inside: string[];
  skipped: string[];
}

/** `canInstall` — выпуск подписан и ставится из лаунчера; иначе открываем его страницу. */
export interface LauncherUpdate {
  version: string;
  canInstall: boolean;
}

export interface BackupProgress {
  profileId: string;
  world: string;
  current: number;
  total: number;
}

export interface ServerInfo {
  /** Место записи в `servers.dat`: по нему и адресу её правят. */
  index: number;
  name: string;
  address: string;
  icon: string | null;
  lastJoinedAt: number | null;
  /** Адрес подходит для быстрого входа. */
  quickPlay: boolean;
  /** Прямое подключение: в списке игры записи не видно. */
  hidden: boolean;
}

/** Живой статус сервера; `players: null` — сервер скрывает число игроков. */
export interface ServerStatus {
  online: boolean;
  players: number | null;
  maxPlayers: number | null;
  pingMs: number | null;
}

export interface ContinueItem {
  kind: "world" | "server";
  /** Папка мира или адрес сервера — это же значение уходит в `game_play.quick.target`. */
  target: string;
  name: string;
  icon: string | null;
  cover: string | null;
  lastPlayedAt: number | null;
  gameMode: number | null;
  hardcore: boolean | null;
  day: number | null;
  version: string | null;
  address: string | null;
  /** Можно войти сразу; false — версия профиля не умеет, будет обычный запуск. */
  quickPlay?: boolean;
}

/** Сразу в мир или на сервер, минуя главное меню. */
export interface QuickPlay {
  kind: "world" | "server";
  target: string;
}

/** Запуск, о котором просит ярлык с рабочего стола. */
export interface LaunchIntent {
  profileId: string;
  quick: QuickPlay | null;
}

/** Общее у снимка и клипа. */
export interface MediaItem {
  profileId: string;
  file: string;
  takenAt: number;
  width: number;
  height: number;
  sizeBytes: number;
}

export type ScreenshotInfo = MediaItem;

/** Видео модуля «Клипы». У неразобранного файла длина и размер кадра — 0. */
export interface ClipInfo extends MediaItem {
  durationMs: number;
}

export interface SuspectMod {
  id: string;
  name: string | null;
  /** Имя файла в mods/ (с .disabled, если выключен) — его принимает content_set_enabled. */
  file: string | null;
  enabled: boolean;
}

export interface CrashInfo {
  profileId: string;
  reportFile: string | null;
  reportPath: string | null;
  createdAt: number;
  description: string | null;
  suspects: SuspectMod[];
  requirement: string | null;
}

export interface UpdateItem {
  file: string;
  projectId: string;
  name: string;
  iconUrl: string | null;
  currentVersion: string | null;
  newVersion: string;
  versionId: string;
}

export interface CompanionStatus {
  available: boolean;
  version: string | null;
  fileName: string | null;
  error: string | null;
}

export interface LanStatus {
  installed: boolean;
  running: boolean;
  version: string | null;
  exePath: string | null;
  companion: CompanionStatus;
  checkedAt: number;
}

/** Комната Phase LAN на этом компьютере: своя или друга. */
export type LanSession =
  | { role: "host"; code: string | null; link: string | null; invite: "pending" | "ready" | "unavailable" | "off"; worldOpen: boolean; players: number; maxPlayers: number; waiting: number }
  | { role: "guest"; online: boolean; address: string; world: string; mcVersion: string | null; hostName: string | null };

export interface PackImportResult {
  profiles: ProfilesState;
  profileId: string;
  /** Файлы модпака, которые не скачаны: источник вне cdn.modrinth.com. */
  skipped: string[];
}

export interface PackProgress {
  stage: "read" | "download" | "overrides" | "done";
  current: number;
  total: number;
  detail: string | null;
}

export interface ProfileLog {
  lines: string[];
  modifiedAt: number | null;
}

export interface CacheInfo {
  bytes: number;
}

export interface Bootstrap {
  settings: Settings;
  profiles: ProfilesState;
  skins: SkinLibrary;
  capes: CapeLibrary;
  system: SystemInfo;
  game: GameState;
  /** Есть ли в сборке вход Microsoft. */
  microsoftLogin: boolean;
  /** Показывать ли кнопку «Пожертвовать». */
  supportReady: boolean;
}

/** `sounds` — `<gameDir>/config/phase-core/sounds` с папками `hit` и `kill`. */
export type FolderTarget = "game" | "mods" | "resourcepacks" | "shaderpacks" | "logs" | "data" | "sounds" | "screenshots" | "clips";

/** Стиль HUD в конфиге: «Плашка», «Стекло», «Линия». */
export type HudStyle = "plate" | "glass" | "line";

/** Конфиг Phase из `configs/<id>.json` профиля. Встроенные конфиги живут в моде и сюда не попадают. */
export interface ConfigInfo {
  id: string;
  name: string;
  builtIn: false;
  updatedAt: number | null;
  accent: Accent | null;
  hudStyle: HudStyle | null;
  /** Сколько модулей включено. */
  enabledModules: number;
}

export interface Friend {
  name: string;
  uuid: string | null;
}

/** Общий список друзей (`<appData>/friends.json`). */
export interface FriendList {
  friends: Friend[];
  updatedAt: number;
}

export type SoundKind = "hit" | "kill";

export interface SoundFile {
  name: string;
  bytes: number;
}

/** Свои `.ogg` профиля: звуки удара и победы. */
export interface ProfileSounds {
  hit: SoundFile[];
  kill: SoundFile[];
}

export type InstallStage =
  | "java"
  | "version"
  | "libraries"
  | "assets"
  | "fabric"
  | "mods"
  | "configs"
  | "skin"
  | "launch"
  /** Перенос миров: current и total в байтах, detail — мир. */
  | "bring";

export interface InstallProgress {
  profileId: string;
  stage: InstallStage;
  current: number;
  total: number;
  detail: string | null;
}

export interface ContentProgress {
  profileId: string;
  projectId: string;
  stage: "resolve" | "download" | "done" | "error";
  current: number;
  total: number;
  message: string | null;
}

export interface LogEntry {
  line: string;
  stream: "out" | "err";
  ts: number;
}

export interface GameExit {
  profileId: string;
  code: number | null;
  crashed: boolean;
}

/** События бэкенда: имя → данные. */
export interface EventMap {
  "install://progress": InstallProgress;
  "content://progress": ContentProgress;
  "game://state": GameState;
  "game://log": { entries: LogEntry[] };
  "game://exit": GameExit;
  "settings://changed": Settings;
  "pack://progress": PackProgress;
  "backup://progress": BackupProgress;
  /** Проценты загрузки нового лаунчера. */
  "launcher-update://progress": number;
  "version://progress": VersionProgress;
  /** Скин или плащ сменили в игровом гардеробе; приходит после выхода из игры. */
  "wardrobe://changed": { skins: SkinLibrary; capes: CapeLibrary };
  /** Список друзей сменили в игре; приходит после выхода из игры или перед запуском. */
  "friends://changed": FriendList;
  /** Ярлык запустили при открытом лаунчере; сама просьба — в `launch_intent`. */
  "launch://intent": null;
  /** Шаг идущего входа Microsoft. */
  "auth://step": LoginStep;
}
