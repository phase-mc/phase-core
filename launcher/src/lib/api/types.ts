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
  | "unknown";

export interface ApiError {
  code: ErrorCode;
  message: string;
}

export interface Account {
  nick: string;
  uuid: string;
  addedAt: number;
}

export interface WindowSettings {
  width: number;
  height: number;
  fullscreen: boolean;
}

export interface Settings {
  language: Language;
  accounts: Account[];
  activeAccount: string | null;
  ramMb: number;
  gc: GcMode;
  extraJvmArgs: string;
  window: WindowSettings;
  minimizeOnLaunch: boolean;
  /** ramMb уже приведена к безопасному значению или выбрана вручную. */
  ramReviewed: boolean;
  theme: Theme;
  accent: Accent;
  backdrop: BackdropMode;
}

export type SettingsPatch = Partial<
  Pick<
    Settings,
    "language" | "ramMb" | "gc" | "extraJvmArgs" | "window" | "minimizeOnLaunch" | "theme" | "accent" | "backdrop"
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

export interface ProfileOverview {
  profileId: string;
  mods: number;
  resourcepacks: number;
  shaders: number;
  ramMb: number;
  sizeBytes: number;
  core: CoreModStatus[];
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

export interface ServerInfo {
  name: string;
  address: string;
  icon: string | null;
  lastJoinedAt: number | null;
  /** Адрес подходит для быстрого входа. */
  quickPlay: boolean;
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
}

/** Сразу в мир или на сервер, минуя главное меню. */
export interface QuickPlay {
  kind: "world" | "server";
  target: string;
}

export interface ScreenshotInfo {
  profileId: string;
  file: string;
  takenAt: number;
  width: number;
  height: number;
  sizeBytes: number;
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
}

/** `sounds` — `<gameDir>/config/phase-core/sounds` с папками `hit` и `kill`. */
export type FolderTarget = "game" | "mods" | "resourcepacks" | "shaderpacks" | "logs" | "data" | "sounds" | "screenshots";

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
  | "launch";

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
  /** Скин или плащ сменили в игровом гардеробе; приходит после выхода из игры. */
  "wardrobe://changed": { skins: SkinLibrary; capes: CapeLibrary };
  /** Список друзей сменили в игре; приходит после выхода из игры или перед запуском. */
  "friends://changed": FriendList;
}
