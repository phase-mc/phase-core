//! Наборы модов: несколько модов профиля под одним названием и одним переключателем.
//!
//! Лежат в `<gameDir>/.phase/mod-groups.json`. Участник — id проекта Modrinth (если известен) и имя файла
//! без `.disabled`: при обновлении мода имя меняется, а id остаётся.

use crate::content::{self, ContentKind, InstalledItem, DISABLED_SUFFIX};
use crate::culprit;
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net;
use crate::paths::is_safe_file_name;
use crate::state::lock;
use crate::util::now_ms;
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

const MAX_GROUPS: usize = 32;
const MAX_MODS: usize = 256;
const MAX_NAME: usize = 32;

/// Чтение, правка и запись файла — под одним замком: команды идут параллельно.
static FILE: Mutex<()> = Mutex::new(());

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
struct Member {
    #[serde(default)]
    project_id: Option<String>,
    file: String,
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
struct Stored {
    id: String,
    name: String,
    mods: Vec<Member>,
}

#[derive(Serialize, Deserialize, Default)]
struct StoredFile {
    groups: Vec<Stored>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
pub struct ModGroup {
    pub id: String,
    pub name: String,
    /// Имена файлов в `mods/`, какие они сейчас.
    pub files: Vec<String>,
    /// Сколько участников нет в `mods/`.
    pub missing: u32,
    /// Сколько из `files` включено.
    pub enabled: u32,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
pub struct ModGroupToggle {
    pub items: Vec<InstalledItem>,
    pub groups: Vec<ModGroup>,
}

fn path(game_dir: &Path) -> PathBuf {
    game_dir.join(".phase").join("mod-groups.json")
}

/// Нет файла — нет наборов. Непонятный файл откладывается в `.bak`: следующая запись его не затрёт.
fn load(game_dir: &Path) -> ApiResult<Vec<Stored>> {
    let path = path(game_dir);
    let data = match std::fs::read(&path) {
        Ok(d) => d,
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(Vec::new()),
        Err(e) => return Err(ApiError::new(ErrorCode::Io, format!("Не удалось прочитать наборы модов: {e}"))),
    };
    if let Ok(file) = serde_json::from_slice::<StoredFile>(&data) {
        return Ok(file.groups);
    }
    let mut spare = path.with_extension("json.bak");
    if spare.exists() {
        spare = path.with_extension(format!("json.{}.bak", now_ms()));
    }
    std::fs::rename(&path, &spare)
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Файл наборов модов повреждён, и отложить его не удалось: {e}")))?;
    Ok(Vec::new())
}

fn store(game_dir: &Path, groups: Vec<Stored>) -> ApiResult<()> {
    let text = serde_json::to_string_pretty(&StoredFile { groups }).map_err(anyhow::Error::from)?;
    Ok(net::write_atomic(&path(game_dir), text.as_bytes())?)
}

/// Файлы участника: сначала по id проекта, потом по имени. Два файла с одним именем
/// (`a.jar` и `a.jar.disabled`) входят оба.
fn resolve<'a>(member: &Member, items: &'a [InstalledItem]) -> Vec<&'a InstalledItem> {
    let named = |i: &&InstalledItem| content::base_name(&i.file_name) == member.file;
    if let Some(id) = &member.project_id {
        let same: Vec<&InstalledItem> = items.iter().filter(|i| i.project_id.as_ref() == Some(id)).collect();
        if let Some(first) = same.iter().find(|i| i.enabled).or(same.first()) {
            let exact: Vec<&InstalledItem> = same.iter().copied().filter(named).collect();
            return if exact.is_empty() { vec![*first] } else { exact };
        }
    }
    items.iter().filter(named).collect()
}

/// Моды лаунчера в наборе не участвуют: их состоянием распоряжается запуск.
fn view(group: &Stored, items: &[InstalledItem]) -> ModGroup {
    let mut files: Vec<&InstalledItem> = Vec::new();
    let mut missing = 0;
    for member in &group.mods {
        let found = resolve(member, items);
        if found.is_empty() {
            missing += 1;
        }
        for item in found {
            if !item.managed && !files.iter().any(|f| f.file_name == item.file_name) {
                files.push(item);
            }
        }
    }
    ModGroup {
        id: group.id.clone(),
        name: group.name.clone(),
        enabled: files.iter().filter(|i| i.enabled).count() as u32,
        files: files.into_iter().map(|i| i.file_name.clone()).collect(),
        missing,
    }
}

fn views(groups: &[Stored], items: &[InstalledItem]) -> Vec<ModGroup> {
    groups.iter().map(|g| view(g, items)).collect()
}

fn installed(game_dir: &Path) -> Vec<InstalledItem> {
    content::list_items(game_dir, ContentKind::Mod)
}

pub fn list(game_dir: &Path) -> ApiResult<Vec<ModGroup>> {
    let _file = lock(&FILE);
    let groups = load(game_dir)?;
    if groups.is_empty() {
        return Ok(Vec::new());
    }
    Ok(views(&groups, &installed(game_dir)))
}

fn checked_name(name: &str) -> ApiResult<String> {
    let name = name.trim();
    if name.is_empty() || name.chars().count() > MAX_NAME || name.chars().any(char::is_control) {
        return Err(ApiError::invalid_input(format!("Название набора — от 1 до {MAX_NAME} символов")));
    }
    Ok(name.to_string())
}

fn members(files: &[String], items: &[InstalledItem]) -> ApiResult<Vec<Member>> {
    let mut seen = BTreeSet::new();
    let mut out = Vec::new();
    for file in files {
        if !is_safe_file_name(file) {
            return Err(ApiError::invalid_input("Недопустимое имя файла"));
        }
        let item = items
            .iter()
            .find(|i| &i.file_name == file)
            .ok_or_else(|| ApiError::not_found(format!("Мода {file} нет в папке mods")))?;
        if item.managed {
            return Err(ApiError::invalid_input(format!(
                "Модом «{}» управляет лаунчер, добавить его в набор нельзя",
                item.name
            )));
        }
        let base = content::base_name(file);
        if seen.insert(base.to_string()) {
            out.push(Member { project_id: item.project_id.clone(), file: base.to_string() });
        }
    }
    if out.is_empty() {
        return Err(ApiError::invalid_input("Выбери хотя бы один мод"));
    }
    if out.len() > MAX_MODS {
        return Err(ApiError::invalid_input(format!("В наборе не больше {MAX_MODS} модов")));
    }
    Ok(out)
}

/// `id == None` — новый набор. Прежний состав заменяется целиком.
pub fn save(game_dir: &Path, id: Option<&str>, name: &str, files: &[String]) -> ApiResult<Vec<ModGroup>> {
    let name = checked_name(name)?;
    let _file = lock(&FILE);
    let items = installed(game_dir);
    let mods = members(files, &items)?;
    let mut groups = load(game_dir)?;
    let lower = name.to_lowercase();
    if groups.iter().any(|g| Some(g.id.as_str()) != id && g.name.to_lowercase() == lower) {
        return Err(ApiError::invalid_input("Набор с таким названием уже есть"));
    }
    match id {
        Some(id) => {
            let group = groups.iter_mut().find(|g| g.id == id).ok_or_else(missing_group)?;
            group.name = name;
            group.mods = mods;
        }
        None => {
            if groups.len() >= MAX_GROUPS {
                return Err(ApiError::invalid_input(format!("Наборов может быть не больше {MAX_GROUPS}")));
            }
            let mut n = now_ms();
            while groups.iter().any(|g| g.id == format!("g{n}")) {
                n += 1;
            }
            groups.push(Stored { id: format!("g{n}"), name, mods });
        }
    }
    let out = views(&groups, &items);
    store(game_dir, groups)?;
    Ok(out)
}

fn missing_group() -> ApiError {
    ApiError::not_found("Набор не найден")
}

/// Удаляет только набор, моды остаются как есть.
pub fn delete(game_dir: &Path, id: &str) -> ApiResult<Vec<ModGroup>> {
    let _file = lock(&FILE);
    let mut groups = load(game_dir)?;
    let before = groups.len();
    groups.retain(|g| g.id != id);
    if groups.len() == before {
        return Err(missing_group());
    }
    let out = views(&groups, &installed(game_dir));
    store(game_dir, groups)?;
    Ok(out)
}

/// Включает или выключает все моды набора: или все, или ни одного.
pub fn set_enabled(game_dir: &Path, id: &str, enabled: bool) -> ApiResult<ModGroupToggle> {
    culprit::ensure_idle(game_dir)?;
    let _file = lock(&FILE);
    let groups = load(game_dir)?;
    let group = groups.iter().find(|g| g.id == id).ok_or_else(missing_group)?;
    {
        let _files = content::lock_files();
        let files = view(group, &installed(game_dir)).files;
        switch(&ContentKind::Mod.dir(game_dir), &files, enabled, |from, to| std::fs::rename(from, to))?;
    }
    let items = installed(game_dir);
    let groups = views(&groups, &items);
    Ok(ModGroupToggle { items, groups })
}

fn switch(
    dir: &Path,
    files: &[String],
    enabled: bool,
    mut rename: impl FnMut(&Path, &Path) -> std::io::Result<()>,
) -> ApiResult<()> {
    let mut plan = Vec::new();
    for file in files.iter().filter(|f| f.ends_with(DISABLED_SUFFIX) == enabled) {
        let base = content::base_name(file);
        let target = if enabled { base.to_string() } else { format!("{base}{DISABLED_SUFFIX}") };
        // Проверка до первого переименования: на Windows оно молча заменило бы занятый файл.
        if std::fs::symlink_metadata(dir.join(&target)).is_ok() {
            return Err(ApiError::invalid_input(format!(
                "Не переключить {file}: файл {target} уже есть. Удали лишнюю копию — набор не изменён"
            )));
        }
        plan.push((file, dir.join(file), dir.join(target)));
    }
    for (n, (file, from, to)) in plan.iter().enumerate() {
        let Err(e) = rename(from, to) else { continue };
        let stuck: Vec<&str> = plan[..n]
            .iter()
            .rev()
            .filter(|(_, from, to)| rename(to, from).is_err())
            .map(|(file, _, _)| file.as_str())
            .collect();
        let rest = if stuck.is_empty() {
            "Набор оставлен как был".to_string()
        } else {
            format!("Не удалось вернуть: {}", stuck.join(", "))
        };
        return Err(ApiError::new(ErrorCode::Io, format!("Не удалось переключить {file}: {e}. {rest}")));
    }
    Ok(())
}

/// Перед обновлением: участнику, записанному только по имени файла, добавляется id проекта,
/// чтобы набор нашёл мод и под новым именем. Неудача обновлению не мешает.
pub fn learn(game_dir: &Path, file: &str, project_id: &str) {
    if project_id.is_empty() {
        return;
    }
    let _file = lock(&FILE);
    let Ok(mut groups) = load(game_dir) else { return };
    let base = content::base_name(file);
    let mut changed = false;
    for member in groups.iter_mut().flat_map(|g| &mut g.mods) {
        if member.project_id.is_none() && member.file == base {
            member.project_id = Some(project_id.to_string());
            changed = true;
        }
    }
    if changed {
        let _ = store(game_dir, groups);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::content::{index_key, ContentIndex, ContentRecord};
    use crate::util::TempDir;

    fn put(dir: &Path, file: &str) {
        std::fs::create_dir_all(dir.join("mods")).unwrap();
        std::fs::write(dir.join("mods").join(file), file).unwrap();
    }

    fn record(dir: &Path, file: &str, rec: ContentRecord) {
        let mut index = ContentIndex::load(dir);
        index.items.insert(index_key(ContentKind::Mod, file), rec);
        index.save(dir).unwrap();
    }

    fn project(id: &str) -> ContentRecord {
        ContentRecord { project_id: Some(id.into()), ..Default::default() }
    }

    fn names(files: &[&str]) -> Vec<String> {
        files.iter().map(|f| f.to_string()).collect()
    }

    fn on_disk(dir: &Path) -> Vec<String> {
        let mut v: Vec<String> = std::fs::read_dir(dir.join("mods"))
            .unwrap()
            .map(|e| e.unwrap().file_name().to_string_lossy().to_string())
            .collect();
        v.sort();
        v
    }

    fn make(dir: &Path, name: &str, files: &[&str]) -> ModGroup {
        save(dir, None, name, &names(files)).unwrap().pop().unwrap()
    }

    #[test]
    fn name_is_trimmed_checked_and_unique() {
        let d = TempDir::new("groups-name");
        put(d.path(), "a.jar");
        assert_eq!(make(d.path(), "  Карты  ", &["a.jar"]).name, "Карты");
        let files = names(&["a.jar"]);
        for bad in ["", "   ", "a\nb", &"я".repeat(33), "КАРТЫ"] {
            assert_eq!(save(d.path(), None, bad, &files).unwrap_err().code, ErrorCode::InvalidInput, "{bad:?}");
        }
        let group = make(d.path(), &"я".repeat(32), &["a.jar"]);
        // Свой набор можно переименовать в другой регистр, чужое имя занять нельзя.
        let first = list(d.path()).unwrap()[0].id.clone();
        assert_eq!(save(d.path(), Some(&first), "КАРТЫ", &files).unwrap()[0].name, "КАРТЫ");
        assert!(save(d.path(), Some(&group.id), "карты", &files).is_err());
        assert_eq!(save(d.path(), Some("нет"), "x", &files).unwrap_err().code, ErrorCode::NotFound);
    }

    #[test]
    fn a_mod_is_found_after_an_update_and_kept_while_deleted() {
        let d = TempDir::new("groups-update");
        put(d.path(), "map-1.jar");
        put(d.path(), "hand-1.jar");
        record(d.path(), "map-1.jar", project("P1"));
        make(d.path(), "Карты", &["map-1.jar", "hand-1.jar"]);

        std::fs::rename(d.path().join("mods/map-1.jar"), d.path().join("mods/map-2.jar")).unwrap();
        record(d.path(), "map-2.jar", project("P1"));
        // Свой файл без id: обновление сообщает проект заранее.
        learn(d.path(), "hand-1.jar", "P2");
        std::fs::rename(d.path().join("mods/hand-1.jar"), d.path().join("mods/hand-2.jar")).unwrap();
        record(d.path(), "hand-2.jar", project("P2"));
        let group = &list(d.path()).unwrap()[0];
        assert_eq!((group.files.clone(), group.missing), (names(&["map-2.jar", "hand-2.jar"]), 0));

        std::fs::remove_file(d.path().join("mods/map-2.jar")).unwrap();
        let group = &list(d.path()).unwrap()[0];
        assert_eq!((group.files.clone(), group.missing), (names(&["hand-2.jar"]), 1));
        put(d.path(), "map-3.jar");
        record(d.path(), "map-3.jar", project("P1"));
        assert_eq!(list(d.path()).unwrap()[0].missing, 0);
    }

    #[test]
    fn a_partly_enabled_set_is_switched_as_a_whole() {
        let d = TempDir::new("groups-partial");
        put(d.path(), "a.jar");
        put(d.path(), "b.jar.disabled");
        put(d.path(), "other.jar");
        let group = make(d.path(), "Набор", &["a.jar", "b.jar.disabled"]);
        assert_eq!((group.enabled, group.files.len()), (1, 2));
        let on = set_enabled(d.path(), &group.id, true).unwrap();
        assert_eq!(on.groups[0].enabled, 2);
        assert_eq!(on.items.len(), 3);
        assert_eq!(on_disk(d.path()), ["a.jar", "b.jar", "other.jar"]);
        let off = set_enabled(d.path(), &group.id, false).unwrap();
        assert_eq!(off.groups[0].enabled, 0);
        assert_eq!(on_disk(d.path()), ["a.jar.disabled", "b.jar.disabled", "other.jar"]);
        assert!(delete(d.path(), &group.id).unwrap().is_empty());
        assert_eq!(on_disk(d.path()).len(), 3);
        assert_eq!(delete(d.path(), &group.id).unwrap_err().code, ErrorCode::NotFound);
    }

    #[test]
    fn a_failure_in_the_middle_puts_renamed_files_back() {
        let d = TempDir::new("groups-rollback");
        for f in ["a.jar", "b.jar", "c.jar"] {
            put(d.path(), f);
        }
        let mut calls = 0;
        let err = switch(&d.path().join("mods"), &names(&["a.jar", "b.jar", "c.jar"]), false, |from, to| {
            calls += 1;
            if calls == 3 {
                return Err(std::io::Error::other("занят"));
            }
            std::fs::rename(from, to)
        })
        .unwrap_err();
        assert_eq!(err.code, ErrorCode::Io);
        assert!(err.message.contains("c.jar") && err.message.contains("как был"), "{}", err.message);
        assert_eq!(on_disk(d.path()), ["a.jar", "b.jar", "c.jar"]);
    }

    #[test]
    fn a_taken_name_changes_nothing() {
        let d = TempDir::new("groups-conflict");
        put(d.path(), "a.jar");
        put(d.path(), "b.jar");
        let group = make(d.path(), "Набор", &["a.jar", "b.jar"]);
        put(d.path(), "b.jar.disabled");
        for enabled in [false, true] {
            let result = set_enabled(d.path(), &group.id, enabled);
            assert_eq!(result.unwrap_err().code, ErrorCode::InvalidInput);
            assert_eq!(on_disk(d.path()), ["a.jar", "b.jar", "b.jar.disabled"]);
        }
    }

    #[test]
    fn launcher_mods_stay_outside() {
        let d = TempDir::new("groups-managed");
        put(d.path(), "sodium.jar");
        put(d.path(), "a.jar");
        let group = make(d.path(), "Набор", &["sodium.jar", "a.jar"]);
        // Запуск принял мод игрока в ядро.
        record(d.path(), "sodium.jar", ContentRecord { core: true, ..Default::default() });
        let view = &list(d.path()).unwrap()[0];
        assert_eq!((view.files.clone(), view.missing), (names(&["a.jar"]), 0));
        set_enabled(d.path(), &group.id, false).unwrap();
        assert_eq!(on_disk(d.path()), ["a.jar.disabled", "sodium.jar"]);
        assert!(save(d.path(), None, "Ещё", &names(&["sodium.jar"])).is_err());
    }

    #[test]
    fn a_broken_file_is_set_aside_not_overwritten() {
        let d = TempDir::new("groups-broken");
        put(d.path(), "a.jar");
        std::fs::create_dir_all(d.path().join(".phase")).unwrap();
        std::fs::write(path(d.path()), "{oops").unwrap();
        assert!(list(d.path()).unwrap().is_empty());
        assert_eq!(std::fs::read_to_string(d.path().join(".phase/mod-groups.json.bak")).unwrap(), "{oops");
        std::fs::write(path(d.path()), "second").unwrap();
        make(d.path(), "Набор", &["a.jar"]);
        // Первая запасная копия цела, вторая легла рядом.
        let spares = std::fs::read_dir(d.path().join(".phase"))
            .unwrap()
            .filter(|e| e.as_ref().unwrap().file_name().to_string_lossy().ends_with(".bak"))
            .count();
        assert_eq!(spares, 2);
    }

    #[test]
    fn limits_and_bad_paths() {
        let d = TempDir::new("groups-limits");
        let files: Vec<String> = (0..=MAX_MODS).map(|n| format!("m{n}.jar")).collect();
        for f in &files {
            put(d.path(), f);
        }
        assert!(save(d.path(), None, "Много", &files).is_err());
        assert!(save(d.path(), None, "Пусто", &[]).is_err());
        assert_eq!(save(d.path(), None, "Ровно", &files[..MAX_MODS]).unwrap()[0].files.len(), MAX_MODS);
        for n in 1..MAX_GROUPS {
            make(d.path(), &format!("Набор {n}"), &["m0.jar"]);
        }
        assert!(save(d.path(), None, "Лишний", &names(&["m0.jar"])).is_err());
        assert_eq!(list(d.path()).unwrap().len(), MAX_GROUPS);

        std::fs::write(d.path().join("outside.jar"), "x").unwrap();
        for bad in ["../outside.jar", "..\\outside.jar", "a/../../outside.jar", "C:\\x.jar"] {
            let result = save(d.path(), None, "Путь", &names(&[bad]));
            assert_eq!(result.unwrap_err().code, ErrorCode::InvalidInput, "{bad}");
        }
        assert_eq!(save(d.path(), None, "Нет", &names(&["gone.jar"])).unwrap_err().code, ErrorCode::NotFound);
        // Путь, вписанный в файл руками, ни к чему не приводит: участники сверяются только с `mods/`.
        std::fs::write(path(d.path()), r#"{"groups":[{"id":"g1","name":"x","mods":[{"file":"../outside.jar"}]}]}"#).unwrap();
        set_enabled(d.path(), "g1", false).unwrap();
        assert!(d.path().join("outside.jar").is_file());
    }

    #[test]
    fn an_update_finishing_after_the_set_was_switched_off_stays_off() {
        let d = TempDir::new("groups-race");
        put(d.path(), "a-1.jar");
        let group = make(d.path(), "Набор", &["a-1.jar"]);
        // Пока качалось, набор выключили.
        set_enabled(d.path(), &group.id, false).unwrap();
        learn(d.path(), "a-1.jar", "P1");
        let tmp = d.path().join("new.tmp");
        std::fs::write(&tmp, "new").unwrap();
        let name = crate::updates::swap_in(d.path(), "a-1.jar", "a-2.jar", &tmp, project("P1")).unwrap();
        assert_eq!(name, "a-2.jar.disabled");
        assert_eq!(on_disk(d.path()), ["a-2.jar.disabled"]);
        assert_eq!(set_enabled(d.path(), &group.id, true).unwrap().groups[0].files, ["a-2.jar"]);
    }

    #[test]
    fn an_update_of_a_mod_deleted_meanwhile_installs_nothing() {
        let d = TempDir::new("groups-race-delete");
        put(d.path(), "a-1.jar");
        content::delete_item(d.path(), ContentKind::Mod, "a-1.jar").unwrap();
        let tmp = d.path().join("new.tmp");
        std::fs::write(&tmp, "new").unwrap();
        let err = crate::updates::swap_in(d.path(), "a-1.jar", "a-2.jar", &tmp, project("P1")).unwrap_err();
        assert_eq!(ApiError::from(err).code, ErrorCode::NotFound);
        assert!(on_disk(d.path()).is_empty());
    }

    #[test]
    fn a_culprit_search_blocks_switching() {
        let d = TempDir::new("groups-culprit");
        put(d.path(), "a.jar");
        let group = make(d.path(), "Набор", &["a.jar"]);
        std::fs::write(
            d.path().join(".phase/culprit.json"),
            r#"{"enabled":[],"spare":[],"suspects":[],"off":[],"step":1,"done":true}"#,
        )
        .unwrap();
        assert_eq!(set_enabled(d.path(), &group.id, false).unwrap_err().code, ErrorCode::Busy);
        assert_eq!(on_disk(d.path()), ["a.jar"]);
    }
}
