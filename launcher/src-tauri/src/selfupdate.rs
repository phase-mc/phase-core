//! Обновление самого лаунчера: узнать о новом выпуске и, если выпуск подписан, поставить его.
//!
//! Описание последнего выпуска — файл `latest.json` в релизе GitHub. Без ключа в сборке
//! (`PHASE_UPDATE_PUBKEY`) или без подписи лаунчер только показывает выпуск и открывает его страницу.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net::{self, Hash};
use crate::paths::Paths;
use base64::Engine;
use minisign_verify::{PublicKey, Signature};
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

const MANIFEST_URL: &str = "https://github.com/phase-mc/phase-core/releases/latest/download/latest.json";
const RELEASES: &str = "https://github.com/phase-mc/phase-core/releases/";
pub const EVENT: &str = "launcher-update://progress";
const MAX_MANIFEST: u64 = 64 * 1024;
const MAX_INSTALLER: u64 = 300 * 1024 * 1024;

#[derive(Deserialize, Debug, Clone)]
pub struct Manifest {
    pub version: String,
    pub file: String,
    pub sha256: String,
    /// Подпись minisign файла установщика (base64, как пишет `tauri signer sign`).
    #[serde(default)]
    pub signature: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct LauncherUpdate {
    pub version: String,
    /// Можно поставить из лаунчера: выпуск подписан, и ключ есть в сборке.
    pub can_install: bool,
}

fn public_key() -> Option<PublicKey> {
    decode_key(option_env!("PHASE_UPDATE_PUBKEY")?)
}

fn unwrap64(text: &str) -> Option<String> {
    String::from_utf8(base64::engine::general_purpose::STANDARD.decode(text.trim()).ok()?).ok()
}

fn decode_key(text: &str) -> Option<PublicKey> {
    PublicKey::decode(&unwrap64(text)?).ok()
}

fn parts(v: &str) -> Option<[u32; 3]> {
    let mut it = v.split('.');
    let mut next = || -> Option<u32> {
        let p = it.next()?;
        (!p.is_empty() && p.len() <= 5 && p.bytes().all(|b| b.is_ascii_digit())).then(|| p.parse().ok())?
    };
    let out = [next()?, next()?, next()?];
    it.next().is_none().then_some(out)
}

fn is_newer(candidate: &str, current: &str) -> bool {
    matches!((parts(candidate), parts(current)), (Some(a), Some(b)) if a > b)
}

/// Имя установщика этой версии: другие файлы не качаем.
fn is_installer_of(file: &str, version: &str) -> bool {
    file == format!("Phase.Core_{version}_x64-setup.exe")
}

fn validate(m: Manifest) -> Option<Manifest> {
    let hash_ok = m.sha256.len() == 64 && m.sha256.bytes().all(|b| b.is_ascii_hexdigit());
    (parts(&m.version).is_some() && is_installer_of(&m.file, &m.version) && hash_ok).then_some(m)
}

async fn latest(client: &reqwest::Client) -> ApiResult<Option<Manifest>> {
    let data = net::get_bytes_max(client, MANIFEST_URL, MAX_MANIFEST).await?;
    let m = serde_json::from_slice(&data).ok().and_then(validate);
    Ok(m.filter(|m| is_newer(&m.version, env!("CARGO_PKG_VERSION"))))
}

/// Новый выпуск, если он есть.
pub async fn check(client: &reqwest::Client) -> ApiResult<Option<LauncherUpdate>> {
    Ok(latest(client).await?.map(|m| LauncherUpdate {
        can_install: cfg!(windows) && m.signature.is_some() && public_key().is_some(),
        version: m.version,
    }))
}

pub fn page_url(version: &str) -> String {
    match parts(version) {
        Some(_) => format!("{RELEASES}tag/v{version}"),
        None => format!("{RELEASES}latest"),
    }
}

/// Подпись верна, сделана нашим ключом и именно для этой версии: старый подписанный
/// установщик под видом нового не пройдёт.
fn verify(key: &PublicKey, data: &[u8], signature: &str, version: &str) -> bool {
    let Some(sig) = unwrap64(signature).and_then(|t| Signature::decode(&t).ok()) else {
        return false;
    };
    let bound = sig.trusted_comment().split('\t').any(|f| f == format!("version:{version}"));
    bound && key.verify(data, &sig, false).is_ok()
}

fn refuse(text: &str) -> ApiError {
    ApiError::new(ErrorCode::UpdateRejected, text)
}

/// Проверенный установщик. Пока он жив, файл нельзя переписать: запустится ровно то, что проверили.
pub struct Installer {
    path: PathBuf,
    _locked: std::fs::File,
}

fn open_locked(path: &Path) -> std::io::Result<std::fs::File> {
    let mut o = std::fs::File::options();
    o.read(true);
    #[cfg(windows)]
    {
        const FILE_SHARE_READ: u32 = 1;
        std::os::windows::fs::OpenOptionsExt::share_mode(&mut o, FILE_SHARE_READ);
    }
    o.open(path)
}

/// Скачивает и проверяет установщик.
pub async fn fetch(client: &reqwest::Client, paths: &Paths, version: &str, progress: net::ProgressFn<'_>) -> ApiResult<Installer> {
    let key = public_key().ok_or_else(|| refuse("В этой сборке нет ключа обновлений"))?;
    let m = latest(client)
        .await?
        .filter(|m| m.version == version)
        .ok_or_else(|| ApiError::not_found("Этот выпуск уже не последний"))?;
    let signature = m.signature.ok_or_else(|| refuse("Выпуск не подписан"))?;
    let dir = paths.cache_dir().join("update");
    let file = dir.join(&m.file);
    let url = format!("{RELEASES}download/v{version}/{}", m.file);
    if !net::file_matches(&file, &Hash::Sha256(m.sha256.clone())).await {
        net::download_max(client, &url, &file, Some(&Hash::Sha256(m.sha256)), Some(MAX_INSTALLER), progress).await?;
    }
    let mut locked = open_locked(&file)?;
    let mut data = Vec::new();
    std::io::Read::read_to_end(&mut locked, &mut data)?;
    if !verify(&key, &data, &signature, version) {
        drop(locked);
        let _ = tokio::fs::remove_file(&file).await;
        return Err(refuse("Подпись установщика не совпала, файл удалён"));
    }
    Ok(Installer { path: file, _locked: locked })
}

/// Тихая установка поверх с перезапуском лаунчера; вызвавший после этого закрывает окно.
pub fn launch(installer: &Installer) -> ApiResult<()> {
    std::process::Command::new(&installer.path)
        .args(["/P", "/R", "/UPDATE"])
        .spawn()
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Установщик не запустился: {e}")))?;
    Ok(())
}

/// Скачанные установщики прошлых обновлений больше не нужны.
pub fn clean(paths: &Paths) {
    let Ok(entries) = std::fs::read_dir(paths.cache_dir().join("update")) else {
        return;
    };
    for e in entries.flatten() {
        let name = e.file_name().to_string_lossy().to_string();
        let version = name.strip_prefix("Phase.Core_").and_then(|r| r.split('_').next()).unwrap_or_default();
        if !is_newer(version, env!("CARGO_PKG_VERSION")) {
            let _ = std::fs::remove_file(e.path());
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    // Одноразовый ключ, сделанный только для этих тестов командой `tauri signer generate`.
    const KEY: &str = "dW50cnVzdGVkIGNvbW1lbnQ6IG1pbmlzaWduIHB1YmxpYyBrZXk6IENGM0MxNkNDMkYwRUFDMUMKUldRY3JBNHZ6Qlk4ejYrUlFPRWs4ZVAzYkFNZmFXM2krUm9tMm43L2dCT0piR3BLVnJJQTRFVEwK";
    const SIG: &str = "dW50cnVzdGVkIGNvbW1lbnQ6IHNpZ25hdHVyZSBmcm9tIHRhdXJpIHNlY3JldCBrZXkKUlVRY3JBNHZ6Qlk4ejE3Q05BMWtPZlZLNXh0YnZSOURDWTVmN1YvVG0weXV4eFkxK3FXWVdOd1M4ZGliemF1YWcwTjBkKzA2NTBkRmJKL3c5RkpZRUh1ckdGc1BmL1VjVnc0PQp0cnVzdGVkIGNvbW1lbnQ6IHRpbWVzdGFtcDoxNzk4Mzk1OTgzCWZpbGU6UGhhc2UuQ29yZV85LjkuOV94NjQtc2V0dXAuZXhlCXZlcnNpb246OS45LjkKVEVRVGhZUXE4YjRpdzdXUmdHQTFYQ0QrUHFEanFyYXgxTm56ZUNGazBLKzFhRStwMFlkT1d6VEZUT0M5eFliZEVoWjZWQ2hoRXJ4YmVCOUJud0d0RHc9PQo=";

    #[test]
    fn only_a_signature_for_this_file_and_version_passes() {
        let key = decode_key(KEY).unwrap();
        assert!(verify(&key, b"installer bytes", SIG, "9.9.9"));
        assert!(!verify(&key, b"installer bytez", SIG, "9.9.9"));
        assert!(!verify(&key, b"installer bytes", SIG, "10.0.0"), "старый файл под видом нового");
        assert!(!verify(&key, b"installer bytes", "мусор", "9.9.9"));
        assert!(decode_key("").is_none());
    }

    #[cfg(windows)]
    #[test]
    fn a_checked_file_cannot_be_swapped_and_still_starts() {
        let d = crate::util::TempDir::new("selfupdate");
        let exe = d.path().join("where.exe");
        std::fs::copy(r"C:\Windows\System32\where.exe", &exe).unwrap();
        let held = Installer { _locked: open_locked(&exe).unwrap(), path: exe.clone() };
        assert!(std::fs::write(&exe, b"other").is_err());
        assert!(std::fs::remove_file(&exe).is_err());
        assert!(std::process::Command::new(&held.path).arg("/?").output().unwrap().status.success());
    }

    #[test]
    fn versions_compare_as_numbers() {
        assert!(is_newer("0.10.0", "0.9.9"));
        assert!(!is_newer("0.6.0", "0.6.0"));
        assert!(!is_newer("0.5.9", "0.6.0"));
        for bad in ["", "1.2", "1.2.3.4", "1.2.x", "1..3", "v1.2.3", "1.2.999999"] {
            assert!(!is_newer(bad, "0.0.1"), "{bad}");
        }
    }

    #[test]
    fn a_strange_manifest_is_ignored() {
        let m = |version: &str, file: &str, sha: &str| {
            validate(Manifest { version: version.into(), file: file.into(), sha256: sha.into(), signature: None })
        };
        let sha = "a".repeat(64);
        assert!(m("0.6.0", "Phase.Core_0.6.0_x64-setup.exe", &sha).is_some());
        assert!(m("0.6.0", "../evil.exe", &sha).is_none());
        assert!(m("0.6.0", "Phase.Core_0.5.0_x64-setup.exe", &sha).is_none());
        assert!(m("0.6.0", "Phase.Core_0.6.0_x64-setup.exe", "zz").is_none());
        assert_eq!(page_url("0.6.0"), "https://github.com/phase-mc/phase-core/releases/tag/v0.6.0");
        assert_eq!(page_url("../x"), "https://github.com/phase-mc/phase-core/releases/latest");
    }
}
