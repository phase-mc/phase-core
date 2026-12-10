//! Свои звуки удара и победы: `<gameDir>/config/phase-core/sounds/{hit,kill}/*.ogg`.

use crate::configs::reason;
use crate::error::{ApiError, ApiResult};
use crate::net;
use crate::paths::{self, config_dir};
use serde::{Deserialize, Serialize};
use std::io::Read;
use std::path::{Path, PathBuf};

pub const MAX_BYTES: u64 = 1024 * 1024;
pub const MAX_FILES: usize = 32;
const MAX_STEM: usize = 64;

#[derive(Deserialize, Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum SoundKind {
    Hit,
    Kill,
}

impl SoundKind {
    fn folder(self) -> &'static str {
        match self {
            Self::Hit => "hit",
            Self::Kill => "kill",
        }
    }
}

#[derive(Serialize, Debug, Clone, PartialEq)]
pub struct SoundFile {
    pub name: String,
    pub bytes: u64,
}

#[derive(Serialize, Debug, Clone, PartialEq, Default)]
pub struct ProfileSounds {
    pub hit: Vec<SoundFile>,
    pub kill: Vec<SoundFile>,
}

const RESERVED: [&str; 4] = ["con", "prn", "aux", "nul"];

/// Имя по контракту: `[A-Za-z0-9 _.-]{1,64}.ogg`; плюс без точки или пробела в начале и в конце
/// основы, без `..` и без зарезервированных имён Windows.
pub fn valid_name(name: &str) -> bool {
    let Some(stem) = name.strip_suffix(".ogg") else {
        return false;
    };
    let lower = stem.to_ascii_lowercase();
    let device = RESERVED.contains(&lower.as_str())
        || ((lower.starts_with("com") || lower.starts_with("lpt"))
            && lower.len() == 4
            && lower.as_bytes()[3].is_ascii_digit());
    (1..=MAX_STEM).contains(&stem.len())
        && stem.bytes().all(|b| b.is_ascii_alphanumeric() || b" _.-".contains(&b))
        && !stem.starts_with(['.', ' '])
        && !stem.ends_with(['.', ' '])
        && !stem.contains("..")
        && !device
}

/// Имя для копии из имени исходного файла: кириллица транслитом, прочее → `_`.
pub fn sanitize_name(source: &str) -> String {
    let stem = source
        .strip_suffix(".ogg")
        .or_else(|| source.strip_suffix(".OGG"))
        .unwrap_or(source);
    let mut out = String::new();
    for c in stem.chars() {
        if c.is_ascii_alphanumeric() || " _.-".contains(c) {
            out.push(c);
        } else if let Some(t) = c.to_lowercase().next().and_then(paths::translit) {
            out.push_str(t);
        } else {
            out.push('_');
        }
    }
    while out.contains("..") {
        out = out.replace("..", ".");
    }
    let cut: String = out.chars().take(MAX_STEM).collect();
    let trimmed = cut.trim_matches(['.', ' ']);
    let name = format!("{}.ogg", if trimmed.is_empty() { "sound" } else { trimmed });
    if valid_name(&name) {
        name
    } else {
        format!("sound-{}.ogg", trimmed.len())
    }
}

/// Ogg Vorbis: сигнатура страницы `OggS` и пакет идентификации `\x01vorbis` в первой странице.
pub fn is_ogg_vorbis(data: &[u8]) -> Result<(), &'static str> {
    if data.len() < 27 || &data[..4] != b"OggS" {
        return Err("not_ogg");
    }
    let start = 27 + data[26] as usize;
    if data.get(start..start + 7) != Some(b"\x01vorbis".as_slice()) {
        return Err("not_vorbis");
    }
    Ok(())
}

fn dir_of(game_dir: &Path, kind: SoundKind, create: bool) -> ApiResult<Option<PathBuf>> {
    paths::safe_subdir(&config_dir(game_dir), &["sounds", kind.folder()], create)
        .or_else(|e| if create { Err(e) } else { Ok(None) })
        .map_err(Into::into)
}

/// Создаёт `sounds/hit` и `sounds/kill` (перед запуском и для «Открыть папку»).
pub fn ensure_dirs(game_dir: &Path) -> ApiResult<PathBuf> {
    dir_of(game_dir, SoundKind::Hit, true)?;
    dir_of(game_dir, SoundKind::Kill, true)?;
    Ok(config_dir(game_dir).join("sounds"))
}

fn list_dir(dir: Option<&Path>) -> Vec<SoundFile> {
    let Some(entries) = dir.and_then(|d| std::fs::read_dir(d).ok()) else {
        return Vec::new();
    };
    let mut out: Vec<SoundFile> = entries
        .flatten()
        .filter_map(|e| {
            let name = e.file_name().to_str()?.to_string();
            if !valid_name(&name) {
                return None;
            }
            let bytes = paths::regular_file_len(&e.path())?;
            Some(SoundFile { name, bytes })
        })
        .collect();
    out.sort_by_key(|s| s.name.to_lowercase());
    out
}

pub fn list(game_dir: &Path) -> ProfileSounds {
    let hit = dir_of(game_dir, SoundKind::Hit, false).ok().flatten();
    let kill = dir_of(game_dir, SoundKind::Kill, false).ok().flatten();
    ProfileSounds {
        hit: list_dir(hit.as_deref()),
        kill: list_dir(kill.as_deref()),
    }
}

/// Свободное имя: `name.ogg`, затем `name-2.ogg`…
fn unique_name(dir: &Path, name: &str) -> Option<String> {
    let taken = |n: &str| std::fs::symlink_metadata(dir.join(n)).is_ok();
    if !taken(name) {
        return Some(name.to_string());
    }
    let stem = name.strip_suffix(".ogg")?;
    (2..=MAX_FILES + 2).find_map(|n| {
        let suffix = format!("-{n}");
        let base: String = stem.chars().take(MAX_STEM - suffix.len()).collect();
        let candidate = format!("{}{suffix}.ogg", base.trim_end_matches(['.', ' ']));
        (valid_name(&candidate) && !taken(&candidate)).then_some(candidate)
    })
}

/// Копирует выбранный `.ogg` в папку профиля с проверками; возвращает имя копии.
pub fn add(game_dir: &Path, kind: SoundKind, source: &str) -> ApiResult<String> {
    let src = Path::new(source);
    let meta = std::fs::metadata(src).map_err(|_| reason("unreadable", "Не удалось открыть файл"))?;
    if !meta.is_file() {
        return Err(reason("unreadable", "Это не файл"));
    }
    if meta.len() > MAX_BYTES {
        return Err(reason("too_big", "Звук больше 1 МБ"));
    }
    let mut data = Vec::new();
    std::fs::File::open(src)
        .and_then(|f| f.take(MAX_BYTES + 1).read_to_end(&mut data))
        .map_err(|_| reason("unreadable", "Не удалось прочитать файл"))?;
    if data.len() as u64 > MAX_BYTES {
        return Err(reason("too_big", "Звук больше 1 МБ"));
    }
    if let Err(tag) = is_ogg_vorbis(&data) {
        return Err(reason(tag, "Нужен файл .ogg в формате Vorbis"));
    }
    let file_name = src.file_name().and_then(|n| n.to_str()).unwrap_or("sound.ogg");
    let name = sanitize_name(file_name);
    let dir = dir_of(game_dir, kind, true)?.ok_or_else(|| ApiError::not_found("Папка звуков недоступна"))?;
    if list_dir(Some(&dir)).len() >= MAX_FILES {
        return Err(reason("limit", "В папке уже 32 звука"));
    }
    let name = unique_name(&dir, &name).ok_or_else(|| reason("limit", "Не нашлось свободного имени"))?;
    net::write_atomic(&dir.join(&name), &data)?;
    Ok(name)
}

/// Удаляет звук по имени; только внутри своей папки, отсутствующий — не ошибка.
pub fn remove(game_dir: &Path, kind: SoundKind, name: &str) -> ApiResult<()> {
    if !valid_name(name) {
        return Err(ApiError::invalid_input("Некорректное имя звука"));
    }
    let Some(dir) = dir_of(game_dir, kind, false)? else {
        return Ok(());
    };
    let file = dir.join(name);
    match std::fs::symlink_metadata(&file) {
        Ok(m) if m.file_type().is_file() || m.file_type().is_symlink() => {
            std::fs::remove_file(&file)?;
            Ok(())
        }
        Ok(_) => Err(ApiError::invalid_input("Это не файл звука")),
        Err(_) => Ok(()),
    }
}

#[cfg(test)]
pub fn sample_ogg() -> Vec<u8> {
    let mut v = b"OggS\x00\x02".to_vec();
    v.extend([0u8; 20]);
    v.push(1); // одна запись в таблице сегментов
    v.push(30);
    v.extend(b"\x01vorbis");
    v.extend([0u8; 23]);
    v
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn tag(e: ApiError) -> String {
        e.message.split(':').next().unwrap_or_default().to_string()
    }

    #[test]
    fn names() {
        for ok in ["hit.ogg", "My Hit 2.ogg", "a.b-c_d.ogg", &format!("{}.ogg", "x".repeat(64))] {
            assert!(valid_name(ok), "{ok}");
        }
        for bad in [
            ".ogg", "hit.OGG", "hit.mp3", "hit", "../hit.ogg", "a/b.ogg", "a\\b.ogg", "C:hit.ogg", "..ogg",
            " hit.ogg", "hit .ogg", "hit..x.ogg", "удар.ogg", "con.ogg", "COM1.ogg", "lpt9.ogg",
            &format!("{}.ogg", "x".repeat(65)), "a\nb.ogg",
        ] {
            assert!(!valid_name(bad), "{bad}");
        }
        assert!(valid_name("console.ogg") && valid_name("com.ogg"));
        assert_eq!(sanitize_name("Удар меча.ogg"), "udar mecha.ogg");
        assert_eq!(sanitize_name("hit.OGG"), "hit.ogg");
        assert_eq!(sanitize_name("..\\..\\evil.ogg"), "_._evil.ogg");
        assert_eq!(sanitize_name("...ogg"), "sound.ogg");
        assert_eq!(sanitize_name("😀.ogg"), "_.ogg");
        assert!(valid_name(&sanitize_name(&"я".repeat(100))));
        assert!(valid_name(&sanitize_name("con.ogg")));
    }

    #[test]
    fn ogg_check() {
        assert!(is_ogg_vorbis(&sample_ogg()).is_ok());
        assert_eq!(is_ogg_vorbis(b"RIFF....WAVEfmt "), Err("not_ogg"));
        assert_eq!(is_ogg_vorbis(b"OggS"), Err("not_ogg"));
        let mut opus = sample_ogg();
        opus[28..35].copy_from_slice(b"OpusHea");
        assert_eq!(is_ogg_vorbis(&opus), Err("not_vorbis"));
        let mut short = sample_ogg();
        short.truncate(30);
        assert_eq!(is_ogg_vorbis(&short), Err("not_vorbis"));
    }

    #[test]
    fn add_list_remove() {
        let d = TempDir::new("sounds");
        let game = d.path().join("game");
        let src_dir = d.path().join("src");
        std::fs::create_dir_all(&src_dir).unwrap();
        let ogg = src_dir.join("Удар.ogg");
        std::fs::write(&ogg, sample_ogg()).unwrap();
        let src = ogg.to_str().unwrap();
        assert_eq!(list(&game), ProfileSounds::default());
        assert_eq!(add(&game, SoundKind::Hit, src).unwrap(), "udar.ogg");
        assert_eq!(add(&game, SoundKind::Hit, src).unwrap(), "udar-2.ogg");
        assert_eq!(add(&game, SoundKind::Kill, src).unwrap(), "udar.ogg");
        let l = list(&game);
        assert_eq!(l.hit.iter().map(|s| s.name.as_str()).collect::<Vec<_>>(), ["udar-2.ogg", "udar.ogg"]);
        assert_eq!(l.kill.len(), 1);
        assert_eq!(l.hit[0].bytes, sample_ogg().len() as u64);
        // чужие файлы в папке не показываются
        let hit_dir = config_dir(&game).join("sounds/hit");
        std::fs::write(hit_dir.join("notes.txt"), b"x").unwrap();
        std::fs::create_dir(hit_dir.join("dir.ogg")).unwrap();
        assert_eq!(list(&game).hit.len(), 2);
        // проверки входа
        let wav = src_dir.join("a.ogg");
        std::fs::write(&wav, b"RIFF0000WAVEfmt 00000000000000000000").unwrap();
        assert_eq!(tag(add(&game, SoundKind::Hit, wav.to_str().unwrap()).unwrap_err()), "not_ogg");
        let big = src_dir.join("big.ogg");
        let mut data = sample_ogg();
        data.resize(MAX_BYTES as usize + 1, 0);
        std::fs::write(&big, data).unwrap();
        assert_eq!(tag(add(&game, SoundKind::Hit, big.to_str().unwrap()).unwrap_err()), "too_big");
        assert_eq!(tag(add(&game, SoundKind::Hit, src_dir.to_str().unwrap()).unwrap_err()), "unreadable");
        assert_eq!(tag(add(&game, SoundKind::Hit, "Z:/nope/x.ogg").unwrap_err()), "unreadable");
        // удаление только по допустимому имени
        for bad in ["../udar.ogg", "notes.txt", "", "dir.ogg/../udar.ogg"] {
            assert!(remove(&game, SoundKind::Hit, bad).is_err(), "{bad}");
        }
        assert!(remove(&game, SoundKind::Hit, "dir.ogg").is_err());
        remove(&game, SoundKind::Hit, "udar.ogg").unwrap();
        remove(&game, SoundKind::Hit, "udar.ogg").unwrap();
        assert_eq!(list(&game).hit.len(), 1);
        assert!(src_dir.join("Удар.ogg").exists());
    }

    #[test]
    fn limit_32() {
        let d = TempDir::new("sounds-limit");
        let game = d.path().join("game");
        let dir = ensure_dirs(&game).unwrap().join("kill");
        for i in 0..MAX_FILES {
            std::fs::write(dir.join(format!("s{i}.ogg")), sample_ogg()).unwrap();
        }
        let src = d.path().join("x.ogg");
        std::fs::write(&src, sample_ogg()).unwrap();
        assert_eq!(tag(add(&game, SoundKind::Kill, src.to_str().unwrap()).unwrap_err()), "limit");
        assert!(add(&game, SoundKind::Hit, src.to_str().unwrap()).is_ok());
    }
}
