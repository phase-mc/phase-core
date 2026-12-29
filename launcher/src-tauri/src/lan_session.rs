//! Комната Phase LAN на этом компьютере и приглашения.
//!
//! Phase LAN пишет `%LOCALAPPDATA%\Phase\session.json`, пока открыта комната или есть связь с миром
//! друга. Лаунчер только читает файл: по нему видны ссылка-приглашение хоста и адрес мира у гостя.
//! Приглашение открывает сам Phase LAN: он спрашивает согласие и устанавливает связь.

use crate::error::{ApiError, ApiResult};
use crate::lan;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

pub const FILE: &str = "session.json";
const SCHEMA: u32 = 1;
/// Phase LAN обновляет файл раз в 30 секунд: старше — программа закрылась или упала.
const MAX_AGE_MS: i64 = 90_000;
const MAX_BYTES: u64 = 16 * 1024;
const MAX_TEXT: usize = 64;
/// Приглашение длиннее не бывает: ссылка с кодом — около 45 знаков.
const MAX_INVITE: usize = 200;
/// Знаки кода комнаты: Crockford base32 без `0` и `1`.
const CODE_ALPHABET: &str = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
const CODE_LEN: usize = 6;

#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "snake_case")]
pub enum InviteState {
    /// Код ещё выдаётся.
    #[default]
    Pending,
    Ready,
    /// Сервис кодов не ответил, Phase LAN пробует снова.
    Unavailable,
    /// Комната только для этого компьютера.
    Off,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(tag = "role", rename_all = "snake_case", rename_all_fields = "camelCase")]
pub enum LanSession {
    Host {
        code: Option<String>,
        link: Option<String>,
        invite: InviteState,
        /// Хозяин вышел из мира: комната ждёт его с тем же кодом.
        world_open: bool,
        players: u32,
        max_players: u32,
        waiting: u32,
    },
    Guest {
        online: bool,
        /// Куда входит игра: `127.0.0.1:порт`.
        address: String,
        world: String,
        mc_version: Option<String>,
        host_name: Option<String>,
    },
}

#[derive(Deserialize)]
struct Raw {
    schema: u32,
    updated_at: i64,
    role: String,
    #[serde(default)]
    code: Option<String>,
    #[serde(default)]
    code_state: Option<String>,
    #[serde(default)]
    world_open: Option<bool>,
    #[serde(default)]
    players: u32,
    #[serde(default)]
    max_players: u32,
    #[serde(default)]
    waiting: u32,
    #[serde(default)]
    online: bool,
    #[serde(default)]
    port: Option<u16>,
    #[serde(default)]
    world: String,
    #[serde(default)]
    game_version: Option<String>,
    #[serde(default)]
    host_name: Option<String>,
}

/// Код к виду `K7F-2QX`: регистр, пробелы и дефисы не важны.
pub fn normalize_code(input: &str) -> Option<String> {
    let mut code = String::with_capacity(CODE_LEN + 1);
    for c in input.trim().chars().filter(|c| *c != '-' && !c.is_whitespace()) {
        let c = c.to_ascii_uppercase();
        if !CODE_ALPHABET.contains(c) || code.len() > CODE_LEN {
            return None;
        }
        if code.len() == CODE_LEN / 2 {
            code.push('-');
        }
        code.push(c);
    }
    (code.len() == CODE_LEN + 1).then_some(code)
}

/// Ссылка для чата: страница сайта открывает Phase LAN у друга с готовым кодом.
/// Код стоит после `#`: браузер не отправляет его на сервер.
pub fn invite_link(code: &str) -> String {
    format!("{}/join/#{code}", lan::SITE_URL)
}

/// Код из того, что вставил игрок: сам код, ссылка с сайта или `phase://join/…`.
pub fn code_from_invite(input: &str) -> Option<String> {
    let input = input.trim();
    if input.len() > MAX_INVITE {
        return None;
    }
    if let Some(code) = normalize_code(input) {
        return Some(code);
    }
    if let Some(rest) = strip_prefix_ignore_case(input, "phase://join/") {
        return normalize_code(rest.trim_end_matches('/'));
    }
    let rest = strip_prefix_ignore_case(input, lan::SITE_URL)?;
    let (path, code) = rest.split_once('#')?;
    let page = path.strip_suffix('/').unwrap_or(path);
    matches!(page, "/join" | "/ru/join" | "/en/join" | "/tr/join")
        .then(|| normalize_code(&code.replace("%2D", "-").replace("%2d", "-")))
        .flatten()
}

fn strip_prefix_ignore_case<'a>(text: &'a str, prefix: &str) -> Option<&'a str> {
    let head = text.get(..prefix.len())?;
    head.eq_ignore_ascii_case(prefix).then(|| &text[prefix.len()..])
}

/// Имя мира и ник приходят от чужого компьютера: без управляющих знаков и не длиннее строки.
fn clean(text: &str) -> String {
    let kept: String = text.chars().filter(|c| !c.is_control()).take(MAX_TEXT).collect();
    kept.trim().to_string()
}

fn clean_some(text: Option<String>) -> Option<String> {
    text.map(|t| clean(&t)).filter(|t| !t.is_empty())
}

/// `None` — файл чужого формата, устарел или повреждён: комнаты нет.
pub fn parse(text: &str, now: i64) -> Option<LanSession> {
    let raw: Raw = serde_json::from_str(text).ok()?;
    if raw.schema != SCHEMA || (now - raw.updated_at).abs() > MAX_AGE_MS {
        return None;
    }
    match raw.role.as_str() {
        "host" => {
            let code = raw.code.as_deref().and_then(normalize_code);
            let invite = match raw.code_state.as_deref() {
                Some("ready") if code.is_some() => InviteState::Ready,
                Some("unavailable") => InviteState::Unavailable,
                Some("off") => InviteState::Off,
                _ => InviteState::Pending,
            };
            let code = code.filter(|_| invite == InviteState::Ready);
            Some(LanSession::Host {
                link: code.as_deref().map(invite_link),
                code,
                invite,
                world_open: raw.world_open.unwrap_or(true),
                players: raw.players,
                max_players: raw.max_players,
                waiting: raw.waiting,
            })
        }
        "guest" => Some(LanSession::Guest {
            online: raw.online,
            address: format!("127.0.0.1:{}", raw.port.filter(|p| *p > 0)?),
            world: clean(&raw.world),
            mc_version: clean_some(raw.game_version),
            host_name: clean_some(raw.host_name),
        }),
        _ => None,
    }
}

fn file() -> Option<PathBuf> {
    std::env::var_os("LOCALAPPDATA").map(|d| PathBuf::from(d).join("Phase").join(FILE))
}

fn read_from(path: &Path, now: i64) -> Option<LanSession> {
    if std::fs::metadata(path).ok()?.len() > MAX_BYTES {
        return None;
    }
    parse(&std::fs::read_to_string(path).ok()?, now)
}

pub fn read() -> Option<LanSession> {
    if !cfg!(windows) {
        return None;
    }
    read_from(&file()?, crate::util::now_ms())
}

/// Аргумент для `Phase.exe`: приглашение откроется в его окне с готовым кодом.
pub fn join_argument(invite: &str) -> ApiResult<String> {
    code_from_invite(invite)
        .map(|code| format!("phase://join/{code}"))
        .ok_or_else(|| ApiError::invalid_input("Это не похоже на приглашение Phase LAN"))
}

#[cfg(test)]
mod tests {
    use super::*;

    const NOW: i64 = 1_798_550_000_000;

    fn host(code: &str, state: &str) -> String {
        format!(
            r#"{{"schema":1,"updated_at":{NOW},"role":"host","code":{code},"code_state":"{state}","port":51234,"players":2,"max_players":8,"waiting":1}}"#
        )
    }

    #[test]
    fn host_room_becomes_an_invite() {
        assert_eq!(
            parse(&host("\"K7F-2QX\"", "ready"), NOW + 5_000),
            Some(LanSession::Host {
                code: Some("K7F-2QX".into()),
                link: Some("https://phase.yeskendir.com/join/#K7F-2QX".into()),
                invite: InviteState::Ready,
                world_open: true,
                players: 2,
                max_players: 8,
                waiting: 1,
            })
        );
    }

    #[test]
    fn no_link_without_a_working_code() {
        for (code, state, expected) in [
            ("null", "pending", InviteState::Pending),
            ("null", "ready", InviteState::Pending),
            ("\"<b>\"", "ready", InviteState::Pending),
            ("null", "unavailable", InviteState::Unavailable),
            ("\"K7F-2QX\"", "off", InviteState::Off),
            ("null", "new_state", InviteState::Pending),
        ] {
            let Some(LanSession::Host { code: c, link, invite, .. }) = parse(&host(code, state), NOW) else {
                panic!("{state}");
            };
            assert_eq!((c, link, invite), (None, None, expected), "{code} {state}");
        }
    }

    #[test]
    fn friend_world_is_an_address_on_this_computer() {
        let text = format!(
            r#"{{"schema":1,"updated_at":{NOW},"role":"guest","online":true,"port":25570,"world":"Наш\u0007 мир","game_version":"1.21.1","host_name":" "}}"#
        );
        assert_eq!(
            parse(&text, NOW),
            Some(LanSession::Guest {
                online: true,
                address: "127.0.0.1:25570".into(),
                world: "Наш мир".into(),
                mc_version: Some("1.21.1".into()),
                host_name: None,
            })
        );
        assert!(crate::launch::valid_server_address("127.0.0.1:25570"));
        assert_eq!(parse(&text.replace("25570", "0"), NOW), None);
        assert_eq!(parse(&text.replace("25570", "70000"), NOW), None);
    }

    /// Both files as Phase LAN wrote them in a real session of two copies.
    #[test]
    fn files_of_a_real_session() {
        let host = "{\n  \"schema\": 1,\n  \"updated_at\": 1798526657034,\n  \"role\": \"host\",\n  \"code\": \"FAD-EY7\",\n  \"code_state\": \"ready\",\n  \"port\": 58845,\n  \"world_open\": false,\n  \"players\": 2,\n  \"max_players\": 8,\n  \"waiting\": 0\n}";
        assert_eq!(
            parse(host, 1_798_526_660_000),
            Some(LanSession::Host {
                code: Some("FAD-EY7".into()),
                link: Some("https://phase.yeskendir.com/join/#FAD-EY7".into()),
                invite: InviteState::Ready,
                world_open: false,
                players: 2,
                max_players: 8,
                waiting: 0,
            })
        );
        let guest = "{\n  \"schema\": 1,\n  \"updated_at\": 1798526656581,\n  \"role\": \"guest\",\n  \"online\": true,\n  \"port\": 49672,\n  \"world\": \"phasecore - Phase\",\n  \"game_version\": \"1.21.1\",\n  \"host_name\": \"Steve\"\n}";
        assert_eq!(
            parse(guest, 1_798_526_660_000),
            Some(LanSession::Guest {
                online: true,
                address: "127.0.0.1:49672".into(),
                world: "phasecore - Phase".into(),
                mc_version: Some("1.21.1".into()),
                host_name: Some("Steve".into()),
            })
        );
    }

    #[test]
    fn stale_foreign_and_broken_files_mean_no_room() {
        let fresh = host("\"K7F-2QX\"", "ready");
        assert!(parse(&fresh, NOW + 90_000).is_some());
        assert_eq!(parse(&fresh, NOW + 90_001), None, "Phase LAN закрылся");
        assert_eq!(parse(&fresh, NOW - 90_001), None, "часы убежали");
        assert_eq!(parse(&fresh.replace("\"schema\":1", "\"schema\":2"), NOW), None);
        assert_eq!(parse(&fresh.replace("\"host\"", "\"other\""), NOW), None);
        for bad in ["", "{", "[]", "null"] {
            assert_eq!(parse(bad, NOW), None);
        }
    }

    #[test]
    fn reads_only_small_files() {
        let dir = crate::util::TempDir::new("lan-session");
        let path = dir.path().join(FILE);
        assert_eq!(read_from(&path, NOW), None);
        std::fs::write(&path, host("\"K7F-2QX\"", "ready")).unwrap();
        assert!(read_from(&path, NOW).is_some());
        std::fs::write(&path, format!("{}{}", host("null", "pending"), " ".repeat(20_000))).unwrap();
        assert_eq!(read_from(&path, NOW), None);
    }

    #[test]
    fn invites_in_every_form() {
        for text in [
            "K7F-2QX",
            " k7f2qx ",
            "k7f 2qx",
            "phase://join/K7F-2QX",
            "PHASE://JOIN/k7f2qx/",
            "https://phase.yeskendir.com/join/#K7F-2QX",
            "https://phase.yeskendir.com/ru/join/#k7f2qx",
            "https://phase.yeskendir.com/join#K7F%2D2QX",
        ] {
            assert_eq!(join_argument(text).unwrap(), "phase://join/K7F-2QX", "{text}");
        }
    }

    #[test]
    fn everything_else_is_not_an_invite() {
        let long = "K".repeat(300);
        for text in [
            "",
            "привет",
            "K7F-2QI",
            "K7F-2QXX",
            "K7F-2Q",
            "phase://join/K7F-2QX?t=x",
            "phase://auth/callback",
            "http://phase.yeskendir.com/join/#K7F-2QX",
            "https://phase.yeskendir.com.evil.example/join/#K7F-2QX",
            "https://evil.example/join/#K7F-2QX",
            "https://phase.yeskendir.com/de/join/#K7F-2QX",
            "https://phase.yeskendir.com/join/?code=K7F-2QX",
            "K7F-2QX --autostart",
            long.as_str(),
        ] {
            assert!(join_argument(text).is_err(), "{text}");
        }
    }
}
