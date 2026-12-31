//! Контент профиля: установленные моды/паки/шейдеры, индекс `.phase/content.json`,
//! каталог Modrinth (поиск и установка с зависимостями).

use crate::error::{ApiError, ApiResult};
use crate::net::{self, Hash};
use crate::paths::is_safe_file_name;
use crate::progress::{ContentProgress, ContentSink};
use crate::state::lock;
use crate::versions;
use anyhow::{bail, Context, Result};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet, HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::{Mutex, MutexGuard};
use std::time::{Duration, Instant};

pub const DISABLED_SUFFIX: &str = ".disabled";
pub const API: &str = "https://api.modrinth.com/v2";
const MAX_PLAN: usize = 12;
const SEARCH_TTL: Duration = Duration::from_secs(300);
const SEARCH_CACHE_MAX: usize = 64;

/// Замок на замену, переименование и удаление файлов контента вместе с записью индекса.
/// Держится только на время операции с диском, не на время скачивания.
static FILES: Mutex<()> = Mutex::new(());

pub fn lock_files() -> MutexGuard<'static, ()> {
    lock(&FILES)
}

/// Скачанный файл, который ещё не встал на своё место; в списках не виден.
pub const STAGED_PREFIX: &str = ".phase-new-";
const STAGED_KEEP: Duration = Duration::from_secs(3600);

/// Остатки прерванных установок. Свежие не трогаем: рядом может качаться другой мод.
fn sweep_staged(dir: &Path, keep: Duration) {
    for e in std::fs::read_dir(dir).into_iter().flatten().flatten() {
        let ours = e.file_name().to_string_lossy().starts_with(STAGED_PREFIX);
        let old = || e.metadata().ok().and_then(|m| m.modified().ok()?.elapsed().ok()).is_some_and(|age| age >= keep);
        if ours && old() {
            let _ = std::fs::remove_file(e.path());
        }
    }
}

/// Как файл называется сейчас: пока качалась замена, его могли выключить, включить или удалить.
pub fn current_name(dir: &Path, file_name: &str) -> Option<String> {
    let exists = |name: &str| std::fs::symlink_metadata(dir.join(name)).is_ok();
    let base = base_name(file_name);
    let other = if base == file_name { format!("{base}{DISABLED_SUFFIX}") } else { base.to_string() };
    [file_name.to_string(), other].into_iter().find(|n| exists(n))
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Hash)]
#[serde(rename_all = "lowercase")]
pub enum ContentKind {
    Mod,
    Resourcepack,
    Shader,
}

impl ContentKind {
    pub fn dir_name(self) -> &'static str {
        match self {
            ContentKind::Mod => "mods",
            ContentKind::Resourcepack => "resourcepacks",
            ContentKind::Shader => "shaderpacks",
        }
    }
    pub fn extension(self) -> &'static str {
        match self {
            ContentKind::Mod => ".jar",
            _ => ".zip",
        }
    }
    /// Загрузчики Modrinth для этого типа.
    pub fn loaders(self) -> &'static [&'static str] {
        match self {
            ContentKind::Mod => &["fabric"],
            ContentKind::Resourcepack => &["minecraft"],
            ContentKind::Shader => &["iris", "optifine"],
        }
    }
    pub fn dir(self, game_dir: &Path) -> PathBuf {
        game_dir.join(self.dir_name())
    }
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct InstalledItem {
    pub file_name: String,
    pub name: String,
    pub version: Option<String>,
    pub enabled: bool,
    pub managed: bool,
    pub project_id: Option<String>,
    pub icon_url: Option<String>,
    pub size_bytes: u64,
    /// Версия закреплена: мод не обновляется.
    pub pinned: bool,
}

// ---------- индекс .phase/content.json ----------

#[derive(Serialize, Deserialize, Debug, Clone, Default, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct ContentRecord {
    pub project_id: Option<String>,
    pub slug: Option<String>,
    pub name: Option<String>,
    pub version: Option<String>,
    pub icon_url: Option<String>,
    /// Часть ядра Phase (ядро оптимизации, свой мод, Companion).
    pub core: bool,
    /// Игрок закрепил версию: обновления этот файл не трогают.
    pub pinned: bool,
}

impl ContentRecord {
    /// Запись заведена только ради закрепления и об источнике файла не говорит: файл остаётся игрока.
    pub fn is_pin_only(&self) -> bool {
        *self == ContentRecord { pinned: true, ..Default::default() }
    }

    /// Файл игрока: только закрепление или название брошенного им файла, без источника.
    pub fn is_players(&self) -> bool {
        self.is_pin_only()
            || (!self.core && self.name.is_some() && self.project_id.is_none() && self.slug.is_none() && self.icon_url.is_none())
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, Default, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct ContentIndex {
    /// Ключ: `<папка>/<имя файла без .disabled>`.
    pub items: BTreeMap<String, ContentRecord>,
    /// Слаги ядра, которых нет локально и которые не удалось получить.
    pub unavailable: BTreeSet<String>,
    /// Слаги ядра, выключенные при `core = false`; обычный sync включает их обратно.
    pub core_disabled: BTreeSet<String>,
}

pub fn base_name(file_name: &str) -> &str {
    file_name.strip_suffix(DISABLED_SUFFIX).unwrap_or(file_name)
}

pub fn index_key(kind: ContentKind, file_name: &str) -> String {
    format!("{}/{}", kind.dir_name(), base_name(file_name))
}

fn index_path(game_dir: &Path) -> PathBuf {
    game_dir.join(".phase").join("content.json")
}

#[derive(Deserialize, Default)]
struct LegacyManifest {
    #[serde(default)]
    mods: BTreeMap<String, LegacyMod>,
}

#[derive(Deserialize)]
struct LegacyMod {
    filename: String,
    #[serde(default)]
    version: String,
}

impl ContentIndex {
    pub fn load(game_dir: &Path) -> Self {
        if let Some(idx) = std::fs::read_to_string(index_path(game_dir))
            .ok()
            .and_then(|t| serde_json::from_str::<ContentIndex>(&t).ok())
        {
            return idx;
        }
        Self::import_v01(game_dir)
    }

    /// Переносит `mods/.phase-managed.json` из v0.1, чтобы не плодить дубликаты модов.
    fn import_v01(game_dir: &Path) -> Self {
        let mut idx = ContentIndex::default();
        let legacy = game_dir.join("mods").join(".phase-managed.json");
        let Some(m) = std::fs::read_to_string(&legacy)
            .ok()
            .and_then(|t| serde_json::from_str::<LegacyManifest>(&t).ok())
        else {
            return idx;
        };
        for (slug, entry) in m.mods {
            if !is_safe_file_name(&entry.filename) {
                continue;
            }
            idx.items.insert(
                index_key(ContentKind::Mod, &entry.filename),
                ContentRecord {
                    slug: Some(slug),
                    version: (!entry.version.is_empty() && entry.version != "local")
                        .then_some(entry.version),
                    core: true,
                    ..Default::default()
                },
            );
        }
        // Манифест убираем, только когда индекс записан: без него наши файлы стали бы «чужими».
        if idx.save(game_dir).is_ok() {
            let _ = std::fs::remove_file(legacy);
        }
        idx
    }

    pub fn save(&self, game_dir: &Path) -> Result<()> {
        let text = serde_json::to_string_pretty(self)?;
        net::write_atomic(&index_path(game_dir), text.as_bytes())
    }

    pub fn record(&self, kind: ContentKind, file_name: &str) -> Option<&ContentRecord> {
        self.items.get(&index_key(kind, file_name))
    }

    /// Ключ и запись по слагу (ядро) или id проекта.
    pub fn find(&self, kind: ContentKind, slug: Option<&str>, project_id: Option<&str>) -> Option<(String, &ContentRecord)> {
        let prefix = format!("{}/", kind.dir_name());
        self.items.iter().find_map(|(k, r)| {
            let hit = k.starts_with(&prefix)
                && ((slug.is_some() && r.slug.as_deref() == slug)
                    || (project_id.is_some() && r.project_id.as_deref() == project_id));
            hit.then(|| (k[prefix.len()..].to_string(), r))
        })
    }
}

/// Существующий файл по базовому имени: обычный или `.disabled`.
pub fn existing_path(dir: &Path, base: &str) -> Option<(PathBuf, bool)> {
    let on = dir.join(base);
    if on.exists() {
        return Some((on, true));
    }
    let off = dir.join(format!("{base}{DISABLED_SUFFIX}"));
    off.exists().then_some((off, false))
}

pub fn remove_path(p: &Path) -> std::io::Result<()> {
    if p.is_dir() {
        std::fs::remove_dir_all(p)
    } else {
        std::fs::remove_file(p)
    }
}

// ---------- установленное ----------

fn accepts(kind: ContentKind, base: &str, is_dir: bool) -> bool {
    match kind {
        ContentKind::Mod => !is_dir && base.ends_with(".jar"),
        _ => is_dir || base.ends_with(".zip"),
    }
}

fn read_fabric_meta(jar: &Path) -> Option<(String, Option<String>)> {
    use std::io::Read;
    let file = std::fs::File::open(jar).ok()?;
    let mut zip = zip::ZipArchive::new(file).ok()?;
    let mut entry = zip.by_name("fabric.mod.json").ok()?;
    if entry.size() > 256 * 1024 {
        return None;
    }
    let mut text = String::new();
    entry.read_to_string(&mut text).ok()?;
    let v: serde_json::Value = serde_json::from_str(text.trim_start_matches('\u{feff}')).ok()?;
    let name = v.get("name")?.as_str()?.trim().to_string();
    if name.is_empty() || name.contains("${") {
        return None;
    }
    let version = v
        .get("version")
        .and_then(|x| x.as_str())
        .filter(|s| !s.contains("${"))
        .map(String::from);
    Some((name, version))
}

fn display_name(base: &str) -> String {
    let stem = base
        .rsplit_once('.')
        .filter(|(_, ext)| matches!(*ext, "jar" | "zip"))
        .map(|(s, _)| s)
        .unwrap_or(base);
    stem.to_string()
}

pub fn list_items(game_dir: &Path, kind: ContentKind) -> Vec<InstalledItem> {
    let dir = kind.dir(game_dir);
    let index = ContentIndex::load(game_dir);
    let Ok(entries) = std::fs::read_dir(&dir) else {
        return Vec::new();
    };
    let mut items = Vec::new();
    for entry in entries.flatten() {
        let file_name = entry.file_name().to_string_lossy().to_string();
        if !is_safe_file_name(&file_name) {
            continue;
        }
        let path = entry.path();
        let is_dir = path.is_dir();
        let base = base_name(&file_name);
        if !accepts(kind, base, is_dir) {
            continue;
        }
        let rec = index.record(kind, &file_name);
        let meta = if rec.and_then(|r| r.name.as_ref()).is_none() && kind == ContentKind::Mod {
            read_fabric_meta(&path)
        } else {
            None
        };
        let name = rec
            .and_then(|r| r.name.clone())
            .or_else(|| meta.as_ref().map(|m| m.0.clone()))
            .unwrap_or_else(|| display_name(base));
        let version = rec
            .and_then(|r| r.version.clone())
            .or_else(|| meta.and_then(|m| m.1));
        let size_bytes = if is_dir {
            crate::util::dir_size(&path)
        } else {
            entry.metadata().map(|m| m.len()).unwrap_or(0)
        };
        items.push(InstalledItem {
            enabled: !file_name.ends_with(DISABLED_SUFFIX),
            managed: rec.map(|r| r.core).unwrap_or(false),
            pinned: rec.is_some_and(|r| r.pinned),
            project_id: rec.and_then(|r| r.project_id.clone()),
            icon_url: rec.and_then(|r| r.icon_url.clone()),
            file_name,
            name,
            version,
            size_bytes,
        });
    }
    items.sort_by(|a, b| {
        b.managed
            .cmp(&a.managed)
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
            .then_with(|| a.file_name.cmp(&b.file_name))
    });
    items
}

pub fn count_items(game_dir: &Path, kind: ContentKind) -> u32 {
    let Ok(entries) = std::fs::read_dir(kind.dir(game_dir)) else {
        return 0;
    };
    entries
        .flatten()
        .filter(|e| {
            let name = e.file_name().to_string_lossy().to_string();
            is_safe_file_name(&name) && accepts(kind, base_name(&name), e.path().is_dir())
        })
        .count() as u32
}

fn checked_target(game_dir: &Path, kind: ContentKind, file_name: &str) -> ApiResult<PathBuf> {
    if !is_safe_file_name(file_name) {
        return Err(ApiError::invalid_input("Недопустимое имя файла"));
    }
    let path = kind.dir(game_dir).join(file_name);
    if std::fs::symlink_metadata(&path).is_err() {
        return Err(ApiError::not_found("Файл не найден"));
    }
    Ok(path)
}

pub fn set_enabled(game_dir: &Path, kind: ContentKind, file_name: &str, enabled: bool) -> ApiResult<()> {
    let _files = lock_files();
    let path = checked_target(game_dir, kind, file_name)?;
    let base = base_name(file_name);
    let target = if enabled {
        path.with_file_name(base)
    } else {
        path.with_file_name(format!("{base}{DISABLED_SUFFIX}"))
    };
    if target == path {
        return Ok(());
    }
    if target.exists() {
        return Err(ApiError::invalid_input("Файл с таким именем уже существует"));
    }
    std::fs::rename(&path, &target)?;
    Ok(())
}

pub fn delete_item(game_dir: &Path, kind: ContentKind, file_name: &str) -> ApiResult<()> {
    let _files = lock_files();
    let path = checked_target(game_dir, kind, file_name)?;
    remove_path(&path)?;
    let mut index = ContentIndex::load(game_dir);
    if index.items.remove(&index_key(kind, file_name)).is_some() {
        index.save(game_dir)?;
    }
    Ok(())
}

/// Есть ли закрепление у мода с этим именем файла.
pub fn is_pinned(game_dir: &Path, file_name: &str) -> bool {
    ContentIndex::load(game_dir).record(ContentKind::Mod, file_name).is_some_and(|r| r.pinned)
}

/// Закрепляет или открепляет версию мода.
pub fn set_pinned(game_dir: &Path, file_name: &str, pinned: bool) -> ApiResult<()> {
    let _files = lock_files();
    let path = checked_target(game_dir, ContentKind::Mod, file_name)?;
    if !base_name(file_name).ends_with(".jar") || !path.is_file() {
        return Err(ApiError::invalid_input("Закрепить можно только мод"));
    }
    let mut index = ContentIndex::load(game_dir);
    let key = index_key(ContentKind::Mod, file_name);
    let slug = index.items.get(&key).and_then(|r| r.slug.as_deref());
    if pinned && matches!(slug, Some(crate::core::LOCAL_MOD_SLUG | crate::core::COMPANION_SLUG)) {
        return Err(ApiError::invalid_input("Этот мод обновляется вместе с лаунчером, закрепить его нельзя"));
    }
    let rec = index.items.entry(key.clone()).or_default();
    rec.pinned = pinned;
    if *rec == ContentRecord::default() {
        index.items.remove(&key);
    }
    index.save(game_dir)?;
    Ok(())
}

// ---------- Modrinth: версии ----------

#[derive(Deserialize, Debug, Clone)]
pub struct MrVersion {
    pub id: String,
    #[serde(default)]
    pub project_id: String,
    #[serde(default)]
    pub version_number: String,
    #[serde(default)]
    pub version_type: String,
    #[serde(default)]
    pub date_published: String,
    #[serde(default)]
    pub game_versions: Vec<String>,
    #[serde(default)]
    pub loaders: Vec<String>,
    #[serde(default)]
    pub files: Vec<MrFile>,
    #[serde(default)]
    pub dependencies: Vec<MrDependency>,
}

#[derive(Deserialize, Debug, Clone)]
pub struct MrDependency {
    #[serde(default)]
    pub project_id: Option<String>,
    #[serde(default)]
    pub dependency_type: String,
}

#[derive(Deserialize, Debug, Clone)]
pub struct MrFile {
    pub url: String,
    pub filename: String,
    #[serde(default)]
    pub primary: bool,
    #[serde(default)]
    pub size: Option<u64>,
    #[serde(default)]
    pub hashes: MrHashes,
}

#[derive(Deserialize, Debug, Clone, Default)]
pub struct MrHashes {
    #[serde(default)]
    pub sha1: Option<String>,
    #[serde(default)]
    pub sha512: Option<String>,
}

impl MrFile {
    pub fn hash(&self) -> Result<Hash> {
        match (&self.hashes.sha512, &self.hashes.sha1) {
            (Some(h), _) => Ok(Hash::Sha512(h.clone())),
            (None, Some(h)) => Ok(Hash::Sha1(h.clone())),
            _ => bail!("Modrinth не прислал хэш файла"),
        }
    }
}

pub fn rank(version_type: &str) -> u8 {
    match version_type {
        "release" => 0,
        "beta" => 1,
        "alpha" => 2,
        _ => 3,
    }
}

/// Версия под игру `mc`: release → beta → alpha, внутри типа — самая свежая.
/// Файл — основной (иначе первый) с подходящим расширением.
pub fn pick_version<'a>(versions: &'a [MrVersion], kind: ContentKind, mc: &str) -> Option<(&'a MrVersion, &'a MrFile)> {
    pick_version_for(versions, kind.loaders(), kind.extension(), mc)
}

/// То же для произвольных загрузчиков и расширения (модпаки: `fabric`, `.mrpack`).
pub fn pick_version_for<'a>(
    versions: &'a [MrVersion],
    loaders: &[&str],
    ext: &str,
    mc: &str,
) -> Option<(&'a MrVersion, &'a MrFile)> {
    suitable_versions_for(versions, loaders, ext, mc).into_iter().next()
}

/// Все версии под игру `mc` в порядке предпочтения (как у `pick_version`).
pub fn suitable_versions<'a>(versions: &'a [MrVersion], kind: ContentKind, mc: &str) -> Vec<(&'a MrVersion, &'a MrFile)> {
    suitable_versions_for(versions, kind.loaders(), kind.extension(), mc)
}

pub fn suitable_versions_for<'a>(
    versions: &'a [MrVersion],
    loaders: &[&str],
    ext: &str,
    mc: &str,
) -> Vec<(&'a MrVersion, &'a MrFile)> {
    let mut suitable: Vec<(&MrVersion, &MrFile)> = versions
        .iter()
        .filter(|v| v.loaders.is_empty() || v.loaders.iter().any(|l| loaders.contains(&l.as_str())))
        .filter(|v| v.game_versions.is_empty() || v.game_versions.iter().any(|g| g == mc))
        .filter_map(|v| {
            let usable = |f: &&MrFile| is_safe_file_name(&f.filename) && f.filename.to_lowercase().ends_with(ext);
            let file = v.files.iter().filter(usable).find(|f| f.primary).or_else(|| v.files.iter().find(usable))?;
            Some((v, file))
        })
        .collect();
    suitable.sort_by(|a, b| {
        rank(&a.0.version_type)
            .cmp(&rank(&b.0.version_type))
            .then_with(|| b.0.date_published.cmp(&a.0.date_published))
    });
    suitable
}

/// Обязательные зависимости версии (project id).
pub fn required_deps(v: &MrVersion) -> Vec<String> {
    let mut out = Vec::new();
    for d in &v.dependencies {
        if d.dependency_type == "required" {
            if let Some(p) = &d.project_id {
                if is_modrinth_id(p) && !out.contains(p) {
                    out.push(p.clone());
                }
            }
        }
    }
    out
}

/// Id или слаг проекта Modrinth.
pub fn is_modrinth_id(s: &str) -> bool {
    (1..=64).contains(&s.len())
        && s.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

pub fn versions_url(project: &str, kind: ContentKind, mc: &str) -> Result<String> {
    versions_url_for(project, kind.loaders(), mc)
}

pub fn versions_url_for(project: &str, loaders: &[&str], mc: &str) -> Result<String> {
    if !is_modrinth_id(project) {
        bail!("Некорректный id проекта");
    }
    let loaders = serde_json::to_string(loaders)?;
    let games = serde_json::to_string(&[mc])?;
    let url = reqwest::Url::parse_with_params(
        &format!("{API}/project/{project}/version"),
        [("loaders", loaders), ("game_versions", games)],
    )?;
    Ok(url.to_string())
}

pub async fn fetch_versions(
    client: &reqwest::Client,
    project: &str,
    kind: ContentKind,
    mc: &str,
) -> Result<Vec<MrVersion>> {
    net::get_json(client, &versions_url(project, kind, mc)?).await
}

pub async fn fetch_versions_for(
    client: &reqwest::Client,
    project: &str,
    loaders: &[&str],
    mc: &str,
) -> Result<Vec<MrVersion>> {
    net::get_json(client, &versions_url_for(project, loaders, mc)?).await
}

#[derive(Deserialize)]
struct MrProject {
    #[serde(default)]
    slug: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    icon_url: Option<String>,
}

/// Скачивает файл версии в `dir` (пропускает, если уже совпадает по хэшу).
#[cfg(test)]
pub async fn download_file(
    client: &reqwest::Client,
    dir: &Path,
    file: &MrFile,
    on_progress: net::ProgressFn<'_>,
) -> Result<PathBuf> {
    let hash = file.hash()?;
    let dest = dir.join(&file.filename);
    if !net::file_matches(&dest, &hash).await {
        net::download(client, &file.url, &dest, Some(&hash), on_progress).await?;
    }
    Ok(dest)
}

/// Удаляет файлы других версий того же проекта/слага в папке.
pub fn drop_other_versions(
    game_dir: &Path,
    kind: ContentKind,
    index: &mut ContentIndex,
    slug: Option<&str>,
    project_id: Option<&str>,
    keep_base: &str,
) {
    let dir = kind.dir(game_dir);
    let stale: Vec<String> = {
        let prefix = format!("{}/", kind.dir_name());
        index
            .items
            .iter()
            .filter(|(k, r)| {
                k.starts_with(&prefix)
                    && &k[prefix.len()..] != keep_base
                    && ((slug.is_some() && r.slug.as_deref() == slug)
                        || (project_id.is_some() && r.project_id.as_deref() == project_id))
            })
            .map(|(k, _)| k.clone())
            .collect()
    };
    for key in stale {
        let base = &key[kind.dir_name().len() + 1..];
        if is_safe_file_name(base) {
            if let Some((p, _)) = existing_path(&dir, base) {
                let _ = remove_path(&p);
            }
        }
        index.items.remove(&key);
    }
}

// ---------- Modrinth: поиск ----------

/// Тип поиска в каталоге: контент профиля или модпаки.
#[derive(Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum CatalogKind {
    Mod,
    Resourcepack,
    Shader,
    Modpack,
}

impl CatalogKind {
    /// Во что ставится: модпак становится профилем, а не файлом.
    pub fn content(self) -> Option<ContentKind> {
        match self {
            CatalogKind::Mod => Some(ContentKind::Mod),
            CatalogKind::Resourcepack => Some(ContentKind::Resourcepack),
            CatalogKind::Shader => Some(ContentKind::Shader),
            CatalogKind::Modpack => None,
        }
    }
}

#[derive(Deserialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct CatalogQuery {
    pub query: String,
    pub kind: CatalogKind,
    pub sort: String,
    pub offset: u32,
    pub limit: u32,
    /// Категория Modrinth (`[a-z0-9-]{1,40}`), например `optimization`.
    #[serde(default)]
    pub category: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CatalogHit {
    pub project_id: String,
    pub slug: String,
    pub title: String,
    pub author: String,
    pub description: String,
    pub downloads: u64,
    pub follows: u64,
    pub icon_url: Option<String>,
    pub gallery_url: Option<String>,
    pub categories: Vec<String>,
    pub installed: bool,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CatalogPage {
    pub hits: Vec<CatalogHit>,
    pub total: u64,
    pub offset: u32,
    pub limit: u32,
}

#[derive(Deserialize, Debug, Clone, Default)]
struct RawSearch {
    #[serde(default)]
    hits: Vec<RawHit>,
    #[serde(default)]
    total_hits: u64,
}

#[derive(Deserialize, Debug, Clone)]
struct RawHit {
    project_id: String,
    #[serde(default)]
    slug: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    author: String,
    #[serde(default)]
    description: String,
    #[serde(default)]
    downloads: u64,
    #[serde(default)]
    follows: u64,
    #[serde(default)]
    icon_url: Option<String>,
    #[serde(default)]
    categories: Vec<String>,
    #[serde(default)]
    gallery: Vec<String>,
    #[serde(default)]
    featured_gallery: Option<String>,
}

pub fn valid_category(c: &str) -> bool {
    (1..=40).contains(&c.len()) && c.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-')
}

/// Facets поиска; категория добавляется отдельной группой `["categories:<cat>"]`.
pub fn facets(kind: CatalogKind, category: Option<&str>, mc: &str) -> ApiResult<String> {
    if !versions::is_valid_id(mc) {
        return Err(ApiError::invalid_input("Некорректная версия Minecraft"));
    }
    let version = format!(r#"["versions:{mc}"]"#);
    let mut s = match kind {
        CatalogKind::Mod => format!(r#"[["project_type:mod"],["categories:fabric"],{version}]"#),
        CatalogKind::Resourcepack => format!(r#"[["project_type:resourcepack"],{version}]"#),
        CatalogKind::Shader => {
            format!(r#"[["project_type:shader"],{version},["categories:iris","categories:optifine"]]"#)
        }
        CatalogKind::Modpack => format!(r#"[["project_type:modpack"],["categories:fabric"],{version}]"#),
    };
    if let Some(cat) = category {
        if !valid_category(cat) {
            return Err(ApiError::invalid_input("Некорректная категория каталога"));
        }
        s.pop();
        s.push_str(&format!(r#",["categories:{cat}"]]"#));
    }
    Ok(s)
}

pub fn sort_index(sort: &str) -> ApiResult<&'static str> {
    Ok(match sort {
        "relevance" => "relevance",
        "downloads" => "downloads",
        "follows" => "follows",
        "updated" => "updated",
        "newest" => "newest",
        _ => return Err(ApiError::invalid_input("Неизвестная сортировка")),
    })
}

pub fn search_url(q: &CatalogQuery, mc: &str) -> ApiResult<(String, u32, u32)> {
    let index = sort_index(&q.sort)?;
    let query = q.query.trim();
    if query.chars().count() > 100 || query.chars().any(|c| c.is_control()) {
        return Err(ApiError::invalid_input("Слишком длинный запрос"));
    }
    let limit = q.limit.clamp(1, 40);
    let offset = q.offset.min(10_000);
    let url = reqwest::Url::parse_with_params(
        &format!("{API}/search"),
        [
            ("query", query.to_string()),
            ("facets", facets(q.kind, q.category.as_deref(), mc)?),
            ("index", index.to_string()),
            ("offset", offset.to_string()),
            ("limit", limit.to_string()),
        ],
    )
    .map_err(|e| ApiError::invalid_input(e.to_string()))?;
    Ok((url.to_string(), offset, limit))
}

fn page_from_raw(raw: RawSearch, offset: u32, limit: u32, installed: &HashSet<String>) -> CatalogPage {
    CatalogPage {
        total: raw.total_hits,
        offset,
        limit,
        hits: raw
            .hits
            .into_iter()
            .map(|h| CatalogHit {
                installed: installed.contains(&h.project_id),
                gallery_url: h
                    .featured_gallery
                    .clone()
                    .or_else(|| h.gallery.first().cloned()),
                project_id: h.project_id,
                slug: h.slug,
                title: h.title,
                author: h.author,
                description: h.description,
                downloads: h.downloads,
                follows: h.follows,
                icon_url: h.icon_url,
                categories: h.categories,
            })
            .collect(),
    }
}

#[cfg(test)]
pub fn parse_search(json: &str, offset: u32, limit: u32, installed: &HashSet<String>) -> Result<CatalogPage> {
    let raw: RawSearch = serde_json::from_str(json).context("Некорректный ответ Modrinth")?;
    Ok(page_from_raw(raw, offset, limit, installed))
}

/// Кэш ответов поиска (в памяти, 5 минут).
#[derive(Default)]
pub struct SearchCache {
    entries: Mutex<HashMap<String, (Instant, RawSearch)>>,
}

impl SearchCache {
    pub fn clear(&self) {
        if let Ok(mut m) = self.entries.lock() {
            m.clear();
        }
    }
    fn get(&self, url: &str) -> Option<RawSearch> {
        let m = self.entries.lock().ok()?;
        m.get(url)
            .filter(|(t, _)| t.elapsed() < SEARCH_TTL)
            .map(|(_, r)| r.clone())
    }
    fn put(&self, url: String, raw: RawSearch) {
        if let Ok(mut m) = self.entries.lock() {
            m.retain(|_, (t, _)| t.elapsed() < SEARCH_TTL);
            if m.len() >= SEARCH_CACHE_MAX {
                m.clear();
            }
            m.insert(url, (Instant::now(), raw));
        }
    }
}

pub fn installed_project_ids(game_dir: &Path) -> HashSet<String> {
    ContentIndex::load(game_dir)
        .items
        .into_values()
        .filter_map(|r| r.project_id)
        .collect()
}

/// `installed` — id проектов, которые считаются установленными (для модпаков — из профилей).
pub async fn search(
    client: &reqwest::Client,
    cache: &SearchCache,
    q: &CatalogQuery,
    installed: &HashSet<String>,
    mc: &str,
) -> Result<CatalogPage> {
    let (url, offset, limit) = search_url(q, mc)?;
    let raw = match cache.get(&url) {
        Some(r) => r,
        None => {
            let text = net::get_text(client, &url).await?;
            let raw: RawSearch = serde_json::from_str(&text).context("Некорректный ответ Modrinth")?;
            cache.put(url, raw.clone());
            raw
        }
    };
    Ok(page_from_raw(raw, offset, limit, installed))
}

// ---------- Modrinth: установка ----------

struct Planned {
    project_id: String,
    version: MrVersion,
    file: MrFile,
    /// Игрок сам выбрал не ту версию, что мы советуем: обновления не должны её заменить.
    chosen: bool,
}

/// Находит версию проекта и обязательные зависимости (для модов). `version` — id версии самого проекта.
async fn plan(
    client: &reqwest::Client,
    project_id: &str,
    kind: ContentKind,
    installed: &HashSet<String>,
    mc: &str,
    version: Option<&str>,
) -> Result<Vec<Planned>> {
    let mut out: Vec<Planned> = Vec::new();
    let mut queue = vec![project_id.to_string()];
    let mut seen: HashSet<String> = HashSet::new();
    while let Some(pid) = queue.pop() {
        if !seen.insert(pid.clone()) {
            continue;
        }
        let is_root = pid == project_id;
        if !is_root && installed.contains(&pid) {
            continue;
        }
        if out.len() >= MAX_PLAN {
            bail!("Слишком много зависимостей");
        }
        let versions = fetch_versions(client, &pid, kind, mc).await.with_context(|| {
            if is_root {
                "Не удалось получить версии".to_string()
            } else {
                format!("Не удалось получить зависимость {pid}")
            }
        })?;
        let best = pick_version(&versions, kind, mc);
        let picked = match version.filter(|_| is_root) {
            Some(id) => suitable_versions(&versions, kind, mc).into_iter().find(|(v, _)| v.id == id),
            None => best,
        };
        let Some((v, f)) = picked else {
            if is_root && version.is_some() {
                bail!(ApiError::not_found(format!("Этой версии под Minecraft {mc} больше нет")));
            }
            if is_root {
                bail!(ApiError::not_found(format!("Нет версии под Minecraft {mc}")));
            }
            bail!("У зависимости {pid} нет версии под Minecraft {mc}");
        };
        if kind == ContentKind::Mod {
            queue.extend(required_deps(v));
        }
        let chosen = kind == ContentKind::Mod && best.is_some_and(|(b, _)| b.id != v.id);
        let (v, f) = (v.clone(), f.clone());
        out.push(Planned {
            chosen,
            project_id: if v.project_id.is_empty() { pid } else { v.project_id.clone() },
            version: v,
            file: f,
        });
    }
    // Зависимости ставим раньше основного проекта.
    out.reverse();
    Ok(out)
}

/// Базовые имена файлов проекта, которые есть на диске.
pub fn project_files(game_dir: &Path, kind: ContentKind, project_id: &str) -> Vec<String> {
    let dir = kind.dir(game_dir);
    let prefix = format!("{}/", kind.dir_name());
    ContentIndex::load(game_dir)
        .items
        .iter()
        .filter(|(_, r)| r.project_id.as_deref() == Some(project_id))
        .filter_map(|(k, _)| k.strip_prefix(&prefix))
        .filter(|base| is_safe_file_name(base) && existing_path(&dir, base).is_some())
        .map(String::from)
        .collect()
}

/// Ставит версию из каталога вместо прежних: выключенная заменяется выключенной. `staged` — только что
/// скачанный файл, `None` — нужный уже лежит в папке. `had` — до скачивания проект был установлен.
fn place_download(
    game_dir: &Path,
    kind: ContentKind,
    staged: Option<&Path>,
    file_name: &str,
    rec: ContentRecord,
    had: bool,
) -> Result<()> {
    let _files = lock_files();
    let dir = kind.dir(game_dir);
    let project = rec.project_id.clone().unwrap_or_default();
    let old = project_files(game_dir, kind, &project);
    if had && old.is_empty() {
        bail!(ApiError::not_found("Пока качалась новая версия, старую удалили — ничего не установлено"));
    }
    let disabled = !old.is_empty() && old.iter().all(|base| existing_path(&dir, base).is_some_and(|(_, on)| !on));
    let off = format!("{file_name}{DISABLED_SUFFIX}");
    let (target, other) = if disabled { (off.as_str(), file_name) } else { (file_name, off.as_str()) };
    match staged {
        Some(part) => std::fs::rename(part, dir.join(target))?,
        None if dir.join(target).exists() => {}
        None => std::fs::rename(dir.join(other), dir.join(target)).context("Файл удалили, пока шла установка")?,
    }
    // Копия той же версии в другом состоянии — наша же: вторая не нужна.
    if old.iter().any(|base| base == file_name) && dir.join(other).exists() {
        std::fs::remove_file(dir.join(other))?;
    }
    let mut index = ContentIndex::load(game_dir);
    drop_other_versions(game_dir, kind, &mut index, None, Some(&project), file_name);
    index.items.insert(index_key(kind, file_name), rec);
    index.save(game_dir)
}

fn emit(sink: &dyn ContentSink, profile_id: &str, project_id: &str, stage: &str, cur: u64, total: u64, msg: Option<String>) {
    sink.emit(ContentProgress {
        profile_id: profile_id.to_string(),
        project_id: project_id.to_string(),
        stage: stage.to_string(),
        current: cur,
        total,
        message: msg,
    });
}

/// `version` — id версии, которую выбрал игрок; `None` — та, что советуем. Отдаёт имя файла самого проекта.
#[allow(clippy::too_many_arguments)]
pub async fn install(
    client: &reqwest::Client,
    sink: &dyn ContentSink,
    profile_id: &str,
    game_dir: &Path,
    project_id: &str,
    kind: ContentKind,
    mc: &str,
    version: Option<&str>,
) -> Result<String> {
    emit(sink, profile_id, project_id, "resolve", 0, 0, None);
    let result = install_inner(client, sink, profile_id, game_dir, project_id, kind, mc, version).await;
    match &result {
        Ok(_) => emit(sink, profile_id, project_id, "done", 1, 1, None),
        Err(e) => emit(sink, profile_id, project_id, "error", 0, 0, Some(format!("{e:#}"))),
    }
    result
}

#[allow(clippy::too_many_arguments)]
async fn install_inner(
    client: &reqwest::Client,
    sink: &dyn ContentSink,
    profile_id: &str,
    game_dir: &Path,
    project_id: &str,
    kind: ContentKind,
    mc: &str,
    version: Option<&str>,
) -> Result<String> {
    if !is_modrinth_id(project_id) {
        return Err(ApiError::invalid_input("Некорректный id проекта").into());
    }
    let dir = kind.dir(game_dir);
    std::fs::create_dir_all(&dir)?;
    sweep_staged(&dir, STAGED_KEEP);
    let index = ContentIndex::load(game_dir);
    let pinned = index.find(kind, None, Some(project_id)).is_some_and(|(base, r)| r.pinned && existing_path(&dir, &base).is_some());
    if pinned && version.is_none() {
        return Err(ApiError::invalid_input("Версия мода закреплена. Открепите, чтобы поставить другую").into());
    }
    let installed = installed_project_ids(game_dir);
    let planned = plan(client, project_id, kind, &installed, mc, version).await?;

    for p in &planned {
        let pid = p.project_id.as_str();
        emit(sink, profile_id, pid, "download", 0, 0, Some(p.file.filename.clone()));
        let last = std::sync::atomic::AtomicU64::new(0);
        let on_progress = |got: u64, total: Option<u64>| {
            use std::sync::atomic::Ordering::Relaxed;
            let total = total.unwrap_or(0);
            if got >= last.load(Relaxed) + (256 << 10) || got == total {
                last.store(got, Relaxed);
                emit(sink, profile_id, pid, "download", got, total, None);
            }
        };
        // Качаем под скрытым именем: на место файл встаёт под замком, вместе с уборкой старой версии.
        let hash = p.file.hash()?;
        let had = !project_files(game_dir, kind, pid).is_empty();
        let mut staged = None;
        let present = dir.join(&p.file.filename);
        let off = dir.join(format!("{}{DISABLED_SUFFIX}", p.file.filename));
        if !net::file_matches(&present, &hash).await && !net::file_matches(&off, &hash).await {
            let part = dir.join(format!("{STAGED_PREFIX}{}", p.file.filename));
            net::download(client, &p.file.url, &part, Some(&hash), &on_progress).await?;
            staged = Some(part);
        }
        let info: Option<MrProject> = net::get_json(client, &format!("{API}/project/{pid}")).await.ok();
        let slug = info.as_ref().map(|i| i.slug.clone()).filter(|s| !s.is_empty());
        let rec = ContentRecord {
            project_id: Some(p.project_id.clone()),
            slug: slug.clone(),
            name: info.as_ref().map(|i| i.title.clone()).filter(|s| !s.is_empty()),
            version: Some(p.version.version_number.clone()).filter(|s| !s.is_empty()),
            icon_url: info.and_then(|i| i.icon_url),
            core: false,
            pinned: p.chosen,
        };
        let placed = place_download(game_dir, kind, staged.as_deref(), &p.file.filename, rec, had);
        if let Some(part) = staged.filter(|_| placed.is_err()) {
            let _ = std::fs::remove_file(part);
        }
        placed?;
        if pid != project_id {
            emit(sink, profile_id, pid, "done", 1, 1, None);
        }
    }
    // Сам проект в плане последний: зависимости идут раньше.
    planned.last().map(|p| p.file.filename.clone()).context("Нечего устанавливать")
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    #[test]
    fn leftovers_of_a_broken_install_are_swept_but_fresh_ones_stay() {
        let tmp = TempDir::new("staged");
        for f in [".phase-new-a.jar", ".phase-new-b.jar.part", "a.jar", ".phase-drop-1-0.part"] {
            std::fs::write(tmp.path().join(f), b"x").unwrap();
        }
        sweep_staged(tmp.path(), STAGED_KEEP);
        assert!(tmp.path().join(".phase-new-a.jar").exists());
        sweep_staged(tmp.path(), Duration::ZERO);
        let mut left: Vec<_> = std::fs::read_dir(tmp.path()).unwrap().flatten().map(|e| e.file_name().to_string_lossy().to_string()).collect();
        left.sort();
        assert_eq!(left, [".phase-drop-1-0.part", "a.jar"]);
    }

    fn fixture() -> Vec<MrVersion> {
        serde_json::from_str(include_str!("../tests/fixtures/modrinth_versions.json")).unwrap()
    }

    #[test]
    fn a_catalog_version_takes_the_state_of_the_one_it_replaces() {
        let d = TempDir::new("catalog-place");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        let rec = || ContentRecord { project_id: Some("P1".into()), ..Default::default() };
        let staged = mods.join(".phase-new-a-2.jar");
        std::fs::write(mods.join("a-1.jar.disabled"), b"old").unwrap();
        let mut index = ContentIndex::default();
        index.items.insert("mods/a-1.jar".into(), rec());
        index.save(d.path()).unwrap();
        std::fs::write(&staged, b"new").unwrap();
        place_download(d.path(), ContentKind::Mod, Some(&staged), "a-2.jar", rec(), true).unwrap();
        assert!(mods.join("a-2.jar.disabled").is_file());
        assert!(!mods.join("a-2.jar").exists() && !mods.join("a-1.jar.disabled").exists());

        delete_item(d.path(), ContentKind::Mod, "a-2.jar.disabled").unwrap();
        std::fs::write(&staged, b"new").unwrap();
        assert!(place_download(d.path(), ContentKind::Mod, Some(&staged), "a-3.jar", rec(), true).is_err());
        assert!(!mods.join("a-3.jar").exists() && !mods.join("a-3.jar.disabled").exists());
    }

    #[test]
    fn facets_match_contract() {
        let f = |k| facets(k, None, "1.21.1").unwrap();
        assert_eq!(
            f(CatalogKind::Mod),
            r#"[["project_type:mod"],["categories:fabric"],["versions:1.21.1"]]"#
        );
        assert_eq!(
            f(CatalogKind::Resourcepack),
            r#"[["project_type:resourcepack"],["versions:1.21.1"]]"#
        );
        assert_eq!(
            f(CatalogKind::Shader),
            r#"[["project_type:shader"],["versions:1.21.1"],["categories:iris","categories:optifine"]]"#
        );
        assert_eq!(
            f(CatalogKind::Modpack),
            r#"[["project_type:modpack"],["categories:fabric"],["versions:1.21.1"]]"#
        );
        for k in [CatalogKind::Mod, CatalogKind::Resourcepack, CatalogKind::Shader, CatalogKind::Modpack] {
            serde_json::from_str::<serde_json::Value>(&f(k)).unwrap();
            let with = facets(k, Some("optimization"), "1.21.1").unwrap();
            let v: serde_json::Value = serde_json::from_str(&with).unwrap();
            assert_eq!(v.as_array().unwrap().last().unwrap()[0], "categories:optimization");
        }
    }

    #[test]
    fn filters_follow_the_profile_version() {
        for (kind, mc) in [(CatalogKind::Mod, "1.16.5"), (CatalogKind::Shader, "26.4.1"), (CatalogKind::Modpack, "1.20.1")] {
            let f = facets(kind, None, mc).unwrap();
            assert!(f.contains(&format!("versions:{mc}")) && !f.contains("1.21.1"), "{f}");
        }
        assert!(facets(CatalogKind::Mod, None, "../evil").is_err());
        assert!(versions_url("sodium", ContentKind::Mod, "26.4.1").unwrap().contains("26.4.1"));
        assert!(pick_version(&fixture(), ContentKind::Mod, "1.16.5").is_none());
    }

    #[test]
    fn category_is_validated() {
        for ok in ["a", "optimization", "world-gen", "x1-2"] {
            assert!(valid_category(ok), "{ok}");
        }
        let long = "x".repeat(41);
        for bad in ["", "Upper", "a b", "a\"]", long.as_str(), "../x", "a,b", "a_b"] {
            assert!(!valid_category(bad), "{bad}");
            assert_eq!(
                facets(CatalogKind::Mod, Some(bad), "1.21.1").unwrap_err().code,
                crate::error::ErrorCode::InvalidInput
            );
        }
        let q = CatalogQuery {
            query: String::new(),
            kind: CatalogKind::Modpack,
            sort: "downloads".into(),
            offset: 0,
            limit: 10,
            category: Some("bad cat".into()),
        };
        assert!(search_url(&q, "1.21.1").is_err());
        let q = CatalogQuery { category: Some("adventure".into()), ..q };
        assert!(search_url(&q, "1.21.1").unwrap().0.contains("adventure"));
        let parsed: CatalogQuery =
            serde_json::from_str(r#"{"query":"","kind":"modpack","sort":"relevance","offset":0,"limit":5}"#).unwrap();
        assert_eq!(parsed.kind, CatalogKind::Modpack);
        assert_eq!(parsed.category, None);
    }

    #[test]
    fn search_url_has_params_and_limits() {
        let q = CatalogQuery {
            query: "fps boost".into(),
            kind: CatalogKind::Shader,
            sort: "downloads".into(),
            offset: 40,
            limit: 500,
            category: None,
        };
        let (url, offset, limit) = search_url(&q, "1.21.1").unwrap();
        assert_eq!((offset, limit), (40, 40));
        assert!(url.starts_with("https://api.modrinth.com/v2/search?"));
        assert!(url.contains("index=downloads"));
        assert!(url.contains("limit=40"));
        assert!(url.contains("query=fps+boost") || url.contains("query=fps%20boost"));
        assert!(url.contains("project_type%3Ashader") || url.contains("project_type:shader"));
        assert!(net::ensure_allowed(&url).is_ok());
        let bad = CatalogQuery { sort: "evil".into(), ..q };
        assert!(search_url(&bad, "1.21.1").is_err());
    }

    #[test]
    fn parses_search_fixture() {
        let installed: HashSet<String> = ["AANobbMI".to_string()].into();
        let page = parse_search(
            include_str!("../tests/fixtures/modrinth_search.json"),
            0,
            20,
            &installed,
        )
        .unwrap();
        assert_eq!(page.total, 2);
        assert_eq!(page.hits[0].slug, "sodium");
        assert!(page.hits[0].installed);
        assert_eq!(
            page.hits[0].gallery_url.as_deref(),
            Some("https://cdn.modrinth.com/data/AANobbMI/images/a.png")
        );
        assert!(!page.hits[1].installed && page.hits[1].icon_url.is_none());
        let v = serde_json::to_value(&page).unwrap();
        assert!(v["hits"][0]["projectId"].is_string());
        assert!(v["hits"][0]["galleryUrl"].is_string());
    }

    #[test]
    fn picks_latest_release_primary_file() {
        let versions = fixture();
        let (v, f) = pick_version(&versions, ContentKind::Mod, "1.21.1").unwrap();
        assert_eq!(v.id, "rel2");
        assert_eq!(f.filename, "sodium-fabric-0.6.0.jar");
        assert_eq!(f.hashes.sha1.as_deref(), Some("3333333333333333333333333333333333333333"));
    }

    #[test]
    fn version_type_order_release_beta_alpha() {
        let versions = fixture();
        let only_beta: Vec<MrVersion> = versions.iter().filter(|v| v.version_type == "beta").cloned().collect();
        assert_eq!(pick_version(&only_beta, ContentKind::Mod, "1.21.1").unwrap().0.id, "beta1");
        let mut alpha = only_beta.clone();
        alpha[0].version_type = "alpha".into();
        alpha[0].id = "alpha1".into();
        let mut mixed = alpha.clone();
        mixed.extend(only_beta.clone());
        assert_eq!(pick_version(&mixed, ContentKind::Mod, "1.21.1").unwrap().0.id, "beta1");
        assert_eq!(pick_version(&alpha, ContentKind::Mod, "1.21.1").unwrap().0.id, "alpha1");
        assert!(pick_version(&[], ContentKind::Mod, "1.21.1").is_none());
        // Для шейдеров загрузчик fabric не подходит.
        assert!(pick_version(&versions, ContentKind::Shader, "1.21.1").is_none());
    }

    #[test]
    fn required_dependencies_only() {
        let versions = fixture();
        let rel2 = versions.iter().find(|v| v.id == "rel2").unwrap();
        assert_eq!(required_deps(rel2), vec!["P7dR8mSH".to_string()]);
        let rel1 = versions.iter().find(|v| v.id == "rel1").unwrap();
        assert!(required_deps(rel1).is_empty());
        assert!(is_modrinth_id("P7dR8mSH") && is_modrinth_id("fabric-api"));
        assert!(!is_modrinth_id("../x") && !is_modrinth_id("a b") && !is_modrinth_id(""));
        let url = versions_url("sodium", ContentKind::Mod, "1.21.1").unwrap();
        assert!(url.contains("loaders=") && url.contains("game_versions="));
        assert!(versions_url("a/b", ContentKind::Mod, "1.21.1").is_err());
    }

    fn make_game_dir() -> TempDir {
        let d = TempDir::new("content");
        std::fs::create_dir_all(d.path().join("mods")).unwrap();
        std::fs::write(d.path().join("mods/zeta.jar"), b"z").unwrap();
        std::fs::write(d.path().join("mods/alpha.jar.disabled"), b"a").unwrap();
        std::fs::write(d.path().join("mods/sodium-0.6.jar"), b"s").unwrap();
        std::fs::write(d.path().join("mods/readme.txt"), b"x").unwrap();
        d
    }

    #[test]
    fn lists_sorted_with_managed_first() {
        let d = make_game_dir();
        let mut idx = ContentIndex::default();
        idx.items.insert(
            index_key(ContentKind::Mod, "sodium-0.6.jar"),
            ContentRecord {
                name: Some("Sodium".into()),
                version: Some("0.6".into()),
                core: true,
                slug: Some("sodium".into()),
                ..Default::default()
            },
        );
        idx.save(d.path()).unwrap();
        let items = list_items(d.path(), ContentKind::Mod);
        let names: Vec<_> = items.iter().map(|i| i.file_name.as_str()).collect();
        assert_eq!(names, ["sodium-0.6.jar", "alpha.jar.disabled", "zeta.jar"]);
        assert!(items[0].managed && items[0].enabled);
        assert!(!items[1].enabled && !items[1].managed);
        assert_eq!(items[1].name, "alpha");
        assert_eq!(count_items(d.path(), ContentKind::Mod), 3);
        assert_eq!(count_items(d.path(), ContentKind::Shader), 0);
    }

    #[test]
    fn enable_disable_and_delete_are_safe() {
        let d = make_game_dir();
        let g = d.path();
        set_enabled(g, ContentKind::Mod, "zeta.jar", false).unwrap();
        assert!(g.join("mods/zeta.jar.disabled").is_file() && !g.join("mods/zeta.jar").exists());
        set_enabled(g, ContentKind::Mod, "zeta.jar.disabled", true).unwrap();
        assert!(g.join("mods/zeta.jar").is_file());
        // идемпотентно
        set_enabled(g, ContentKind::Mod, "zeta.jar", true).unwrap();
        for bad in ["../x.jar", "..\\x.jar", "a/b.jar", "C:\\a.jar", "/etc/passwd", "", ".disabled"] {
            let e = set_enabled(g, ContentKind::Mod, bad, false).unwrap_err();
            assert_eq!(e.code, crate::error::ErrorCode::InvalidInput, "{bad}");
            let e = delete_item(g, ContentKind::Mod, bad).unwrap_err();
            assert_eq!(e.code, crate::error::ErrorCode::InvalidInput, "{bad}");
        }
        assert_eq!(
            delete_item(g, ContentKind::Mod, "missing.jar").unwrap_err().code,
            crate::error::ErrorCode::NotFound
        );
        delete_item(g, ContentKind::Mod, "alpha.jar.disabled").unwrap();
        assert!(!g.join("mods/alpha.jar.disabled").exists());
    }

    #[test]
    fn deletes_resourcepack_folder() {
        let d = TempDir::new("packs");
        std::fs::create_dir_all(d.path().join("resourcepacks/MyPack/assets")).unwrap();
        std::fs::write(d.path().join("resourcepacks/MyPack/pack.mcmeta"), b"{}").unwrap();
        std::fs::write(d.path().join("resourcepacks/other.zip"), b"x").unwrap();
        let items = list_items(d.path(), ContentKind::Resourcepack);
        assert_eq!(items.len(), 2);
        delete_item(d.path(), ContentKind::Resourcepack, "MyPack").unwrap();
        assert!(!d.path().join("resourcepacks/MyPack").exists());
    }

    #[test]
    fn imports_v01_manifest_once() {
        let d = TempDir::new("legacy");
        std::fs::create_dir_all(d.path().join("mods")).unwrap();
        std::fs::write(
            d.path().join("mods/.phase-managed.json"),
            r#"{"mods":{"sodium":{"filename":"sodium-0.5.jar","sha1":"x","version":"0.5"},
                 "phase-core":{"filename":"phase-core-0.1.jar","sha1":"y","version":"local"},
                 "evil":{"filename":"../x.jar","sha1":"z","version":"1"}}}"#,
        )
        .unwrap();
        let idx = ContentIndex::load(d.path());
        assert_eq!(idx.items.len(), 2);
        let r = idx.record(ContentKind::Mod, "sodium-0.5.jar").unwrap();
        assert!(r.core);
        assert_eq!(r.slug.as_deref(), Some("sodium"));
        assert!(!d.path().join("mods/.phase-managed.json").exists());
    }

    #[test]
    fn drop_other_versions_removes_old_files() {
        let d = TempDir::new("stale");
        std::fs::create_dir_all(d.path().join("mods")).unwrap();
        std::fs::write(d.path().join("mods/old-1.jar"), b"x").unwrap();
        std::fs::write(d.path().join("mods/new-2.jar"), b"x").unwrap();
        let mut idx = ContentIndex::default();
        idx.items.insert(
            index_key(ContentKind::Mod, "old-1.jar"),
            ContentRecord { project_id: Some("P1".into()), ..Default::default() },
        );
        drop_other_versions(d.path(), ContentKind::Mod, &mut idx, None, Some("P1"), "new-2.jar");
        assert!(!d.path().join("mods/old-1.jar").exists());
        assert!(d.path().join("mods/new-2.jar").exists());
        assert!(idx.items.is_empty());
    }

    #[test]
    fn pinning_keeps_an_old_index_and_leaves_no_trace_when_removed() {
        let d = TempDir::new("pin");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::create_dir_all(d.path().join(".phase")).unwrap();
        // Индекс прежней версии лаунчера: поля `pinned` в нём нет.
        let old = r#"{"items":{"mods/a.jar":{"projectId":"P","core":false}}}"#;
        std::fs::write(d.path().join(".phase/content.json"), old).unwrap();
        for n in ["a.jar", "own.jar.disabled", "pack.txt"] {
            std::fs::write(mods.join(n), b"x").unwrap();
        }
        assert!(list_items(d.path(), ContentKind::Mod).iter().all(|i| !i.pinned));
        set_pinned(d.path(), "a.jar", true).unwrap();
        set_pinned(d.path(), "own.jar.disabled", true).unwrap();
        assert!(is_pinned(d.path(), "a.jar") && is_pinned(d.path(), "own.jar"));
        let items = list_items(d.path(), ContentKind::Mod);
        assert!(items.iter().all(|i| i.pinned && !i.managed));
        assert!(ContentIndex::load(d.path()).record(ContentKind::Mod, "own.jar").unwrap().is_pin_only());
        assert_eq!(serde_json::to_value(&items[0]).unwrap()["pinned"], true);
        set_pinned(d.path(), "a.jar", false).unwrap();
        set_pinned(d.path(), "own.jar.disabled", false).unwrap();
        let index = ContentIndex::load(d.path());
        assert!(index.record(ContentKind::Mod, "own.jar").is_none());
        assert_eq!(index.record(ContentKind::Mod, "a.jar").unwrap().project_id.as_deref(), Some("P"));
        for bad in ["../a.jar", "pack.txt", "nope.jar"] {
            assert!(set_pinned(d.path(), bad, true).is_err(), "{bad}");
        }
        let mut index = index;
        index.items.insert("mods/a.jar".into(), ContentRecord { slug: Some("phase-core".into()), core: true, ..Default::default() });
        index.save(d.path()).unwrap();
        assert!(set_pinned(d.path(), "a.jar", true).is_err());
    }
}
