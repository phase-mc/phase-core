//! Лицензия и аккаунты: вход, выход, тихая проверка при старте лаунчера и допуск к запуску игры.
//! Сам обмен с Microsoft и Minecraft — в `msauth.rs`.

use crate::accounts;
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::msauth::{self, Endpoints, LoginStep, Session, Want};
use crate::settings::{Account, Settings};
use crate::state::AppState;
use std::time::Instant;

/// С чем запускать игру. Без токена — связи нет, но лицензию недавно подтверждали.
#[derive(PartialEq)]
pub struct Access {
    pub nick: String,
    pub token: Option<String>,
}

// Токен не должен попасть в журнал через `{:?}`.
impl std::fmt::Debug for Access {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "Access({}, токен: {})", self.nick, self.token.is_some())
    }
}

/// Вход в браузере: аккаунт записан и активен, прежняя его запись обновлена.
pub async fn sign_in(
    state: &AppState,
    ep: &Endpoints,
    id: &str,
    now_ms: i64,
    on: &(dyn Fn(LoginStep) + Send + Sync),
) -> ApiResult<Settings> {
    let lang = state.settings_snapshot().language;
    let (session, _turn) = msauth::login(&state.client, ep, id, lang, now_ms, on).await?;
    let saved = state.update_settings(|s| {
        accounts::signed_in(s, &session.nick, &session.uuid, now_ms);
        Ok(())
    });
    if saved.is_err() && !state.settings_snapshot().accounts.iter().any(|a| a.uuid == session.uuid) {
        // Записи нет, значит, и выйти из аккаунта будет нельзя: токен не оставляем.
        let _ = msauth::forget(&session.uuid);
    }
    Ok(saved?.1)
}

/// Выход: токен, время подтверждения и запись.
pub fn sign_out(state: &AppState, uuid: &str) -> ApiResult<Settings> {
    accounts::check_uuid(uuid)?;
    accounts::remove(&mut state.settings_snapshot(), uuid)?;
    msauth::forget(uuid)?;
    Ok(state.update_settings(|s| accounts::remove(s, uuid))?.1)
}

/// Тихая проверка активного аккаунта. Ошибку видно только по его записи.
pub async fn refresh(state: &AppState, ep: &Endpoints, id: Option<&str>, now_ms: i64) -> Settings {
    let asked = Instant::now();
    let active = accounts::active(&state.settings_snapshot()).map(|a| a.uuid.clone());
    if let (Some(id), Some(uuid)) = (id, active) {
        let _ = check(state, ep, id, &uuid, Want::CheckedSince(asked), now_ms).await;
    }
    state.settings_snapshot()
}

/// Проверка по очереди; итог записан в настройки раньше, чем аккаунтом займётся следующий запрос.
async fn check(state: &AppState, ep: &Endpoints, id: &str, uuid: &str, want: Want, now_ms: i64) -> ApiResult<Session> {
    let _turn = msauth::turn(uuid).await;
    let result = msauth::session(&state.client, ep, id, uuid, want, now_ms).await;
    let mut next = state.settings_snapshot();
    let apply = |s: &mut Settings| match &result {
        Ok(session) => accounts::confirmed(s, uuid, &session.nick),
        Err(e) if e.code == ErrorCode::AuthExpired => accounts::expired(s, uuid),
        Err(_) => {}
    };
    apply(&mut next);
    if next.accounts != state.settings_snapshot().accounts {
        // Не записалось на диск — проверим ещё раз при следующем запуске.
        let _ = state.update_settings(|s| {
            apply(s);
            Ok(())
        });
    }
    result
}

/// Можно ли запускать игру с этим аккаунтом. Без связи — только если лицензию недавно подтверждали
/// и вход не признан устаревшим; любая другая ошибка запуск останавливает.
pub async fn for_launch(state: &AppState, ep: &Endpoints, id: Option<&str>, account: &Account, now_ms: i64) -> ApiResult<Access> {
    let id = id.ok_or_else(msauth::no_client_id)?;
    match check(state, ep, id, &account.uuid, Want::Valid, now_ms).await {
        Ok(s) => Ok(Access { nick: s.nick, token: Some(s.access_token) }),
        Err(e) if e.code == ErrorCode::Network => {
            let needs_login = state.settings_snapshot().accounts.iter().any(|a| a.uuid == account.uuid && a.needs_login);
            if needs_login {
                Err(msauth::expired())
            } else if msauth::recently_confirmed(&account.uuid, now_ms) {
                Ok(Access { nick: account.nick.clone(), token: None })
            } else {
                Err(ApiError::new(
                    ErrorCode::AuthRecheck,
                    "Нет связи, а лицензию не подтверждали больше 30 дней. Подключись к интернету и запусти ещё раз",
                ))
            }
        }
        Err(e) => Err(e),
    }
}

#[cfg(all(test, windows))]
mod tests {
    use super::*;
    use crate::msauth::tests::{browser, client, fake, slow, stored, watched, Reply, GAME, ONE_LOGIN, OWNED, XBOX};
    use crate::msauth::StepName;
    use crate::paths::Paths;
    use crate::util::TempDir;
    use std::sync::atomic::{AtomicU32, Ordering};
    use std::sync::Mutex;
    use std::time::Duration;

    const DAY: i64 = 86_400_000;
    const NOW: i64 = 1_798_761_600_000;
    const TOKENS: &str = r#"{"access_token":"secret-ms","refresh_token":"secret-r2"}"#;
    const BEDROCK: &str = r#"{"items":[{"name":"product_minecraft_bedrock"},{"name":"game_minecraft_bedrock"}]}"#;
    const PASS: &str = r#"{"items":[{"name":"product_game_pass_pc"}]}"#;

    /// Лаунчер во временной папке и аккаунт со своим UUID: настоящий вход в хранилище не задет.
    struct Desk {
        dir: TempDir,
        state: AppState,
        uuid: String,
    }

    impl Drop for Desk {
        fn drop(&mut self) {
            let _ = msauth::forget(&self.uuid);
        }
    }

    impl Desk {
        /// Без аккаунта.
        fn empty() -> Self {
            static N: AtomicU32 = AtomicU32::new(0);
            let dir = TempDir::new("license");
            let state = AppState::load(Paths::new(dir.path().to_path_buf()), client()).unwrap();
            let uuid = format!("{:08x}-0000-4000-8000-{:012x}", std::process::id(), N.fetch_add(1, Ordering::Relaxed));
            Self { dir, state, uuid }
        }
        /// С аккаунтом, токеном `secret-r1` и временем подтверждения.
        fn signed_in(confirmed: Option<i64>) -> Self {
            let d = Self::empty();
            d.state.update_settings(|s| { accounts::signed_in(s, "Steve", &d.uuid, 1); Ok(()) }).unwrap();
            stored::put(&d.uuid, "secret-r1", confirmed);
            d
        }
        fn profile(&self, nick: &str) -> String {
            format!(r#"{{"id":"{}","name":"{nick}"}}"#, self.uuid.replace('-', ""))
        }
        fn account(&self) -> Account {
            accounts::active(&self.state.settings_snapshot()).unwrap().clone()
        }
        async fn launch(&self, ep: &Endpoints, now: i64) -> Result<Access, ErrorCode> {
            let r = for_launch(&self.state, ep, Some("app-id"), &self.account(), now).await;
            r.map_err(|e| {
                assert!(!e.message.contains("secret"), "{}", e.message);
                e.code
            })
        }
        async fn refresh(&self, ep: &Endpoints, now: i64) -> Settings {
            refresh(&self.state, ep, Some("app-id"), now).await
        }
        fn file(&self) -> String {
            std::fs::read_to_string(self.dir.path().join("settings.json")).unwrap()
        }
    }

    /// Ответы до покупки включительно, дальше — `rest`.
    fn chain<'a>(store: &'a str, rest: &[(u16, &'a str)]) -> Vec<(u16, &'a str)> {
        [&[(200, TOKENS), (200, XBOX), (200, XBOX), (200, GAME), (200, store)], rest].concat()
    }

    /// Отказы сервисов и код, который должен увидеть игрок.
    fn refusals() -> Vec<(&'static str, Vec<(u16, &'static str)>, ErrorCode)> {
        vec![
            ("игры нет", chain(r#"{"items":[]}"#, &[]), ErrorCode::AuthNoGame),
            ("только Bedrock", chain(BEDROCK, &[]), ErrorCode::AuthNoGame),
            ("Game Pass без профиля", chain(PASS, &[(404, "{}")]), ErrorCode::AuthNoProfile),
            ("403 при входе", vec![(200, TOKENS), (200, XBOX), (200, XBOX), (403, "secret")], ErrorCode::AuthNotApproved),
            ("403 на покупке", vec![(200, TOKENS), (200, XBOX), (200, XBOX), (200, GAME), (403, "secret")], ErrorCode::AuthNotApproved),
            ("429", vec![(429, "secret")], ErrorCode::Network),
            ("5xx на покупке", vec![(200, TOKENS), (200, XBOX), (200, XBOX), (200, GAME), (503, "secret")], ErrorCode::Network),
            ("обрыв на профиле", chain(OWNED, &[(0, "")]), ErrorCode::Network),
            ("нет Xbox", vec![(200, TOKENS), (200, XBOX), (401, r#"{"XErr":2148916233}"#)], ErrorCode::AuthNoXbox),
            ("отказ Microsoft", vec![(400, r#"{"error":"invalid_grant","error_description":"secret"}"#)], ErrorCode::AuthExpired),
            ("испорченный ответ", vec![(200, r#"{"access_token":"secret"#)], ErrorCode::AuthFailed),
        ]
    }

    #[tokio::test]
    async fn sign_in_adds_an_active_account_and_reports_its_steps() {
        let _one = ONE_LOGIN.lock().await;
        let d = Desk::signed_in(None);
        d.state.update_settings(|s| { accounts::expired(s, &d.uuid); Ok(()) }).unwrap();
        let profile = d.profile("Alex");
        let (ep, server) = fake(chain(OWNED, &[(200, &profile)]));
        let (steps, open) = (Mutex::new(Vec::new()), browser("code=M.C5"));
        let on = |s: LoginStep| {
            steps.lock().unwrap().push((s.step, s.url.is_some()));
            open(s);
        };
        let s = sign_in(&d.state, &ep, "app-id", NOW, &on).await.unwrap();
        server.join().unwrap();
        assert_eq!(steps.into_inner().unwrap(), [(StepName::Browser, true), (StepName::Xbox, false), (StepName::Minecraft, false)]);
        assert_eq!(s.accounts, [Account { nick: "Alex".into(), uuid: d.uuid.clone(), added_at: 1, needs_login: false }]);
        assert_eq!(s.active_account.as_deref(), Some(d.uuid.as_str()));
        assert_eq!(stored::get(&d.uuid), (Some("secret-r2".into()), Some(NOW)));
        assert!(d.file().contains("Alex") && !d.file().contains("secret"));
        // Токен игры уже в памяти: запуск ничего не спрашивает.
        let (nowhere, server) = fake(Vec::<Reply>::new());
        server.join().unwrap();
        let access = d.launch(&nowhere, NOW).await.unwrap();
        assert_eq!(access, Access { nick: "Alex".into(), token: Some("secret-game".into()) });
        assert!(!format!("{access:?}").contains("secret"));
        // Выход стирает всё.
        let s = sign_out(&d.state, &d.uuid).unwrap();
        assert!(s.accounts.is_empty() && s.active_account.is_none());
        assert_eq!(stored::get(&d.uuid), (None, None));
        assert_eq!(sign_out(&d.state, &d.uuid).unwrap_err().code, ErrorCode::NotFound);
        assert_eq!(sign_out(&d.state, "../x").unwrap_err().code, ErrorCode::InvalidInput);
    }

    #[tokio::test]
    async fn failed_sign_in_changes_nothing() {
        let _one = ONE_LOGIN.lock().await;
        let d = Desk::signed_in(Some(NOW - DAY));
        let before = d.state.settings_snapshot();
        for (name, replies, code) in refusals() {
            let (ep, server) = fake(replies);
            let e = sign_in(&d.state, &ep, "app-id", NOW, &browser("code=secret-code")).await.unwrap_err();
            server.join().unwrap();
            assert_eq!(e.code, code, "{name}");
            assert!(!e.message.contains("secret"), "{name}: {}", e.message);
            assert_eq!(d.state.settings_snapshot(), before, "{name}");
            assert_eq!(stored::get(&d.uuid), (Some("secret-r1".into()), Some(NOW - DAY)), "{name}");
        }
    }

    #[tokio::test]
    async fn sign_in_can_be_cancelled_at_every_step() {
        let _one = ONE_LOGIN.lock().await;
        let d = Desk::signed_in(Some(NOW));
        let (before, profile) = (d.state.settings_snapshot(), d.profile("Alex"));
        let all = chain(OWNED, &[(200, &profile)]);
        // 0 — игрок ещё не вошёл в браузере, дальше молчит сервер номер `step`.
        for step in 0..=all.len() {
            let mut replies: Vec<Reply> = all[..step.saturating_sub(1)].iter().map(|r| (*r).into()).collect();
            if step > 0 {
                replies.push(slow(0, "", 500));
            }
            let (ep, seen, _server) = watched(replies);
            let open = browser("code=M.C5");
            let on = |s| if step > 0 { open(s) };
            let stop = async {
                while seen.lock().unwrap().len() < step {
                    tokio::time::sleep(Duration::from_millis(5)).await;
                }
                tokio::time::sleep(Duration::from_millis(20)).await;
                msauth::cancel();
            };
            let both = async { tokio::join!(sign_in(&d.state, &ep, "app-id", NOW, &on), stop).0 };
            let r = tokio::time::timeout(Duration::from_secs(10), both).await.unwrap();
            assert_eq!(r.unwrap_err().code, ErrorCode::AuthCancelled, "шаг {step}");
            assert_eq!(d.state.settings_snapshot(), before, "шаг {step}");
            assert_eq!(stored::get(&d.uuid), (Some("secret-r1".into()), Some(NOW)), "шаг {step}");
        }
    }

    #[tokio::test]
    async fn quiet_check_renews_the_account() {
        let d = Desk::signed_in(None);
        d.state.update_settings(|s| { accounts::expired(s, &d.uuid); Ok(()) }).unwrap();
        let profile = d.profile("Alex");
        let (ep, server) = fake(chain(OWNED, &[(200, &profile)]));
        let s = d.refresh(&ep, NOW).await;
        assert_eq!((s.accounts[0].nick.as_str(), s.accounts[0].needs_login), ("Alex", false));
        assert_eq!(stored::get(&d.uuid), (Some("secret-r2".into()), Some(NOW)));
        assert!(server.join().unwrap()[0].contains("refresh_token=secret-r1"));
        assert!(d.file().contains("Alex") && !d.file().contains("secret"));
        // Следующая проверка — новый запрос, а не токен из памяти.
        let (ep, server) = fake(vec![(400, r#"{"error":"invalid_grant"}"#)]);
        assert!(d.refresh(&ep, NOW).await.accounts[0].needs_login);
        server.join().unwrap();
        assert!(d.file().contains(r#""needsLogin": true"#));
    }

    /// Без аккаунта, без идентификатора приложения и без связи настройки прежние.
    #[tokio::test]
    async fn quiet_check_never_fails() {
        let (ep, server) = fake(vec![(0, "")]);
        let d = Desk::signed_in(Some(NOW - DAY));
        let before = d.state.settings_snapshot();
        assert_eq!(refresh(&d.state, &ep, None, NOW).await, before);
        assert_eq!(Desk::empty().refresh(&ep, NOW).await.accounts, []);
        assert_eq!(d.refresh(&ep, NOW).await, before);
        server.join().unwrap();
        assert_eq!(stored::get(&d.uuid), (Some("secret-r1".into()), Some(NOW - DAY)));
    }

    #[tokio::test]
    async fn without_network_the_game_starts_for_thirty_days() {
        for (confirmed, allowed) in [
            (Some(NOW), true),
            (Some(NOW - 29 * DAY), true),
            (Some(NOW - 30 * DAY), true),
            (Some(NOW - 30 * DAY - 1), false),
            (Some(NOW - 31 * DAY), false),
            (Some(NOW + 1), false),
            (Some(NOW + DAY), false),
            (None, false),
        ] {
            for broken in [(0, ""), (503, ""), (429, "")] {
                let d = Desk::signed_in(confirmed);
                let (ep, server) = fake(vec![broken]);
                let r = d.launch(&ep, NOW).await;
                server.join().unwrap();
                let want = if allowed { Ok(Access { nick: "Steve".into(), token: None }) } else { Err(ErrorCode::AuthRecheck) };
                assert_eq!(r, want, "{confirmed:?} {broken:?}");
                assert_eq!(stored::get(&d.uuid).1, confirmed, "попытка без связи ничего не подтверждает");
            }
        }
    }

    /// Недавнее подтверждение помогает только без связи: любой отказ запуск останавливает.
    #[tokio::test]
    async fn refusals_stop_the_launch() {
        for (name, replies, code) in refusals() {
            let d = Desk::signed_in(Some(NOW - DAY));
            let (ep, server) = fake(replies);
            let r = d.launch(&ep, NOW).await;
            server.join().unwrap();
            if code == ErrorCode::Network {
                assert_eq!(r, Ok(Access { nick: "Steve".into(), token: None }), "{name}");
                continue;
            }
            assert_eq!(r, Err(code), "{name}");
            assert_eq!(d.account().needs_login, code == ErrorCode::AuthExpired, "{name}");
            let kept = (code != ErrorCode::AuthNoGame).then_some(NOW - DAY);
            assert_eq!(stored::get(&d.uuid).1, kept, "{name}");
            // Выключить после отказа интернет не поможет.
            if matches!(code, ErrorCode::AuthExpired | ErrorCode::AuthNoGame) {
                let (ep, server) = fake(vec![(0, "")]);
                let want = if code == ErrorCode::AuthExpired { ErrorCode::AuthExpired } else { ErrorCode::AuthRecheck };
                assert_eq!(d.launch(&ep, NOW).await, Err(want), "{name}");
                server.join().unwrap();
            }
        }
    }

    #[tokio::test]
    async fn refusal_outweighs_a_token_in_memory() {
        let d = Desk::signed_in(None);
        let profile = d.profile("Steve");
        let (ep, server) = fake([chain(OWNED, &[(200, &profile)]), chain(BEDROCK, &[])].concat());
        assert!(d.launch(&ep, NOW).await.unwrap().token.is_some());
        d.refresh(&ep, NOW).await;
        server.join().unwrap();
        let (ep, server) = fake(vec![(0, "")]);
        assert_eq!(d.launch(&ep, NOW).await, Err(ErrorCode::AuthRecheck));
        server.join().unwrap();
    }

    #[tokio::test]
    async fn build_without_an_app_id_does_not_start_the_game() {
        let d = Desk::signed_in(Some(NOW));
        let e = for_launch(&d.state, &Endpoints::default(), None, &d.account(), NOW).await.unwrap_err();
        assert_eq!(e.code, ErrorCode::AuthFailed);
    }

    /// Проверка при старте и «Играть» сразу: прежний токен уходит в Microsoft один раз.
    #[tokio::test]
    async fn two_renewals_at_once_spend_the_token_once() {
        let d = Desk::signed_in(None);
        let profile = d.profile("Alex");
        let mut replies: Vec<Reply> = vec![slow(200, TOKENS, 200)];
        replies.extend(chain(OWNED, &[(200, &profile)])[1..].iter().map(|r| Reply::from(*r)));
        let (ep, server) = fake(replies);
        let (a, b, c) = tokio::join!(d.refresh(&ep, NOW), d.launch(&ep, NOW), d.refresh(&ep, NOW));
        assert_eq!((a.accounts[0].nick.as_str(), c.accounts[0].nick.as_str()), ("Alex", "Alex"));
        assert!(b.unwrap().token.is_some());
        let seen = server.join().unwrap();
        assert_eq!(seen.iter().filter(|r| r.starts_with("POST /token ")).count(), 1);
        assert_eq!(stored::get(&d.uuid).0.as_deref(), Some("secret-r2"));
    }

    /// Выход во время обновления: ни токен, ни запись не возвращаются.
    #[tokio::test]
    async fn sign_out_during_a_renewal_is_final() {
        let d = Desk::signed_in(Some(NOW));
        let account = d.account();
        let (ep, seen, server) = watched(vec![slow(200, TOKENS, 300)]);
        let leave = async {
            while seen.lock().unwrap().is_empty() {
                tokio::time::sleep(Duration::from_millis(5)).await;
            }
            sign_out(&d.state, &d.uuid).unwrap()
        };
        let (r, _) = tokio::join!(for_launch(&d.state, &ep, Some("app-id"), &account, NOW), leave);
        server.join().unwrap();
        assert_eq!(r.unwrap_err().code, ErrorCode::AuthExpired);
        assert_eq!(stored::get(&d.uuid), (None, None));
        assert!(d.state.settings_snapshot().accounts.is_empty());
    }
}
