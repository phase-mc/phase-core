import {
  api,
  on,
  toApiError,
  type Account,
  type ApiError,
  type LauncherUpdate,
  type VersionProgress,
  type BackupProgress,
  type CapeEntry,
  type CapeLibrary,
  type CatalogKind,
  type ContentKind,
  type ContentProgress,
  type ContinueItem,
  type FpsPreset,
  type FriendList,
  type GameState,
  type InstalledItem,
  type InstallProgress,
  type LanSession,
  type LanStatus,
  type Language,
  type LaunchIntent,
  type LogEntry,
  type PackProgress,
  type Profile,
  type ProfilesState,
  type QuickPlay,
  type Settings,
  type SettingsPatch,
  type SkinEntry,
  type SkinLibrary,
  type SystemInfo,
  type UpdateItem,
} from "../api";
import { friendProfile } from "../room";
import { BUILTIN_CAPES, BUILTIN_SKIN, BUILTIN_SKIN_ID } from "../assets";
import { i18n, t, tk, type TKey } from "../i18n/index.svelte";
import { describeLaunchError, type LaunchErrorView } from "../launchError";
import { createLogin, isAuthCode, isFirstRun, LOGIN_IDLE, MINECRAFT_SITE, shouldTellOldNicks, signInState, type LoginView, type SignIn } from "../login";
import { forgetBackdrop, forgetShots } from "../shots";
import { setUserReducedMotion } from "../ticker";

export type Page = "play" | "mods" | "profiles" | "wardrobe" | "network" | "settings";
/** «Моды»: установленное в профиле или поиск на Modrinth. */
export type ModsView = "installed" | "search";
export type SettingsSection = "accounts" | "appearance" | "performance" | "game" | "files";
export type ProfileTab = "overview" | "mods" | "resourcepacks" | "shaders" | "worlds" | "shots" | "configs" | "logs" | "settings";
/** Куда поставить фокус после перехода из палитры: поле импорта кода или поле ника друга. */
export type PendingFocus = "configImport" | "friendAdd";
/** Разделы левой панели по порядку: Ctrl+1…5. «Настройки» — внизу панели, Ctrl+, */
export const PAGES: Page[] = ["play", "mods", "profiles", "wardrobe", "network"];

export interface ToastAction {
  label: string;
  run: () => void;
}

export interface Toast {
  id: number;
  kind: "info" | "ok" | "error";
  text: string;
  action: ToastAction | null;
}

/** Неудачный запуск: что показать и с чем повторить. */
export interface PlayFailure {
  view: LaunchErrorView;
  message: string;
  profileId: string;
  quick: QuickPlay | null;
}

const MOTION_KEY = "phase.reducedMotion";
/** Знакомство уже показывали; о прежних никах уже рассказали. */
const GREETED_KEY = "phase.greeted";
const OLD_NICKS_KEY = "phase.oldNicksTold";

/** Зачем открыто окно входа: игра, повторный вход, ещё один аккаунт или просто вход. */
export type LoginReason = "play" | "again" | "add" | "plain";

/** Окно переноса прогресса: рассказ после первого входа или один ник из настроек. */
export interface BringNick {
  intro: boolean;
  uuid: string | null;
}

export interface ConfirmDialog {
  kind: "confirm";
  title: string;
  body: string;
  confirmText: string;
  danger: boolean;
  resolve: (ok: boolean) => void;
}

export interface PromptDialog {
  kind: "prompt";
  title: string;
  lead: string | null;
  label: string;
  value: string;
  confirmText: string;
  maxLength: number;
  validate: (v: string) => TKey | null;
  resolve: (value: string | null) => void;
}

export type Dialog = ConfirmDialog | PromptDialog;

const MAX_LOGS = 2000;

const EMPTY_SETTINGS: Settings = {
  language: "ru",
  accounts: [],
  activeAccount: null,
  oldNicks: [],
  ramMb: 4096,
  gc: "g1",
  extraJvmArgs: "",
  window: { width: 1280, height: 720, fullscreen: false },
  minimizeOnLaunch: true,
  backupWorlds: true,
  ramReviewed: true,
  theme: "dark",
  accent: "sun",
  backdrop: "screenshots",
};

const EMPTY_SYSTEM: SystemInfo = {
  appVersion: "0.15.0",
  os: "",
  arch: "",
  totalMemoryMb: 0,
  maxRamMb: 8192,
  recommendedRamMb: [4096, 6144],
  dataDir: "",
  javaVersion: null,
};

const IDLE: GameState = {
  phase: "idle",
  profileId: null,
  pid: null,
  startedAt: null,
  lastExitCode: null,
  lastCrashed: false,
  lastProfileId: null,
};

export function errorText(e: ApiError | unknown): string {
  const err = toApiError(e);
  const key = isAuthCode(err.code) ? `authErr.${err.code}.title` : `errors.${err.code}`;
  const text = tk(key);
  return text === key ? t("errors.unknown") : text;
}

class AppStore {
  ready = $state(false);
  /** Есть ли в сборке вход Microsoft: без него играть нельзя. */
  microsoftAvailable = $state(false);
  /** Идущий вход или его ошибка: один на весь лаунчер. */
  login = $state<LoginView>(LOGIN_IDLE);
  /** Открытое окно входа. */
  loginFor = $state<LoginReason | null>(null);
  /** Чей вход устарел — для текста окна. */
  loginNick = $state("");
  /** Открытое окно переноса прогресса прежнего ника. */
  bringNick = $state<BringNick | null>(null);
  supportReady = $state(false);
  bootError = $state<string | null>(null);

  page = $state<Page>("play");
  settingsSection = $state<SettingsSection>("accounts");
  /** Профиль, выбранный в сетке (инспектор справа). */
  profilesSelected = $state<string | null>(null);
  /** Открытая страница профиля; null — сетка всех профилей. */
  profileOpen = $state<string | null>(null);
  /** Профиль, который сохраняют модпаком: открыто окно экспорта. */
  exportProfile = $state<string | null>(null);
  /** Профиль, которому меняют версию Minecraft, и ход замены модов. */
  versionProfile = $state<string | null>(null);
  versionProgress = $state<VersionProgress | null>(null);
  /** Профиль, в который переносят миры и серверы, и ход копирования. */
  bringProfile = $state<string | null>(null);
  bringProgress = $state<InstallProgress | null>(null);
  /** Новый выпуск лаунчера и проценты его загрузки. */
  update = $state<LauncherUpdate | null>(null);
  updatePercent = $state<number | null>(null);
  /** Копирование или откат мира, пока идёт. */
  backupProgress = $state<BackupProgress | null>(null);
  profileTab = $state<ProfileTab>("overview");
  /** Что открыто на вкладке «Снимки и клипы». */
  mediaView = $state<"shots" | "clips">("shots");
  /** Что открыто на вкладке «Миры». */
  worldsView = $state<"worlds" | "servers">("worlds");
  /** «Моды»: чей контент показан, какой тип и вид (установленное или Modrinth). null — активный профиль. */
  modsProfile = $state<string | null>(null);
  modsKind = $state<CatalogKind>("mod");
  modsView = $state<ModsView>("installed");
  /** Что искать, когда вид «Найти на Modrinth» откроется; поиск забирает запрос себе. */
  modsQuery = $state<string | null>(null);
  /** Профили, запуск которых остановила проверка модов. */
  modsRefused = $state<Record<string, boolean>>({});
  logsOpen = $state(false);
  newProfileOpen = $state(false);
  /** «Время в игре»: окно и чей профиль показан (null — все). */
  playtimeOpen = $state(false);
  playtimeProfile = $state<string | null>(null);
  /** Версия, с которой откроется мастер профиля; null — предложит сам. */
  newProfileVersion = $state<string | null>(null);
  /** Палитра Ctrl+K. */
  paletteOpen = $state(false);
  /** Первый запуск: лист-онбординг (вход, версия, акцент, готово). */
  onboardingOpen = $state(false);
  /** Ярлык открыли, пока шла игра: запустить можно кнопкой, когда она закончится. */
  waitingIntent = $state<LaunchIntent | null>(null);
  /** «Меньше движения» — выбор пользователя, хранится локально. */
  reducedMotion = $state(false);
  lan = $state<LanStatus | null>(null);
  /** Комната Phase LAN: своя или друга. */
  lanSession = $state<LanSession | null>(null);
  /** На «Играть» под интерфейсом скриншот: шапка переходит на светлый текст. */
  artBackdrop = $state(false);
  /** «Продолжить» активного профиля: миры и серверы. */
  continueItems = $state<ContinueItem[]>([]);
  continueFor = $state<string | null>(null);
  /** Обновления с Modrinth по профилям — кэш на сессию. */
  updates = $state<Record<string, UpdateItem[]>>({});
  /** Идёт проверка обновлений профиля. */
  updatesChecking = $state<Record<string, boolean>>({});
  /** Идёт обновление мода: `<профиль>:<файл>`. */
  updating = $state<Record<string, boolean>>({});
  /** Установленное в профилях (`<профиль>:<тип>`) — кэш на сессию: при переходах список виден сразу, свежий приходит в фоне. */
  content = $state<Record<string, InstalledItem[]>>({});
  /** Растёт, когда после игры могли появиться новые скриншоты: фон «Играть» и обложки перечитываются. */
  shotsVersion = $state(0);
  /** Растёт, когда файлы профиля могли поменяться снаружи (игра закрылась, окно снова в фокусе): списки перечитываются тихо. */
  contentVersion = $state(0);
  /** Общий список друзей (`friends.json`). */
  friends = $state<FriendList>({ friends: [], updatedAt: 0 });
  /** Фокус, который ждёт открытия нужного экрана. */
  pendingFocus = $state<PendingFocus | null>(null);

  settings = $state<Settings>(EMPTY_SETTINGS);
  profiles = $state<ProfilesState>({ profiles: [], activeId: "" });
  skins = $state<SkinLibrary>({ skins: [], activeId: null, mascot: "none" });
  capes = $state<CapeLibrary>({ capes: [], activeId: null });
  system = $state<SystemInfo>(EMPTY_SYSTEM);
  game = $state<GameState>(IDLE);

  progress = $state<InstallProgress | null>(null);
  playFailure = $state<PlayFailure | null>(null);
  playNotice = $state<string | null>(null);
  /** Игра идёт без связи, по ранее подтверждённой лицензии. */
  withoutNetwork = $state(false);
  contentProgress = $state<Record<string, ContentProgress>>({});
  packProgress = $state<PackProgress | null>(null);
  logs = $state<LogEntry[]>([]);

  toasts = $state<Toast[]>([]);
  dialog = $state<Dialog | null>(null);

  /** Растёт при каждом изменении библиотек, чтобы перерисовать превью. */
  overviewVersion = $state(0);

  activeProfile: Profile | undefined = $derived(
    this.profiles.profiles.find((p) => p.id === this.profiles.activeId) ?? this.profiles.profiles[0],
  );
  activeSkin: SkinEntry | undefined = $derived(
    this.skins.skins.find((s) => s.id === this.skins.activeId) ?? this.skins.skins[0],
  );
  activeCape: CapeEntry | null = $derived(this.capes.capes.find((c) => c.id === this.capes.activeId) ?? null);
  activeAccount: Account | null = $derived(
    this.settings.accounts.find((a) => a.uuid === this.settings.activeAccount) ?? null,
  );
  signIn: SignIn = $derived(signInState(this.activeAccount, this.microsoftAvailable));
  busy = $derived(this.game.phase !== "idle");

  private textures = new Map<string, Promise<string>>();
  private continueSeq = 0;
  private contentSeq = new Map<string, number>();
  private contentInflight = new Map<string, Promise<void>>();
  private toastSeq = 0;
  private unlisten: (() => void)[] = [];
  private accountSeq = 0;
  private loginRun = createLogin({
    login: () => api.accountMsLogin(),
    cancel: () => api.accountMsCancel(),
    show: (v) => (this.login = v),
    done: (s, more) => (more ? this.accountsChanged(s) : this.signedIn(s)),
  });

  async init() {
    this.bootError = null;
    try {
      const b = await api.bootstrap();
      this.settings = b.settings;
      this.profiles = b.profiles;
      this.skins = b.skins;
      this.capes = b.capes;
      this.system = b.system;
      this.game = b.game;
      this.microsoftAvailable = b.microsoftLogin;
      this.supportReady = b.supportReady;
      this.applyLanguage(b.settings.language);
      this.applyLook(b.settings);
      this.setReducedMotion(localStorage.getItem(MOTION_KEY) === "1", false);
      await this.subscribe();
      if (b.game.phase === "running") this.logs = (await api.gameLogs()).map((line) => ({ line, stream: "out", ts: 0 }));
      this.onboardingOpen = isFirstRun(b.settings, localStorage.getItem(GREETED_KEY) === "1");
      if (!this.onboardingOpen) localStorage.setItem(GREETED_KEY, "1");
      this.ready = true;
      void this.refreshAccount();
      void this.refreshLan();
      void this.checkLauncherUpdate();
      void this.loadContinue();
      void this.loadFriends();
      void this.takeIntent().then(() => this.tellOldNicks());
    } catch (e) {
      this.bootError = errorText(e);
    }
  }

  private async subscribe() {
    this.unlisten.forEach((u) => u());
    this.unlisten = await Promise.all([
      on("install://progress", (p) => {
        if (p.stage === "bring") this.bringProgress = p;
        else if (this.game.phase !== "running") this.progress = p;
      }),
      on("content://progress", (p) => {
        this.contentProgress = { ...this.contentProgress, [p.projectId]: p };
      }),
      on("game://state", (s) => {
        const was = this.game.phase;
        this.game = s;
        if (s.phase === "preparing" && was === "idle") this.progress = null;
        if (s.phase !== "preparing") this.progress = null;
      }),
      on("game://log", ({ entries }) => {
        const next = this.logs.concat(entries);
        this.logs = next.length > MAX_LOGS ? next.slice(next.length - MAX_LOGS) : next;
      }),
      on("game://exit", (e) => {
        if (e.crashed) this.toast("error", t("play.crashed", { code: e.code ?? "?" }));
        else this.playNotice = null;
        this.withoutNetwork = false;
        forgetShots(e.profileId);
        forgetBackdrop();
        this.shotsVersion++;
        this.contentVersion++;
        void this.refreshProfiles();
        void this.loadContinue(true);
      }),
      on("settings://changed", (s) => {
        this.settings = s;
        this.applyLanguage(s.language);
        this.applyLook(s);
      }),
      on("pack://progress", (p) => {
        this.packProgress = p.stage === "done" ? null : p;
      }),
      on("version://progress", (p) => {
        this.versionProgress = p;
      }),
      on("launcher-update://progress", (p) => {
        this.updatePercent = p;
      }),
      on("backup://progress", (p) => {
        this.backupProgress = p;
      }),
      on("wardrobe://changed", ({ skins, capes }) => {
        this.skins = skins;
        this.capes = capes;
      }),
      on("launch://intent", () => void this.takeIntent()),
      on("auth://step", (s) => this.loginRun.step(s)),
      on("friends://changed", (list) => {
        this.friends = list;
        this.toast("info", t("network.friends.fromGame"));
      }),
    ]);
  }

  // ------------------------------------------------------------------ навигация
  goto(page: Page) {
    if (page === "profiles" && this.page === "profiles") this.profileOpen = null;
    this.paletteOpen = false;
    this.page = page;
  }

  /** Раздел «Настройки», при необходимости — сразу нужный подраздел. */
  openSettings(sub?: SettingsSection) {
    if (sub) this.settingsSection = sub;
    this.goto("settings");
  }

  /** Страница профиля на всю ширину. */
  openProfile(id: string, tab: ProfileTab = "overview") {
    this.profilesSelected = id;
    this.profileOpen = id;
    this.profileTab = tab;
    this.page = "profiles";
  }

  /** «Моды» выбранного профиля: установленное или поиск на Modrinth нужного типа. */
  openMods(profileId?: string, kind?: CatalogKind, view: ModsView = "installed") {
    if (profileId) this.modsProfile = profileId;
    if (kind) this.modsKind = kind;
    this.modsView = view;
    this.goto("mods");
  }

  /** Поиск мода на Modrinth для профиля с готовым запросом. */
  searchMods(profileId: string, query: string) {
    this.modsQuery = query;
    this.openMods(profileId, "mod", "search");
  }

  /** Проверка больше не находит проблем: отказ запуска устарел. */
  modsFixed(profileId: string) {
    if (this.modsRefused[profileId]) {
      const { [profileId]: _, ...rest } = this.modsRefused;
      this.modsRefused = rest;
    }
    if (this.playFailure?.view.code === "mods_broken" && this.playFailure.profileId === profileId) this.playFailure = null;
  }

  // ------------------------------------------------------------------ уведомления и диалоги
  toast(kind: Toast["kind"], text: string, action: ToastAction | null = null) {
    const id = ++this.toastSeq;
    this.toasts = [...this.toasts, { id, kind, text, action }].slice(-4);
    setTimeout(() => this.dismissToast(id), action ? 9000 : kind === "error" ? 6000 : 3600);
  }

  dismissToast(id: number) {
    this.toasts = this.toasts.filter((x) => x.id !== id);
  }

  fail(e: unknown) {
    this.toast("error", errorText(e));
  }

  confirm(opts: { title: string; body: string; confirmText?: string; danger?: boolean }): Promise<boolean> {
    return new Promise((resolve) => {
      this.dialog = {
        kind: "confirm",
        title: opts.title,
        body: opts.body,
        confirmText: opts.confirmText ?? t("common.delete"),
        danger: opts.danger ?? true,
        resolve: (ok) => {
          this.dialog = null;
          resolve(ok);
        },
      };
    });
  }

  prompt(opts: {
    title: string;
    lead?: string;
    label: string;
    value?: string;
    confirmText?: string;
    maxLength?: number;
    validate: (v: string) => TKey | null;
  }): Promise<string | null> {
    return new Promise((resolve) => {
      this.dialog = {
        kind: "prompt",
        title: opts.title,
        lead: opts.lead ?? null,
        label: opts.label,
        value: opts.value ?? "",
        confirmText: opts.confirmText ?? t("common.save"),
        maxLength: opts.maxLength ?? 32,
        validate: opts.validate,
        resolve: (v) => {
          this.dialog = null;
          resolve(v);
        },
      };
    });
  }

  // ------------------------------------------------------------------ настройки
  applyLanguage(lang: Language) {
    i18n.lang = lang;
    document.documentElement.lang = lang;
  }

  /** Тема и акцент — атрибуты на <html>, токены app.css пересчитываются сами. */
  applyLook(s: Pick<Settings, "theme" | "accent">) {
    const root = document.documentElement;
    root.dataset.theme = s.theme === "light" ? "light" : "dark";
    root.dataset.accent = s.accent || "sun";
  }

  setReducedMotion(on: boolean, persist = true) {
    this.reducedMotion = on;
    setUserReducedMotion(on);
    if (persist) localStorage.setItem(MOTION_KEY, on ? "1" : "0");
  }

  async updateSettings(patch: SettingsPatch): Promise<boolean> {
    // Вид применяется сразу, до ответа бэкенда; при ошибке — откат.
    const before = { theme: this.settings.theme, accent: this.settings.accent };
    if (patch.theme || patch.accent) this.applyLook({ ...before, ...patch });
    try {
      this.settings = await api.settingsUpdate(patch);
      if (patch.language) this.applyLanguage(this.settings.language);
      this.applyLook(this.settings);
      return true;
    } catch (e) {
      this.applyLook(before);
      this.fail(e);
      return false;
    }
  }

  /** Импорт кода конфига в активный профиль: страница профиля, вкладка «Конфиги», фокус в поле. */
  openConfigImport() {
    const id = this.profiles.activeId;
    if (!id) return;
    this.paletteOpen = false;
    this.pendingFocus = "configImport";
    this.openProfile(id, "configs");
  }

  /** Карточка «Друзья» на «Сети» с фокусом в поле ника. */
  openFriends() {
    this.pendingFocus = "friendAdd";
    this.goto("network");
  }

  // ------------------------------------------------------------------ установленный контент
  private contentKey(profileId: string, kind: ContentKind) {
    return `${profileId}:${kind}`;
  }

  contentOf(profileId: string, kind: ContentKind): InstalledItem[] | null {
    return this.content[this.contentKey(profileId, kind)] ?? null;
  }

  /** Перечитать список с диска. Пока есть прежний, он остаётся на экране; ошибка — только если показать нечего. */
  loadContent(profileId: string, kind: ContentKind): Promise<void> {
    const key = this.contentKey(profileId, kind);
    const running = this.contentInflight.get(key);
    if (running) return running;
    const seq = (this.contentSeq.get(key) ?? 0) + 1;
    this.contentSeq.set(key, seq);
    const job = api
      .contentList(profileId, kind)
      .then((list) => {
        if (this.contentSeq.get(key) === seq) this.content = { ...this.content, [key]: list };
      })
      .catch((e) => {
        if (this.contentSeq.get(key) === seq && !(key in this.content)) throw e;
      })
      .finally(() => this.contentInflight.delete(key));
    this.contentInflight.set(key, job);
    return job;
  }

  /** Свежий список из ответа команды (установка, переключение, удаление, обновление). */
  setContent(profileId: string, kind: ContentKind, list: InstalledItem[]) {
    const key = this.contentKey(profileId, kind);
    this.contentSeq.set(key, (this.contentSeq.get(key) ?? 0) + 1);
    this.content = { ...this.content, [key]: list };
    this.overviewVersion++;
  }

  // ------------------------------------------------------------------ обновления с Modrinth
  /** Сверить моды профиля с Modrinth по хэшу; результат — в кэше `updates`. Моды ядра сюда не попадают. */
  async checkUpdates(profileId: string): Promise<void> {
    if (this.updatesChecking[profileId]) return;
    this.updatesChecking = { ...this.updatesChecking, [profileId]: true };
    try {
      this.updates = { ...this.updates, [profileId]: await api.contentUpdates(profileId) };
    } finally {
      const { [profileId]: _, ...rest } = this.updatesChecking;
      this.updatesChecking = rest;
    }
  }

  /** Обновить один мод; список модов профиля в кэше заменяется свежим. */
  async updateMod(profileId: string, u: UpdateItem): Promise<boolean> {
    const key = `${profileId}:${u.file}`;
    if (this.updating[key]) return false;
    this.updating = { ...this.updating, [key]: true };
    try {
      const list = await api.contentUpdate(profileId, u.file);
      this.updates = { ...this.updates, [profileId]: (this.updates[profileId] ?? []).filter((x) => x.file !== u.file) };
      this.setContent(profileId, "mod", list);
      return true;
    } catch (e) {
      this.fail(e);
      return false;
    } finally {
      this.backupProgress = null;
      const { [key]: _, ...rest } = this.updating;
      this.updating = rest;
    }
  }

  isUpdating(profileId: string, file: string): boolean {
    return !!this.updating[`${profileId}:${file}`];
  }

  // ------------------------------------------------------------------ друзья
  async loadFriends() {
    try {
      this.friends = await api.friendsGet();
    } catch {
      /* пустой список — карточка покажет пустое состояние */
    }
  }

  // ------------------------------------------------------------------ Phase LAN и «Продолжить»
  async refreshLan() {
    try {
      this.lan = await api.lanStatus();
    } catch {
      this.lan = null;
    }
  }

  /** Комната видна на «Играть» и в «Сети»: пока открыт другой раздел или окно скрыто, файл не читается. */
  async refreshRoom() {
    if (document.hidden || (this.page !== "network" && this.page !== "play")) return;
    try {
      const next = await api.lanSession();
      if (JSON.stringify(next) !== JSON.stringify(this.lanSession)) this.lanSession = next;
    } catch {
      this.lanSession = null;
    }
  }

  /** Войти в мир друга профилем с его версией; такого профиля нет — открыть мастер. */
  playFriend() {
    const room = this.lanSession;
    if (room?.role !== "guest") return;
    const profile = friendProfile(room, this.profiles.profiles, this.profiles.activeId);
    if (!profile) return this.newProfile(room.mcVersion);
    this.goto("play");
    void this.play({ kind: "server", target: room.address }, profile.id);
  }

  openPlaytime(profileId: string | null = null) {
    this.playtimeProfile = profileId;
    this.playtimeOpen = true;
  }

  newProfile(version: string | null = null) {
    this.newProfileVersion = version;
    this.newProfileOpen = true;
  }

  /** Миры и серверы активного профиля; `force` — перечитать после игры. */
  async loadContinue(force = false) {
    const id = this.profiles.activeId;
    if (!id || (!force && this.continueFor === id)) return;
    const seq = ++this.continueSeq;
    this.continueFor = id;
    try {
      const list = await api.continueList(id);
      if (seq === this.continueSeq) this.continueItems = list;
    } catch {
      if (seq === this.continueSeq) this.continueItems = [];
    }
  }

  setLanguage(lang: Language) {
    this.applyLanguage(lang);
    return this.updateSettings({ language: lang });
  }

  /** Тихая проверка при старте: без сети просто ничего не показываем. */
  async checkLauncherUpdate() {
    this.update = await api.launcherUpdateCheck().catch(() => null);
  }

  async installLauncherUpdate() {
    const u = this.update;
    if (!u || this.updatePercent !== null) return;
    if (!u.canInstall) {
      await api.launcherUpdatePage(u.version).catch((e) => this.fail(e));
      return;
    }
    const ok = await this.confirm({
      title: t("update.title", { v: u.version }),
      body: t("update.body"),
      confirmText: t("update.install"),
      danger: false,
    });
    if (!ok) return;
    this.updatePercent = 0;
    try {
      await api.launcherUpdateInstall(u.version);
    } catch (e) {
      this.fail(e);
    } finally {
      this.updatePercent = null;
    }
  }

  // ------------------------------------------------------------------ аккаунты
  /** Окно входа; `now` — сразу открыть страницу Microsoft, если игрок уже нажал «Войти». */
  openLogin(reason: LoginReason, now = false, nick = this.activeAccount?.nick ?? "") {
    this.paletteOpen = false;
    this.loginNick = nick;
    this.loginFor = reason;
    if (now && this.microsoftAvailable) this.startLogin();
  }

  closeLogin() {
    this.loginFor = null;
    void this.loginRun.cancel();
  }

  /** Знакомство закончено или закрыто: само оно больше не откроется. */
  greeted() {
    localStorage.setItem(GREETED_KEY, "1");
    this.onboardingOpen = false;
  }

  startLogin() {
    void this.loginRun.start();
  }

  cancelLogin() {
    void this.loginRun.cancel();
  }

  /** Вход удался: игрок остаётся там, где начал, игра сама не запускается. */
  private signedIn(settings: Settings) {
    const toPlay = this.loginFor === "play";
    this.accountsChanged(settings);
    this.loginFor = null;
    if (!this.onboardingOpen && this.tellOldNicks()) return;
    this.toast("ok", t(toPlay ? "account.signedInPlay" : "account.signedIn", { nick: this.activeAccount?.nick ?? "" }));
  }

  private accountsChanged(settings: Settings) {
    this.accountSeq++;
    this.settings = settings;
    // Отказ запуска из-за входа к новому аккаунту не относится.
    if (this.playFailure && isAuthCode(this.playFailure.view.code)) this.playFailure = null;
  }

  /** Тихая проверка входа при старте. Пока она шла, аккаунт могли сменить: тогда ответ уже не о нём. */
  private async refreshAccount() {
    const seq = this.accountSeq;
    try {
      const { accounts, activeAccount, oldNicks } = await api.accountRefresh();
      if (seq === this.accountSeq) this.settings = { ...this.settings, accounts, activeAccount, oldNicks };
    } catch {
      /* проверка повторится при запуске игры */
    }
  }

  /** Вход устарел: бэкенд уже записал это себе, помечаем и здесь. */
  expireActive() {
    const id = this.settings.activeAccount;
    this.settings = { ...this.settings, accounts: this.settings.accounts.map((a) => (a.uuid === id ? { ...a, needsLogin: true } : a)) };
  }

  /** Один раз и до первой игры с аккаунтом рассказать, что ников больше нет. Если открыто другое, рассказ подождёт следующего входа или запуска. */
  private tellOldNicks(): boolean {
    if (this.onboardingOpen || this.busy || this.loginFor || this.signIn !== "ok") return false;
    if (!shouldTellOldNicks(this.settings, localStorage.getItem(OLD_NICKS_KEY) === "1")) return false;
    localStorage.setItem(OLD_NICKS_KEY, "1");
    this.bringNick = { intro: true, uuid: null };
    return true;
  }

  async signOut(account: Account) {
    const ok = await this.confirm({
      title: t("account.signOutTitle", { nick: account.nick }),
      body: t("account.signOutBody"),
      confirmText: t("account.signOut"),
    });
    if (!ok) return;
    try {
      this.accountsChanged(await api.accountRemove(account.uuid));
    } catch (e) {
      this.fail(e);
    }
  }

  async accountSetActive(uuid: string) {
    if (uuid === this.settings.activeAccount) return;
    try {
      this.accountsChanged(await api.accountSetActive(uuid));
    } catch (e) {
      this.fail(e);
    }
  }

  async forgetOldNick(uuid: string, nick: string) {
    const ok = await this.confirm({
      title: t("oldNicks.forgetTitle", { nick }),
      body: t("oldNicks.forgetBody"),
      confirmText: t("oldNicks.forgetGo"),
    });
    if (!ok) return;
    try {
      this.accountsChanged(await api.oldNickForget(uuid));
    } catch (e) {
      this.fail(e);
    }
  }

  async copyText(text: string): Promise<boolean> {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      this.toast("error", t("errors.unknown"));
      return false;
    }
  }

  /** Сайт Minecraft в браузере; если он не открылся, адрес копируется. */
  async openMinecraftSite() {
    try {
      await api.minecraftSiteOpen();
      return;
    } catch {
      // ниже — запасной путь
    }
    if (await this.copyText(MINECRAFT_SITE)) this.toast("ok", t("login.siteCopied"));
  }

  // ------------------------------------------------------------------ профили
  async refreshProfiles() {
    try {
      this.profiles = await api.profilesList();
      this.overviewVersion++;
    } catch {
      /* обновится при следующем действии */
    }
  }

  async profileAction(run: () => Promise<ProfilesState>) {
    try {
      this.profiles = await run();
      this.overviewVersion++;
      if (this.continueFor !== this.profiles.activeId) {
        this.continueItems = [];
        void this.loadContinue();
      }
      return true;
    } catch (e) {
      this.fail(e);
      return false;
    }
  }

  setActiveProfile(id: string) {
    return this.profileAction(() => api.profileSetActive(id));
  }

  setPreset(preset: FpsPreset, id = this.profiles.activeId) {
    return this.profileAction(() => api.profileSetPreset(id, preset));
  }

  profileById(id: string | null): Profile | undefined {
    return id ? this.profiles.profiles.find((p) => p.id === id) : undefined;
  }

  /** Сделать профиль активным и сразу запустить. */
  playProfile(id: string, quick: QuickPlay | null = null) {
    return this.play(quick, id);
  }

  // ------------------------------------------------------------------ скины и плащи
  skinTexture(id: string): Promise<string> {
    if (id === BUILTIN_SKIN_ID) return Promise.resolve(BUILTIN_SKIN);
    const key = `skin:${id}`;
    let p = this.textures.get(key);
    if (!p) {
      p = api.skinTexture(id).catch((e) => {
        this.textures.delete(key);
        throw e;
      });
      this.textures.set(key, p);
    }
    return p;
  }

  capeTexture(id: string): Promise<string> {
    if (BUILTIN_CAPES[id]) return Promise.resolve(BUILTIN_CAPES[id]);
    const key = `cape:${id}`;
    let p = this.textures.get(key);
    if (!p) {
      p = api.capeTexture(id).catch((e) => {
        this.textures.delete(key);
        throw e;
      });
      this.textures.set(key, p);
    }
    return p;
  }

  forgetTexture(kind: "skin" | "cape", id: string) {
    this.textures.delete(`${kind}:${id}`);
  }

  capeName(cape: CapeEntry): string {
    return cape.kind === "builtin" ? tk(`wardrobe.capeNames.${cape.id}`) : cape.name;
  }

  // ------------------------------------------------------------------ игра
  /** Запуск профиля (по умолчанию активного); `quick` — сразу в мир или на сервер, `anyway` — вопреки проверке модов. */
  async play(quick: QuickPlay | null = null, profileId: string | null = null, anyway = false) {
    if (this.busy) return;
    const id = profileId ?? this.profiles.activeId;
    if (this.signIn !== "ok") return this.openLogin("play");
    if (id !== this.profiles.activeId && !(await this.setActiveProfile(id))) return;
    const profile = this.activeProfile;
    if (!profile) return;
    this.playFailure = null;
    this.playNotice = null;
    this.withoutNetwork = false;
    this.waitingIntent = null;
    this.logs = [];
    this.progress = { profileId: profile.id, stage: "java", current: 0, total: 0, detail: null };
    try {
      this.withoutNetwork = (await api.gamePlay(profile.id, quick, anyway)).withoutNetwork;
      this.game = await api.gameState();
      const core = await api.coreStatus(profile.id);
      const missing = core.filter((c) => c.state === "unavailable").map((c) => c.name);
      if (missing.length) this.playNotice = t("play.warnings", { text: missing.join(", ") });
    } catch (e) {
      this.progress = null;
      const err = toApiError(e);
      const view = describeLaunchError(err.code, quick !== null);
      this.playFailure = { view, message: err.message, profileId: profile.id, quick };
      if (view.code === "auth_expired") this.expireActive();
      if (view.code === "mods_broken") {
        this.modsRefused = { ...this.modsRefused, [profile.id]: true };
        this.overviewVersion++;
      }
      if (this.page !== "play") this.toast("error", tk(view.titleKey));
      try {
        this.game = await api.gameState();
      } catch {
        this.game = IDLE;
      }
    }
  }

  /**
   * Ярлык с рабочего стола: открыть «Играть» и запустить то, что в нём записано. Пока идёт знакомство,
   * просьба ждёт его конца. Если игра уже идёт или нужен вход, просьба остаётся строкой с кнопкой на «Играть»: сам
   * лаунчер потом ничего не запускает, это было бы внезапно.
   */
  async takeIntent() {
    if (!this.ready || this.onboardingOpen) return;
    try {
      const intent = await api.launchIntent();
      if (!intent) return;
      this.goto("play");
      if (!this.profileById(intent.profileId)) this.toast("error", t("shortcut.gone"));
      // Перенести прогресс прежнего ника нужно до первой игры с аккаунтом, поэтому ярлык подождёт.
      else if (this.signIn !== "ok" || this.tellOldNicks() || this.bringNick) this.waitingIntent = intent;
      else if (this.game.phase !== "idle") {
        this.waitingIntent = intent;
        this.toast("info", t("shortcut.busy"));
      } else await this.play(intent.quick, intent.profileId);
    } catch (e) {
      this.fail(e);
    }
  }

  /** Ярлык на рабочем столе для профиля, мира или сервера. */
  async createShortcut(profileId: string, target: QuickPlay | null, name: string) {
    try {
      await api.shortcutCreate(profileId, target, name);
      this.toast("ok", t("shortcut.made", { name }));
    } catch (e) {
      this.fail(e);
    }
  }

  async stop() {
    try {
      await api.gameStop();
    } catch (e) {
      this.fail(e);
    }
  }
}

export const app = new AppStore();
