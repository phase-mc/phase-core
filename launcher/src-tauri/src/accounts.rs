//! Аккаунты — только лицензии Minecraft. Запись узнаём по UUID: ник можно сменить.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::settings::{is_uuid, Account, Settings};

/// UUID из интерфейса попадает в имена файлов и записей хранилища: пропускаем только его вид.
pub fn check_uuid(uuid: &str) -> ApiResult<()> {
    if is_uuid(uuid) {
        Ok(())
    } else {
        Err(ApiError::invalid_input("Некорректный UUID"))
    }
}

pub fn missing() -> ApiError {
    ApiError::new(ErrorCode::NoAccount, "Войди в аккаунт Microsoft, чтобы играть")
}

fn find<'a>(s: &'a mut Settings, uuid: &str) -> ApiResult<&'a mut Account> {
    s.accounts.iter_mut().find(|a| a.uuid == uuid).ok_or_else(|| ApiError::not_found("Аккаунт не найден"))
}

/// Лицензия после входа: становится активной. Повторный вход обновляет прежнюю запись.
pub fn signed_in(s: &mut Settings, nick: &str, uuid: &str, now_ms: i64) {
    if find(s, uuid).is_err() {
        s.accounts.push(Account { nick: nick.into(), uuid: uuid.into(), added_at: now_ms, needs_login: false });
    }
    confirmed(s, uuid, nick);
    s.active_account = Some(uuid.to_string());
}

/// Вход проверен: он действует, а ник мог смениться на сайте Minecraft.
pub fn confirmed(s: &mut Settings, uuid: &str, nick: &str) {
    if let Ok(a) = find(s, uuid) {
        a.nick = nick.to_string();
        a.needs_login = false;
    }
}

pub fn expired(s: &mut Settings, uuid: &str) {
    if let Ok(a) = find(s, uuid) {
        a.needs_login = true;
    }
}

pub fn remove(s: &mut Settings, uuid: &str) -> ApiResult<()> {
    find(s, uuid)?;
    s.accounts.retain(|a| a.uuid != uuid);
    if s.active_account.as_deref() == Some(uuid) {
        s.active_account = s.accounts.first().map(|a| a.uuid.clone());
    }
    Ok(())
}

pub fn set_active(s: &mut Settings, uuid: &str) -> ApiResult<()> {
    find(s, uuid)?;
    s.active_account = Some(uuid.to_string());
    Ok(())
}

pub fn active(s: &Settings) -> Option<&Account> {
    let uuid = s.active_account.as_deref()?;
    s.accounts.iter().find(|a| a.uuid == uuid)
}

/// UUID аккаунта, который получает прогресс прежнего ника.
pub fn heir(s: &Settings, old_uuid: &str) -> ApiResult<String> {
    check_uuid(old_uuid)?;
    if !s.old_nicks.iter().any(|o| o.uuid == old_uuid) {
        return Err(ApiError::not_found("Прежний ник не найден"));
    }
    let account = active(s).ok_or_else(missing)?;
    if account.needs_login {
        return Err(crate::msauth::expired());
    }
    Ok(account.uuid.clone())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::settings::OldNick;

    const A: &str = "069a79f4-44e9-4726-a5be-fca90e38aaf5";
    const B: &str = "169a79f4-44e9-4726-a5be-fca90e38aaf5";

    fn now(s: &Settings) -> Option<(&str, bool)> {
        active(s).map(|a| (a.nick.as_str(), a.needs_login))
    }

    #[test]
    fn repeated_sign_in_updates_the_same_account() {
        let mut s = Settings::default();
        signed_in(&mut s, "Notch", A, 1);
        signed_in(&mut s, "Alex", B, 2);
        assert_eq!(now(&s), Some(("Alex", false)), "после входа аккаунт активен");
        expired(&mut s, A);
        set_active(&mut s, A).unwrap();
        assert_eq!(now(&s), Some(("Notch", true)));
        signed_in(&mut s, "Notch2", A, 3);
        assert_eq!(now(&s), Some(("Notch2", false)));
        assert_eq!(s.accounts.len(), 2);
        assert_eq!(s.accounts[0].added_at, 1);
        expired(&mut s, A);
        confirmed(&mut s, A, "Notch3");
        assert_eq!(now(&s), Some(("Notch3", false)));
    }

    #[test]
    fn sign_out_picks_the_first_remaining() {
        let mut s = Settings::default();
        signed_in(&mut s, "Notch", A, 1);
        signed_in(&mut s, "Alex", B, 2);
        remove(&mut s, B).unwrap();
        assert_eq!(now(&s), Some(("Notch", false)));
        assert_eq!(remove(&mut s, B).unwrap_err().code, ErrorCode::NotFound);
        assert_eq!(set_active(&mut s, B).unwrap_err().code, ErrorCode::NotFound);
        remove(&mut s, A).unwrap();
        assert_eq!((now(&s), s.active_account.as_ref()), (None, None));
        // Проверка вышедшего аккаунта его не возвращает.
        confirmed(&mut s, A, "Notch");
        expired(&mut s, A);
        assert!(s.accounts.is_empty());
    }

    #[test]
    fn progress_goes_from_a_known_nick_to_a_working_account() {
        let old = "b50ad385-829d-3141-a216-7e7d7539ba7f";
        let mut s = Settings { old_nicks: vec![OldNick { nick: "Notch".into(), uuid: old.into() }], ..Settings::default() };
        let code = |s: &Settings, old: &str| heir(s, old).unwrap_err().code;
        assert_eq!(code(&s, "../x"), ErrorCode::InvalidInput);
        assert_eq!(code(&s, A), ErrorCode::NotFound);
        assert_eq!(code(&s, old), ErrorCode::NoAccount);
        signed_in(&mut s, "Notch", A, 1);
        assert_eq!(heir(&s, old).unwrap(), A);
        expired(&mut s, A);
        assert_eq!(code(&s, old), ErrorCode::AuthExpired);
    }

    #[test]
    fn uuid_from_the_interface_is_checked() {
        check_uuid(A).unwrap();
        assert_eq!(check_uuid("../../../../../../../../../../../../").unwrap_err().code, ErrorCode::InvalidInput);
    }
}
