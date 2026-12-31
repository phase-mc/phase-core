//! Миры и серверы профиля, «Продолжить», метаданные игры (`.phase/play.json`).

use crate::nbt::{self, Nbt};
use crate::net;
use crate::paths::is_safe_file_name;
use base64::Engine;
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::path::{Path, PathBuf};

const MAX_WORLDS: usize = 300;
const MAX_ICON_BYTES: u64 = 512 << 10;
const MAX_COVER_BYTES: u64 = 1 << 20;
const MAX_SERVERS: usize = 200;
pub const CONTINUE_LIMIT: usize = 20;

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct WorldInfo {
    pub folder: String,
    pub name: String,
    /// Unix-время последней игры, мс.
    pub last_played: i64,
    /// 0 выживание, 1 творческий, 2 приключение, 3 наблюдатель.
    pub game_mode: u8,
    pub hardcore: bool,
    pub day: i64,
    pub version: Option<String>,
    pub icon: Option<String>,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ServerInfo {
    /// Место записи в `servers.dat`: по нему и адресу запись правят.
    pub index: usize,
    pub name: String,
    pub address: String,
    pub icon: Option<String>,
    pub last_joined_at: Option<i64>,
    /// Адрес подходит для `--quickPlayMultiplayer`.
    pub quick_play: bool,
    /// Прямое подключение: в списке игры записи не видно.
    pub hidden: bool,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ContinueItem {
    /// `world` | `server`: то же значение принимает `game_play.quick.kind`.
    pub kind: &'static str,
    /// Папка мира или адрес сервера (для `game_play.quick.target`).
    pub target: String,
    pub name: String,
    pub icon: Option<String>,
    pub cover: Option<String>,
    pub last_played_at: Option<i64>,
    pub game_mode: Option<u8>,
    pub hardcore: Option<bool>,
    pub day: Option<i64>,
    pub version: Option<String>,
    pub address: Option<String>,
    /// Можно войти сразу; `false` — версия профиля этого не умеет, будет обычный запуск.
    pub quick_play: bool,
}

pub fn png_data_url(png: &[u8]) -> String {
    format!("data:image/png;base64,{}", base64::engine::general_purpose::STANDARD.encode(png))
}

pub(crate) fn read_small_png(path: &Path) -> Option<String> {
    let meta = std::fs::symlink_metadata(path).ok()?;
    if !meta.is_file() || meta.len() > MAX_ICON_BYTES {
        return None;
    }
    let bytes = std::fs::read(path).ok()?;
    bytes.starts_with(b"\x89PNG").then(|| png_data_url(&bytes))
}

fn read_cover_png(path: &Path) -> Option<String> {
    let meta = std::fs::symlink_metadata(path).ok()?;
    if !meta.is_file() || meta.len() > MAX_COVER_BYTES {
        return None;
    }
    let bytes = std::fs::read(path).ok()?;
    bytes.starts_with(b"\x89PNG").then(|| png_data_url(&bytes))
}

pub fn parse_level(root: &Nbt) -> Option<(String, i64, u8, bool, i64, Option<String>)> {
    let data = root.get("Data")?;
    let name = data.get("LevelName")?.as_str()?.to_string();
    let last = data.get("LastPlayed").and_then(Nbt::as_i64).unwrap_or(0);
    let mode = data.get("GameType").and_then(Nbt::as_i64).unwrap_or(0).clamp(0, 3) as u8;
    let hardcore = data.get("hardcore").and_then(Nbt::as_i64).unwrap_or(0) != 0;
    let ticks = data
        .get("DayTime")
        .or_else(|| data.get("Time"))
        .and_then(Nbt::as_i64)
        .unwrap_or(0)
        .max(0);
    let version = data
        .get("Version")
        .and_then(|v| v.get("Name"))
        .and_then(Nbt::as_str)
        .map(String::from);
    Some((name, last, mode, hardcore, ticks / 24000 + 1, version))
}

pub fn list_worlds(game_dir: &Path) -> Vec<WorldInfo> {
    let saves = game_dir.join("saves");
    let Ok(entries) = std::fs::read_dir(&saves) else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for entry in entries.flatten() {
        let folder = entry.file_name().to_string_lossy().to_string();
        if !is_safe_file_name(&folder) || !entry.file_type().map(|t| t.is_dir()).unwrap_or(false) {
            continue;
        }
        let dir = entry.path();
        let Ok(root) = nbt::read_file(&dir.join("level.dat")) else {
            continue;
        };
        let Some((name, last_played, game_mode, hardcore, day, version)) = parse_level(&root) else {
            continue;
        };
        out.push(WorldInfo {
            icon: read_small_png(&dir.join("icon.png")),
            folder,
            name,
            last_played,
            game_mode,
            hardcore,
            day,
            version,
        });
        if out.len() >= MAX_WORLDS {
            break;
        }
    }
    out.sort_by(|a, b| b.last_played.cmp(&a.last_played).then_with(|| a.folder.cmp(&b.folder)));
    out
}

// ---------- метаданные игры ----------

#[derive(Serialize, Deserialize, Debug, Clone, Default, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct PlayMeta {
    /// Адрес сервера (нижний регистр) → время последнего входа через лаунчер, мс.
    pub joins: BTreeMap<String, i64>,
    /// Конец последнего запуска без падения, мс.
    pub last_ok_at: Option<i64>,
}

fn meta_path(game_dir: &Path) -> PathBuf {
    game_dir.join(".phase").join("play.json")
}

impl PlayMeta {
    pub fn load(game_dir: &Path) -> Self {
        std::fs::read_to_string(meta_path(game_dir))
            .ok()
            .and_then(|t| serde_json::from_str(&t).ok())
            .unwrap_or_default()
    }
    pub fn save(&self, game_dir: &Path) -> anyhow::Result<()> {
        net::write_atomic(&meta_path(game_dir), serde_json::to_string_pretty(self)?.as_bytes())
    }
}

pub fn record_join(game_dir: &Path, address: &str, now: i64) {
    let mut m = PlayMeta::load(game_dir);
    m.joins.insert(address.to_ascii_lowercase(), now);
    if m.joins.len() > 100 {
        let oldest = m.joins.iter().min_by_key(|(_, t)| **t).map(|(k, _)| k.clone());
        if let Some(k) = oldest {
            m.joins.remove(&k);
        }
    }
    let _ = m.save(game_dir);
}

pub fn record_ok(game_dir: &Path, now: i64) {
    let mut m = PlayMeta::load(game_dir);
    m.last_ok_at = Some(now);
    let _ = m.save(game_dir);
}

// ---------- серверы ----------

fn icon_data_url(raw: &str) -> Option<String> {
    let clean: String = raw.chars().filter(|c| !c.is_whitespace()).collect();
    let ok = !clean.is_empty()
        && clean.len() <= (MAX_ICON_BYTES as usize) * 4 / 3
        && clean.bytes().all(|b| b.is_ascii_alphanumeric() || matches!(b, b'+' | b'/' | b'='));
    if !ok {
        return None;
    }
    let bytes = base64::engine::general_purpose::STANDARD.decode(&clean).ok()?;
    bytes.starts_with(b"\x89PNG").then(|| png_data_url(&bytes))
}

pub fn parse_servers(root: &Nbt, joins: &BTreeMap<String, i64>) -> Vec<ServerInfo> {
    let Some(list) = root.get("servers").and_then(Nbt::as_list) else {
        return Vec::new();
    };
    list.iter()
        .enumerate()
        .filter_map(|(index, s)| {
            let address = s.get("ip")?.as_str()?.trim().to_string();
            if address.is_empty() || address.len() > 255 || address.chars().any(|c| c.is_control()) {
                return None;
            }
            let name = s
                .get("name")
                .and_then(Nbt::as_str)
                .map(|n| n.trim().to_string())
                .filter(|n| !n.is_empty())
                .unwrap_or_else(|| address.clone());
            Some(ServerInfo {
                index,
                hidden: s.get("hidden").and_then(Nbt::as_i64).unwrap_or(0) != 0,
                icon: s.get("icon").and_then(Nbt::as_str).and_then(icon_data_url),
                last_joined_at: joins.get(&address.to_ascii_lowercase()).copied(),
                quick_play: crate::launch::valid_server_address(&address),
                name,
                address,
            })
        })
        .take(MAX_SERVERS)
        .collect()
}

pub fn list_servers(game_dir: &Path) -> Vec<ServerInfo> {
    let Ok(root) = nbt::read_file(&game_dir.join("servers.dat")) else {
        return Vec::new();
    };
    parse_servers(&root, &PlayMeta::load(game_dir).joins)
}

// ---------- «Продолжить» ----------

pub fn make_continue(worlds: Vec<WorldInfo>, servers: Vec<ServerInfo>) -> Vec<ContinueItem> {
    let mut items: Vec<ContinueItem> = worlds
        .into_iter()
        .map(|w| ContinueItem {
            kind: "world",
            target: w.folder,
            name: w.name,
            icon: w.icon,
            cover: None,
            last_played_at: Some(w.last_played),
            game_mode: Some(w.game_mode),
            hardcore: Some(w.hardcore),
            day: Some(w.day),
            version: w.version,
            address: None,
            quick_play: true,
        })
        .collect();
    items.extend(servers.into_iter().filter(|s| s.quick_play).map(|s| ContinueItem {
        kind: "server",
        target: s.address.clone(),
        name: s.name,
        icon: s.icon,
        cover: None,
        last_played_at: s.last_joined_at,
        game_mode: None,
        hardcore: None,
        day: None,
        version: None,
        address: Some(s.address),
        quick_play: true,
    }));
    // Со временем — по убыванию; без времени (серверы) — после, в исходном порядке.
    items.sort_by(|a, b| match (a.last_played_at, b.last_played_at) {
        (Some(x), Some(y)) => y.cmp(&x),
        (Some(_), None) => std::cmp::Ordering::Less,
        (None, Some(_)) => std::cmp::Ordering::Greater,
        (None, None) => std::cmp::Ordering::Equal,
    });
    items.truncate(CONTINUE_LIMIT);
    items
}

pub fn continue_list(game_dir: &Path) -> Vec<ContinueItem> {
    let mut items = make_continue(list_worlds(game_dir), list_servers(game_dir));
    fill_covers(game_dir, &mut items);
    items
}

/// Обложки читаются только для миров из уже обрезанного списка «Продолжить».
fn fill_covers(game_dir: &Path, items: &mut [ContinueItem]) {
    for it in items.iter_mut().filter(|i| i.kind == "world") {
        if is_safe_file_name(&it.target) {
            let path = game_dir.join("saves").join(&it.target).join("phase-cover.png");
            it.cover = read_cover_png(&path);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::nbt::tests::{named, s};
    use crate::util::TempDir;

    fn level_dat(name: &str, last: i64, mode: i32, daytime: i64) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 10, "Data");
        named(&mut b, 8, "LevelName");
        s(&mut b, name);
        named(&mut b, 4, "LastPlayed");
        b.extend(last.to_be_bytes());
        named(&mut b, 3, "GameType");
        b.extend(mode.to_be_bytes());
        named(&mut b, 1, "hardcore");
        b.push(0);
        named(&mut b, 4, "DayTime");
        b.extend(daytime.to_be_bytes());
        named(&mut b, 10, "Version");
        named(&mut b, 8, "Name");
        s(&mut b, "1.21.1");
        b.push(0);
        b.push(0);
        b.push(0);
        b
    }

    fn servers_dat(entries: &[(&str, &str, Option<&str>)]) -> Vec<u8> {
        let mut b = Vec::new();
        named(&mut b, 10, "");
        named(&mut b, 9, "servers");
        b.push(10);
        b.extend((entries.len() as i32).to_be_bytes());
        for (name, ip, icon) in entries {
            named(&mut b, 8, "name");
            s(&mut b, name);
            named(&mut b, 8, "ip");
            s(&mut b, ip);
            if let Some(i) = icon {
                named(&mut b, 8, "icon");
                s(&mut b, i);
            }
            b.push(0);
        }
        b.push(0);
        b
    }

    #[test]
    fn lists_worlds_sorted_and_skips_broken() {
        let d = TempDir::new("worlds");
        let saves = d.path().join("saves");
        for (folder, name, last, daytime) in [("old", "Старый", 100, 0), ("new", "Новый", 900, 24000 * 96 + 5)] {
            let dir = saves.join(folder);
            std::fs::create_dir_all(&dir).unwrap();
            std::fs::write(dir.join("level.dat"), level_dat(name, last, 1, daytime)).unwrap();
        }
        let broken = saves.join("broken");
        std::fs::create_dir_all(&broken).unwrap();
        std::fs::write(broken.join("level.dat"), b"garbage").unwrap();
        std::fs::create_dir_all(saves.join("empty")).unwrap();
        std::fs::write(saves.join("file.txt"), b"x").unwrap();
        let png = b"\x89PNG\r\n\x1a\nxxxx";
        std::fs::write(saves.join("new").join("icon.png"), png).unwrap();
        std::fs::write(saves.join("new").join("phase-cover.png"), png).unwrap();
        let mut big = png.to_vec();
        big.resize((MAX_COVER_BYTES + 1) as usize, 0);
        std::fs::write(saves.join("old").join("phase-cover.png"), big).unwrap();

        let w = list_worlds(d.path());
        assert_eq!(w.len(), 2);
        assert_eq!(w[0].folder, "new");
        assert_eq!(w[0].name, "Новый");
        assert_eq!(w[0].game_mode, 1);
        assert_eq!(w[0].day, 97);
        assert_eq!(w[0].version.as_deref(), Some("1.21.1"));
        assert!(w[0].icon.as_ref().unwrap().starts_with("data:image/png;base64,"));
        assert_eq!(w[1].day, 1);
        assert!(w[1].icon.is_none());
        assert!(list_worlds(&d.path().join("nope")).is_empty());

        let items = continue_list(d.path());
        let by = |t: &str| items.iter().find(|i| i.target == t).unwrap();
        assert!(by("new").cover.as_ref().unwrap().starts_with("data:image/png;base64,"));
        assert!(by("old").cover.is_none());
    }

    #[test]
    fn parses_servers_with_join_times() {
        let png = base64::engine::general_purpose::STANDARD.encode(b"\x89PNG\r\n\x1a\nabc");
        let raw = servers_dat(&[
            ("Мой", "Play.Example.com:25566", Some(&png)),
            ("", "other.net", None),
            ("Плохой", "bad host!", Some("***")),
        ]);
        let root = nbt::parse(&raw).unwrap();
        let joins = BTreeMap::from([("play.example.com:25566".to_string(), 42)]);
        let v = parse_servers(&root, &joins);
        assert_eq!(v.len(), 3);
        assert_eq!(v[0].last_joined_at, Some(42));
        assert!(v[0].icon.is_some() && v[0].quick_play);
        assert_eq!(v[1].name, "other.net");
        assert!(v[1].icon.is_none() && v[1].last_joined_at.is_none());
        assert!(!v[2].quick_play && v[2].icon.is_none());
    }

    #[test]
    fn continue_orders_by_time_then_servers_in_file_order() {
        let world = |f: &str, t: i64| WorldInfo {
            folder: f.into(),
            name: f.into(),
            last_played: t,
            game_mode: 0,
            hardcore: false,
            day: 1,
            version: None,
            icon: None,
        };
        let server = |a: &str, t: Option<i64>| ServerInfo {
            index: 0,
            hidden: false,
            name: a.into(),
            address: a.into(),
            icon: None,
            last_joined_at: t,
            quick_play: true,
        };
        let items = make_continue(
            vec![world("a", 100), world("b", 300)],
            vec![server("s1.net", None), server("s2.net", Some(200)), server("s3.net", None)],
        );
        let order: Vec<_> = items.iter().map(|i| i.target.as_str()).collect();
        assert_eq!(order, ["b", "s2.net", "a", "s1.net", "s3.net"]);
        assert_eq!(items[0].kind, "world");
        assert_eq!(items[1].kind, "server");
    }

    #[test]
    fn play_meta_roundtrip() {
        let d = TempDir::new("playmeta");
        assert_eq!(PlayMeta::load(d.path()), PlayMeta::default());
        record_join(d.path(), "Play.Example.com", 5);
        record_ok(d.path(), 9);
        let m = PlayMeta::load(d.path());
        assert_eq!(m.joins.get("play.example.com"), Some(&5));
        assert_eq!(m.last_ok_at, Some(9));
    }
}
