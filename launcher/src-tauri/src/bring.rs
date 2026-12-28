//! Перенос миров и серверов из других установок Minecraft в профиль.
//!
//! Источник только читается. Мир копируется в `saves/.phase-bring-<мс>-<n>` профиля и переименовывается
//! в конце; сервера, которых в профиле нет, дописываются в `servers.dat` байт в байт.

use crate::backups;
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::nbt;
use crate::net;
use crate::paths::{is_safe_file_name, safe_subdir};
use crate::progress::Reporter;
use crate::util::now_ms;
use crate::{versions, worlds};
use serde::Serialize;
use std::collections::HashSet;
use std::fs::File;
use std::io::{self, Read, Write};
use std::path::{Component, Path, PathBuf};

pub const STAGE: &str = "bring";
const PREFIX: &str = ".phase-bring-";
/// Выбранная игроком папка: `folder:<путь>`.
const FOLDER_ID: &str = "folder:";
const LOCK_FILE: &str = "session.lock";
const MAX_INSTANCES: usize = 500;
const MAX_APPS: usize = 2000;
/// Начало имени папки данных Phase Core.
const OWN_DATA: &str = "app.phasecore.";
const MAX_WORLDS: usize = 300;
/// Сколько миров читаем за один ответ по всем установкам.
const MAX_WORLDS_TOTAL: usize = 1500;
/// Сколько файлов обходим ради размеров в списке: на один мир и на весь ответ.
const SIZE_PER_WORLD: usize = 50_000;
const SIZE_TOTAL: usize = 300_000;
const MAX_SERVERS: usize = 200;
/// Запас сверх размера миров, который должен остаться на диске.
const SPARE_BYTES: u64 = 256 << 20;

#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum SourceKind {
    Official,
    /// Сборка другого лаунчера.
    Launcher,
    /// Папка, выбранная игроком.
    Folder,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct BringWorld {
    pub folder: String,
    pub name: String,
    pub version: Option<String>,
    pub last_played: i64,
    /// `None` — файлов слишком много, чтобы считать ради списка.
    pub size_bytes: Option<u64>,
    pub icon: Option<String>,
    /// Мир новее версии профиля.
    pub newer: bool,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct BringSource {
    pub id: String,
    pub kind: SourceKind,
    pub name: String,
    /// Папка программы, в которой нашлась сборка: по ней игрок узнаёт свой лаунчер.
    pub origin: Option<String>,
    pub worlds: Vec<BringWorld>,
    pub servers: u32,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CopiedWorld {
    /// Папка в источнике.
    pub folder: String,
    /// Папка в `saves/` профиля; `None` — не скопирован.
    pub target: Option<String>,
    pub error: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct BringResult {
    pub worlds: Vec<CopiedWorld>,
    pub servers_added: u32,
}

/// Откуда искать: `%APPDATA%` и `%USERPROFILE%`.
pub struct Roots {
    pub appdata: Option<PathBuf>,
    pub home: Option<PathBuf>,
}

impl Roots {
    pub fn system() -> Self {
        let dir = |v: &str| std::env::var_os(v).map(PathBuf::from).filter(|p| p.is_absolute());
        Self { appdata: dir("APPDATA"), home: dir("USERPROFILE") }
    }
}

struct Source {
    id: String,
    kind: SourceKind,
    name: String,
    origin: Option<String>,
    saves: Option<PathBuf>,
    servers: Option<PathBuf>,
    /// Выбран один мир: соседние папки не трогаем.
    only: Option<String>,
}

impl Source {
    fn game(id: String, kind: SourceKind, name: String, game: &Path) -> Self {
        let saves = Some(game.join("saves")).filter(|p| p.is_dir());
        let servers = Some(game.join("servers.dat")).filter(|p| p.is_file());
        Self { id, kind, name, origin: None, saves, servers, only: None }
    }
}

/// Одно имя внутри папки: без разделителей, `:`, `..` и управляющих символов.
fn is_plain_name(name: &str) -> bool {
    !matches!(name, "" | "." | "..") && !name.contains(['/', '\\', ':']) && !name.chars().any(char::is_control)
}

/// Подпапки (без ссылок) по алфавиту.
fn subdirs(dir: &Path, limit: usize) -> Vec<String> {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return Vec::new();
    };
    let mut out: Vec<String> = entries
        .flatten()
        .filter(|e| e.file_type().is_ok_and(|t| t.is_dir()))
        .filter_map(|e| e.file_name().into_string().ok())
        .filter(|n| is_plain_name(n))
        .take(limit)
        .collect();
    out.sort();
    out
}

/// `name=` из `instance.cfg`.
fn instance_name(cfg: &Path) -> Option<String> {
    let mut text = String::new();
    File::open(cfg).ok()?.take(64 << 10).read_to_string(&mut text).ok()?;
    let name = text.lines().find_map(|l| l.strip_prefix("name="))?.trim();
    (!name.is_empty()).then(|| name.to_string())
}

/// Игровая папка сборки: внутри `.minecraft`, `minecraft` или сама папка сборки.
fn instance_game(instance: &Path) -> Option<PathBuf> {
    [instance.join(".minecraft"), instance.join("minecraft"), instance.to_path_buf()]
        .into_iter()
        .find(|g| g.join("saves").is_dir() || g.join("servers.dat").is_file())
}

/// Сборки других лаунчеров. Узнаём их по устройству папок, а не по именам программ:
/// `<программа>/instances/<сборка>`, `<программа>/profiles/<сборка>` или `<программа>/minecraft/instances/<сборка>`.
fn instances_in(root: &Path, prefix: &str, out: &mut Vec<Source>) {
    for app in subdirs(root, MAX_APPS) {
        // Свои профили — не чужая установка.
        if app.starts_with(OWN_DATA) {
            continue;
        }
        let dir = root.join(&app);
        // Windows не различает регистр: из двух написаний берётся первое найденное.
        let places = [&["instances", "Instances"][..], &["profiles"], &["minecraft/instances", "minecraft/Instances"]];
        for (n, names) in places.iter().enumerate() {
            let Some(place) = names.iter().map(|name| dir.join(name)).find(|p| p.is_dir()) else {
                continue;
            };
            for one in subdirs(&place, MAX_INSTANCES) {
                let instance = place.join(&one);
                let Some(game) = instance_game(&instance) else { continue };
                let name = instance_name(&instance.join("instance.cfg")).unwrap_or_else(|| one.clone());
                let mut source = Source::game(format!("{prefix}{n}:{app}/{one}"), SourceKind::Launcher, name, &game);
                source.origin = Some(app.clone());
                out.push(source);
            }
        }
    }
}

/// Установки, которые лаунчер находит сам; пустые отсеет список.
fn standard(roots: &Roots) -> Vec<Source> {
    let mut out = Vec::new();
    if let Some(appdata) = &roots.appdata {
        out.push(Source::game("official".into(), SourceKind::Official, "Minecraft".into(), &appdata.join(".minecraft")));
        instances_in(appdata, "a", &mut out);
    }
    if let Some(home) = &roots.home {
        instances_in(home, "h", &mut out);
    }
    out
}

fn is_world(dir: &Path) -> bool {
    dir.join("level.dat").is_file()
}

/// Папка игрока: один мир, игровая папка или сама `saves`.
fn custom(folder: &str) -> ApiResult<Source> {
    let path = Path::new(folder);
    if !path.is_absolute() || path.components().any(|c| matches!(c, Component::ParentDir)) {
        return Err(ApiError::invalid_input("Недопустимый путь к папке"));
    }
    if !path.is_dir() {
        return Err(ApiError::not_found("Папка не найдена"));
    }
    let name = path.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_else(|| folder.to_string());
    let id = format!("{FOLDER_ID}{folder}");
    let source = |saves: Option<PathBuf>, only| Source { id: id.clone(), kind: SourceKind::Folder, name: name.clone(), origin: None, saves, servers: None, only };
    if is_world(path) {
        let parent = path.parent().ok_or_else(|| ApiError::invalid_input("Недопустимый путь к папке"))?;
        return Ok(source(Some(parent.to_path_buf()), Some(name.clone())));
    }
    let game = Source::game(id.clone(), SourceKind::Folder, name.clone(), path);
    if game.saves.is_some() || game.servers.is_some() {
        return Ok(game);
    }
    if subdirs(path, MAX_WORLDS).iter().any(|d| is_world(&path.join(d))) {
        return Ok(source(Some(path.to_path_buf()), None));
    }
    Err(ApiError::not_found("В папке не нашлось ни миров, ни списка серверов"))
}

/// Id из запроса сверяется с найденным заново: пути из него не строятся.
fn resolve(roots: &Roots, id: &str) -> ApiResult<Source> {
    if let Some(folder) = id.strip_prefix(FOLDER_ID) {
        return custom(folder);
    }
    standard(roots).into_iter().find(|s| s.id == id).ok_or_else(|| ApiError::not_found("Установка не найдена"))
}

/// Размер папки без ссылок и junction; `None` — кончился запас `budget` файлов.
fn size_within(dir: &Path, budget: &mut usize) -> Option<u64> {
    let mut left = vec![dir.to_path_buf()];
    let mut sum = 0;
    while let Some(dir) = left.pop() {
        let Ok(entries) = std::fs::read_dir(dir) else {
            continue;
        };
        for e in entries.flatten() {
            *budget = budget.checked_sub(1)?;
            match e.file_type() {
                Ok(t) if t.is_dir() => left.push(e.path()),
                Ok(t) if t.is_file() => sum += e.metadata().map(|m| m.len()).unwrap_or(0),
                _ => {}
            }
        }
    }
    Some(sum)
}

fn list_source_worlds(source: &Source, mc: &str, total: &mut usize, left: &mut usize) -> Vec<BringWorld> {
    let Some(saves) = &source.saves else {
        return Vec::new();
    };
    let folders = match &source.only {
        Some(one) => vec![one.clone()],
        None => subdirs(saves, MAX_WORLDS.min(*left)),
    };
    *left = left.saturating_sub(folders.len());
    let mut out: Vec<BringWorld> = folders
        .into_iter()
        .filter_map(|folder| {
            let dir = saves.join(&folder);
            let root = nbt::read_file(&dir.join("level.dat")).ok()?;
            let (name, last_played, _, _, _, version) = worlds::parse_level(&root)?;
            let allowed = SIZE_PER_WORLD.min(*total);
            let mut budget = allowed;
            let size_bytes = size_within(&dir, &mut budget);
            *total -= allowed - budget;
            Some(BringWorld {
                newer: version.as_deref().is_some_and(|v| versions::world_is_newer(v, mc)),
                icon: worlds::read_small_png(&dir.join("icon.png")),
                folder,
                name,
                version,
                last_played,
                size_bytes,
            })
        })
        .collect();
    out.sort_by(|a, b| b.last_played.cmp(&a.last_played).then_with(|| a.folder.cmp(&b.folder)));
    out
}

/// Установки, где есть что переносить; `folder` — выбранная игроком папка, она первой.
pub fn sources(roots: &Roots, folder: Option<&str>, mc: &str) -> ApiResult<Vec<BringSource>> {
    let mut found: Vec<Source> = folder.map(custom).transpose()?.into_iter().collect();
    // Папка игрока может оказаться одной из найденных: второй раз её не показываем.
    let chosen = found.first().filter(|s| s.only.is_none()).map(|s| (s.saves.clone(), s.servers.clone()));
    found.extend(standard(roots).into_iter().filter(|s| chosen.as_ref().is_none_or(|c| *c != (s.saves.clone(), s.servers.clone()))));
    let (mut total, mut left) = (SIZE_TOTAL, MAX_WORLDS_TOTAL);
    Ok(found
        .into_iter()
        .filter_map(|s| {
            let worlds = list_source_worlds(&s, mc, &mut total, &mut left);
            let servers = s.servers.as_deref().and_then(|p| read_servers(p).ok()).map_or(0, |list| list.len() as u32);
            (!worlds.is_empty() || servers > 0).then_some(BringSource { id: s.id, kind: s.kind, name: s.name, origin: s.origin, worlds, servers })
        })
        .collect())
}

// ---------- серверы ----------

/// Адрес для сравнения: без регистра и порта по умолчанию.
fn address_key(address: &str) -> String {
    let lower = address.trim().to_ascii_lowercase();
    lower.strip_suffix(":25565").map(String::from).unwrap_or(lower)
}

struct Server {
    key: String,
    /// Запись из файла как есть.
    raw: Vec<u8>,
}

fn read_dat(path: &Path) -> anyhow::Result<(Vec<u8>, nbt::RawList)> {
    let meta = std::fs::symlink_metadata(path)?;
    if !meta.is_file() || meta.len() > 32 << 20 {
        anyhow::bail!("недопустимый файл");
    }
    let data = std::fs::read(path)?;
    let list = nbt::raw_list(&data, "servers")?;
    Ok((data, list))
}

/// Адрес записи и признак «не из списка» (прямое подключение игра хранит со скрытым флагом).
fn server_entry(raw: &[u8]) -> Option<(String, bool)> {
    // Запись — тело структуры; разбираем как безымянный корень.
    let root = nbt::parse(&[&[10, 0, 0], raw].concat()).ok()?;
    let address = root.get("ip")?.as_str()?.trim();
    let valid = !address.is_empty() && address.len() <= 255 && !address.chars().any(char::is_control);
    let hidden = root.get("hidden").and_then(nbt::Nbt::as_i64).unwrap_or(0) != 0;
    valid.then(|| (address_key(address), hidden))
}

/// Серверы источника, которые стоит переносить: видимые, по одному на адрес.
fn read_servers(path: &Path) -> anyhow::Result<Vec<Server>> {
    let (data, list) = read_dat(path)?;
    let mut seen = HashSet::new();
    Ok(list
        .items
        .into_iter()
        .filter_map(|range| {
            let raw = data[range].to_vec();
            let (key, hidden) = server_entry(&raw)?;
            (!hidden && seen.insert(key.clone())).then_some(Server { key, raw })
        })
        .take(MAX_SERVERS)
        .collect())
}

/// Новое содержимое `servers.dat` профиля и число добавленных; `None` — добавлять нечего.
fn merged_servers(game_dir: &Path, source: &Path) -> ApiResult<Option<(Vec<u8>, u32)>> {
    let incoming = read_servers(source)
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Не удалось прочитать список серверов источника: {e}")))?;
    let target = game_dir.join("servers.dat");
    let broken = |e: anyhow::Error| {
        ApiError::new(ErrorCode::Io, format!("Список серверов профиля не читается, он оставлен как есть: {e}"))
    };
    let (data, list) = match std::fs::symlink_metadata(&target) {
        // Пустой список: корень с одним закрывающим тегом.
        Err(e) if e.kind() == io::ErrorKind::NotFound => {
            (vec![10, 0, 0, 0], nbt::RawList { root_end: 3, ..Default::default() })
        }
        _ => read_dat(&target).map_err(broken)?,
    };
    let mut known: HashSet<String> =
        list.items.iter().filter_map(|r| server_entry(&data[r.clone()])).map(|(k, _)| k).collect();
    let room = MAX_SERVERS.saturating_sub(list.items.len());
    let added: Vec<Server> = incoming.into_iter().filter(|s| known.insert(s.key.clone())).take(room).collect();
    if added.is_empty() {
        return Ok(None);
    }
    let count = ((list.items.len() + added.len()) as i32).to_be_bytes();
    // Где начинается список и где он кончается в прежнем файле.
    let (head, tail) = match list.at {
        Some(at) => (at, list.items.last().map_or(at + 5, |r| r.end)),
        None => (list.root_end, list.root_end),
    };
    let mut out = data[..head].to_vec();
    if list.at.is_none() {
        out.extend([9, 0, 7]);
        out.extend(b"servers");
    }
    out.push(10);
    out.extend(count);
    if let Some(at) = list.at {
        out.extend(&data[at + 5..tail]);
    }
    added.iter().for_each(|s| out.extend(&s.raw));
    out.extend(&data[tail..]);
    Ok(Some((out, added.len() as u32)))
}

// ---------- копирование ----------

/// Временная папка переноса, оставшаяся после падения.
pub fn is_leftover(name: &str) -> bool {
    name.strip_prefix(PREFIX)
        .is_some_and(|r| !r.is_empty() && r.bytes().all(|b| b.is_ascii_digit() || b == b'-'))
}

/// Мир не открыт игрой. Замок только на чтение и держится, пока жив файл: игра мир в это время не откроет.
pub(crate) fn lock_world(world: &Path) -> ApiResult<Option<File>> {
    let busy = || ApiError::new(ErrorCode::GameRunning, "Мир открыт в игре. Закрой его и повтори");
    match File::open(world.join(LOCK_FILE)) {
        Ok(f) => f.try_lock_shared().map(|()| Some(f)).map_err(|_| busy()),
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(None),
        Err(_) => Err(busy()),
    }
}

/// Имя папки в профиле: такое, чтобы мир был виден в списке и годился для копий.
pub(crate) fn target_name(source: &str) -> String {
    let mut name: String = source
        .chars()
        .map(|c| if c.is_control() || r#"/\:<>"|?*"#.contains(c) { '_' } else { c })
        .collect();
    while name.contains("..") {
        name = name.replace("..", ".");
    }
    // Место под « (N)».
    while name.len() > 180 {
        name.pop();
    }
    let name = name.trim().trim_start_matches('.').trim_end_matches(['.', ' ']).trim_start();
    if name.is_empty() {
        "World".to_string()
    } else if backups::is_windows_special(name) {
        format!("_{name}")
    } else {
        name.to_string()
    }
}

/// `name`, а если занято — `name (2)` и дальше.
pub(crate) fn free_name(saves: &Path, name: &str) -> String {
    std::iter::once(name.to_string())
        .chain((2..).map(|n| format!("{name} ({n})")))
        .find(|c| std::fs::symlink_metadata(saves.join(c)).is_err())
        .unwrap_or_else(|| name.to_string())
}

struct Ready {
    folder: String,
    files: Vec<backups::Entry>,
    _lock: Option<File>,
}

/// Проверяет мир и составляет список файлов.
fn open_world(source: &Source, folder: &str) -> ApiResult<Ready> {
    let missing = || ApiError::not_found("Мир не найден");
    let saves = source.saves.as_ref().ok_or_else(missing)?;
    if source.only.as_ref().is_some_and(|one| one != folder) {
        return Err(missing());
    }
    let dir = saves.join(folder);
    if !std::fs::symlink_metadata(&dir).is_ok_and(|m| m.is_dir()) || !is_world(&dir) {
        return Err(missing());
    }
    let lock = lock_world(&dir)?;
    let mut files = Vec::new();
    backups::walk(&dir, "", &mut files)?;
    Ok(Ready { folder: folder.to_string(), files, _lock: lock })
}

pub(crate) fn copy_files(files: &[backups::Entry], to: &Path, mut tick: impl FnMut(u64)) -> io::Result<()> {
    let mut buf = vec![0u8; 1 << 18];
    for f in files {
        let target = to.join(&f.name);
        if let Some(parent) = target.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let context = |e: io::Error| io::Error::new(e.kind(), format!("{}: {e}", f.name));
        let mut from = File::open(&f.path).map_err(context)?;
        let mut out = File::create_new(&target).map_err(context)?;
        loop {
            let n = from.read(&mut buf).map_err(context)?;
            if n == 0 {
                break;
            }
            out.write_all(&buf[..n]).map_err(context)?;
            tick(n as u64);
        }
    }
    Ok(())
}

/// Свободное место на диске папки; `None` — узнать не удалось.
#[cfg(windows)]
pub(crate) fn free_space(dir: &Path) -> Option<u64> {
    use std::os::windows::ffi::OsStrExt;
    let wide: Vec<u16> = dir.as_os_str().encode_wide().chain([0]).collect();
    let mut free = 0u64;
    // SAFETY: строка с нулём на конце живёт весь вызов, `free` — своя переменная, остальное не нужно.
    let ok = unsafe {
        windows_sys::Win32::Storage::FileSystem::GetDiskFreeSpaceExW(
            wide.as_ptr(),
            &mut free,
            std::ptr::null_mut(),
            std::ptr::null_mut(),
        )
    };
    (ok != 0).then_some(free)
}

#[cfg(not(windows))]
pub(crate) fn free_space(_dir: &Path) -> Option<u64> {
    None
}

pub(crate) fn check_space(need: u64, free: Option<u64>) -> ApiResult<()> {
    match free {
        Some(free) if need > 0 && free < need.saturating_add(SPARE_BYTES) => Err(ApiError::new(
            ErrorCode::Io,
            format!("Не хватает места на диске: нужно {} МБ, свободно {} МБ", (need + SPARE_BYTES) >> 20, free >> 20),
        )),
        _ => Ok(()),
    }
}

/// Вызывать под `backups::begin()`, когда профиль не в игре.
pub fn copy(
    roots: &Roots,
    source: &str,
    game_dir: &Path,
    folders: &[String],
    servers: bool,
    rep: &dyn Reporter,
) -> ApiResult<BringResult> {
    if folders.len() > MAX_WORLDS || !folders.iter().all(|f| is_plain_name(f)) {
        return Err(ApiError::invalid_input("Недопустимое имя мира"));
    }
    let source = resolve(roots, source)?;
    // Всё, что может отменить перенос целиком, — до первого изменения в профиле.
    let merged = match &source.servers {
        Some(from) if servers => merged_servers(game_dir, from)?,
        _ => None,
    };
    let mut seen = HashSet::new();
    let opened: Vec<(&String, ApiResult<Ready>)> =
        folders.iter().filter(|f| seen.insert(f.as_str())).map(|f| (f, open_world(&source, f))).collect();
    let total: u64 = opened.iter().filter_map(|(_, w)| w.as_ref().ok()).flat_map(|w| &w.files).map(|f| f.len).sum();

    let saves = if opened.is_empty() {
        None
    } else {
        let saves = safe_subdir(game_dir, &["saves"], true)?.ok_or_else(|| ApiError::not_found("Папка миров не найдена"))?;
        for name in subdirs(&saves, usize::MAX).into_iter().filter(|n| is_leftover(n)) {
            let _ = std::fs::remove_dir_all(saves.join(name));
        }
        check_space(total, free_space(&saves))?;
        Some(saves)
    };

    let mut servers_added = 0;
    if let Some((data, added)) = merged {
        std::fs::create_dir_all(game_dir)?;
        net::write_atomic(&game_dir.join("servers.dat"), &data)?;
        servers_added = added;
    }

    let mut out = Vec::new();
    let (mut done, mut shown) = (0u64, u64::MAX);
    let stamp = now_ms();
    for (n, (folder, world)) in opened.into_iter().enumerate() {
        let Some(saves) = &saves else { break };
        let result = world.and_then(|world| {
            let temp = saves.join(format!("{PREFIX}{stamp}-{n}"));
            std::fs::create_dir(&temp)?;
            let copied = copy_files(&world.files, &temp, |bytes| {
                done += bytes;
                let percent = done * 100 / total.max(1);
                if percent != shown {
                    shown = percent;
                    rep.report(STAGE, done.min(total), total, &world.folder);
                }
            })
            .and_then(|()| {
                let mut name = target_name(&world.folder);
                if !is_safe_file_name(&name) {
                    name = "World".to_string();
                }
                let name = free_name(saves, &name);
                std::fs::rename(&temp, saves.join(&name)).map(|()| name)
            });
            if copied.is_err() {
                // Своя временная папка этого мира.
                let _ = std::fs::remove_dir_all(&temp);
            }
            Ok(copied?)
        });
        out.push(match result {
            Ok(target) => CopiedWorld { folder: folder.clone(), target: Some(target), error: None },
            Err(e) => CopiedWorld { folder: folder.clone(), target: None, error: Some(e.message) },
        });
    }
    Ok(BringResult { worlds: out, servers_added })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::nbt::tests::{named, s};
    use crate::util::TempDir;
    use std::collections::BTreeMap;

    struct Silent;
    impl Reporter for Silent {
        fn report(&self, _: &str, _: u64, _: u64, _: &str) {}
    }

    fn level(name: &str, version: &str) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 10, "Data");
        named(&mut b, 8, "LevelName");
        s(&mut b, name);
        named(&mut b, 4, "LastPlayed");
        b.extend(7i64.to_be_bytes());
        named(&mut b, 10, "Version");
        named(&mut b, 8, "Name");
        s(&mut b, version);
        b.extend([0, 0, 0]);
        b
    }

    fn world(saves: &Path, folder: &str, version: &str) -> PathBuf {
        let dir = saves.join(folder);
        std::fs::create_dir_all(dir.join("region")).unwrap();
        std::fs::write(dir.join("level.dat"), level(folder, version)).unwrap();
        std::fs::write(dir.join("region/r.0.0.mca"), folder.repeat(100)).unwrap();
        std::fs::write(dir.join(LOCK_FILE), "\u{2603}").unwrap();
        dir
    }

    fn entry(name: &str, ip: &str, hidden: bool) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 8, "name");
        // Значок в кодировке Java: не UTF-8, пересборка файла его испортила бы.
        let name = [name.as_bytes(), &[0xed, 0xa0, 0xbd, 0xed, 0xb8, 0x80]].concat();
        b.extend((name.len() as u16).to_be_bytes());
        b.extend(name);
        named(&mut b, 8, "ip");
        s(&mut b, ip);
        named(&mut b, 1, "hidden");
        b.push(hidden as u8);
        b.push(0);
        b
    }

    fn servers_dat(entries: &[Vec<u8>]) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 9, "servers");
        b.push(10);
        b.extend((entries.len() as i32).to_be_bytes());
        entries.iter().for_each(|e| b.extend(e));
        named(&mut b, 8, "extra");
        s(&mut b, "kept");
        b.push(0);
        b
    }

    /// Все файлы папки с содержимым.
    fn snapshot(dir: &Path) -> BTreeMap<PathBuf, Vec<u8>> {
        let mut out = BTreeMap::new();
        for e in std::fs::read_dir(dir).unwrap().flatten() {
            if e.path().is_dir() {
                out.extend(snapshot(&e.path()));
                out.insert(e.path(), Vec::new());
            } else {
                out.insert(e.path(), std::fs::read(e.path()).unwrap());
            }
        }
        out
    }

    fn roots(d: &TempDir) -> Roots {
        Roots { appdata: Some(d.path().join("appdata")), home: Some(d.path().join("home")) }
    }

    #[test]
    fn finds_other_installations_by_their_layout() {
        let d = TempDir::new("bring-find");
        let appdata = d.path().join("appdata");
        world(&appdata.join(".minecraft/saves"), "Old", "1.20.1");
        let pack = appdata.join("SomeApp/instances/pack");
        world(&pack.join("minecraft/saves"), "New", "1.21.4");
        std::fs::write(pack.join("instance.cfg"), "[General]\r\nname=Моя сборка\r\n").unwrap();
        world(&appdata.join("SomeApp2/profiles/A/saves"), "M", "25w14a");
        world(&appdata.join("com.example.app/profiles/B/saves"), "T", "1.21.1");
        let deep = d.path().join("home/other/minecraft/Instances/C");
        std::fs::create_dir_all(&deep).unwrap();
        std::fs::write(deep.join("servers.dat"), servers_dat(&[entry("a", "a.net", false), entry("h", "h.net", true)])).unwrap();
        std::fs::create_dir_all(appdata.join("SomeApp2/profiles/empty/saves")).unwrap();
        // профили самого Phase Core и папки без игры в список не попадают
        world(&appdata.join("app.phasecore.launcher/profiles/mine/saves"), "Mine", "1.21.1");
        std::fs::create_dir_all(appdata.join("Browser/Profiles/x")).unwrap();

        let found = sources(&roots(&d), None, "1.21.1").unwrap();
        let ids: Vec<&str> = found.iter().map(|s| s.id.as_str()).collect();
        assert_eq!(ids, ["official", "a0:SomeApp/pack", "a1:SomeApp2/A", "a1:com.example.app/B", "h2:other/C"]);
        assert_eq!((found[1].name.as_str(), found[1].origin.as_deref()), ("Моя сборка", Some("SomeApp")));
        assert_eq!(found[0].origin, None);
        assert_eq!(found[4].servers, 1);
        assert!(!found[0].worlds[0].newer && found[1].worlds[0].newer && found[2].worlds[0].newer && !found[3].worlds[0].newer);
        assert!(found[0].worlds[0].size_bytes.unwrap() > 300);
        assert_eq!(serde_json::to_value(&found[4]).unwrap()["kind"], "launcher");
        let mut budget = 1;
        assert!(size_within(&appdata, &mut budget).is_none());

        // выбранная вручную папка из того же списка показывается один раз
        let again = sources(&roots(&d), appdata.join(".minecraft").to_str(), "1.21.1").unwrap();
        assert_eq!((again.len(), again[0].kind), (5, SourceKind::Folder));
        assert!(again.iter().all(|s| s.id != "official"));
    }

    #[test]
    fn the_chosen_folder_may_be_a_game_saves_or_one_world() {
        let d = TempDir::new("bring-custom");
        let game = d.path().join("game");
        let one = world(&game.join("saves"), "One", "1.21.1");
        world(&game.join("saves"), "Two", "1.21.1");
        let none = Roots { appdata: None, home: None };
        let names = |p: &Path| -> Vec<String> {
            let found = sources(&none, Some(p.to_str().unwrap()), "1.21.1").unwrap();
            found[0].worlds.iter().map(|w| w.folder.clone()).collect()
        };
        assert_eq!(names(&game), ["One", "Two"]);
        assert_eq!(names(&game.join("saves")), ["One", "Two"]);
        assert_eq!(names(&one), ["One"]);
        // Выбран один мир: соседний через него не взять.
        let profile = d.path().join("profile");
        let id = format!("folder:{}", one.display());
        let r = copy(&none, &id, &profile, &["Two".to_string()], false, &Silent).unwrap();
        assert!(r.worlds[0].target.is_none() && !profile.join("saves/Two").exists());
        for bad in ["relative/dir", "", &format!("{}/../game", game.display())] {
            assert!(sources(&none, Some(bad), "1.21.1").is_err(), "{bad}");
        }
        std::fs::create_dir_all(d.path().join("nothing")).unwrap();
        assert!(sources(&none, Some(d.path().join("nothing").to_str().unwrap()), "1.21.1").is_err());
        assert!(copy(&none, "official", &profile, &[], false, &Silent).is_err());
    }

    #[test]
    fn copies_without_touching_the_source_and_keeps_taken_names() {
        let d = TempDir::new("bring-copy");
        let src = d.path().join("appdata/.minecraft");
        world(&src.join("saves"), "Мир", "1.21.1");
        let busy = world(&src.join("saves"), "Busy", "1.21.1");
        std::fs::write(src.join("servers.dat"), servers_dat(&[entry("a", "A.net:25565", false), entry("b", "b.net", false)])).unwrap();
        let profile = d.path().join("profile");
        world(&profile.join("saves"), "Мир", "1.21.1");
        std::fs::create_dir_all(profile.join("saves/.phase-bring-1-0/x")).unwrap();
        let own = entry("mine", "a.NET", true);
        std::fs::write(profile.join("servers.dat"), servers_dat(std::slice::from_ref(&own))).unwrap();
        let before = snapshot(&src);
        let holder = File::options().read(true).write(true).open(busy.join(LOCK_FILE)).unwrap();
        holder.lock().unwrap();

        let ask: Vec<String> = ["Мир", "Busy", "Нет", "Мир"].map(String::from).to_vec();
        let r = copy(&roots(&d), "official", &profile, &ask, true, &Silent).unwrap();
        drop(holder);
        assert_eq!(r.worlds.len(), 3);
        assert_eq!(r.worlds[0].target.as_deref(), Some("Мир (2)"));
        assert!(r.worlds[1].target.is_none() && r.worlds[1].error.as_ref().unwrap().contains("открыт"));
        assert!(r.worlds[2].target.is_none());
        let copied = profile.join("saves/Мир (2)");
        assert!(copied.join("level.dat").is_file() && copied.join("region/r.0.0.mca").is_file());
        assert!(!copied.join(LOCK_FILE).exists());
        assert_eq!(snapshot(&src), before);
        let left = subdirs(&profile.join("saves"), 100);
        assert_eq!(left, ["Мир", "Мир (2)"]);
        // Свой сервер и прочее в файле — байт в байт, дописан только b.net.
        assert_eq!(r.servers_added, 1);
        assert_eq!(std::fs::read(profile.join("servers.dat")).unwrap(), servers_dat(&[own, entry("b", "b.net", false)]));
        let again = copy(&roots(&d), "official", &profile, &[], true, &Silent).unwrap();
        assert_eq!(again.servers_added, 0);
    }

    #[test]
    fn servers_go_into_a_missing_or_empty_list() {
        let d = TempDir::new("bring-servers");
        let src = d.path().join("src.dat");
        std::fs::write(&src, servers_dat(&[entry("b", "b.net", false)])).unwrap();
        let mut empty = Vec::new();
        named(&mut empty, 10, "");
        named(&mut empty, 9, "servers");
        empty.extend([0, 0, 0, 0, 0, 0]);
        for start in [None, Some(empty), Some(vec![10, 0, 0, 0])] {
            let game = d.path().join(format!("g{}", start.as_ref().map_or(0, Vec::len)));
            std::fs::create_dir_all(&game).unwrap();
            if let Some(data) = start {
                std::fs::write(game.join("servers.dat"), data).unwrap();
            }
            let (out, added) = merged_servers(&game, &src).unwrap().unwrap();
            assert_eq!(added, 1);
            std::fs::write(game.join("servers.dat"), out).unwrap();
            let list = crate::worlds::list_servers(&game);
            assert_eq!(list.len(), 1);
            assert_eq!(list[0].address, "b.net");
        }
    }

    #[test]
    fn a_broken_server_list_is_not_overwritten_and_bad_names_are_refused() {
        let d = TempDir::new("bring-broken");
        let src = d.path().join("appdata/.minecraft");
        world(&src.join("saves"), "W", "1.21.1");
        std::fs::write(src.join("servers.dat"), servers_dat(&[entry("b", "b.net", false)])).unwrap();
        let profile = d.path().join("profile");
        std::fs::create_dir_all(&profile).unwrap();
        for broken in [&b"garbage"[..], b"", &servers_dat(&[entry("a", "a.net", false)])[..20]] {
            std::fs::write(profile.join("servers.dat"), broken).unwrap();
            assert!(copy(&roots(&d), "official", &profile, &["W".to_string()], true, &Silent).is_err());
            assert_eq!(std::fs::read(profile.join("servers.dat")).unwrap(), broken);
            assert!(!profile.join("saves").exists(), "ничего не начато");
        }
        for bad in ["..", ".", "../W", "a/b", "a\\b", "C:\\x", ""] {
            assert!(copy(&roots(&d), "official", &profile, &[bad.to_string()], false, &Silent).is_err(), "{bad}");
        }
        for bad in ["a0:SomeApp/..", "a1:../x", "nothing"] {
            assert!(copy(&roots(&d), bad, &profile, &[], false, &Silent).is_err(), "{bad}");
        }
    }

    #[test]
    fn names_and_space() {
        assert_eq!(target_name("Wait.. what?"), "Wait. what_");
        assert_eq!(target_name(".hidden. "), "hidden");
        assert_eq!(target_name("CON"), "_CON");
        assert_eq!(target_name(" . "), "World");
        for name in [target_name(&"я".repeat(200)), target_name("a:b"), target_name("...")] {
            assert!(is_safe_file_name(&name), "{name}");
        }
        assert!(is_leftover(".phase-bring-12-0") && !is_leftover(".phase-bring-") && !is_leftover(".phase-bring-x"));
        assert!(check_space(1, Some(SPARE_BYTES)).is_err());
        assert!(check_space(1, Some(SPARE_BYTES + 1)).is_ok());
        assert!(check_space(1, None).is_ok() && check_space(0, Some(0)).is_ok());
        #[cfg(windows)]
        assert!(free_space(&std::env::temp_dir()).is_some_and(|n| n > 0));
    }
}
