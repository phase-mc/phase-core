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
  "launcherVersion": "0.15.0",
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

### `waypoints.json` — метки мест
Метки игрока и место последней смерти. Пишет и читает только мод; лаунчер файл не трогает и в `.mrpack` не кладёт.
- Свой мир — `<мир>/phase-core/waypoints.json`: метки переезжают с копией мира и удаляются вместе с ним.
- Чужие миры — `<gameDir>/config/phase-core/waypoints.json`, карта `servers`: тот же набор полей под ключом мира. Ключ: адрес сервера в нижнем регистре (`mc.example.net`, порт — если не 25565), `realm:<имя>`, `lan:<название>` для мира из домашней сети, `friend:<имя хозяина>/<мир>` для мира друга в Phase LAN (местный порт там каждый раз новый, имя берётся из `session.json`). Не больше 500 ключей: первыми уходят давние, где нет меток.
```json
{
  "schema": 1,
  "marks": [
    { "name": "Дом", "x": 120, "y": 64, "z": -30, "dimension": "minecraft:overworld",
      "color": "#FFF2B65A", "visible": true, "created": 1798550000000 }
  ],
  "death": { "x": 8, "y": 12, "z": 44, "dimension": "minecraft:the_nether", "time": 1798550000000 }
}
```
- `name` — от 1 до 32 знаков, до 200 меток на мир; битые записи пропускаются по одной и при следующей записи файла пропадают. Файл, который не читается или с другой `schema`, перед первой записью переименовывается в `waypoints.json.bak`.
- `death` появляется в момент смерти и исчезает, когда живой игрок подошёл на 3 блока.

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

### `clips/` — клипы
`<gameDir>/clips/<гггг-ММ-дд_ЧЧ.мм.сс>.mp4` (к имени добавляется `_1`, `_2`, если такое уже есть). Пишет только мод, модуль «Клипы» (`clips`), по клавише: H.264 и AAC в MP4, индекс в начале файла. До нажатия запись живёт только в памяти. Пока файл не дописан, он называется `….mp4.part` — такие не показывать и не трогать. Лаунчер папку читает (`profile_clips`), проигрывает и убирает файлы в корзину, сам в неё ничего не пишет. Время клипа — время изменения файла.

## 2. Папки лаунчера
`<appData>` — это `app_data_dir` Tauri.
```
<appData>/settings.json            настройки (раздел 3, Settings)
<appData>/profiles.json            профили и активный id
<appData>/playtime.json            время в игре отрезками {profileId, start, end}, `since` — с какого момента ведётся учёт
<appData>/playtime-live.json       идущая игра; есть, только пока лаунчер за ней следит
<appData>/runtime/java-21/         Java 21 (Adoptium)
<appData>/libraries|assets|versions  общие для всех профилей
<appData>/game/                    gameDir профиля "default" (совместимость с v0.1)
<appData>/profiles/<id>/           gameDir остальных профилей
<appData>/skins/library.json, <id>.png
<appData>/capes/library.json, <id>.png   (встроенный плащ извлекается сюда при выборе)
<appData>/cache/                   временное (поиск Modrinth, загрузки .part)
<gameDir>/.phase/content.json      что поставлено из Modrinth: projectId, файл, версия, иконка, core
<gameDir>/.phase/play.json         { joins: { "<адрес в нижнем регистре>": мс }, lastOkAt: мс | null } — входы через quickPlay (≤ 100) и последний удачный запуск
<gameDir>/.phase/mod-groups.json   { groups: [{ id, name, mods: [{ projectId | null, file }] }] } — наборы модов; file без .disabled, участник ищется по projectId, затем по имени; в .mrpack не входит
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
  | "java" | "launch" | "unknown"
  | "mods_broken"  // Fabric не запустит моды профиля, подробности — `mods_check`
  | "no_account"   // нет ни одного аккаунта: сначала вход Microsoft
  | "auth_cancelled" | "auth_expired" | "auth_failed" | "auth_no_game" | "auth_no_profile" | "auth_no_xbox" | "auth_age" | "auth_region" | "auth_timeout" | "auth_not_approved"  // вход Microsoft
  | "auth_recheck"  // нет связи, а лицензию подтверждали больше 30 дней назад
  | "update_rejected";  // обновление лаунчера не подписано нашим ключом

interface Account { nick: string; uuid: string; addedAt: number; needsLogin: boolean }   // только лицензии Microsoft; uuid лицензии с дефисами; addedAt — unix ms; needsLogin — вход устарел, нужно войти ещё раз; по умолчанию false
interface OldNick { nick: string; uuid: string }   // ник из версий до перехода на лицензии: играть с ним нельзя, нужен только для переноса прогресса
interface WindowSettings { width: number; height: number; fullscreen: boolean }
interface Settings {
  language: Language;                 // по умолчанию "ru"
  accounts: Account[];
  activeAccount: string | null;       // uuid аккаунта
  oldNicks: OldNick[];                // по умолчанию []
  ramMb: number;                      // по умолчанию 4096
  gc: GcMode;                         // по умолчанию "g1"
  extraJvmArgs: string;               // по умолчанию ""
  window: WindowSettings;             // по умолчанию 1280×720, false
  minimizeOnLaunch: boolean;          // по умолчанию true
  backupWorlds: boolean;              // по умолчанию true; копировать миры перед обновлением модов
  ramReviewed: boolean;               // ramMb уже приведена к безопасному значению или выбрана вручную
}
type SettingsPatch = Partial<Pick<Settings,
  "language" | "ramMb" | "gc" | "extraJvmArgs" | "window" | "minimizeOnLaunch" | "backupWorlds">>;

interface Profile {
  id: string; name: string;
  mcVersion: string;                  // релиз Minecraft из list_game_versions, по умолчанию "1.21.1"; меняет profile_set_version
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
interface PlaySpan { profileId: string; start: number; end: number }  // мс от эпохи; "" — профиль удалён
interface Playtime { since: number; spans: PlaySpan[]; live: boolean }  // live — последний отрезок ещё идёт, в playtimeSec его нет
interface ProfileOverview {
  profileId: string;
  mods: number; resourcepacks: number; shaders: number;   // включённые и выключенные вместе
  ramMb: number;                      // эффективная: profile.ramMb ?? settings.ramMb, шаг 512 в [2048, maxRamMb]
  sizeBytes: number;
  core: CoreModStatus[];
  phaseMod: boolean;                  // под версию профиля есть мод Phase Core
  quickPlay: boolean;                 // версия умеет прямой вход в мир и на сервер (1.20+)
}
interface GameVersion { id: string; releaseTime: string; recommended: boolean; phaseMod: boolean }
interface PlayResult { quickPlay: boolean; withoutNetwork: boolean }   // withoutNetwork — нет связи, игра идёт по ранее подтверждённой лицензии
interface ProgressResult { worlds: number; skipped: number }   // миров с перенесённым прогрессом; миров, которые не удалось обработать
interface LoginStep { step: "browser" | "xbox" | "minecraft"; url: string | null }   // url — только у шага browser; шаг minecraft длится до конца входа, вместе с проверкой покупки и профиля

interface InstalledItem {
  fileName: string;                   // имя на диске (с .disabled, если выключен)
  name: string; version: string | null;
  enabled: boolean; managed: boolean; // managed — часть ядра Phase
  projectId: string | null; iconUrl: string | null;
  sizeBytes: number;
  pinned: boolean;                    // версия закреплена: лаунчер её не обновляет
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
interface ProjectVersion { id: string; number: string; channel: "release" | "beta" | "alpha"; published: string; sizeBytes: number | null; installed: boolean }
interface ProjectPage { body: string; shots: { url: string; title: string | null }[]; license: string | null; updated: string | null; versions: ProjectVersion[] }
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
interface ServerInfo { index: number; name: string; address: string; icon: string | null; lastJoinedAt: number | null; quickPlay: boolean; hidden: boolean }   // index — место в servers.dat, hidden — прямое подключение
interface ContinueItem { kind: "world" | "server"; target: string; name: string; icon: string | null; cover: string | null; lastPlayedAt: number | null;
  gameMode: number | null; hardcore: boolean | null; day: number | null; version: string | null; address: string | null;
  quickPlay?: boolean;                // false — версия профиля не умеет прямой вход, будет обычный запуск
}
interface WorldBackup { world: string; id: string; createdAt: number; kind: "manual" | "auto" | "restore"; sizeBytes: number }  // world — папка в saves/, самого мира может уже не быть
interface BackupProgress { profileId: string; world: string; current: number; total: number }  // событие backup://progress, байты
interface QuickPlay { kind: "world" | "server"; target: string }
interface LaunchIntent { profileId: string; quick: QuickPlay | null } // запуск, о котором просит ярлык
interface ScreenshotInfo { profileId: string; file: string; takenAt: number; width: number; height: number; sizeBytes: number }
interface ClipInfo extends ScreenshotInfo { durationMs: number }   // у файла, который не разобрался, durationMs, width и height — 0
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
// Комната Phase LAN: своя или друга (0.7). link — ссылка для чата, есть только при рабочем коде; address — 127.0.0.1:<порт>
type LanSession =
  | { role: "host"; code: string | null; link: string | null; invite: "pending" | "ready" | "unavailable" | "off"; worldOpen: boolean; players: number; maxPlayers: number; waiting: number }
  | { role: "guest"; online: boolean; address: string; world: string; mcVersion: string | null; hostName: string | null }
interface CompanionStatus { available: boolean; version: string | null; fileName: string | null; error: string | null }  // есть ли сборка для fabric и версии активного профиля

interface ModProblem { kind: "missing" | "disabled" | "version" | "conflict" | "game" | "loader" | "java"; file: string; id: string; name: string; need: string; needName: string; wants: string[]; found: string | null; needFile: string | null; fixFile: string | null }  // мод name не запустится из-за need; wants — подходящие версии (пусто — любая), found — стоящая; needFile — её файл, если это отдельный мод; fixFile — выключенный файл, который достаточно включить
interface CulpritSearch { step: number; stepsLeft: number; on: string[]; off: string[]; found: string[] | null; unread: string[] }  // on/off — имена подозреваемых, включённых и выключенных сейчас; found — ответ; unread — файлы без читаемого fabric.mod.json, в поиске не участвуют
interface VersionChangeItem { file: string; name: string; iconUrl: string | null; result: "keep" | "update" | "disable"; newVersion: string | null }
interface VersionChange { mods: VersionChangeItem[]; unpinned: string[] } // unpinned — моды, с которых смена версии снимет закрепление
interface VersionChangeResult { profiles: ProfilesState; updated: number; disabled: string[]; unpinned: string[] }
interface BringWorld { folder: string; name: string; version: string | null; lastPlayed: number; sizeBytes: number | null; icon: string | null; newer: boolean }
interface BringSource { id: string; kind: "official" | "launcher" | "folder"; name: string; origin: string | null /* папка программы на диске */; worlds: BringWorld[]; servers: number }
interface BringResult { worlds: { folder: string; target: string | null; error: string | null }[]; serversAdded: number }
type DropKind = "mod" | "resourcepack" | "shader" | "world" | "modpack" | "skin" | "unknown";
// error при осмотре: forge, not_fabric, unreadable, too_big, unsafe, unsupported; при установке ещё same, pinned, core, busy, game_running, no_space, backup, io
interface DropItem { path: string; name: string; kind: DropKind; title: string | null; version: string | null; mcOk: boolean | null; error: string | null }
interface DropResult { items: { path: string; kind: DropKind; target: string | null; error: string | null }[] }
interface PackExportResult { linked: number; inside: string[]; skipped: string[] }  // ссылок на Modrinth; файлы внутри архива; файлы, которые не попали
interface LauncherUpdate { version: string; canInstall: boolean }  // canInstall: false — выпуск без подписи или сборка без ключа, открываем страницу выпуска
interface CacheInfo { bytes: number }
interface Bootstrap { settings: Settings; profiles: ProfilesState; skins: SkinLibrary; capes: CapeLibrary; system: SystemInfo; game: GameState; microsoftLogin: boolean; supportReady: boolean }  // microsoftLogin — есть ли в сборке вход Microsoft; supportReady — показывать ли кнопку «Пожертвовать»
```

## 4. Команды Tauri
Аргументы в JS пишутся в camelCase, Tauri сам переводит их в snake_case. Каждая команда возвращает `Result<T, ApiError>`.

| Команда | Аргументы | Ответ | Заметки |
|---|---|---|---|
| `app_bootstrap` | — | `Bootstrap` | первый рендер; при первом запуске создаёт профиль `default` («Основной» / «Main» по языку настроек) и библиотеку скинов со встроенным `phase-default` (активен). Профиль `default` со старым именем ровно «Phase Core» переименовывается так же |
| `launcher_update_check` | — | `LauncherUpdate \| null` | новый выпуск лаунчера по `latest.json` последнего релиза; старше или той же версии — `null` |
| `launcher_update_install` | `version` | — | скачивает установщик, сверяет SHA-256 и подпись, запускает его и закрывает лаунчер; `game_running` при идущей игре, `busy` при копировании мира, `update_rejected` при неверной подписи; событие `launcher-update://progress` |
| `launcher_update_page` | `version` | — | открывает страницу выпуска в браузере |
| `settings_update` | `patch: SettingsPatch` | `Settings` | `ramMb`: округление к шагу 512 в `[2048, maxRamMb]`; `window`: 640..7680 × 480..4320; `extraJvmArgs`: ≤ 1000 символов, без переводов строк, без `-Xmx`/`-Xms`, иначе `invalid_input` |
| `account_remove` | `uuid` | `Settings` | выход: удаляет запись, токен и время подтверждения; при удалении активного активным становится первый оставшийся или `null` |
| `account_ms_login` | — | `Settings` | вход Microsoft, см. раздел 5; ждёт до 5 минут; новый вызов отменяет прежний; аккаунт становится активным, повторный вход обновляет его запись и снимает `needsLogin`; при ошибке прежняя запись, её токен и время подтверждения не меняются, новая запись не создаётся; без идентификатора приложения — `auth_failed`; событие `auth://step` |
| `account_refresh` | — | `Settings` | тихая проверка активного аккаунта, интерфейс вызывает её сразу после `app_bootstrap`. Успех: новый токен, ник, время подтверждения, `needsLogin` снят. `auth_expired` ставит `needsLogin`, `auth_no_game` стирает время подтверждения. Ошибкой команда не отвечает никогда, без аккаунта или связи настройки прежние |
| `account_bring_progress` | `oldUuid, profileId` | `ProgressResult` | переносит прогресс прежнего ника в активный аккаунт, см. раздел 5; `oldUuid` не из `oldNicks` — `not_found`; `needsLogin` у активного аккаунта — `auth_expired`; `game_running`, `busy`, `no_account` |
| `old_nick_forget` | `uuid` | `Settings` | убирает прежний ник из списка; файлы миров не трогает |
| `account_ms_cancel` | — | `void` | идущий вход на любом шаге отвечает `auth_cancelled` |
| `account_set_active` | `uuid` | `Settings` | `not_found`; во всех командах аккаунтов `uuid` и `oldUuid` — только вида `[0-9a-f]{8}-[0-9a-f]{4}-…` (36 знаков), иначе `invalid_input` |
| `profiles_list` | — | `ProfilesState` | |
| `list_game_versions` | — | `GameVersion[]` | релизы Mojang от 1.16.5, под которые есть стабильный Fabric, новые сверху; кэш `<appData>/game-versions.json` на час; если списка нет ни в сети, ни в кэше, создание профиля на другой версии отвечает `network` |
| `profile_create` | `name, base?: ProfileBase, mcVersion?: string` | `ProfilesState` | имя 1..32 символа после trim; `base` по умолчанию `phase`, `mcVersion` — `1.21.1`; новый профиль становится активным |
| `mods_check` | `profileId, refused: boolean` | `ModProblem[]` | моды, с которыми Fabric остановит запуск; `refused: false` не считает проблемой то, что лаунчер сам ставит при старте |
| `mods_install_need` | `profileId, need, wants: string[], replace?: string` | `InstalledItem[]` | ставит мод по id из `fabric.mod.json`: берёт проект Modrinth с таким слагом и верит только содержимому файла; если самая свежая версия не подходит под `wants`, смотрит до четырёх прежних (такая закрепляется); `replace` — файл не той версии, он выключается; нет точного совпадения — `not_found`; `game_running` |
| `culprit_state` | `profileId` | `CulpritSearch \| null` | идёт ли поиск виновного мода |
| `culprit_start` | `profileId` | `CulpritSearch` | меньше двух включённых модов — `invalid_input`; поиск уже идёт — `busy` |
| `culprit_answer` | `profileId, broken: boolean` | `CulpritSearch` | осталась ли проблема с тем, что включено сейчас |
| `culprit_finish` | `profileId, keepOff: boolean` | — | возвращает моды; `keepOff` оставляет найденный выключенным |
| `profile_version_check` | `id, mcVersion` | `VersionChange` | что станет с включёнными модами игрока на другой версии; ничего не меняет |
| `profile_set_version` | `id, mcVersion` | `VersionChangeResult` | копии миров (если включены), загрузка всех новых файлов, замена, выключение неготовых; при сбое всё возвращается; та же версия — `invalid_input`; событие `version://progress` |
| `profile_export_mrpack` | `profileId, path, name, version, configs: boolean` | `PackExportResult` | сохраняет `.mrpack`: включённые моды, ресурспаки и шейдеры, которые есть на Modrinth, — ссылками с хэшами, остальные — внутри архива; `configs` добавляет папку `config` (из `config/phase-core` — только `config.json` и `configs/*.json`); миры, список серверов, `options.txt` и выключенные файлы не попадают |
| `profile_import_mrpack` | `path, name?: string \| null` | `PackImportResult` | `.mrpack` Modrinth на Fabric, версия берётся из архива, см. раздел 5; новый профиль активный, `core: false`; события `pack://progress` |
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
| `playtime_get` | — | `Playtime` | без сети; по дням раскладывает интерфейс, в местном времени |
| `open_folder` | `target: "game" \| "mods" \| "resourcepacks" \| "shaderpacks" \| "logs" \| "data" \| "sounds" \| "screenshots" \| "clips", profileId: string \| null` | — | открывает в проводнике, создаёт папку при необходимости; `sounds` — `<gameDir>/config/phase-core/sounds` (создаёт `hit` и `kill`); `screenshots` — `<gameDir>/screenshots` (v0.5, плашка фона на «Играть»); `clips` — `<gameDir>/clips` |
| `content_list` | `profileId, kind` | `InstalledItem[]` | сортировка: ядро, потом по имени |
| `content_set_enabled` | `profileId, kind, fileName, enabled` | `InstalledItem[]` | суффикс `.disabled`; имя файла проверяется: без `/ \ ..` |
| `content_set_pinned` | `profileId, fileName, pinned` | `InstalledItem[]` | закрепить версию мода; `game_running`, `not_found`, `invalid_input` (не мод, Phase Core, Phase Companion) |
| `content_delete` | `profileId, kind, fileName` | `InstalledItem[]` | удаляет файл или папку пака из профиля |
| `mod_groups` | `profileId` | `ModGroup[]` | наборы модов в порядке создания: `{ id, name, files, missing, enabled }`; `files` — нынешние имена файлов в `mods/`, `missing` — сколько участников удалено, `enabled` — сколько включено |
| `mod_group_save` | `profileId, id: string \| null, name, files` | `ModGroup[]` | `id = null` — новый набор; состав заменяется целиком. Имя 1–32 символа, без повторов без учёта регистра; до 32 наборов по 256 модов; моды лаунчера (`managed`) не входят |
| `mod_group_delete` | `profileId, id` | `ModGroup[]` | сами моды не трогает |
| `mod_group_set_enabled` | `profileId, id, enabled` | `{ items: InstalledItem[], groups: ModGroup[] }` | все моды набора или ни одного: если файл не переименовался, уже переименованные возвращаются, а команда отдаёт `io`; `game_running`, `busy` (идёт поиск виновного мода) |
| `catalog_search` | `query: CatalogQuery, profileId, mcVersion?: string` | `CatalogPage` | Modrinth `/v2/search`, фасеты из раздела 5; плохая `category` — `invalid_input` |
| `catalog_project` | `profileId, projectId, kind` | `ProjectPage` | страница проекта: описание (Markdown автора до 60 КБ, интерфейс показывает из него только текст), снимки с `https://cdn.modrinth.com/`, версии под Minecraft профиля в порядке предпочтения |
| `catalog_install` | `profileId, projectId, kind, versionId?: string \| null` | `InstalledItem[]` | версия под Minecraft профиля (release → beta → alpha), обязательные зависимости модов, проверка хэша, события `content://progress`. Закреплённый мод без `versionId` — `invalid_input`. `versionId` — версия, выбранная игроком: если она не первая в списке, мод закрепляется. |
| `catalog_install_modpack` | `projectId, name?: string \| null, mcVersion?: string \| null, versionId?: string \| null` | `PackImportResult` | последняя версия под `mcVersion` (по умолчанию — версия активного профиля) + fabric, primary `.mrpack` только с `https://cdn.modrinth.com/`, проверка хэша, затем импорт как `profile_import_mrpack`; `pack.projectId = projectId`, `pack.version` — номер версии; `not_found`, если подходящей версии нет |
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
| `game_play` | `profileId, quick?: QuickPlay, anyway?: boolean` | `PlayResult` | `busy`, если уже `preparing`/`running`; `mods_broken`, если с этими модами Fabric не запустится (`anyway` пропускает проверку); весь конвейер раздела 5; возвращается после старта процесса. `quick` — сразу в мир (`--quickPlaySingleplayer <папка>`, папка должна быть в `saves`, иначе `not_found`) или на сервер (`--quickPlayMultiplayer <host[:port]>`, только `[A-Za-z0-9.-]`, порт 1–65535, ≤ 255 символов, иначе `invalid_input`); вход на сервер пишется в `.phase/play.json`. Версии до 1.20 прямого входа не умеют: игра открывается в главном меню, ответ `quickPlay: false` |
| `shortcut_create` | `profileId, target: QuickPlay \| null, name` | `{ fileName }` | `.lnk` на рабочем столе: `phase-core-launcher.exe --play <profileId>` и `--world <папка>` или `--server <адрес>`; профиль и цель проверяются до записи; чужой файл с таким именем не перезаписывается; `invalid_input`, если версия игры не умеет прямой вход |
| `launch_intent` | — | `LaunchIntent \| null` | просьба ярлыка, отдаётся один раз; игру запускает интерфейс через `game_play` |
| `profile_worlds` | `profileId` | `WorldInfo[]` | `saves/*/level.dat` (gzip NBT), по `lastPlayed` убыв.; битые миры пропускаются |
| `world_backups` | `profileId` | `WorldBackup[]` | копии всех миров профиля, новые сверху; без сети |
| `world_backup_create` | `profileId, world` | `WorldBackup[]` | ручная копия; `game_running`, если профиль или сам мир (`session.lock`) открыт; `busy`, если уже идёт копирование; события `backup://progress` |
| `world_backup_restore` | `profileId, world, id` | `WorldBackup[]` | откат, см. раздел 5; текущее состояние остаётся копией `restore` |
| `world_backup_delete` | `profileId, world, id` | `WorldBackup[]` | удаляет только файл копии |
| `world_copy` | `profileId, world, to` | `string` | копия мира в профиль `to`, можно в тот же: занятые папка и название получают « (2)»; ответ — папка копии; `phase/room.json` не копируется; `game_running`, `busy`, `not_found`, `io` (нет места); события `backup://progress` |
| `world_rename` | `profileId, world, name` | `WorldInfo[]` | меняет только `LevelName` в `level.dat`, папка прежняя; 1–64 символа; `game_running`, `busy`, `not_found`, `invalid_input` |
| `world_export` | `profileId, world, path` | — | мир папкой внутри `.zip` по выбранному пути; `game_running`, `busy`, `not_found`, `invalid_input`, `io`; события `backup://progress` |
| `world_delete` | `profileId, world` | `WorldInfo[]` | в корзину Windows, мимо неё не удаляет; копии мира остаются; `game_running`, `busy`, `not_found`, `io` |
| `bring_sources` | `profileId, folder: string \| null` | `BringSource[]` | миры и серверы других установок: `%APPDATA%/.minecraft` и сборки других лаунчеров в `%APPDATA%` и `%USERPROFILE%`, узнаются по устройству папок (`<программа>/instances/*`, `<программа>/profiles/*`, `<программа>/minecraft/instances/*` с `saves` или `servers.dat` внутри), без списка имён; `folder` — игровая папка, папка `saves` или один мир, идёт в списке первой; `invalid_input`, `not_found` |
| `bring_copy` | `profileId, source, worlds, servers` | `BringResult` | копирование в профиль; ошибка одного мира остальных не останавливает; `game_running`, `busy`, `not_found`, `invalid_input`, `io` (нет места, не читается `servers.dat`) |
| `drop_inspect` | `profileId, paths` | `DropItem[]` | файлы, брошенные на окно; только читает: `mod` (.jar с `fabric.mod.json`), `resourcepack`, `shader`, `world` (.zip или папка с `level.dat`), `modpack` (.mrpack), `skin` (.png 64×64 или 64×32), `unknown` + код в `error`; `mcOk` только у мода; не больше 64 путей; `invalid_input`, `not_found` |
| `drop_install` | `profileId, paths` | `DropResult` | ставит `mod`, `resourcepack`, `shader`, `world`; модпаки и скины идут своими командами; ошибка одного файла остальных не останавливает; повтор пути пропускается; `game_running`, `busy`, `invalid_input`, `not_found` |
| `profile_servers` | `profileId` | `ServerInfo[]` | `servers.dat` (NBT), порядок файла; `quickPlay: false` — адрес не годится для быстрого входа |
| `server_add` | `profileId, name, address` | `ServerInfo[]` | в конец видимого списка; пустое имя — адрес; повтор адреса и список больше 200 — `invalid_input`; `game_running`, если профиль открыт |
| `server_update` | `profileId, index, was, name, address` | `ServerInfo[]` | `was` — адрес, который видел интерфейс: на этом месте уже другой — `not_found`; прочие поля записи не трогаются |
| `server_remove` | `profileId, index, was` | `ServerInfo[]` | убирает запись из `servers.dat` |
| `server_move` | `profileId, index, was, to` | `ServerInfo[]` | ставит запись на место `to` |
| `server_status` | `profileId, address` | `ServerStatus` | `{ online, players, maxPlayers, pingMs }`: запрос статуса Minecraft самому серверу (SRV `_minecraft._tcp`, до 5 с). Только адреса из `servers.dat` профиля, иначе `not_found`. Не ответил — `online: false`, остальное `null`; `players: null` — сервер скрывает число |
| `continue_list` | `profileId` | `ContinueItem[]` | ≤ 20, миры и серверы по времени, серверы без времени — после |
| `profile_screenshots` | `profileId, limit` | `ScreenshotInfo[]` | новые первыми, `limit` 1..200 |
| `backdrop_screenshots` | `limit` | `ScreenshotInfo[]` | по всем профилям |
| `screenshot_image` | `profileId, file, maxWidth?` | `string` | `data:image/jpeg;base64,…`, ширина по умолчанию 1600 (160..3840, без увеличения), кэш в `<appData>/cache/screenshots/` |
| `screenshot_delete` | `profileId, file` | — | снимок уходит в корзину Windows; если корзины у диска нет — ошибка, файл остаётся |
| `screenshot_reveal` | `profileId, file` | — | Проводник с выделенным снимком |
| `profile_clips` | `profileId, limit` | `ClipInfo[]` | `<gameDir>/clips/*.mp4`, новые первыми, `limit` 1..200. Само видео плеер берёт не командой, а по адресу `convertFileSrc("<profileId>/<file>", "clip")` (в Windows `http://clip.localhost/…`): только `.mp4` из `clips` существующего профиля, кусками до 2 МБ (`Range`, ответ всегда 206). В CSP для этого есть `media-src`. |
| `clip_delete` | `profileId, file` | — | клип уходит в корзину Windows; если корзины у диска нет — ошибка, файл остаётся |
| `clip_save_vertical` | тело — байты MP4, заголовки `x-profile`, `x-file` (`encodeURIComponent`) | `string` | вертикальная копия 1080×1920, которую собрало окно (WebCodecs); ложится рядом как `<клип>-vertical.mp4`, при повторе `_1`, `_2`; `invalid_input` — не MP4, `not_found` — исходного клипа нет |
| `clip_reveal` | `profileId, file` | — | Проводник с выделенным клипом |
| `profile_crash` | `profileId` | `CrashInfo \| null` | последний `crash-reports/*.txt` новее последнего удачного запуска или `Incompatible mods found!` из `logs/latest.log`; подозреваемый отключается `content_set_enabled` с `fileName = suspect.file` (обратимо) |
| `content_updates` | `profileId` | `UpdateItem[]` | Modrinth `POST /v2/version_files/update` по sha1 (fabric, версия профиля), таймаут 30 с, `network`. Моды ядра (`core: true`) в список не попадают: их обновляет sync ядра при запуске. Закреплённые моды в список не попадают. |
| `content_update` | `profileId, file` | `InstalledItem[]` | скачивание с проверкой sha512/sha1, атомарная замена; новая версия включённого мода сверяется с `depends`/`breaks` в `fabric.mod.json` включённых модов папки, при конфликте файл не меняется и приходит `invalid_input` с причиной; `game_running`, `not_found`, `invalid_input`, `network`. Закреплённый мод — `invalid_input`. |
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
| `lan_launch` | — | `LanStatus` | запускает `Phase.exe` отдельно от лаунчера; уже открытое окно выходит вперёд |
| `lan_session` | — | `LanSession \| null` | комната Phase LAN на этом компьютере (файл ниже); только чтение файла |
| `lan_join` | `invite` | — | код, ссылка `https://phase.yeskendir.com/[ru/\|en/\|tr/]join/#<код>` или `phase://join/<код>` → `Phase.exe phase://join/<код>`; соединяет Phase LAN после согласия игрока. `invalid_input` — не приглашение, `not_found` — нет Phase LAN |
| `lan_open_site` | — | — | `https://phase.yeskendir.com` в браузере по умолчанию |
| `minecraft_site_open` | — | — | `https://www.minecraft.net` в браузере по умолчанию: купить игру (`auth_no_game`) или создать ник (`auth_no_profile`); браузер не открылся — `io`, интерфейс копирует адрес |
| `support_open` | — | — | страница добровольной поддержки в браузере: `https://core.phase.yeskendir.com/support/`, при английском языке `/en/support/`; адрес хранит Rust. Пока `SUPPORT_READY` в `support.rs` — `false`, отвечает `not_found`, а кнопок нет |

### События
| Событие | Данные |
|---|---|
| `install://progress` | `{ profileId, stage, current, total, detail: string \| null }`; `stage`: `java`, `version`, `libraries`, `assets`, `fabric`, `mods`, `configs`, `skin`, `launch`; `bring` — перенос миров, не запуск: `current`/`total` в байтах, `detail` — папка мира. Профиль Fabric загружается на этапе `version` (библиотеки зависят от него), этап `fabric` приходит одной отметкой с версией загрузчика в `detail`. Предупреждения запуска (недоступный мод ядра, Companion, скин) пишутся строками `[Phase Core] …` в `game://log` |
| `content://progress` | `{ profileId, projectId, stage: "resolve" \| "download" \| "done" \| "error", current, total, message: string \| null }` |
| `game://state` | `GameState` — при каждой смене |
| `game://log` | `{ entries: { line: string; stream: "out" \| "err"; ts: number }[] }` — пачками не чаще раза в 150 мс |
| `game://exit` | `{ profileId, code: number \| null, crashed: boolean }`; `crashed` — код ≠ 0 и игру не остановили кнопкой |
| `settings://changed` | `Settings` |
| `pack://progress` | `{ stage: "read" \| "download" \| "overrides" \| "done", current, total, detail: string \| null }`: `read` 0/1 → 1/1 (detail — имя модпака), `download` — файлы (detail — путь), `overrides` — записи архива, `done` 1/1 |
| `wardrobe://changed` | `{ skins: SkinLibrary, capes: CapeLibrary }` — выбор из игрового гардероба, после выхода из игры |
| `friends://changed` | `FriendList` — список друзей из игры, после выхода из игры (v0.4) |
| `launch://intent` | `null` — ярлык открыли при работающем лаунчере: окно выходит вперёд, просьбу забирает `launch_intent` (v0.6.2). Если идёт игра или нет аккаунта, просьба остаётся строкой с кнопкой на «Играть», сам лаунчер её не выполняет. Лаунчер запущен в одном экземпляре |
| `backup://progress` | `BackupProgress` — копия или откат мира |
| `version://progress` | `{ profileId, current, total }` — загрузка модов под другую версию |
| `launcher-update://progress` | `number` — проценты загрузки нового лаунчера |
| `auth://step` | `LoginStep` — шаг идущего входа Microsoft |

## 5. Поведение бэкенда
- **Вход Microsoft (обязателен для игры, решение 2027-01-01)**: играть можно только с лицензией Minecraft: Java Edition. Оффлайн-ников нет: команды для них, вид аккаунта и UUID из ника удалены. Без аккаунта лаунчер открывается и даёт смотреть и настраивать всё, но `game_play` отвечает `no_account`. Аккаунтов может быть несколько.
  - Вход: идентификатор приложения — переменная `PHASE_MS_CLIENT_ID` при сборке; без неё `microsoftLogin: false`, войти и играть в такой сборке нельзя, интерфейс говорит об этом прямо. Лаунчер открывает страницу Microsoft в браузере игрока (OAuth с PKCE и `state`), ответ принимает на `http://localhost:<порт>`, пароль не видит. Адрес страницы приходит в `auth://step`, чтобы скопировать его, если браузер не открылся. Дальше Xbox Live → XSTS → Minecraft.
  - Покупка: после получения токена игры запрашивается `GET /entitlements/mcstore`. Игра есть, если в `items` есть `product_minecraft`, `game_minecraft`, `product_game_pass_pc` или `product_game_pass_ultimate`; одни записи `*_bedrock` не подходят. Игры нет — `auth_no_game`. Игра есть, а `GET /minecraft/profile` отвечает 404 — `auth_no_profile`: ник ещё не создан. При ошибке новая запись не создаётся, прежняя не меняется.
  - Хранение: токен обновления и время последнего подтверждения лицензии — только в диспетчере учётных данных Windows (`Phase Core/microsoft/<uuid>/<часть>`), токен игры — только в памяти; в `settings.json`, журналы и тексты ошибок токены не попадают. Обновление токена одного аккаунта идёт под замком: прежний токен обновления погашается, два запроса сразу сломали бы вход.
  - Запуск: порядок `game_play`: `busy` → аккаунт и лицензия → загрузки → `mods_broken`: моды сверяются, когда ядро и Fabric API уже на месте, иначе отказ был бы ложным; перед стартом процесса токен берётся из памяти или обновляется. Каждое обновление заново проверяет покупку и профиль и записывает время подтверждения.
  - Без связи (`network`): если лицензию этого аккаунта подтверждали не больше 30 дней назад, игра запускается с его ником и UUID без токена, `PlayResult.withoutNetwork: true`; одиночные миры работают, серверы с проверкой не пустят. Иначе `auth_recheck`. Время подтверждения из будущего не считается. Любая другая ошибка входа запуск останавливает: `auth_expired` ещё и ставит `needsLogin`, `auth_no_game` стирает время подтверждения.
  - Ошибки: `auth_not_approved` — `api.minecraftservices.com` ответил 403, приложение не одобрено Mojang; `auth_no_xbox`, `auth_age`, `auth_region` — отказ Xbox; `auth_expired` — токен обновления не действует или его нет; `auth_timeout` — вход в браузере не завершён за 5 минут; `network` — нет связи, 429 или 5xx; `auth_cancelled` — отмена в лаунчере или на странице Microsoft; `auth_no_game`, `auth_no_profile`, `auth_recheck`, `no_account` описаны выше; `auth_failed` — любая другая ошибка, сборка без идентификатора приложения.
- **Прежние ники**: при чтении `settings.json` прошлых версий записи без `kind` или с `kind: "offline"` переходят в `oldNicks`, записи `kind: "microsoft"` остаются аккаунтами с `needsLogin: false`; пока для них нет времени подтверждения, запуск без связи отвечает `auth_recheck`. Формат v0.1 (поле `nick` без `accounts`) тоже даёт `oldNicks`, UUID считается из ника, как в игре: v3 от `OfflinePlayer:<ник>`; записи с недопустимым ником отбрасываются. Поле `oldNicks` при повторном чтении сохраняется; `activeAccount`, который указывал на ник, становится первым аккаунтом или `null`. Профили, миры, моды и облик не меняются.
- **Перенос прогресса**: по кнопке игрока, для миров одного профиля, под замком копий миров и при закрытой игре (проверяется уже под замком). Сначала копия каждого затронутого мира; не вышла — мир пропускается. Файлы прежнего UUID (данные игрока, достижения, статистика) копируются под UUID аккаунта, только если такого файла ещё нет; прежние файлы остаются. Владельцы питомцев и записи внутри чанков не меняются, интерфейс говорит об этом. Повторный вызов ничего не портит. Предлагать перенос нужно до первой игры с лицензией: файл, который у аккаунта уже есть, не заменяется; мир, где копировать нечего, не меняется и не входит ни в `worlds`, ни в `skipped`. Запрета после первой игры нет, об этом только предупреждает интерфейс.
- **Слабая сеть**: файл с известным хэшем качается в `<имя>.part` и после обрыва, в том числе после перезапуска лаунчера, продолжается с того же байта; загрузка сдаётся после трёх попыток подряд без новых данных. Используется системный прокси Windows (HTTP, HTTPS, SOCKS). Короткий запрос при обрыве повторяется до трёх раз. Если адрес так и не ответил, короткие запросы к нему 15 секунд отвечают `network` сразу, а после двух разных адресов — к любому; успешный ответ и нажатие «Играть» сбрасывают это. Поэтому установленный профиль без сети запускается без долгого ожидания.
- **Копии миров**: `<gameDir>/phase-backups/<папка мира>/<мс>-<вид>.zip`, всё содержимое мира, кроме `session.lock`; ссылки и junction не раскрываются. Перед `content_update` при `settings.backupWorlds` (по умолчанию включено) копируются миры, у которых `level.dat` новее последней копии; если копия не удалась, мод не обновляется. Автоматических и защитных копий хранится по три на мир, ручные сами не удаляются. Откат: копия распаковывается в `saves/.phase-restore-<мс>`, затем снимается копия текущего мира, папки меняются местами; ошибка на любом шаге оставляет мир прежним. Пока идёт копирование, `game_play` отвечает `busy`. Замок общий для всех открытых лаунчеров (`%TEMP%/phase-core-worlds.lock`). Откат, прерванный падением, доводится до конца при следующем старте. Копии удаляются вместе с профилем и не переносятся в его дубликат.
- **Перенос миров и серверов**: источник только читается. Мир копируется в `saves/.phase-bring-<мс>-<n>` профиля и переименовывается в конце; занятое имя — `Имя (2)`; `session.lock` не копируется; ссылки и junction внутри мира не раскрываются. Мир, открытый игрой, получает свою ошибку, остальные копируются. До первого изменения проверяются свободное место (размер миров + 256 МБ) и `servers.dat`. Серверы, которых нет по адресу (без учёта регистра и порта 25565), дописываются в конец списка; прежние записи остаются байт в байт, скрытые записи источника не переносятся, всего не больше 200. Нечитаемый `servers.dat` профиля не перезаписывается. Идёт под замком копий миров. `newer` — версия мира новее версии профиля; снимки считаются новее всегда. `sizeBytes: null` — файлов слишком много (50 000 на мир, 300 000 на ответ). Отмены нет.
- **Закрепление версии**: `pinned` в `.phase/content.json` (по умолчанию `false`). Ядро при запуске не обновляет закреплённый мод, пока файл на месте и подходит версии игры; остальная семья Sodium подбирается под него. Смена версии Minecraft снимает все закрепления. Копия профиля их сохраняет.
- **Брошенные файлы**: тип определяется заново при установке; источник не меняется; копия идёт через временный файл (мир — `saves/.phase-bring-*`) и переименование. Мод с тем же id заменяется (выключенный остаётся выключенным, при сбое прежний возвращается); закреплённый — `pinned`, мод ядра, Phase Core и Companion — `core`; тот же файл — `same`; занятое имя — `имя (2)`. В `.phase/content.json` запись без `projectId`. Если включены копии миров, перед заменой мода они делаются; не вышло — `backup`. Zip с выходом из папки или ссылками отклоняется; не больше 100 000 записей и 16 ГБ после распаковки, jar до 200 МБ; перед копированием проверяется место (+256 МБ). Конфликты `depends`/`breaks` с другими модами не проверяются. Идёт под замком копий миров.
- **Ядро оптимизации** (Modrinth, fabric + версия профиля, для всех пресетов; мод, у которого нет версии под неё, пропускается): `fabric-api`, `sodium`, `sodium-extra`, `reeses-sodium-options`, `lithium`, `immediatelyfast`, `ferrite-core`, `entityculling`, `moreculling`, `modernfix`, `dynamic-fps`, `fastquit`. Пресет `shaders` добавляет `iris`, в остальных `iris` выключается (`.disabled`), но не удаляется.
- **Семья Sodium** (`sodium`, `sodium-extra`, `reeses-sodium-options`, `iris` в пресете `shaders`) ставится только совместимой связкой: дополнения требуют конкретную версию Sodium в своём `fabric.mod.json`, и Modrinth этого не показывает. Лаунчер берёт до 6 последних версий каждого мода семьи (тот же порядок, что у остальных: release → beta → alpha, свежее выше), читает `fabric.mod.json` (кэш `cache/modmeta/<versionId>.json`; иначе локальная копия с тем же хэшем; иначе jar скачивается с проверкой хэша и потом не качается второй раз) и выбирает самый свежий Sodium, под который нашлась версия каждого дополнения (у каждого — самая свежая совместимая, с учётом `depends` и `breaks` в обе стороны). Если полной связки нет, берётся Sodium с наибольшим числом подходящих дополнений, остальные — как недоступные. Предикаты версий — как у Fabric Loader: массив — «или», пробел — «и», `*`, `=`, `>=`, `<=`, `>`, `<`, `~`, `^`, `1.2.x`, метаданные сборки (`+…`) не учитываются.
- **Остальные моды ядра** Sodium не требуют, но могут его не принимать (More Culling 1.0.11 — Sodium 0.6.13 на 1.21). Из 6 последних версий каждого берётся самая свежая, которая уживается с уже выбранными модами ядра. Если `fabric.mod.json` последней версии прочитать не удалось, она ставится без сверки.
- **Проверка на диске.** После sync включённые моды ядра сверяются с включённым Sodium и между собой; несовместимые переименовываются в `.disabled` с предупреждением и попадают в `coreDisabled`, так что следующий sync включит и проверит их заново. Без включённого Sodium выключаются все дополнения.
- **Устойчивость.** Если мод временно недоступен, сохраняется уже установленная версия. Если её нет, статус — `unavailable`, запуск продолжается с предупреждением. Ошибка фатальна только для `fabric-api` без локальной копии. Моды, зависящие от недоступного `sodium`, пропускаются.
- **Профиль без ядра** (`core: false`): sync ядра и пресет (`options.txt`/sodium) пропускаются; управляемые моды ядра, кроме `fabric-api`, переименовываются в `.disabled`, их список хранится в `.phase/content.json` (`coreDisabled`). `fabric-api` докачивается, если его нет (от него зависит мод Phase Core). При `core: true` следующий sync возвращает отключённое ядром; выключенное вручную остаётся выключенным. Язык и полный экран в `options.txt` пишутся всегда.
- **Fabric Loader модпака.** Если `pack != null` и `loaderVersion` задан, ставится ровно эта версия (проверка допустимых символов; без сети — кэш этой версии).
- **Импорт `.mrpack`:**
  - `modrinth.index.json`: `formatVersion == 1`, `game == "minecraft"`, `dependencies.minecraft` — версия из `list_game_versions`, есть `fabric-loader`; forge/neoforge/quilt-loader — `invalid_input`;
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
  - запись выбирается по `loader: "fabric"` и `mc` с версией активного профиля (последняя подходящая);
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
- **JVM**:
  - `ram` = `profile.ramMb ?? settings.ramMb`;
  - общие: `-Xmx{ram}M -Xms{ram}M -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -XX:+DisableExplicitGC -XX:+PerfDisableSharedMem`;
  - `g1`: `-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=50 -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 -XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90 -XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:MaxTenuringThreshold=1`;
  - `zgc`: `-XX:+UseZGC`, на Java 21–22 ещё `-XX:+ZGenerational`;
  - только Java 25: `-XX:+UnlockDiagnosticVMOptions -XX:+AlwaysPreTouchStacks` — без них игра на Windows иногда закрывается без отчёта (`0xC0000005` в `jvm.dll`, JDK-8394484);
  - затем `extraJvmArgs`: последнее слово за игроком.
- **Окно игры.** Включается фича `has_custom_resolution`: `--width`/`--height` из `settings.window`. Полный экран задаётся через `options.txt`.
- **ОЗУ.**
  - По умолчанию: 4096 при total ≤ 12288 (или неизвестном), иначе 6144; не больше `maxRamMb`. Новая установка получает это значение; settings.json без `ramReviewed` один раз снижает `ramMb` до него и ставит `ramReviewed: true`. Любой `settings_update` с `ramMb` тоже ставит `ramReviewed: true`.
  - Рекомендация: `[3072, 4096]` при total < 8192; иначе `[4096, 6144]`; пресет `shaders` при total ≥ 16384 — `[6144, 8192]`. Обе границы ограничены `maxRamMb`.
- **Голосовой чат** («Сеть»): переключатель ставит в активный профиль мод Simple Voice Chat (Modrinth `9eGKb6K1`) через `catalog_install`, включает выключенный через `content_set_enabled` и убирает через `content_delete`. Ошибка Modrinth показывается в карточке, профиль не меняется.
- **Запуск.**
  - stdout и stderr читаются построчно: кольцевой буфер на 2000 строк, файл `logs/launcher-game.log` и события `game://log`;
  - `minimizeOnLaunch`: окно лаунчера сворачивается после старта и восстанавливается после выхода;
  - при выходе к `playtimeSec` добавляется длительность сессии, `lastPlayedAt` = время старта.
- **Время в игре по дням** (`playtime.rs`): та же длительность пишется отрезком в `playtime.json`.
  - Проверка игры идёт раз в 200 мс; пауза между проверками больше 60 с или часы, ушедшие назад, — компьютер спал или перевели время: отрезок закрывается, начинается новый.
  - `playtime-live.json` обновляется раз в минуту. Лаунчер закрыли раньше игры — при следующем запуске отрезок добавляется до последней отметки или до времени `logs/latest.log`, если оно позже.
  - Короче секунды — не пишется; хранятся последние 20 000 отрезков; непонятный файл переименовывается в `playtime.json.old`. При удалении профиля его отрезки остаются с пустым `profileId`.
  - Время до `since` по дням неизвестно: интерфейс показывает его одним числом (`playtimeSec` без посчитанных отрезков) и ничего не додумывает.
- **Phase LAN** (Windows):
  - реестр `HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\Phase` (`InstallLocation`, `DisplayVersion`), затем `%LOCALAPPDATA%\Programs\Phase\Phase.exe`;
  - «запущен» — есть процесс с точным именем `Phase.exe`, без учёта регистра;
  - на других ОС — `installed: false`.
- **Комната Phase LAN и приглашения** (0.7, нужен Phase LAN 1.0.5 или новее):
  - Phase LAN пишет `%LOCALAPPDATA%\Phase\session.json`, пока комната открыта или есть связь с миром друга, обновляет его при переменах и раз в 30 с, удаляет при закрытии. Лаунчер и мод только читают; файл старше 90 с, больше 16 КБ или с другой `schema` — комнаты нет.
  - Хост: `{"schema":1,"updated_at":<мс>,"role":"host","code":"K7F-2QX"|null,"code_state":"pending|ready|unavailable|off","port":51234,"world_open":true,"players":2,"max_players":8,"waiting":0}`; `port` — порт открытого мира (меняется вместе с миром, код остаётся), `world_open: false` — хозяин вышел из мира и комната ждёт его, `waiting` — сколько новых игроков ждут ответа.
  - Гость: `{"schema":1,"updated_at":<мс>,"role":"guest","online":true,"port":25570,"world":"…","game_version":"1.21.1"|null,"host_name":"…"|null}`; `port` — местный порт мира друга.
  - Код — шесть знаков `23456789ABCDEFGHJKMNPQRSTVWXYZ`, другой не показывается. Длинного приглашения и ID устройств в файле нет. Код в `<мир>/phase/room.json` — отпечаток для шапки, подключиться по нему нельзя.
  - Мир друга лаунчер открывает профилем с его версией через `game_play` с `{kind:"server",target:"127.0.0.1:<порт>"}`; до 1.20 игра открывает меню, мир есть в «Сетевой игре».
  - В игре «Позвать друга» открывает мир, запускает `Phase.exe --autostart` (в трей), ждёт код до 45 с и копирует ссылку. Мод показывает комнату, только если `port` совпал с портом его мира. Впускает игроков окно Phase LAN.
- **Поиск на Modrinth** (раздел «Моды», команда `catalog_search`) — фасеты поиска:
  - `mod`: `[["project_type:mod"],["categories:fabric"],["versions:<версия>"]]`;
  - `resourcepack`: `[["project_type:resourcepack"],["versions:<версия>"]]`;
  - `shader`: `[["project_type:shader"],["versions:<версия>"],["categories:iris","categories:optifine"]]`;
  - `modpack`: `[["project_type:modpack"],["categories:fabric"],["versions:<версия>"]]`;
  - `category` добавляет фасет `["categories:<slug>"]`. Списки категорий по типам — `launcher/src/lib/catalog.ts`.
  - Загрузка версии:
    - `mod`: `loaders=["fabric"]`;
    - `resourcepack`: `["minecraft"]`;
    - `shader`: `["iris","optifine"]`.
  - User-Agent: `phase-core-launcher/<версия> (phase.yeskendir.com)`.
- **Сеть.** Таймауты: подключение 15 с, чтение 30 с. Не больше 3 повторов. Бесконечных ожиданий нет.

### Обновление лаунчера
- Описание выпуска — `https://github.com/phase-mc/phase-core/releases/latest/download/latest.json`: `{"version":"0.15.0","file":"Phase.Core_0.15.0_x64-setup.exe","sha256":"…","signature":"…"}`. Его пишет `launcher/scripts/update-manifest.mjs` в сборке выпуска. Проверка — один раз при старте; без сети ничего не показывается, данных о пользователе запрос не несёт.
- `signature` — подпись minisign с версией внутри: старый подписанный установщик под видом нового не проходит. Закрытый ключ — только в секрете репозитория `TAURI_SIGNING_PRIVATE_KEY`, открытый — в переменной `PHASE_UPDATE_PUBKEY` и попадает в сборку.
- Нет ключа в сборке или подписи в выпуске — лаунчер ничего не ставит сам, только открывает страницу выпуска.

### Поиск виновного мода
- Состояние — `<gameDir>/.phase/culprit.json`; список включённых до поиска модов записан раньше, чем тронут первый файл, поэтому вернуть всё можно и после сбоя. Моды узнаются по id из `fabric.mod.json`.
- На каждом шаге выключена примерно половина подозреваемых вместе с модами, которые без них не запустятся. Оправданные моды включены. Fabric API не подозревается и не выключается.
- `a.jar` и `a.jar.disabled` рядом — `invalid_input` до первого изменения. Нечитаемый файл состояния — ошибка, а не «поиска нет». Пока идёт поиск, экспорт и смена версии отвечают `busy`; в копии профиля моды включены обратно.
- Команды берут тот же замок, что запуск и копии миров; пока профиль в игре — `game_running`.

### Смена версии профиля
- Включённый мод игрока: есть сборка под новую версию — `update`; установленный файл подходит (по Modrinth или по `depends.minecraft`) — `keep`; иначе `disable`. Мод, чья библиотека выключается, тоже `disable`: без неё игра не запустится.
- Сначала копии миров, у которых нет свежей, и все загрузки, потом замена. Журнал лежит в `<gameDir>/.phase/version-change-<время>/` и пишется раньше каждого шага: сбой возвращает прежние файлы и версию, оборванная смена отменяется при следующем запуске лаунчера. Прежние файлы обновлённых модов удаляются после успеха, моды без новой сборки только выключаются.
- Ядро, свой мод и Companion прежней версии убираются, под новую их ставит запуск. До него они числятся отсутствующими. Выключенное игроком остаётся выключенным. Закреплённая версия загрузчика сбрасывается.
- Новые обязательные зависимости обновлённых модов не докачиваются: их назовёт разбор краша.

### Версии игры
- Java берётся из описания версии Mojang, кроме 1.17.x: там нужна 16, а моды собраны под 17, поэтому ставится Java 17.
- Файл игрока в `mods/`, который занял имя нашего мода (его нет в индексе, содержимое другое), лаунчер не перезаписывает и не удаляет, в том числе выключенный.
