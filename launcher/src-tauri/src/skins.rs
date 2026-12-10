//! Библиотека скинов: по нику (Mojang API) и из `.png`; запись `skin.json` для мода.

use crate::capes;
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net;
use crate::paths::{self, config_dir, Paths};
use crate::settings::{valid_nick, LegacySkin};
use anyhow::{anyhow, Context, Result};
use base64::Engine;
use image::{ImageFormat, Rgba, RgbaImage};
use serde::{Deserialize, Serialize};
use std::io::Cursor;
use std::path::{Path, PathBuf};

pub const BUILTIN_ID: &str = "phase-default";
const BUILTIN_NAME: &str = "Phase";
const BUILTIN_PNG: &[u8] = include_bytes!("../../src/assets/skins/phase-default.png");
const MAX_FILE_BYTES: u64 = 2 * 1024 * 1024;
const MAX_NAME_CHARS: usize = 32;

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum SkinMode {
    #[default]
    Mojang,
    File,
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum SkinSource {
    Mojang,
    File,
    Builtin,
}

/// Маскот у плеча игрока (рисует мод). Незнакомое значение в файлах — `none`.
#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum Mascot {
    #[default]
    None,
    Sputnik,
    Ember,
    Ice,
}

impl<'de> Deserialize<'de> for Mascot {
    fn deserialize<D: serde::Deserializer<'de>>(d: D) -> std::result::Result<Self, D::Error> {
        let raw = String::deserialize(d)?;
        Ok(match raw.as_str() {
            "sputnik" => Mascot::Sputnik,
            "ember" => Mascot::Ember,
            "ice" => Mascot::Ice,
            _ => Mascot::None,
        })
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct SkinEntry {
    pub id: String,
    pub name: String,
    pub source: SkinSource,
    pub nick: Option<String>,
    pub slim: bool,
    pub added_at: i64,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct SkinLibrary {
    pub skins: Vec<SkinEntry>,
    pub active_id: Option<String>,
    pub mascot: Mascot,
}

/// Запись на диске: публичные поля плюс исходный путь файла.
#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
struct StoredSkin {
    #[serde(flatten)]
    entry: SkinEntry,
    #[serde(default)]
    source_path: Option<String>,
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct StoredLibrary {
    skins: Vec<StoredSkin>,
    active_id: Option<String>,
    mascot: Mascot,
}

/// Формат `<gameDir>/config/phase-core/skin.json`.
#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct SkinConfig {
    pub mode: SkinMode,
    pub nick: String,
    pub file_path: String,
    pub slim: bool,
    pub cached_texture_path: String,
    pub cape_path: String,
    /// Нет поля (старый файл) или незнакомое значение — `none`.
    #[serde(default)]
    pub mascot: Mascot,
}

// ---------- PNG ----------

/// Размер PNG из заголовка IHDR.
pub fn png_size(data: &[u8]) -> Option<(u32, u32)> {
    const SIG: &[u8] = b"\x89PNG\r\n\x1a\n";
    if data.len() < 24 || &data[..8] != SIG || &data[12..16] != b"IHDR" {
        return None;
    }
    let w = u32::from_be_bytes(data[16..20].try_into().ok()?);
    let h = u32::from_be_bytes(data[20..24].try_into().ok()?);
    Some((w, h))
}

pub fn decode_png(data: &[u8]) -> ApiResult<RgbaImage> {
    image::load_from_memory_with_format(data, ImageFormat::Png)
        .map(|i| i.to_rgba8())
        .map_err(|_| ApiError::invalid_image("Не удалось прочитать PNG"))
}

pub fn encode_png(img: &RgbaImage) -> Result<Vec<u8>> {
    let mut out = Vec::new();
    img.write_to(&mut Cursor::new(&mut out), ImageFormat::Png)
        .context("Не удалось закодировать PNG")?;
    Ok(out)
}

pub fn data_url(png: &[u8]) -> String {
    format!(
        "data:image/png;base64,{}",
        base64::engine::general_purpose::STANDARD.encode(png)
    )
}

fn copy_rect(img: &mut RgbaImage, x: i32, y: i32, xo: i32, yo: i32, w: i32, h: i32) {
    // как NativeImage.copyRect(..., mirrorX = true, mirrorY = false)
    for i in 0..h {
        for j in 0..w {
            let px = *img.get_pixel((x + j) as u32, (y + i) as u32);
            img.put_pixel((x + xo + (w - 1 - j)) as u32, (y + yo + i) as u32, px);
        }
    }
}

fn set_no_alpha(img: &mut RgbaImage, x0: u32, y0: u32, x1: u32, y1: u32) {
    for y in y0..y1 {
        for x in x0..x1 {
            img.get_pixel_mut(x, y).0[3] = 255;
        }
    }
}

fn notch_transparency_hack(img: &mut RgbaImage, x0: u32, y0: u32, x1: u32, y1: u32) {
    for y in y0..y1 {
        for x in x0..x1 {
            if img.get_pixel(x, y).0[3] < 128 {
                return;
            }
        }
    }
    for y in y0..y1 {
        for x in x0..x1 {
            img.get_pixel_mut(x, y).0[3] = 0;
        }
    }
}

/// Старый формат 64×32 → 64×64, как в ванильной `processLegacySkin`.
pub fn convert_legacy_skin(src: &RgbaImage) -> RgbaImage {
    let mut img = RgbaImage::from_pixel(64, 64, Rgba([0, 0, 0, 0]));
    for y in 0..32 {
        for x in 0..64 {
            img.put_pixel(x, y, *src.get_pixel(x, y));
        }
    }
    const COPIES: [(i32, i32, i32, i32, i32, i32); 12] = [
        (4, 16, 16, 32, 4, 4),
        (8, 16, 16, 32, 4, 4),
        (0, 20, 24, 32, 4, 12),
        (4, 20, 16, 32, 4, 12),
        (8, 20, 8, 32, 4, 12),
        (12, 20, 16, 32, 4, 12),
        (44, 16, -8, 32, 4, 4),
        (48, 16, -8, 32, 4, 4),
        (40, 20, 0, 32, 4, 12),
        (44, 20, -8, 32, 4, 12),
        (48, 20, -16, 32, 4, 12),
        (52, 20, -8, 32, 4, 12),
    ];
    for (x, y, xo, yo, w, h) in COPIES {
        copy_rect(&mut img, x, y, xo, yo, w, h);
    }
    set_no_alpha(&mut img, 0, 0, 32, 16);
    notch_transparency_hack(&mut img, 32, 0, 64, 32);
    set_no_alpha(&mut img, 0, 16, 64, 32);
    set_no_alpha(&mut img, 16, 48, 48, 64);
    img
}

/// Проверяет скин (PNG 64×64 или 64×32) и возвращает PNG 64×64.
pub fn normalize_skin(data: &[u8]) -> ApiResult<Vec<u8>> {
    match png_size(data) {
        Some((64, 64)) => {
            decode_png(data)?;
            Ok(data.to_vec())
        }
        Some((64, 32)) => {
            let converted = convert_legacy_skin(&decode_png(data)?);
            encode_png(&converted).map_err(|e| ApiError::invalid_image(e.to_string()))
        }
        Some((w, h)) => Err(ApiError::invalid_image(format!(
            "Скин должен быть 64×64 или 64×32, а этот {w}×{h}"
        ))),
        None => Err(ApiError::invalid_image("Файл не похож на PNG")),
    }
}

// ---------- Mojang ----------

#[derive(Deserialize)]
struct MojangProfile {
    id: String,
}

#[derive(Deserialize)]
struct SessionProfile {
    #[serde(default)]
    properties: Vec<SessionProperty>,
}

#[derive(Deserialize)]
struct SessionProperty {
    name: String,
    value: String,
}

#[derive(Deserialize)]
struct TexturesPayload {
    textures: Textures,
}

#[derive(Deserialize)]
struct Textures {
    #[serde(rename = "SKIN")]
    skin: Option<SkinTexture>,
}

#[derive(Deserialize)]
struct SkinTexture {
    url: String,
    #[serde(default)]
    metadata: Option<SkinMetadata>,
}

#[derive(Deserialize)]
struct SkinMetadata {
    #[serde(default)]
    model: Option<String>,
}

/// Разбирает base64-свойство `textures`: URL скина и признак slim.
fn parse_textures(value_b64: &str) -> Result<(String, bool)> {
    let raw = base64::engine::general_purpose::STANDARD
        .decode(value_b64.trim())
        .context("Mojang прислал некорректные данные скина")?;
    let payload: TexturesPayload =
        serde_json::from_slice(&raw).context("Mojang прислал некорректные данные скина")?;
    let skin = payload
        .textures
        .skin
        .ok_or_else(|| ApiError::new(ErrorCode::NickNotFound, "У этого ника нет своего скина"))?;
    let slim = skin
        .metadata
        .and_then(|m| m.model)
        .map(|m| m == "slim")
        .unwrap_or(false);
    let url = skin.url.replacen("http://", "https://", 1);
    if net::host_of(&url) != "textures.minecraft.net" {
        return Err(anyhow!("Неожиданный адрес текстуры скина"));
    }
    Ok((url, slim))
}

/// Скачивает скин по нику. Возвращает PNG 64×64 и признак slim.
pub async fn fetch_mojang(client: &reqwest::Client, nick: &str) -> Result<(Vec<u8>, bool)> {
    if !valid_nick(nick) {
        return Err(ApiError::new(ErrorCode::InvalidNick, "Ник: 3–16 символов, латиница, цифры и _").into());
    }
    let url = format!("https://api.mojang.com/users/profiles/minecraft/{nick}");
    let resp = net::get_raw(client, &url).await?;
    let status = resp.status().as_u16();
    if status == 204 || status == 404 {
        return Err(ApiError::new(ErrorCode::NickNotFound, format!("Ник {nick} не найден в Mojang")).into());
    }
    if status == 429 {
        return Err(ApiError::network("Mojang временно ограничил запросы. Попробуй через минуту").into());
    }
    if !resp.status().is_success() {
        return Err(ApiError::network(format!("api.mojang.com вернул ошибку {status}")).into());
    }
    let profile: MojangProfile = serde_json::from_str(&net::read_text(resp, &url).await?)
        .context("Mojang прислал некорректный профиль")?;
    if profile.id.len() != 32 || !profile.id.chars().all(|c| c.is_ascii_hexdigit()) {
        return Err(anyhow!("Mojang прислал некорректный профиль"));
    }
    let session: SessionProfile = net::get_json(
        client,
        &format!("https://sessionserver.mojang.com/session/minecraft/profile/{}", profile.id),
    )
    .await?;
    let value = session
        .properties
        .iter()
        .find(|p| p.name == "textures")
        .map(|p| p.value.clone())
        .ok_or_else(|| ApiError::new(ErrorCode::NickNotFound, "У этого ника нет своего скина"))?;
    let (tex_url, slim) = parse_textures(&value)?;
    let png = net::get_bytes_max(client, &tex_url, MAX_FILE_BYTES).await?;
    Ok((normalize_skin(&png)?, slim))
}

// ---------- библиотека ----------

fn library_file(paths: &Paths) -> PathBuf {
    paths.skins_dir().join("library.json")
}

pub fn texture_path(paths: &Paths, id: &str) -> Option<PathBuf> {
    paths::is_safe_id(id).then(|| paths.skins_dir().join(format!("{id}.png")))
}

fn clean_name(name: &str, fallback: &str) -> String {
    let name: String = name
        .chars()
        .filter(|c| !c.is_control())
        .collect::<String>()
        .trim()
        .chars()
        .take(MAX_NAME_CHARS)
        .collect();
    if name.is_empty() {
        fallback.to_string()
    } else {
        name
    }
}

fn validate_name(name: &str) -> ApiResult<String> {
    let n = name.trim();
    if !(1..=MAX_NAME_CHARS).contains(&n.chars().count()) || n.chars().any(|c| c.is_control()) {
        return Err(ApiError::invalid_input("Название: от 1 до 32 символов"));
    }
    Ok(n.to_string())
}

impl StoredLibrary {
    pub fn public(&self) -> SkinLibrary {
        SkinLibrary {
            skins: self.skins.iter().map(|s| s.entry.clone()).collect(),
            active_id: self.active_id.clone(),
            mascot: self.mascot,
        }
    }

    fn find(&self, id: &str) -> ApiResult<usize> {
        self.skins
            .iter()
            .position(|s| s.entry.id == id)
            .ok_or_else(|| ApiError::not_found("Скин не найден"))
    }

    pub fn active_entry(&self) -> Option<&SkinEntry> {
        let id = self.active_id.as_deref()?;
        self.skins.iter().find(|s| s.entry.id == id).map(|s| &s.entry)
    }

    fn save(&self, paths: &Paths) -> Result<()> {
        net::write_atomic(&library_file(paths), serde_json::to_string_pretty(self)?.as_bytes())
    }
}

fn ensure_builtin(lib: &mut StoredLibrary, paths: &Paths) -> Result<()> {
    if !lib.skins.iter().any(|s| s.entry.id == BUILTIN_ID) {
        lib.skins.insert(
            0,
            StoredSkin {
                entry: SkinEntry {
                    id: BUILTIN_ID.into(),
                    name: BUILTIN_NAME.into(),
                    source: SkinSource::Builtin,
                    nick: None,
                    slim: false,
                    added_at: 0,
                },
                source_path: None,
            },
        );
    }
    let file = texture_path(paths, BUILTIN_ID).expect("builtin id");
    if std::fs::metadata(&file).map(|m| m.len()).ok() != Some(BUILTIN_PNG.len() as u64) {
        net::write_atomic(&file, BUILTIN_PNG)?;
    }
    if lib.active_entry().is_none() {
        lib.active_id = Some(BUILTIN_ID.into());
    }
    Ok(())
}

#[allow(clippy::too_many_arguments)]
fn add_stored(
    lib: &mut StoredLibrary,
    paths: &Paths,
    entry_seed: &str,
    name: String,
    source: SkinSource,
    nick: Option<String>,
    slim: bool,
    png: &[u8],
    source_path: Option<String>,
    now: i64,
) -> Result<String> {
    let id = paths::gen_id("skin", entry_seed, &|c| lib.skins.iter().any(|s| s.entry.id == c));
    net::write_atomic(&texture_path(paths, &id).expect("generated id"), png)?;
    lib.skins.push(StoredSkin {
        entry: SkinEntry {
            id: id.clone(),
            name,
            source,
            nick,
            slim,
            added_at: now,
        },
        source_path,
    });
    lib.active_id = Some(id.clone());
    Ok(id)
}

/// Загружает библиотеку, создавая её при первом запуске (со встроенным скином и,
/// при наличии, скином из настроек v0.1).
pub fn load(paths: &Paths, legacy: Option<&LegacySkin>, now: i64) -> Result<StoredLibrary> {
    let existing = std::fs::read_to_string(library_file(paths))
        .ok()
        .and_then(|t| serde_json::from_str::<StoredLibrary>(&t).ok());
    let first_run = existing.is_none();
    let mut lib = existing.unwrap_or_default();
    lib.skins.retain(|s| paths::is_safe_id(&s.entry.id));
    let before = lib.clone();
    ensure_builtin(&mut lib, paths)?;
    if first_run {
        if let Some(l) = legacy {
            let _ = import_legacy(&mut lib, paths, l, now);
        }
    }
    if first_run || lib != before {
        lib.save(paths)?;
    }
    Ok(lib)
}

/// Путь из настроек v0.1 нельзя считать доверенным: абсолютный, без `..`, обычный `.png`-файл
/// (не ссылка) допустимого размера.
fn read_legacy_file(path: &str) -> Option<Vec<u8>> {
    use std::path::Component;
    let p = Path::new(path);
    if !p.is_absolute()
        || p.components().any(|c| matches!(c, Component::ParentDir | Component::CurDir))
        || p.extension().and_then(|e| e.to_str()).map(str::to_ascii_lowercase).as_deref() != Some("png")
    {
        return None;
    }
    let meta = std::fs::symlink_metadata(p).ok()?;
    if !meta.is_file() || meta.len() > MAX_FILE_BYTES {
        return None;
    }
    std::fs::read(p).ok()
}

fn import_legacy(lib: &mut StoredLibrary, paths: &Paths, legacy: &LegacySkin, now: i64) -> Result<()> {
    match legacy {
        LegacySkin::Mojang { nick, slim } => {
            let cache = paths.skins_dir().join(format!("{}.png", nick.to_lowercase()));
            let png = normalize_skin(&std::fs::read(&cache)?)?;
            add_stored(lib, paths, nick, nick.clone(), SkinSource::Mojang, Some(nick.clone()), *slim, &png, None, now)?;
        }
        LegacySkin::File { path, slim } => {
            let data = read_legacy_file(path)
                .or_else(|| std::fs::read(paths.skins_dir().join("local-file.png")).ok())
                .ok_or_else(|| anyhow::anyhow!("Файл скина из прежней версии недоступен"))?;
            let png = normalize_skin(&data)?;
            let stem = Path::new(path)
                .file_stem()
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_default();
            add_stored(lib, paths, path, clean_name(&stem, "Skin"), SkinSource::File, None, *slim, &png, Some(path.clone()), now)?;
        }
    }
    Ok(())
}

/// Скин по нику: обновляет существующую запись или добавляет новую; делает её активной.
pub fn add_nick(paths: &Paths, lib: &mut StoredLibrary, nick: &str, png: &[u8], slim: bool, now: i64) -> Result<()> {
    let existing = lib
        .skins
        .iter()
        .position(|s| s.entry.source == SkinSource::Mojang && s.entry.nick.as_deref().map(|n| n.eq_ignore_ascii_case(nick)) == Some(true));
    match existing {
        Some(i) => {
            let id = lib.skins[i].entry.id.clone();
            net::write_atomic(&texture_path(paths, &id).expect("stored id"), png)?;
            lib.skins[i].entry.slim = slim;
            lib.active_id = Some(id);
        }
        None => {
            add_stored(lib, paths, nick, nick.to_string(), SkinSource::Mojang, Some(nick.to_string()), slim, png, None, now)?;
        }
    }
    lib.save(paths)
}

pub fn import_file(paths: &Paths, lib: &mut StoredLibrary, path: &str, slim: bool, now: i64) -> ApiResult<()> {
    let p = Path::new(path);
    let meta = std::fs::metadata(p).map_err(|_| ApiError::invalid_image("Не удалось открыть файл скина"))?;
    if !meta.is_file() || meta.len() > MAX_FILE_BYTES {
        return Err(ApiError::invalid_image("Файл скина слишком большой или недоступен"));
    }
    let data = std::fs::read(p).map_err(|_| ApiError::invalid_image("Не удалось прочитать файл скина"))?;
    let png = normalize_skin(&data)?;
    let stem = p.file_stem().map(|s| s.to_string_lossy().to_string()).unwrap_or_default();
    add_stored(lib, paths, path, clean_name(&stem, "Skin"), SkinSource::File, None, slim, &png, Some(path.to_string()), now)?;
    lib.save(paths)?;
    Ok(())
}

pub fn set_active(paths: &Paths, lib: &mut StoredLibrary, id: &str) -> ApiResult<()> {
    lib.find(id)?;
    lib.active_id = Some(id.to_string());
    lib.save(paths)?;
    Ok(())
}

pub fn set_model(paths: &Paths, lib: &mut StoredLibrary, id: &str, slim: bool) -> ApiResult<()> {
    let i = lib.find(id)?;
    lib.skins[i].entry.slim = slim;
    lib.save(paths)?;
    Ok(())
}

pub fn set_mascot(paths: &Paths, lib: &mut StoredLibrary, mascot: Mascot) -> ApiResult<()> {
    if lib.mascot != mascot {
        lib.mascot = mascot;
        lib.save(paths)?;
    }
    Ok(())
}

pub fn rename(paths: &Paths, lib: &mut StoredLibrary, id: &str, name: &str) -> ApiResult<()> {
    let name = validate_name(name)?;
    let i = lib.find(id)?;
    lib.skins[i].entry.name = name;
    lib.save(paths)?;
    Ok(())
}

pub fn delete(paths: &Paths, lib: &mut StoredLibrary, id: &str) -> ApiResult<()> {
    let i = lib.find(id)?;
    if lib.skins[i].entry.source == SkinSource::Builtin {
        return Err(ApiError::invalid_input("Встроенный скин удалить нельзя"));
    }
    lib.skins.remove(i);
    if let Some(p) = texture_path(paths, id) {
        let _ = std::fs::remove_file(p);
    }
    if lib.active_id.as_deref() == Some(id) {
        lib.active_id = Some(BUILTIN_ID.into());
    }
    lib.save(paths)?;
    Ok(())
}

pub fn texture(paths: &Paths, lib: &StoredLibrary, id: &str) -> ApiResult<String> {
    lib.find(id)?;
    let path = texture_path(paths, id).ok_or_else(|| ApiError::not_found("Скин не найден"))?;
    let data = std::fs::read(path).map_err(|_| ApiError::not_found("Файл скина не найден"))?;
    Ok(data_url(&data))
}

// ---------- skin.json ----------

/// Содержимое `skin.json` для активного скина. Пустой `cachedTexturePath`, если файла нет.
pub fn config_for(paths: &Paths, lib: &StoredLibrary, cape_path: &str) -> SkinConfig {
    let Some(entry) = lib.active_entry() else {
        return SkinConfig {
            mode: SkinMode::File,
            nick: String::new(),
            file_path: String::new(),
            slim: false,
            cached_texture_path: String::new(),
            cape_path: cape_path.to_string(),
            mascot: lib.mascot,
        };
    };
    let cached = texture_path(paths, &entry.id)
        .filter(|p| p.is_file())
        .map(|p| p.to_string_lossy().to_string())
        .unwrap_or_default();
    let stored = lib.skins.iter().find(|s| s.entry.id == entry.id);
    let (mode, nick, file_path) = match entry.source {
        SkinSource::Mojang => (SkinMode::Mojang, entry.nick.clone().unwrap_or_default(), String::new()),
        SkinSource::File => (
            SkinMode::File,
            String::new(),
            stored.and_then(|s| s.source_path.clone()).unwrap_or_else(|| cached.clone()),
        ),
        SkinSource::Builtin => (SkinMode::File, String::new(), cached.clone()),
    };
    SkinConfig {
        mode,
        nick,
        file_path,
        slim: entry.slim,
        cached_texture_path: cached,
        cape_path: cape_path.to_string(),
        mascot: lib.mascot,
    }
}

pub fn write_config(game_dir: &Path, config: &SkinConfig) -> Result<()> {
    let text = serde_json::to_string_pretty(config)?;
    net::write_atomic(&config_dir(game_dir).join("skin.json"), text.as_bytes())
        .context("Не удалось сохранить настройки скина")
}

/// Переписывает `skin.json` по текущим библиотекам скинов и плащей.
pub fn sync_skin_json(paths: &Paths, game_dir: &Path) -> Result<()> {
    let lib = load(paths, None, 0)?;
    let cape = capes::active_path(paths).unwrap_or_default();
    write_config(game_dir, &config_for(paths, &lib, &cape))
}

/// Скин и плащ, выбранные в игровом гардеробе, — после выхода из игры.
#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct WardrobeChange {
    pub skins: SkinLibrary,
    pub capes: capes::CapeLibrary,
}

/// Совпадает ли папка файла с ожидаемой (с учётом регистра и разделителей Windows).
fn same_dir(file: &Path, dir: &Path) -> bool {
    let Some(parent) = file.parent() else {
        return false;
    };
    match (std::fs::canonicalize(parent), std::fs::canonicalize(dir)) {
        (Ok(a), Ok(b)) => a == b,
        _ => parent == dir,
    }
}

/// Id библиотеки по пути `<dir>/<id>.png`; чужие папки и небезопасные имена — `None`.
fn library_id(file: &str, dirs: &[PathBuf]) -> Option<String> {
    let path = Path::new(file);
    if path.extension().and_then(|e| e.to_str()).map(|e| e.eq_ignore_ascii_case("png")) != Some(true) {
        return None;
    }
    let id = path.file_stem()?.to_str()?.to_string();
    (paths::is_safe_id(&id) && dirs.iter().any(|d| same_dir(path, d))).then_some(id)
}

/// Переносит выбор из `skin.json`, сделанный в игре, в библиотеки лаунчера.
/// Возвращает новые библиотеки, только если что-то изменилось. Незнакомые пути пропускаются.
pub fn adopt_game_choice(paths: &Paths, game_dir: &Path) -> Result<Option<WardrobeChange>> {
    let file = config_dir(game_dir).join("skin.json");
    let Ok(text) = std::fs::read_to_string(&file) else {
        return Ok(None);
    };
    let Ok(cfg) = serde_json::from_str::<SkinConfig>(&text) else {
        return Ok(None);
    };
    let mut changed = false;

    let mut lib = load(paths, None, 0)?;
    if let Some(id) = library_id(&cfg.cached_texture_path, &[paths.skins_dir()]) {
        if let Ok(i) = lib.find(&id) {
            if lib.active_id.as_deref() != Some(id.as_str()) {
                lib.active_id = Some(id.clone());
                changed = true;
            }
            if lib.skins[i].entry.slim != cfg.slim {
                lib.skins[i].entry.slim = cfg.slim;
                changed = true;
            }
        }
    }
    // Маскота переносим, только если поле есть: старый мод пишет skin.json без него.
    let has_mascot = serde_json::from_str::<serde_json::Value>(&text)
        .map(|v| v.get("mascot").is_some())
        .unwrap_or(false);
    if has_mascot && lib.mascot != cfg.mascot {
        lib.mascot = cfg.mascot;
        changed = true;
    }
    if changed {
        lib.save(paths)?;
    }

    let current = capes::load(paths).public().active_id;
    let wanted = if cfg.cape_path.trim().is_empty() {
        Some(None)
    } else {
        library_id(&cfg.cape_path, &[paths.capes_dir(), config_dir(game_dir).join("capes")]).map(Some)
    };
    if let Some(wanted) = wanted {
        if wanted != current {
            let mut caps = capes::load(paths);
            if capes::set_active(paths, &mut caps, wanted.as_deref()).is_ok() {
                changed = true;
            }
        }
    }

    if !changed {
        return Ok(None);
    }
    Ok(Some(WardrobeChange {
        skins: load(paths, None, 0)?.public(),
        capes: capes::load(paths).public(),
    }))
}

/// Перед запуском: для скина по нику обновляет текстуру из Mojang (сбой не мешает запуску).
pub async fn refresh_for_launch(client: &reqwest::Client, paths: &Paths) -> Result<Option<String>> {
    let mut lib = load(paths, None, 0)?;
    let Some(entry) = lib.active_entry().cloned() else {
        return Ok(None);
    };
    let (SkinSource::Mojang, Some(nick)) = (entry.source, entry.nick.clone()) else {
        return Ok(None);
    };
    match fetch_mojang(client, &nick).await {
        Ok((png, slim)) => {
            let i = lib.find(&entry.id).map_err(anyhow::Error::from)?;
            net::write_atomic(&texture_path(paths, &entry.id).expect("stored id"), &png)?;
            if lib.skins[i].entry.slim != slim {
                lib.skins[i].entry.slim = slim;
                lib.save(paths)?;
            }
            Ok(None)
        }
        Err(e) => {
            let cached = texture_path(paths, &entry.id).map(|p| p.is_file()).unwrap_or(false);
            Ok(Some(if cached {
                format!("Скин не обновлён, используется сохранённый: {e:#}")
            } else {
                format!("Скин не загружен: {e:#}")
            }))
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn png_of(w: u32, h: u32, f: impl Fn(u32, u32) -> Rgba<u8>) -> Vec<u8> {
        let mut img = RgbaImage::new(w, h);
        for y in 0..h {
            for x in 0..w {
                img.put_pixel(x, y, f(x, y));
            }
        }
        encode_png(&img).unwrap()
    }

    fn setup() -> (TempDir, Paths) {
        let d = TempDir::new("skins");
        let p = Paths::new(d.path().to_path_buf());
        (d, p)
    }

    #[test]
    fn builtin_skin_asset_is_valid() {
        assert_eq!(png_size(BUILTIN_PNG), Some((64, 64)));
        assert!(normalize_skin(BUILTIN_PNG).is_ok());
    }

    #[test]
    fn skin_json_format_roundtrip() {
        let c = SkinConfig {
            mode: SkinMode::Mojang,
            nick: "Notch".into(),
            file_path: String::new(),
            slim: false,
            cached_texture_path: "C:\\data\\skins\\ab12cd34.png".into(),
            cape_path: "C:\\data\\capes\\crescent.png".into(),
            mascot: Mascot::Sputnik,
        };
        let text = serde_json::to_string(&c).unwrap();
        let v: serde_json::Value = serde_json::from_str(&text).unwrap();
        assert_eq!(v["mode"], "mojang");
        assert_eq!(v["nick"], "Notch");
        assert_eq!(v["filePath"], "");
        assert_eq!(v["slim"], false);
        assert_eq!(v["cachedTexturePath"], "C:\\data\\skins\\ab12cd34.png");
        assert_eq!(v["capePath"], "C:\\data\\capes\\crescent.png");
        assert_eq!(v["mascot"], "sputnik");
        assert_eq!(v.as_object().unwrap().len(), 7);
        assert_eq!(serde_json::from_str::<SkinConfig>(&text).unwrap(), c);
    }

    #[test]
    fn library_first_run_has_active_builtin() {
        let (_d, paths) = setup();
        let lib = load(&paths, None, 1).unwrap();
        let public = lib.public();
        assert_eq!(public.skins.len(), 1);
        assert_eq!(public.active_id.as_deref(), Some("phase-default"));
        assert_eq!(public.skins[0].source, SkinSource::Builtin);
        assert!(paths.skins_dir().join("phase-default.png").is_file());
        let v = serde_json::to_value(&public).unwrap();
        assert_eq!(v["activeId"], "phase-default");
        assert_eq!(v["skins"][0]["source"], "builtin");
        assert!(v["skins"][0]["nick"].is_null());
        assert!(v["skins"][0].get("sourcePath").is_none());
    }

    #[test]
    fn nick_skins_are_deduplicated_and_activated() {
        let (_d, paths) = setup();
        let mut lib = load(&paths, None, 0).unwrap();
        let png = png_of(64, 64, |_, _| Rgba([1, 2, 3, 255]));
        add_nick(&paths, &mut lib, "Notch", &png, false, 5).unwrap();
        add_nick(&paths, &mut lib, "notch", &png, true, 6).unwrap();
        let pub_ = lib.public();
        assert_eq!(pub_.skins.len(), 2);
        let notch = pub_.skins.iter().find(|s| s.source == SkinSource::Mojang).unwrap();
        assert!(notch.slim);
        assert_eq!(pub_.active_id.as_deref(), Some(notch.id.as_str()));
        assert!(paths::is_safe_id(&notch.id));
        // skin.json по нику
        let cfg = config_for(&paths, &lib, "");
        assert_eq!(cfg.mode, SkinMode::Mojang);
        assert_eq!(cfg.nick, "Notch");
        assert!(cfg.slim);
        assert!(cfg.cached_texture_path.ends_with(&format!("{}.png", notch.id)));
        // переживает перезагрузку
        let again = load(&paths, None, 0).unwrap();
        assert_eq!(again.public(), pub_);
    }

    #[test]
    fn import_validates_and_names_from_file() {
        let (d, paths) = setup();
        let mut lib = load(&paths, None, 0).unwrap();
        let good = d.path().join("my skin.png");
        std::fs::write(&good, png_of(64, 64, |_, _| Rgba([9, 9, 9, 255]))).unwrap();
        import_file(&paths, &mut lib, good.to_str().unwrap(), true, 3).unwrap();
        let active = lib.active_entry().unwrap().clone();
        assert_eq!(active.name, "my skin");
        assert_eq!(active.source, SkinSource::File);
        assert!(active.slim);
        let cfg = config_for(&paths, &lib, "cape.png");
        assert_eq!(cfg.mode, SkinMode::File);
        assert_eq!(cfg.file_path, good.to_string_lossy());
        assert_eq!(cfg.cape_path, "cape.png");

        let bad = d.path().join("bad.png");
        std::fs::write(&bad, png_of(100, 100, |_, _| Rgba([0, 0, 0, 255]))).unwrap();
        let e = import_file(&paths, &mut lib, bad.to_str().unwrap(), false, 3).unwrap_err();
        assert_eq!(e.code, ErrorCode::InvalidImage);
        std::fs::write(&bad, b"not a png").unwrap();
        assert_eq!(import_file(&paths, &mut lib, bad.to_str().unwrap(), false, 3).unwrap_err().code, ErrorCode::InvalidImage);
        let missing = d.path().join("nope.png");
        assert_eq!(import_file(&paths, &mut lib, missing.to_str().unwrap(), false, 3).unwrap_err().code, ErrorCode::InvalidImage);
        assert_eq!(lib.public().skins.len(), 2);
    }

    #[test]
    fn delete_rename_and_model() {
        let (d, paths) = setup();
        let mut lib = load(&paths, None, 0).unwrap();
        let f = d.path().join("a.png");
        std::fs::write(&f, png_of(64, 64, |_, _| Rgba([1, 1, 1, 255]))).unwrap();
        import_file(&paths, &mut lib, f.to_str().unwrap(), false, 1).unwrap();
        let id = lib.active_entry().unwrap().id.clone();
        rename(&paths, &mut lib, &id, "  Новое имя ").unwrap();
        assert_eq!(lib.active_entry().unwrap().name, "Новое имя");
        assert_eq!(rename(&paths, &mut lib, &id, "   ").unwrap_err().code, ErrorCode::InvalidInput);
        assert_eq!(rename(&paths, &mut lib, &id, &"я".repeat(33)).unwrap_err().code, ErrorCode::InvalidInput);
        set_model(&paths, &mut lib, &id, true).unwrap();
        assert!(lib.active_entry().unwrap().slim);
        assert!(texture(&paths, &lib, &id).unwrap().starts_with("data:image/png;base64,"));
        assert_eq!(delete(&paths, &mut lib, BUILTIN_ID).unwrap_err().code, ErrorCode::InvalidInput);
        delete(&paths, &mut lib, &id).unwrap();
        assert_eq!(lib.active_id.as_deref(), Some(BUILTIN_ID));
        assert!(!paths.skins_dir().join(format!("{id}.png")).exists());
        assert_eq!(delete(&paths, &mut lib, &id).unwrap_err().code, ErrorCode::NotFound);
        assert_eq!(texture(&paths, &lib, "../x").unwrap_err().code, ErrorCode::NotFound);
    }

    #[test]
    fn converts_legacy_64x32_like_vanilla() {
        let src = png_of(64, 32, |x, y| match (x, y) {
            (4, 16) => Rgba([255, 0, 0, 255]),
            (0, 20) => Rgba([0, 255, 0, 255]),
            (44, 16) => Rgba([0, 0, 255, 255]),
            (52, 31) => Rgba([7, 7, 7, 255]),
            _ => Rgba([0, 0, 0, 0]),
        });
        let out = normalize_skin(&src).unwrap();
        assert_eq!(png_size(&out), Some((64, 64)));
        let img = decode_png(&out).unwrap();
        // верх правой ноги → левая нога, с зеркалом по X
        assert_eq!(*img.get_pixel(23, 48), Rgba([255, 0, 0, 255]));
        assert_eq!(*img.get_pixel(27, 52), Rgba([0, 255, 0, 255]));
        // правая рука → левая
        assert_eq!(*img.get_pixel(39, 48), Rgba([0, 0, 255, 255]));
        assert_eq!(*img.get_pixel(47, 63), Rgba([7, 7, 7, 255]));
        // оригинальная часть сохранена, нижняя часть без копий прозрачна
        assert_eq!(*img.get_pixel(4, 16), Rgba([255, 0, 0, 255]));
        assert_eq!(img.get_pixel(60, 60).0[3], 0);
        // 64×64 проходит без изменений
        let same = png_of(64, 64, |_, _| Rgba([5, 5, 5, 128]));
        assert_eq!(normalize_skin(&same).unwrap(), same);
    }

    #[test]
    fn migrates_legacy_file_skin() {
        let (d, paths) = setup();
        let f = d.path().join("old.png");
        std::fs::write(&f, png_of(64, 32, |_, _| Rgba([3, 3, 3, 255]))).unwrap();
        let legacy = LegacySkin::File { path: f.to_string_lossy().to_string(), slim: true };
        let lib = load(&paths, Some(&legacy), 9).unwrap();
        let active = lib.active_entry().unwrap();
        assert_eq!(active.source, SkinSource::File);
        assert_eq!(active.name, "old");
        assert!(active.slim);
        let saved = std::fs::read(texture_path(&paths, &active.id).unwrap()).unwrap();
        assert_eq!(png_size(&saved), Some((64, 64)));
        // повторная загрузка не мигрирует заново
        assert_eq!(load(&paths, Some(&legacy), 10).unwrap().public().skins.len(), 2);
    }

    #[test]
    fn textures_payload() {
        let json = r#"{"textures":{"SKIN":{"url":"http://textures.minecraft.net/texture/abc","metadata":{"model":"slim"}}}}"#;
        let b64 = base64::engine::general_purpose::STANDARD.encode(json);
        let (url, slim) = parse_textures(&b64).unwrap();
        assert_eq!(url, "https://textures.minecraft.net/texture/abc");
        assert!(slim);
        let bad = base64::engine::general_purpose::STANDARD
            .encode(r#"{"textures":{"SKIN":{"url":"https://evil.example/x"}}}"#);
        assert!(parse_textures(&bad).is_err());
        let none = base64::engine::general_purpose::STANDARD.encode(r#"{"textures":{}}"#);
        let e = ApiError::from(parse_textures(&none).unwrap_err());
        assert_eq!(e.code, ErrorCode::NickNotFound);
    }

    #[test]
    fn png_header() {
        let mut png = b"\x89PNG\r\n\x1a\n\0\0\0\x0dIHDR".to_vec();
        png.extend_from_slice(&64u32.to_be_bytes());
        png.extend_from_slice(&32u32.to_be_bytes());
        assert_eq!(png_size(&png), Some((64, 32)));
        assert_eq!(png_size(b"not a png"), None);
        assert!(normalize_skin(b"not a png").is_err());
    }
    #[test]
    fn adopts_wardrobe_choice_made_in_game() {
        let (d, paths) = setup();
        let mut lib = load(&paths, None, 0).unwrap();
        let png = png_of(64, 64, |_, _| Rgba([1, 2, 3, 255]));
        add_nick(&paths, &mut lib, "Notch", &png, false, 5).unwrap();
        let notch = lib.active_entry().unwrap().id.clone();
        set_active(&paths, &mut lib, BUILTIN_ID).unwrap();
        let game = d.path().join("game");

        // нет skin.json — ничего не меняется
        assert_eq!(adopt_game_choice(&paths, &game).unwrap(), None);

        // игра выбрала скин по нику, Slim и встроенный плащ из своей папки
        let cape = config_dir(&game).join("capes").join("crescent.png");
        let cfg = SkinConfig {
            mode: SkinMode::Mojang,
            nick: "Notch".into(),
            file_path: String::new(),
            slim: true,
            cached_texture_path: texture_path(&paths, &notch).unwrap().to_string_lossy().to_string(),
            cape_path: cape.to_string_lossy().to_string(),
            mascot: Mascot::None,
        };
        std::fs::create_dir_all(cape.parent().unwrap()).unwrap();
        write_config(&game, &cfg).unwrap();
        let change = adopt_game_choice(&paths, &game).unwrap().unwrap();
        assert_eq!(change.skins.active_id.as_deref(), Some(notch.as_str()));
        assert!(change.skins.skins.iter().find(|s| s.id == notch).unwrap().slim);
        assert_eq!(change.capes.active_id.as_deref(), Some("crescent"));
        // повторно — без изменений
        assert_eq!(adopt_game_choice(&paths, &game).unwrap(), None);

        // чужая папка игнорируется, пустой плащ снимает плащ
        let mut other = cfg.clone();
        other.cached_texture_path = d.path().join("elsewhere").join(format!("{BUILTIN_ID}.png")).to_string_lossy().to_string();
        other.cape_path = String::new();
        write_config(&game, &other).unwrap();
        let change = adopt_game_choice(&paths, &game).unwrap().unwrap();
        assert_eq!(change.skins.active_id.as_deref(), Some(notch.as_str()));
        assert_eq!(change.capes.active_id, None);
    }

    #[test]
    fn mascot_is_stored_written_and_adopted() {
        let (d, paths) = setup();
        let game = d.path().join("game");
        let mut lib = load(&paths, None, 0).unwrap();
        assert_eq!(lib.public().mascot, Mascot::None);

        set_mascot(&paths, &mut lib, Mascot::Ember).unwrap();
        let lib = load(&paths, None, 0).unwrap();
        assert_eq!(lib.public().mascot, Mascot::Ember);
        let v = serde_json::to_value(lib.public()).unwrap();
        assert_eq!(v["mascot"].as_str(), Some("ember"));

        // skin.json получает поле mascot
        sync_skin_json(&paths, &game).unwrap();
        let text = std::fs::read_to_string(config_dir(&game).join("skin.json")).unwrap();
        let json: serde_json::Value = serde_json::from_str(&text).unwrap();
        assert_eq!(json["mascot"].as_str(), Some("ember"));

        // старый файл без поля и незнакомое значение читаются как none
        let base = r#"{"mode":"file","nick":"","filePath":"","slim":false,"cachedTexturePath":"","capePath":""}"#;
        assert_eq!(serde_json::from_str::<SkinConfig>(base).unwrap().mascot, Mascot::None);
        let odd = base.replace('}', r#","mascot":"dragon"}"#);
        assert_eq!(serde_json::from_str::<SkinConfig>(&odd).unwrap().mascot, Mascot::None);
        for (raw, m) in [("none", Mascot::None), ("sputnik", Mascot::Sputnik), ("ember", Mascot::Ember), ("ice", Mascot::Ice)] {
            assert_eq!(serde_json::from_str::<Mascot>(&format!("\"{raw}\"")).unwrap(), m);
        }

        // файл без поля (старый мод) не сбрасывает выбор лаунчера
        std::fs::write(config_dir(&game).join("skin.json"), base).unwrap();
        let _ = adopt_game_choice(&paths, &game).unwrap();
        assert_eq!(load(&paths, None, 0).unwrap().public().mascot, Mascot::Ember);

        // выбор из игрового гардероба переносится
        let mut cfg = config_for(&paths, &load(&paths, None, 0).unwrap(), "");
        cfg.mascot = Mascot::Ice;
        write_config(&game, &cfg).unwrap();
        let change = adopt_game_choice(&paths, &game).unwrap().unwrap();
        assert_eq!(change.skins.mascot, Mascot::Ice);
        assert_eq!(adopt_game_choice(&paths, &game).unwrap(), None);
    }
}
