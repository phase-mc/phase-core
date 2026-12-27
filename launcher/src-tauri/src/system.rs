//! Сведения о системе, рекомендации по ОЗУ, кэш.

use crate::paths::Paths;
use crate::settings::{max_ram_mb, MIN_RAM_MB};
use crate::util;
use serde::Serialize;
use std::path::Path;

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct SystemInfo {
    pub app_version: String,
    pub os: String,
    pub arch: String,
    pub total_memory_mb: u64,
    pub max_ram_mb: u32,
    pub recommended_ram_mb: [u32; 2],
    pub data_dir: String,
    pub java_version: Option<String>,
}

#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq)]
pub struct CacheInfo {
    pub bytes: u64,
}

/// Объём ОЗУ в МБ; 0 — определить не удалось.
pub fn total_memory_mb() -> u64 {
    match sysinfo::System::new() {
        Ok(mut sys) => {
            sys.refresh_memory();
            sys.total_memory() / (1024 * 1024)
        }
        Err(_) => 0,
    }
}

/// Рекомендация `[от, до]` в МБ: 4–6 ГБ хватает Minecraft с FPS-ядром, больший хип у G1 даёт паузы.
/// Шейдерам на ПК от 16 ГБ рекомендуем до 8 ГБ.
pub fn recommended_ram(total_mb: u64, max_ram: u32, shaders: bool) -> [u32; 2] {
    let (lo, hi) = if total_mb < 8192 {
        (3072, 4096)
    } else if shaders && total_mb >= 16384 {
        (6144, 8192)
    } else {
        (4096, 6144)
    };
    let hi = hi.min(max_ram).max(MIN_RAM_MB);
    let lo = lo.min(max_ram).max(MIN_RAM_MB).min(hi);
    [lo, hi]
}

/// Версия установленной Java (21, иначе самая новая) из файла `release`.
pub fn java_version(paths: &Paths) -> Option<String> {
    [21, 25, 17, 16, 8].into_iter().find_map(|major| java_version_of(paths, major))
}

fn java_version_of(paths: &Paths, major: u32) -> Option<String> {
    let dir = paths.java_dir(major);
    if !dir.join(".complete").is_file() {
        return None;
    }
    fn find_release(dir: &Path, depth: u32) -> Option<String> {
        if let Ok(text) = std::fs::read_to_string(dir.join("release")) {
            let v = text.lines().find_map(|l| l.strip_prefix("JAVA_VERSION="))?;
            return Some(v.trim().trim_matches('"').to_string());
        }
        if depth == 0 {
            return None;
        }
        std::fs::read_dir(dir)
            .ok()?
            .flatten()
            .filter(|e| e.path().is_dir())
            .find_map(|e| find_release(&e.path(), depth - 1))
    }
    Some(find_release(&dir, 2).unwrap_or_else(|| major.to_string()))
}

pub fn info(paths: &Paths, shaders: bool) -> SystemInfo {
    let total = total_memory_mb();
    let max_ram = max_ram_mb(total);
    SystemInfo {
        app_version: env!("CARGO_PKG_VERSION").to_string(),
        os: std::env::consts::OS.to_string(),
        arch: std::env::consts::ARCH.to_string(),
        total_memory_mb: total,
        max_ram_mb: max_ram,
        recommended_ram_mb: recommended_ram(total, max_ram, shaders),
        data_dir: paths.root.to_string_lossy().to_string(),
        java_version: java_version(paths),
    }
}

pub fn cache_info(paths: &Paths) -> CacheInfo {
    CacheInfo {
        bytes: util::dir_size(&paths.cache_dir()),
    }
}

/// Чистит только `<appData>/cache`.
pub fn cache_clear(paths: &Paths) -> std::io::Result<CacheInfo> {
    let dir = paths.cache_dir();
    if dir.is_dir() {
        for entry in std::fs::read_dir(&dir)?.flatten() {
            let p = entry.path();
            if p.is_dir() {
                std::fs::remove_dir_all(&p)?;
            } else {
                std::fs::remove_file(&p)?;
            }
        }
    }
    Ok(cache_info(paths))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    #[test]
    fn ram_recommendations() {
        assert_eq!(recommended_ram(4096, 2048, false), [2048, 2048]);
        assert_eq!(recommended_ram(6000, 3952, false), [3072, 3952]);
        assert_eq!(recommended_ram(8191, 6144, false), [3072, 4096]);
        assert_eq!(recommended_ram(8192, 6144, false), [4096, 6144]);
        assert_eq!(recommended_ram(12000, 6144, true), [4096, 6144]);
        assert_eq!(recommended_ram(16384, 14336, false), [4096, 6144]);
        assert_eq!(recommended_ram(16384, 14336, true), [6144, 8192]);
        assert_eq!(recommended_ram(65536, 16384, false), [4096, 6144]);
        assert_eq!(recommended_ram(65536, 16384, true), [6144, 8192]);
        assert_eq!(recommended_ram(0, 8192, false), [3072, 4096]);
        assert_eq!(recommended_ram(32768, 7168, true), [6144, 7168]);
    }

    #[test]
    fn max_ram_follows_total() {
        assert_eq!(max_ram_mb(0), 8192);
        assert_eq!(max_ram_mb(16384), 14336);
        assert_eq!(max_ram_mb(2500), 2048);
    }

    #[test]
    fn cache_is_cleared_without_touching_siblings() {
        let d = TempDir::new("cache");
        let paths = Paths::new(d.path().to_path_buf());
        std::fs::create_dir_all(paths.cache_dir().join("sub")).unwrap();
        std::fs::write(paths.cache_dir().join("a.part"), vec![0u8; 100]).unwrap();
        std::fs::write(paths.cache_dir().join("sub/b"), vec![0u8; 50]).unwrap();
        std::fs::write(d.path().join("settings.json"), b"{}").unwrap();
        assert_eq!(cache_info(&paths).bytes, 150);
        assert_eq!(cache_clear(&paths).unwrap().bytes, 0);
        assert!(d.path().join("settings.json").is_file());
        assert!(paths.cache_dir().is_dir());
        // нет папки — не ошибка
        let empty = Paths::new(d.path().join("nowhere"));
        assert_eq!(cache_clear(&empty).unwrap().bytes, 0);
    }

    #[test]
    fn info_shape() {
        let d = TempDir::new("sysinfo");
        let paths = Paths::new(d.path().to_path_buf());
        let i = info(&paths, false);
        assert_eq!(i.app_version, env!("CARGO_PKG_VERSION"));
        assert!(i.max_ram_mb >= 2048);
        assert!(i.java_version.is_none());
        let v = serde_json::to_value(&i).unwrap();
        assert!(v["recommendedRamMb"].is_array());
        assert!(v["javaVersion"].is_null());
        std::fs::create_dir_all(paths.java_dir(21).join("jdk-21")).unwrap();
        std::fs::write(paths.java_dir(21).join("jdk-21/release"), "JAVA_VERSION=\"21.0.5\"\n").unwrap();
        std::fs::write(paths.java_dir(21).join(".complete"), b"ok").unwrap();
        assert_eq!(java_version(&paths).as_deref(), Some("21.0.5"));
    }
}
