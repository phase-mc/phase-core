//! Плащи: встроенные (`new-moon`, `crescent`, `full-moon`, `eclipse`) и пользовательские.

use crate::error::{ApiError, ApiResult};
use crate::net;
use crate::paths::{self, Paths};
use crate::skins::{data_url, decode_png, png_size};
use anyhow::Result;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

const MAX_FILE_BYTES: u64 = 2 * 1024 * 1024;

/// id, название, PNG
const BUILTIN: &[(&str, &str, &[u8])] = &[
    ("new-moon", "New Moon", include_bytes!("../../src/assets/capes/new-moon.png")),
    ("crescent", "Crescent", include_bytes!("../../src/assets/capes/crescent.png")),
    ("full-moon", "Full Moon", include_bytes!("../../src/assets/capes/full-moon.png")),
    ("eclipse", "Eclipse", include_bytes!("../../src/assets/capes/eclipse.png")),
];

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum CapeKind {
    Builtin,
    Custom,
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CapeEntry {
    pub id: String,
    pub name: String,
    pub kind: CapeKind,
    pub added_at: i64,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CapeLibrary {
    pub capes: Vec<CapeEntry>,
    pub active_id: Option<String>,
}

/// На диске: только пользовательские плащи и активный id.
#[derive(Serialize, Deserialize, Debug, Clone, PartialEq, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct StoredCapes {
    custom: Vec<CapeEntry>,
    active_id: Option<String>,
}

fn library_file(paths: &Paths) -> PathBuf {
    paths.capes_dir().join("library.json")
}

pub fn cape_path(paths: &Paths, id: &str) -> Option<PathBuf> {
    paths::is_safe_id(id).then(|| paths.capes_dir().join(format!("{id}.png")))
}

fn builtin(id: &str) -> Option<&'static (&'static str, &'static str, &'static [u8])> {
    BUILTIN.iter().find(|(i, _, _)| *i == id)
}

/// PNG плаща: соотношение 2:1, ширина 64..512 (в том числе кратные размеры).
pub fn validate_cape_png(data: &[u8]) -> ApiResult<()> {
    match png_size(data) {
        Some((w, h)) if (64..=512).contains(&w) && w == h * 2 => {
            decode_png(data)?;
            Ok(())
        }
        Some((w, h)) => Err(ApiError::invalid_image(format!(
            "Плащ должен быть 2:1, шириной 64–512, а этот {w}×{h}"
        ))),
        None => Err(ApiError::invalid_image("Файл не похож на PNG")),
    }
}

pub fn load(paths: &Paths) -> StoredCapes {
    let mut c = std::fs::read_to_string(library_file(paths))
        .ok()
        .and_then(|t| serde_json::from_str::<StoredCapes>(&t).ok())
        .unwrap_or_default();
    c.custom.retain(|e| paths::is_safe_id(&e.id) && builtin(&e.id).is_none());
    let active_ok = c
        .active_id
        .as_deref()
        .map(|id| builtin(id).is_some() || c.custom.iter().any(|e| e.id == id))
        .unwrap_or(true);
    if !active_ok {
        c.active_id = None;
    }
    c
}

impl StoredCapes {
    fn save(&self, paths: &Paths) -> Result<()> {
        net::write_atomic(&library_file(paths), serde_json::to_string_pretty(self)?.as_bytes())
    }

    pub fn public(&self) -> CapeLibrary {
        let mut capes: Vec<CapeEntry> = BUILTIN
            .iter()
            .map(|(id, name, _)| CapeEntry {
                id: id.to_string(),
                name: name.to_string(),
                kind: CapeKind::Builtin,
                added_at: 0,
            })
            .collect();
        capes.extend(self.custom.iter().cloned());
        CapeLibrary {
            capes,
            active_id: self.active_id.clone(),
        }
    }
}

/// Кладёт встроенный плащ в `<appData>/capes/<id>.png`, если его там нет.
fn extract_builtin(paths: &Paths, id: &str) -> Result<PathBuf> {
    let (_, _, data) = builtin(id).ok_or_else(|| anyhow::anyhow!("Нет такого плаща"))?;
    let path = cape_path(paths, id).expect("builtin id");
    if std::fs::metadata(&path).map(|m| m.len()).ok() != Some(data.len() as u64) {
        net::write_atomic(&path, data)?;
    }
    Ok(path)
}

pub fn import(paths: &Paths, caps: &mut StoredCapes, path: &str, now: i64) -> ApiResult<()> {
    let p = Path::new(path);
    let meta = std::fs::metadata(p).map_err(|_| ApiError::invalid_image("Не удалось открыть файл плаща"))?;
    if !meta.is_file() || meta.len() > MAX_FILE_BYTES {
        return Err(ApiError::invalid_image("Файл плаща слишком большой или недоступен"));
    }
    let data = std::fs::read(p).map_err(|_| ApiError::invalid_image("Не удалось прочитать файл плаща"))?;
    validate_cape_png(&data)?;
    let stem = p.file_stem().map(|s| s.to_string_lossy().to_string()).unwrap_or_default();
    let name: String = stem.chars().filter(|c| !c.is_control()).take(32).collect();
    let name = name.trim().to_string();
    let taken = |c: &str| builtin(c).is_some() || caps.custom.iter().any(|e| e.id == c);
    let id = paths::gen_id("cape", path, &taken);
    net::write_atomic(&cape_path(paths, &id).expect("generated id"), &data)?;
    caps.custom.push(CapeEntry {
        id: id.clone(),
        name: if name.is_empty() { "Cape".into() } else { name },
        kind: CapeKind::Custom,
        added_at: now,
    });
    caps.active_id = Some(id);
    caps.save(paths)?;
    Ok(())
}

pub fn set_active(paths: &Paths, caps: &mut StoredCapes, id: Option<&str>) -> ApiResult<()> {
    match id {
        None => caps.active_id = None,
        Some(id) => {
            if builtin(id).is_some() {
                extract_builtin(paths, id)?;
            } else if !caps.custom.iter().any(|e| e.id == id) {
                return Err(ApiError::not_found("Плащ не найден"));
            }
            caps.active_id = Some(id.to_string());
        }
    }
    caps.save(paths)?;
    Ok(())
}

pub fn delete(paths: &Paths, caps: &mut StoredCapes, id: &str) -> ApiResult<()> {
    if builtin(id).is_some() {
        return Err(ApiError::invalid_input("Встроенный плащ удалить нельзя"));
    }
    let Some(i) = caps.custom.iter().position(|e| e.id == id) else {
        return Err(ApiError::not_found("Плащ не найден"));
    };
    caps.custom.remove(i);
    if let Some(p) = cape_path(paths, id) {
        let _ = std::fs::remove_file(p);
    }
    if caps.active_id.as_deref() == Some(id) {
        caps.active_id = None;
    }
    caps.save(paths)?;
    Ok(())
}

pub fn texture(paths: &Paths, caps: &StoredCapes, id: &str) -> ApiResult<String> {
    if let Some((_, _, data)) = builtin(id) {
        return Ok(data_url(data));
    }
    if !caps.custom.iter().any(|e| e.id == id) {
        return Err(ApiError::not_found("Плащ не найден"));
    }
    let path = cape_path(paths, id).ok_or_else(|| ApiError::not_found("Плащ не найден"))?;
    let data = std::fs::read(path).map_err(|_| ApiError::not_found("Файл плаща не найден"))?;
    Ok(data_url(&data))
}

/// Абсолютный путь активного плаща для `skin.json` (встроенный извлекается при необходимости).
pub fn active_path(paths: &Paths) -> Option<String> {
    let caps = load(paths);
    let id = caps.active_id.as_deref()?;
    let path = if builtin(id).is_some() {
        extract_builtin(paths, id).ok()?
    } else {
        cape_path(paths, id).filter(|p| p.is_file())?
    };
    Some(path.to_string_lossy().to_string())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::error::ErrorCode;
    use crate::skins::encode_png;
    use crate::util::TempDir;
    use image::RgbaImage;

    fn cape_png(w: u32, h: u32) -> Vec<u8> {
        encode_png(&RgbaImage::new(w, h)).unwrap()
    }

    #[test]
    fn builtin_assets_pass_validation() {
        assert_eq!(BUILTIN.len(), 4);
        for (id, _, data) in BUILTIN {
            validate_cape_png(data).unwrap_or_else(|e| panic!("{id}: {e}"));
        }
    }

    #[test]
    fn validation_rules() {
        assert!(validate_cape_png(&cape_png(64, 32)).is_ok());
        assert!(validate_cape_png(&cape_png(512, 256)).is_ok());
        assert!(validate_cape_png(&cape_png(128, 64)).is_ok());
        for (w, h) in [(32, 16), (1024, 512), (64, 64), (65, 32)] {
            assert_eq!(validate_cape_png(&cape_png(w, h)).unwrap_err().code, ErrorCode::InvalidImage, "{w}x{h}");
        }
        assert!(validate_cape_png(b"garbage").is_err());
    }

    #[test]
    fn library_flow() {
        let d = TempDir::new("capes");
        let paths = Paths::new(d.path().to_path_buf());
        let mut caps = load(&paths);
        let lib = caps.public();
        assert_eq!(lib.capes.len(), 4);
        assert_eq!(lib.active_id, None);
        assert!(lib.capes.iter().all(|c| c.kind == CapeKind::Builtin));
        assert_eq!(active_path(&paths), None);

        set_active(&paths, &mut caps, Some("crescent")).unwrap();
        let p = active_path(&paths).unwrap();
        assert!(p.ends_with("crescent.png") && Path::new(&p).is_file());
        assert_eq!(set_active(&paths, &mut caps, Some("nope")).unwrap_err().code, ErrorCode::NotFound);
        assert_eq!(set_active(&paths, &mut caps, Some("../x")).unwrap_err().code, ErrorCode::NotFound);

        let file = d.path().join("my cape.png");
        std::fs::write(&file, cape_png(128, 64)).unwrap();
        import(&paths, &mut caps, file.to_str().unwrap(), 7).unwrap();
        let lib = caps.public();
        assert_eq!(lib.capes.len(), 5);
        let custom = lib.capes.iter().find(|c| c.kind == CapeKind::Custom).unwrap().clone();
        assert_eq!(custom.name, "my cape");
        assert_eq!(lib.active_id.as_deref(), Some(custom.id.as_str()));
        assert!(paths::is_safe_id(&custom.id));
        assert!(texture(&paths, &caps, &custom.id).unwrap().starts_with("data:image/png;base64,"));
        assert!(texture(&paths, &caps, "eclipse").unwrap().starts_with("data:image/png;base64,"));
        assert_eq!(load(&paths).public(), lib);

        let bad = d.path().join("bad.png");
        std::fs::write(&bad, cape_png(64, 64)).unwrap();
        assert_eq!(import(&paths, &mut caps, bad.to_str().unwrap(), 8).unwrap_err().code, ErrorCode::InvalidImage);

        assert_eq!(delete(&paths, &mut caps, "eclipse").unwrap_err().code, ErrorCode::InvalidInput);
        delete(&paths, &mut caps, &custom.id).unwrap();
        assert_eq!(caps.public().active_id, None);
        assert_eq!(caps.public().capes.len(), 4);
        assert_eq!(delete(&paths, &mut caps, &custom.id).unwrap_err().code, ErrorCode::NotFound);
        set_active(&paths, &mut caps, None).unwrap();
    }

    #[test]
    fn capepath_goes_into_skin_json() {
        use crate::skins;
        let d = TempDir::new("capejson");
        let paths = Paths::new(d.path().to_path_buf());
        let game = d.path().join("game");
        let mut caps = load(&paths);
        set_active(&paths, &mut caps, Some("full-moon")).unwrap();
        skins::sync_skin_json(&paths, &game).unwrap();
        let v: serde_json::Value =
            serde_json::from_str(&std::fs::read_to_string(game.join("config/phase-core/skin.json")).unwrap()).unwrap();
        assert!(v["capePath"].as_str().unwrap().ends_with("full-moon.png"));
        assert_eq!(v["mode"], "file");
        assert!(v["cachedTexturePath"].as_str().unwrap().ends_with("phase-default.png"));
        set_active(&paths, &mut caps, None).unwrap();
        skins::sync_skin_json(&paths, &game).unwrap();
        let v: serde_json::Value =
            serde_json::from_str(&std::fs::read_to_string(game.join("config/phase-core/skin.json")).unwrap()).unwrap();
        assert_eq!(v["capePath"], "");
    }
}
