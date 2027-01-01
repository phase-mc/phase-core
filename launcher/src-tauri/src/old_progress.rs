//! Перенос прогресса прежнего ника в лицензию. Игра хранит игрока в файлах с его UUID:
//! до 1.21.11 это `playerdata`, `advancements` и `stats`, с 26.1 — те же папки внутри `players`.
//! UUID внутри файла игра при чтении заменяет на UUID вошедшего игрока, поэтому хватает копии.

use crate::backups::{self, BackupKind};
use crate::error::ApiResult;
use crate::paths::{regular_file_len, safe_subdir};
use serde::Serialize;
use std::fs::File;
use std::io;
use std::path::{Path, PathBuf};

const PLAYER_FILES: [(&[&str], &str); 6] = [
    (&["playerdata"], "dat"),
    (&["advancements"], "json"),
    (&["stats"], "json"),
    (&["players", "data"], "dat"),
    (&["players", "advancements"], "json"),
    (&["players", "stats"], "json"),
];

#[derive(Serialize, Debug, Clone, Copy, Default, PartialEq)]
pub struct ProgressResult {
    /// Миры, в которые добавлены файлы.
    pub worlds: usize,
    /// Миры, которые пришлось оставить как есть: открыты или не скопировались.
    pub skipped: usize,
}

/// Какие файлы мира скопировать. Уже существующие файлы нового UUID не трогаем.
fn plan(world: &Path, old: &str, new: &str) -> Vec<(PathBuf, PathBuf)> {
    PLAYER_FILES
        .iter()
        .filter_map(|(parts, ext)| {
            let dir = safe_subdir(world, parts, false).ok()??;
            let (from, to) = (dir.join(format!("{old}.{ext}")), dir.join(format!("{new}.{ext}")));
            regular_file_len(&from)?;
            let free = std::fs::symlink_metadata(&to).is_err_and(|e| e.kind() == io::ErrorKind::NotFound);
            free.then_some((from, to))
        })
        .collect()
}

/// Сначала все копии рядом, потом имена: игра не увидит недописанный файл.
fn copy_all(files: &[(PathBuf, PathBuf)]) -> io::Result<()> {
    let part = |to: &Path| to.with_extension("phase-part");
    let copied = files.iter().try_for_each(|(from, to)| {
        // Остаток прошлой попытки убираем, а файл создаём сами: чужую ссылку так не перепишем.
        let _ = std::fs::remove_file(part(to));
        let mut out = File::create_new(part(to))?;
        io::copy(&mut File::open(from)?, &mut out)?;
        out.sync_all()
    });
    let mut named = 0;
    let done = copied.and_then(|()| {
        files.iter().try_for_each(|(_, to)| {
            std::fs::rename(part(to), to)?;
            named += 1;
            Ok(())
        })
    });
    if done.is_err() {
        // Мир остаётся таким, каким был: убираем только то, что сами создали.
        for (i, (_, to)) in files.iter().enumerate() {
            let _ = std::fs::remove_file(if i < named { to.clone() } else { part(to) });
        }
    }
    done
}

/// Вызывать под `backups::begin()`, когда профиль не в игре. Повторный вызов ничего не меняет.
pub fn bring(game_dir: &Path, old: &str, new: &str, now: i64, progress: &mut dyn FnMut(&str, u64, u64)) -> ApiResult<ProgressResult> {
    let mut out = ProgressResult::default();
    let Some(saves) = safe_subdir(game_dir, &["saves"], false)? else {
        return Ok(out);
    };
    for entry in std::fs::read_dir(saves)?.flatten() {
        let Ok(name) = entry.file_name().into_string() else { continue };
        let Ok(Some(world)) = backups::world_dir(game_dir, &name) else { continue };
        let files = plan(&world, old, new);
        if files.is_empty() {
            continue;
        }
        let copy = backups::create(game_dir, &name, BackupKind::Auto, now, &mut |done, total| progress(&name, done, total));
        if copy.is_ok() && copy_all(&files).is_ok() {
            out.worlds += 1;
        } else {
            out.skipped += 1;
        }
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;
    use std::collections::BTreeMap;

    const OLD: &str = "b50ad385-829d-3141-a216-7e7d7539ba7f";
    const NEW: &str = "069a79f4-44e9-4726-a5be-fca90e38aaf5";

    fn put(root: &Path, path: &str, text: &str) {
        let file = root.join(path);
        std::fs::create_dir_all(file.parent().unwrap()).unwrap();
        std::fs::write(file, text).unwrap();
    }

    /// Все файлы папки: путь → содержимое.
    fn files(dir: &Path) -> BTreeMap<String, Vec<u8>> {
        let mut out = Vec::new();
        backups::walk(dir, "", &mut out).unwrap();
        out.into_iter().filter(|e| !e.name.ends_with("session.lock")).map(|e| (e.name, std::fs::read(e.path).unwrap())).collect()
    }

    /// Раскладки настоящих миров: 1.20.1–1.21.11 и 26.1–26.4.1.
    fn game() -> TempDir {
        let d = TempDir::new("old-progress");
        let w = |p: String, t: &str| put(d.path(), &format!("saves/{p}"), t);
        for (world, data, other) in [("Old", "playerdata", ""), ("New", "players/data", "players/")] {
            w(format!("{world}/level.dat"), "level");
            w(format!("{world}/{data}/{OLD}.dat"), "inventory");
            w(format!("{world}/{data}/{OLD}.dat_old"), "before");
            w(format!("{world}/{other}advancements/{OLD}.json"), "advancements");
            w(format!("{world}/{other}stats/{OLD}.json"), "stats");
        }
        w("Alien/level.dat".into(), "level");
        w(format!("Alien/playerdata/{NEW}.dat"), "mine");
        d
    }

    #[test]
    fn both_layouts_get_copies_and_keep_the_old_files() {
        let _op = loop {
            if let Ok(op) = backups::begin() {
                break op;
            }
            std::thread::sleep(std::time::Duration::from_millis(5));
        };
        let d = game();
        let saves = d.path().join("saves");
        let mut before = files(&saves);
        let mut told = Vec::new();
        let r = bring(d.path(), OLD, NEW, 1000, &mut |w, _, _| told.push(w.to_string())).unwrap();
        assert_eq!(r, ProgressResult { worlds: 2, skipped: 0 });
        assert!(told.contains(&"Old".to_string()) && told.contains(&"New".to_string()));
        for (name, text) in [
            (format!("Old/playerdata/{NEW}.dat"), "inventory"),
            (format!("Old/advancements/{NEW}.json"), "advancements"),
            (format!("Old/stats/{NEW}.json"), "stats"),
            (format!("New/players/data/{NEW}.dat"), "inventory"),
            (format!("New/players/advancements/{NEW}.json"), "advancements"),
            (format!("New/players/stats/{NEW}.json"), "stats"),
        ] {
            before.insert(name, text.into());
        }
        assert_eq!(files(&saves), before, "добавлены только файлы нового UUID");
        let copies = backups::list(d.path());
        let mut worlds: Vec<_> = copies.iter().map(|b| b.world.as_str()).collect();
        worlds.sort();
        assert_eq!(worlds, ["New", "Old"], "незатронутый мир не копируется");

        // Повтор: игрок уже играл с лицензией, его файлы не трогаем.
        put(&saves, &format!("Old/stats/{NEW}.json"), "played");
        let before = files(d.path());
        assert_eq!(bring(d.path(), OLD, NEW, 2000, &mut |_, _, _| {}).unwrap(), ProgressResult::default());
        assert_eq!(files(d.path()), before);
    }

    #[test]
    fn open_and_broken_worlds_are_skipped_untouched() {
        let d = game();
        let saves = d.path().join("saves");
        put(&saves, "Old/session.lock", "x");
        let lock = File::options().write(true).open(saves.join("Old/session.lock")).unwrap();
        lock.lock().unwrap();
        std::fs::remove_file(saves.join("New/level.dat")).unwrap();
        let before = files(&saves);
        assert_eq!(bring(d.path(), OLD, NEW, 1000, &mut |_, _, _| {}).unwrap(), ProgressResult { worlds: 0, skipped: 2 });
        assert_eq!(files(&saves), before);
        drop(lock);
        assert_eq!(bring(&d.path().join("none"), OLD, NEW, 1, &mut |_, _, _| {}).unwrap(), ProgressResult::default());
    }

    #[test]
    fn failed_copy_leaves_nothing_behind() {
        let d = game();
        let world = d.path().join("saves/Old");
        let before = files(&world);
        let mut plan = plan(&world, OLD, NEW);
        plan.push((world.join("no-such-file"), world.join("stats/other.json")));
        assert!(copy_all(&plan).is_err());
        assert_eq!(files(&world), before);
    }

    /// Копии настоящих миров в `PHASE_WORLDS/saves`; прежний UUID узнаём по файлам игрока.
    #[test]
    #[ignore = "нужны копии миров: PHASE_WORLDS=<папка с saves>"]
    fn real_worlds() {
        let root = PathBuf::from(std::env::var("PHASE_WORLDS").unwrap());
        for entry in std::fs::read_dir(root.join("saves")).unwrap().flatten() {
            let world = entry.path();
            let before = files(&world);
            let old: std::collections::BTreeSet<String> = before
                .keys()
                .filter_map(|n| Some(n.strip_suffix(".dat")?.rsplit_once("data/")?.1.to_string()))
                .filter(|n| crate::settings::is_uuid(n))
                .collect();
            let old = old.first().unwrap();
            let want = before.keys().filter(|n| n.ends_with(&format!("{old}.dat")) || n.ends_with(&format!("{old}.json"))).count();
            bring(&root, old, NEW, 1000, &mut |_, _, _| {}).unwrap();
            let after = files(&world);
            let added: Vec<_> = after.keys().filter(|n| !before.contains_key(*n)).collect();
            println!("{}: {added:?}", entry.file_name().to_string_lossy());
            assert_eq!(added.len(), want);
            assert!(added.iter().all(|n| after[*n] == before[&n.replace(NEW, old)]));
            assert!(before.iter().all(|(n, b)| &after[n] == b));
        }
    }
}
