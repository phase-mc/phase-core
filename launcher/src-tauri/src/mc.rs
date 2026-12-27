//! Minecraft + Fabric: профили версий, правила ОС, библиотеки, ассеты.

use crate::error::ApiError;
use crate::net::{self, Hash};
use crate::paths::{is_safe_file_name, Paths};
use crate::progress::Reporter;
use crate::versions;
use anyhow::{anyhow, Context, Result};
use futures::stream::{self, StreamExt};
use serde::Deserialize;
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

/// Версия первого профиля и старых записей без `mcVersion`.
pub const DEFAULT_MC_VERSION: &str = "1.21.1";
pub const MANIFEST_URL: &str = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
const FABRIC_META: &str = "https://meta.fabricmc.net/v2/versions/loader";
const LIBRARIES_URL: &str = "https://libraries.minecraft.net/";
const ASSETS_URL: &str = "https://resources.download.minecraft.net";
const PARALLEL: usize = 16;
/// Запасная настройка log4j, если официальный файл недоступен: сообщения без подстановок `${}`.
const FALLBACK_LOG_CONFIG: &str = r#"<?xml version="1.0" encoding="UTF-8"?>
<Configuration status="WARN">
    <Appenders>
        <Console name="SysOut" target="SYSTEM_OUT">
            <PatternLayout pattern="[%d{HH:mm:ss}] [%t/%level]: %msg{nolookups}%n" />
        </Console>
        <RollingRandomAccessFile name="File" fileName="logs/latest.log" filePattern="logs/%d{yyyy-MM-dd}-%i.log.gz">
            <PatternLayout pattern="[%d{HH:mm:ss}] [%t/%level]: %msg{nolookups}%n" />
            <Policies>
                <TimeBasedTriggeringPolicy />
                <OnStartupTriggeringPolicy />
            </Policies>
        </RollingRandomAccessFile>
    </Appenders>
    <Loggers>
        <Root level="info">
            <filters>
                <MarkerFilter marker="NETWORK_PACKETS" onMatch="DENY" onMismatch="NEUTRAL" />
            </filters>
            <AppenderRef ref="SysOut"/>
            <AppenderRef ref="File"/>
        </Root>
    </Loggers>
</Configuration>
"#;

// ---------- Модель профиля версии ----------

#[derive(Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct VersionJson {
    pub id: String,
    pub main_class: String,
    #[serde(default)]
    pub arguments: Option<Arguments>,
    #[serde(default)]
    pub minecraft_arguments: Option<String>,
    #[serde(default)]
    pub asset_index: Option<AssetIndexRef>,
    #[serde(default)]
    pub assets: Option<String>,
    #[serde(default)]
    pub downloads: Option<VersionDownloads>,
    #[serde(default)]
    pub libraries: Vec<Library>,
    #[serde(default, rename = "type")]
    pub kind: Option<String>,
    #[serde(default)]
    pub java_version: Option<JavaVersion>,
    #[serde(default)]
    pub logging: Option<Logging>,
}

#[derive(Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct JavaVersion {
    pub major_version: u32,
}

#[derive(Deserialize, Clone, Debug)]
pub struct Logging {
    #[serde(default)]
    pub client: Option<LoggingClient>,
}

#[derive(Deserialize, Clone, Debug)]
pub struct LoggingClient {
    /// `-Dlog4j.configurationFile=${path}`
    pub argument: String,
    pub file: LogFile,
}

#[derive(Deserialize, Clone, Debug)]
pub struct LogFile {
    pub id: String,
    pub sha1: String,
    pub url: String,
}

impl VersionJson {
    /// Основная версия Java из профиля Mojang; без поля — Java 8.
    pub fn java_major(&self) -> u32 {
        self.java_version.as_ref().map(|j| j.major_version).unwrap_or(8)
    }
}

#[derive(Deserialize, Clone, Debug, Default)]
pub struct Arguments {
    #[serde(default)]
    pub game: Vec<Argument>,
    #[serde(default)]
    pub jvm: Vec<Argument>,
}

#[derive(Deserialize, Clone, Debug)]
#[serde(untagged)]
pub enum Argument {
    Plain(String),
    Ruled { rules: Vec<Rule>, value: ArgValue },
}

#[derive(Deserialize, Clone, Debug)]
#[serde(untagged)]
pub enum ArgValue {
    One(String),
    Many(Vec<String>),
}

#[derive(Deserialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum RuleAction {
    Allow,
    Disallow,
}

#[derive(Deserialize, Clone, Debug)]
pub struct Rule {
    pub action: RuleAction,
    #[serde(default)]
    pub os: Option<OsRule>,
    #[serde(default)]
    pub features: Option<HashMap<String, bool>>,
}

#[derive(Deserialize, Clone, Debug, Default)]
pub struct OsRule {
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub arch: Option<String>,
    #[serde(default)]
    pub version: Option<String>,
}

#[derive(Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct AssetIndexRef {
    pub id: String,
    pub sha1: String,
    pub url: String,
}

#[derive(Deserialize, Clone, Debug)]
pub struct VersionDownloads {
    #[serde(default)]
    pub client: Option<DownloadInfo>,
}

#[derive(Deserialize, Clone, Debug)]
pub struct DownloadInfo {
    #[serde(default)]
    pub path: Option<String>,
    pub sha1: String,
    #[serde(default)]
    pub size: Option<u64>,
    pub url: String,
}

#[derive(Deserialize, Clone, Debug)]
pub struct Library {
    pub name: String,
    #[serde(default)]
    pub downloads: Option<LibraryDownloads>,
    #[serde(default)]
    pub url: Option<String>,
    #[serde(default)]
    pub sha1: Option<String>,
    #[serde(default)]
    pub size: Option<u64>,
    #[serde(default)]
    pub rules: Option<Vec<Rule>>,
    #[serde(default)]
    pub natives: Option<HashMap<String, String>>,
}

#[derive(Deserialize, Clone, Debug)]
pub struct LibraryDownloads {
    #[serde(default)]
    pub artifact: Option<DownloadInfo>,
    #[serde(default)]
    pub classifiers: Option<HashMap<String, DownloadInfo>>,
}

// ---------- Платформа и правила ----------

#[derive(Clone, Debug)]
pub struct OsInfo {
    /// `windows` | `osx` | `linux`
    pub name: String,
    /// `x86_64` | `x86` | `arm64` ...
    pub arch: String,
    pub version: String,
}

impl OsInfo {
    pub fn current() -> Self {
        let name = match std::env::consts::OS {
            "windows" => "windows",
            "macos" => "osx",
            _ => "linux",
        };
        let arch = match std::env::consts::ARCH {
            "aarch64" => "arm64",
            other => other,
        };
        Self {
            name: name.into(),
            arch: arch.into(),
            version: String::new(),
        }
    }

    pub fn classpath_separator(&self) -> &'static str {
        if self.name == "windows" {
            ";"
        } else {
            ":"
        }
    }
}

/// Отключённые возможности: без демо, без quickPlay, без своего разрешения.
pub type Features = HashMap<String, bool>;

fn os_matches(rule: &OsRule, os: &OsInfo) -> bool {
    if let Some(name) = &rule.name {
        if name != &os.name {
            return false;
        }
    }
    if let Some(arch) = &rule.arch {
        if arch != &os.arch {
            return false;
        }
    }
    if let Some(pattern) = &rule.version {
        // В профилях Mojang это простые префиксы вида `^10\.`.
        let prefix = pattern.trim_start_matches('^').replace("\\.", ".");
        if !os.version.starts_with(&prefix) {
            return false;
        }
    }
    true
}

fn rule_matches(rule: &Rule, os: &OsInfo, features: &Features) -> bool {
    if let Some(r) = &rule.os {
        if !os_matches(r, os) {
            return false;
        }
    }
    if let Some(req) = &rule.features {
        for (k, v) in req {
            if features.get(k).copied().unwrap_or(false) != *v {
                return false;
            }
        }
    }
    true
}

pub fn rules_allow(rules: &[Rule], os: &OsInfo, features: &Features) -> bool {
    if rules.is_empty() {
        return true;
    }
    let mut allowed = false;
    for rule in rules {
        if rule_matches(rule, os, features) {
            allowed = rule.action == RuleAction::Allow;
        }
    }
    allowed
}

// ---------- Библиотеки ----------

/// `group:artifact:version[:classifier][@ext]` -> путь в Maven-репозитории.
pub fn maven_path(name: &str) -> Option<String> {
    let (coords, ext) = match name.split_once('@') {
        Some((c, e)) => (c, e),
        None => (name, "jar"),
    };
    let parts: Vec<&str> = coords.split(':').collect();
    if parts.len() < 3 {
        return None;
    }
    let (group, artifact, version) = (parts[0], parts[1], parts[2]);
    let file = match parts.get(3) {
        Some(classifier) => format!("{artifact}-{version}-{classifier}.{ext}"),
        None => format!("{artifact}-{version}.{ext}"),
    };
    Some(format!("{}/{artifact}/{version}/{file}", group.replace('.', "/")))
}

/// Ключ для дедупликации: группа, артефакт и классификатор без версии.
fn library_key(name: &str) -> String {
    let coords = name.split('@').next().unwrap_or(name);
    let parts: Vec<&str> = coords.split(':').collect();
    match parts.len() {
        0..=2 => coords.to_string(),
        3 => format!("{}:{}", parts[0], parts[1]),
        _ => format!("{}:{}:{}", parts[0], parts[1], parts[3]),
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct ResolvedLib {
    /// Путь относительно папки `libraries`.
    pub path: String,
    pub url: String,
    pub sha1: Option<String>,
    pub size: Option<u64>,
}

#[derive(Clone, Debug, Default)]
pub struct ResolvedLibraries {
    pub classpath: Vec<ResolvedLib>,
    /// Старый формат нативов (`natives` + `classifiers`) — распаковываются.
    pub natives: Vec<ResolvedLib>,
}

pub fn resolve_libraries(v: &VersionJson, os: &OsInfo) -> ResolvedLibraries {
    let features = Features::new();
    let mut out = ResolvedLibraries::default();
    for lib in &v.libraries {
        if let Some(rules) = &lib.rules {
            if !rules_allow(rules, os, &features) {
                continue;
            }
        }
        if let Some(natives) = &lib.natives {
            if let Some(classifier) = natives.get(&os.name) {
                let bits = if os.arch == "x86" { "32" } else { "64" };
                let classifier = classifier.replace("${arch}", bits);
                let info = lib
                    .downloads
                    .as_ref()
                    .and_then(|d| d.classifiers.as_ref())
                    .and_then(|c| c.get(&classifier));
                if let Some(info) = info {
                    let path = info.path.clone().or_else(|| {
                        maven_path(&format!("{}:{classifier}", lib.name))
                    });
                    if let Some(path) = path {
                        out.natives.push(ResolvedLib {
                            path,
                            url: info.url.clone(),
                            sha1: Some(info.sha1.clone()),
                            size: info.size,
                        });
                    }
                }
            }
        }
        let artifact = lib.downloads.as_ref().and_then(|d| d.artifact.as_ref());
        if let Some(a) = artifact {
            if let Some(path) = a.path.clone().or_else(|| maven_path(&lib.name)) {
                out.classpath.push(ResolvedLib {
                    path,
                    url: a.url.clone(),
                    sha1: Some(a.sha1.clone()),
                    size: a.size,
                });
            }
        } else if lib.downloads.is_none() {
            let Some(path) = maven_path(&lib.name) else {
                continue;
            };
            let base = lib.url.clone().unwrap_or_else(|| LIBRARIES_URL.to_string());
            let base = if base.ends_with('/') { base } else { format!("{base}/") };
            out.classpath.push(ResolvedLib {
                url: format!("{base}{path}"),
                path,
                sha1: lib.sha1.clone(),
                size: lib.size,
            });
        }
    }
    out
}

/// Сливает профиль Fabric (наследник) с ванильным профилем.
pub fn merge_profiles(vanilla: VersionJson, fabric: VersionJson) -> VersionJson {
    let fabric_keys: HashSet<String> =
        fabric.libraries.iter().map(|l| library_key(&l.name)).collect();
    let mut libraries = fabric.libraries.clone();
    libraries.extend(
        vanilla
            .libraries
            .into_iter()
            .filter(|l| !fabric_keys.contains(&library_key(&l.name))),
    );
    let mut arguments = vanilla.arguments.unwrap_or_default();
    if let Some(extra) = fabric.arguments {
        arguments.jvm.extend(extra.jvm);
        arguments.game.extend(extra.game);
    }
    VersionJson {
        id: fabric.id,
        main_class: fabric.main_class,
        arguments: Some(arguments),
        minecraft_arguments: vanilla.minecraft_arguments,
        asset_index: vanilla.asset_index,
        assets: vanilla.assets,
        downloads: vanilla.downloads,
        libraries,
        kind: fabric.kind.or(vanilla.kind),
        java_version: vanilla.java_version,
        logging: vanilla.logging,
    }
}

// ---------- Загрузка ----------

#[derive(Deserialize)]
struct Manifest {
    versions: Vec<ManifestEntry>,
}

#[derive(Deserialize)]
struct ManifestEntry {
    id: String,
    url: String,
    sha1: String,
}

#[derive(Deserialize)]
struct FabricLoaderEntry {
    loader: FabricLoader,
}

#[derive(Deserialize)]
struct FabricLoader {
    version: String,
    #[serde(default)]
    stable: bool,
}

#[derive(Deserialize)]
struct AssetIndex {
    objects: HashMap<String, AssetObject>,
}

#[derive(Deserialize)]
struct AssetObject {
    hash: String,
    size: u64,
}

#[derive(Clone, Debug)]
pub struct DlTask {
    pub url: String,
    pub dest: PathBuf,
    pub sha1: Option<String>,
    pub size: Option<u64>,
}

pub struct Prepared {
    pub version: VersionJson,
    pub client_jar: PathBuf,
    pub classpath: Vec<PathBuf>,
    pub natives_dir: PathBuf,
    pub assets_index: String,
    /// Аргумент JVM с настройкой log4j (защита от Log4Shell).
    pub logging_arg: String,
    /// Версия Fabric Loader из id профиля (`fabric-loader-<версия>-<версия игры>`).
    pub loader_version: String,
}

pub async fn load_vanilla(client: &reqwest::Client, paths: &Paths, mc: &str) -> Result<VersionJson> {
    if !versions::is_valid_id(mc) {
        return Err(ApiError::invalid_input("Некорректная версия Minecraft в профиле").into());
    }
    let file = paths.versions_dir().join(mc).join(format!("{mc}.json"));
    if let Ok(text) = tokio::fs::read_to_string(&file).await {
        if let Ok(v) = serde_json::from_str::<VersionJson>(&text) {
            return Ok(v);
        }
    }
    let manifest: Manifest = net::get_json(client, MANIFEST_URL)
        .await
        .with_context(|| format!("Не удалось получить список версий Minecraft для {mc}"))?;
    let entry = manifest
        .versions
        .into_iter()
        .find(|v| v.id == mc)
        .ok_or_else(|| anyhow!("Версия {mc} не найдена у Mojang"))?;
    net::download(client, &entry.url, &file, Some(&Hash::Sha1(entry.sha1)), &|_, _| {})
        .await
        .with_context(|| format!("Не удалось скачать профиль Minecraft {mc}"))?;
    let text = tokio::fs::read_to_string(&file).await?;
    serde_json::from_str(&text).with_context(|| format!("Профиль Minecraft {mc} повреждён"))
}

/// Версия Fabric Loader из модпака: только безопасные символы.
pub fn is_valid_loader_version(v: &str) -> bool {
    (1..=40).contains(&v.len())
        && v.bytes().all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'-' | b'+' | b'_'))
}

/// Последняя стабильная версия Fabric Loader для `mc`.
pub async fn latest_loader(client: &reqwest::Client, mc: &str) -> Result<String> {
    let loaders: Vec<FabricLoaderEntry> = net::get_json(client, &format!("{FABRIC_META}/{mc}")).await?;
    let best = loaders.iter().find(|l| l.loader.stable).or(loaders.first());
    Ok(best.ok_or_else(|| anyhow!("Fabric не поддерживает {mc}"))?.loader.version.clone())
}

async fn load_fabric(client: &reqwest::Client, paths: &Paths, mc: &str, pinned: Option<&str>) -> Result<VersionJson> {
    if let Some(v) = pinned {
        if !is_valid_loader_version(v) {
            return Err(ApiError::invalid_input("Некорректная версия Fabric Loader в профиле").into());
        }
    }
    let remote: Result<String> = async {
        let version = match pinned {
            Some(v) => v.to_string(),
            None => latest_loader(client, mc).await?,
        };
        let url = format!("{FABRIC_META}/{mc}/{version}/profile/json");
        net::get_text(client, &url).await
    }
    .await;

    match remote {
        Ok(text) => {
            let v: VersionJson =
                serde_json::from_str(&text).context("Профиль Fabric повреждён")?;
            let file = paths.versions_dir().join(&v.id).join(format!("{}.json", v.id));
            net::write_atomic(&file, text.as_bytes())?;
            Ok(v)
        }
        Err(e) => {
            // Без сети используем последний сохранённый профиль Fabric.
            if let Some(v) = cached_fabric(paths, mc, pinned) {
                return Ok(v);
            }
            Err(e.context(format!("Не удалось получить Fabric для Minecraft {mc}")))
        }
    }
}

fn cached_fabric(paths: &Paths, mc: &str, pinned: Option<&str>) -> Option<VersionJson> {
    let suffix = format!("-{mc}");
    let exact = pinned.map(|v| format!("fabric-loader-{v}{suffix}"));
    let mut best: Option<(std::time::SystemTime, VersionJson)> = None;
    for entry in std::fs::read_dir(paths.versions_dir()).ok()?.flatten() {
        let id = entry.file_name().to_string_lossy().to_string();
        if !id.starts_with("fabric-loader-") || !id.ends_with(&suffix) {
            continue;
        }
        if exact.as_ref().is_some_and(|e| *e != id) {
            continue;
        }
        let file = entry.path().join(format!("{id}.json"));
        let Ok(text) = std::fs::read_to_string(&file) else {
            continue;
        };
        let Ok(v) = serde_json::from_str::<VersionJson>(&text) else {
            continue;
        };
        let mtime = std::fs::metadata(&file)
            .and_then(|m| m.modified())
            .unwrap_or(std::time::UNIX_EPOCH);
        if best.as_ref().map(|(t, _)| mtime > *t).unwrap_or(true) {
            best = Some((mtime, v));
        }
    }
    best.map(|(_, v)| v)
}

/// Настройка log4j из манифеста Mojang. Официальный файл выводит в консоль XML-события, которые
/// читает их лаунчер; здесь нужны обычные строки, поэтому меняется только формат консоли.
/// Защита `%msg{nolookups}` остаётся.
async fn prepare_logging(client: &reqwest::Client, paths: &Paths, vanilla: &VersionJson) -> Result<String> {
    let log = vanilla
        .logging
        .as_ref()
        .and_then(|l| l.client.as_ref())
        .ok_or_else(|| anyhow!("В профиле Minecraft {} нет настройки логов", vanilla.id))?;
    if !is_safe_file_name(&log.file.id) || !log.argument.contains("${path}") {
        return Err(anyhow!("Некорректная настройка логов Minecraft {}", vanilla.id));
    }
    let dir = paths.assets_dir().join("log_configs");
    let official = dir.join(&log.file.id);
    let hash = Hash::Sha1(log.file.sha1.clone());
    let ready = net::file_matches(&official, &hash).await
        || net::download(client, &log.file.url, &official, Some(&hash), &|_, _| {})
            .await
            .is_ok();
    let text = match ready {
        true => plain_console(&tokio::fs::read_to_string(&official).await?),
        false => FALLBACK_LOG_CONFIG.to_string(),
    };
    let target = dir.join(format!("phase-{}", log.file.id));
    net::write_atomic(&target, text.as_bytes())?;
    Ok(log.argument.replace("${path}", &target.to_string_lossy()))
}

fn plain_console(xml: &str) -> String {
    let plain = r#"<PatternLayout pattern="[%d{HH:mm:ss}] [%t/%level]: %msg{nolookups}%n" />"#;
    xml.replace("<LegacyXMLLayout />", plain).replace("<XMLLayout />", plain)
}

/// Подпапки нативов, которые ждут новые версии: `${natives_directory}/lwjgl` и т. п.
fn natives_subdirs(v: &VersionJson) -> Vec<String> {
    let Some(args) = &v.arguments else {
        return Vec::new();
    };
    args.jvm
        .iter()
        .filter_map(|a| match a {
            Argument::Plain(s) => s.split_once("${natives_directory}/").map(|(_, sub)| sub.to_string()),
            Argument::Ruled { .. } => None,
        })
        .filter(|sub| is_safe_file_name(sub))
        .collect()
}

async fn needs_download(task: &DlTask, verify_hash: bool) -> bool {
    let Ok(meta) = tokio::fs::metadata(&task.dest).await else {
        return true;
    };
    if let Some(size) = task.size {
        if meta.len() != size {
            return true;
        }
    }
    if verify_hash {
        if let Some(sha1) = &task.sha1 {
            return !net::file_matches(&task.dest, &Hash::Sha1(sha1.clone())).await;
        }
    }
    false
}

/// Параллельная загрузка с ограничением и пропуском уже скачанного.
/// `verify_hash`: проверять sha1 уже существующих файлов (для ассетов хватает размера —
/// имя файла и есть хэш, а запись атомарная).
pub async fn download_all(
    client: &reqwest::Client,
    tasks: Vec<DlTask>,
    verify_hash: bool,
    stage: &str,
    message: &str,
    rep: &dyn Reporter,
) -> Result<()> {
    let checked: Vec<(DlTask, bool)> = stream::iter(tasks)
        .map(|t| async move {
            let need = needs_download(&t, verify_hash).await;
            (t, need)
        })
        .buffer_unordered(PARALLEL)
        .collect()
        .await;
    let mut seen: HashSet<PathBuf> = HashSet::new();
    let todo: Vec<DlTask> = checked.into_iter().filter(|(t, n)| *n && seen.insert(t.dest.clone())).map(|(t, _)| t).collect();
    let total = todo.len() as u64;
    if total == 0 {
        rep.report(stage, 1, 1, message);
        return Ok(());
    }
    let done = AtomicU64::new(0);
    rep.report(stage, 0, total, message);
    let mut results = stream::iter(todo)
        .map(|t| {
            let done = &done;
            async move {
                let hash = t.sha1.clone().map(Hash::Sha1);
                net::download(client, &t.url, &t.dest, hash.as_ref(), &|_, _| {}).await?;
                let n = done.fetch_add(1, Ordering::Relaxed) + 1;
                if n == total || n.is_multiple_of(10) {
                    rep.report(stage, n, total, message);
                }
                Ok::<(), anyhow::Error>(())
            }
        })
        .buffer_unordered(PARALLEL);
    while let Some(r) = results.next().await {
        r?;
    }
    Ok(())
}

fn extract_natives(jar: &Path, dest: &Path) -> Result<()> {
    let file = std::fs::File::open(jar)?;
    let mut zip = zip::ZipArchive::new(file)?;
    std::fs::create_dir_all(dest)?;
    for i in 0..zip.len() {
        let mut entry = zip.by_index(i)?;
        let Some(rel) = entry.enclosed_name() else {
            continue;
        };
        if entry.is_dir() || rel.starts_with("META-INF") {
            continue;
        }
        let Some(name) = rel.file_name() else {
            continue;
        };
        let mut out = std::fs::File::create(dest.join(name))?;
        std::io::copy(&mut entry, &mut out)?;
    }
    Ok(())
}

/// `fabric-loader-0.16.5-1.21.1` → `0.16.5`.
pub fn loader_version_of(id: &str, mc: &str) -> String {
    id.strip_prefix("fabric-loader-")
        .and_then(|r| r.strip_suffix(&format!("-{mc}")))
        .unwrap_or(id)
        .to_string()
}

/// `pinned_loader` — точная версия Fabric Loader (модпак); `None` — последняя стабильная.
pub async fn prepare(
    client: &reqwest::Client,
    paths: &Paths,
    vanilla: VersionJson,
    pinned_loader: Option<&str>,
    rep: &dyn Reporter,
) -> Result<Prepared> {
    let mc = vanilla.id.clone();
    rep.report("version", 0, 0, &format!("Minecraft {mc}"));
    let logging_arg = prepare_logging(client, paths, &vanilla).await?;
    rep.report("version", 0, 0, "Fabric Loader");
    let fabric = load_fabric(client, paths, &mc, pinned_loader).await?;

    let client_info = vanilla
        .downloads
        .as_ref()
        .and_then(|d| d.client.clone())
        .ok_or_else(|| anyhow!("В профиле Minecraft нет клиента"))?;
    let asset_ref = vanilla
        .asset_index
        .clone()
        .ok_or_else(|| anyhow!("В профиле Minecraft нет индекса ассетов"))?;
    let version = merge_profiles(vanilla, fabric);
    let os = OsInfo::current();
    let libs = resolve_libraries(&version, &os);

    let client_jar = paths.versions_dir().join(&mc).join(format!("{mc}.jar"));
    let lib_root = paths.libraries_dir();
    let mut tasks = vec![DlTask {
        url: client_info.url.clone(),
        dest: client_jar.clone(),
        sha1: Some(client_info.sha1.clone()),
        size: client_info.size,
    }];
    for lib in libs.classpath.iter().chain(libs.natives.iter()) {
        tasks.push(DlTask {
            url: lib.url.clone(),
            dest: lib_root.join(&lib.path),
            sha1: lib.sha1.clone(),
            size: lib.size,
        });
    }
    download_all(client, tasks, true, "libraries", "Скачиваем игру и библиотеки", rep)
        .await
        .context("Не удалось скачать файлы Minecraft")?;

    let natives_dir = paths.versions_dir().join(&version.id).join("natives");
    std::fs::create_dir_all(&natives_dir)?;
    for sub in natives_subdirs(&version) {
        std::fs::create_dir_all(natives_dir.join(sub))?;
    }
    for native in &libs.natives {
        extract_natives(&lib_root.join(&native.path), &natives_dir)
            .context("Не удалось распаковать нативные библиотеки")?;
    }

    rep.report("assets", 0, 0, "Проверяем ресурсы игры");
    let index_file = paths
        .assets_dir()
        .join("indexes")
        .join(format!("{}.json", asset_ref.id));
    if !net::file_matches(&index_file, &Hash::Sha1(asset_ref.sha1.clone())).await {
        net::download(
            client,
            &asset_ref.url,
            &index_file,
            Some(&Hash::Sha1(asset_ref.sha1.clone())),
            &|_, _| {},
        )
        .await
        .context("Не удалось скачать индекс ресурсов")?;
    }
    let index: AssetIndex =
        serde_json::from_str(&tokio::fs::read_to_string(&index_file).await?)
            .context("Индекс ресурсов повреждён")?;
    let objects_dir = paths.assets_dir().join("objects");
    let mut seen = HashSet::new();
    let asset_tasks: Vec<DlTask> = index
        .objects
        .into_values()
        .filter(|o| o.hash.len() > 2 && seen.insert(o.hash.clone()))
        .map(|o| {
            let prefix = &o.hash[..2];
            DlTask {
                url: format!("{ASSETS_URL}/{prefix}/{}", o.hash),
                dest: objects_dir.join(prefix).join(&o.hash),
                sha1: Some(o.hash.clone()),
                size: Some(o.size),
            }
        })
        .collect();
    download_all(client, asset_tasks, false, "assets", "Скачиваем ресурсы игры", rep)
        .await
        .context("Не удалось скачать ресурсы игры")?;

    // Старые профили Mojang повторяют библиотеку с разными правилами.
    let mut seen_libs = HashSet::new();
    let classpath = libs
        .classpath
        .iter()
        .filter(|l| seen_libs.insert(l.path.as_str()))
        .map(|l| lib_root.join(&l.path))
        .collect();
    let loader_version = loader_version_of(&version.id, &mc);
    rep.report("fabric", 1, 1, &format!("Fabric Loader {loader_version}"));
    Ok(Prepared {
        loader_version,
        version,
        client_jar,
        classpath,
        natives_dir,
        assets_index: asset_ref.id,
        logging_arg,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn windows() -> OsInfo {
        OsInfo {
            name: "windows".into(),
            arch: "x86_64".into(),
            version: "10.0".into(),
        }
    }

    fn linux() -> OsInfo {
        OsInfo {
            name: "linux".into(),
            arch: "x86_64".into(),
            version: String::new(),
        }
    }

    #[test]
    fn pinned_loader_version_is_validated() {
        assert!(is_valid_loader_version("0.16.5"));
        assert!(is_valid_loader_version("0.17.0-beta.1"));
        assert!(!is_valid_loader_version("../x"));
        assert!(!is_valid_loader_version("a/b"));
        assert!(!is_valid_loader_version(""));
    }

    #[test]
    fn loader_version_from_id() {
        assert_eq!(loader_version_of("fabric-loader-0.16.5-1.21.1", "1.21.1"), "0.16.5");
        assert_eq!(loader_version_of("fabric-loader-0.20.1-26.4.1", "26.4.1"), "0.20.1");
        assert_eq!(loader_version_of("weird", "1.21.1"), "weird");
    }

    #[test]
    fn maven_paths() {
        assert_eq!(
            maven_path("net.fabricmc:fabric-loader:0.16.5").unwrap(),
            "net/fabricmc/fabric-loader/0.16.5/fabric-loader-0.16.5.jar"
        );
        assert_eq!(
            maven_path("org.lwjgl:lwjgl:3.3.3:natives-windows").unwrap(),
            "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-windows.jar"
        );
        assert_eq!(maven_path("a:b:1@zip").unwrap(), "a/b/1/b-1.zip");
        assert!(maven_path("bad").is_none());
    }

    #[test]
    fn libraries_follow_os_rules() {
        let v: VersionJson =
            serde_json::from_str(include_str!("../tests/fixtures/version.json")).unwrap();
        let win = resolve_libraries(&v, &windows());
        let paths: Vec<&str> = win.classpath.iter().map(|l| l.path.as_str()).collect();
        assert!(paths.iter().any(|p| p.contains("natives-windows")));
        assert!(!paths.iter().any(|p| p.contains("natives-linux")));
        let lin = resolve_libraries(&v, &linux());
        let paths: Vec<&str> = lin.classpath.iter().map(|l| l.path.as_str()).collect();
        assert!(paths.iter().any(|p| p.contains("natives-linux")));
        assert!(!paths.iter().any(|p| p.contains("natives-windows")));
    }

    #[test]
    fn old_natives_come_from_classifiers_and_stay_inside_the_folder() {
        let v: VersionJson = serde_json::from_str(
            r#"{"id":"1.16.5","mainClass":"m","javaVersion":{"majorVersion":8},"libraries":[
            {"name":"org.lwjgl:lwjgl:3.2.2","natives":{"windows":"natives-windows","linux":"natives-linux"},
             "downloads":{"artifact":{"path":"a/l.jar","sha1":"x","url":"https://libraries.minecraft.net/a/l.jar"},
             "classifiers":{"natives-windows":{"path":"a/l-natives.jar","sha1":"y","url":"https://libraries.minecraft.net/a/n.jar"}}}}]}"#,
        )
        .unwrap();
        assert_eq!(v.java_major(), 8);
        let libs = resolve_libraries(&v, &windows());
        assert_eq!(libs.classpath.len(), 1);
        assert_eq!(libs.natives.len(), 1);
        assert_eq!(libs.natives[0].path, "a/l-natives.jar");

        let d = crate::util::TempDir::new("natives");
        let jar = d.path().join("n.jar");
        let mut zip = zip::ZipWriter::new(std::fs::File::create(&jar).unwrap());
        for name in ["lwjgl.dll", "sub/deep.dll", "../evil.dll", "..\\evil2.dll", "META-INF/MANIFEST.MF"] {
            zip.start_file(name, zip::write::SimpleFileOptions::default()).unwrap();
            std::io::Write::write_all(&mut zip, b"x").unwrap();
        }
        zip.finish().unwrap();
        let out = d.path().join("out").join("natives");
        extract_natives(&jar, &out).unwrap();
        assert!(out.join("lwjgl.dll").is_file() && out.join("deep.dll").is_file());
        assert!(!out.join("MANIFEST.MF").exists() && !out.join("evil.dll").exists());
        assert!(!d.path().join("out").join("evil.dll").exists() && !d.path().join("evil.dll").exists());
        assert!(!d.path().join("out").join("evil2.dll").exists());
    }

    #[test]
    fn console_layout_is_plain_and_keeps_lookup_protection() {
        let official = r#"<Console name="SysOut" target="SYSTEM_OUT">
            <LegacyXMLLayout />
        </Console><PatternLayout pattern="%msg{nolookups}%n" />"#;
        let plain = plain_console(official);
        assert!(!plain.contains("XMLLayout"));
        assert_eq!(plain.matches("%msg{nolookups}").count(), 2);
        assert_eq!(FALLBACK_LOG_CONFIG.matches("%msg{nolookups}").count(), 2);
    }

    #[test]
    fn natives_subfolders_from_jvm_arguments() {
        let v: VersionJson = serde_json::from_str(
            r#"{"id":"26.4.1","mainClass":"m","arguments":{"game":[],"jvm":[
            "-Djava.library.path=${natives_directory}/java","-Djna.tmpdir=${natives_directory}/jna",
            "-Dx=${natives_directory}/../up","-Dy=${natives_directory}"]}}"#,
        )
        .unwrap();
        assert_eq!(natives_subdirs(&v), ["java", "jna"]);
    }

    #[test]
    fn fabric_merge_overrides_and_appends() {
        let vanilla: VersionJson =
            serde_json::from_str(include_str!("../tests/fixtures/version.json")).unwrap();
        let fabric: VersionJson =
            serde_json::from_str(include_str!("../tests/fixtures/fabric.json")).unwrap();
        let merged = merge_profiles(vanilla, fabric);
        assert_eq!(merged.main_class, "net.fabricmc.loader.impl.launch.knot.KnotClient");
        assert_eq!(merged.id, "fabric-loader-0.16.5-1.21.1");
        let asm: Vec<&Library> = merged
            .libraries
            .iter()
            .filter(|l| l.name.starts_with("org.ow2.asm:asm:"))
            .collect();
        assert_eq!(asm.len(), 1);
        assert_eq!(asm[0].name, "org.ow2.asm:asm:9.7.1");
        let libs = resolve_libraries(&merged, &windows());
        let loader = libs
            .classpath
            .iter()
            .find(|l| l.path.contains("fabric-loader"))
            .unwrap();
        assert_eq!(
            loader.url,
            "https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.16.5/fabric-loader-0.16.5.jar"
        );
        assert!(merged.asset_index.is_some());
    }
}
