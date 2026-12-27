//! Поиск виновного мода: выключаем половину подозреваемых, игрок проверяет игру, круг сужается вдвое.
//!
//! Состояние лежит в `<gameDir>/.phase/culprit.json`, поэтому поиск переживает перезапуск лаунчера.
//! Моды ищем по id, а не по имени файла: пока идёт поиск, ядро может обновиться при запуске.

use crate::content::{self, ContentKind, DISABLED_SUFFIX};
use crate::error::{ApiError, ApiResult};
use crate::fabric_meta::{self, Links};
use crate::net;
use crate::paths::is_safe_file_name;
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;
use std::path::{Path, PathBuf};

/// Без Fabric API не запустится почти ничего: в подозреваемые его не берём.
const NEVER: &str = "fabric-api";

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
struct Search {
    /// Что было включено до поиска; по этому списку всё возвращается.
    enabled: BTreeSet<String>,
    /// Выключенные копии включённых модов (второй jar с тем же id): их не включаем.
    spare: BTreeSet<String>,
    suspects: BTreeSet<String>,
    /// Что поиск держит выключенным сейчас.
    off: BTreeSet<String>,
    step: u32,
    /// Сузить дальше нельзя: `suspects` — ответ.
    done: bool,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CulpritSearch {
    pub step: u32,
    /// Сколько проверок осталось, считая эту; 0 — поиск окончен.
    pub steps_left: u32,
    /// Имена подозреваемых: включённые сейчас и выключенные.
    pub on: Vec<String>,
    pub off: Vec<String>,
    /// Ответ, когда сузить дальше нельзя (несколько имён — моды, которые не работают друг без друга).
    pub found: Option<Vec<String>>,
    /// Файлы, которые лаунчер не смог прочитать: они включены всё время и в поиске не участвуют.
    pub unread: Vec<String>,
}

struct Mod {
    id: String,
    name: String,
    files: Vec<String>,
    enabled: bool,
    links: Links,
}

fn state_path(game_dir: &Path) -> PathBuf {
    game_dir.join(".phase").join("culprit.json")
}

/// `None` — поиска нет. Файл есть, но не читается — ошибка: в нём список модов, которые надо вернуть.
fn load(game_dir: &Path) -> ApiResult<Option<Search>> {
    let path = state_path(game_dir);
    let text = match std::fs::read_to_string(&path) {
        Ok(t) => t,
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(None),
        Err(e) => return Err(broken_state(&path, &e.to_string())),
    };
    serde_json::from_str(&text).map(Some).map_err(|e| broken_state(&path, &e.to_string()))
}

fn broken_state(path: &Path, why: &str) -> ApiError {
    ApiError::invalid_input(format!(
        "Не читается файл поиска виновного мода ({why}). Включи нужные моды во вкладке «Моды» и удали файл {}",
        path.display()
    ))
}

/// Пока идёт поиск, часть модов выключена лаунчером: экспорт и смена версии взяли бы их за выключенные игроком.
pub fn ensure_idle(game_dir: &Path) -> ApiResult<()> {
    match load(game_dir)? {
        Some(_) => Err(ApiError::busy("Сначала закончи поиск виновного мода")),
        None => Ok(()),
    }
}

fn save(game_dir: &Path, s: &Search) -> ApiResult<()> {
    let text = serde_json::to_string_pretty(s).map_err(anyhow::Error::from)?;
    Ok(net::write_atomic(&state_path(game_dir), text.as_bytes())?)
}

fn read_mods(game_dir: &Path) -> Vec<Mod> {
    scan(game_dir).0
}

/// Моды и включённые `.jar`, в которых нет читаемого `fabric.mod.json`: их поиск не проверяет.
fn scan(game_dir: &Path) -> (Vec<Mod>, Vec<String>) {
    let mut out: Vec<Mod> = Vec::new();
    let mut unread = Vec::new();
    let Ok(entries) = std::fs::read_dir(ContentKind::Mod.dir(game_dir)) else {
        return (out, unread);
    };
    let mut files: Vec<String> = entries.flatten().map(|e| e.file_name().to_string_lossy().to_string()).collect();
    files.sort();
    for file in files {
        if !is_safe_file_name(&file) || !content::base_name(&file).ends_with(".jar") {
            continue;
        }
        let Some((meta, nested)) = fabric_meta::read_jar_with_nested(&ContentKind::Mod.dir(game_dir).join(&file)) else {
            if !file.ends_with(DISABLED_SUFFIX) {
                unread.push(file);
            }
            continue;
        };
        let enabled = !file.ends_with(DISABLED_SUFFIX);
        if let Some(same) = out.iter_mut().find(|m| m.id == meta.id) {
            same.files.push(file);
            same.enabled |= enabled;
            continue;
        }
        out.push(Mod {
            name: meta.label().to_string(),
            links: Links::new(&meta, &nested),
            id: meta.id,
            files: vec![file],
            enabled,
        });
    }
    (out, unread)
}

fn with_dependents(mods: &[&Mod], off: &BTreeSet<String>) -> BTreeSet<String> {
    let links: Vec<&Links> = mods.iter().map(|m| &m.links).collect();
    fabric_meta::with_dependents(&links, off)
}

/// Что выключить, чтобы разделить подозреваемых ближе всего к половине. `None` — не делятся.
fn split(mods: &[&Mod], suspects: &BTreeSet<String>) -> Option<BTreeSet<String>> {
    let half = suspects.len() / 2;
    let caught = |off: &BTreeSet<String>| suspects.intersection(off).count();
    let mut alone: Vec<(usize, &String)> = suspects
        .iter()
        .map(|id| (caught(&with_dependents(mods, &BTreeSet::from([id.clone()]))), id))
        .collect();
    alone.sort();
    let mut best: BTreeSet<String> = BTreeSet::new();
    for (_, id) in &alone {
        let mut next = best.clone();
        next.insert((*id).clone());
        let next = with_dependents(mods, &next);
        if caught(&next) <= half {
            best = next;
        }
    }
    if best.is_empty() {
        // Одиночки тянут за собой больше половины: берём самую маленькую связку, лишь бы кто-то остался.
        let (n, id) = alone.first()?;
        if *n >= suspects.len() {
            return None;
        }
        best = with_dependents(mods, &BTreeSet::from([(*id).clone()]));
    }
    Some(best)
}

/// Приводит файлы к нужному виду: из включённых до поиска выключены ровно `off`.
fn apply(game_dir: &Path, mods: &[Mod], s: &Search, off: &BTreeSet<String>) -> ApiResult<()> {
    for m in mods.iter().filter(|m| s.enabled.contains(&m.id)) {
        let on = !off.contains(&m.id);
        for file in m.files.iter().filter(|f| !s.spare.contains(content::base_name(f))) {
            content::set_enabled(game_dir, ContentKind::Mod, file, on)?;
        }
    }
    Ok(())
}

fn next_step(mods: &[Mod], mut s: Search) -> Search {
    let live: Vec<&Mod> = mods.iter().filter(|m| s.enabled.contains(&m.id)).collect();
    // Мод могли удалить, пока шёл поиск.
    s.suspects.retain(|id| live.iter().any(|m| &m.id == id));
    let half = if s.suspects.len() > 1 { split(&live, &s.suspects) } else { None };
    s.done = half.is_none();
    s.off = half.unwrap_or_else(|| with_dependents(&live, &s.suspects));
    s.step += 1;
    s
}

fn view(mods: &[Mod], unread: Vec<String>, s: &Search) -> CulpritSearch {
    let names = |ids: Vec<&String>| -> Vec<String> {
        let mut v: Vec<String> =
            ids.iter().map(|id| mods.iter().find(|m| &m.id == *id).map_or_else(|| id.to_string(), |m| m.name.clone())).collect();
        v.sort_by_key(|n| n.to_lowercase());
        v
    };
    let n = s.suspects.len() as u32;
    CulpritSearch {
        step: s.step,
        steps_left: if s.done { 0 } else { n.next_power_of_two().trailing_zeros().max(1) },
        on: names(s.suspects.difference(&s.off).collect()),
        off: names(s.suspects.intersection(&s.off).collect()),
        found: s.done.then(|| names(s.suspects.iter().collect())),
        unread,
    }
}

pub fn current(game_dir: &Path) -> ApiResult<Option<CulpritSearch>> {
    Ok(load(game_dir)?.map(|s| {
        let (mods, unread) = scan(game_dir);
        view(&mods, unread, &s)
    }))
}

pub fn start(game_dir: &Path) -> ApiResult<CulpritSearch> {
    if load(game_dir)?.is_some() {
        return Err(ApiError::busy("Поиск уже идёт"));
    }
    let (mods, unread) = scan(game_dir);
    let enabled: BTreeSet<String> = mods.iter().filter(|m| m.enabled).map(|m| m.id.clone()).collect();
    let suspects: BTreeSet<String> = enabled.iter().filter(|id| *id != NEVER).cloned().collect();
    if suspects.len() < 2 {
        return Err(ApiError::invalid_input("Для поиска нужно хотя бы два включённых мода"));
    }
    // `a.jar` и `a.jar.disabled` рядом: выключить первый некуда, имя занято.
    let files = || mods.iter().flat_map(|m| &m.files);
    if let Some(twice) = files().find(|f| !f.ends_with(DISABLED_SUFFIX) && files().any(|g| *g == format!("{f}{DISABLED_SUFFIX}"))) {
        return Err(ApiError::invalid_input(format!("Рядом с {twice} лежит его выключенная копия. Удали одну из них и начни поиск снова")));
    }
    let spare = mods
        .iter()
        .filter(|m| m.enabled)
        .flat_map(|m| m.files.iter().filter(|f| f.ends_with(DISABLED_SUFFIX)))
        .map(|f| content::base_name(f).to_string())
        .collect();
    let first = Search { enabled, spare, suspects, off: BTreeSet::new(), step: 0, done: false };
    // Список включённых записан раньше, чем тронут первый файл: вернуть всё можно и после сбоя.
    save(game_dir, &first)?;
    advance(game_dir, &mods, unread, first)
}

fn advance(game_dir: &Path, mods: &[Mod], unread: Vec<String>, from: Search) -> ApiResult<CulpritSearch> {
    let next = next_step(mods, from);
    apply(game_dir, mods, &next, &next.off)?;
    save(game_dir, &next)?;
    Ok(view(mods, unread, &next))
}

/// Ответ игрока: осталась ли проблема с тем, что включено сейчас.
pub fn answer(game_dir: &Path, broken: bool) -> ApiResult<CulpritSearch> {
    let mut s = load(game_dir)?.ok_or_else(|| ApiError::not_found("Поиск не идёт"))?;
    let (mods, unread) = scan(game_dir);
    if s.done {
        return Ok(view(&mods, unread, &s));
    }
    s.suspects = if broken {
        s.suspects.difference(&s.off).cloned().collect()
    } else {
        s.suspects.intersection(&s.off).cloned().collect()
    };
    advance(game_dir, &mods, unread, s)
}

/// Конец поиска. `keep_off` оставляет найденное выключенным, иначе всё возвращается как было.
pub fn finish(game_dir: &Path, keep_off: bool) -> ApiResult<()> {
    let Some(s) = load(game_dir)? else {
        return Ok(());
    };
    let off = if keep_off && s.done { s.off.clone() } else { BTreeSet::new() };
    apply(game_dir, &read_mods(game_dir), &s, &off)?;
    std::fs::remove_file(state_path(game_dir))?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn put(dir: &Path, id: &str, needs: &[&str]) {
        let deps: Vec<String> = needs.iter().map(|n| format!(r#""{n}":"*""#)).collect();
        let json = format!(r#"{{"schemaVersion":1,"id":"{id}","name":"{id}","version":"1.0.0","depends":{{{}}}}}"#, deps.join(","));
        let mods = dir.join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join(format!("{id}.jar")), fabric_meta::test_jar(&json)).unwrap();
    }

    fn enabled(dir: &Path) -> BTreeSet<String> {
        read_mods(dir).into_iter().filter(|m| m.enabled).map(|m| m.id).collect()
    }

    /// Проходит поиск до конца; `bad` решает, упала ли игра с этим набором.
    fn run(dir: &Path, bad: impl Fn(&BTreeSet<String>) -> bool) -> (Vec<String>, u32) {
        let mut s = start(dir).unwrap();
        for _ in 0..20 {
            if let Some(found) = s.found {
                return (found, s.step - 1);
            }
            let on = enabled(dir);
            for m in read_mods(dir).iter().filter(|m| m.enabled) {
                assert!(m.links.needs.iter().all(|n| on.contains(n)), "{} включён без зависимости", m.id);
            }
            s = answer(dir, bad(&on)).unwrap();
        }
        panic!("поиск не сходится");
    }

    #[test]
    fn finds_any_of_twenty_mods_in_five_checks() {
        for guilty in [0, 7, 13, 19] {
            let d = TempDir::new("culprit");
            for i in 0..20 {
                put(d.path(), &format!("m{i:02}"), if i % 3 == 0 { &["fabric-api"] } else { &[] });
            }
            put(d.path(), "fabric-api", &[]);
            let id = format!("m{guilty:02}");
            let (found, checks) = run(d.path(), |on| on.contains(&id));
            assert_eq!(found, vec![id.clone()]);
            assert!(checks <= 5, "{checks}");
            assert!(!enabled(d.path()).contains(&id) && enabled(d.path()).len() == 20);
            finish(d.path(), false).unwrap();
            assert_eq!(enabled(d.path()).len(), 21);
            assert!(current(d.path()).unwrap().is_none());
        }
    }

    #[test]
    fn a_library_goes_off_together_with_its_mods() {
        let d = TempDir::new("culprit-lib");
        put(d.path(), "lib", &[]);
        for i in 0..5 {
            put(d.path(), &format!("a{i}"), &["lib"]);
        }
        let (found, _) = run(d.path(), |on| on.contains("a3"));
        assert_eq!(found, ["a3"]);
        finish(d.path(), true).unwrap();
        assert_eq!(enabled(d.path()).len(), 5);
        assert!(!enabled(d.path()).contains("a3"));
        // Виновата сама библиотека: без неё не работает никто, и ответ это показывает.
        content::set_enabled(d.path(), ContentKind::Mod, "a3.jar.disabled", true).unwrap();
        let (found, _) = run(d.path(), |on| on.contains("lib"));
        assert!(found.contains(&"lib".to_string()), "{found:?}");
    }

    #[test]
    fn a_pair_that_clashes_names_one_of_the_two() {
        let d = TempDir::new("culprit-pair");
        for i in 0..8 {
            put(d.path(), &format!("m{i}"), &[]);
        }
        let (found, _) = run(d.path(), |on| on.contains("m2") && on.contains("m6"));
        assert!(found == ["m2"] || found == ["m6"], "{found:?}");
    }

    #[test]
    fn mods_the_player_switched_off_stay_off() {
        let d = TempDir::new("culprit-off");
        for i in 0..4 {
            put(d.path(), &format!("m{i}"), &[]);
        }
        content::set_enabled(d.path(), ContentKind::Mod, "m0.jar", false).unwrap();
        // Старая выключенная копия включённого мода.
        std::fs::copy(d.path().join("mods/m1.jar"), d.path().join("mods/m1-old.jar.disabled")).unwrap();
        start(d.path()).unwrap();
        assert!(start(d.path()).is_err(), "второй поиск поверх первого");
        finish(d.path(), false).unwrap();
        assert_eq!(enabled(d.path()), BTreeSet::from(["m1", "m2", "m3"].map(String::from)));
        assert!(d.path().join("mods/m1-old.jar.disabled").exists() && d.path().join("mods/m1.jar").exists());
        assert!(answer(d.path(), true).is_err());
    }

    #[test]
    fn a_broken_state_file_is_an_error_not_an_empty_answer() {
        let d = TempDir::new("culprit-broken");
        for i in 0..4 {
            put(d.path(), &format!("m{i}"), &[]);
        }
        start(d.path()).unwrap();
        let off = 4 - enabled(d.path()).len();
        assert!(off > 0 && ensure_idle(d.path()).is_err());
        std::fs::write(state_path(d.path()), "{").unwrap();
        assert!(current(d.path()).is_err() && start(d.path()).is_err() && finish(d.path(), false).is_err());
        assert_eq!(std::fs::read_to_string(state_path(d.path())).unwrap(), "{", "файл не перезаписан");
    }

    #[test]
    fn a_switched_off_copy_with_the_same_name_stops_the_start() {
        let d = TempDir::new("culprit-twice");
        for i in 0..4 {
            put(d.path(), &format!("m{i}"), &[]);
        }
        std::fs::copy(d.path().join("mods/m1.jar"), d.path().join("mods/m1.jar.disabled")).unwrap();
        let e = start(d.path()).unwrap_err();
        assert!(format!("{e:?}").contains("m1.jar"), "{e:?}");
        assert_eq!(enabled(d.path()).len(), 4);
        assert!(!state_path(d.path()).exists());
    }

    #[test]
    fn unreadable_files_are_named() {
        let d = TempDir::new("culprit-unread");
        for i in 0..2 {
            put(d.path(), &format!("m{i}"), &[]);
        }
        std::fs::write(d.path().join("mods/odd.jar"), b"not a zip").unwrap();
        assert_eq!(start(d.path()).unwrap().unread, ["odd.jar"]);
        assert_eq!(answer(d.path(), true).unwrap().unread, ["odd.jar"]);
    }

    #[test]
    fn one_mod_is_not_a_search() {
        let d = TempDir::new("culprit-one");
        put(d.path(), "m", &[]);
        put(d.path(), "fabric-api", &[]);
        assert!(start(d.path()).is_err());
        assert!(current(d.path()).unwrap().is_none());
    }
}
