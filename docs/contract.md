# Контракт Phase Core v0.4

Единственный источник правды для трёх частей:
- фронтенд лаунчера — `launcher/src/`;
- Rust-бэкенд — `launcher/src-tauri/`;
- мод — `mod/`.

Если что-то нужно поменять, сначала меняется этот файл.

## 1. Файлы лаунчер ↔ мод
Все лежат в `<gameDir>/config/phase-core/`. Кодировка UTF-8. Запись атомарная: временный файл, затем rename.

### `skin.json`
Пишет лаунчер: при смене скина или плаща и перед каждым запуском. Читает мод.
```json
{
  "mode": "mojang",
  "nick": "Notch",
  "filePath": "",
  "slim": false,
  "cachedTexturePath": "C:\\Users\\...\\skins\\ab12cd34.png",
  "capePath": "C:\\Users\\...\\capes\\crescent.png",
  "mascot": "sputnik"
}
```
- `mode`: `"mojang" | "file"`. Источник активного скина; встроенный скин Phase считается `"file"`.
- `nick`: ник, если `mode = mojang`, иначе `""`.
- `filePath`: исходный `.png`, если `mode = file`, иначе `""`.
- `slim`: модель Slim или Classic.
- `cachedTexturePath`: абсолютный путь к PNG 64×64, который загружает мод. Пустая строка — оставить ванильный скин.
- `capePath`: абсолютный путь к PNG плаща (64×32 или кратный размер). Пустая строка — без плаща.
- `mascot` (v0.4): `"none" | "sputnik" | "ember" | "ice"` — маскот у плеча игрока, рисует мод; нет поля или незнакомое значение — `"none"`. Гардероб в игре тоже может его менять.

Мод не доверяет путям: файл должен существовать, быть PNG и иметь допустимый размер (скин 64×64; плащ с соотношением 2:1, ширина от 64 до 512). Иначе мод молча откатывается к ванильному виду.
- Разрешённые папки (после разворота `..`, ссылок и junction): `<appData>/skins/`, `<appData>/capes/` и свои папки мода `<gameDir>/config/phase-core/skins/`, `<gameDir>/config/phase-core/capes/`. `<appData>` мод выводит из раскладки: `<appData>/game` или `<appData>/profiles/<id>`; при другой раскладке доступны только свои папки.
- Гардероб в игре тоже пишет `skin.json` (те же поля, атомарно) и применяет выбор сразу. Встроенный плащ, которого ещё нет в `<appData>/capes/`, мод кладёт в `<gameDir>/config/phase-core/capes/<id>.png`. Библиотеки лаунчера (`library.json`) мод только читает.
- Мод перечитывает `skin.json`, если файл изменился, не чаще раза в 2 с.
- Когда игра закрылась, лаунчер читает `skin.json`: если `cachedTexturePath` указывает на `<appData>/skins/<id>.png` из библиотеки, а `capePath` — на `<appData>/capes/<id>.png` или `<gameDir>/config/phase-core/capes/<id>.png` известного плаща (пустой — без плаща), он делает их активными (вместе с `slim`) и шлёт `wardrobe://changed`. Незнакомые пути пропускаются.
- Перед запуском лаунчер переписывает `skin.json` по своей библиотеке.

### `launcher-sync.json`
Лаунчер пишет перед каждым запуском. Мод читает при старте, а при смене языка или темы акцента в игре перезаписывает только поля `language` и `accent` (остальные поля сохраняются как есть).
```json
{
  "schema": 1,
  "language": "ru",
  "profileId": "default",
  "profileName": "Основной",
  "fpsPreset": "balanced",
  "launcherVersion": "0.5.2",
  "accent": "sun",
  "theme": "dark"
}
```
- `language`: `"ru" | "en"`.
- `accent`: `"sun" | "ice" | "mint" | "coral" | "bone"` — тема акцента «Терминатора» (Солнце `#F2B65A`, Лёд `#9AD1FF`, Мята `#7FE0B5`, Коралл `#FF8A70`, Кость `#EDE9E1`); `theme`: `"dark" | "light"`. Мод применяет их при старте; если полей нет (старый лаунчер) — свой конфиг.
- `fpsPreset`: `"max" | "balanced" | "shaders"`.
- Когда игра закрылась, лаунчер читает `language` и `accent` (v0.4). Если значение изменилось и допустимо, он обновляет свои настройки и шлёт событие `settings://changed`.
- Перед запуском лаунчер ставит в `<gameDir>/options.txt` строку `lang:ru_ru` или `lang:en_us` и `fullscreen:true|false`. Остальные ключи сохраняются.

### `config.json`
Внутренний конфиг мода: модули, их настройки, позиции HUD. Лаунчер его не трогает. С v0.4 (схема 10) список друзей живёт не здесь, а в `friends.json`; поле `activeConfig` — id загруженного конфига из `configs/` или `""` («Свой набор»).

### `configs/<id>.json` (v0.4) — конфиги
Именованные наборы модулей: что включено, настройки, позиции HUD, тема акцента и стиль HUD. Пишет мод (Пульт: «Сохранить как», «Обновить», «Переименовать», «Удалить», «Вставить код») и лаунчер (импорт кода, копия в другой профиль, удаление). Читают оба.
```json
{
  "schema": 1,
  "kind": "phase-config",
  "name": "Вечер PvP",
  "createdAt": 1764790000000,
  "updatedAt": 1764790000000,
  "accent": "ice",
  "hudStyle": "glass",
  "modules": {
    "fps": { "enabled": true, "settings": {}, "hud": { "x": 4, "y": 4, "scale": 1.0, "anchor": "top_left" } }
  }
}
```
- `id` (имя файла без `.json`): `[a-z0-9-]{1,40}`, его выводит пишущий из `name` (`Вечер PvP` → `vecher-pvp`): строка в нижнем регистре, латиница и цифры остаются, кириллица — по таблице транслита ниже, прочие символы → `-`; подряд идущие `-` сливаются, `-` по краям отбрасываются, затем обрезка до 40 и снова без `-` на конце; пусто → `config`; повторы → суффикс `-2`, `-3` (с обрезкой основы, чтобы влезть в 40); id, который вышел бы `phase` или `phase-…`, получает приставку `my-`. Переименование меняет только `name`, id и файл остаются. Пользовательские строки в путь не попадают иначе.
- Таблица транслита (одна для id конфигов и имён звуков): а a, б b, в v, г g, д d, е e, ё e, ж zh, з z, и i, й y, к k, л l, м m, н n, о o, п p, р r, с s, т t, у u, ф f, х kh, ц ts, ч ch, ш sh, щ shch, ъ —, ы y, ь —, э e, ю yu, я ya (ъ и ь пропускаются без `-`).
- `name`: 1–40 символов, без управляющих и невидимых символов формата (направление текста, нулевая ширина, разделители строк). `accent` — как в `launcher-sync.json`; `hudStyle`: `"plate" | "glass" | "line"`.
- `modules`: ключ — id модуля мода; `settings` — значения настроек по их ключам; `hud` — только у HUD-модулей, `anchor` — `top_left | top_center | top_right | center_left | center | center_right | bottom_left | bottom_center | bottom_right`. В конфиг **не попадают** личные данные: пути к файлам, имена своих `.ogg`, ники друзей, привязки клавиш. Мод при загрузке берёт только известные модули и ключи, значения зажимает в границы настроек, остальное игнорирует.
- Встроенные конфиги Phase (бывшие пресеты) собираются в коде мода и только читаются: `phase-pvp`, `phase-survival`, `phase-minimal`, `phase-eclipse`, `phase-full-moon`, `phase-arena`, `phase-vanilla`. Каждый задаёт только свои модули и не трогает остальные. Пользовательский файл с id `phase-…` не создаётся. Старые свои пресеты мод при первом запуске схемы 10 переносит в `configs/`.
- Файл больше 256 КБ, не-объект или `kind ≠ "phase-config"` — пропускается. Не больше 100 конфигов в папке.

**Код обмена:** `PHASE1:` + base64url без `=` от zlib-сжатого (DEFLATE с заголовком zlib) UTF-8 JSON конфига без `createdAt`/`updatedAt`. Код длиннее 16 КБ или распакованный JSON больше 256 КБ — отказ. Проверочный вектор (оба кода обязаны его читать; `name` = «Вечер PvP», один модуль `fps`):
```
PHASE1:eNodTUEKwkAM_IrkvIqCp31FwQfIuk27i9tsaVKxlII37_7Ff9QfmW0gGTIzzMzAPmDnwJ4M3CPVYKEPjnHvMzWxBQPkOlR2_azf31v3taselfLOeyRRJXrUN4z1RaZUrG1yzEp1uR4TMtgZmn4DJHdLqCUyjGiAUSRSW6RlSyieJ9izgWm77F1JPB2O2kc-5EHjJffXhI3AovMHlJdCAw
```

### `friends.json` (v0.4) — друзья
Общий список друзей для всех профилей. Источник правды — `<appData>/friends.json` лаунчера; перед запуском лаунчер пишет его копию в `<gameDir>/config/phase-core/friends.json`. Мод читает при старте и перечитывает при изменении (не чаще раза в 2 с), при добавлении или удалении друга в игре перезаписывает файл. Когда игра закрылась, лаунчер читает файл и, если `updatedAt` новее своего, берёт список себе.
```json
{ "schema": 1, "updatedAt": 1764790000000, "friends": [ { "name": "Alex", "uuid": "…" } ] }
```
- `name`: ник Minecraft `[A-Za-z0-9_]{3,16}`, без повторов (без учёта регистра); `uuid` необязателен. Не больше 200 друзей. Незнакомое — пропускается.
- Мод при первом запуске схемы 10 переносит друзей из `config.json` в `friends.json`: файла нет — создаёт его; файл есть — дописывает недостающих (без учёта регистра) и ставит новый `updatedAt`, чтобы лаунчер забрал их после выхода. Ники короче 3 или длиннее 16 символов не переносятся.

### `sounds/hit/`, `sounds/kill/` (v0.4) — свои звуки удара и победы
Файлы `.ogg` (Vorbis) до 1 МБ, имя `[A-Za-z0-9 _.-]{1,64}.ogg` (расширение в нижнем регистре; основа не начинается и не кончается точкой или пробелом, без `..`, не `con`/`prn`/`aux`/`nul`/`comN`/`lptN`), не больше 32 в каждой папке. Обе стороны проверяют одно и то же правило; ссылки и файлы с другим именем не используются. Мод их только читает. Лаунчер кладёт туда выбранные файлы (копия с проверкой) и удаляет по запросу игрока.

### `saves/<мир>/phase-cover.png` (v0.5) — обложка мира
Не в `config/phase-core/`, а в корне папки мира. Мод пишет её в одиночной игре раз за сессию — тот же кадр, что ваниль берёт для `icon.png` (мир отрисован и догружен, без интерфейса), обрезанный по центру до 16:9: PNG 640x360. Запись вне потока рендера; ошибка записи — только в лог. Обе стороны читают файл, только если это обычный файл (не ссылка), не больше 1 МиБ и с сигнатурой PNG; иначе — ванильный `icon.png` 64x64. Лобби мода показывает обложку обрезанной в свой квадрат, лаунчер читает её только для миров из «Продолжить» (≤ 20, после обрезки списка) и отдаёт data URL в `ContinueItem.cover` (у серверов `null`), рисует без пиксельного режима; `icon` остаётся запасным вариантом. `WorldInfo` обложку не несёт: списки миров бывают до 300.

## 2. Папки лаунчера
`<appData>` — это `app_data_dir` Tauri.
```
<appData>/settings.json            настройки (раздел 3, Settings)
<appData>/profiles.json            профили и активный id
<appData>/runtime/java-21/         Java 21 (Adoptium)
<appData>/libraries|assets|versions  общие для всех профилей
<appData>/game/                    gameDir профиля "default" (совместимость с v0.1)
<appData>/profiles/<id>/           gameDir остальных профилей
<appData>/skins/library.json, <id>.png
<appData>/capes/library.json, <id>.png   (встроенный плащ извлекается сюда при выборе)
<appData>/cache/                   временное (поиск Modrinth, загрузки .part)
<gameDir>/.phase/content.json      что поставлено из Modrinth: projectId, файл, версия, иконка, core
<gameDir>/.phase/play.json         { joins: { "<адрес в нижнем регистре>": мс }, lastOkAt: мс | null } — входы через quickPlay (≤ 100) и последний удачный запуск
<appData>/cache/screenshots/       уменьшенные JPEG-копии скриншотов (очищается cache_clear)
```
- id профиля: `[a-z0-9-]{1,40}`. Его генерирует бэкенд.
- id скина и плаща: `[a-z0-9-]{1,40}`. Пользовательские строки (ники, имена) в пути не попадают.

## 3. Типы (TypeScript — эталон; Rust: `serde(rename_all = "camelCase")`)
```ts
type Language = "ru" | "en";
type FpsPreset = "max" | "balanced" | "shaders";
type GcMode = "g1" | "zgc";
type ContentKind = "mod" | "resourcepack" | "shader";

interface ApiError { code: ErrorCode; message: string }
type ErrorCode =
  | "invalid_nick" | "nick_not_found" | "network" | "io" | "invalid_image"
  | "invalid_input" | "not_found" | "busy" | "last_profile" | "game_running"
  | "java" | "launch" | "unknown";

interface Account { nick: string; uuid: string; addedAt: number }   // uuid — оффлайн UUID v3 с дефисами; addedAt — unix ms
interface WindowSettings { width: number; height: number; fullscreen: boolean }
interface Settings {
  language: Language;                 // по умолчанию "ru"
  accounts: Account[];
  activeAccount: string | null;       // ник
  ramMb: number;                      // по умолчанию 4096
  gc: GcMode;                         // по умолчанию "g1"
  extraJvmArgs: string;               // по умолчанию ""
  window: WindowSettings;             // по умолчанию 1280×720, false
  minimizeOnLaunch: boolean;          // по умолчанию true
  ramReviewed: boolean;               // ramMb уже приведена к безопасному значению или выбрана вручную
}
type SettingsPatch = Partial<Pick<Settings,
  "language" | "ramMb" | "gc" | "extraJvmArgs" | "window" | "minimizeOnLaunch">>;

interface Profile {
  id: string; name: string;
  mcVersion: string;                  // "1.21.1"
  loader: "fabric";
  loaderVersion: string | null;       // фактическая версия Fabric Loader после установки
  fpsPreset: FpsPreset;               // по умолчанию "balanced"
  companion: boolean;                 // ставить Phase Companion
  createdAt: number; lastPlayedAt: number | null; playtimeSec: number;
  gameDir: string;
  hue: number;                        // 0..359, цвет значка
  core: boolean;                      // FPS-ядро Phase; в старом profiles.json — true
  ramMb: number | null;               // своя память профиля; null — settings.ramMb
  pack: PackSource | null;            // модпак, из которого создан профиль
}
interface PackSource { name: string; version: string | null; projectId: string | null }
type ProfileBase = "phase" | "fabric";  // phase → core: true, fabric → core: false
interface ProfilesState { profiles: Profile[]; activeId: string }
interface PackImportResult { profiles: ProfilesState; profileId: string; skipped: string[] }  // skipped — пути файлов без ссылки на cdn.modrinth.com
interface ProfileLog { lines: string[]; modifiedAt: number | null }  // хвост logs/latest.log: ≤ 512 КБ и ≤ 2000 строк

type CoreState = "installed" | "missing" | "disabled" | "unavailable";
interface CoreModStatus { slug: string; name: string; state: CoreState; version: string | null; presetOnly: FpsPreset | null }
interface ProfileOverview {
  profileId: string;
  mods: number; resourcepacks: number; shaders: number;   // включённые и выключенные вместе
  ramMb: number;                      // эффективная: profile.ramMb ?? settings.ramMb, шаг 512 в [2048, maxRamMb]
  sizeBytes: number;
  core: CoreModStatus[];
}

interface InstalledItem {
  fileName: string;                   // имя на диске (с .disabled, если выключен)
  name: string; version: string | null;
  enabled: boolean; managed: boolean; // managed — часть ядра Phase
  projectId: string | null; iconUrl: string | null;
  sizeBytes: number;
}

type CatalogSort = "relevance" | "downloads" | "follows" | "updated" | "newest";
type CatalogKind = ContentKind | "modpack";   // модпак ставится не в профиль, а новым профилем
interface CatalogQuery {
  query: string; kind: CatalogKind; sort: CatalogSort; offset: number; limit: number;  // limit ≤ 40
  category?: string | null;           // слаг категории Modrinth, ^[a-z0-9-]{1,40}$
}
interface CatalogHit {
  projectId: string; slug: string; title: string; author: string; description: string;
  downloads: number; follows: number;
  iconUrl: string | null; galleryUrl: string | null; categories: string[];
  installed: boolean;                 // уже есть в указанном профиле; для модпака — есть профиль с pack.projectId
}
interface CatalogPage { hits: CatalogHit[]; total: number; offset: number; limit: number }

interface SkinEntry { id: string; name: string; source: "mojang" | "file" | "builtin"; nick: string | null; slim: boolean; addedAt: number }
interface SkinLibrary { skins: SkinEntry[]; activeId: string | null; mascot: "none" | "sputnik" | "ember" | "ice" }   // mascot — v0.4
interface CapeEntry { id: string; name: string; kind: "builtin" | "custom"; addedAt: number }
interface CapeLibrary { capes: CapeEntry[]; activeId: string | null }   // null — без плаща

interface SystemInfo {
  appVersion: string; os: string; arch: string;
  totalMemoryMb: number;              // 0 — не удалось определить
  maxRamMb: number;                   // min(total − 2048, 16384), шаг 512, не меньше 2048; при total = 0 — 8192
  recommendedRamMb: [number, number]; // см. раздел 5
  dataDir: string;
  javaVersion: string | null;
}

type GamePhase = "idle" | "preparing" | "running";
interface GameState { phase: GamePhase; profileId: string | null; pid: number | null; startedAt: number | null; lastExitCode: number | null;
  lastCrashed: boolean; lastProfileId: string | null }   // прошлый запуск упал (код ≠ 0 без «Стоп»), и чей он

// Settings (v0.4) дополнительно: theme: "dark" | "light"; accent: "sun" | "ice" | "mint" | "coral" | "bone"; backdrop: "screenshots" | "moon"
interface WorldInfo { folder: string; name: string; lastPlayed: number; gameMode: 0 | 1 | 2 | 3; hardcore: boolean; day: number; version: string | null; icon: string | null }
interface ServerInfo { name: string; address: string; icon: string | null; lastJoinedAt: number | null; quickPlay: boolean }
interface ContinueItem { kind: "world" | "server"; target: string; name: string; icon: string | null; cover: string | null; lastPlayedAt: number | null;
  gameMode: number | null; hardcore: boolean | null; day: number | null; version: string | null; address: string | null }
interface QuickPlay { kind: "world" | "server"; target: string }
interface ScreenshotInfo { profileId: string; file: string; takenAt: number; width: number; height: number; sizeBytes: number }
interface CrashInfo { profileId: string; reportFile: string | null; reportPath: string | null; createdAt: number; description: string | null;
  suspects: { id: string; name: string | null; file: string | null; enabled: boolean }[]; requirement: string | null }
interface UpdateItem { file: string; projectId: string; name: string; iconUrl: string | null; currentVersion: string | null; newVersion: string; versionId: string }

// v0.4: конфиги, друзья, звуки
interface ConfigInfo {
  id: string; name: string; builtIn: false;          // встроенные конфиги живут в моде, лаунчер их не перечисляет
  updatedAt: number | null; accent: Accent | null; hudStyle: "plate" | "glass" | "line" | null;
  enabledModules: number;                             // сколько модулей включено
}
interface Friend { name: string; uuid: string | null }
interface FriendList { friends: Friend[]; updatedAt: number }
interface SoundFile { name: string; bytes: number }
interface ProfileSounds { hit: SoundFile[]; kill: SoundFile[] }

interface LanStatus {
  installed: boolean; running: boolean;
  version: string | null; exePath: string | null;
  companion: CompanionStatus;
  checkedAt: number;
}
interface CompanionStatus { available: boolean; version: string | null; fileName: string | null; error: string | null }  // есть ли сборка для fabric 1.21.1

interface CacheInfo { bytes: number }
interface Bootstrap { settings: Settings; profiles: ProfilesState; skins: SkinLibrary; capes: CapeLibrary; system: SystemInfo; game: GameState }
```

## 4. Команды Tauri
Аргументы в JS пишутся в camelCase, Tauri сам переводит их в snake_case. Каждая команда возвращает `Result<T, ApiError>`.

| Команда | Аргументы | Ответ | Заметки |
|---|---|---|---|
| `app_bootstrap` | — | `Bootstrap` | первый рендер; при первом запуске создаёт профиль `default` («Основной» / «Main» по языку настроек) и библиотеку скинов со встроенным `phase-default` (активен). Профиль `default` со старым именем ровно «Phase Core» переименовывается так же |
| `settings_update` | `patch: SettingsPatch` | `Settings` | `ramMb`: округление к шагу 512 в `[2048, maxRamMb]`; `window`: 640..7680 × 480..4320; `extraJvmArgs`: ≤ 1000 символов, без переводов строк, без `-Xmx`/`-Xms`, иначе `invalid_input` |
| `account_add` | `nick` | `Settings` | `invalid_nick`; дубликат без учёта регистра — `invalid_input`; первый аккаунт становится активным |
| `account_remove` | `nick` | `Settings` | при удалении активного активным становится первый оставшийся или `null` |
| `account_set_active` | `nick` | `Settings` | `not_found` |
| `profiles_list` | — | `ProfilesState` | |
| `profile_create` | `name, base?: ProfileBase` | `ProfilesState` | имя 1..32 символа после trim; `base` по умолчанию `phase`; новый профиль становится активным |
| `profile_import_mrpack` | `path, name?: string \| null` | `PackImportResult` | `.mrpack` Modrinth для 1.21.1 + Fabric, см. раздел 5; новый профиль активный, `core: false`; события `pack://progress` |
| `profile_rename` | `id, name` | `ProfilesState` | |
| `profile_duplicate` | `id, name` | `ProfilesState` | копирует `config/`, `mods/`, `resourcepacks/`, `shaderpacks/`, `options.txt`, `.phase/` |
| `profile_delete` | `id` | `ProfilesState` | `last_profile`; `game_running`, если он запущен; папку удаляет только внутри `<appData>` |
| `profile_set_active` | `id` | `ProfilesState` | |
| `profile_set_preset` | `id, preset` | `ProfilesState` | применится при следующем запуске |
| `profile_set_companion` | `id, enabled` | `ProfilesState` | |
| `profile_set_core` | `id, enabled` | `ProfilesState` | применится при следующем запуске |
| `profile_set_ram` | `id, ramMb: number \| null` | `ProfilesState` | `null` — общая память; число — шаг 512 в `[2048, maxRamMb]` |
| `profile_latest_log` | `id` | `ProfileLog` | без файла — пустой список |
| `profile_overview` | `id` | `ProfileOverview` | без сети |
| `open_folder` | `target: "game" \| "mods" \| "resourcepacks" \| "shaderpacks" \| "logs" \| "data" \| "sounds" \| "screenshots", profileId: string \| null` | — | открывает в проводнике, создаёт папку при необходимости; `sounds` — `<gameDir>/config/phase-core/sounds` (создаёт `hit` и `kill`); `screenshots` — `<gameDir>/screenshots` (v0.5, плашка фона на «Играть») |
| `content_list` | `profileId, kind` | `InstalledItem[]` | сортировка: ядро, потом по имени |
| `content_set_enabled` | `profileId, kind, fileName, enabled` | `InstalledItem[]` | суффикс `.disabled`; имя файла проверяется: без `/ \ ..` |
| `content_delete` | `profileId, kind, fileName` | `InstalledItem[]` | удаляет файл или папку пака из профиля |
| `catalog_search` | `query: CatalogQuery, profileId` | `CatalogPage` | Modrinth `/v2/search`, фасеты из раздела 5; плохая `category` — `invalid_input` |
| `catalog_install` | `profileId, projectId, kind` | `InstalledItem[]` | версия под 1.21.1 (release → beta → alpha), обязательные зависимости модов, проверка хэша, события `content://progress` |
| `catalog_install_modpack` | `projectId, name?: string \| null` | `PackImportResult` | последняя версия под 1.21.1 + fabric, primary `.mrpack` только с `https://cdn.modrinth.com/`, проверка хэша, затем импорт как `profile_import_mrpack`; `pack.projectId = projectId`, `pack.version` — номер версии; `not_found`, если подходящей версии нет |
| `core_status` | `profileId` | `CoreModStatus[]` | без сети |
| `skins_list` | — | `SkinLibrary` | |
| `skin_add_nick` | `nick` | `SkinLibrary` | Mojang API + кэш; `invalid_nick`, `nick_not_found`, `network`; новый скин становится активным |
| `skin_import` | `path, slim` | `SkinLibrary` | PNG 64×64 или 64×32 (сконвертировать в 64×64); `invalid_image`; новый становится активным |
| `skin_set_active` | `id` | `SkinLibrary` | переписывает `skin.json` активного профиля |
| `skin_set_model` | `id, slim` | `SkinLibrary` | |
| `skin_set_mascot` | `mascot` | `SkinLibrary` | `"none" \| "sputnik" \| "ember" \| "ice"`; пишет поле `mascot` в `skin.json` активного профиля; другое значение — `invalid_input` |
| `skin_rename` | `id, name` | `SkinLibrary` | 1..32 символа |
| `skin_delete` | `id` | `SkinLibrary` | `builtin` удалить нельзя (`invalid_input`); если удалён активный — активным становится `phase-default` |
| `skin_texture` | `id` | `string` | `data:image/png;base64,...` |
| `capes_list` | — | `CapeLibrary` | встроенные: `new-moon`, `crescent`, `full-moon`, `eclipse` (PNG в `launcher/src/assets/capes/`, в Rust — `include_bytes!("../../src/assets/capes/<id>.png")`); встроенный скин `phase-default` — `launcher/src/assets/skins/phase-default.png` |
| `cape_import` | `path` | `CapeLibrary` | PNG 2:1, ширина 64..512; `invalid_image`; новый становится активным |
| `cape_set_active` | `id: string \| null` | `CapeLibrary` | переписывает `skin.json` активного профиля |
| `cape_delete` | `id` | `CapeLibrary` | только `custom` |
| `cape_texture` | `id` | `string` | data URL |
| `system_info` | — | `SystemInfo` | |
| `cache_info` / `cache_clear` | — | `CacheInfo` | чистит только `<appData>/cache` и кэш поиска |
| `game_play` | `profileId, quick?: QuickPlay` | — | `busy`, если уже `preparing`/`running`; весь конвейер раздела 5; возвращается после старта процесса. `quick` — сразу в мир (`--quickPlaySingleplayer <папка>`, папка должна быть в `saves`, иначе `not_found`) или на сервер (`--quickPlayMultiplayer <host[:port]>`, только `[A-Za-z0-9.-]`, порт 1–65535, ≤ 255 символов, иначе `invalid_input`); вход на сервер пишется в `.phase/play.json` |
| `profile_worlds` | `profileId` | `WorldInfo[]` | `saves/*/level.dat` (gzip NBT), по `lastPlayed` убыв.; битые миры пропускаются |
| `profile_servers` | `profileId` | `ServerInfo[]` | `servers.dat` (NBT), порядок файла; `quickPlay: false` — адрес не годится для быстрого входа |
| `continue_list` | `profileId` | `ContinueItem[]` | ≤ 20, миры и серверы по времени, серверы без времени — после |
| `profile_screenshots` | `profileId, limit` | `ScreenshotInfo[]` | новые первыми, `limit` 1..200 |
| `backdrop_screenshots` | `limit` | `ScreenshotInfo[]` | по всем профилям |
| `screenshot_image` | `profileId, file, maxWidth?` | `string` | `data:image/jpeg;base64,…`, ширина по умолчанию 1600 (160..3840, без увеличения), кэш в `<appData>/cache/screenshots/` |
| `profile_crash` | `profileId` | `CrashInfo \| null` | последний `crash-reports/*.txt` новее последнего удачного запуска или `Incompatible mods found!` из `logs/latest.log`; подозреваемый отключается `content_set_enabled` с `fileName = suspect.file` (обратимо) |
| `content_updates` | `profileId` | `UpdateItem[]` | Modrinth `POST /v2/version_files/update` по sha1 (fabric, 1.21.1), таймаут 30 с, `network`. Моды ядра (`core: true`) в список не попадают: их обновляет sync ядра при запуске |
| `content_update` | `profileId, file` | `InstalledItem[]` | скачивание с проверкой sha512/sha1, атомарная замена; новая версия включённого мода сверяется с `depends`/`breaks` в `fabric.mod.json` включённых модов папки, при конфликте файл не меняется и приходит `invalid_input` с причиной; `game_running`, `not_found`, `invalid_input`, `network` |
| `profile_configs` | `profileId` | `ConfigInfo[]` | файлы `<gameDir>/config/phase-core/configs/*.json` по разделу 1, по `updatedAt` (новые сверху); битые пропускаются |
| `config_import_code` | `profileId, code` | `ConfigInfo[]` | декодирует `PHASE1:` (раздел 1), проверяет размер, форму и `kind`, выводит id из `name` (кириллица транслитерируется; `phase` и `phase-…` получают префикс `my-`), пишет файл атомарно; `invalid_input` с текстом `<причина>: …`, причины: `empty`, `prefix`, `too_long`, `corrupt`, `too_big`, `not_config`, `bad_name`, `limit` |
| `config_export_code` | `profileId, id` | `string` | код `PHASE1:` без `createdAt`/`updatedAt`; `not_found` |
| `config_copy` | `fromProfileId, id, toProfileId` | `ConfigInfo[]` | конфиги профиля-получателя; совпадение id — суффикс `-2`… |
| `config_delete` | `profileId, id` | `ConfigInfo[]` | удаляет один файл конфига (подтверждение — во фронтенде); id проверяется по `[a-z0-9-]{1,40}` |
| `friends_get` | — | `FriendList` | `<appData>/friends.json`; нет файла — пустой список |
| `friends_add` | `name` | `FriendList` | ник `[A-Za-z0-9_]{3,16}`, повтор — без изменений; больше 200 — `invalid_input` |
| `friends_remove` | `name` | `FriendList` | без учёта регистра |
| `profile_sounds` | `profileId` | `ProfileSounds` | `.ogg` из `sounds/hit` и `sounds/kill` профиля |
| `sound_add` | `profileId, kind: "hit" \| "kill", path` | `ProfileSounds` | копирует выбранный `.ogg`: сигнатура `OggS` и пакет `\x01vorbis`, ≤ 1 МБ, ≤ 32 файлов; имя по разделу 1 (кириллица транслитерируется, недопустимое → `_`, совпадение — суффикс); `invalid_input` с причиной `not_ogg`, `not_vorbis`, `too_big`, `limit`, `unreadable` |
| `sound_remove` | `profileId, kind, name` | `ProfileSounds` | имя проверяется, только внутри папки |
| `game_stop` | — | — | завершает процесс игры |
| `game_state` | — | `GameState` | |
| `game_logs` | — | `string[]` | последние ≤ 2000 строк текущего или последнего запуска |
| `lan_status` | — | `LanStatus` | без сетевых запросов, кроме проверки манифеста Companion (кэш 10 мин, таймаут 8 с) |
| `lan_launch` | — | `LanStatus` | запускает `Phase.exe` отдельно от лаунчера |
| `lan_open_site` | — | — | `https://phase.yeskendir.com` в браузере по умолчанию |

### События
| Событие | Данные |
|---|---|
| `install://progress` | `{ profileId, stage, current, total, detail: string \| null }`; `stage`: `java`, `version`, `libraries`, `assets`, `fabric`, `mods`, `configs`, `skin`, `launch`. Профиль Fabric загружается на этапе `version` (библиотеки зависят от него), этап `fabric` приходит одной отметкой с версией загрузчика в `detail`. Предупреждения запуска (недоступный мод ядра, Companion, скин) пишутся строками `[Phase Core] …` в `game://log` |
| `content://progress` | `{ profileId, projectId, stage: "resolve" \| "download" \| "done" \| "error", current, total, message: string \| null }` |
| `game://state` | `GameState` — при каждой смене |
| `game://log` | `{ entries: { line: string; stream: "out" \| "err"; ts: number }[] }` — пачками не чаще раза в 150 мс |
| `game://exit` | `{ profileId, code: number \| null, crashed: boolean }`; `crashed` — код ≠ 0 и игру не остановили кнопкой |
| `settings://changed` | `Settings` |
| `pack://progress` | `{ stage: "read" \| "download" \| "overrides" \| "done", current, total, detail: string \| null }`: `read` 0/1 → 1/1 (detail — имя модпака), `download` — файлы (detail — путь), `overrides` — записи архива, `done` 1/1 |
| `wardrobe://changed` | `{ skins: SkinLibrary, capes: CapeLibrary }` — выбор из игрового гардероба, после выхода из игры |
| `friends://changed` | `FriendList` — список друзей из игры, после выхода из игры (v0.4) |

## 5. Поведение бэкенда
- **Ядро оптимизации** (Modrinth, fabric + 1.21.1, для всех пресетов): `fabric-api`, `sodium`, `sodium-extra`, `reeses-sodium-options`, `lithium`, `immediatelyfast`, `ferrite-core`, `entityculling`, `moreculling`, `modernfix`, `dynamic-fps`, `fastquit`. Пресет `shaders` добавляет `iris`, в остальных `iris` выключается (`.disabled`), но не удаляется.
- **Семья Sodium** (`sodium`, `sodium-extra`, `reeses-sodium-options`, `iris` в пресете `shaders`) ставится только совместимой связкой: дополнения требуют конкретную версию Sodium в своём `fabric.mod.json`, и Modrinth этого не показывает. Лаунчер берёт до 6 последних версий каждого мода семьи (тот же порядок, что у остальных: release → beta → alpha, свежее выше), читает `fabric.mod.json` (кэш `cache/modmeta/<versionId>.json`; иначе локальная копия с тем же хэшем; иначе jar скачивается с проверкой хэша и потом не качается второй раз) и выбирает самый свежий Sodium, под который нашлась версия каждого дополнения (у каждого — самая свежая совместимая, с учётом `depends` и `breaks` в обе стороны). Если полной связки нет, берётся Sodium с наибольшим числом подходящих дополнений, остальные — как недоступные. Предикаты версий — как у Fabric Loader: массив — «или», пробел — «и», `*`, `=`, `>=`, `<=`, `>`, `<`, `~`, `^`, `1.2.x`, метаданные сборки (`+…`) не учитываются.
- **Проверка на диске.** После sync включённые моды семьи сверяются с включённым Sodium и между собой; несовместимые переименовываются в `.disabled` с предупреждением и попадают в `coreDisabled`, так что следующий sync включит и проверит их заново. Без включённого Sodium выключаются все дополнения.
- **Устойчивость.** Если мод временно недоступен, сохраняется уже установленная версия. Если её нет, статус — `unavailable`, запуск продолжается с предупреждением. Ошибка фатальна только для `fabric-api` без локальной копии. Моды, зависящие от недоступного `sodium`, пропускаются.
- **Профиль без ядра** (`core: false`): sync ядра и пресет (`options.txt`/sodium) пропускаются; управляемые моды ядра, кроме `fabric-api`, переименовываются в `.disabled`, их список хранится в `.phase/content.json` (`coreDisabled`). `fabric-api` докачивается, если его нет (от него зависит мод Phase Core). При `core: true` следующий sync возвращает отключённое ядром; выключенное вручную остаётся выключенным. Язык и полный экран в `options.txt` пишутся всегда.
- **Fabric Loader модпака.** Если `pack != null` и `loaderVersion` задан, ставится ровно эта версия (проверка допустимых символов; без сети — кэш этой версии).
- **Импорт `.mrpack`:**
  - `modrinth.index.json`: `formatVersion == 1`, `game == "minecraft"`, `dependencies.minecraft == "1.21.1"`, есть `fabric-loader`; forge/neoforge/quilt-loader — `invalid_input`;
  - лимиты: файл ≤ 512 МБ, записей ≤ 20000, распаковано ≤ 2 ГБ, индекс ≤ 8 МБ; `files[]` ≤ 3000, файл ≤ 512 МБ, всего ≤ 4 ГБ; 5 параллельных загрузок;
  - путь в `files[]` — только относительный из обычных компонентов (без `..`, корня, диска, `:`; обратная косая черта — тоже разделитель); `env.client == "unsupported"` — пропуск;
  - скачивание только с `https://cdn.modrinth.com/` (без логина и порта), иначе путь попадает в `skipped`; проверка sha512, без него — sha1;
  - `overrides/`, затем `client-overrides/` (перекрывает); `server-overrides/` не распаковывается; zip-slip, симлинки и `.phase/` отбрасываются;
  - моды с CDN-ссылкой `/data/<projectId>/…` пишутся в индекс контента, каталог видит их установленными;
  - при любой ошибке папка нового профиля удаляется и в `profiles.json` он не попадает; `busy` — папка уже существует (параллельный импорт).
- **Синхронизация v0.4.** Перед запуском, вместе с `skin.json` и `launcher-sync.json` (с `accent`), лаунчер сначала забирает из профиля более новый `friends.json` (если игра его поменяла), затем пишет копию `<appData>/friends.json` в `<gameDir>/config/phase-core/friends.json` и создаёт папки `sounds/hit`, `sounds/kill`, `configs`. Пока `<appData>/friends.json` нет, копия не пишется — так мод сам переносит друзей из `config.json`. Когда игра закрылась, он читает `language` и `accent` (берёт, только если они отличаются от записанных перед запуском и допустимы) и `friends.json` (берёт список, если его `updatedAt` новее), шлёт `settings://changed` и `friends://changed`. `config_delete` и `sound_remove` не считают ошибкой уже отсутствующий файл.
- Свой мод `phase-core*.jar` подхватывается так: в debug-сборке из `../mod/build/libs/` (кроме `-sources` и `-dev`), иначе рядом с бинарником.
- **Phase Companion** (если `profile.companion`):
  - манифест `https://github.com/phase-mc/phase-companion/releases/latest/download/companion.json`, `schema: 1`, формат как в Phase LAN: `{"schema":1,"mods":[{"loader":"fabric","mc":["1.21.1"],"version":"…","file":"….jar","url":"…","size":N,"blake3":"…"}]}` (бэкенд также принимает `entries` и строку в `mc`);
  - запись выбирается по `loader: "fabric"` и `mc` со значением `"1.21.1"` (последняя подходящая);
  - файл берётся только с префиксов `https://github.com/phase-mc/phase-companion/releases/`, `https://objects.githubusercontent.com/`, `https://release-assets.githubusercontent.com/`;
  - проверяются размер ≤ 4 МБ, `size` и BLAKE3;
  - кладётся в `mods/` как управляемый файл; если `companion = false`, файл убирается.
- **Пресеты.** Применяются, когда пресет профиля отличается от последнего применённого или `options.txt` ещё нет. Ключи вливаются в существующие файлы, остальное не трогается.
  - `options.txt`:
    - `max`: `renderDistance:8`, `simulationDistance:6`, `graphicsMode:0`, `ao:false`, `biomeBlendRadius:0`, `entityShadows:false`, `particles:2`, `mipmapLevels:0`, `renderClouds:"false"`, `entityDistanceScaling:0.75`, `maxFps:260`, `enableVsync:false`;
    - `balanced`: `12/8`, `graphicsMode:1`, `ao:true`, `biomeBlendRadius:2`, `entityShadows:true`, `particles:1`, `mipmapLevels:4`, `renderClouds:"fast"`, `entityDistanceScaling:1.0`, `maxFps:260`, `enableVsync:false`;
    - `shaders`: как `balanced`, но `renderDistance:10`, `renderClouds:"true"`.
  - `config/sodium-options.json` (слияние):
    - `quality.weather_quality` и `quality.leaves_quality` — `"FAST"` в `max`, иначе `"DEFAULT"`;
    - `quality.enable_vignette` — `false` в `max`;
    - `performance`: `chunk_builder_threads: 0`, `always_defer_chunk_updates_v2: true`, `animate_only_visible_textures: true`, `use_entity_culling: true`, `use_fog_occlusion: true`, `use_block_face_culling: true`, `use_no_error_g_l_context: true`.
- **JVM** (Java 21):
  - `ram` = `profile.ramMb ?? settings.ramMb`;
  - общие: `-Xmx{ram}M -Xms{ram}M -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -XX:+DisableExplicitGC -XX:+PerfDisableSharedMem`;
  - `g1`: `-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=50 -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 -XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90 -XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:MaxTenuringThreshold=1`;
  - `zgc`: `-XX:+UseZGC -XX:+ZGenerational`;
  - затем `extraJvmArgs`.
- **Окно игры.** Включается фича `has_custom_resolution`: `--width`/`--height` из `settings.window`. Полный экран задаётся через `options.txt`.
- **ОЗУ.**
  - По умолчанию: 4096 при total ≤ 12288 (или неизвестном), иначе 6144; не больше `maxRamMb`. Новая установка получает это значение; settings.json без `ramReviewed` один раз снижает `ramMb` до него и ставит `ramReviewed: true`. Любой `settings_update` с `ramMb` тоже ставит `ramReviewed: true`.
  - Рекомендация: `[3072, 4096]` при total < 8192; иначе `[4096, 6144]`; пресет `shaders` при total ≥ 16384 — `[6144, 8192]`. Обе границы ограничены `maxRamMb`.
- **Голосовой чат** («Сеть»): переключатель ставит в активный профиль мод Simple Voice Chat (Modrinth `9eGKb6K1`) через `catalog_install`, включает выключенный через `content_set_enabled` и убирает через `content_delete`. Ошибка Modrinth показывается в карточке, профиль не меняется.
- **Запуск.**
  - stdout и stderr читаются построчно: кольцевой буфер на 2000 строк, файл `logs/launcher-game.log` и события `game://log`;
  - `minimizeOnLaunch`: окно лаунчера сворачивается после старта и восстанавливается после выхода;
  - при выходе к `playtimeSec` добавляется длительность сессии, `lastPlayedAt` = время старта.
- **Phase LAN** (Windows):
  - реестр `HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\Phase` (`InstallLocation`, `DisplayVersion`), затем `%LOCALAPPDATA%\Programs\Phase\Phase.exe`;
  - «запущен» — есть процесс с точным именем `Phase.exe`, без учёта регистра;
  - на других ОС — `installed: false`.
- **Поиск на Modrinth** (раздел «Моды», команда `catalog_search`) — фасеты поиска:
  - `mod`: `[["project_type:mod"],["categories:fabric"],["versions:1.21.1"]]`;
  - `resourcepack`: `[["project_type:resourcepack"],["versions:1.21.1"]]`;
  - `shader`: `[["project_type:shader"],["versions:1.21.1"],["categories:iris","categories:optifine"]]`;
  - `modpack`: `[["project_type:modpack"],["categories:fabric"],["versions:1.21.1"]]`;
  - `category` добавляет фасет `["categories:<slug>"]`. Списки категорий по типам — `launcher/src/lib/catalog.ts`.
  - Загрузка версии:
    - `mod`: `loaders=["fabric"]`;
    - `resourcepack`: `["minecraft"]`;
    - `shader`: `["iris","optifine"]`.
  - User-Agent: `phase-core-launcher/<версия> (phase.yeskendir.com)`.
- **Сеть.** Таймауты: подключение 15 с, чтение 30 с. Не больше 3 повторов. Бесконечных ожиданий нет.
