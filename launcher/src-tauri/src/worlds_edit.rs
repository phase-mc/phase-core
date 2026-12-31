//! Действия с миром профиля: копия в профиль, новое имя, файл .zip, корзина.
//!
//! Всё — над закрытым миром. Вызывать под `backups::begin()`, когда профиль не в игре.

use crate::backups::{self, world_dir};
use crate::bring::{self, lock_world};
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::paths::safe_subdir;
use crate::{nbt, net, util, worlds};
use std::io::Write;
use std::path::{Path, PathBuf};

const MAX_NAME: usize = 64;
/// Код комнаты Phase LAN прежнего мира: у копии он был бы чужим.
const ROOM: &str = "phase/room.json";

fn existing(game_dir: &Path, world: &str) -> ApiResult<PathBuf> {
    world_dir(game_dir, world)?
        .filter(|d| d.join("level.dat").is_file())
        .ok_or_else(|| ApiError::not_found("Мир не найден"))
}

/// Файлы мира для копии: без замка игры и кода комнаты.
fn files_of(dir: &Path) -> ApiResult<Vec<backups::Entry>> {
    let mut files = Vec::new();
    backups::walk(dir, "", &mut files)?;
    files.retain(|f| !f.name.eq_ignore_ascii_case(ROOM));
    Ok(files)
}

fn check_name(name: &str) -> ApiResult<String> {
    let name = name.trim();
    if name.is_empty() || name.chars().count() > MAX_NAME || name.chars().any(char::is_control) {
        return Err(ApiError::invalid_input("Недопустимое имя мира"));
    }
    Ok(name.to_string())
}

/// Пишет имя в `level.dat` папки мира; остальное в файле остаётся байт в байт.
fn write_name(dir: &Path, name: &str) -> ApiResult<()> {
    let path = dir.join("level.dat");
    let unreadable = |e: anyhow::Error| ApiError::new(ErrorCode::Io, format!("Файл мира не читается, он оставлен как есть: {e}"));
    let data = nbt::read_raw(&path).map_err(unreadable)?;
    let at = nbt::raw_string(&data, &["Data", "LevelName"])
        .and_then(|at| at.ok_or_else(|| anyhow::anyhow!("нет имени мира")))
        .map_err(unreadable)?;
    let mut text = Vec::new();
    nbt::write_string(&mut text, name);
    let mut gz = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::default());
    for part in [&data[..at.start], &text, &data[at.end..]] {
        gz.write_all(part)?;
    }
    let packed = gz.finish()?;
    // Прежде чем заменить файл мира, убеждаемся, что игра прочтёт новый.
    let read = nbt::parse(&packed).ok().and_then(|root| worlds::parse_level(&root));
    if read.is_none_or(|(n, ..)| n != name) {
        return Err(ApiError::new(ErrorCode::Io, "Не удалось записать имя мира"));
    }
    Ok(net::write_atomic(&path, &packed)?)
}

pub fn rename(game_dir: &Path, world: &str, name: &str) -> ApiResult<()> {
    let name = check_name(name)?;
    let dir = existing(game_dir, world)?;
    let _lock = lock_world(&dir)?;
    write_name(&dir, &name)
}

/// «Имя (2)» и дальше: первое, которого нет среди миров профиля.
fn free_title(game_dir: &Path, name: &str) -> String {
    let taken: Vec<String> = worlds::list_worlds(game_dir).into_iter().map(|w| w.name).collect();
    // «Дом (2)» копируется в «Дом (3)», а не в «Дом (2) (2)».
    let base = name
        .strip_suffix(')')
        .and_then(|n| n.rsplit_once(" ("))
        .filter(|(b, n)| !b.is_empty() && !n.is_empty() && n.len() < 4 && n.bytes().all(|b| b.is_ascii_digit()))
        .map_or(name, |(b, _)| b);
    let base: String = base.chars().take(MAX_NAME - 6).collect();
    (2..).map(|n| format!("{base} ({n})")).find(|t| !taken.contains(t)).unwrap_or(base)
}

/// Копирует мир в профиль `to` (можно в тот же) и возвращает папку копии. Исходный мир только читается.
pub fn copy(from: &Path, world: &str, to: &Path, progress: &mut dyn FnMut(u64, u64)) -> ApiResult<String> {
    let dir = existing(from, world)?;
    let _lock = lock_world(&dir)?;
    let files = files_of(&dir)?;
    // Два мира с одним именем в одном списке не различить.
    let title = worlds::list_worlds(from)
        .into_iter()
        .find(|w| w.folder == world)
        .map(|w| w.name)
        .filter(|n| worlds::list_worlds(to).iter().any(|w| w.name == *n))
        .map(|n| free_title(to, &n));

    let total: u64 = files.iter().map(|f| f.len).sum();
    let saves = safe_subdir(to, &["saves"], true)?.ok_or_else(|| ApiError::not_found("Папка миров не найдена"))?;
    bring::clear_leftovers(&saves);
    bring::check_space(total, bring::free_space(&saves))?;
    let mut done = 0;
    bring::place(&saves, &files, world, 0, &mut |n| {
        done += n;
        progress(done.min(total), total);
    }, |copy| title.as_deref().map_or(Ok(()), |t| write_name(copy, t)))
}

/// Мир одним архивом: внутри папка мира, как у игры. Распакованный в `saves` — уже мир.
pub fn export(game_dir: &Path, world: &str, target: &Path, progress: &mut dyn FnMut(u64, u64)) -> ApiResult<()> {
    let zip = target.extension().is_some_and(|e| e.eq_ignore_ascii_case("zip"));
    if !target.is_absolute() || !zip || !target.parent().is_some_and(Path::is_dir) {
        return Err(ApiError::invalid_input("Выбери, куда сохранить файл .zip"));
    }
    let dir = existing(game_dir, world)?;
    // Архив внутри самого мира попал бы сам в себя.
    let inside = |p: &Path| Some(p.canonicalize().ok()?.starts_with(dir.canonicalize().ok()?));
    if target.parent().and_then(inside) != Some(false) {
        return Err(ApiError::invalid_input("Выбери папку вне этого мира"));
    }
    let _lock = lock_world(&dir)?;
    // Папку выбирал игрок: чужие файлы в ней не трогаем, поэтому имя берём свободное.
    let part = (0..100)
        .map(|n| target.with_file_name(format!(".phase-export-{}-{n}.part", util::now_ms())))
        .find(|p| p.symlink_metadata().is_err())
        .ok_or_else(|| ApiError::new(ErrorCode::Io, "В этой папке не получилось создать файл"))?;
    let made = files_of(&dir)
        .map_err(anyhow::Error::from)
        .and_then(|files| backups::write_zip(&files, &format!("{world}/"), &part, progress))
        // Заменить прежний архив игрок согласился в окне «Сохранить как».
        .and_then(|()| Ok(std::fs::rename(&part, target)?));
    if let Err(e) = made {
        let _ = std::fs::remove_file(&part);
        return Err(e.context("Не удалось сохранить мир").into());
    }
    Ok(())
}

/// Мир уходит в корзину целиком, его копии остаются: вернуть можно и оттуда, и отсюда.
pub fn delete(game_dir: &Path, world: &str, recycle: impl FnOnce(&Path) -> ApiResult<()>) -> ApiResult<()> {
    let dir = existing(game_dir, world)?;
    // Свой замок мешал бы оболочке, поэтому здесь только проверка.
    if backups::in_use(&dir) {
        return Err(ApiError::new(ErrorCode::GameRunning, "Мир открыт в игре. Закрой его и повтори"));
    }
    recycle(&dir)?;
    if dir.symlink_metadata().is_ok() {
        return Err(ApiError::new(ErrorCode::Io, "Мир не удалён"));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::nbt::tests::{named, s};
    use crate::util::TempDir;
    use std::io::Read;

    fn level(name: &str) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 10, "Data");
        named(&mut b, 3, "GameType");
        b.extend(1i32.to_be_bytes());
        named(&mut b, 8, "LevelName");
        s(&mut b, name);
        named(&mut b, 4, "LastPlayed");
        b.extend(5i64.to_be_bytes());
        b.extend([0, 0]);
        b
    }

    fn put(game: &Path, folder: &str, name: &str) -> PathBuf {
        let dir = game.join("saves").join(folder);
        std::fs::create_dir_all(dir.join("region")).unwrap();
        std::fs::create_dir_all(dir.join("phase")).unwrap();
        std::fs::write(dir.join("level.dat"), level(name)).unwrap();
        std::fs::write(dir.join("region/r.0.0.mca"), vec![7u8; 5000]).unwrap();
        std::fs::write(dir.join(ROOM), b"{}").unwrap();
        std::fs::write(dir.join("session.lock"), "☃").unwrap();
        dir
    }

    fn titles(game: &Path) -> Vec<(String, String)> {
        let mut v: Vec<_> = worlds::list_worlds(game).into_iter().map(|w| (w.folder, w.name)).collect();
        v.sort();
        v
    }

    fn pairs(list: &[(&str, &str)]) -> Vec<(String, String)> {
        list.iter().map(|(a, b)| (a.to_string(), b.to_string())).collect()
    }

    #[test]
    fn renames_and_keeps_the_rest() {
        let d = TempDir::new("world-name");
        let dir = put(d.path(), "home", "Дом");
        rename(d.path(), "home", "  Дом у реки 🏠 ").unwrap();
        assert_eq!(titles(d.path()), pairs(&[("home", "Дом у реки 🏠")]));
        assert_eq!(nbt::read_raw(&dir.join("level.dat")).unwrap().len(), level("Дом").len() + "у реки 🏠".len() + 1 + 2);
        for bad in ["", "  ", "a\nb"] {
            assert_eq!(rename(d.path(), "home", bad).unwrap_err().code, ErrorCode::InvalidInput);
        }
        assert_eq!(rename(d.path(), "nope", "x").unwrap_err().code, ErrorCode::NotFound);
        assert!(rename(d.path(), "../home", "x").is_err());
        std::fs::write(dir.join("level.dat"), b"garbage").unwrap();
        assert!(rename(d.path(), "home", "x").is_err());
        assert_eq!(std::fs::read(dir.join("level.dat")).unwrap(), b"garbage");
    }

    #[test]
    fn copies_inside_a_profile_under_a_new_name() {
        let d = TempDir::new("world-dup");
        put(d.path(), "home", "Дом");
        let mut last = (0, 0);
        assert_eq!(copy(d.path(), "home", d.path(), &mut |a, b| last = (a, b)).unwrap(), "home (2)");
        assert!(last.0 == last.1 && last.1 > 5000);
        assert_eq!(copy(d.path(), "home (2)", d.path(), &mut |_, _| {}).unwrap(), "home (2) (2)");
        assert_eq!(titles(d.path()), pairs(&[("home", "Дом"), ("home (2)", "Дом (2)"), ("home (2) (2)", "Дом (3)")]));
        let made = d.path().join("saves/home (2)");
        assert_eq!(std::fs::read(made.join("region/r.0.0.mca")).unwrap(), vec![7u8; 5000]);
        assert!(!made.join(ROOM).exists() && !made.join("session.lock").exists());
        assert!(d.path().join("saves/home").join(ROOM).exists());
    }

    #[test]
    fn copies_to_another_profile_with_its_own_name() {
        let (a, b) = (TempDir::new("world-from"), TempDir::new("world-to"));
        put(a.path(), "home", "Дом");
        assert_eq!(copy(a.path(), "home", b.path(), &mut |_, _| {}).unwrap(), "home");
        assert_eq!(titles(b.path()), pairs(&[("home", "Дом")]));
        assert_eq!(copy(a.path(), "home", b.path(), &mut |_, _| {}).unwrap(), "home (2)");
        assert_eq!(titles(b.path()), pairs(&[("home", "Дом"), ("home (2)", "Дом (2)")]));
        assert_eq!(std::fs::read_dir(b.path().join("saves")).unwrap().count(), 2);
    }

    #[test]
    fn an_open_world_is_not_touched() {
        let d = TempDir::new("world-open");
        let dir = put(d.path(), "home", "Дом");
        let held = std::fs::File::options().write(true).open(dir.join("session.lock")).unwrap();
        held.lock().unwrap();
        let running = |r: ApiResult<()>| assert_eq!(r.unwrap_err().code, ErrorCode::GameRunning);
        running(rename(d.path(), "home", "x"));
        running(copy(d.path(), "home", d.path(), &mut |_, _| {}).map(|_| ()));
        running(export(d.path(), "home", &d.path().join("w.zip"), &mut |_, _| {}));
        running(delete(d.path(), "home", |_| panic!("удаление открытого мира")));
        assert_eq!(titles(d.path()).len(), 1);
    }

    #[test]
    fn exports_a_zip_with_the_folder_inside() {
        let d = TempDir::new("world-zip");
        put(d.path(), "home", "Дом");
        let target = d.path().join("Дом.zip");
        std::fs::write(&target, b"old").unwrap();
        std::fs::write(d.path().join("Дом.zip.part"), b"mine").unwrap();
        export(d.path(), "home", &target, &mut |_, _| {}).unwrap();
        let mut zip = zip::ZipArchive::new(std::fs::File::open(&target).unwrap()).unwrap();
        let mut names: Vec<String> = zip.file_names().map(|n| n.unwrap().into_owned()).collect();
        names.sort();
        assert_eq!(names, ["home/level.dat", "home/region/r.0.0.mca"]);
        let mut data = Vec::new();
        zip.by_name("home/region/r.0.0.mca").unwrap().read_to_end(&mut data).unwrap();
        assert_eq!(data.len(), 5000);
        assert_eq!(std::fs::read(d.path().join("Дом.zip.part")).unwrap(), b"mine");
        let left = |e: std::fs::DirEntry| e.file_name().to_string_lossy().starts_with(".phase-export-");
        assert!(!std::fs::read_dir(d.path()).unwrap().flatten().any(left));
        for bad in [PathBuf::from("w.zip"), d.path().join("w.rar"), d.path().join("no/w.zip"), d.path().join("saves/home/region/w.zip")] {
            assert_eq!(export(d.path(), "home", &bad, &mut |_, _| {}).unwrap_err().code, ErrorCode::InvalidInput);
        }
    }

    #[test]
    fn deletes_through_the_bin_and_checks_it() {
        let d = TempDir::new("world-del");
        let dir = put(d.path(), "home", "Дом");
        assert!(delete(d.path(), "home", |_| Ok(())).is_err());
        assert!(dir.exists());
        delete(d.path(), "home", |p| Ok(std::fs::rename(p, d.path().join("bin"))?)).unwrap();
        assert!(!dir.exists());
        assert_eq!(delete(d.path(), "home", |_| Ok(())).unwrap_err().code, ErrorCode::NotFound);
    }
}
