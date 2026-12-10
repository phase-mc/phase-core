//! Java 21 (Eclipse Temurin JRE) из Adoptium: поиск локально, загрузка, распаковка.

use crate::net::{self, Hash};
use crate::paths::Paths;
use crate::progress::Reporter;
use anyhow::{anyhow, bail, Context, Result};
use serde::Deserialize;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

const STAGE: &str = "java";
const COMPLETE_MARKER: &str = ".complete";

#[derive(Deserialize)]
struct AdoptiumAsset {
    binary: AdoptiumBinary,
}

#[derive(Deserialize)]
struct AdoptiumBinary {
    package: AdoptiumPackage,
}

#[derive(Deserialize)]
struct AdoptiumPackage {
    link: String,
    checksum: String,
    name: String,
}

fn adoptium_os() -> &'static str {
    match std::env::consts::OS {
        "windows" => "windows",
        "macos" => "mac",
        _ => "linux",
    }
}

fn adoptium_arch() -> &'static str {
    match std::env::consts::ARCH {
        "x86_64" => "x64",
        "aarch64" => "aarch64",
        "x86" => "x86",
        other => other,
    }
}

fn binary_name() -> &'static str {
    if cfg!(windows) {
        "javaw.exe"
    } else {
        "java"
    }
}

/// Ищет `bin/javaw.exe` (или `bin/java`) в распакованном рантайме.
pub fn find_java_binary(dir: &Path) -> Option<PathBuf> {
    fn walk(dir: &Path, depth: u32) -> Option<PathBuf> {
        let candidate = dir.join("bin").join(binary_name());
        if candidate.is_file() {
            return Some(candidate);
        }
        if depth == 0 {
            return None;
        }
        let entries = std::fs::read_dir(dir).ok()?;
        for entry in entries.flatten() {
            let path = entry.path();
            if path.is_dir() {
                if let Some(found) = walk(&path, depth - 1) {
                    return Some(found);
                }
            }
        }
        None
    }
    walk(dir, 4)
}

pub async fn ensure_java(
    client: &reqwest::Client,
    paths: &Paths,
    rep: &dyn Reporter,
) -> Result<PathBuf> {
    let java_dir = paths.java_dir();
    if java_dir.join(COMPLETE_MARKER).is_file() {
        if let Some(bin) = find_java_binary(&java_dir) {
            rep.report(STAGE, 1, 1, "Java 21 готова");
            return Ok(bin);
        }
    }

    rep.report(STAGE, 0, 0, "Ищем Java 21");
    let url = format!(
        "https://api.adoptium.net/v3/assets/latest/21/hotspot?os={}&architecture={}&image_type=jre&vendor=eclipse",
        adoptium_os(),
        adoptium_arch()
    );
    let assets: Vec<AdoptiumAsset> = net::get_json(client, &url)
        .await
        .context("Не удалось получить Java 21")?;
    let pkg = assets
        .into_iter()
        .next()
        .map(|a| a.binary.package)
        .ok_or_else(|| anyhow!("Для этой системы нет готовой Java 21"))?;
    if pkg.name.contains(['/', '\\']) {
        bail!("Некорректное имя архива Java");
    }

    let runtime = paths.runtime_dir();
    let archive = runtime.join(&pkg.name);
    let last = AtomicU64::new(0);
    let on_progress = |got: u64, total: Option<u64>| {
        let total = total.unwrap_or(0);
        if got >= last.load(Ordering::Relaxed) + (1 << 20) || got == total {
            last.store(got, Ordering::Relaxed);
            rep.report(STAGE, got, total, "Скачиваем Java 21");
        }
    };
    net::download(
        client,
        &pkg.link,
        &archive,
        Some(&Hash::Sha256(pkg.checksum.clone())),
        &on_progress,
    )
    .await
    .context("Не удалось скачать Java 21")?;

    rep.report(STAGE, 0, 0, "Распаковываем Java 21");
    let tmp_dir = runtime.join("java-21.tmp");
    let archive_c = archive.clone();
    let tmp_c = tmp_dir.clone();
    tokio::task::spawn_blocking(move || -> Result<()> {
        let _ = std::fs::remove_dir_all(&tmp_c);
        std::fs::create_dir_all(&tmp_c)?;
        let name = archive_c.to_string_lossy().to_lowercase();
        if name.ends_with(".zip") {
            extract_zip(&archive_c, &tmp_c)
        } else if name.ends_with(".tar.gz") || name.ends_with(".tgz") {
            extract_tar_gz(&archive_c, &tmp_c)
        } else {
            bail!("Неизвестный формат архива Java")
        }
    })
    .await
    .map_err(|_| anyhow!("Распаковка Java прервана"))?
    .context("Не удалось распаковать Java 21")?;

    let _ = std::fs::remove_dir_all(&java_dir);
    std::fs::rename(&tmp_dir, &java_dir).context("Не удалось установить Java 21")?;
    let _ = std::fs::remove_file(&archive);
    let bin = find_java_binary(&java_dir)
        .ok_or_else(|| anyhow!("В архиве Java не найден исполняемый файл"))?;
    std::fs::write(java_dir.join(COMPLETE_MARKER), b"ok")?;
    rep.report(STAGE, 1, 1, "Java 21 готова");
    Ok(bin)
}

pub fn extract_zip(archive: &Path, dest: &Path) -> Result<()> {
    let file = std::fs::File::open(archive)?;
    let mut zip = zip::ZipArchive::new(file).context("Архив повреждён")?;
    for i in 0..zip.len() {
        let mut entry = zip.by_index(i)?;
        let Some(rel) = entry.enclosed_name() else {
            continue;
        };
        let out = dest.join(rel);
        if entry.is_dir() {
            std::fs::create_dir_all(&out)?;
            continue;
        }
        if let Some(parent) = out.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let mut f = std::fs::File::create(&out)?;
        std::io::copy(&mut entry, &mut f)?;
        #[cfg(unix)]
        if let Some(mode) = entry.unix_mode() {
            use std::os::unix::fs::PermissionsExt;
            std::fs::set_permissions(&out, std::fs::Permissions::from_mode(mode))?;
        }
    }
    Ok(())
}

fn extract_tar_gz(archive: &Path, dest: &Path) -> Result<()> {
    let file = std::fs::File::open(archive)?;
    let gz = flate2::read::GzDecoder::new(file);
    let mut tar = tar::Archive::new(gz);
    tar.unpack(dest).context("Архив повреждён")?;
    Ok(())
}
