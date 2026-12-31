//! Копии миров: `<gameDir>/phase-backups/<папка мира>/<мс>-<вид>.zip`.
//!
//! Мир читается целиком, кроме `session.lock`; откат сначала сохраняет текущее состояние, затем
//! распаковывает копию рядом и меняет папки местами, поэтому сбой на любом шаге мир не портит.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::paths::{is_safe_file_name, safe_subdir};
use anyhow::{Context, Result};
use serde::Serialize;
use std::fs::File;
use std::io::{self, BufReader, BufWriter, Read, Write};
use std::path::{Component, Path, PathBuf};
use std::sync::{Mutex, MutexGuard, TryLockError};
use std::time::{Duration, UNIX_EPOCH};
use zip::write::SimpleFileOptions;

pub const BACKUP_EVENT: &str = "backup://progress";
const ROOT: &str = "phase-backups";
const LOCK_FILE: &str = "session.lock";
/// `saves/.phase-restore-<мс>` — распакованная копия, `saves/.phase-old-<мс>-<мир>` — мир на время замены.
const FRESH_PREFIX: &str = ".phase-restore-";
const OLD_PREFIX: &str = ".phase-old-";
/// Сколько автоматических и защитных копий одного мира храним. Ручные не удаляем никогда.
const KEEP_AUTO: usize = 3;
const MAX_FILES: usize = 400_000;

static OPERATION: Mutex<()> = Mutex::new(());

#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum BackupKind {
    /// Сделал игрок.
    Manual,
    /// Перед обновлением модов.
    Auto,
    /// Состояние мира перед откатом.
    Restore,
}

impl BackupKind {
    fn tag(self) -> &'static str {
        match self {
            Self::Manual => "manual",
            Self::Auto => "auto",
            Self::Restore => "restore",
        }
    }
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct WorldBackup {
    /// Папка мира в `saves/`. Самого мира уже может не быть.
    pub world: String,
    pub id: String,
    pub created_at: i64,
    pub kind: BackupKind,
    pub size_bytes: u64,
}

#[derive(Serialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct BackupProgress {
    pub profile_id: String,
    pub world: String,
    pub current: u64,
    pub total: u64,
}

/// Одна операция с копиями за раз; пока она идёт, игру запускать нельзя.
/// Второй открытый лаунчер видит то же: замок ещё и на файле, а при падении его снимает Windows.
pub fn begin() -> ApiResult<Operation> {
    let busy = || ApiError::busy("Подожди: лаунчер сейчас копирует мир");
    let local = match OPERATION.try_lock() {
        Ok(g) => g,
        Err(TryLockError::Poisoned(p)) => p.into_inner(),
        Err(TryLockError::WouldBlock) => return Err(busy()),
    };
    let shared = File::options()
        .create(true)
        .truncate(false)
        .write(true)
        .open(std::env::temp_dir().join("phase-core-worlds.lock"))
        .ok();
    if let Some(Err(std::fs::TryLockError::WouldBlock)) = shared.as_ref().map(File::try_lock) {
        return Err(busy());
    }
    Ok(Operation { _shared: shared, _local: local })
}

/// Право на операцию с мирами; снимается само.
pub struct Operation {
    _shared: Option<File>,
    _local: MutexGuard<'static, ()>,
}

fn parse_id(id: &str) -> Option<(i64, BackupKind)> {
    let (ms, tag) = id.split_once('-')?;
    if !(1..=16).contains(&ms.len()) || !ms.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    let kind = [BackupKind::Manual, BackupKind::Auto, BackupKind::Restore].into_iter().find(|k| k.tag() == tag)?;
    Some((ms.parse().ok()?, kind))
}

/// Имена, которые Windows понимает иначе, чем записано: `CON`, `NUL.x`, `мир.` = `мир`.
pub(crate) fn is_windows_special(name: &str) -> bool {
    let stem = name.split('.').next().unwrap_or(name).trim_end().to_ascii_uppercase();
    let numbered = |p: &str| stem.strip_prefix(p).is_some_and(|n| matches!(n.as_bytes(), [b'1'..=b'9']));
    name.ends_with('.') || matches!(stem.as_str(), "CON" | "PRN" | "AUX" | "NUL") || numbered("COM") || numbered("LPT")
}

fn check_world(world: &str) -> ApiResult<()> {
    if is_safe_file_name(world) && !is_windows_special(world) {
        Ok(())
    } else {
        Err(ApiError::invalid_input("Недопустимое имя мира"))
    }
}

pub(crate) fn world_dir(game_dir: &Path, world: &str) -> ApiResult<Option<PathBuf>> {
    check_world(world)?;
    Ok(safe_subdir(game_dir, &["saves", world], false)?)
}

fn backup_file(game_dir: &Path, world: &str, id: &str) -> ApiResult<PathBuf> {
    check_world(world)?;
    parse_id(id).ok_or_else(|| ApiError::invalid_input("Недопустимая копия"))?;
    let missing = || ApiError::not_found("Копия не найдена");
    let dir = safe_subdir(game_dir, &[ROOT, world], false)?.ok_or_else(missing)?;
    let file = dir.join(format!("{id}.zip"));
    crate::paths::regular_file_len(&file).ok_or_else(missing)?;
    Ok(file)
}

fn list_world(game_dir: &Path, world: &str) -> Vec<WorldBackup> {
    let Ok(Some(dir)) = safe_subdir(game_dir, &[ROOT, world], false) else {
        return Vec::new();
    };
    let Ok(entries) = std::fs::read_dir(dir) else {
        return Vec::new();
    };
    let mut out: Vec<WorldBackup> = entries
        .flatten()
        .filter_map(|e| {
            let name = e.file_name().to_string_lossy().to_string();
            let id = name.strip_suffix(".zip")?;
            let (created_at, kind) = parse_id(id)?;
            Some(WorldBackup {
                world: world.to_string(),
                id: id.to_string(),
                created_at,
                kind,
                size_bytes: crate::paths::regular_file_len(&e.path())?,
            })
        })
        .collect();
    out.sort_by_key(|b| std::cmp::Reverse(b.created_at));
    out
}

/// Доводит до конца откат, прерванный падением лаунчера: мир, оставшийся без места, возвращается,
/// недоделанные файлы удаляются. Вызывать только под `begin()`: тогда их точно никто не пишет.
pub fn recover(game_dir: &Path) {
    if let Ok(Some(saves)) = safe_subdir(game_dir, &["saves"], false) {
        for name in dir_names(&saves) {
            let path = saves.join(&name);
            if let Some((_, world)) = name.strip_prefix(OLD_PREFIX).and_then(|r| r.split_once('-')) {
                let target = saves.join(world);
                if check_world(world).is_ok() && std::fs::symlink_metadata(&target).is_err() {
                    let _ = std::fs::rename(&path, &target);
                } else if check_world(world).is_ok() {
                    // Замена успела пройти, а прежнее состояние уже лежит копией `restore`.
                    let _ = std::fs::remove_dir_all(&path);
                }
            } else if name.strip_prefix(FRESH_PREFIX).is_some_and(|n| n.bytes().all(|b| b.is_ascii_digit()))
                || crate::bring::is_leftover(&name)
            {
                let _ = std::fs::remove_dir_all(&path);
            }
        }
    }
    if let Ok(Some(root)) = safe_subdir(game_dir, &[ROOT], false) {
        for world in dir_names(&root).into_iter().filter(|w| check_world(w).is_ok()) {
            let Ok(Some(dir)) = safe_subdir(&root, &[&world], false) else { continue };
            for name in dir_names(&dir) {
                if name.strip_suffix(".part").and_then(parse_id).is_some() {
                    let _ = std::fs::remove_file(dir.join(name));
                }
            }
        }
    }
}

fn dir_names(dir: &Path) -> Vec<String> {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return Vec::new();
    };
    entries.flatten().filter_map(|e| e.file_name().into_string().ok()).collect()
}

/// Все копии профиля, новые сверху.
pub fn list(game_dir: &Path) -> Vec<WorldBackup> {
    let Ok(Some(root)) = safe_subdir(game_dir, &[ROOT], false) else {
        return Vec::new();
    };
    let Ok(entries) = std::fs::read_dir(root) else {
        return Vec::new();
    };
    let mut out: Vec<WorldBackup> = entries
        .flatten()
        .map(|e| e.file_name().to_string_lossy().to_string())
        .filter(|w| is_safe_file_name(w))
        .flat_map(|w| list_world(game_dir, &w))
        .collect();
    out.sort_by_key(|b| std::cmp::Reverse(b.created_at));
    out
}

/// Мир открыт игрой (любой, не только запущенной отсюда): `session.lock` занят.
pub(crate) fn in_use(world: &Path) -> bool {
    match File::options().read(true).write(true).open(world.join(LOCK_FILE)) {
        Ok(f) => f.try_lock().is_err(),
        // Файл не открывается — значит, его кто-то держит: лучше отказать, чем задеть живой мир.
        Err(e) => e.kind() != io::ErrorKind::NotFound,
    }
}

pub(crate) struct Entry {
    pub(crate) path: PathBuf,
    /// Относительный путь через `/`.
    pub(crate) name: String,
    pub(crate) len: u64,
}

/// Файлы мира. Ссылки и junction не раскрываются: они вели бы за пределы мира.
pub(crate) fn walk(dir: &Path, prefix: &str, out: &mut Vec<Entry>) -> Result<()> {
    for e in std::fs::read_dir(dir).with_context(|| dir.display().to_string())? {
        let e = e?;
        let name = e
            .file_name()
            .into_string()
            .map_err(|n| anyhow::anyhow!("имя файла не читается: {}", n.to_string_lossy()))?;
        let meta = std::fs::symlink_metadata(e.path())?;
        let rel = format!("{prefix}{name}");
        if meta.file_type().is_symlink() {
            continue;
        }
        if meta.is_dir() {
            walk(&e.path(), &format!("{rel}/"), out)?;
        } else if rel != LOCK_FILE {
            if out.len() >= MAX_FILES {
                anyhow::bail!("в мире слишком много файлов");
            }
            out.push(Entry { path: e.path(), name: rel, len: meta.len() });
        }
    }
    Ok(())
}

fn copy_counted(from: &mut impl Read, to: &mut impl Write, buf: &mut [u8], mut tick: impl FnMut(u64)) -> io::Result<u64> {
    let mut sum = 0;
    loop {
        let n = from.read(buf)?;
        if n == 0 {
            return Ok(sum);
        }
        to.write_all(&buf[..n])?;
        sum += n as u64;
        tick(n as u64);
    }
}

/// Архив из файлов мира; `prefix` — папка внутри архива (`имя/`) или пусто.
pub(crate) fn write_zip(files: &[Entry], prefix: &str, target: &Path, progress: &mut dyn FnMut(u64, u64)) -> Result<()> {
    if !files.iter().any(|f| f.name == "level.dat") {
        anyhow::bail!(ApiError::not_found("В папке нет мира: не найден level.dat"));
    }
    let total: u64 = files.iter().map(|f| f.len).sum();
    let mut done = 0;
    let mut buf = vec![0u8; 1 << 18];
    let mut zip = zip::ZipWriter::new(BufWriter::with_capacity(1 << 20, File::create_new(target)?));
    // Чанки уже сжаты игрой: быстрого уровня хватает, чтобы убрать пустоты в файлах регионов.
    let opts = SimpleFileOptions::default()
        .compression_method(zip::CompressionMethod::Deflated)
        .compression_level(Some(1));
    for f in files {
        let mut src = BufReader::new(File::open(&f.path).with_context(|| f.name.clone())?);
        zip.start_file(format!("{prefix}{}", f.name), opts.large_file(f.len >= u32::MAX as u64))?;
        copy_counted(&mut src, &mut zip, &mut buf, |n| {
            done += n;
            progress(done.min(total), total);
        })
        .with_context(|| f.name.clone())?;
    }
    let out = zip.finish()?.into_inner().map_err(|e| e.into_error())?;
    out.sync_all()?;
    Ok(())
}

fn prune(game_dir: &Path, world: &str, kind: BackupKind) {
    if kind == BackupKind::Manual {
        return;
    }
    for old in list_world(game_dir, world).into_iter().filter(|b| b.kind == kind).skip(KEEP_AUTO) {
        if let Ok(file) = backup_file(game_dir, world, &old.id) {
            let _ = std::fs::remove_file(file);
        }
    }
}

pub fn create(
    game_dir: &Path,
    world: &str,
    kind: BackupKind,
    now: i64,
    progress: &mut dyn FnMut(u64, u64),
) -> ApiResult<WorldBackup> {
    let src = world_dir(game_dir, world)?.ok_or_else(|| ApiError::not_found("Мир не найден"))?;
    if in_use(&src) {
        return Err(ApiError::new(ErrorCode::GameRunning, "Мир открыт в игре. Закрой его и повтори"));
    }
    let dir = safe_subdir(game_dir, &[ROOT, world], true)?.ok_or_else(|| ApiError::not_found("Папка копий не найдена"))?;
    let mut ms = now.max(0);
    while std::fs::symlink_metadata(dir.join(format!("{ms}-{}.zip", kind.tag()))).is_ok() {
        ms += 1;
    }
    let id = format!("{ms}-{}", kind.tag());
    let part = dir.join(format!("{id}.part"));
    let file = dir.join(format!("{id}.zip"));
    let mut files = Vec::new();
    let made = walk(&src, "", &mut files).and_then(|()| write_zip(&files, "", &part, progress)).and_then(|()| Ok(std::fs::rename(&part, &file)?));
    if let Err(e) = made {
        let _ = std::fs::remove_file(&part);
        return Err(e.context(format!("Не удалось скопировать мир «{world}»")).into());
    }
    prune(game_dir, world, kind);
    Ok(WorldBackup {
        world: world.to_string(),
        id,
        created_at: ms,
        kind,
        size_bytes: crate::paths::regular_file_len(&file).unwrap_or(0),
    })
}

fn unpack(archive: &Path, target: &Path, progress: &mut dyn FnMut(u64, u64)) -> Result<()> {
    let mut zip = zip::ZipArchive::new(BufReader::new(File::open(archive)?)).context("копия повреждена")?;
    if zip.index_for_name("level.dat").is_none() {
        anyhow::bail!("в копии нет level.dat");
    }
    let mut total = 0;
    for i in 0..zip.len() {
        total += zip.by_index_raw(i)?.size();
    }
    let mut done = 0;
    let mut buf = vec![0u8; 1 << 18];
    for i in 0..zip.len() {
        let mut f = zip.by_index(i)?;
        let rel = f.enclosed_name().context("недопустимый путь в копии")?;
        if f.is_symlink() || !rel.components().all(|c| matches!(c, Component::Normal(_))) {
            anyhow::bail!("недопустимый путь в копии");
        }
        let to = target.join(&rel);
        if f.is_dir() {
            std::fs::create_dir_all(&to)?;
            continue;
        }
        if let Some(parent) = to.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let mut out = BufWriter::new(File::create_new(&to).with_context(|| rel.display().to_string())?);
        // CRC сверяет сам архив, когда файл дочитан до конца.
        copy_counted(&mut f, &mut out, &mut buf, |n| {
            done += n;
            progress(done.min(total), total);
        })
        .with_context(|| rel.display().to_string())?;
        out.flush()?;
    }
    Ok(())
}

/// Возвращает мир к копии. Текущее состояние остаётся копией вида `restore`.
pub fn restore(game_dir: &Path, world: &str, id: &str, now: i64, progress: &mut dyn FnMut(u64, u64)) -> ApiResult<()> {
    let archive = backup_file(game_dir, world, id)?;
    let saves = safe_subdir(game_dir, &["saves"], true)?.ok_or_else(|| ApiError::not_found("Папка миров не найдена"))?;
    let current = world_dir(game_dir, world)?;
    if current.as_deref().is_some_and(in_use) {
        return Err(ApiError::new(ErrorCode::GameRunning, "Мир открыт в игре. Закрой его и повтори"));
    }
    // Сначала распаковка: с повреждённой копией мир не трогаем вовсе.
    let fresh = saves.join(format!("{FRESH_PREFIX}{now}"));
    std::fs::create_dir(&fresh)?;
    let discard = |e: ApiError| {
        let _ = std::fs::remove_dir_all(&fresh);
        e
    };
    unpack(&archive, &fresh, progress)
        .map_err(|e| discard(e.context("Не удалось распаковать копию, мир не изменён").into()))?;
    // Возвращённый мир уже лежит в этой копии: пока в него не играли, новая автоматическая не нужна.
    let made_at = parse_id(id).map_or(0, |(ms, _)| ms);
    let _ = File::options()
        .write(true)
        .open(fresh.join("level.dat"))
        .and_then(|f| f.set_modified(UNIX_EPOCH + Duration::from_millis(made_at as u64)));
    let target = saves.join(world);
    let Some(current) = current else {
        return std::fs::rename(&fresh, &target).map_err(|e| discard(e.into()));
    };
    // Мир без level.dat сохранить копией нельзя, но и терять его не будем: папка останется рядом.
    let kept = match create(game_dir, world, BackupKind::Restore, now, &mut |_, _| {}) {
        Ok(_) => false,
        Err(e) if e.code == ErrorCode::NotFound => true,
        Err(e) => return Err(discard(e)),
    };
    let old = saves.join(if kept { format!("{world}-old-{now}") } else { format!("{OLD_PREFIX}{now}-{world}") });
    std::fs::rename(&current, &old).map_err(|e| discard(e.into()))?;
    if let Err(e) = std::fs::rename(&fresh, &target) {
        let _ = std::fs::rename(&old, &current);
        return Err(discard(e.into()));
    }
    if !kept {
        let _ = std::fs::remove_dir_all(&old);
    }
    Ok(())
}

pub fn delete(game_dir: &Path, world: &str, id: &str) -> ApiResult<()> {
    Ok(std::fs::remove_file(backup_file(game_dir, world, id)?)?)
}

fn changed_at(world: &Path) -> i64 {
    std::fs::metadata(world.join("level.dat"))
        .and_then(|m| m.modified())
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map_or(0, |d| d.as_millis() as i64)
}

/// Миры, в которые играли после их последней копии.
pub fn outdated(game_dir: &Path) -> Vec<String> {
    crate::worlds::list_worlds(game_dir)
        .into_iter()
        .map(|w| w.folder)
        .filter(|w| {
            let last = list_world(game_dir, w).first().map(|b| b.created_at);
            last.is_none_or(|at| changed_at(&game_dir.join("saves").join(w)) > at)
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn no(_: u64, _: u64) {}

    fn world(d: &TempDir, name: &str, text: &str) -> PathBuf {
        let w = d.path().join("saves").join(name);
        std::fs::create_dir_all(w.join("region")).unwrap();
        std::fs::write(w.join("level.dat"), text).unwrap();
        std::fs::write(w.join("region/r.0.0.mca"), vec![7u8; 300_000]).unwrap();
        std::fs::write(w.join(LOCK_FILE), "☃").unwrap();
        w
    }

    fn read(w: &Path, f: &str) -> String {
        std::fs::read_to_string(w.join(f)).unwrap()
    }

    #[test]
    fn restore_returns_the_world_and_keeps_the_present_one() {
        let d = TempDir::new("backup");
        let w = world(&d, "Дом", "old");
        let mut last = (0, 0);
        let b = create(d.path(), "Дом", BackupKind::Manual, 1000, &mut |c, t| last = (c, t)).unwrap();
        assert_eq!((b.id.as_str(), b.kind), ("1000-manual", BackupKind::Manual));
        assert!(last.0 == last.1 && last.1 > 300_000);

        std::fs::write(w.join("level.dat"), "new").unwrap();
        std::fs::write(w.join("extra.dat"), "x").unwrap();
        restore(d.path(), "Дом", &b.id, 2000, &mut no).unwrap();
        assert_eq!(read(&w, "level.dat"), "old");
        assert!(!w.join("extra.dat").exists());
        assert_eq!(std::fs::read(w.join("region/r.0.0.mca")).unwrap().len(), 300_000);

        // Откат можно отменить: прежнее состояние лежит защитной копией.
        let safety = list(d.path()).into_iter().find(|b| b.kind == BackupKind::Restore).unwrap();
        restore(d.path(), "Дом", &safety.id, 3000, &mut no).unwrap();
        assert_eq!(read(&w, "level.dat"), "new");
        assert!(w.join("extra.dat").is_file());
        // Временных папок не осталось.
        assert_eq!(std::fs::read_dir(d.path().join("saves")).unwrap().count(), 1);
    }

    #[test]
    fn a_restored_world_needs_no_automatic_copy() {
        let d = TempDir::new("backup");
        let w = world(&d, "w", "1");
        let now = crate::util::now_ms();
        let b = create(d.path(), "w", BackupKind::Manual, now, &mut no).unwrap();
        restore(d.path(), "w", &b.id, now + 1, &mut no).unwrap();
        let last = list_world(d.path(), "w")[0].created_at;
        assert!(changed_at(&w) <= last);
    }

    #[test]
    fn a_restore_cut_in_the_middle_is_finished_on_the_next_start() {
        let d = TempDir::new("backup");
        let saves = d.path().join("saves");
        let w = world(&d, "Мир-1", "mine");
        create(d.path(), "Мир-1", BackupKind::Manual, 1, &mut no).unwrap();
        // Упали между двумя переименованиями: мира на месте нет.
        std::fs::rename(&w, saves.join(".phase-old-5-Мир-1")).unwrap();
        std::fs::create_dir_all(saves.join(".phase-restore-5")).unwrap();
        std::fs::write(d.path().join(ROOT).join("Мир-1").join("5-restore.part"), b"x").unwrap();
        recover(d.path());
        assert_eq!(read(&w, "level.dat"), "mine");
        assert_eq!(dir_names(&saves), ["Мир-1"]);
        assert_eq!(dir_names(&d.path().join(ROOT).join("Мир-1")), ["1-manual.zip"]);
        // Упали после замены: новый мир на месте, прежний уже в копии.
        std::fs::create_dir_all(saves.join(".phase-old-6-Мир-1")).unwrap();
        recover(d.path());
        assert_eq!(dir_names(&saves), ["Мир-1"]);
        assert_eq!(read(&w, "level.dat"), "mine");
    }

    #[cfg(windows)]
    #[test]
    fn junctions_inside_a_world_are_not_followed() {
        let d = TempDir::new("backup");
        let w = world(&d, "w", "1");
        let outside = d.path().join("outside");
        std::fs::create_dir_all(&outside).unwrap();
        std::fs::write(outside.join("secret.txt"), "x").unwrap();
        let made = std::process::Command::new("cmd")
            .args(["/C", "mklink", "/J"])
            .arg(w.join("link"))
            .arg(&outside)
            .output()
            .unwrap();
        assert!(made.status.success());
        let mut files = Vec::new();
        walk(&w, "", &mut files).unwrap();
        assert!(files.iter().all(|f| !f.name.starts_with("link")));
    }

    #[test]
    fn windows_special_names_are_refused() {
        for bad in ["CON", "nul", "com1.x", "LPT9", "мир.", "..", "a/b"] {
            assert!(check_world(bad).is_err(), "{bad}");
        }
        for good in ["Console", "COM10", "мир 1.21", "New World (1)"] {
            assert!(check_world(good).is_ok(), "{good}");
        }
    }

    #[test]
    fn a_deleted_world_comes_back() {
        let d = TempDir::new("backup");
        let w = world(&d, "w", "1");
        let b = create(d.path(), "w", BackupKind::Manual, 1, &mut no).unwrap();
        std::fs::remove_dir_all(&w).unwrap();
        restore(d.path(), "w", &b.id, 2, &mut no).unwrap();
        assert_eq!(read(&w, "level.dat"), "1");
        assert!(changed_at(&w) <= b.created_at, "автокопия возвращённого мира не нужна");
    }

    #[test]
    fn a_broken_copy_leaves_the_world_alone() {
        let d = TempDir::new("backup");
        let w = world(&d, "w", "1");
        let b = create(d.path(), "w", BackupKind::Manual, 1, &mut no).unwrap();
        let file = backup_file(d.path(), "w", &b.id).unwrap();
        let bytes = std::fs::read(&file).unwrap();
        std::fs::write(&file, &bytes[..bytes.len() / 2]).unwrap();
        assert!(restore(d.path(), "w", &b.id, 2, &mut no).is_err());
        assert_eq!(read(&w, "level.dat"), "1");
        assert_eq!(std::fs::read_dir(d.path().join("saves")).unwrap().count(), 1);
        assert_eq!(list(d.path()).len(), 1);
    }

    #[test]
    fn an_open_world_is_not_touched() {
        let d = TempDir::new("backup");
        let w = world(&d, "w", "1");
        let b = create(d.path(), "w", BackupKind::Manual, 1, &mut no).unwrap();
        let held = File::options().read(true).write(true).open(w.join(LOCK_FILE)).unwrap();
        held.lock().unwrap();
        for e in [
            create(d.path(), "w", BackupKind::Manual, 2, &mut no).unwrap_err(),
            restore(d.path(), "w", &b.id, 2, &mut no).unwrap_err(),
        ] {
            assert_eq!(e.code, ErrorCode::GameRunning);
        }
        assert_eq!(read(&w, "level.dat"), "1");
        assert_eq!(std::fs::read_dir(d.path().join("saves")).unwrap().count(), 1);
    }

    #[test]
    fn old_automatic_copies_go_and_manual_ones_stay() {
        let d = TempDir::new("backup");
        world(&d, "w", "1");
        create(d.path(), "w", BackupKind::Manual, 1, &mut no).unwrap();
        for t in 2..=7 {
            create(d.path(), "w", BackupKind::Auto, t, &mut no).unwrap();
        }
        let ids: Vec<String> = list(d.path()).into_iter().map(|b| b.id).collect();
        assert_eq!(ids, ["7-auto", "6-auto", "5-auto", "1-manual"]);
        delete(d.path(), "w", "1-manual").unwrap();
        assert_eq!(list(d.path()).len(), 3);
    }

    #[test]
    fn foreign_names_are_refused() {
        let d = TempDir::new("backup");
        world(&d, "w", "1");
        for w in ["../w", "a/b", "..", ""] {
            assert_eq!(create(d.path(), w, BackupKind::Manual, 1, &mut no).unwrap_err().code, ErrorCode::InvalidInput);
        }
        for id in ["../x", "1-other", "manual", "x-auto", "1-auto/../../y"] {
            assert_eq!(delete(d.path(), "w", id).unwrap_err().code, ErrorCode::InvalidInput);
        }
        assert_eq!(delete(d.path(), "w", "1-auto").unwrap_err().code, ErrorCode::NotFound);
    }
}
