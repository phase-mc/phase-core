//! Файлы, брошенные на окно: что это и куда поставить.
//!
//! Исходный файл только читается. В профиль он попадает через временный файл (мир — временную папку
//! `saves/.phase-bring-*`) и переименование. Тип при установке определяется заново.

use crate::content::{self, ContentIndex, ContentKind, ContentRecord, DISABLED_SUFFIX};
use crate::error::{ApiError, ApiResult};
use crate::fabric_meta::{self, FabricMeta};
use crate::paths::{is_safe_file_name, safe_subdir};
use crate::util::now_ms;
use crate::{backups, bring, core, culprit, mrpack, nbt, skins, updates, worlds};
use serde::Serialize;
use std::collections::HashSet;
use std::fs::File;
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};

const MAX_PATHS: usize = 64;
const MAX_ENTRIES: usize = 100_000;
const MAX_UNPACKED: u64 = 16 << 30;
const MAX_SKIN: u64 = 2 << 20;
const MAX_LEVEL: u64 = 32 << 20;
/// `.phase-drop-<мс>-<n>.part` — недописанный файл в папке контента.
const PART_PREFIX: &str = ".phase-drop-";

// Коды ошибок одного файла; тексты — на стороне интерфейса.
const FORGE: &str = "forge";
const NOT_FABRIC: &str = "not_fabric";
const UNREADABLE: &str = "unreadable";
const TOO_BIG: &str = "too_big";
const UNSAFE: &str = "unsafe";
const UNSUPPORTED: &str = "unsupported";
const SAME: &str = "same";
const PINNED: &str = "pinned";
const CORE: &str = "core";
const BUSY: &str = "busy";
const GAME_RUNNING: &str = "game_running";
const NO_SPACE: &str = "no_space";
const BACKUP: &str = "backup";
const IO: &str = "io";

type Step<T> = Result<T, &'static str>;

#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum DropKind {
    Mod,
    Resourcepack,
    Shader,
    World,
    Modpack,
    Skin,
    Unknown,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct DropItem {
    pub path: String,
    pub name: String,
    pub kind: DropKind,
    pub title: Option<String>,
    pub version: Option<String>,
    pub mc_ok: Option<bool>,
    pub error: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct DroppedFile {
    pub path: String,
    pub kind: DropKind,
    /// Имя файла или папки мира в профиле; `None` — не поставлен.
    pub target: Option<String>,
    pub error: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct DropResult {
    pub items: Vec<DroppedFile>,
}

enum Source {
    Other,
    Mod(Box<FabricMeta>),
    /// Папка мира внутри архива (`""` или `имя/`) и распакованный размер.
    WorldZip { root: String, size: u64 },
    WorldDir,
}

struct Found {
    kind: DropKind,
    title: Option<String>,
    version: Option<String>,
    source: Source,
}

impl Found {
    fn new(kind: DropKind, source: Source) -> Self {
        Self { kind, title: None, version: None, source }
    }
}

fn file_name(path: &Path) -> String {
    path.file_name().map_or_else(|| path.display().to_string(), |n| n.to_string_lossy().to_string())
}

fn extension(path: &Path) -> String {
    path.extension().map(|e| e.to_string_lossy().to_ascii_lowercase()).unwrap_or_default()
}

fn check_count(paths: &[String]) -> ApiResult<()> {
    if paths.len() > MAX_PATHS {
        return Err(ApiError::invalid_input(format!("Не больше {MAX_PATHS} файлов за раз")));
    }
    Ok(())
}

// ---------- определение ----------

struct Listing {
    /// Имя записи через `/` и распакованный размер.
    entries: Vec<(String, u64)>,
    zip: zip::ZipArchive<File>,
}

impl Listing {
    fn has(&self, name: &str) -> bool {
        self.entries.iter().any(|(n, _)| n == name)
    }
}

/// Запись ведёт за пределы папки распаковки.
fn escapes(name: &str) -> bool {
    name.starts_with('/') || name.contains('\0') || name.as_bytes().get(1) == Some(&b':') || name.split('/').any(|p| p == "..")
}

fn open_zip(path: &Path) -> Step<Listing> {
    let mut zip = zip::ZipArchive::new(File::open(path).map_err(|_| UNREADABLE)?).map_err(|_| UNREADABLE)?;
    if zip.len() > MAX_ENTRIES {
        return Err(TOO_BIG);
    }
    let mut entries = Vec::with_capacity(zip.len());
    let mut total = 0u64;
    for i in 0..zip.len() {
        let f = zip.by_index_raw(i).map_err(|_| UNREADABLE)?;
        let name = f.name().map_err(|_| UNREADABLE)?.replace('\\', "/");
        if f.is_symlink() || escapes(&name) {
            return Err(UNSAFE);
        }
        total = total.saturating_add(f.size());
        entries.push((name, f.size()));
    }
    if total > MAX_UNPACKED {
        return Err(TOO_BIG);
    }
    Ok(Listing { entries, zip })
}

/// Название и версия мира из `level.dat`.
fn level_info(data: &[u8]) -> Step<(String, Option<String>)> {
    let root = nbt::parse(data).map_err(|_| UNREADABLE)?;
    let (name, _, _, _, _, version) = worlds::parse_level(&root).ok_or(UNREADABLE)?;
    Ok((name, version))
}

fn world_found(data: &[u8], source: Source) -> Step<Found> {
    let (name, version) = level_info(data)?;
    Ok(Found { kind: DropKind::World, title: Some(name), version, source })
}

fn detect_jar(path: &Path, len: u64) -> Step<Found> {
    if len > updates::MAX_JAR_BYTES {
        return Err(TOO_BIG);
    }
    let zip = open_zip(path)?;
    if zip.has("fabric.mod.json") {
        let meta = fabric_meta::read_jar(path).ok_or(UNREADABLE)?;
        let title = Some(meta.name.clone()).filter(|n| !n.is_empty()).unwrap_or_else(|| meta.id.clone());
        let version = Some(meta.version.clone()).filter(|v| !v.contains("${"));
        return Ok(Found { kind: DropKind::Mod, title: Some(title), version, source: Source::Mod(Box::new(meta)) });
    }
    let forge = ["META-INF/mods.toml", "META-INF/neoforge.mods.toml", "mcmod.info"];
    Err(if forge.iter().any(|n| zip.has(n)) { FORGE } else { NOT_FABRIC })
}

fn detect_zip(path: &Path) -> Step<Found> {
    let mut listing = open_zip(path)?;
    let root = if listing.has("level.dat") {
        Some(String::new())
    } else if listing.entries.iter().any(|(n, _)| n.starts_with("shaders/")) {
        return Ok(Found::new(DropKind::Shader, Source::Other));
    } else if listing.has("pack.mcmeta") {
        return Ok(Found::new(DropKind::Resourcepack, Source::Other));
    } else {
        let mut roots = listing.entries.iter().filter_map(|(n, _)| {
            let dir = n.strip_suffix("/level.dat")?;
            (!dir.contains('/') && !dir.is_empty() && dir != "__MACOSX").then(|| format!("{dir}/"))
        });
        // Несколько миров в одном архиве не разбираем.
        match (roots.next(), roots.next()) {
            (Some(one), None) => Some(one),
            _ => None,
        }
    };
    let root = root.ok_or(UNSUPPORTED)?;
    let mut size = 0u64;
    for (name, len) in &listing.entries {
        let Some(rest) = name.strip_prefix(&root).map(|r| r.trim_end_matches('/')).filter(|r| !r.is_empty()) else {
            continue;
        };
        mrpack::safe_rel_path(rest).ok_or(UNSAFE)?;
        size += len;
    }
    let level = listing.entries.iter().position(|(n, _)| n.strip_prefix(&root) == Some("level.dat")).ok_or(UNSUPPORTED)?;
    let mut data = Vec::new();
    let entry = listing.zip.by_index(level).map_err(|_| UNREADABLE)?;
    if entry.size() > MAX_LEVEL {
        return Err(TOO_BIG);
    }
    entry.take(MAX_LEVEL).read_to_end(&mut data).map_err(|_| UNREADABLE)?;
    world_found(&data, Source::WorldZip { root, size })
}

fn detect(path: &Path) -> Step<Found> {
    if !path.is_absolute() {
        return Err(UNREADABLE);
    }
    let meta = std::fs::metadata(path).map_err(|_| UNREADABLE)?;
    if meta.is_dir() {
        let level = path.join("level.dat");
        let len = crate::paths::regular_file_len(&level).ok_or(UNSUPPORTED)?;
        if len > MAX_LEVEL {
            return Err(TOO_BIG);
        }
        return world_found(&std::fs::read(level).map_err(|_| UNREADABLE)?, Source::WorldDir);
    }
    if !meta.is_file() {
        return Err(UNSUPPORTED);
    }
    match extension(path).as_str() {
        "jar" => detect_jar(path, meta.len()),
        "zip" => detect_zip(path),
        "mrpack" => {
            let pack = mrpack::read_pack(path).map_err(|_| UNREADABLE)?;
            Ok(Found {
                kind: DropKind::Modpack,
                title: Some(pack.name).filter(|n| !n.is_empty()),
                version: Some(pack.version_id).filter(|v| !v.is_empty()),
                source: Source::Other,
            })
        }
        "png" => {
            if meta.len() > MAX_SKIN {
                return Err(TOO_BIG);
            }
            let data = std::fs::read(path).map_err(|_| UNREADABLE)?;
            skins::normalize_skin(&data).map_err(|_| UNSUPPORTED)?;
            Ok(Found::new(DropKind::Skin, Source::Other))
        }
        _ => Err(UNSUPPORTED),
    }
}

pub fn inspect(paths: &[String], mc: &str) -> ApiResult<Vec<DropItem>> {
    check_count(paths)?;
    Ok(paths
        .iter()
        .map(|p| {
            let path = Path::new(p);
            let mut item = DropItem {
                path: p.clone(),
                name: file_name(path),
                kind: DropKind::Unknown,
                title: None,
                version: None,
                mc_ok: None,
                error: None,
            };
            match detect(path) {
                Ok(found) => {
                    if let Source::Mod(meta) = &found.source {
                        let alts = meta.depends.get("minecraft").filter(|a| !a.is_empty());
                        item.mc_ok = Some(alts.is_none_or(|a| fabric_meta::matches_any(mc, a)));
                    }
                    item.kind = found.kind;
                    item.title = found.title;
                    item.version = found.version;
                }
                Err(code) => item.error = Some(code.to_string()),
            }
            item
        })
        .collect())
}

// ---------- установка ----------

fn same_content(a: &Path, b: &Path) -> bool {
    let run = || -> io::Result<bool> {
        let (mut a, mut b) = (File::open(a)?, File::open(b)?);
        let len = a.metadata()?.len();
        if len != b.metadata()?.len() {
            return Ok(false);
        }
        let (mut x, mut y) = (vec![0u8; 1 << 16], vec![0u8; 1 << 16]);
        let mut left = len;
        while left > 0 {
            let n = left.min(x.len() as u64) as usize;
            a.read_exact(&mut x[..n])?;
            b.read_exact(&mut y[..n])?;
            if x[..n] != y[..n] {
                return Ok(false);
            }
            left -= n as u64;
        }
        Ok(true)
    };
    run().unwrap_or(false)
}

fn room(need: u64, dir: &Path) -> Step<()> {
    bring::check_space(need, bring::free_space(dir)).map_err(|_| NO_SPACE)
}

/// Свободное имя `stem.ext`, `stem (2).ext`…: не занято ни включённым, ни выключенным файлом.
/// Заменяемые (`replaced`) занятыми не считаются.
fn free_file_name(dir: &Path, stem: &str, ext: &str, replaced: &[String]) -> String {
    let taken = |name: String| !replaced.contains(&name) && std::fs::symlink_metadata(dir.join(name)).is_ok();
    std::iter::once(format!("{stem}{ext}"))
        .chain((2..).map(|n| format!("{stem} ({n}){ext}")))
        .find(|c| !taken(c.clone()) && !taken(format!("{c}{DISABLED_SUFFIX}")))
        .unwrap_or_else(|| format!("{stem}{ext}"))
}

struct Batch<'a> {
    game_dir: &'a Path,
    stamp: i64,
    /// Перед первой заменой мода (копии миров); `false` — заменять нельзя.
    before_replace: &'a mut dyn FnMut() -> bool,
    ready: Option<bool>,
}

impl Batch<'_> {
    fn content_dir(&self, kind: ContentKind) -> Step<PathBuf> {
        safe_subdir(self.game_dir, &[kind.dir_name()], true).map_err(|_| IO)?.ok_or(IO)
    }

    /// Копирует `src` в папку `kind` вместо файлов `old` и пишет запись в индекс; сбой возвращает всё назад.
    fn place(&mut self, kind: ContentKind, n: usize, src: &Path, old: &[String], rec: ContentRecord) -> Step<String> {
        let dir = self.content_dir(kind)?;
        room(std::fs::metadata(src).map_err(|_| UNREADABLE)?.len(), &dir)?;
        let stem = src.file_stem().map(|s| s.to_string_lossy().to_string()).unwrap_or_default();
        let base = free_file_name(&dir, &bring::target_name(&stem), kind.extension(), old);
        if !is_safe_file_name(&base) {
            return Err(UNSUPPORTED);
        }
        let part = dir.join(format!("{PART_PREFIX}{}-{n}.part", self.stamp));
        let copied = File::open(src).and_then(|mut from| {
            let mut to = File::create_new(&part)?;
            io::copy(&mut from, &mut to)?;
            to.sync_all()
        });
        if copied.is_err() {
            let _ = std::fs::remove_file(&part);
            return Err(IO);
        }
        if !old.is_empty() && !*self.ready.get_or_insert_with(&mut *self.before_replace) {
            let _ = std::fs::remove_file(&part);
            return Err(BACKUP);
        }

        // Пока копировали, старый мод могли выключить или удалить.
        let _files = content::lock_files();
        let Some(old) = old.iter().map(|f| content::current_name(&dir, f)).collect::<Option<Vec<_>>>() else {
            let _ = std::fs::remove_file(&part);
            return Err(IO);
        };
        // Выключенный мод заменяется выключенным.
        let disabled = !old.is_empty() && old.iter().all(|f| f.ends_with(DISABLED_SUFFIX));
        let name = if disabled { format!("{base}{DISABLED_SUFFIX}") } else { base };

        let mut held: Vec<(PathBuf, PathBuf)> = Vec::new();
        let target = dir.join(&name);
        let swapped = (|| -> anyhow::Result<()> {
            for file in &old {
                let from = dir.join(file);
                let aside = dir.join(format!("{file}.{}.phase-old", self.stamp));
                std::fs::rename(&from, &aside)?;
                held.push((from, aside));
            }
            std::fs::rename(&part, &target)?;
            let mut index = ContentIndex::load(self.game_dir);
            for file in &old {
                index.items.remove(&content::index_key(kind, file));
            }
            index.items.insert(content::index_key(kind, &name), rec);
            index.save(self.game_dir)
        })();
        if swapped.is_err() {
            // `part` ещё на месте — значит, `target` не наш.
            if !part.exists() {
                let _ = std::fs::remove_file(&target);
            }
            let _ = std::fs::remove_file(&part);
            for (from, aside) in held {
                let _ = std::fs::rename(aside, from);
            }
            return Err(IO);
        }
        for (_, aside) in held {
            let _ = std::fs::remove_file(aside);
        }
        Ok(name)
    }

    fn install_mod(&mut self, n: usize, src: &Path, meta: &FabricMeta) -> Step<String> {
        let ours = |id: &str| id == core::LOCAL_MOD_SLUG || id == core::COMPANION_SLUG;
        if ours(&meta.id) {
            return Err(CORE);
        }
        culprit::ensure_idle(self.game_dir).map_err(|_| BUSY)?;
        self.content_dir(ContentKind::Mod)?;
        let files = updates::mod_files(self.game_dir);
        if files.iter().any(|(_, path)| same_content(src, path)) {
            return Err(SAME);
        }
        let old: Vec<String> = files
            .into_iter()
            .filter(|(_, path)| fabric_meta::read_jar(path).is_some_and(|m| m.id == meta.id))
            .map(|(name, _)| name)
            .collect();
        let index = ContentIndex::load(self.game_dir);
        let records = || old.iter().filter_map(|f| index.record(ContentKind::Mod, f));
        if records().any(|r| r.core || r.slug.as_deref().is_some_and(ours)) {
            return Err(CORE);
        }
        if records().any(|r| r.pinned) {
            return Err(PINNED);
        }
        let title = Some(meta.name.clone()).filter(|s| !s.is_empty()).unwrap_or_else(|| meta.id.clone());
        let rec = ContentRecord {
            name: Some(title),
            version: Some(meta.version.clone()).filter(|v| !v.contains("${")),
            ..Default::default()
        };
        self.place(ContentKind::Mod, n, src, &old, rec)
    }

    fn install_pack(&mut self, kind: ContentKind, n: usize, src: &Path) -> Step<String> {
        let dir = self.content_dir(kind)?;
        let installed = std::fs::read_dir(&dir).map_err(|_| IO)?.flatten().any(|e| {
            let name = e.file_name().to_string_lossy().to_string();
            content::base_name(&name).ends_with(kind.extension()) && same_content(src, &e.path())
        });
        if installed {
            return Err(SAME);
        }
        let stem = src.file_stem().map(|s| s.to_string_lossy().to_string());
        let rec = ContentRecord { name: stem, ..Default::default() };
        self.place(kind, n, src, &[], rec)
    }

    fn install_world(&mut self, n: usize, src: &Path, source: &Source) -> Step<String> {
        let saves = safe_subdir(self.game_dir, &["saves"], true).map_err(|_| IO)?.ok_or(IO)?;
        let temp = saves.join(format!(".phase-bring-{}-{n}", self.stamp));
        let (wanted, copied) = match source {
            Source::WorldZip { root, size } => {
                room(*size, &saves)?;
                std::fs::create_dir(&temp).map_err(|_| IO)?;
                let inner = root.trim_end_matches('/');
                let wanted = if inner.is_empty() {
                    src.file_stem().map(|s| s.to_string_lossy().to_string()).unwrap_or_default()
                } else {
                    inner.to_string()
                };
                (wanted, unpack(src, root, &temp))
            }
            _ => {
                let _lock = bring::lock_world(src).map_err(|_| GAME_RUNNING)?;
                let mut files = Vec::new();
                backups::walk(src, "", &mut files).map_err(|_| UNREADABLE)?;
                room(files.iter().map(|f| f.len).sum(), &saves)?;
                std::fs::create_dir(&temp).map_err(|_| IO)?;
                (file_name(src), bring::copy_files(&files, &temp, |_| {}).map_err(|_| IO))
            }
        };
        let done = copied.and_then(|()| {
            let mut name = bring::target_name(&wanted);
            if !is_safe_file_name(&name) {
                name = "World".to_string();
            }
            let name = bring::free_name(&saves, &name);
            std::fs::rename(&temp, saves.join(&name)).map(|()| name).map_err(|_| IO)
        });
        if done.is_err() {
            // Своя временная папка этого мира.
            let _ = std::fs::remove_dir_all(&temp);
        }
        done
    }

    fn install_one(&mut self, n: usize, path: &Path, found: &Found) -> Step<String> {
        match (found.kind, &found.source) {
            (DropKind::Mod, Source::Mod(meta)) => self.install_mod(n, path, meta),
            (DropKind::Resourcepack, _) => self.install_pack(ContentKind::Resourcepack, n, path),
            (DropKind::Shader, _) => self.install_pack(ContentKind::Shader, n, path),
            (DropKind::World, source) => self.install_world(n, path, source),
            _ => Err(UNSUPPORTED),
        }
    }
}

/// Распаковывает папку `root` архива в `target`; имена уже проверены в `detect_zip`, но проверяются снова.
fn unpack(archive: &Path, root: &str, target: &Path) -> Step<()> {
    let mut zip = open_zip(archive)?.zip;
    let mut buf = vec![0u8; 1 << 18];
    for i in 0..zip.len() {
        let mut f = zip.by_index(i).map_err(|_| UNREADABLE)?;
        let name = f.name().map_err(|_| UNREADABLE)?.replace('\\', "/");
        let Some(rest) = name.strip_prefix(root).map(|r| r.trim_end_matches('/')).filter(|r| !r.is_empty()) else {
            continue;
        };
        if rest == "session.lock" {
            continue;
        }
        let to = target.join(mrpack::safe_rel_path(rest).ok_or(UNSAFE)?);
        if name.ends_with('/') {
            std::fs::create_dir_all(&to).map_err(|_| IO)?;
            continue;
        }
        if let Some(parent) = to.parent() {
            std::fs::create_dir_all(parent).map_err(|_| IO)?;
        }
        let mut out = File::create_new(&to).map_err(|_| IO)?;
        // Больше заявленного в архиве не пишем: по заявленному проверяли место.
        let mut left = f.size();
        loop {
            let n = f.read(&mut buf).map_err(|_| UNREADABLE)?;
            if n == 0 {
                break;
            }
            left = left.checked_sub(n as u64).ok_or(TOO_BIG)?;
            out.write_all(&buf[..n]).map_err(|_| IO)?;
        }
    }
    Ok(())
}

/// Остатки прерванной установки: только свои временные файлы и папки.
fn clean(game_dir: &Path) {
    for kind in [ContentKind::Mod, ContentKind::Resourcepack, ContentKind::Shader] {
        let Ok(Some(dir)) = safe_subdir(game_dir, &[kind.dir_name()], false) else { continue };
        for e in std::fs::read_dir(dir).into_iter().flatten().flatten() {
            let name = e.file_name().to_string_lossy().to_string();
            if name.starts_with(PART_PREFIX) && name.ends_with(".part") {
                let _ = std::fs::remove_file(e.path());
            }
        }
    }
    if let Ok(Some(saves)) = safe_subdir(game_dir, &["saves"], false) {
        for e in std::fs::read_dir(saves).into_iter().flatten().flatten() {
            if bring::is_leftover(&e.file_name().to_string_lossy()) {
                let _ = std::fs::remove_dir_all(e.path());
            }
        }
    }
}

/// Вызывать под `backups::begin()`, когда профиль не в игре.
pub fn install(game_dir: &Path, paths: &[String], before_replace: &mut dyn FnMut() -> bool) -> ApiResult<DropResult> {
    check_count(paths)?;
    clean(game_dir);
    let mut batch = Batch { game_dir, stamp: now_ms(), before_replace, ready: None };
    let mut seen = HashSet::new();
    let items = paths
        .iter()
        .filter(|p| seen.insert(p.as_str()))
        .enumerate()
        .map(|(n, p)| {
            let path = Path::new(p);
            let (kind, result) = match detect(path) {
                Ok(found) => (found.kind, batch.install_one(n, path, &found)),
                Err(code) => (DropKind::Unknown, Err(code)),
            };
            let (target, error) = match result {
                Ok(target) => (Some(target), None),
                Err(code) => (None, Some(code.to_string())),
            };
            DroppedFile { path: p.clone(), kind, target, error }
        })
        .collect();
    Ok(DropResult { items })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::nbt::tests::{named, s};
    use crate::util::TempDir;

    fn level(name: &str) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 10, "Data");
        named(&mut b, 8, "LevelName");
        s(&mut b, name);
        named(&mut b, 10, "Version");
        named(&mut b, 8, "Name");
        s(&mut b, "1.21.1");
        b.extend([0, 0, 0]);
        b
    }

    fn zip_of(entries: &[(&str, &[u8])]) -> Vec<u8> {
        let mut buf = std::io::Cursor::new(Vec::new());
        {
            let mut z = zip::ZipWriter::new(&mut buf);
            for (name, data) in entries {
                z.start_file(*name, zip::write::SimpleFileOptions::default()).unwrap();
                z.write_all(data).unwrap();
            }
            z.finish().unwrap();
        }
        buf.into_inner()
    }

    fn jar(id: &str, version: &str) -> Vec<u8> {
        fabric_meta::test_jar(&format!(
            r#"{{"id":"{id}","name":"{id} name","version":"{version}","depends":{{"minecraft":"~1.21"}}}}"#
        ))
    }

    fn put(d: &TempDir, rel: &str, data: &[u8]) -> String {
        let path = d.path().join(rel);
        std::fs::create_dir_all(path.parent().unwrap()).unwrap();
        std::fs::write(&path, data).unwrap();
        path.to_string_lossy().to_string()
    }

    fn run(game: &TempDir, paths: &[String]) -> Vec<DroppedFile> {
        install(game.path(), paths, &mut || true).unwrap().items
    }

    fn names(dir: &Path) -> Vec<String> {
        let mut out: Vec<String> =
            std::fs::read_dir(dir).unwrap().flatten().map(|e| e.file_name().to_string_lossy().to_string()).collect();
        out.sort();
        out
    }

    fn errors(items: &[DroppedFile]) -> Vec<Option<&str>> {
        items.iter().map(|i| i.error.as_deref()).collect()
    }

    #[test]
    fn every_kind_is_recognised() {
        let d = TempDir::new("drop-kinds");
        let mut png = std::io::Cursor::new(Vec::new());
        image::RgbaImage::new(64, 32).write_to(&mut png, image::ImageFormat::Png).unwrap();
        let mut wide = std::io::Cursor::new(Vec::new());
        image::RgbaImage::new(32, 32).write_to(&mut wide, image::ImageFormat::Png).unwrap();
        let index = br#"{"formatVersion":1,"game":"minecraft","versionId":"2.0","name":"Pack","files":[],
            "dependencies":{"minecraft":"1.21.1","fabric-loader":"0.16.0"}}"#;
        put(&d, "Folder/level.dat", &level("Из папки"));
        let paths = vec![
            put(&d, "a.JAR", &jar("alpha", "1.0")),
            put(&d, "r.zip", &zip_of(&[("pack.mcmeta", b"{}"), ("assets/x.png", b"x")])),
            put(&d, "s.zip", &zip_of(&[("shaders/final.fsh", b"x")])),
            put(&d, "w.zip", &zip_of(&[("level.dat", &level("Из корня"))])),
            d.path().join("Folder").to_string_lossy().to_string(),
            put(&d, "p.mrpack", &zip_of(&[("modrinth.index.json", index)])),
            put(&d, "k.png", png.get_ref()),
            put(&d, "forge.jar", &zip_of(&[("META-INF/mods.toml", b"x")])),
            put(&d, "neo.jar", &zip_of(&[("META-INF/neoforge.mods.toml", b"x")])),
            put(&d, "plugin.jar", &zip_of(&[("plugin.yml", b"x")])),
            put(&d, "broken.zip", &zip_of(&[("pack.mcmeta", b"{}")])[..30]),
            put(&d, "slip.zip", &zip_of(&[("level.dat", &level("x")), ("../evil.txt", b"x")])),
            put(&d, "wide.png", wide.get_ref()),
            put(&d, "note.txt", b"x"),
            d.path().join("missing.jar").to_string_lossy().to_string(),
        ];
        let items = inspect(&paths, "1.21.1").unwrap();
        use DropKind::*;
        let kinds: Vec<DropKind> = items.iter().map(|i| i.kind).collect();
        assert_eq!(kinds[..7], [Mod, Resourcepack, Shader, World, World, Modpack, Skin]);
        assert!(kinds[7..].iter().all(|k| *k == Unknown));
        let errors: Vec<&str> = items[7..].iter().map(|i| i.error.as_deref().unwrap()).collect();
        assert_eq!(errors, [FORGE, FORGE, NOT_FABRIC, UNREADABLE, UNSAFE, UNSUPPORTED, UNSUPPORTED, UNREADABLE]);
        assert_eq!((items[0].title.as_deref(), items[0].version.as_deref(), items[0].mc_ok), (Some("alpha name"), Some("1.0"), Some(true)));
        assert_eq!(inspect(&paths[..1], "26.4.1").unwrap()[0].mc_ok, Some(false));
        assert_eq!((items[3].title.as_deref(), items[3].version.as_deref()), (Some("Из корня"), Some("1.21.1")));
        assert_eq!((items[5].title.as_deref(), items[5].version.as_deref()), (Some("Pack"), Some("2.0")));
        let json = serde_json::to_value(&items[0]).unwrap();
        assert!(json["kind"] == "mod" && json["mcOk"] == true);
        assert!(inspect(&vec![paths[0].clone(); 65], "1.21.1").is_err());
        assert!(install(d.path(), &vec![paths[0].clone(); 65], &mut || true).is_err());
    }

    #[test]
    fn files_land_in_their_folders_and_one_failure_does_not_stop_the_rest() {
        let (src, game) = (TempDir::new("drop-src"), TempDir::new("drop-game"));
        let mod_bytes = jar("alpha", "1.0");
        let paths = vec![
            put(&src, "alpha.JAR", &mod_bytes),
            put(&src, "bad.jar", b"not a zip"),
            put(&src, "r.zip", &zip_of(&[("pack.mcmeta", b"{}")])),
            put(&src, "s.zip", &zip_of(&[("shaders/a", b"x")])),
            put(&src, "p.txt", b"x"),
        ];
        put(&game, "resourcepacks/r.zip", b"other");
        put(&game, "mods/.phase-drop-1-0.part", b"left");
        let items = run(&game, &paths);
        assert_eq!(errors(&items), [None, Some(UNREADABLE), None, None, Some(UNSUPPORTED)]);
        assert_eq!(names(&game.path().join("mods")), ["alpha.jar"]);
        assert_eq!(items[2].target.as_deref(), Some("r (2).zip"));
        assert_eq!(names(&game.path().join("shaderpacks")), ["s.zip"]);
        assert_eq!(std::fs::read(&paths[0]).unwrap(), mod_bytes);
        let index = ContentIndex::load(game.path());
        let rec = index.record(ContentKind::Mod, "alpha.jar").unwrap();
        assert!(rec.project_id.is_none() && !rec.core && rec.name.as_deref() == Some("alpha name"));
        let again = run(&game, &paths[..1]);
        assert_eq!(errors(&again), [Some(SAME)]);
        assert_eq!(errors(&run(&game, &paths[2..4])), [Some(SAME), Some(SAME)]);
    }

    #[test]
    fn a_mod_with_the_same_id_is_replaced_unless_pinned_or_core() {
        let (src, game) = (TempDir::new("drop-swap-src"), TempDir::new("drop-swap"));
        put(&game, "mods/alpha-1.jar.disabled", &jar("alpha", "1.0"));
        put(&game, "mods/beta-1.jar", &jar("beta", "1.0"));
        put(&game, "mods/gamma-1.jar", &jar("gamma", "1.0"));
        let mut index = ContentIndex::default();
        let key = |f: &str| content::index_key(ContentKind::Mod, f);
        index.items.insert(key("alpha-1.jar"), ContentRecord { project_id: Some("P".into()), ..Default::default() });
        index.items.insert(key("beta-1.jar"), ContentRecord { pinned: true, ..Default::default() });
        index.items.insert(key("gamma-1.jar"), ContentRecord { core: true, slug: Some("gamma".into()), ..Default::default() });
        index.save(game.path()).unwrap();
        let paths = vec![
            put(&src, "alpha-2.jar", &jar("alpha", "2.0")),
            put(&src, "beta-2.jar", &jar("beta", "2.0")),
            put(&src, "gamma-2.jar", &jar("gamma", "2.0")),
            put(&src, "phase-core-9.jar", &jar("phase-core", "9")),
            put(&src, "companion.jar", &jar("phase-companion", "9")),
        ];
        let mut asked = 0;
        let items = install(game.path(), &paths, &mut || {
            asked += 1;
            true
        })
        .unwrap()
        .items;
        assert_eq!(errors(&items), [None, Some(PINNED), Some(CORE), Some(CORE), Some(CORE)]);
        assert_eq!(asked, 1);
        assert_eq!(items[0].target.as_deref(), Some("alpha-2.jar.disabled"));
        assert_eq!(names(&game.path().join("mods")), ["alpha-2.jar.disabled", "beta-1.jar", "gamma-1.jar"]);
        let index = ContentIndex::load(game.path());
        assert!(index.record(ContentKind::Mod, "alpha-1.jar").is_none());
        assert!(index.record(ContentKind::Mod, "alpha-2.jar").unwrap().project_id.is_none());
    }

    #[test]
    fn a_failed_replacement_returns_the_old_mod() {
        let (src, game) = (TempDir::new("drop-back-src"), TempDir::new("drop-back"));
        let old = jar("alpha", "1.0");
        put(&game, "mods/alpha.jar", &old);
        let new = vec![put(&src, "alpha.jar", &jar("alpha", "2.0"))];
        let refused = install(game.path(), &new, &mut || false).unwrap().items;
        assert_eq!(errors(&refused), [Some(BACKUP)]);
        // Индекс не записать: на его месте папка.
        std::fs::create_dir_all(game.path().join(".phase/content.json")).unwrap();
        assert_eq!(errors(&run(&game, &new)), [Some(IO)]);
        assert_eq!(names(&game.path().join("mods")), ["alpha.jar"]);
        assert_eq!(std::fs::read(game.path().join("mods/alpha.jar")).unwrap(), old);
    }

    #[test]
    fn worlds_from_a_zip_and_a_folder() {
        let (src, game) = (TempDir::new("drop-world-src"), TempDir::new("drop-world"));
        let data = level("W");
        put(&src, "Мой/level.dat", &data);
        put(&src, "Мой/region/r.0.0.mca", b"r");
        put(&src, "Мой/session.lock", b"x");
        let paths = vec![
            put(&src, "root.zip", &zip_of(&[("level.dat", &data), ("region/r.0.0.mca", b"r"), ("session.lock", b"x")])),
            put(&src, "nested.zip", &zip_of(&[("Дом/level.dat", &data), ("Дом/data/a.dat", b"a"), ("readme.txt", b"x")])),
            src.path().join("Мой").to_string_lossy().to_string(),
            put(&src, "slip.zip", &zip_of(&[("level.dat", &data), ("a/../../evil.txt", b"x")])),
            put(&src, "two.zip", &zip_of(&[("a/level.dat", &data), ("b/level.dat", &data)])),
        ];
        put(&game, "saves/root/level.dat", b"mine");
        let items = run(&game, &paths);
        assert_eq!(errors(&items), [None, None, None, Some(UNSAFE), Some(UNSUPPORTED)]);
        let targets: Vec<&str> = items.iter().filter_map(|i| i.target.as_deref()).collect();
        assert_eq!(targets, ["root (2)", "Дом", "Мой"]);
        let saves = game.path().join("saves");
        assert_eq!(names(&saves), ["root", "root (2)", "Дом", "Мой"]);
        assert_eq!(names(&saves.join("root (2)")), ["level.dat", "region"]);
        assert_eq!(names(&saves.join("Дом")), ["data", "level.dat"]);
        assert_eq!(names(&saves.join("Мой")), ["level.dat", "region"]);
        assert!(!game.path().join("evil.txt").exists() && !saves.join("evil.txt").exists());
        assert_eq!(std::fs::read(saves.join("root/level.dat")).unwrap(), b"mine");
    }
}
