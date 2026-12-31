//! Импорт модпаков `.mrpack` (формат Modrinth, Fabric) и установка модпака из каталога.

use crate::content::{self, index_key, is_modrinth_id, ContentIndex, ContentKind, ContentRecord};
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net::{self, Hash};
use crate::paths::{self, Paths};
use crate::profiles::{self, PackSource, ProfilesState};
use crate::progress::{PackProgress, PackSink};
use crate::state::{lock, AppState};
use crate::util::now_ms;
use crate::versions;
use anyhow::{Context, Result};
use futures::future::BoxFuture;
use futures::stream::{self, StreamExt};
use futures::FutureExt;
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashSet};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;

/// Размер самого `.mrpack`.
pub const MAX_MRPACK_BYTES: u64 = 512 << 20;
/// Число записей в архиве.
pub const MAX_ENTRIES: usize = 20_000;
/// Суммарный распакованный объём архива (включая overrides).
pub const MAX_UNPACKED_BYTES: u64 = 2 << 30;
/// Размер `modrinth.index.json`.
pub const MAX_INDEX_BYTES: u64 = 8 << 20;
/// Число файлов в `files[]`.
pub const MAX_PACK_FILES: usize = 3000;
/// Размер одного скачиваемого файла.
pub const MAX_FILE_BYTES: u64 = 512 << 20;
/// Суммарный объём скачиваемого.
pub const MAX_TOTAL_DOWNLOAD: u64 = 4 << 30;
/// Параллельные загрузки.
const PARALLEL: usize = 5;
const CDN_HOST: &str = "cdn.modrinth.com";
const INDEX_NAME: &str = "modrinth.index.json";
const MAX_NAME_CHARS: usize = 32;

#[derive(Deserialize, Debug, Clone, Default)]
pub struct PackHashes {
    #[serde(default)]
    pub sha1: Option<String>,
    #[serde(default)]
    pub sha512: Option<String>,
}

#[derive(Deserialize, Debug, Clone, Default)]
pub struct PackEnv {
    #[serde(default)]
    pub client: Option<String>,
}

#[derive(Deserialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct PackFile {
    pub path: String,
    #[serde(default)]
    pub hashes: PackHashes,
    #[serde(default)]
    pub env: Option<PackEnv>,
    #[serde(default)]
    pub downloads: Vec<String>,
    #[serde(default)]
    pub file_size: Option<u64>,
}

#[derive(Deserialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct PackIndex {
    pub format_version: u64,
    pub game: String,
    #[serde(default)]
    pub version_id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub files: Vec<PackFile>,
    #[serde(default)]
    pub dependencies: BTreeMap<String, String>,
}

impl PackIndex {
    /// Версия игры; после `parse_index` всегда заполнена.
    pub fn mc_version(&self) -> &str {
        self.dependencies.get("minecraft").map(String::as_str).unwrap_or_default()
    }

    pub fn loader_version(&self) -> Option<&str> {
        self.dependencies.get("fabric-loader").map(String::as_str)
    }
}

#[derive(Serialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct PackImportResult {
    pub profiles: ProfilesState,
    pub profile_id: String,
    pub skipped: Vec<String>,
}

fn bad_pack(msg: &str) -> ApiError {
    ApiError::invalid_input(msg.to_string())
}

/// Разбор и проверка `modrinth.index.json`.
pub fn parse_index(text: &str) -> ApiResult<PackIndex> {
    let index: PackIndex = serde_json::from_str(text.trim_start_matches('\u{feff}'))
        .map_err(|_| bad_pack("Файл модпака повреждён: modrinth.index.json не читается"))?;
    if index.format_version != 1 {
        return Err(bad_pack("Неподдерживаемая версия формата модпака"));
    }
    if index.game != "minecraft" {
        return Err(bad_pack("Модпак не для Minecraft"));
    }
    for other in ["forge", "neoforge", "quilt-loader"] {
        if index.dependencies.contains_key(other) {
            return Err(bad_pack(
                "Модпак для Forge, NeoForge или Quilt не поддерживается: нужен Fabric",
            ));
        }
    }
    match index.dependencies.get("minecraft") {
        Some(v) if versions::in_range(v) => {}
        Some(v) => {
            let v: String = v.chars().filter(|c| !c.is_control()).take(20).collect();
            return Err(ApiError::invalid_input(format!(
                "Модпак для Minecraft {v}, а лаунчер поддерживает релизы от 1.16.5"
            )));
        }
        None => return Err(bad_pack("В модпаке не указана версия Minecraft")),
    }
    match index.loader_version() {
        Some(v) if crate::mc::is_valid_loader_version(v) => {}
        Some(_) => return Err(bad_pack("В модпаке некорректная версия Fabric Loader")),
        None => return Err(bad_pack("Модпак не для Fabric: нет зависимости fabric-loader")),
    }
    if index.files.len() > MAX_PACK_FILES {
        return Err(bad_pack("В модпаке слишком много файлов"));
    }
    Ok(index)
}

const RESERVED: &[&str] = &[
    "con", "prn", "aux", "nul", "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9", "lpt1",
    "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9",
];

/// Относительный путь из обычных компонентов. `\` — разделитель; `..`, корень, диск и `:` запрещены.
pub fn safe_rel_path(raw: &str) -> Option<PathBuf> {
    if raw.is_empty() || raw.len() > 240 || raw.contains(':') || raw.chars().any(|c| c.is_control()) {
        return None;
    }
    let norm = raw.replace('\\', "/");
    if norm.starts_with('/') {
        return None;
    }
    let mut out = PathBuf::new();
    for part in norm.split('/') {
        if part.is_empty() || part == "." || part == ".." || part.ends_with('.') || part.ends_with(' ') {
            return None;
        }
        if part.contains(['<', '>', '"', '|', '?', '*']) {
            return None;
        }
        let stem = part.split('.').next().unwrap_or(part).to_lowercase();
        if RESERVED.contains(&stem.as_str()) || is_short_name(part) {
            return None;
        }
        out.push(part);
    }
    // Служебная папка лаунчера недоступна модпакам; на Windows имена без учёта регистра.
    let first = norm.split('/').next().unwrap_or_default().to_ascii_lowercase();
    (first != ".phase").then_some(out)
}

/// Короткое имя 8.3 вида `PHASE~1`: на Windows оно указывает на другой файл или папку.
fn is_short_name(part: &str) -> bool {
    part.split_once('~')
        .is_some_and(|(_, rest)| rest.chars().next().is_some_and(|c| c.is_ascii_digit()))
}

/// Только `https://cdn.modrinth.com/...` без логина и порта.
pub fn is_cdn_url(url: &str) -> bool {
    let Ok(u) = reqwest::Url::parse(url) else {
        return false;
    };
    u.scheme() == "https"
        && u.host_str() == Some(CDN_HOST)
        && u.port().is_none()
        && u.username().is_empty()
        && u.password().is_none()
}

#[derive(Debug, Clone)]
pub struct PlannedFile {
    pub rel: PathBuf,
    pub rel_str: String,
    pub url: String,
    pub hash: Hash,
    pub max_bytes: u64,
}

#[derive(Debug, Default)]
pub struct Plan {
    pub downloads: Vec<PlannedFile>,
    pub skipped: Vec<String>,
}

fn rel_string(p: &Path) -> String {
    p.components()
        .map(|c| c.as_os_str().to_string_lossy().to_string())
        .collect::<Vec<_>>()
        .join("/")
}

/// Что качать: пропускает клиентски-неподдерживаемое и файлы без CDN-ссылки.
pub fn plan_files(index: &PackIndex) -> ApiResult<Plan> {
    let mut plan = Plan::default();
    let mut seen = HashSet::new();
    let mut total: u64 = 0;
    for f in &index.files {
        let rel = safe_rel_path(&f.path)
            .ok_or_else(|| ApiError::invalid_input(format!("Небезопасный путь файла в модпаке: {}", f.path)))?;
        let rel_str = rel_string(&rel);
        if f.env.as_ref().and_then(|e| e.client.as_deref()) == Some("unsupported") {
            continue;
        }
        if !seen.insert(rel_str.to_lowercase()) {
            continue;
        }
        let Some(url) = f.downloads.iter().find(|u| is_cdn_url(u)) else {
            plan.skipped.push(rel_str);
            continue;
        };
        let hash = match (&f.hashes.sha512, &f.hashes.sha1) {
            (Some(h), _) => Hash::Sha512(h.clone()),
            (None, Some(h)) => Hash::Sha1(h.clone()),
            _ => {
                return Err(ApiError::invalid_input(format!(
                    "В модпаке нет хэша для файла {rel_str}"
                )))
            }
        };
        let size = f.file_size.unwrap_or(0);
        if size > MAX_FILE_BYTES {
            return Err(ApiError::invalid_input(format!("Файл {rel_str} в модпаке слишком большой")));
        }
        total = total.saturating_add(size);
        if total > MAX_TOTAL_DOWNLOAD {
            return Err(bad_pack("Модпак слишком большой"));
        }
        plan.downloads.push(PlannedFile {
            rel,
            rel_str,
            url: url.clone(),
            hash,
            max_bytes: f.file_size.filter(|s| *s > 0).unwrap_or(MAX_FILE_BYTES),
        });
    }
    Ok(plan)
}

fn open_zip(path: &Path) -> ApiResult<zip::ZipArchive<std::fs::File>> {
    let not_pack = || bad_pack("Файл не похож на модпак .mrpack");
    let meta = std::fs::metadata(path).map_err(|_| ApiError::not_found("Файл модпака не найден"))?;
    if !meta.is_file() {
        return Err(ApiError::not_found("Файл модпака не найден"));
    }
    if meta.len() > MAX_MRPACK_BYTES {
        return Err(bad_pack("Файл модпака слишком большой"));
    }
    let file = std::fs::File::open(path)?;
    let zip = zip::ZipArchive::new(file).map_err(|_| not_pack())?;
    if zip.len() > MAX_ENTRIES {
        return Err(bad_pack("В модпаке слишком много файлов"));
    }
    Ok(zip)
}

/// Читает и проверяет индекс; сверяет лимиты архива.
pub fn read_pack(path: &Path) -> ApiResult<PackIndex> {
    let mut zip = open_zip(path)?;
    let mut declared: u64 = 0;
    for i in 0..zip.len() {
        let f = zip.by_index_raw(i).map_err(|_| bad_pack("Файл модпака повреждён"))?;
        declared = declared.saturating_add(f.size());
    }
    if declared > MAX_UNPACKED_BYTES {
        return Err(bad_pack("Модпак слишком большой после распаковки"));
    }
    let mut entry = zip
        .by_name(INDEX_NAME)
        .map_err(|_| bad_pack("В архиве нет modrinth.index.json — это не модпак .mrpack"))?;
    if entry.size() > MAX_INDEX_BYTES {
        return Err(bad_pack("modrinth.index.json слишком большой"));
    }
    let mut text = String::new();
    (&mut entry)
        .take(MAX_INDEX_BYTES)
        .read_to_string(&mut text)
        .map_err(|_| bad_pack("Файл модпака повреждён: modrinth.index.json не читается"))?;
    parse_index(&text)
}

fn is_symlink(mode: Option<u32>) -> bool {
    mode.is_some_and(|m| m & 0o170000 == 0o120000)
}

/// Распаковывает `overrides/`, затем `client-overrides/` в `game_dir`. Небезопасные записи отбрасываются.
/// Возвращает число записанных файлов.
pub fn extract_overrides(
    zip_path: &Path,
    game_dir: &Path,
    progress: &mut dyn FnMut(u64, u64),
) -> Result<u64> {
    let mut zip = open_zip(zip_path)?;
    let prefixes = ["overrides/", "client-overrides/"];
    let mut total = 0u64;
    for i in 0..zip.len() {
        if let Ok(f) = zip.by_index_raw(i) {
            let n = f.name().map(|n| n.replace('\\', "/")).unwrap_or_default();
            if prefixes.iter().any(|p| n.starts_with(p)) {
                total += 1;
            }
        }
    }
    let mut done = 0u64;
    let mut written_files = 0u64;
    let mut written_bytes = 0u64;
    progress(0, total);
    for prefix in prefixes {
        for i in 0..zip.len() {
            let mut f = zip.by_index(i).context("Файл модпака повреждён")?;
            let raw = f.name().map(|n| n.replace('\\', "/")).unwrap_or_default();
            let Some(rest) = raw.strip_prefix(prefix) else {
                continue;
            };
            done += 1;
            if done % 25 == 0 || done == total {
                progress(done, total);
            }
            if rest.is_empty() || f.enclosed_name().is_none() || is_symlink(f.unix_mode()) {
                continue;
            }
            let Some(rel) = safe_rel_path(rest.trim_end_matches('/')) else {
                continue;
            };
            let dest = game_dir.join(&rel);
            if !dest.starts_with(game_dir) {
                continue;
            }
            if f.is_dir() {
                std::fs::create_dir_all(&dest)?;
                continue;
            }
            if let Some(parent) = dest.parent() {
                std::fs::create_dir_all(parent)?;
            }
            if std::fs::symlink_metadata(&dest).is_ok_and(|m| !m.is_file()) {
                continue;
            }
            let left = MAX_UNPACKED_BYTES.saturating_sub(written_bytes);
            let mut out = std::fs::File::create(&dest)
                .with_context(|| format!("Не удалось записать {}", rel_string(&rel)))?;
            let n = std::io::copy(&mut (&mut f).take(left + 1), &mut out)?;
            out.flush()?;
            written_bytes += n;
            if written_bytes > MAX_UNPACKED_BYTES {
                return Err(bad_pack("Модпак слишком большой после распаковки").into());
            }
            written_files += 1;
        }
    }
    progress(total, total);
    Ok(written_files)
}

/// Записывает моды с CDN-ссылкой `/data/<projectId>/versions/<versionId>/...` в индекс контента.
pub fn record_content(game_dir: &Path, files: &[PlannedFile]) -> Result<()> {
    let mut index = ContentIndex::load(game_dir);
    let mut changed = false;
    for f in files {
        let parts: Vec<_> = f.rel.components().map(|c| c.as_os_str().to_string_lossy().to_string()).collect();
        if parts.len() != 2 {
            continue;
        }
        let kind = match parts[0].as_str() {
            "mods" => ContentKind::Mod,
            "resourcepacks" => ContentKind::Resourcepack,
            "shaderpacks" => ContentKind::Shader,
            _ => continue,
        };
        let Some(project_id) = cdn_project_id(&f.url) else {
            continue;
        };
        index.items.insert(
            index_key(kind, &parts[1]),
            ContentRecord {
                project_id: Some(project_id),
                ..Default::default()
            },
        );
        changed = true;
    }
    if changed {
        index.save(game_dir)?;
    }
    Ok(())
}

/// `https://cdn.modrinth.com/data/<projectId>/versions/<versionId>/<file>` → `projectId`.
pub fn cdn_project_id(url: &str) -> Option<String> {
    let u = reqwest::Url::parse(url).ok()?;
    let seg: Vec<_> = u.path_segments()?.collect();
    (seg.len() >= 5 && seg[0] == "data" && seg[2] == "versions" && is_modrinth_id(seg[1]))
        .then(|| seg[1].to_string())
}

fn emit(sink: &dyn PackSink, stage: &str, current: u64, total: u64, detail: Option<String>) {
    sink.emit(PackProgress {
        stage: stage.to_string(),
        current,
        total,
        detail,
    });
}

async fn download_one(client: reqwest::Client, game_dir: PathBuf, f: PlannedFile) -> Result<String> {
    let dest = game_dir.join(&f.rel);
    net::download_max(&client, &f.url, &dest, Some(&f.hash), Some(f.max_bytes), &|_, _| {})
        .await
        .with_context(|| format!("Не удалось скачать {}", f.rel_str))?;
    Ok(f.rel_str)
}

async fn download_files(
    client: &reqwest::Client,
    game_dir: &Path,
    files: &[PlannedFile],
    sink: &dyn PackSink,
) -> Result<()> {
    let total = files.len() as u64;
    emit(sink, "download", 0, total, None);
    let tasks: Vec<BoxFuture<'static, Result<String>>> = files
        .iter()
        .map(|f| download_one(client.clone(), game_dir.to_path_buf(), f.clone()).boxed())
        .collect();
    let mut results = stream::iter(tasks).buffer_unordered(PARALLEL);
    let mut done = 0u64;
    while let Some(r) = results.next().await {
        let name = r?;
        done += 1;
        emit(sink, "download", done, total, Some(name));
    }
    Ok(())
}

/// Имя профиля: аргумент или имя из индекса; не больше 32 символов.
pub fn resolve_name(arg: Option<&str>, index_name: &str) -> ApiResult<String> {
    let raw = arg.filter(|s| !s.trim().is_empty()).unwrap_or(index_name);
    let cleaned: String = raw.chars().filter(|c| !c.is_control()).collect();
    let cut: String = cleaned.trim().chars().take(MAX_NAME_CHARS).collect();
    let cut = if cut.trim().is_empty() { "Модпак".to_string() } else { cut };
    profiles::validate_name(&cut)
}

fn cleanup(paths: &Paths, dir: &Path) {
    if paths.is_deletable_game_dir(dir) && dir.exists() {
        let _ = std::fs::remove_dir_all(dir);
    }
}

/// Полный импорт: профиль появляется в списке только после успешной установки.
pub async fn import(
    state: &AppState,
    sink: Arc<dyn PackSink>,
    pack_path: PathBuf,
    name: Option<String>,
    project_id: Option<String>,
    version_label: Option<String>,
) -> ApiResult<PackImportResult> {
    emit(sink.as_ref(), "read", 0, 1, None);
    let p = pack_path.clone();
    let index = tokio::task::spawn_blocking(move || read_pack(&p))
        .await
        .map_err(|e| ApiError::new(ErrorCode::Unknown, e.to_string()))??;
    let mc_version = index.mc_version().to_string();
    versions::ensure_supported(&state.client, &state.paths, &mc_version).await?;
    let name = resolve_name(name.as_deref(), &index.name)?;
    let plan = plan_files(&index)?;
    emit(sink.as_ref(), "read", 1, 1, Some(index.name.clone()).filter(|s| !s.is_empty()));

    let paths = &state.paths;
    let id = lock(&state.profiles).new_id(&name);
    let game_dir = paths
        .game_dir(&id)
        .ok_or_else(|| ApiError::invalid_input("Некорректный id профиля"))?;
    if let Some(parent) = game_dir.parent() {
        std::fs::create_dir_all(parent)?;
    }
    std::fs::create_dir(&game_dir).map_err(|e| match e.kind() {
        std::io::ErrorKind::AlreadyExists => {
            ApiError::busy("Папка профиля уже существует: возможно, модпак уже устанавливается")
        }
        _ => ApiError::from(e),
    })?;

    let pack = PackSource {
        name: Some(index.name.clone())
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| name.clone()),
        version: version_label.or_else(|| Some(index.version_id.clone()).filter(|s| !s.is_empty())),
        project_id,
    };
    let loader_version = index.loader_version().map(str::to_string);
    let outcome: Result<ProfilesState> = async {
        download_files(&state.client, &game_dir, &plan.downloads, sink.as_ref()).await?;
        let (zip, dir, s) = (pack_path.clone(), game_dir.clone(), sink.clone());
        tokio::task::spawn_blocking(move || {
            extract_overrides(&zip, &dir, &mut |c, t| emit(s.as_ref(), "overrides", c, t, None))
        })
        .await
        .context("Распаковка прервана")??;
        let _ = record_content(&game_dir, &plan.downloads);
        let (_, next) = state.update_profiles(|p| {
            p.add_imported(paths, &id, &name, &mc_version, pack, loader_version, now_ms())
        })?;
        Ok(next)
    }
    .await;
    match outcome {
        Ok(profiles) => {
            emit(sink.as_ref(), "done", 1, 1, None);
            Ok(PackImportResult {
                profiles,
                profile_id: id,
                skipped: plan.skipped,
            })
        }
        Err(e) => {
            cleanup(paths, &game_dir);
            Err(e.into())
        }
    }
}

/// Устанавливает последнюю версию модпака из каталога под игру `mc` и Fabric.
pub async fn install_from_catalog(
    state: &AppState,
    sink: Arc<dyn PackSink>,
    project_id: String,
    name: Option<String>,
    mc: &str,
    version_id: Option<&str>,
) -> ApiResult<PackImportResult> {
    if !is_modrinth_id(&project_id) {
        return Err(ApiError::invalid_input("Некорректный id проекта"));
    }
    emit(sink.as_ref(), "read", 0, 1, Some("Ищем версию модпака".into()));
    let found = content::fetch_versions_for(&state.client, &project_id, &["fabric"], mc).await?;
    let (version, file) = content::suitable_versions_for(&found, &["fabric"], ".mrpack", mc)
        .into_iter()
        .find(|(v, _)| version_id.is_none_or(|id| v.id == id))
        .ok_or_else(|| ApiError::not_found(format!("У модпака нет версии под Minecraft {mc} и Fabric")))?;
    if !is_cdn_url(&file.url) {
        return Err(ApiError::invalid_input("Файл модпака не с официального CDN Modrinth"));
    }
    let hash = file.hash()?;
    let dir = state.paths.cache_dir().join("packs");
    let tmp_name = paths::gen_id("pack", &project_id, &|_| false);
    let tmp = dir.join(format!("{tmp_name}.mrpack"));
    emit(sink.as_ref(), "read", 0, 1, Some("Скачиваем модпак".into()));
    let downloaded =
        net::download_max(&state.client, &file.url, &tmp, Some(&hash), Some(MAX_MRPACK_BYTES), &|_, _| {}).await;
    let result = match downloaded {
        Ok(()) => {
            let label = Some(version.version_number.clone()).filter(|s| !s.is_empty());
            import(state, sink, tmp.clone(), name, Some(project_id), label).await
        }
        Err(e) => Err(ApiError::from(e)),
    };
    let _ = std::fs::remove_file(&tmp);
    result
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;
    use zip::write::SimpleFileOptions;

    fn index_json(mc: &str, loader: &str) -> String {
        format!(
            r#"{{"formatVersion":1,"game":"minecraft","versionId":"1.2.3","name":"Test Pack",
            "files":[],"dependencies":{{"minecraft":"{mc}","{loader}":"0.16.5"}}}}"#
        )
    }

    #[test]
    fn index_ok() {
        let i = parse_index(&index_json("1.21.1", "fabric-loader")).unwrap();
        assert_eq!(i.name, "Test Pack");
        assert_eq!(i.version_id, "1.2.3");
        assert_eq!(i.loader_version(), Some("0.16.5"));
    }

    #[test]
    fn index_wrong_minecraft_or_loader() {
        for ok in ["1.16.5", "1.20.1", "26.4.1"] {
            assert_eq!(parse_index(&index_json(ok, "fabric-loader")).unwrap().mc_version(), ok);
        }
        for bad in ["1.16.4", "../evil", "25w01a"] {
            let e = parse_index(&index_json(bad, "fabric-loader")).unwrap_err();
            assert_eq!(e.code, ErrorCode::InvalidInput, "{bad}");
        }
        let e = parse_index(&index_json("1.12.2", "fabric-loader")).unwrap_err();
        assert!(e.message.contains("1.12.2"));
        for l in ["forge", "neoforge", "quilt-loader"] {
            let e = parse_index(&index_json("1.21.1", l)).unwrap_err();
            assert_eq!(e.code, ErrorCode::InvalidInput, "{l}");
        }
        // Fabric рядом с Forge тоже отказ.
        let both = r#"{"formatVersion":1,"game":"minecraft","name":"x","files":[],
            "dependencies":{"minecraft":"1.21.1","fabric-loader":"0.16.5","neoforge":"21.1.0"}}"#;
        assert!(parse_index(both).is_err());
        let none = r#"{"formatVersion":1,"game":"minecraft","name":"x","files":[],"dependencies":{"minecraft":"1.21.1"}}"#;
        assert!(parse_index(none).unwrap_err().message.contains("Fabric"));
        assert!(parse_index(&index_json("1.21.1", "fabric-loader").replace("\"formatVersion\":1", "\"formatVersion\":2")).is_err());
        assert!(parse_index(&index_json("1.21.1", "fabric-loader").replace("\"minecraft\",", "\"other\",")).is_err());
        assert!(parse_index("not json").is_err());
        let bad_ver = index_json("1.21.1", "fabric-loader").replace("0.16.5", "../evil");
        assert!(parse_index(&bad_ver).is_err());
    }

    #[test]
    fn rel_path_validation() {
        for ok in ["mods/a.jar", "config\\x.json", "resourcepacks/Пак.zip", "a/b/c.txt"] {
            assert!(safe_rel_path(ok).is_some(), "{ok}");
        }
        assert_eq!(safe_rel_path("config\\x.json").unwrap(), PathBuf::from("config").join("x.json"));
        for bad in [
            "",
            "../evil.jar",
            "mods/../../evil.jar",
            "mods\\..\\..\\evil.jar",
            "..\\evil",
            "/etc/passwd",
            "\\\\server\\share\\a",
            "C:\\Windows\\a.dll",
            "C:/a",
            "c:a",
            "mods/a:stream",
            "mods//a.jar",
            "./a.jar",
            "mods/",
            "mods/con.jar",
            "mods/a.jar.",
            ".phase/content.json",
            ".PHASE/content.json",
            ".Phase\\content.json",
            "PHASE~1/content.json",
            "mods/SODIUM~2.JAR",
            "mods/a\u{0}.jar",
        ] {
            assert!(safe_rel_path(bad).is_none(), "{bad:?}");
        }
    }

    #[test]
    fn host_filter() {
        assert!(is_cdn_url("https://cdn.modrinth.com/data/AANobbMI/versions/abc/sodium.jar"));
        for bad in [
            "http://cdn.modrinth.com/data/a.jar",
            "https://cdn.modrinth.com.evil.com/a.jar",
            "https://evil.com/cdn.modrinth.com/a.jar",
            "https://cdn.modrinth.com@evil.com/a.jar",
            "https://user@cdn.modrinth.com/a.jar",
            "https://cdn.modrinth.com:8443/a.jar",
            "https://api.modrinth.com/v2/a",
            "https://github.com/a/b/releases/x.jar",
            "ftp://cdn.modrinth.com/a",
            "cdn.modrinth.com/a",
            "",
        ] {
            assert!(!is_cdn_url(bad), "{bad}");
        }
        assert_eq!(
            cdn_project_id("https://cdn.modrinth.com/data/AANobbMI/versions/xyz/s.jar").as_deref(),
            Some("AANobbMI")
        );
        assert_eq!(cdn_project_id("https://cdn.modrinth.com/other/a/b"), None);
    }

    fn file(path: &str, urls: &[&str], env: Option<&str>) -> PackFile {
        PackFile {
            path: path.into(),
            hashes: PackHashes {
                sha1: Some("a".repeat(40)),
                sha512: None,
            },
            env: env.map(|c| PackEnv { client: Some(c.into()) }),
            downloads: urls.iter().map(|s| s.to_string()).collect(),
            file_size: Some(10),
        }
    }

    fn index_with(files: Vec<PackFile>) -> PackIndex {
        let mut i = parse_index(&index_json("1.21.1", "fabric-loader")).unwrap();
        i.files = files;
        i
    }

    #[test]
    fn plan_skips_and_rejects() {
        let cdn = "https://cdn.modrinth.com/data/P1/versions/V1/a.jar";
        let plan = plan_files(&index_with(vec![
            file("mods/a.jar", &[cdn], Some("required")),
            file("mods/server-only.jar", &[cdn], Some("unsupported")),
            file("mods/ext.jar", &["https://evil.com/ext.jar"], None),
            file("mods/none.jar", &[], None),
            file("mods\\A.jar", &[cdn], None),
        ]))
        .unwrap();
        assert_eq!(plan.downloads.len(), 1);
        assert_eq!(plan.downloads[0].rel_str, "mods/a.jar");
        assert_eq!(plan.skipped, vec!["mods/ext.jar", "mods/none.jar"]);
        assert!(matches!(plan.downloads[0].hash, Hash::Sha1(_)));
        let err = plan_files(&index_with(vec![file("../x.jar", &[cdn], None)])).unwrap_err();
        assert_eq!(err.code, ErrorCode::InvalidInput);
        let mut big = file("mods/big.jar", &[cdn], None);
        big.file_size = Some(MAX_FILE_BYTES + 1);
        assert!(plan_files(&index_with(vec![big])).is_err());
        let mut nohash = file("mods/h.jar", &[cdn], None);
        nohash.hashes = PackHashes::default();
        assert!(plan_files(&index_with(vec![nohash])).is_err());
        let mut sha = file("mods/s.jar", &[cdn], None);
        sha.hashes.sha512 = Some("b".repeat(128));
        assert!(matches!(plan_files(&index_with(vec![sha])).unwrap().downloads[0].hash, Hash::Sha512(_)));
    }

    fn make_zip(path: &Path, entries: &[(&str, &[u8])]) {
        let file = std::fs::File::create(path).unwrap();
        let mut w = zip::ZipWriter::new(file);
        for (name, data) in entries {
            w.start_file(*name, SimpleFileOptions::default()).unwrap();
            w.write_all(data).unwrap();
        }
        w.finish().unwrap();
    }

    #[test]
    fn extracts_overrides_and_drops_zip_slip() {
        let d = TempDir::new("mrpack");
        let zip = d.path().join("p.mrpack");
        make_zip(
            &zip,
            &[
                (INDEX_NAME, index_json("1.21.1", "fabric-loader").as_bytes()),
                ("overrides/config/a.txt", b"base"),
                ("overrides/options.txt", b"lang:ru"),
                ("overrides/../evil1.txt", b"x"),
                ("overrides/..\\evil2.txt", b"x"),
                ("overrides/sub/../../evil3.txt", b"x"),
                ("overrides//abs.txt", b"x"),
                ("overrides/.phase/content.json", b"{}"),
                ("overrides/C:/evil4.txt", b"x"),
                ("client-overrides/config/a.txt", b"client"),
                ("server-overrides/config/s.txt", b"server"),
                ("other/x.txt", b"x"),
            ],
        );
        assert_eq!(read_pack(&zip).unwrap().name, "Test Pack");
        let outer = d.path().join("outer");
        let game = outer.join("game");
        std::fs::create_dir_all(&game).unwrap();
        let mut last = (0, 0);
        let n = extract_overrides(&zip, &game, &mut |c, t| last = (c, t)).unwrap();
        assert_eq!(n, 3);
        assert_eq!(last.0, last.1);
        assert_eq!(std::fs::read(game.join("config/a.txt")).unwrap(), b"client");
        assert_eq!(std::fs::read(game.join("options.txt")).unwrap(), b"lang:ru");
        assert!(!game.join("config/s.txt").exists());
        assert!(!game.join(".phase").exists());
        for evil in ["evil1.txt", "evil2.txt", "evil3.txt", "abs.txt", "evil4.txt"] {
            assert!(!outer.join(evil).exists() && !game.join(evil).exists(), "{evil}");
            assert!(!d.path().join(evil).exists(), "{evil}");
        }
        let names: Vec<_> = std::fs::read_dir(&game).unwrap().flatten().map(|e| e.file_name()).collect();
        assert_eq!(names.len(), 2, "{names:?}");
    }

    #[test]
    fn read_pack_rejects_garbage_and_missing_index() {
        let d = TempDir::new("mrpack-bad");
        let txt = d.path().join("a.mrpack");
        std::fs::write(&txt, b"not a zip").unwrap();
        assert_eq!(read_pack(&txt).unwrap_err().code, ErrorCode::InvalidInput);
        let noindex = d.path().join("b.mrpack");
        make_zip(&noindex, &[("overrides/a.txt", b"x")]);
        assert!(read_pack(&noindex).unwrap_err().message.contains("modrinth.index.json"));
        assert_eq!(read_pack(&d.path().join("zzz.mrpack")).unwrap_err().code, ErrorCode::NotFound);
    }

    #[test]
    fn records_cdn_mods_in_content_index() {
        let d = TempDir::new("mrpack-idx");
        let cdn = "https://cdn.modrinth.com/data/P1/versions/V1/a.jar";
        let plan = plan_files(&index_with(vec![
            file("mods/a.jar", &[cdn], None),
            file("config/c.json", &[cdn], None),
            file("mods/sub/b.jar", &[cdn], None),
        ]))
        .unwrap();
        record_content(d.path(), &plan.downloads).unwrap();
        let idx = ContentIndex::load(d.path());
        assert_eq!(idx.items.len(), 1);
        assert_eq!(idx.record(ContentKind::Mod, "a.jar").unwrap().project_id.as_deref(), Some("P1"));
    }

    #[test]
    fn name_resolution() {
        assert_eq!(resolve_name(Some("Мой пак"), "x").unwrap(), "Мой пак");
        assert_eq!(resolve_name(None, "Index Name").unwrap(), "Index Name");
        assert_eq!(resolve_name(Some("  "), "Index").unwrap(), "Index");
        assert_eq!(resolve_name(None, &"я".repeat(50)).unwrap().chars().count(), 32);
        assert_eq!(resolve_name(None, "").unwrap(), "Модпак");
        assert_eq!(resolve_name(None, "a\nb").unwrap(), "ab");
    }
}
