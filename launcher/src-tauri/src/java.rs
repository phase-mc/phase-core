//! Java (Eclipse Temurin) из Adoptium, по своей папке на основную версию: поиск локально, загрузка, распаковка.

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

/// Уже установленная Java этой версии.
fn installed(paths: &Paths, major: u32) -> Option<PathBuf> {
    let dir = paths.java_dir(major);
    if !dir.join(COMPLETE_MARKER).is_file() {
        return None;
    }
    find_java_binary(&dir)
}

fn asset_url(major: u32, image: &str) -> String {
    format!(
        "https://api.adoptium.net/v3/assets/latest/{major}/hotspot?os={}&architecture={}&image_type={image}&vendor=eclipse",
        adoptium_os(),
        adoptium_arch()
    )
}

async fn find_package(client: &reqwest::Client, major: u32) -> Result<Option<AdoptiumPackage>> {
    let assets: Vec<AdoptiumAsset> = net::get_json(client, &asset_url(major, "jre"))
        .await
        .with_context(|| format!("Не удалось получить Java {major}"))?;
    Ok(assets.into_iter().next().map(|a| a.binary.package))
}

/// Какую Java ставить под версию, которую просит игра. 1.17 просит 16, но моды под неё
/// собраны и под Java 17: на 16 игра с ними падает (`UnsupportedClassVersionError`).
fn runtime_major(major: u32) -> u32 {
    if major == 16 {
        17
    } else {
        major
    }
}

/// Возвращает путь к `java` и её основную версию (вместо 16 ставится 17).
pub async fn ensure_java(
    client: &reqwest::Client,
    paths: &Paths,
    major: u32,
    rep: &dyn Reporter,
) -> Result<(PathBuf, u32)> {
    let major = runtime_major(major);
    if let Some(bin) = installed(paths, major) {
        rep.report(STAGE, 1, 1, &format!("Java {major} готова"));
        return Ok((bin, major));
    }

    rep.report(STAGE, 0, 0, &format!("Ищем Java {major}"));
    let found = find_package(client, major).await?;
    let pkg = found.ok_or_else(|| anyhow!("Для этой системы нет готовой Java {major}"))?;
    let java_dir = paths.java_dir(major);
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
            rep.report(STAGE, got, total, &format!("Скачиваем Java {major}"));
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
    .with_context(|| format!("Не удалось скачать Java {major}"))?;

    rep.report(STAGE, 0, 0, &format!("Распаковываем Java {major}"));
    let tmp_dir = runtime.join(format!("java-{major}.tmp"));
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
    .with_context(|| format!("Не удалось распаковать Java {major}"))?;

    let _ = std::fs::remove_dir_all(&java_dir);
    std::fs::rename(&tmp_dir, &java_dir).with_context(|| format!("Не удалось установить Java {major}"))?;
    let _ = std::fs::remove_file(&archive);
    let bin = find_java_binary(&java_dir)
        .ok_or_else(|| anyhow!("В архиве Java не найден исполняемый файл"))?;
    std::fs::write(java_dir.join(COMPLETE_MARKER), b"ok")?;
    rep.report(STAGE, 1, 1, &format!("Java {major} готова"));
    Ok((bin, major))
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

#[cfg(test)]
mod tests {
    use super::*;
    use crate::mc::VersionJson;
    use crate::util::TempDir;

    #[test]
    fn java_follows_the_version_profile() {
        let v = |java: &str| -> u32 {
            serde_json::from_str::<VersionJson>(&format!(r#"{{"id":"x","mainClass":"m"{java}}}"#))
                .unwrap()
                .java_major()
        };
        assert_eq!(v(""), 8);
        for major in [8, 16, 17, 21, 25] {
            assert_eq!(v(&format!(r#","javaVersion":{{"component":"c","majorVersion":{major}}}"#)), major);
        }
    }

    #[test]
    fn minecraft_1_17_runs_on_java_17() {
        assert_eq!([8, 16, 17, 21, 25].map(runtime_major), [8, 17, 17, 21, 25]);
    }

    #[test]
    fn each_major_has_its_own_folder_and_21_stays() {
        let d = TempDir::new("java");
        let paths = Paths::new(d.path().to_path_buf());
        assert_eq!(paths.java_dir(21), d.path().join("runtime").join("java-21"));
        assert_eq!(paths.java_dir(8), d.path().join("runtime").join("java-8"));
        let bin = paths.java_dir(21).join("jdk-21").join("bin");
        std::fs::create_dir_all(&bin).unwrap();
        std::fs::write(bin.join(binary_name()), b"x").unwrap();
        assert!(installed(&paths, 21).is_none(), "без отметки о полной распаковке");
        std::fs::write(paths.java_dir(21).join(COMPLETE_MARKER), b"ok").unwrap();
        assert_eq!(installed(&paths, 21).unwrap(), bin.join(binary_name()));
        assert!(installed(&paths, 8).is_none());
    }
}
