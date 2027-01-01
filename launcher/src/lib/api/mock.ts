// Адаптер предпросмотра для `npm run dev` в обычном браузере: без окна Tauri бэкенда нет,
// поэтому здесь — правдоподобные данные в памяти, чтобы проверять вёрстку всех разделов.
// В собранном приложении этот модуль не используется (см. ./index.ts).
import defaultSkin from "../../assets/skins/phase-default.png";
import { LOGIN_STEPS } from "../login";
import type {
  ApiError,
  Bootstrap,
  CapeLibrary,
  CatalogHit,
  CatalogPage,
  CatalogQuery,
  ClipInfo,
  ConfigInfo,
  ContentKind,
  ContinueItem,
  DropError,
  DropItem,
  DropResult,
  CoreModStatus,
  CrashInfo,
  CulpritSearch,
  CatalogKind,
  ModProblem,
  ProjectPage,
  EventMap,
  FriendList,
  GameState,
  GameVersion,
  InstalledItem,
  ModGroup,
  InstallStage,
  LanSession,
  LanStatus,
  LoginStep,
  Mascot,
  Playtime,
  Profile,
  ProfileLog,
  ProfileSounds,
  ProfilesState,
  QuickPlay,
  ScreenshotInfo,
  Settings,
  SkinLibrary,
  SoundKind,
  UpdateItem,
  VersionChangeItem,
  WorldBackup,
  WorldInfo,
} from "./types";

// Параметры предпросмотра: ?onboarding=1 — первый запуск, ?crash=1 — прошлый запуск упал,
// ?backdrop=moon — фон-луна, ?theme=light, ?accent=ice, ?noworlds=1 — профиль без миров,
// ?noconfigs=1 — без конфигов, ?nofriends=1 — без друзей, ?playtime=new — учёт времени начат сегодня.
// Аккаунты: ?signedout — никто не вошёл, ?one — один аккаунт, ?expired — вход активного устарел, ?expired=all — у всех,
// ?noms — сборка без входа, ?oldnicks — есть прежние ники (?oldnicks=many — восемь), рассказ о них покажется снова.
// Вход: ?login=browser|xbox|minecraft — застыл на шаге, ?login=<код ошибки> — не удался.
// Запуск: ?play=<код ошибки> — отказ, ?nonet — игра без связи. Проверка при старте: ?refresh=expired — вход устарел.
// Перенос прогресса: ?bring=partial|failed|empty или код ошибки.
let culprit: CulpritSearch | null = null;
const params = new URLSearchParams(typeof location === "undefined" ? "" : location.search);
if (params.has("onboarding")) localStorage.removeItem("phase.greeted");
if (params.has("signedout")) localStorage.setItem("phase.greeted", "1");
if (params.has("oldnicks")) localStorage.removeItem("phase.oldNicksTold");
const modProblem = (kind: ModProblem["kind"], name: string, more: Partial<ModProblem>): ModProblem => ({
  kind,
  file: `${name.toLowerCase().replace(/[^a-z0-9]+/g, "-")}.jar`,
  id: name.toLowerCase().replace(/[^a-z0-9]+/g, "-"),
  name,
  need: "",
  needName: "",
  wants: [],
  found: null,
  needFile: null,
  fixFile: null,
  ...more,
});
let modProblems: ModProblem[] = !params.has("modproblems")
  ? []
  : [
      modProblem("missing", "Litematica", { need: "malilib", needName: "malilib", wants: [">=0.21.0"] }),
      modProblem("version", "MiniHUD", { need: "cloth-config", needName: "Cloth Config", wants: [">=15.0"], found: "11.1.118", needFile: "cloth-config.jar" }),
      modProblem("conflict", "Better Clouds", { need: "sodium-extra", needName: "Sodium Extra", found: "0.6.0", needFile: "sodium-extra.jar" }),
      ...(params.get("modproblems") === "many"
        ? [
            modProblem("game", "Falling Leaves", { need: "minecraft", needName: "Minecraft", wants: ["~1.20.1"], found: "1.21.1" }),
            modProblem("disabled", "Mod Menu", { need: "placeholder-api", needName: "Placeholder API", fixFile: "placeholder-api.jar.disabled" }),
            modProblem("missing", "Rare Mod With A Very Long Name For The Card", { need: "secret_lib", needName: "secret_lib" }),
            modProblem("java", "Next Gen", { need: "java", needName: "Java", wants: [">=25"], found: "21" }),
          ]
        : []),
    ];

const listeners = new Map<string, Set<(p: unknown) => void>>();

function emit<E extends keyof EventMap>(event: E, payload: EventMap[E]) {
  listeners.get(event)?.forEach((cb) => cb(payload));
}

export async function mockListen<E extends keyof EventMap>(event: E, cb: (p: EventMap[E]) => void) {
  if (!listeners.has(event)) listeners.set(event, new Set());
  const set = listeners.get(event)!;
  set.add(cb as (p: unknown) => void);
  return () => set.delete(cb as (p: unknown) => void);
}

const now = Date.now();
const fail = (code: ApiError["code"], message = ""): never => {
  throw { code, message } satisfies ApiError;
};
const NICK = /^[A-Za-z0-9_]{3,16}$/;

/** Брошенный файл в предпросмотре — по имени; `forge` в имени jar даёт пример с ошибкой. */
function dropItem(path: string): DropItem {
  const name = path.split(/[\\/]/).pop() ?? path;
  const lower = name.toLowerCase();
  const ext = lower.includes(".") ? lower.slice(lower.lastIndexOf(".") + 1) : "";
  const item: DropItem = { path, name, kind: "unknown", title: null, version: null, mcOk: null, error: null };
  const title = name.replace(/\.[^.]+$/, "");
  if (ext === "jar" && lower.includes("forge")) item.error = "forge";
  else if (ext === "jar") Object.assign(item, { kind: "mod", title, version: "1.0.0", mcOk: true });
  else if (ext === "zip") item.kind = lower.includes("shader") ? "shader" : lower.includes("world") ? "world" : "resourcepack";
  else if (ext === "mrpack") Object.assign(item, { kind: "modpack", title });
  else if (ext === "png") item.kind = "skin";
  else item.error = "unsupported";
  if (item.kind === "world") item.title = title;
  return item;
}

function uuidFor(nick: string) {
  let h = 0;
  for (const c of nick) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  const hex = (h.toString(16) + "0".repeat(32)).slice(0, 32);
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-3${hex.slice(13, 16)}-a${hex.slice(17, 20)}-${hex.slice(20, 32)}`;
}

const ROOM_LINK = "https://phase.yeskendir.com/join/#K7F-2QX";
const ROOMS: Record<string, LanSession> = {
  host: { role: "host", code: "K7F-2QX", link: ROOM_LINK, invite: "ready", worldOpen: true, players: 1, maxPlayers: 8, waiting: 0 },
  wait: { role: "host", code: "K7F-2QX", link: ROOM_LINK, invite: "ready", worldOpen: true, players: 2, maxPlayers: 8, waiting: 1 },
  pending: { role: "host", code: null, link: null, invite: "pending", worldOpen: true, players: 1, maxPlayers: 8, waiting: 0 },
  closed: { role: "host", code: "K7F-2QX", link: ROOM_LINK, invite: "ready", worldOpen: false, players: 1, maxPlayers: 8, waiting: 0 },
  guest: { role: "guest", online: true, address: "127.0.0.1:25570", world: "Остров у маяка", mcVersion: "1.21.1", hostName: "Mira" },
  lost: { role: "guest", online: false, address: "127.0.0.1:25570", world: "Остров у маяка", mcVersion: "1.21.1", hostName: "Mira" },
  oldguest: { role: "guest", online: true, address: "127.0.0.1:25570", world: "Остров у маяка", mcVersion: "1.20.4", hostName: "Mira" },
};

const signedOut = params.has("onboarding") || params.has("signedout");
const settings: Settings = {
  language: params.get("lang") === "en" ? "en" : "ru",
  accounts: signedOut
    ? []
    : [
        { nick: "Phase_Player", uuid: uuidFor("Phase_Player"), addedAt: now - 86_400_000 * 9, needsLogin: params.has("expired") },
        { nick: "MoonWalker", uuid: uuidFor("MoonWalker"), addedAt: now - 86_400_000 * 2, needsLogin: params.get("expired") === "all" },
      ].slice(0, params.has("one") ? 1 : 2),
  activeAccount: signedOut ? null : uuidFor("Phase_Player"),
  oldNicks: !params.has("oldnicks")
    ? []
    : ["Phase_Player", "Steve_2019", ...(params.get("oldnicks") === "many" ? ["Mira", "WWWWWWWWWWWWWWWW", "Kirill_07", "Nova", "Ember", "x_X"] : [])].map((nick) => ({ nick, uuid: uuidFor(`old:${nick}`) })),
  ramMb: 4096,
  gc: "g1",
  extraJvmArgs: "",
  window: { width: 1280, height: 720, fullscreen: false },
  minimizeOnLaunch: true,
  backupWorlds: true,
  ramReviewed: true,
  theme: params.get("theme") === "light" ? "light" : "dark",
  accent: (["sun", "ice", "mint", "coral", "bone"].find((a) => a === params.get("accent")) ?? "sun") as Settings["accent"],
  backdrop: params.get("backdrop") === "moon" ? "moon" : "screenshots",
};

const mkProfile = (id: string, name: string, hue: number, extra: Partial<Profile> = {}): Profile => ({
  id,
  name,
  mcVersion: "1.21.1",
  loader: "fabric",
  loaderVersion: "0.16.14",
  fpsPreset: "balanced",
  companion: false,
  createdAt: now - 86_400_000 * 12,
  lastPlayedAt: now - 3_600_000 * 20,
  playtimeSec: 3600 * 14 + 1260,
  gameDir: `C:\\Users\\player\\AppData\\Roaming\\app.phasecore.launcher\\${id === "default" ? "game" : `profiles\\${id}`}`,
  hue,
  core: true,
  ramMb: null,
  pack: null,
  ...extra,
});

const profiles: ProfilesState = {
  profiles: [
    mkProfile("default", "Основной", 226),
    mkProfile("pvp-1", "PvP", 350, { fpsPreset: "max", playtimeSec: 3600 * 3, lastPlayedAt: now - 86_400_000 * 3, ramMb: 3072 }),
    mkProfile("shaders-2", "Красивый мир", 268, { fpsPreset: "shaders", playtimeSec: 0, lastPlayedAt: null }),
    mkProfile("vanilla-plus", "Ванила+", 160, { core: false, playtimeSec: 3600 * 6, lastPlayedAt: now - 86_400_000 * 6 }),
  ],
  activeId: "default",
};

/** Время в игре: 45 дней учёта, вечерние игры, одна через полночь. */
const playtime: Playtime = (() => {
  if (params.get("playtime") === "new") return { since: now - 3_000_000, live: false, spans: [{ profileId: "default", start: now - 2_700_000, end: now - 900_000 }] };
  const spans: Playtime["spans"] = [];
  for (let d = 44; d >= 0; d--) {
    if (d % 7 === 3 || d % 11 === 5) continue;
    const day = new Date(now);
    const start = new Date(day.getFullYear(), day.getMonth(), day.getDate() - d, d % 9 === 1 ? 23 : 17, (d * 13) % 60).getTime();
    const end = start + (35 + ((d * 47) % 130)) * 60_000;
    if (end < now) spans.push({ profileId: d % 6 === 0 ? "" : d % 4 === 1 ? "pvp-1" : d % 5 === 2 ? "vanilla-plus" : "default", start, end });
  }
  return { since: now - 86_400_000 * 45, live: false, spans };
})();

const skins: SkinLibrary = {
  skins: [{ id: "phase-default", name: "Phase", source: "builtin", nick: null, slim: false, addedAt: now - 86_400_000 * 12 }],
  activeId: "phase-default",
  mascot: "none",
};

const capes: CapeLibrary = {
  capes: [
    { id: "new-moon", name: "Новолуние", kind: "builtin", addedAt: 0 },
    { id: "crescent", name: "Полумесяц", kind: "builtin", addedAt: 0 },
    { id: "full-moon", name: "Полнолуние", kind: "builtin", addedAt: 0 },
    { id: "eclipse", name: "Затмение", kind: "builtin", addedAt: 0 },
  ],
  activeId: "crescent",
};

let game: GameState = {
  phase: "idle",
  profileId: null,
  pid: null,
  startedAt: null,
  lastExitCode: params.has("crash") ? 1 : null,
  lastCrashed: params.has("crash"),
  lastProfileId: params.has("crash") ? "default" : null,
};

// ---------------------------------------------------------------- миры, серверы, скриншоты
const H = 3_600_000;
const D = 24 * H;
const WORLDS: Record<string, WorldInfo[]> = {
  default: params.has("noworlds")
    ? []
    : [
        { folder: "Birch Grove", name: "Берёзовая роща", lastPlayed: now - 2 * H, gameMode: 0, hardcore: false, day: 148, version: "1.21.1", icon: null },
        { folder: "Rocky Shore", name: "Скалистый берег", lastPlayed: now - 26 * H, gameMode: 1, hardcore: false, day: 12, version: "1.21.1", icon: null },
        { folder: "Hardcore Test", name: "Последний шанс", lastPlayed: now - 9 * D, gameMode: 0, hardcore: true, day: 31, version: "1.21.1", icon: null },
      ],
  "pvp-1": [{ folder: "Arena", name: "Тренировочная арена", lastPlayed: now - 3 * D, gameMode: 2, hardcore: false, day: 4, version: "1.21.1", icon: null }],
};
let msCancel = () => {};
const activeAccount = () => settings.accounts.find((a) => a.uuid === settings.activeAccount);
const BACKUPS: Record<string, WorldBackup[]> = {
  default: params.has("noworlds")
    ? []
    : [
        { world: "Birch Grove", id: `${now - 3 * H}-manual`, createdAt: now - 3 * H, kind: "manual", sizeBytes: 48_200_000 },
        { world: "Birch Grove", id: `${now - 4 * D}-auto`, createdAt: now - 4 * D, kind: "auto", sizeBytes: 46_900_000 },
        { world: "Old Castle", id: `${now - 20 * D}-manual`, createdAt: now - 20 * D, kind: "manual", sizeBytes: 112_000_000 },
      ],
};
const addBackup = async (profileId: string, world: string, kind: WorldBackup["kind"]) => {
  for (let i = 1; i <= 10; i++) {
    await new Promise((r) => setTimeout(r, 120));
    emit("backup://progress", { profileId, world, current: i, total: 10 });
  }
  const at = Date.now();
  BACKUPS[profileId] = [{ world, id: `${at}-${kind}`, createdAt: at, kind, sizeBytes: 48_300_000 }, ...(BACKUPS[profileId] ?? [])];
  return BACKUPS[profileId];
};
const serversOf = (id: string) => (SERVERS[id] ??= []).map((sv, index) => ({ ...sv, index, icon: null, hidden: false, quickPlay: quickPlayIn(id) }));
const SERVERS: Record<string, { name: string; address: string; lastJoinedAt: number | null }[]> = {
  default: params.has("noworlds") ? [] : [{ name: "Сервер друга", address: "192.168.1.24:25565", lastJoinedAt: now - 3 * D }, { name: "Домашний", address: "home.lan", lastJoinedAt: null }],
};
const SHOTS: Record<string, ScreenshotInfo[]> = {
  default: [0, 1, 2].map((i) => ({ profileId: "default", file: `2026-11-${28 - i}_19.4${i}.12.png`, takenAt: now - (i * 2 + 1) * D, width: 1920, height: 1080, sizeBytes: 2_400_000 })),
  "pvp-1": [{ profileId: "pvp-1", file: "2026-11-20_21.02.40.png", takenAt: now - 13 * D, width: 1920, height: 1080, sizeBytes: 2_100_000 }],
  "shaders-2": [{ profileId: "shaders-2", file: "2026-11-18_22.15.03.png", takenAt: now - 15 * D, width: 2560, height: 1440, sizeBytes: 4_800_000 }],
};

// ?noclips=1 — без клипов.
const CLIPS: Record<string, ClipInfo[]> = {
  default: params.has("noclips")
    ? []
    : [0, 1, 2, 3, 4].map((i) => ({ profileId: "default", file: `2026-12-${28 - i * 4}_21.1${i}.05.mp4`, takenAt: now - (i * 4 + 0.4) * D, durationMs: 30_000 - i * 3000, width: 1280, height: 720, sizeBytes: 31_400_000 })),
};

const clipFiles = new Map<string, Promise<string>>();
/** Настоящий клип вместо рисованного: localStorage `phase.mock.clip` = `адрес|мс|ширина|высота|байт`. */
const realClip = localStorage.getItem("phase.mock.clip")?.split("|") ?? null;
if (realClip) {
  const [durationMs, width, height, sizeBytes] = realClip.slice(1).map(Number);
  for (const c of CLIPS.default) Object.assign(c, { durationMs, width, height, sizeBytes });
}
/** Две секунды видео для предпросмотра: по нарисованному миру едет солнце. */
export function mockClip(file: string): Promise<string> {
  if (realClip) return Promise.resolve(realClip[0]);
  let p = clipFiles.get(file);
  if (!p) {
    p = (async () => {
      const img = new Image();
      img.src = paintShot(file, 1280);
      await img.decode();
      const cv = document.createElement("canvas");
      cv.width = img.naturalWidth;
      cv.height = img.naturalHeight;
      const g = cv.getContext("2d")!;
      const rec = new MediaRecorder(cv.captureStream(30));
      const parts: Blob[] = [];
      rec.ondataavailable = (e) => parts.push(e.data);
      const done = new Promise((r) => (rec.onstop = r));
      rec.start();
      for (let i = 0; i < 60; i++) {
        g.drawImage(img, 0, 0);
        g.fillStyle = "#fff";
        g.fillRect((cv.width * i) / 60, 60, 40, 40);
        await new Promise((r) => setTimeout(r, 33));
      }
      rec.stop();
      await done;
      return URL.createObjectURL(new Blob(parts, { type: "video/webm" }));
    })();
    clipFiles.set(file, p);
  }
  return p;
}

function continueOf(id: string): ContinueItem[] {
  const worlds = (WORLDS[id] ?? []).map<ContinueItem>((w) => ({
    kind: "world",
    target: w.folder,
    name: w.name,
    icon: w.icon,
    cover: null,
    lastPlayedAt: w.lastPlayed,
    gameMode: w.gameMode,
    hardcore: w.hardcore,
    day: w.day,
    version: w.version,
    address: null,
    quickPlay: quickPlayIn(id),
  }));
  const servers = (SERVERS[id] ?? []).map<ContinueItem>((sv) => ({
    kind: "server",
    target: sv.address,
    name: sv.name,
    icon: null,
    cover: null,
    lastPlayedAt: sv.lastJoinedAt,
    gameMode: null,
    hardcore: null,
    day: null,
    version: null,
    address: sv.address,
    quickPlay: quickPlayIn(id),
  }));
  return [...worlds, ...servers].sort((a, b) => (b.lastPlayedAt ?? -1) - (a.lastPlayedAt ?? -1));
}

/** Картинка-«скриншот» для предпросмотра: блочный пейзаж, детерминированный по имени файла. */
function paintShot(file: string, maxWidth: number | null): string {
  let seed = 0;
  for (const c of file) seed = (seed * 33 + c.charCodeAt(0)) >>> 0;
  const rand = () => ((seed = (seed * 1664525 + 1013904223) >>> 0) / 4294967296);
  const w = Math.min(maxWidth ?? 1600, 1600);
  const h = Math.round((w * 9) / 16);
  const cv = document.createElement("canvas");
  cv.width = w;
  cv.height = h;
  const g = cv.getContext("2d")!;
  const dusk = rand() > 0.5;
  const sky = g.createLinearGradient(0, 0, 0, h * 0.7);
  sky.addColorStop(0, dusk ? "#2b3550" : "#6f9fd8");
  sky.addColorStop(1, dusk ? "#e8a066" : "#cfe4f5");
  g.fillStyle = sky;
  g.fillRect(0, 0, w, h);
  g.fillStyle = dusk ? "#ffd59a" : "#fff7d6";
  const sx = w * (0.55 + rand() * 0.3);
  g.fillRect(sx, h * 0.16, w * 0.05, w * 0.05);
  const px = Math.max(8, Math.round(w / 80));
  const layers: [string, number, number][] = [
    [dusk ? "#5b5f73" : "#7d93a8", 0.42, 0.14],
    [dusk ? "#3c4a3a" : "#4f7a3d", 0.56, 0.12],
    [dusk ? "#2a3326" : "#3d6330", 0.7, 0.1],
  ];
  for (const [col, base, amp] of layers) {
    g.fillStyle = col;
    let y = h * base;
    for (let x = 0; x < w; x += px) {
      y += (rand() - 0.5) * px * 1.6;
      y = Math.min(h * (base + amp), Math.max(h * (base - amp), y));
      g.fillRect(x, Math.round(y / px) * px, px, h);
    }
  }
  g.fillStyle = dusk ? "#1f3550" : "#3f76b8";
  g.fillRect(0, h * 0.84, w, h * 0.16);
  for (let i = 0; i < 14; i++) {
    const x = Math.round((rand() * w) / px) * px;
    const y = Math.round((h * (0.55 + rand() * 0.2)) / px) * px;
    g.fillStyle = "#5a3d24";
    g.fillRect(x + px, y, px, px * 3);
    g.fillStyle = dusk ? "#2f4a26" : "#2f6b28";
    g.fillRect(x - px, y - px * 3, px * 5, px * 3);
  }
  return cv.toDataURL("image/jpeg", 0.86);
}

const UPDATES: Record<string, UpdateItem[]> = {
  default: [
    { file: "appleskin-fabric-mc1.21-3.0.6.jar", projectId: "EsAfCjCV", name: "AppleSkin", iconUrl: null, currentVersion: "3.0.6", newVersion: "3.0.7", versionId: "v-apple" },
    { file: "xaeros-minimap-25.2.jar.disabled", projectId: "1bokaNcj", name: "Xaero's Minimap", iconUrl: null, currentVersion: "25.2", newVersion: "25.2.6", versionId: "v-xaero" },
  ],
};
const logs: string[] = [];

const CORE: [string, string, string | null][] = [
  ["fabric-api", "Fabric API", "0.116.6+1.21.1"],
  ["sodium", "Sodium", "0.6.13+mc1.21.1"],
  ["sodium-extra", "Sodium Extra", "0.6.0+mc1.21.1"],
  ["reeses-sodium-options", "Reese's Sodium Options", "1.8.3+mc1.21.4"],
  ["lithium", "Lithium", "0.15.1+mc1.21.1"],
  ["immediatelyfast", "ImmediatelyFast", "1.6.5+1.21.1-fabric"],
  ["ferrite-core", "FerriteCore", "7.0.2-hotfix"],
  ["entityculling", "Entity Culling", "1.8.2"],
  ["moreculling", "More Culling", "1.0.5"],
  ["modernfix", "ModernFix", "5.24.3+mc1.21.1"],
  ["dynamic-fps", "Dynamic FPS", "3.9.4"],
  ["fastquit", "FastQuit", "3.0.0+1.21"],
];

function coreFor(p: Profile): CoreModStatus[] {
  const list: CoreModStatus[] = CORE.map(([slug, name, version]) => ({
    slug,
    name,
    state: p.lastPlayedAt ? "installed" : "missing",
    version: p.lastPlayedAt ? version : null,
    presetOnly: null,
  }));
  list.push({
    slug: "iris",
    name: "Iris Shaders",
    state: p.fpsPreset === "shaders" ? (p.lastPlayedAt ? "installed" : "missing") : "disabled",
    version: p.fpsPreset === "shaders" && p.lastPlayedAt ? "1.8.8+1.21.1-fabric" : null,
    presetOnly: "shaders",
  });
  return list;
}

const content: Record<string, Record<ContentKind, InstalledItem[]>> = {};
function contentOf(pid: string) {
  if (!content[pid]) {
    const p = profiles.profiles.find((x) => x.id === pid)!;
    const mods: InstalledItem[] = coreFor(p)
      .filter((c) => c.state === "installed")
      .map((c) => ({
        fileName: `${c.slug}-${c.version}.jar`,
        name: c.name,
        version: c.version,
        enabled: true,
        managed: true,
        pinned: false,
        projectId: c.slug,
        iconUrl: null,
        sizeBytes: 180_000 + c.slug.length * 41_000,
      }));
    if (pid === "default") {
      mods.push(
        { fileName: "phase-core-0.15.0.jar", name: "Phase Core", version: "0.15.0", enabled: true, managed: true, projectId: null, iconUrl: null, sizeBytes: 412_000, pinned: false },
        { fileName: "appleskin-fabric-mc1.21-3.0.6.jar", name: "AppleSkin", version: "3.0.6", enabled: true, managed: false, projectId: "EsAfCjCV", iconUrl: null, sizeBytes: 96_000, pinned: false },
        { fileName: "xaeros-minimap-25.2.jar.disabled", name: "Xaero's Minimap", version: "25.2", enabled: false, managed: false, projectId: "1bokaNcj", iconUrl: null, sizeBytes: 2_640_000, pinned: false },
      );
    }
    content[pid] = {
      mod: mods,
      resourcepack:
        pid === "default"
          ? [{ fileName: "Stay True 1.21.zip", name: "Stay True 1.21", version: null, enabled: true, managed: false, projectId: null, iconUrl: null, sizeBytes: 4_300_000, pinned: false }]
          : [],
      shader:
        pid === "shaders-2"
          ? [{ fileName: "ComplementaryReimagined_r5.4.zip", name: "Complementary Reimagined", version: "r5.4", enabled: true, managed: false, projectId: "HVnmMxH1", iconUrl: null, sizeBytes: 1_200_000, pinned: false }]
          : [],
    };
  }
  return content[pid];
}

// Наборы модов: участник — projectId и имя файла без `.disabled`.
type GroupMember = { projectId: string | null; file: string };
type GroupRecord = { id: string; name: string; mods: GroupMember[] };
const GROUPS: Record<string, GroupRecord[]> = {
  default: [
    {
      id: "g1",
      name: "Карты и подсказки",
      mods: [
        { projectId: "EsAfCjCV", file: "appleskin-fabric-mc1.21-3.0.6.jar" },
        { projectId: "1bokaNcj", file: "xaeros-minimap-25.2.jar" },
      ],
    },
  ],
};
let groupIds = 1;
const baseName = (file: string) => file.replace(/\.disabled$/, "");

function groupFiles(pid: string, g: GroupRecord) {
  const mods = contentOf(pid).mod;
  const found = g.mods.map((m) => {
    const same = m.projectId ? mods.filter((i) => i.projectId === m.projectId) : [];
    return same.length ? same : mods.filter((i) => baseName(i.fileName) === m.file);
  });
  return { items: [...new Set(found.flat())].filter((i) => !i.managed), missing: found.filter((f) => !f.length).length };
}

const groupsOf = (pid: string): ModGroup[] =>
  (GROUPS[pid] ?? []).map((g) => {
    const { items, missing } = groupFiles(pid, g);
    return { id: g.id, name: g.name, files: items.map((i) => i.fileName), missing, enabled: items.filter((i) => i.enabled).length };
  });
const findGroup = (pid: string, id: string) => (GROUPS[pid] ?? []).find((g) => g.id === id) ?? fail("not_found", "Набор не найден");

// ---------------------------------------------------------------- конфиги, друзья, звуки
type ConfigObject = Record<string, unknown> & { name: string; modules?: Record<string, { enabled?: boolean }> };
const MODULE_IDS = ["fps", "coords", "ping", "keystrokes", "armor", "potions", "target_mark", "hitboxes", "hit_particles", "totem_counter", "trails", "jump_circles", "hand_tint", "fog", "sky", "block_outline", "zoom", "freelook", "fullbright", "toggle_sprint", "crosshair"];

function mkConfig(name: string, accent: ConfigInfo["accent"], hudStyle: ConfigInfo["hudStyle"], enabled: number, updatedAt: number): ConfigObject {
  const modules: Record<string, { enabled: boolean; settings: object }> = {};
  MODULE_IDS.forEach((m, i) => (modules[m] = { enabled: i < enabled, settings: {} }));
  return { schema: 1, kind: "phase-config", name, createdAt: updatedAt - 5 * D, updatedAt, accent, hudStyle, modules };
}

const CONFIGS: Record<string, { id: string; obj: ConfigObject }[]> = {
  default: params.has("noconfigs")
    ? []
    : [
        { id: "vecher-pvp", obj: mkConfig("Вечер PvP", "ice", "glass", 14, now - 2 * H) },
        { id: "stroyka", obj: mkConfig("Стройка", "mint", "line", 9, now - 3 * D) },
        { id: "turnir", obj: mkConfig("Турнир 1.21", "sun", "plate", 18, now - 12 * D) },
        { id: "minimal", obj: mkConfig("Минимум для FPS", null, null, 3, now - 26 * D) },
      ],
  "pvp-1": [{ id: "arena-1v1", obj: mkConfig("Арена 1v1", "coral", "plate", 17, now - 4 * D) }],
};

function configInfos(pid: string): ConfigInfo[] {
  return (CONFIGS[pid] ?? [])
    .map(({ id, obj }) => ({
      id,
      name: obj.name,
      builtIn: false as const,
      updatedAt: typeof obj.updatedAt === "number" ? obj.updatedAt : null,
      accent: (["sun", "ice", "mint", "coral", "bone"].includes(obj.accent as string) ? obj.accent : null) as ConfigInfo["accent"],
      hudStyle: (["plate", "glass", "line"].includes(obj.hudStyle as string) ? obj.hudStyle : null) as ConfigInfo["hudStyle"],
      enabledModules: Object.values(obj.modules ?? {}).filter((m) => m?.enabled === true).length,
    }))
    .sort((a, b) => (b.updatedAt ?? -Infinity) - (a.updatedAt ?? -Infinity));
}

function configId(pid: string, name: string): string {
  const base = (name.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "").slice(0, 40) || "config").replace(/^phase(-|$)/, "my-phase$1");
  const taken = (id: string) => (CONFIGS[pid] ?? []).some((c) => c.id === id);
  let id = base;
  for (let n = 2; taken(id); n++) id = `${base.slice(0, 40 - String(n).length - 1)}-${n}`;
  return id;
}

const bad = (reason: string) => fail("invalid_input", `${reason}: mock`);

async function importCode(pid: string, code: string): Promise<ConfigInfo[]> {
  const compact = code.replace(/\s+/g, "");
  if (!compact) bad("empty");
  if (compact.length > 16 * 1024) bad("too_long");
  if (!compact.startsWith("PHASE1:")) bad("prefix");
  let text = "";
  try {
    const b64 = compact.slice(7).replace(/-/g, "+").replace(/_/g, "/");
    const bytes = Uint8Array.from(atob(b64 + "=".repeat((4 - (b64.length % 4)) % 4)), (c) => c.charCodeAt(0));
    const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream("deflate"));
    text = await new Response(stream).text();
  } catch {
    bad("corrupt");
  }
  if (text.length > 256 * 1024) bad("too_big");
  let obj: unknown;
  try {
    obj = JSON.parse(text);
  } catch {
    bad("corrupt");
  }
  if (!obj || typeof obj !== "object" || Array.isArray(obj) || (obj as ConfigObject).kind !== "phase-config") bad("not_config");
  const cfg = obj as ConfigObject;
  if (typeof cfg.name !== "string" || ![...cfg.name.trim()].length || [...cfg.name].length > 40) bad("bad_name");
  const list = (CONFIGS[pid] ??= []);
  if (list.length >= 100) bad("limit");
  list.push({ id: configId(pid, cfg.name), obj: { ...cfg, createdAt: Date.now(), updatedAt: Date.now() } });
  return configInfos(pid);
}

async function exportCode(pid: string, id: string): Promise<string> {
  const c = (CONFIGS[pid] ?? []).find((x) => x.id === id) ?? fail("not_found");
  const { createdAt: _c, updatedAt: _u, ...rest } = c.obj;
  const stream = new Blob([JSON.stringify(rest)]).stream().pipeThrough(new CompressionStream("deflate"));
  const bytes = new Uint8Array(await new Response(stream).arrayBuffer());
  const b64 = btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  return `PHASE1:${b64}`;
}

let intents = 0;
const friends: FriendList = params.has("nofriends")
  ? { friends: [], updatedAt: 0 }
  : {
      friends: [
        { name: "Alex_Mine", uuid: null },
        { name: "MoonWalker", uuid: uuidFor("MoonWalker") },
        { name: "Kira_07", uuid: null },
        { name: "northwind", uuid: null },
      ],
      updatedAt: now - 3 * D,
    };

const SOUNDS: Record<string, ProfileSounds> = {
  default: {
    hit: [
      { name: "crit-punch.ogg", bytes: 18_400 },
      { name: "wood knock.ogg", bytes: 9_800 },
    ],
    kill: [{ name: "victory-bell.ogg", bytes: 64_200 }],
  },
};
const soundsOf = (pid: string) => (SOUNDS[pid] ??= { hit: [], kill: [] });

/** Версии, под которые собран мод Phase Core. */
const MOD_VERSIONS: string[] = ["1.20.1", "1.21", "1.21.1", "1.21.4", "1.21.5", "1.21.6", "1.21.7", "1.21.8", "1.21.10", "1.21.11", "26.1", "26.1.1", "26.1.2", "26.2", "26.3", "26.4", "26.4.1"];

/** Версии для предпросмотра. */
const GAME_VERSIONS: GameVersion[] = (
  [
    ["26.4.1", "2026-12-17"],
    ["26.3", "2026-09-15"],
    ["26.2", "2026-06-16"],
    ["26.1.2", "2026-04-09"],
    ["1.21.11", "2025-12-09"],
    ["1.21.10", "2025-10-07"],
    ["1.21.8", "2025-07-17"],
    ["1.21.1", "2024-08-08"],
    ["1.20.1", "2023-06-12"],
    ["1.19.4", "2023-03-14"],
    ["1.18.2", "2022-02-28"],
    ["1.16.5", "2021-01-14"],
  ] as const
).map(([id, date]) => ({ id, releaseTime: `${date}T12:00:00+00:00`, recommended: MOD_VERSIONS.includes(id), phaseMod: MOD_VERSIONS.includes(id) }));

/** Прямой вход в мир и на сервер есть с 1.20. */
function quickPlayIn(profileId: string): boolean {
  const [major, minor] = findProfile(profileId).mcVersion.split(".").map(Number);
  return major > 1 || minor >= 20;
}

const delay = (ms: number) => new Promise((r) => setTimeout(r, ms));
let gameTimer: ReturnType<typeof setInterval> | null = null;

const STAGES: [InstallStage, number][] = [
  ["java", 1],
  ["version", 3],
  ["libraries", 86],
  ["assets", 3380],
  ["fabric", 12],
  ["mods", 14],
  ["configs", 3],
  ["skin", 1],
  ["launch", 1],
];

async function runGame(profileId: string) {
  game = { ...game, phase: "preparing", profileId, pid: null, startedAt: null };
  emit("game://state", game);
  for (const [stage, total] of STAGES) {
    const steps = Math.min(total, 8);
    for (let i = 1; i <= steps; i++) {
      await delay(stage === "assets" ? 260 : 140);
      if (game.phase !== "preparing") return;
      emit("install://progress", {
        profileId,
        stage,
        current: Math.round((total * i) / steps),
        total,
        detail: stage === "mods" ? CORE[Math.min(i, CORE.length - 1)][1] : null,
      });
    }
  }
  game = { ...game, phase: "running", profileId, pid: 18432, startedAt: Date.now(), lastExitCode: null };
  emit("game://state", game);
  const lines = [
    "[main/INFO]: Loading Minecraft 1.21.1 with Fabric Loader 0.16.14",
    "[main/INFO]: Loading 15 mods: phase-core 0.15.0, sodium 0.6.13, lithium 0.15.1, …",
    "[Render thread/INFO]: Setting user: Phase_Player",
    "[Render thread/INFO]: Backend library: LWJGL version 3.3.3",
    "[Render thread/WARN]: Missing sound for event: minecraft:item.goat_horn.play",
    "[Render thread/INFO]: [Phase Core] skin.json: скин Phase, плащ Полумесяц",
    "[Render thread/INFO]: Reloading ResourceManager: vanilla, fabric, phase-core",
    "[Render thread/INFO]: Sound engine started",
  ];
  let i = 0;
  gameTimer = setInterval(() => {
    const line = `[${new Date().toLocaleTimeString("ru-RU")}] ${lines[i % lines.length]}`;
    logs.push(line);
    if (logs.length > 2000) logs.shift();
    emit("game://log", { entries: [{ line, stream: line.includes("WARN") ? "err" : "out", ts: Date.now() }] });
    i++;
  }, 700);
}

function stopGame(code: number | null, crashed: boolean) {
  if (gameTimer) clearInterval(gameTimer);
  gameTimer = null;
  const profileId = game.profileId ?? profiles.activeId;
  game = { phase: "idle", profileId: null, pid: null, startedAt: null, lastExitCode: code, lastCrashed: crashed, lastProfileId: profileId };
  emit("game://state", game);
  emit("game://exit", { profileId, code, crashed });
}

async function modrinthSearch(q: CatalogQuery, profileId: string | null, mcVersion: string | null): Promise<CatalogPage> {
  const pid = profileId ?? profiles.activeId;
  const versions = `versions:${mcVersion ?? findProfile(pid).mcVersion}`;
  const facets: string[][] =
    q.kind === "mod"
      ? [["project_type:mod"], ["categories:fabric"], [versions]]
      : q.kind === "resourcepack"
        ? [["project_type:resourcepack"], [versions]]
        : q.kind === "modpack"
          ? [["project_type:modpack"], ["categories:fabric"], [versions]]
          : [["project_type:shader"], [versions], ["categories:iris", "categories:optifine"]];
  if (q.category) facets.push([`categories:${q.category}`]);
  const params = new URLSearchParams({
    query: q.query,
    facets: JSON.stringify(facets),
    index: q.sort,
    offset: String(q.offset),
    limit: String(q.limit),
  });
  try {
    const r = await fetch(`https://api.modrinth.com/v2/search?${params}`);
    if (!r.ok) fail("network", `HTTP ${r.status}`);
    const data = await r.json();
    const installed = new Set(
      q.kind === "modpack"
        ? profiles.profiles.map((p) => p.pack?.projectId).filter(Boolean)
        : contentOf(pid)[q.kind].map((i) => i.projectId).filter(Boolean),
    );
    const hits: CatalogHit[] = data.hits.map((h: Record<string, unknown>) => ({
      projectId: h.project_id,
      slug: h.slug,
      title: h.title,
      author: h.author,
      description: h.description,
      downloads: h.downloads,
      follows: h.follows,
      iconUrl: (h.icon_url as string) || null,
      galleryUrl: (h.featured_gallery as string) || ((h.gallery as string[]) ?? [])[0] || null,
      categories: (h.display_categories as string[]) ?? [],
      installed: installed.has(h.project_id as string) || (q.kind === "mod" && CORE.some(([slug]) => slug === h.slug)),
    }));
    return { hits, total: data.total_hits, offset: data.offset, limit: data.limit };
  } catch (e) {
    if (e && typeof e === "object" && "code" in e) throw e;
    return fail("network", String(e));
  }
}

const newId = (name: string) =>
  `${name.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "profile"}-${profiles.profiles.length + 1}`;
const findProfile = (id: string) => profiles.profiles.find((p) => p.id === id) ?? fail("not_found");
const clone = <T>(v: T): T => structuredClone(v);

const handlers: Record<string, (a: never) => unknown> = {
  // ?modproblems — профиль с модами, с которыми Fabric не запустится; ?modproblems=many — длинный список.
  mods_check: () => modProblems,
  mods_install_need: async ({ profileId, need }: { profileId: string; need: string }) => {
    await new Promise((r) => setTimeout(r, 900));
    if (need === "secret_lib") fail("not_found", "На Modrinth нет точного совпадения");
    modProblems = modProblems.filter((p) => p.need !== need && !(p.kind === "game" && p.id === need));
    return contentOf(profileId).mod;
  },
  catalog_project: async ({ profileId, projectId, kind }: { profileId: string; projectId: string; kind: CatalogKind }): Promise<ProjectPage> => {
    if (params.has("offline")) fail("network");
    const get = async (path: string) => (await fetch(`https://api.modrinth.com/v2/project/${projectId}${path}`)).json();
    const loaders = { mod: ["fabric"], modpack: ["fabric"], resourcepack: ["minecraft"], shader: ["iris", "optifine"] }[kind];
    const q = new URLSearchParams({ loaders: JSON.stringify(loaders), game_versions: JSON.stringify([findProfile(profileId).mcVersion]) });
    const [p, vs] = await Promise.all([get(""), get(`/version?${q}`)]);
    const has = kind !== "modpack" && contentOf(profileId)[kind].some((i) => i.projectId === projectId);
    return {
      body: p.body,
      shots: (p.gallery as { url: string; title: string | null; featured: boolean }[]).sort((a, b) => Number(b.featured) - Number(a.featured)).map(({ url, title }) => ({ url, title })),
      license: p.license?.name || null,
      updated: p.updated,
      versions: (vs as Record<string, unknown>[]).map((v, i) => ({
        id: v.id as string,
        number: v.version_number as string,
        channel: v.version_type as "release",
        published: v.date_published as string,
        sizeBytes: (v.files as { size: number }[])[0]?.size ?? null,
        installed: has && i === 0,
      })),
    };
  },
  culprit_state: () => culprit,
  culprit_start: () => (culprit = { step: 1, stepsLeft: 3, on: ["AppleSkin", "Litematica", "Mod Menu"], off: ["MiniHUD", "Replay Mod", "Xaero's Minimap"], found: null, unread: [] }),
  culprit_answer: ({ broken }: { broken: boolean }) => {
    const left = broken ? culprit!.on : culprit!.off;
    const half = Math.ceil(left.length / 2);
    return (culprit = left.length < 2 ? { step: culprit!.step + 1, stepsLeft: 0, on: [], off: left, found: left, unread: [] } : { step: culprit!.step + 1, stepsLeft: 1, on: left.slice(0, half), off: left.slice(half), found: null, unread: [] });
  },
  culprit_finish: () => void (culprit = null),
  profile_version_check: async ({ mcVersion }: { mcVersion: string }) => {
    await new Promise((r) => setTimeout(r, 700));
    if (params.has("offline")) fail("network");
    const item = (name: string, result: VersionChangeItem["result"]): VersionChangeItem => ({ file: `${name}.jar`, name, iconUrl: null, result, newVersion: result === "update" ? `1.0+${mcVersion}` : null });
    return { mods: [item("Litematica", "update"), item("MiniHUD", "update"), item("Mod Menu", "update"), item("AppleSkin", "keep"), item("Replay Mod", "disable"), item("Xaero's Minimap", "disable")], unpinned: [] };
  },
  profile_set_version: async ({ id, mcVersion }: { id: string; mcVersion: string }) => {
    for (let i = 0; i <= 3; i++) {
      emit("version://progress", { profileId: id, current: i, total: 3 });
      await new Promise((r) => setTimeout(r, 350));
    }
    profiles.profiles = profiles.profiles.map((p) => (p.id === id ? { ...p, mcVersion, loaderVersion: null } : p));
    return { profiles, updated: 3, disabled: ["Replay Mod", "Xaero's Minimap"], unpinned: [] };
  },
  profile_export_mrpack: async () => {
    await new Promise((r) => setTimeout(r, 900));
    return { linked: 23, inside: ["phase-core-0.15.0.jar", "my-own-mod.jar"], skipped: [] };
  },
  launcher_update_check: () => (params.has("update") ? { version: "0.15.0", canInstall: params.get("update") !== "page" } : null),
  launcher_update_install: async () => {
    for (let i = 0; i <= 100; i += 5) {
      await new Promise((r) => setTimeout(r, 80));
      emit("launcher-update://progress", i);
    }
    fail("update_rejected");
  },
  launcher_update_page: () => undefined,
  app_bootstrap: () =>
    ({
      settings,
      profiles,
      skins,
      capes,
      system: {
        appVersion: "0.15.0",
        os: "windows",
        arch: "x86_64",
        totalMemoryMb: 16_384,
        maxRamMb: 14_336,
        recommendedRamMb: [4096, 6144],
        dataDir: "C:\\Users\\player\\AppData\\Roaming\\app.phasecore.launcher",
        javaVersion: "21.0.7+6",
      },
      microsoftLogin: !params.has("noms"),
      supportReady: !params.has("nosupport"),
      game,
    }) satisfies Bootstrap,
  settings_update: ({ patch }) => {
    Object.assign(settings, patch);
    return settings;
  },
  account_ms_login: async () => {
    msCancel();
    const plan = params.get("login");
    let cancelled = false;
    const stop = new Promise<void>((done) => {
      msCancel = () => {
        cancelled = true;
        done();
      };
    });
    for (const step of LOGIN_STEPS) {
      await delay(step === "browser" ? 60 : 0);
      if (cancelled) break;
      emit("auth://step", { step, url: step === "browser" ? "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize?client_id=preview" : null });
      await Promise.race([stop, plan === step ? new Promise(() => {}) : delay(step === "browser" ? 1800 : 900)]);
      if (cancelled) break;
    }
    if (cancelled) fail("auth_cancelled");
    if (plan && !LOGIN_STEPS.includes(plan as LoginStep["step"])) fail(plan as ApiError["code"], "invalid_grant: HTTP 400");
    // Повторный вход — тем же ником, иначе первый свободный из предпросмотра.
    const nick = activeAccount()?.needsLogin
      ? activeAccount()!.nick
      : (["Phase_Player", "MoonWalker", "NewMoon"].find((n) => !settings.accounts.some((a) => a.nick === n)) ?? "NewMoon");
    const uuid = uuidFor(nick);
    const known = settings.accounts.find((a) => a.uuid === uuid);
    if (known) known.needsLogin = false;
    else settings.accounts.push({ nick, uuid, addedAt: Date.now(), needsLogin: false });
    settings.activeAccount = uuid;
    return settings;
  },
  account_refresh: async () => {
    await delay(1200);
    const a = activeAccount();
    if (a && params.get("refresh") === "expired") a.needsLogin = true;
    return settings;
  },
  account_bring_progress: async ({ oldUuid, profileId }: { oldUuid: string; profileId: string }) => {
    const a = activeAccount() ?? fail("no_account");
    if (a.needsLogin) fail("auth_expired");
    if (game.phase !== "idle") fail("game_running");
    if (!settings.oldNicks.some((o) => o.uuid === oldUuid)) fail("not_found");
    const plan = params.get("bring");
    const worlds = WORLDS[profileId] ?? [];
    for (const w of worlds) {
      emit("backup://progress", { profileId, world: w.name, current: 50, total: 100 });
      await delay(700);
    }
    if (plan === "partial") return { worlds: 2, skipped: 1 };
    if (plan === "failed") return { worlds: 0, skipped: 3 };
    if (plan === "empty") return { worlds: 0, skipped: 0 };
    if (plan) fail(plan as ApiError["code"]);
    return { worlds: worlds.length, skipped: 0 };
  },
  old_nick_forget: ({ uuid }: { uuid: string }) => {
    settings.oldNicks = settings.oldNicks.filter((o) => o.uuid !== uuid);
    return settings;
  },
  account_ms_cancel: () => msCancel(),
  account_remove: ({ uuid }: { uuid: string }) => {
    settings.accounts = settings.accounts.filter((a) => a.uuid !== uuid);
    if (settings.activeAccount === uuid) settings.activeAccount = settings.accounts[0]?.uuid ?? null;
    return settings;
  },
  account_set_active: ({ uuid }: { uuid: string }) => {
    settings.activeAccount = uuid;
    return settings;
  },
  profiles_list: () => profiles,
  list_game_versions: () => GAME_VERSIONS,
  profile_create: ({ name, base, mcVersion }: { name: string; base?: "phase" | "fabric"; mcVersion?: string | null }) => {
    const version = mcVersion ?? "1.21.1";
    if (!GAME_VERSIONS.some((v) => v.id === version)) fail("invalid_input", "version");
    const id = newId(name);
    profiles.profiles.push(
      mkProfile(id, name, Math.floor(Math.random() * 360), { mcVersion: version, lastPlayedAt: null, playtimeSec: 0, createdAt: Date.now(), core: base !== "fabric" }),
    );
    profiles.activeId = id;
    return profiles;
  },
  profile_set_core: ({ id, enabled }: { id: string; enabled: boolean }) => {
    findProfile(id).core = enabled;
    return profiles;
  },
  profile_set_ram: ({ id, ramMb }: { id: string; ramMb: number | null }) => {
    findProfile(id).ramMb = ramMb === null ? null : Math.min(14_336, Math.max(2048, Math.round(ramMb / 512) * 512));
    return profiles;
  },
  profile_latest_log: ({ id }: { id: string }) => {
    const p = findProfile(id);
    if (!p.lastPlayedAt) return { lines: [], modifiedAt: null } satisfies ProfileLog;
    return {
      lines: [
        "[12:04:11] [main/INFO]: Loading Minecraft 1.21.1 with Fabric Loader 0.16.14",
        "[12:04:12] [main/INFO]: Loading 15 mods: phase-core 0.15.0, sodium 0.6.13, lithium 0.15.1, …",
        "[12:04:15] [Render thread/INFO]: Setting user: Phase_Player",
        "[12:04:16] [Render thread/WARN]: Missing sound for event: minecraft:item.goat_horn.play",
        "[12:04:18] [Render thread/INFO]: [Phase Core] skin.json: скин Phase, плащ Полумесяц",
        "[12:31:40] [Render thread/INFO]: Stopping!",
      ],
      modifiedAt: p.lastPlayedAt,
    } satisfies ProfileLog;
  },
  profile_rename: ({ id, name }: { id: string; name: string }) => {
    findProfile(id).name = name;
    return profiles;
  },
  profile_duplicate: ({ id, name }: { id: string; name: string }) => {
    const src = findProfile(id);
    const nid = `${id}-copy-${profiles.profiles.length + 1}`;
    profiles.profiles.push({ ...clone(src), id: nid, name, createdAt: Date.now(), lastPlayedAt: null, playtimeSec: 0 });
    return profiles;
  },
  profile_delete: ({ id }: { id: string }) => {
    if (profiles.profiles.length <= 1) fail("last_profile");
    if (game.profileId === id && game.phase !== "idle") fail("game_running");
    profiles.profiles = profiles.profiles.filter((p) => p.id !== id);
    if (profiles.activeId === id) profiles.activeId = profiles.profiles[0].id;
    return profiles;
  },
  profile_set_active: ({ id }: { id: string }) => {
    findProfile(id);
    profiles.activeId = id;
    return profiles;
  },
  profile_set_preset: ({ id, preset }: { id: string; preset: Profile["fpsPreset"] }) => {
    findProfile(id).fpsPreset = preset;
    return profiles;
  },
  profile_set_companion: ({ id, enabled }: { id: string; enabled: boolean }) => {
    findProfile(id).companion = enabled;
    return profiles;
  },
  profile_overview: ({ id }: { id: string }) => {
    const p = findProfile(id);
    const c = contentOf(id);
    return { profileId: id, mods: c.mod.length, resourcepacks: c.resourcepack.length, shaders: c.shader.length, ramMb: p.ramMb ?? settings.ramMb, sizeBytes: 418_000_000, core: coreFor(p), phaseMod: MOD_VERSIONS.includes(p.mcVersion), quickPlay: quickPlayIn(id) };
  },
  playtime_get: () => playtime,
  open_folder: () => undefined,
  profile_configs: ({ profileId }: { profileId: string }) => configInfos(profileId),
  config_copy: ({ fromProfileId, id, toProfileId }: { fromProfileId: string; id: string; toProfileId: string }) => {
    const src = (CONFIGS[fromProfileId] ?? []).find((c) => c.id === id) ?? fail("not_found");
    const list = (CONFIGS[toProfileId] ??= []);
    if (list.length >= 100) bad("limit");
    list.push({ id: configId(toProfileId, src.id), obj: clone(src.obj) });
    return configInfos(toProfileId);
  },
  config_delete: ({ profileId, id }: { profileId: string; id: string }) => {
    CONFIGS[profileId] = (CONFIGS[profileId] ?? []).filter((c) => c.id !== id);
    return configInfos(profileId);
  },
  friends_get: () => friends,
  friends_add: ({ name }: { name: string }) => {
    const n = name.trim();
    if (!NICK.test(n)) fail("invalid_nick");
    if (friends.friends.some((f) => f.name.toLowerCase() === n.toLowerCase())) return friends;
    if (friends.friends.length >= 200) bad("limit");
    friends.friends.push({ name: n, uuid: null });
    friends.updatedAt = Math.max(Date.now(), friends.updatedAt + 1);
    return friends;
  },
  friends_remove: ({ name }: { name: string }) => {
    const before = friends.friends.length;
    friends.friends = friends.friends.filter((f) => f.name.toLowerCase() !== name.trim().toLowerCase());
    if (friends.friends.length !== before) friends.updatedAt = Math.max(Date.now(), friends.updatedAt + 1);
    return friends;
  },
  profile_sounds: ({ profileId }: { profileId: string }) => soundsOf(profileId),
  sound_add: ({ profileId }: { profileId: string; kind: SoundKind; path: string }) => soundsOf(profileId),
  sound_remove: ({ profileId, kind, name }: { profileId: string; kind: SoundKind; name: string }) => {
    const s = soundsOf(profileId);
    s[kind] = s[kind].filter((f) => f.name !== name);
    return s;
  },
  bring_sources: async ({ folder }: { folder: string | null }) => {
    await new Promise((r) => setTimeout(r, 500));
    const world = (name: string, version: string, hours: number, sizeBytes: number, newer = false) => ({ folder: name, name, version, lastPlayed: now - hours * H, sizeBytes, icon: null, newer });
    if (folder) return [{ id: `folder:${folder}`, kind: "folder", name: folder, origin: null, worlds: [world("Замок у реки", "1.20.4", 300, 84_000_000)], servers: 0 }];
    if (params.has("nosources")) return [];
    return [
      { id: "official", kind: "official", name: "", origin: null, worlds: [world("Выживание с друзьями", "1.21.1", 5, 412_000_000), world("Новый мир", "26.4.1", 30, 61_000_000, true), world("Креатив", "1.20.1", 900, 128_000_000)], servers: 6 },
      { id: "a0:Launcher/Vanilla", kind: "launcher", name: "Vanilla", origin: "Launcher", worlds: [], servers: 2 },
    ];
  },
  bring_copy: async ({ profileId, worlds, servers }: { profileId: string; worlds: string[]; servers: boolean }) => {
    for (let i = 0; i <= 10; i++) {
      emit("install://progress", { profileId, stage: "bring", current: i, total: 10, detail: worlds[0] ?? null });
      await new Promise((r) => setTimeout(r, 180));
    }
    const ok = worlds.filter((w) => w !== "Креатив");
    WORLDS[profileId] = [...ok.map<WorldInfo>((w) => ({ folder: w, name: w, lastPlayed: now - 5 * H, gameMode: 0, hardcore: false, day: 40, version: "1.21.1", icon: null })), ...(WORLDS[profileId] ?? [])];
    return { worlds: worlds.map((w) => ({ folder: w, target: ok.includes(w) ? w : null, error: ok.includes(w) ? null : "locked" })), serversAdded: servers ? 4 : 0 };
  },
  shortcut_create: ({ name }: { name: string }) => ({ fileName: `${name}.lnk` }),
  // ?intent: первый ярлык запускает игру, второй открыт уже во время неё
  launch_intent: () => {
    if (!params.has("intent") || ++intents > 2) return null;
    if (intents === 1) setTimeout(() => emit("launch://intent", null), 8000);
    return { profileId: "default", quick: null };
  },
  screenshot_delete: ({ profileId, file }: { profileId: string; file: string }) => {
    SHOTS[profileId] = (SHOTS[profileId] ?? []).filter((s) => s.file !== file);
  },
  screenshot_reveal: () => undefined,
  profile_clips: ({ profileId, limit }: { profileId: string; limit: number }) => (CLIPS[profileId] ?? []).slice(0, limit),
  clip_delete: ({ profileId, file }: { profileId: string; file: string }) => {
    CLIPS[profileId] = (CLIPS[profileId] ?? []).filter((c) => c.file !== file);
  },
  clip_reveal: () => undefined,
  clip_save_vertical: async (data: Uint8Array) => {
    (window as unknown as { __vertical?: Uint8Array }).__vertical = data;
    return "2026-12-28_21.10.05-vertical.mp4";
  },
  drop_inspect: ({ paths }: { profileId: string; paths: string[] }) => paths.map(dropItem),
  drop_install: ({ profileId, paths }: { profileId: string; paths: string[] }): DropResult => ({
    items: paths.map((path) => {
      const { kind, name, title, version, error } = dropItem(path);
      const no = (e: DropError) => ({ path, kind, target: null, error: e });
      if (error) return no(error);
      if (kind === "modpack" || kind === "skin" || kind === "unknown") return no("unsupported");
      if (kind !== "world") {
        const list = contentOf(profileId)[kind];
        if (list.some((i) => i.fileName === name)) return no("same");
        list.push({ fileName: name, name: title ?? name, version, enabled: true, managed: false, projectId: null, iconUrl: null, sizeBytes: 250_000, pinned: false });
      }
      return { path, kind, target: name, error: null };
    }),
  }),
  content_set_pinned: ({ profileId, fileName, pinned }: { profileId: string; fileName: string; pinned: boolean }) => {
    const list = contentOf(profileId).mod;
    const item = list.find((m) => m.fileName === fileName);
    if (item) item.pinned = pinned;
    return clone(list);
  },
  profile_worlds: ({ profileId }: { profileId: string }) => WORLDS[profileId] ?? [],
  world_backups: ({ profileId }: { profileId: string }) => BACKUPS[profileId] ?? [],
  world_backup_create: ({ profileId, world }: { profileId: string; world: string }) => addBackup(profileId, world, "manual"),
  world_backup_restore: ({ profileId, world }: { profileId: string; world: string }) => addBackup(profileId, world, "restore"),
  world_backup_delete: ({ profileId, world, id }: { profileId: string; world: string; id: string }) =>
    (BACKUPS[profileId] = (BACKUPS[profileId] ?? []).filter((b) => b.world !== world || b.id !== id)),
  world_copy: async ({ profileId, world, to }: { profileId: string; world: string; to: string }) => {
    const from = (WORLDS[profileId] ?? []).find((w) => w.folder === world) ?? fail("not_found");
    for (let i = 1; i <= 10; i++) {
      await new Promise((r) => setTimeout(r, 120));
      emit("backup://progress", { profileId, world, current: i, total: 10 });
    }
    const all = (WORLDS[to] ??= []);
    const free = (v: string, taken: (x: string) => boolean) => (taken(v) ? [2, 3, 4, 5, 6, 7, 8, 9].map((n) => `${v} (${n})`).find((x) => !taken(x))! : v);
    const folder = free(world, (x) => all.some((w) => w.folder === x));
    const at = profileId === to ? all.indexOf(from) + 1 : 0;
    all.splice(at, 0, { ...from, folder, name: free(from.name, (x) => all.some((w) => w.name === x)) });
    return folder;
  },
  world_rename: ({ profileId, world, name }: { profileId: string; world: string; name: string }) => {
    (WORLDS[profileId].find((w) => w.folder === world) ?? fail("not_found")).name = name;
    return WORLDS[profileId];
  },
  world_export: async ({ profileId, world }: { profileId: string; world: string; path: string }) => {
    for (let i = 1; i <= 10; i++) {
      await new Promise((r) => setTimeout(r, 120));
      emit("backup://progress", { profileId, world, current: i, total: 10 });
    }
  },
  world_delete: ({ profileId, world }: { profileId: string; world: string }) => (WORLDS[profileId] = WORLDS[profileId].filter((w) => w.folder !== world)),
  profile_servers: ({ profileId }: { profileId: string }) => serversOf(profileId),
  server_add: ({ profileId, name, address }: { profileId: string; name: string; address: string }) => {
    (SERVERS[profileId] ??= []).push({ name: name || address, address, lastJoinedAt: null });
    return serversOf(profileId);
  },
  server_update: ({ profileId, index, name, address }: { profileId: string; index: number; was: string; name: string; address: string }) => {
    SERVERS[profileId][index] = { ...SERVERS[profileId][index], name: name || address, address };
    return serversOf(profileId);
  },
  server_remove: ({ profileId, index }: { profileId: string; index: number; was: string }) => {
    SERVERS[profileId].splice(index, 1);
    return serversOf(profileId);
  },
  server_move: ({ profileId, index, to }: { profileId: string; index: number; was: string; to: number }) => {
    SERVERS[profileId].splice(to, 0, ...SERVERS[profileId].splice(index, 1));
    return serversOf(profileId);
  },
  server_status: async ({ address }: { profileId: string; address: string }) => {
    await new Promise((r) => setTimeout(r, 400));
    return address === "home.lan"
      ? { online: false, players: null, maxPlayers: null, pingMs: null }
      : { online: true, players: 3, maxPlayers: 20, pingMs: 24 };
  },
  continue_list: ({ profileId }: { profileId: string }) => continueOf(profileId),
  profile_screenshots: ({ profileId, limit }: { profileId: string; limit: number }) => (SHOTS[profileId] ?? []).slice(0, limit),
  // В предпросмотре число снимков можно ограничить: localStorage `phase.mock.shots` = 0, 1, 2…
  backdrop_screenshots: ({ limit }: { limit: number }) =>
    Object.values(SHOTS)
      .flat()
      .sort((a, b) => b.takenAt - a.takenAt)
      .slice(0, Math.min(limit, Number(localStorage.getItem("phase.mock.shots") ?? limit))),
  screenshot_image: ({ file, maxWidth }: { profileId: string; file: string; maxWidth: number | null }) => paintShot(file, maxWidth),
  profile_crash: ({ profileId }: { profileId: string }) => {
    if (!game.lastCrashed || game.lastProfileId !== profileId) return null;
    const mod = contentOf(profileId).mod.find((m) => m.name === "Xaero's Minimap" || m.name === "AppleSkin");
    return {
      profileId,
      reportFile: "crash-2026-12-02_21.14.07-client.txt",
      reportPath: null,
      createdAt: now - 40 * 60_000,
      description: "Unexpected error",
      suspects: mod ? [{ id: "appleskin", name: mod.name, file: mod.fileName, enabled: mod.enabled }] : [],
      requirement: "Mod 'AppleSkin' (appleskin) 3.0.6 requires version 0.116.7 or later of fabric-api",
    } satisfies CrashInfo;
  },
  content_update: ({ profileId, file }: { profileId: string; file: string }) => {
    const list = UPDATES[profileId] ?? [];
    const u = list.find((x) => x.file === file) ?? fail("not_found");
    UPDATES[profileId] = list.filter((x) => x !== u);
    const item = contentOf(profileId).mod.find((m) => m.fileName === file);
    if (item) {
      item.version = u.newVersion;
      item.fileName = file.replace(u.currentVersion ?? "", u.newVersion);
    }
    return contentOf(profileId).mod;
  },
  skin_set_mascot: ({ mascot }: { mascot: Mascot }) => {
    skins.mascot = mascot;
    return skins;
  },
  content_list: ({ profileId, kind }: { profileId: string; kind: ContentKind }) => contentOf(profileId)[kind],
  content_set_enabled: ({ profileId, kind, fileName, enabled }: { profileId: string; kind: ContentKind; fileName: string; enabled: boolean }) => {
    const list = contentOf(profileId)[kind];
    const item = list.find((i) => i.fileName === fileName) ?? fail("not_found");
    item.enabled = enabled;
    item.fileName = enabled ? item.fileName.replace(/\.disabled$/, "") : `${item.fileName}.disabled`;
    return list;
  },
  content_delete: ({ profileId, kind, fileName }: { profileId: string; kind: ContentKind; fileName: string }) => {
    const c = contentOf(profileId);
    c[kind] = c[kind].filter((i) => i.fileName !== fileName);
    return c[kind];
  },
  mod_groups: ({ profileId }: { profileId: string }) => groupsOf(profileId),
  mod_group_save: ({ profileId, id, name, files }: { profileId: string; id: string | null; name: string; files: string[] }) => {
    const title = name.trim();
    if (!title || [...title].length > 32 || /\p{Cc}/u.test(title)) fail("invalid_input", "Название набора — от 1 до 32 символов");
    const list = (GROUPS[profileId] ??= []);
    if (list.some((g) => g.id !== id && g.name.toLowerCase() === title.toLowerCase())) fail("invalid_input", "Набор с таким названием уже есть");
    const mods = files.map((file): GroupMember => {
      const item = contentOf(profileId).mod.find((i) => i.fileName === file) ?? fail("not_found", `Мода ${file} нет в папке mods`);
      if (item.managed) fail("invalid_input", `Модом «${item.name}» управляет лаунчер, добавить его в набор нельзя`);
      return { projectId: item.projectId, file: baseName(file) };
    });
    if (!mods.length) fail("invalid_input", "Выбери хотя бы один мод");
    if (mods.length > 256) fail("invalid_input", "В наборе не больше 256 модов");
    if (id === null) {
      if (list.length >= 32) fail("invalid_input", "Наборов может быть не больше 32");
      list.push({ id: `g${++groupIds}`, name: title, mods });
    } else {
      Object.assign(findGroup(profileId, id), { name: title, mods });
    }
    return groupsOf(profileId);
  },
  mod_group_delete: ({ profileId, id }: { profileId: string; id: string }) => {
    findGroup(profileId, id);
    GROUPS[profileId] = GROUPS[profileId].filter((g) => g.id !== id);
    return groupsOf(profileId);
  },
  mod_group_set_enabled: ({ profileId, id, enabled }: { profileId: string; id: string; enabled: boolean }) => {
    const group = findGroup(profileId, id);
    if (game.profileId === profileId && game.phase !== "idle") fail("game_running", "Сначала закройте игру");
    if (culprit) fail("busy", "Сначала закончи поиск виновного мода");
    for (const item of groupFiles(profileId, group).items) {
      item.enabled = enabled;
      item.fileName = enabled ? baseName(item.fileName) : `${baseName(item.fileName)}.disabled`;
    }
    return { items: contentOf(profileId).mod, groups: groupsOf(profileId) };
  },
  core_status: ({ profileId }: { profileId: string }) => coreFor(findProfile(profileId)),
  skins_list: () => skins,
  skin_add_nick: ({ nick }: { nick: string }) => {
    if (!NICK.test(nick)) fail("invalid_nick");
    const id = `n-${nick.toLowerCase()}`;
    if (!skins.skins.some((s) => s.id === id)) skins.skins.push({ id, name: nick, source: "mojang", nick, slim: false, addedAt: Date.now() });
    skins.activeId = id;
    return skins;
  },
  skin_import: () => skins,
  skin_set_active: ({ id }: { id: string }) => {
    skins.activeId = id;
    return skins;
  },
  skin_set_model: ({ id, slim }: { id: string; slim: boolean }) => {
    const s = skins.skins.find((x) => x.id === id) ?? fail("not_found");
    s.slim = slim;
    return skins;
  },
  skin_rename: ({ id, name }: { id: string; name: string }) => {
    (skins.skins.find((x) => x.id === id) ?? fail("not_found")).name = name;
    return skins;
  },
  skin_delete: ({ id }: { id: string }) => {
    skins.skins = skins.skins.filter((s) => s.id !== id || s.source === "builtin");
    if (skins.activeId === id) skins.activeId = "phase-default";
    return skins;
  },
  skin_texture: () => defaultSkin,
  capes_list: () => capes,
  cape_import: () => capes,
  cape_set_active: ({ id }: { id: string | null }) => {
    capes.activeId = id;
    return capes;
  },
  cape_delete: ({ id }: { id: string }) => {
    capes.capes = capes.capes.filter((c) => c.id !== id || c.kind === "builtin");
    if (capes.activeId === id) capes.activeId = null;
    return capes;
  },
  cape_texture: () => "",
  system_info: () => handlers.app_bootstrap({} as never) && (handlers.app_bootstrap({} as never) as Bootstrap).system,
  cache_info: () => ({ bytes: 46_700_000 }),
  cache_clear: () => ({ bytes: 0 }),
  game_play: ({ profileId, quick, anyway }: { profileId: string; quick: QuickPlay | null; anyway?: boolean }) => {
    if (game.phase !== "idle") fail("busy");
    const account = activeAccount() ?? fail("no_account");
    if (account.needsLogin) fail("auth_expired");
    const refused = params.get("play") as ApiError["code"] | null;
    if (refused) {
      if (refused === "auth_expired") account.needsLogin = true;
      fail(refused);
    }
    if (modProblems.length && !anyway) fail("mods_broken", `Fabric не запустит моды: ${modProblems.map((p) => p.name).join(", ")}`);
    if (quick?.kind === "world" && !(WORLDS[profileId] ?? []).some((w) => w.folder === quick.target)) fail("not_found");
    void runGame(profileId);
    return { quickPlay: quick !== null && quickPlayIn(profileId), withoutNetwork: params.has("nonet") };
  },
  game_stop: () => {
    stopGame(0, false);
    return undefined;
  },
  game_state: () => game,
  game_logs: () => logs,
  lan_status: () =>
    ({
      installed: true,
      running: (params.get("room") ?? "") in ROOMS,
      version: "1.0.5",
      exePath: "C:\\Users\\player\\AppData\\Local\\Programs\\Phase\\Phase.exe",
      companion: { available: true, version: "0.3.1", fileName: "phase-companion-fabric-1.21.1-0.3.1.jar", error: null },
      checkedAt: Date.now(),
    }) satisfies LanStatus,
  lan_launch: () => ({ ...(handlers.lan_status({} as never) as LanStatus), running: true }),
  // ?room=host|wait|pending|closed|guest|lost|oldguest — комната Phase LAN в превью.
  lan_session: () => ROOMS[params.get("room") ?? ""] ?? null,
  lan_join: ({ invite }: { invite: string }) => {
    if (!/[2-9A-Z]{3}-?[2-9A-Z]{3}$/i.test(invite)) fail("invalid_input");
  },
  minecraft_site_open: () => window.open("https://www.minecraft.net", "_blank", "noopener"),
  support_open: () => window.open(`https://core.phase.yeskendir.com/${settings.language === "en" ? "en/" : ""}support/`, "_blank", "noopener"),
  lan_open_site: () => window.open("https://phase.yeskendir.com", "_blank", "noopener"),
};

export async function mockInvoke<T>(cmd: string, args: Record<string, unknown> = {}): Promise<T> {
  await delay(cmd === "catalog_search" ? 0 : 90);
  if (cmd === "catalog_search") return clone(await modrinthSearch(args.query as CatalogQuery, args.profileId as string | null, args.mcVersion as string | null)) as T;
  if (cmd === "config_import_code") return clone(await importCode(args.profileId as string, args.code as string)) as T;
  if (cmd === "config_export_code") return (await exportCode(args.profileId as string, args.id as string)) as T;
  if (cmd === "content_updates") {
    await delay(900);
    return clone(UPDATES[args.profileId as string] ?? []) as T;
  }
  if (cmd === "catalog_install") {
    const { profileId, projectId, kind } = args as { profileId: string; projectId: string; kind: ContentKind };
    for (let i = 1; i <= 5; i++) {
      await delay(180);
      emit("content://progress", { profileId, projectId, stage: i < 5 ? "download" : "done", current: i, total: 5, message: null });
    }
    const list = contentOf(profileId)[kind];
    list.push({ fileName: `${projectId}.jar`, name: projectId, version: "latest", enabled: true, managed: false, projectId, iconUrl: null, sizeBytes: 250_000, pinned: false });
    return clone(list) as T;
  }
  const h = handlers[cmd];
  if (!h) return fail("unknown", `mock: ${cmd}`);
  return clone(await h(args as never)) as T;
}
