//! Друзья: `<appData>/friends.json` — источник правды; перед запуском — копия в профиль,
//! после выхода из игры — обратно, если игра записала более новый список.

use crate::configs::reason;
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net;
use crate::paths::{config_dir, Paths};
use crate::settings::valid_nick;
use serde::Serialize;
use serde_json::{json, Value};
use std::path::{Path, PathBuf};

pub const SCHEMA: u64 = 1;
pub const MAX_FRIENDS: usize = 200;
const MAX_FILE_BYTES: u64 = 256 * 1024;

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Friend {
    pub name: String,
    pub uuid: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq, Default)]
#[serde(rename_all = "camelCase")]
pub struct FriendList {
    pub friends: Vec<Friend>,
    pub updated_at: i64,
}

pub fn file(paths: &Paths) -> PathBuf {
    paths.root.join("friends.json")
}

pub fn game_file(game_dir: &Path) -> PathBuf {
    config_dir(game_dir).join("friends.json")
}

/// UUID с дефисами или без: 32 шестнадцатеричные цифры.
fn valid_uuid(s: &str) -> bool {
    let hex: String = s.chars().filter(|&c| c != '-').collect();
    s.len() <= 36 && hex.len() == 32 && hex.chars().all(|c| c.is_ascii_hexdigit())
}

/// Разбор файла: `schema = 1`, `updatedAt`, `friends[]`. Незнакомые записи пропускаются,
/// повторы ников (без учёта регистра) отбрасываются, не больше 200. Не тот формат — `None`.
pub fn parse(text: &str) -> Option<FriendList> {
    let v: Value = serde_json::from_str(text).ok()?;
    if v.get("schema")?.as_u64()? != SCHEMA {
        return None;
    }
    let updated_at = v.get("updatedAt")?.as_i64()?;
    let mut friends: Vec<Friend> = Vec::new();
    for f in v.get("friends")?.as_array()? {
        let Some(name) = f.get("name").and_then(Value::as_str) else { continue };
        if !valid_nick(name) || friends.iter().any(|x| x.name.eq_ignore_ascii_case(name)) {
            continue;
        }
        let uuid = f.get("uuid").and_then(Value::as_str).filter(|u| valid_uuid(u)).map(str::to_string);
        friends.push(Friend { name: name.to_string(), uuid });
        if friends.len() == MAX_FRIENDS {
            break;
        }
    }
    Some(FriendList { friends, updated_at })
}

fn read(path: &Path) -> Option<FriendList> {
    let meta = std::fs::metadata(path).ok()?;
    if !meta.is_file() || meta.len() > MAX_FILE_BYTES {
        return None;
    }
    parse(&std::fs::read_to_string(path).ok()?)
}

fn to_json(list: &FriendList) -> String {
    let v = json!({ "schema": SCHEMA, "updatedAt": list.updated_at, "friends": list.friends });
    serde_json::to_string_pretty(&v).unwrap_or_default()
}

fn write(path: &Path, list: &FriendList) -> ApiResult<()> {
    net::write_atomic(path, to_json(list).as_bytes())?;
    Ok(())
}

/// Список лаунчера; нет файла или он испорчен — пустой.
pub fn load(paths: &Paths) -> FriendList {
    read(&file(paths)).unwrap_or_default()
}

fn save(paths: &Paths, list: &FriendList) -> ApiResult<()> {
    write(&file(paths), list)
}

/// Время новой версии: не раньше `now` и строго позже прошлой.
fn bump(prev: i64, now: i64) -> i64 {
    now.max(prev + 1)
}

pub fn add(paths: &Paths, name: &str, now: i64) -> ApiResult<FriendList> {
    let name = name.trim();
    if !valid_nick(name) {
        return Err(ApiError::new(ErrorCode::InvalidNick, "Ник: 3–16 символов, латиница, цифры и _"));
    }
    let mut list = load(paths);
    if list.friends.iter().any(|f| f.name.eq_ignore_ascii_case(name)) {
        return Ok(list);
    }
    if list.friends.len() >= MAX_FRIENDS {
        return Err(reason("limit", "Друзей не больше 200"));
    }
    list.friends.push(Friend { name: name.to_string(), uuid: None });
    list.updated_at = bump(list.updated_at, now);
    save(paths, &list)?;
    Ok(list)
}

pub fn remove(paths: &Paths, name: &str, now: i64) -> ApiResult<FriendList> {
    let mut list = load(paths);
    let before = list.friends.len();
    list.friends.retain(|f| !f.name.eq_ignore_ascii_case(name.trim()));
    if list.friends.len() != before {
        list.updated_at = bump(list.updated_at, now);
        save(paths, &list)?;
    }
    Ok(list)
}

/// Берёт список из игры, если он допустим и новее своего. Возвращает новый список, если взял.
pub fn adopt_game_copy(paths: &Paths, game_dir: &Path) -> ApiResult<Option<FriendList>> {
    let Some(game) = read(&game_file(game_dir)) else {
        return Ok(None);
    };
    let own = read(&file(paths));
    if own.as_ref().is_some_and(|o| game.updated_at <= o.updated_at) {
        return Ok(None);
    }
    if own.is_none() && game.friends.is_empty() {
        return Ok(None);
    }
    save(paths, &game)?;
    Ok(Some(game))
}

/// Перед запуском: сначала забирает более новый список из игры (если лаунчер не успел),
/// затем пишет копию своего. Своего файла ещё нет — копию не пишем, чтобы мод перенёс
/// друзей из старого `config.json`.
pub fn sync_for_launch(paths: &Paths, game_dir: &Path) -> ApiResult<Option<FriendList>> {
    let adopted = adopt_game_copy(paths, game_dir)?;
    if let Some(own) = read(&file(paths)) {
        write(&game_file(game_dir), &own)?;
    }
    Ok(adopted)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn setup(tag: &str) -> (TempDir, Paths, PathBuf) {
        let d = TempDir::new(tag);
        let paths = Paths::new(d.path().join("data"));
        let game = d.path().join("data/game");
        std::fs::create_dir_all(&game).unwrap();
        (d, paths, game)
    }

    #[test]
    fn add_remove_and_limits() {
        let (_d, paths, _) = setup("friends-add");
        assert_eq!(load(&paths), FriendList::default());
        let l = add(&paths, "Alex", 100).unwrap();
        assert_eq!(l.friends, [Friend { name: "Alex".into(), uuid: None }]);
        assert_eq!(l.updated_at, 100);
        // повтор без учёта регистра — без изменений
        assert_eq!(add(&paths, " alex ", 200).unwrap().updated_at, 100);
        for bad in ["ab", "a b", "Алекс", "x".repeat(17).as_str(), "../x"] {
            assert_eq!(add(&paths, bad, 300).unwrap_err().code, ErrorCode::InvalidNick, "{bad}");
        }
        // время растёт строго, даже если часы отстают
        assert_eq!(add(&paths, "Steve", 50).unwrap().updated_at, 101);
        let l = remove(&paths, "ALEX", 400).unwrap();
        assert_eq!(l.friends.len(), 1);
        assert_eq!(l.updated_at, 400);
        assert_eq!(remove(&paths, "nobody", 500).unwrap().updated_at, 400);
        for i in 0..(MAX_FRIENDS - 1) {
            add(&paths, &format!("f_{i}"), 600).unwrap();
        }
        let e = add(&paths, "Extra", 700).unwrap_err();
        assert_eq!(e.code, ErrorCode::InvalidInput);
        assert!(e.message.starts_with("limit:"));
        let text = std::fs::read_to_string(file(&paths)).unwrap();
        let v: Value = serde_json::from_str(&text).unwrap();
        assert_eq!(v["schema"], 1);
        assert_eq!(v["friends"].as_array().unwrap().len(), MAX_FRIENDS);
    }

    #[test]
    fn parse_skips_garbage() {
        let l = parse(
            r#"{"schema":1,"updatedAt":5,"friends":[
                {"name":"Alex","uuid":"853c80ef-3c37-49fd-aa49-938b674adae6"},
                {"name":"alex"},{"name":"bad name"},{"name":7},"str",
                {"name":"Steve","uuid":"../../etc"},{"name":"Kai","uuid":"853c80ef3c3749fdaa49938b674adae6"}]}"#,
        )
        .unwrap();
        let names: Vec<&str> = l.friends.iter().map(|f| f.name.as_str()).collect();
        assert_eq!(names, ["Alex", "Steve", "Kai"]);
        assert!(l.friends[0].uuid.is_some() && l.friends[1].uuid.is_none() && l.friends[2].uuid.is_some());
        assert!(parse(r#"{"schema":2,"updatedAt":5,"friends":[]}"#).is_none());
        assert!(parse(r#"{"updatedAt":5,"friends":[]}"#).is_none());
        assert!(parse(r#"{"schema":1,"friends":[]}"#).is_none());
        assert!(parse(r#"{"schema":1,"updatedAt":"x","friends":[]}"#).is_none());
        assert!(parse(r#"{"schema":1,"updatedAt":5,"friends":{}}"#).is_none());
        assert!(parse("[]").is_none());
        assert!(parse("{oops").is_none());
        let many: Vec<String> = (0..300).map(|i| format!(r#"{{"name":"p_{i}"}}"#)).collect();
        let big = parse(&format!(r#"{{"schema":1,"updatedAt":1,"friends":[{}]}}"#, many.join(","))).unwrap();
        assert_eq!(big.friends.len(), MAX_FRIENDS);
    }

    #[test]
    fn merge_takes_only_newer_valid_list() {
        let (_d, paths, game) = setup("friends-merge");
        add(&paths, "Alex", 1_000).unwrap();
        let gf = game_file(&game);
        // перед запуском — копия в профиль
        assert_eq!(sync_for_launch(&paths, &game).unwrap(), None);
        assert_eq!(read(&gf).unwrap(), load(&paths));
        // игра ничего не меняла — ничего не берём
        assert_eq!(adopt_game_copy(&paths, &game).unwrap(), None);
        // игра записала более старый список — пропускаем
        std::fs::write(&gf, r#"{"schema":1,"updatedAt":900,"friends":[{"name":"Old"}]}"#).unwrap();
        assert_eq!(adopt_game_copy(&paths, &game).unwrap(), None);
        // испорченный файл — пропускаем
        std::fs::write(&gf, r#"{"schema":1,"updatedAt":99999,"friends":"x"}"#).unwrap();
        assert_eq!(adopt_game_copy(&paths, &game).unwrap(), None);
        // новее и допустимый — берём, лаунчер сохраняет у себя
        std::fs::write(&gf, r#"{"schema":1,"updatedAt":2000,"friends":[{"name":"Alex"},{"name":"Kai"},{"name":"x"}]}"#)
            .unwrap();
        let got = adopt_game_copy(&paths, &game).unwrap().unwrap();
        assert_eq!(got.updated_at, 2000);
        assert_eq!(got.friends.len(), 2);
        assert_eq!(load(&paths), got);
        assert_eq!(adopt_game_copy(&paths, &game).unwrap(), None);
    }

    #[test]
    fn no_own_file_lets_the_mod_migrate() {
        let (_d, paths, game) = setup("friends-migrate");
        sync_for_launch(&paths, &game).unwrap();
        assert!(!game_file(&game).exists());
        // мод перенёс друзей из config.json — после выхода берём их
        std::fs::create_dir_all(config_dir(&game)).unwrap();
        std::fs::write(game_file(&game), r#"{"schema":1,"updatedAt":0,"friends":[{"name":"Alex"}]}"#).unwrap();
        let got = adopt_game_copy(&paths, &game).unwrap().unwrap();
        assert_eq!(got.friends[0].name, "Alex");
        assert!(file(&paths).exists());
    }
}
