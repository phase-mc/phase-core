//! Phase LAN (внешнее приложение, Windows) и Phase Companion (мод для игры).

use crate::content::{self, ContentIndex, ContentKind, ContentRecord};
use crate::core::{self, COMPANION_SLUG};
use crate::error::{ApiError, ErrorCode};
use crate::net;
use crate::util::now_ms;
use anyhow::{bail, Context, Result};
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{Duration, Instant};

pub const MANIFEST_URL: &str =
    "https://github.com/phase-mc/phase-companion/releases/latest/download/companion.json";
pub const SITE_URL: &str = "https://phase.yeskendir.com";
pub const LAN_EXE: &str = "Phase.exe";
const ALLOWED_PREFIXES: &[&str] = &[
    "https://github.com/phase-mc/phase-companion/releases/",
    "https://objects.githubusercontent.com/",
    "https://release-assets.githubusercontent.com/",
];
const MAX_COMPANION_BYTES: u64 = 4 * 1024 * 1024;
const MAX_MANIFEST_BYTES: u64 = 256 * 1024;
const MANIFEST_TIMEOUT: Duration = Duration::from_secs(8);
const CACHE_OK: Duration = Duration::from_secs(600);
const CACHE_FAIL: Duration = Duration::from_secs(60);

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CompanionStatus {
    pub available: bool,
    pub version: Option<String>,
    pub file_name: Option<String>,
    pub error: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct LanStatus {
    pub installed: bool,
    pub running: bool,
    pub version: Option<String>,
    pub exe_path: Option<String>,
    pub companion: CompanionStatus,
    pub checked_at: i64,
}

// ---------- манифест Companion ----------

#[derive(Deserialize, Debug, Clone)]
pub struct CompanionManifest {
    #[serde(default)]
    pub schema: u32,
    /// В манифесте Phase Companion список называется `mods`; старые имена тоже принимаем.
    #[serde(default, alias = "mods", alias = "builds", alias = "files")]
    pub entries: Vec<CompanionEntry>,
}

#[derive(Deserialize, Debug, Clone, PartialEq)]
pub struct CompanionEntry {
    pub loader: String,
    /// Версии игры, с которыми работает файл: `["1.21.1"]` (строка тоже допускается).
    #[serde(deserialize_with = "one_or_many")]
    pub mc: Vec<String>,
    #[serde(default)]
    pub version: String,
    pub url: String,
    pub size: u64,
    pub blake3: String,
    #[serde(default, alias = "file", alias = "file_name", rename = "fileName")]
    pub file_name: Option<String>,
}

fn one_or_many<'de, D: serde::Deserializer<'de>>(d: D) -> std::result::Result<Vec<String>, D::Error> {
    #[derive(Deserialize)]
    #[serde(untagged)]
    enum OneOrMany {
        One(String),
        Many(Vec<String>),
    }
    Ok(match OneOrMany::deserialize(d)? {
        OneOrMany::One(v) => vec![v],
        OneOrMany::Many(v) => v,
    })
}

/// Последняя подходящая запись для загрузчика и версии Minecraft.
pub fn select_entry<'a>(m: &'a CompanionManifest, loader: &str, mc: &str) -> Option<&'a CompanionEntry> {
    m.entries.iter().rev().find(|e| e.loader == loader && e.mc.iter().any(|v| v == mc))
}

pub fn allowed_url(url: &str) -> bool {
    ALLOWED_PREFIXES.iter().any(|p| url.starts_with(p))
}

/// Имя файла: из записи или из последнего сегмента URL; только безопасное `.jar`.
pub fn entry_file_name(e: &CompanionEntry) -> Result<String> {
    let name = match &e.file_name {
        Some(n) => n.clone(),
        None => e
            .url
            .split(['?', '#'])
            .next()
            .unwrap_or("")
            .rsplit('/')
            .next()
            .unwrap_or("")
            .to_string(),
    };
    if !crate::paths::is_safe_file_name(&name) || !name.to_lowercase().ends_with(".jar") {
        bail!("Некорректное имя файла Phase Companion");
    }
    Ok(name)
}

/// Проверка записи до загрузки: префикс адреса, размер, имя файла.
pub fn check_entry(e: &CompanionEntry) -> Result<()> {
    if !allowed_url(&e.url) {
        bail!("Адрес Phase Companion не из официального источника");
    }
    if e.size == 0 || e.size > MAX_COMPANION_BYTES {
        bail!("Размер Phase Companion вне допустимого (до 4 МБ)");
    }
    if e.blake3.len() != 64 || !e.blake3.chars().all(|c| c.is_ascii_hexdigit()) {
        bail!("Некорректный BLAKE3 в манифесте Phase Companion");
    }
    entry_file_name(e)?;
    Ok(())
}

/// Проверка скачанных данных: размер и BLAKE3.
pub fn verify_download(e: &CompanionEntry, data: &[u8]) -> Result<()> {
    if data.len() as u64 > MAX_COMPANION_BYTES || data.len() as u64 != e.size {
        bail!("Размер файла Phase Companion не совпал с манифестом");
    }
    if !net::blake3_hex(data).eq_ignore_ascii_case(&e.blake3) {
        bail!("Файл Phase Companion повреждён (не совпал BLAKE3)");
    }
    Ok(())
}

pub fn parse_manifest(text: &str) -> Result<CompanionManifest> {
    let m: CompanionManifest = serde_json::from_str(text).context("Некорректный манифест Phase Companion")?;
    if m.schema != 1 {
        bail!("Неподдерживаемая схема манифеста Phase Companion");
    }
    Ok(m)
}

#[derive(Debug, Clone)]
pub struct CompanionLookup {
    pub status: CompanionStatus,
    pub entry: Option<CompanionEntry>,
}

fn lookup_from(manifest: Result<CompanionManifest, String>, mc: &str) -> CompanionLookup {
    let failed = |msg: String| CompanionLookup {
        status: CompanionStatus {
            available: false,
            version: None,
            file_name: None,
            error: Some(msg),
        },
        entry: None,
    };
    let m = match manifest {
        Ok(m) => m,
        Err(e) => return failed(e),
    };
    let Some(entry) = select_entry(&m, "fabric", mc) else {
        return failed(format!("Нет сборки для Fabric {mc}"));
    };
    match check_entry(entry).and_then(|_| entry_file_name(entry)) {
        Ok(name) => CompanionLookup {
            status: CompanionStatus {
                available: true,
                version: Some(entry.version.clone()).filter(|v| !v.is_empty()),
                file_name: Some(name),
                error: None,
            },
            entry: Some(entry.clone()),
        },
        Err(e) => failed(format!("{e:#}")),
    }
}

async fn fetch_manifest(client: &reqwest::Client) -> Result<CompanionManifest> {
    let data = tokio::time::timeout(MANIFEST_TIMEOUT, net::get_bytes_max(client, MANIFEST_URL, MAX_MANIFEST_BYTES))
        .await
        .map_err(|_| ApiError::network("Манифест Phase Companion не ответил вовремя"))??;
    parse_manifest(&String::from_utf8_lossy(&data))
}

type Fetched = Result<CompanionManifest, String>;

/// Кэш манифеста (10 минут; сбои — 1 минута).
#[derive(Default)]
pub struct LanCache(Mutex<Option<(Instant, Fetched)>>);

impl LanCache {
    fn fresh(&self) -> Option<Fetched> {
        let g = self.0.lock().ok()?;
        let (t, m) = g.as_ref()?;
        let ttl = if m.is_ok() { CACHE_OK } else { CACHE_FAIL };
        (t.elapsed() < ttl).then(|| m.clone())
    }
    fn put(&self, m: Fetched) {
        if let Ok(mut g) = self.0.lock() {
            *g = Some((Instant::now(), m));
        }
    }
}

/// Сборка Companion под версию игры `mc`.
pub async fn companion_lookup(client: &reqwest::Client, cache: &LanCache, mc: &str) -> CompanionLookup {
    let manifest = match cache.fresh() {
        Some(m) => m,
        None => {
            let m = fetch_manifest(client).await.map_err(|e| format!("{e:#}"));
            cache.put(m.clone());
            m
        }
    };
    lookup_from(manifest, mc)
}

/// Ставит или убирает Companion в `mods/`. Сбои не фатальны: возвращается предупреждение.
pub async fn sync_companion(
    client: &reqwest::Client,
    game_dir: &Path,
    enabled: bool,
    lookup: &CompanionLookup,
) -> Result<Option<String>> {
    if !enabled {
        core::remove_managed(game_dir, COMPANION_SLUG)?;
        return Ok(None);
    }
    let Some(entry) = &lookup.entry else {
        return Ok(Some(format!(
            "Phase Companion недоступен: {}",
            lookup.status.error.clone().unwrap_or_default()
        )));
    };
    match install_companion(client, game_dir, entry).await {
        Ok(()) => Ok(None),
        Err(e) => Ok(Some(format!("Phase Companion не обновлён: {e:#}"))),
    }
}

async fn install_companion(client: &reqwest::Client, game_dir: &Path, entry: &CompanionEntry) -> Result<()> {
    check_entry(entry)?;
    let name = entry_file_name(entry)?;
    let dir = ContentKind::Mod.dir(game_dir);
    std::fs::create_dir_all(&dir)?;
    let mut index = ContentIndex::load(game_dir);
    if let Some(theirs) = core::player_file(&index, &dir, &name, |d| verify_download(entry, d).is_ok()) {
        core::yield_to_player(game_dir, &mut index, COMPANION_SLUG, &theirs);
        index.save(game_dir)?;
        return Err(anyhow::anyhow!(core::kept_message(&theirs, "новый Companion")));
    }
    let target = match content::existing_path(&dir, &name) {
        Some((p, _)) => p,
        None if core::managed_disabled(&index, &dir, COMPANION_SLUG) => dir.join(format!("{name}{}", content::DISABLED_SUFFIX)),
        None => dir.join(&name),
    };
    let up_to_date = std::fs::read(&target)
        .map(|d| verify_download(entry, &d).is_ok())
        .unwrap_or(false);
    if !up_to_date {
        let data = net::get_bytes_max(client, &entry.url, MAX_COMPANION_BYTES).await?;
        verify_download(entry, &data)?;
        net::write_atomic(&target, &data)?;
    }
    content::drop_other_versions(game_dir, ContentKind::Mod, &mut index, Some(COMPANION_SLUG), None, &name);
    index.items.insert(
        content::index_key(ContentKind::Mod, &name),
        ContentRecord {
            slug: Some(COMPANION_SLUG.into()),
            name: Some("Phase Companion".into()),
            version: Some(entry.version.clone()).filter(|v| !v.is_empty()),
            core: true,
            ..Default::default()
        },
    );
    index.save(game_dir)
}

// ---------- Phase LAN ----------

#[derive(Debug, Clone, PartialEq, Default)]
pub struct LocalLan {
    pub installed: bool,
    pub running: bool,
    pub version: Option<String>,
    pub exe_path: Option<PathBuf>,
}

/// `InstallLocation` из реестра (возможно, в кавычках) или запасной путь в `%LOCALAPPDATA%`.
pub fn resolve_exe(install_location: Option<&str>, local_app_data: Option<&Path>) -> Option<PathBuf> {
    if let Some(loc) = install_location {
        let loc = loc.trim().trim_matches('"').trim();
        if !loc.is_empty() {
            let exe = Path::new(loc).join(LAN_EXE);
            if exe.is_file() {
                return Some(exe);
            }
        }
    }
    let fallback = local_app_data?.join("Programs").join("Phase").join(LAN_EXE);
    fallback.is_file().then_some(fallback)
}

pub fn is_lan_process_name(name: &str) -> bool {
    name.eq_ignore_ascii_case(LAN_EXE)
}

#[cfg(windows)]
fn registry_info() -> (Option<String>, Option<String>) {
    use winreg::enums::HKEY_CURRENT_USER;
    use winreg::RegKey;
    let key = RegKey::predef(HKEY_CURRENT_USER)
        .open_subkey(r"Software\Microsoft\Windows\CurrentVersion\Uninstall\Phase")
        .ok();
    match key {
        Some(k) => (
            k.get_value::<String, _>("InstallLocation").ok(),
            k.get_value::<String, _>("DisplayVersion").ok().filter(|v| !v.trim().is_empty()),
        ),
        None => (None, None),
    }
}

#[cfg(windows)]
fn process_running() -> bool {
    use sysinfo::{ProcessRefreshKind, ProcessesToUpdate, System};
    let Ok(mut sys) = System::new() else {
        return false;
    };
    sys.refresh_processes_specifics(ProcessesToUpdate::All, true, ProcessRefreshKind::nothing());
    let running = sys
        .processes()
        .values()
        .any(|p| is_lan_process_name(&p.name().to_string_lossy()));
    running
}

/// Состояние Phase LAN без сети. Не на Windows — всегда «не установлен».
pub fn local_status() -> LocalLan {
    #[cfg(windows)]
    {
        let (location, version) = registry_info();
        let local = std::env::var_os("LOCALAPPDATA").map(PathBuf::from);
        let exe = resolve_exe(location.as_deref(), local.as_deref());
        LocalLan {
            installed: exe.is_some(),
            running: process_running(),
            version: exe.as_ref().and(version),
            exe_path: exe,
        }
    }
    #[cfg(not(windows))]
    {
        LocalLan::default()
    }
}

pub fn make_status(local: LocalLan, companion: CompanionStatus) -> LanStatus {
    LanStatus {
        installed: local.installed,
        running: local.running,
        version: local.version,
        exe_path: local.exe_path.map(|p| p.to_string_lossy().to_string()),
        companion,
        checked_at: now_ms(),
    }
}

/// Запускает `Phase.exe` отдельно от лаунчера. Уже открытое окно выйдет вперёд, `link` — приглашение
/// `phase://…` — откроется в нём.
pub fn launch(exe: &Path, link: Option<&str>) -> Result<()> {
    let mut cmd = std::process::Command::new(exe);
    cmd.args(link);
    if let Some(dir) = exe.parent() {
        cmd.current_dir(dir);
    }
    cmd.stdin(std::process::Stdio::null())
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::null());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const DETACHED_PROCESS: u32 = 0x0000_0008;
        const CREATE_NEW_PROCESS_GROUP: u32 = 0x0000_0200;
        cmd.creation_flags(DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP);
    }
    cmd.spawn()
        .map(|_| ())
        .map_err(|e| ApiError::new(ErrorCode::Launch, format!("Не удалось запустить Phase LAN: {e}")).into())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn manifest() -> CompanionManifest {
        parse_manifest(include_str!("../tests/fixtures/companion.json")).unwrap()
    }

    #[test]
    fn selects_last_matching_entry() {
        let m = manifest();
        assert_eq!(m.schema, 1);
        let e = select_entry(&m, "fabric", "1.21.1").unwrap();
        assert_eq!(e.version, "0.2.0");
        assert!(select_entry(&m, "fabric", "1.19.2").is_none());
        assert!(select_entry(&m, "forge", "1.21.1").is_none());
    }

    #[test]
    fn rejects_foreign_prefix_and_bad_entries() {
        let m = manifest();
        let good = select_entry(&m, "fabric", "1.21.1").unwrap().clone();
        assert!(check_entry(&good).is_ok());
        assert_eq!(entry_file_name(&good).unwrap(), "phase-companion-0.2.0-fabric.jar");
        for url in [
            "https://evil.example/phase-companion.jar",
            "https://github.com/other/repo/releases/download/x/a.jar",
            "http://github.com/phase-mc/phase-companion/releases/a.jar",
            "https://github.com.evil.example/phase-mc/phase-companion/releases/a.jar",
        ] {
            let e = CompanionEntry { url: url.into(), ..good.clone() };
            assert!(check_entry(&e).is_err(), "{url}");
        }
        for url in [
            "https://objects.githubusercontent.com/x/a.jar",
            "https://release-assets.githubusercontent.com/x/a.jar",
        ] {
            assert!(check_entry(&CompanionEntry { url: url.into(), ..good.clone() }).is_ok(), "{url}");
        }
        let big = CompanionEntry { size: 5 * 1024 * 1024, ..good.clone() };
        assert!(check_entry(&big).is_err());
        let bad_name = CompanionEntry { file_name: Some("../x.jar".into()), ..good.clone() };
        assert!(check_entry(&bad_name).is_err());
        let not_jar = CompanionEntry { file_name: Some("a.exe".into()), ..good.clone() };
        assert!(check_entry(&not_jar).is_err());
        let bad_hash = CompanionEntry { blake3: "zz".into(), ..good };
        assert!(check_entry(&bad_hash).is_err());
    }

    #[test]
    fn verifies_blake3_and_size() {
        let data = b"companion jar bytes";
        let e = CompanionEntry {
            loader: "fabric".into(),
            mc: vec!["1.21.1".into()],
            version: "1".into(),
            url: "https://github.com/phase-mc/phase-companion/releases/download/v1/a.jar".into(),
            size: data.len() as u64,
            blake3: net::blake3_hex(data),
            file_name: None,
        };
        assert!(verify_download(&e, data).is_ok());
        assert!(verify_download(&e, b"tampered jar bytes!").is_err());
        let wrong_hash = CompanionEntry { blake3: "0".repeat(64), ..e.clone() };
        assert!(verify_download(&wrong_hash, data).is_err());
        let wrong_size = CompanionEntry { size: 3, ..e };
        assert!(verify_download(&wrong_size, data).is_err());
        assert_eq!(net::blake3_hex(b""), "af1349b9f5f9a1a6a0404dea36dcc9499bcb25c9adc112b7cc9a93cae41f3262");
    }

    #[test]
    fn lookup_statuses() {
        let l = lookup_from(Ok(manifest()), "1.21.1");
        assert!(l.status.available && l.entry.is_some());
        assert_eq!(l.status.version.as_deref(), Some("0.2.0"));
        assert_eq!(l.status.file_name.as_deref(), Some("phase-companion-0.2.0-fabric.jar"));
        let only_old = parse_manifest(r#"{"schema":1,"entries":[]}"#).unwrap();
        let l = lookup_from(Ok(only_old), "1.21.1");
        assert!(!l.status.available && l.status.error.is_some() && l.entry.is_none());
        let l = lookup_from(Err("нет сети".into()), "1.21.1");
        assert_eq!(lookup_from(Ok(manifest()), "26.4.1").status.error.as_deref(), Some("Нет сборки для Fabric 26.4.1"));
        assert_eq!(l.status.error.as_deref(), Some("нет сети"));
        assert!(parse_manifest(r#"{"schema":2,"entries":[]}"#).is_err());
        assert!(parse_manifest("not json").is_err());
        let v = serde_json::to_value(&l.status).unwrap();
        assert_eq!(v["available"], false);
        assert!(v["fileName"].is_null());
    }

    #[test]
    fn finds_lan_exe() {
        let d = TempDir::new("lan");
        let install = d.path().join("install");
        let local = d.path().join("local");
        std::fs::create_dir_all(&install).unwrap();
        std::fs::create_dir_all(local.join("Programs/Phase")).unwrap();
        assert_eq!(resolve_exe(install.to_str(), Some(&local)), None);
        std::fs::write(local.join("Programs/Phase/Phase.exe"), b"x").unwrap();
        assert_eq!(
            resolve_exe(install.to_str(), Some(&local)).unwrap(),
            local.join("Programs/Phase/Phase.exe")
        );
        std::fs::write(install.join("Phase.exe"), b"x").unwrap();
        let quoted = format!("\"{}\"", install.display());
        assert_eq!(resolve_exe(Some(&quoted), Some(&local)).unwrap(), install.join("Phase.exe"));
        assert!(resolve_exe(None, None).is_none());
        assert!(is_lan_process_name("phase.exe") && is_lan_process_name("PHASE.EXE"));
        assert!(!is_lan_process_name("phase-core.exe") && !is_lan_process_name("Phase.exe.bak"));
    }

    #[test]
    fn status_shape() {
        let st = make_status(
            LocalLan::default(),
            CompanionStatus { available: false, version: None, file_name: None, error: None },
        );
        let v = serde_json::to_value(&st).unwrap();
        assert_eq!(v["installed"], false);
        assert!(v["exePath"].is_null());
        assert!(v["checkedAt"].as_i64().unwrap() > 0);
        assert_eq!(v["companion"]["available"], false);
    }

    #[test]
    fn parses_phase_lan_manifest_format() {
        let json = r#"{"schema":1,"mods":[
            {"loader":"fabric","mc":["1.20.1","1.21.1"],"version":"0.3.0","file":"phase-companion-fabric-1.21.1-0.3.0.jar",
             "url":"https://github.com/phase-mc/phase-companion/releases/download/v0.3.0/phase-companion-fabric-1.21.1-0.3.0.jar",
             "size":40000,"blake3":"abababababababababababababababababababababababababababababababab"},
            {"loader":"forge","mc":["1.21.1"],"version":"0.3.0","file":"phase-companion-forge.jar",
             "url":"https://github.com/phase-mc/phase-companion/releases/download/v0.3.0/phase-companion-forge.jar",
             "size":40000,"blake3":"abababababababababababababababababababababababababababababababab"}
        ]}"#;
        let m = parse_manifest(json).unwrap();
        let e = select_entry(&m, "fabric", "1.21.1").unwrap();
        assert_eq!(e.version, "0.3.0");
        assert_eq!(entry_file_name(e).unwrap(), "phase-companion-fabric-1.21.1-0.3.0.jar");
        assert!(select_entry(&m, "fabric", "1.19.2").is_none());
    }
}
