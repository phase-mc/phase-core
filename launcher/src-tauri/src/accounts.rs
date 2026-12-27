//! Аккаунты: оффлайн-ники с UUID и лицензии Microsoft.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::settings::{valid_nick, Account, AccountKind, Settings};

/// Оффлайн-UUID как в Java `UUID.nameUUIDFromBytes("OfflinePlayer:" + nick)`.
pub fn offline_uuid(nick: &str) -> String {
    let mut b = md5::compute(format!("OfflinePlayer:{nick}").as_bytes()).0;
    b[6] = (b[6] & 0x0f) | 0x30; // версия 3
    b[8] = (b[8] & 0x3f) | 0x80; // вариант RFC 4122
    let h = crate::net::hex(&b);
    format!(
        "{}-{}-{}-{}-{}",
        &h[0..8],
        &h[8..12],
        &h[12..16],
        &h[16..20],
        &h[20..32]
    )
}

pub fn add(s: &mut Settings, nick: &str, now_ms: i64) -> ApiResult<()> {
    let nick = nick.trim();
    if !valid_nick(nick) {
        return Err(ApiError::new(
            ErrorCode::InvalidNick,
            "Ник: 3–16 символов, латиница, цифры и _",
        ));
    }
    if s.accounts.iter().any(|a| a.nick.eq_ignore_ascii_case(nick)) {
        return Err(ApiError::invalid_input("Такой аккаунт уже есть"));
    }
    s.accounts.push(Account {
        nick: nick.to_string(),
        uuid: offline_uuid(nick),
        added_at: now_ms,
        kind: AccountKind::Offline,
    });
    if s.active_account.is_none() {
        s.active_account = Some(nick.to_string());
    }
    Ok(())
}

/// Лицензия после входа Microsoft: становится активной. Прежняя запись с тем же UUID или ником
/// заменяется — двух одинаковых ников в списке быть не может.
pub fn add_microsoft(s: &mut Settings, nick: &str, uuid: &str, now_ms: i64) {
    let same = |a: &Account| a.uuid == uuid || a.nick.eq_ignore_ascii_case(nick);
    let at = s.accounts.iter().position(same).unwrap_or(s.accounts.len());
    s.accounts.retain(|a| !same(a));
    let account = Account {
        nick: nick.to_string(),
        uuid: uuid.to_string(),
        added_at: now_ms,
        kind: AccountKind::Microsoft,
    };
    s.accounts.insert(at.min(s.accounts.len()), account);
    s.active_account = Some(nick.to_string());
}

/// Игрок сменил ник на сайте Minecraft: обновляем запись, активность сохраняется.
pub fn rename_microsoft(s: &mut Settings, uuid: &str, nick: &str) {
    if s.accounts.iter().any(|a| a.uuid != uuid && a.nick.eq_ignore_ascii_case(nick)) {
        return;
    }
    let Some(a) = s.accounts.iter_mut().find(|a| a.uuid == uuid && a.kind == AccountKind::Microsoft) else {
        return;
    };
    let old = std::mem::replace(&mut a.nick, nick.to_string());
    if s.active_account.as_deref() == Some(old.as_str()) {
        s.active_account = Some(nick.to_string());
    }
}

pub fn remove(s: &mut Settings, nick: &str) -> ApiResult<()> {
    let Some(i) = s.accounts.iter().position(|a| a.nick == nick) else {
        return Err(ApiError::not_found("Аккаунт не найден"));
    };
    s.accounts.remove(i);
    if s.active_account.as_deref() == Some(nick) {
        s.active_account = s.accounts.first().map(|a| a.nick.clone());
    }
    Ok(())
}

pub fn set_active(s: &mut Settings, nick: &str) -> ApiResult<()> {
    if !s.accounts.iter().any(|a| a.nick == nick) {
        return Err(ApiError::not_found("Аккаунт не найден"));
    }
    s.active_account = Some(nick.to_string());
    Ok(())
}

pub fn active(s: &Settings) -> Option<&Account> {
    let nick = s.active_account.as_deref()?;
    s.accounts.iter().find(|a| a.nick == nick)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn offline_uuid_matches_java() {
        assert_eq!(offline_uuid("Notch"), "b50ad385-829d-3141-a216-7e7d7539ba7f");
        let u = offline_uuid("Steve");
        assert_eq!(&u[14..15], "3");
        assert!(matches!(&u[19..20], "8" | "9" | "a" | "b"));
    }

    #[test]
    fn microsoft_replaces_the_same_nick_and_follows_a_rename() {
        let mut s = Settings::default();
        add(&mut s, "Steve", 1).unwrap();
        add(&mut s, "Notch", 1).unwrap();
        add_microsoft(&mut s, "notch", "u1", 2);
        assert_eq!(s.accounts.len(), 2);
        assert_eq!((s.accounts[1].kind, s.accounts[1].uuid.as_str()), (AccountKind::Microsoft, "u1"));
        assert_eq!(s.active_account.as_deref(), Some("notch"));
        add_microsoft(&mut s, "notch", "u1", 3);
        assert_eq!(s.accounts.len(), 2, "повторный вход не создаёт вторую запись");
        rename_microsoft(&mut s, "u1", "Jeb_");
        assert_eq!(s.active_account.as_deref(), Some("Jeb_"));
        rename_microsoft(&mut s, "u1", "steve");
        assert_eq!(s.accounts[1].nick, "Jeb_", "занятый ник не берём");
        assert_eq!(add(&mut s, "jeb_", 4).unwrap_err().code, ErrorCode::InvalidInput);
    }

    #[test]
    fn add_remove_activate() {
        let mut s = Settings::default();
        assert_eq!(add(&mut s, "x", 1).unwrap_err().code, ErrorCode::InvalidNick);
        assert_eq!(add(&mut s, "bad nick", 1).unwrap_err().code, ErrorCode::InvalidNick);
        add(&mut s, " Notch ", 1).unwrap();
        assert_eq!(s.active_account.as_deref(), Some("Notch"));
        assert_eq!(s.accounts[0].uuid, "b50ad385-829d-3141-a216-7e7d7539ba7f");
        assert_eq!(add(&mut s, "notch", 2).unwrap_err().code, ErrorCode::InvalidInput);
        add(&mut s, "Steve", 3).unwrap();
        assert_eq!(s.active_account.as_deref(), Some("Notch"));
        assert_eq!(set_active(&mut s, "Alex").unwrap_err().code, ErrorCode::NotFound);
        set_active(&mut s, "Steve").unwrap();
        remove(&mut s, "Steve").unwrap();
        assert_eq!(s.active_account.as_deref(), Some("Notch"));
        remove(&mut s, "Notch").unwrap();
        assert_eq!(s.active_account, None);
        assert_eq!(remove(&mut s, "Notch").unwrap_err().code, ErrorCode::NotFound);
    }
}
