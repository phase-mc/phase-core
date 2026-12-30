//! Скриншоты профилей и уменьшенные копии для интерфейса.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net;
use crate::paths::{is_safe_file_name, Paths};
use anyhow::{bail, Context, Result};
use base64::Engine;
use image::codecs::jpeg::JpegEncoder;
use image::imageops::FilterType;
use serde::Serialize;
use std::path::{Path, PathBuf};

pub const DEFAULT_WIDTH: u32 = 1600;
const MIN_WIDTH: u32 = 160;
const MAX_WIDTH: u32 = 3840;
const MAX_SOURCE_BYTES: u64 = 40 << 20;
const MAX_LIMIT: usize = 200;
const JPEG_QUALITY: u8 = 82;

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ScreenshotInfo {
    pub profile_id: String,
    pub file: String,
    /// Время изменения файла, мс.
    pub taken_at: i64,
    pub width: u32,
    pub height: u32,
    pub size_bytes: u64,
}

fn is_image_name(name: &str) -> bool {
    let low = name.to_ascii_lowercase();
    low.ends_with(".png") || low.ends_with(".jpg") || low.ends_with(".jpeg")
}

pub fn mtime_ms(meta: &std::fs::Metadata) -> i64 {
    meta.modified()
        .ok()
        .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

/// Скриншоты одной папки игры, новые первыми (размеры читаются только у попавших в `limit`).
pub fn list(profile_id: &str, game_dir: &Path, limit: usize) -> Vec<ScreenshotInfo> {
    let mut found: Vec<(i64, String, u64)> = Vec::new();
    if let Ok(entries) = std::fs::read_dir(game_dir.join("screenshots")) {
        for e in entries.flatten() {
            let name = e.file_name().to_string_lossy().to_string();
            if !is_safe_file_name(&name) || !is_image_name(&name) {
                continue;
            }
            let Ok(meta) = std::fs::symlink_metadata(e.path()) else { continue };
            if meta.is_file() {
                found.push((mtime_ms(&meta), name, meta.len()));
            }
        }
    }
    found.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.cmp(&b.1)));
    found.truncate(limit.clamp(1, MAX_LIMIT));
    found
        .into_iter()
        .map(|(taken_at, file, size_bytes)| {
            let (width, height) = dimensions(&game_dir.join("screenshots").join(&file)).unwrap_or((0, 0));
            ScreenshotInfo { profile_id: profile_id.to_string(), file, taken_at, width, height, size_bytes }
        })
        .collect()
}

fn dimensions(path: &Path) -> Option<(u32, u32)> {
    image::ImageReader::open(path).ok()?.with_guessed_format().ok()?.into_dimensions().ok()
}

/// Скриншоты всех профилей вместе, новые первыми.
pub fn list_all(paths: &Paths, profile_ids: &[String], limit: usize) -> Vec<ScreenshotInfo> {
    let mut all: Vec<ScreenshotInfo> = profile_ids
        .iter()
        .filter_map(|id| paths.game_dir(id).map(|d| list(id, &d, limit)))
        .flatten()
        .collect();
    all.sort_by(|a, b| b.taken_at.cmp(&a.taken_at).then_with(|| a.file.cmp(&b.file)));
    all.truncate(limit.clamp(1, MAX_LIMIT));
    all
}

fn cache_path(cache_dir: &Path, profile_id: &str, file: &str, mtime: i64, size: u64, width: u32) -> PathBuf {
    let key = net::blake3_hex(format!("{profile_id}|{file}|{mtime}|{size}|{width}").as_bytes());
    cache_dir.join("screenshots").join(format!("{}.jpg", &key[..32]))
}

pub fn make_thumbnail(src: &Path, width: u32) -> Result<Vec<u8>> {
    let img = image::ImageReader::open(src)?
        .with_guessed_format()?
        .decode()
        .context("Не удалось прочитать скриншот")?;
    let img = if img.width() > width {
        let h = ((img.height() as u64 * width as u64) / img.width() as u64).max(1) as u32;
        img.resize_exact(width, h, FilterType::Triangle)
    } else {
        img
    };
    let rgb = img.to_rgb8();
    let mut out = Vec::new();
    JpegEncoder::new_with_quality(&mut out, JPEG_QUALITY)
        .encode_image(&rgb)
        .context("Не удалось сжать скриншот")?;
    Ok(out)
}

/// Путь к снимку и его свойства: имя без обхода папок, картинка, обычный файл.
fn existing(game_dir: &Path, file: &str) -> ApiResult<(PathBuf, std::fs::Metadata)> {
    if !is_safe_file_name(file) || !is_image_name(file) {
        return Err(ApiError::invalid_input("Недопустимое имя файла"));
    }
    let path = game_dir.join("screenshots").join(file);
    match std::fs::symlink_metadata(&path) {
        Ok(meta) if meta.is_file() => Ok((path, meta)),
        _ => Err(ApiError::not_found("Скриншот не найден")),
    }
}

/// Путь к существующему снимку.
pub fn file_path(game_dir: &Path, file: &str) -> ApiResult<PathBuf> {
    Ok(existing(game_dir, file)?.0)
}

/// Убирает снимок в корзину (`recycle`) и проверяет, что на месте его не осталось.
pub fn delete(game_dir: &Path, file: &str, recycle: impl FnOnce(&Path) -> ApiResult<()>) -> ApiResult<()> {
    let path = file_path(game_dir, file)?;
    recycle(&path)?;
    if path.symlink_metadata().is_ok() {
        return Err(ApiError::new(ErrorCode::Io, "Скриншот не удалён"));
    }
    Ok(())
}

/// JPEG-копия скриншота как data URL; кэш по (профиль, файл, mtime, размер, ширина).
pub fn image_data_url(
    paths: &Paths,
    profile_id: &str,
    game_dir: &Path,
    file: &str,
    max_width: Option<u32>,
) -> Result<String> {
    let (src, meta) = existing(game_dir, file)?;
    let width = max_width.unwrap_or(DEFAULT_WIDTH).clamp(MIN_WIDTH, MAX_WIDTH);
    if meta.len() > MAX_SOURCE_BYTES {
        bail!(crate::error::ApiError::invalid_image("Скриншот слишком большой"));
    }
    let cached = cache_path(&paths.cache_dir(), profile_id, file, mtime_ms(&meta), meta.len(), width);
    let jpeg = match std::fs::read(&cached) {
        Ok(b) if b.starts_with(&[0xFF, 0xD8]) => b,
        _ => {
            let b = make_thumbnail(&src, width).map_err(|e| {
                anyhow::Error::new(crate::error::ApiError::invalid_image(format!("{e:#}")))
            })?;
            let _ = net::write_atomic(&cached, &b);
            b
        }
    };
    Ok(format!("data:image/jpeg;base64,{}", base64::engine::general_purpose::STANDARD.encode(jpeg)))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn write_png(path: &Path, w: u32, h: u32) {
        image::RgbaImage::from_pixel(w, h, image::Rgba([10, 120, 200, 255]))
            .save_with_format(path, image::ImageFormat::Png)
            .unwrap();
    }

    #[test]
    fn lists_newest_first_with_dimensions() {
        let d = TempDir::new("shots");
        let dir = d.path().join("screenshots");
        std::fs::create_dir_all(&dir).unwrap();
        write_png(&dir.join("a.png"), 40, 20);
        std::thread::sleep(std::time::Duration::from_millis(30));
        write_png(&dir.join("b.png"), 30, 10);
        std::fs::write(dir.join("notes.txt"), b"x").unwrap();
        let l = list("default", d.path(), 10);
        assert_eq!(l.len(), 2);
        assert_eq!(l[0].file, "b.png");
        assert_eq!((l[0].width, l[0].height), (30, 10));
        assert_eq!(list("default", d.path(), 1).len(), 1);
        let v = serde_json::to_value(&l[0]).unwrap();
        assert_eq!(v["profileId"], "default");
        assert!(v["takenAt"].as_i64().unwrap() > 0);
    }

    #[test]
    fn thumbnail_is_jpeg_cached_and_scaled() {
        let d = TempDir::new("thumb");
        let paths = Paths::new(d.path().join("root"));
        let game = d.path().join("game");
        std::fs::create_dir_all(game.join("screenshots")).unwrap();
        write_png(&game.join("screenshots").join("big.png"), 800, 400);
        let url = image_data_url(&paths, "default", &game, "big.png", Some(200)).unwrap();
        let b64 = url.strip_prefix("data:image/jpeg;base64,").unwrap();
        let bytes = base64::engine::general_purpose::STANDARD.decode(b64).unwrap();
        let img = image::load_from_memory_with_format(&bytes, image::ImageFormat::Jpeg).unwrap();
        // нижний предел ширины 160 не мешает 200; пропорции сохранены
        assert_eq!((img.width(), img.height()), (200, 100));
        assert_eq!(std::fs::read_dir(paths.cache_dir().join("screenshots")).unwrap().count(), 1);
        // повтор берёт кэш
        assert_eq!(image_data_url(&paths, "default", &game, "big.png", Some(200)).unwrap(), url);
        // не увеличивает
        let small = image_data_url(&paths, "default", &game, "big.png", Some(3000)).unwrap();
        assert!(small.len() > 100);
    }

    #[test]
    fn rejects_unsafe_names() {
        let d = TempDir::new("shots-bad");
        let paths = Paths::new(d.path().join("root"));
        for bad in ["../x.png", "a/b.png", "..\\x.png", "x.txt", "", ".hidden.png", "c:x.png"] {
            assert!(image_data_url(&paths, "default", d.path(), bad, None).is_err(), "{bad}");
        }
        assert!(image_data_url(&paths, "default", d.path(), "missing.png", None).is_err());
    }

    #[test]
    fn only_an_existing_screenshot_is_deleted() {
        let d = crate::util::TempDir::new("shot-delete");
        let dir = d.path().join("screenshots");
        std::fs::create_dir_all(dir.join("folder.png")).unwrap();
        std::fs::write(dir.join("a.png"), b"x").unwrap();
        std::fs::write(dir.join("a.txt"), b"x").unwrap();
        std::fs::write(d.path().join("out.png"), b"x").unwrap();
        let code = |file: &str| delete(d.path(), file, |_| panic!("до корзины не доходит")).unwrap_err().code;
        for bad in ["", "..", "../out.png", "..\\out.png", "C:\\a.png", "a.txt", ".a.png"] {
            assert_eq!(code(bad), ErrorCode::InvalidInput, "{bad}");
        }
        for missing in ["no.png", "folder.png"] {
            assert_eq!(code(missing), ErrorCode::NotFound, "{missing}");
        }
        // Корзина отказала или файл пережил удаление — это ошибка, а не молчаливый успех.
        assert_eq!(delete(d.path(), "a.png", |_| Ok(())).unwrap_err().code, ErrorCode::Io);
        delete(d.path(), "a.png", |p| Ok(std::fs::remove_file(p)?)).unwrap();
        assert!(!dir.join("a.png").exists() && d.path().join("out.png").exists());
    }
}
