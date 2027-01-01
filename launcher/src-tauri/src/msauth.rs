//! Вход Microsoft, без него игра не запускается: браузер → токен → Xbox → Minecraft → покупка и профиль.
//! Токен обновления и время подтверждения лицензии лежат только в диспетчере учётных данных
//! Windows, токен игры — только в памяти. Без идентификатора приложения (`PHASE_MS_CLIENT_ID`
//! при сборке) вход недоступен. Что проверка значит для аккаунта и запуска — `license.rs`.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net;
use crate::settings::Language;
use base64::Engine;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use serde_json::json;
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::oneshot;

const AUTHORIZE_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize";
const SCOPE: &str = "XboxLive.signin offline_access";
/// Сколько ждём, пока игрок войдёт в браузере.
const LOGIN_TIMEOUT: Duration = Duration::from_secs(300);
/// Токен игры берём заново, если ему осталось меньше.
const MIN_LEFT_MS: i64 = 10 * 60 * 1000;
/// Сколько после подтверждения лицензии можно играть без связи.
const WITHOUT_NETWORK_MS: i64 = 30 * 86_400 * 1000;
/// Записи магазина, которые дают право на Java Edition; `*_bedrock` сюда не входят.
const JAVA_EDITION: [&str; 4] = ["product_minecraft", "game_minecraft", "product_game_pass_pc", "product_game_pass_ultimate"];

pub const STEP_EVENT: &str = "auth://step";

#[derive(Serialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum StepName {
    /// Ждём ответа из браузера.
    Browser,
    Xbox,
    /// Вход в Minecraft, покупка и профиль.
    Minecraft,
}

/// Событие `auth://step`. Адрес нужен, чтобы открыть страницу самому, если браузер не открылся.
#[derive(Serialize, Clone, Debug, PartialEq)]
pub struct LoginStep {
    pub step: StepName,
    pub url: Option<String>,
}

type OnStep<'a> = &'a (dyn Fn(LoginStep) + Send + Sync);

pub struct Endpoints {
    pub token: String,
    pub xbox: String,
    pub xsts: String,
    pub login: String,
    pub store: String,
    pub profile: String,
}

impl Default for Endpoints {
    fn default() -> Self {
        Self {
            token: "https://login.microsoftonline.com/consumers/oauth2/v2.0/token".into(),
            xbox: "https://user.auth.xboxlive.com/user/authenticate".into(),
            xsts: "https://xsts.auth.xboxlive.com/xsts/authorize".into(),
            login: "https://api.minecraftservices.com/authentication/login_with_xbox".into(),
            store: "https://api.minecraftservices.com/entitlements/mcstore".into(),
            profile: "https://api.minecraftservices.com/minecraft/profile".into(),
        }
    }
}

/// Идентификатор приложения из сборки; не секрет.
pub fn client_id() -> Option<&'static str> {
    option_env!("PHASE_MS_CLIENT_ID").map(str::trim).filter(|id| is_client_id(id))
}

fn is_client_id(id: &str) -> bool {
    id.len() == 36 && id.bytes().all(|b| b.is_ascii_hexdigit() || b == b'-')
}

/// Готовая игровая сессия.
#[derive(Clone, PartialEq)]
pub struct Session {
    pub uuid: String,
    pub nick: String,
    pub access_token: String,
    pub expires_at: i64,
    /// Когда получена: по этому проверка видит, что её уже сделал соседний запрос.
    got: Instant,
}

// Токен не должен попасть в журнал через `{:?}`.
impl std::fmt::Debug for Session {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "Session({}, {})", self.nick, self.uuid)
    }
}

#[derive(Deserialize)]
struct MsToken {
    access_token: String,
    refresh_token: Option<String>,
}

#[derive(Deserialize)]
struct MsError {
    error: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "PascalCase")]
struct XboxToken {
    token: String,
    display_claims: XboxClaims,
}

#[derive(Deserialize)]
struct XboxClaims {
    xui: Vec<XboxUser>,
}

#[derive(Deserialize)]
struct XboxUser {
    uhs: String,
}

#[derive(Deserialize)]
struct XstsError {
    #[serde(rename = "XErr", default)]
    code: u64,
}

#[derive(Deserialize)]
struct McLogin {
    access_token: String,
    expires_in: i64,
}

#[derive(Deserialize)]
struct Store {
    items: Vec<StoreItem>,
}

#[derive(Deserialize)]
struct StoreItem {
    name: String,
}

#[derive(Deserialize)]
struct McProfile {
    id: String,
    name: String,
}

fn failed(step: &str) -> ApiError {
    ApiError::new(ErrorCode::AuthFailed, format!("Вход Microsoft не удался: {step}"))
}

fn parse<T: DeserializeOwned>(text: &str, step: &str) -> ApiResult<T> {
    // Тело ответа в текст ошибки не кладём: там могут быть токены.
    serde_json::from_str(text).map_err(|_| failed(step))
}

async fn ms_token(client: &reqwest::Client, ep: &Endpoints, form: &[(&str, &str)]) -> ApiResult<MsToken> {
    let (status, text) = net::post_form(client, &ep.token, &encode_form(form)).await?;
    if status == 200 {
        return parse(&text, "ответ Microsoft");
    }
    let error = serde_json::from_str::<MsError>(&text).map(|e| e.error).unwrap_or_default();
    if matches!(error.as_str(), "invalid_grant" | "interaction_required") {
        return Err(expired());
    }
    if status == 429 || status >= 500 {
        return Err(ApiError::network(format!("Microsoft вернул ошибку {status}. Попробуй позже")));
    }
    Err(failed(&format!("Microsoft вернул ошибку {status} {}", plain(&error))))
}

/// Код ошибки OAuth для журнала: только `a-z` и `_`, чужой текст не пропускаем.
fn plain(code: &str) -> String {
    code.chars().filter(|c| c.is_ascii_lowercase() || *c == '_').take(40).collect()
}

fn xsts_error(code: u64) -> ApiError {
    let (kind, text) = match code {
        2148916233 => (ErrorCode::AuthNoXbox, "У этой учётной записи нет профиля Xbox"),
        2148916235 => (ErrorCode::AuthRegion, "Xbox Live недоступен в стране этой учётной записи"),
        2148916236..=2148916238 => (ErrorCode::AuthAge, "Xbox просит подтвердить возраст или добавить учётную запись в семью"),
        _ => return failed(&format!("Xbox вернул ошибку {code}")),
    };
    ApiError::new(kind, text)
}

fn check(status: u16, step: &str) -> ApiResult<()> {
    match status {
        200..=299 => Ok(()),
        429 | 500..=599 => Err(ApiError::network(format!("{step}: ошибка {status}. Попробуй позже"))),
        _ => Err(failed(&format!("{step}, ошибка {status}"))),
    }
}

/// Ответы сервиса Minecraft. 403 — «Invalid app registration»: до одобрения Mojang так отвечают
/// на любой вход.
fn check_minecraft(status: u16) -> ApiResult<()> {
    if status == 403 {
        return Err(ApiError::new(ErrorCode::AuthNotApproved, "Minecraft не принимает вход из Phase Core: приложению нужно одобрение Mojang"));
    }
    check(status, "Minecraft")
}

/// Токен Microsoft → Xbox → XSTS → Minecraft → покупка → ник и UUID.
async fn minecraft(client: &reqwest::Client, ep: &Endpoints, ms_access: &str, now_ms: i64, on: OnStep<'_>) -> ApiResult<Session> {
    let body = json!({
        "Properties": { "AuthMethod": "RPS", "SiteName": "user.auth.xboxlive.com", "RpsTicket": format!("d={ms_access}") },
        "RelyingParty": "http://auth.xboxlive.com",
        "TokenType": "JWT"
    });
    let (status, text) = net::post_json_raw(client, &ep.xbox, &body).await?;
    check(status, "Xbox")?;
    let xbox: XboxToken = parse(&text, "ответ Xbox")?;

    let body = json!({
        "Properties": { "SandboxId": "RETAIL", "UserTokens": [xbox.token] },
        "RelyingParty": "rp://api.minecraftservices.com/",
        "TokenType": "JWT"
    });
    let (status, text) = net::post_json_raw(client, &ep.xsts, &body).await?;
    if status == 401 {
        return Err(xsts_error(serde_json::from_str::<XstsError>(&text).map(|e| e.code).unwrap_or(0)));
    }
    check(status, "Xbox")?;
    let xsts: XboxToken = parse(&text, "ответ Xbox")?;
    let uhs = &xsts.display_claims.xui.first().ok_or_else(|| failed("ответ Xbox"))?.uhs;

    on(LoginStep { step: StepName::Minecraft, url: None });
    let body = json!({ "identityToken": format!("XBL3.0 x={uhs};{}", xsts.token) });
    let (status, text) = net::post_json_raw(client, &ep.login, &body).await?;
    check_minecraft(status)?;
    let mc: McLogin = parse(&text, "ответ Minecraft")?;

    let (status, text) = net::get_bearer(client, &ep.store, &mc.access_token).await?;
    check_minecraft(status)?;
    let store: Store = parse(&text, "покупки Minecraft")?;
    if !store.items.iter().any(|i| JAVA_EDITION.contains(&i.name.as_str())) {
        return Err(ApiError::new(ErrorCode::AuthNoGame, "На этой учётной записи нет Minecraft: Java Edition"));
    }

    let (status, text) = net::get_bearer(client, &ep.profile, &mc.access_token).await?;
    if status == 404 {
        return Err(ApiError::new(ErrorCode::AuthNoProfile, "Игра куплена, но ник ещё не создан: один раз войди в официальный лаунчер Minecraft и выбери его"));
    }
    check_minecraft(status)?;
    let profile: McProfile = parse(&text, "профиль Minecraft")?;
    Ok(Session {
        uuid: dashed(&profile.id).ok_or_else(|| failed("профиль Minecraft"))?,
        nick: Some(profile.name).filter(|n| is_nick(n)).ok_or_else(|| failed("профиль Minecraft"))?,
        access_token: mc.access_token,
        expires_at: now_ms + mc.expires_in.clamp(0, 7 * 86_400) * 1000,
        got: Instant::now(),
    })
}

/// У старых лицензионных аккаунтов ники бывают короче трёх символов.
fn is_nick(n: &str) -> bool {
    (1..=25).contains(&n.len()) && n.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
}

fn dashed(id: &str) -> Option<String> {
    if id.len() != 32 || !id.bytes().all(|b| b.is_ascii_hexdigit()) {
        return None;
    }
    let h = id.to_ascii_lowercase();
    Some(format!("{}-{}-{}-{}-{}", &h[..8], &h[8..12], &h[12..16], &h[16..20], &h[20..]))
}

// ------------------------------------------------------------------ вход через браузер

/// Идущий вход: новый вход или отмена закрывают прежний.
static LOGIN: Mutex<Option<oneshot::Sender<()>>> = Mutex::new(None);
static SESSIONS: Mutex<Option<HashMap<String, Session>>> = Mutex::new(None);
/// Очередь к каждому аккаунту: прежний токен обновления погашается, и второй запрос с ним сломал бы вход.
static TURNS: Mutex<Option<HashMap<String, Arc<tokio::sync::Mutex<()>>>>> = Mutex::new(None);
/// Хранилище и память меняются вместе: выход не должен разминуться с идущим обновлением.
static STORE: Mutex<()> = Mutex::new(());

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// Очередь аккаунта: держим, пока итог проверки не записан в настройки.
pub type Turn = tokio::sync::OwnedMutexGuard<()>;

pub async fn turn(uuid: &str) -> Turn {
    let gate = lock(&TURNS).get_or_insert_with(HashMap::new).entry(uuid.to_string()).or_default().clone();
    gate.lock_owned().await
}

pub fn expired() -> ApiError {
    ApiError::new(ErrorCode::AuthExpired, "Вход Microsoft устарел — войди ещё раз")
}

fn cancelled() -> ApiError {
    ApiError::new(ErrorCode::AuthCancelled, "Вход отменён")
}

pub fn cancel() {
    lock(&LOGIN).take();
}

pub fn no_client_id() -> ApiError {
    ApiError::new(ErrorCode::AuthFailed, "В этой сборке нет входа Microsoft")
}

/// Полный вход: адрес страницы отдаёт в `on`, ждёт ответ браузера на локальном адресе и сохраняет
/// токен обновления. Очередь аккаунта отпускает тот, кто записал его в настройки.
pub async fn login(client: &reqwest::Client, ep: &Endpoints, id: &str, lang: Language, now_ms: i64, on: OnStep<'_>) -> ApiResult<(Session, Turn)> {
    cancellable(async {
        let (session, refresh) = sign_in(client, ep, id, LOGIN_TIMEOUT, lang, now_ms, on).await?;
        let turn = turn(&session.uuid).await;
        // Дальше без ожиданий: отмена либо успела раньше, либо вход уже завершён.
        let _store = lock(&STORE);
        vault::save(&session.uuid, &refresh)?;
        keep(&session, now_ms);
        Ok((session, turn))
    })
    .await
}

/// Отмена действует до самого конца входа, в том числе пока идут запросы после ответа браузера.
async fn cancellable<T>(work: impl std::future::Future<Output = ApiResult<T>>) -> ApiResult<T> {
    let (tx, rx) = oneshot::channel();
    *lock(&LOGIN) = Some(tx);
    tokio::select! {
        r = work => r,
        _ = rx => Err(cancelled()),
    }
}

/// Вход без хранилища: сессия и токен обновления.
async fn sign_in(
    client: &reqwest::Client,
    ep: &Endpoints,
    id: &str,
    limit: Duration,
    lang: Language,
    now_ms: i64,
    on: OnStep<'_>,
) -> ApiResult<(Session, String)> {
    let listener = TcpListener::bind(("127.0.0.1", 0)).await.map_err(|_| failed("не открылся локальный адрес для ответа"))?;
    let redirect = format!("http://localhost:{}", listener.local_addr()?.port());
    let verifier = random_token()?;
    let state = random_token()?;
    on(LoginStep { step: StepName::Browser, url: Some(authorize_url(id, &redirect, &state, &verifier)) });

    let code = tokio::time::timeout(limit, wait_code(&listener, &state, lang))
        .await
        .map_err(|_| ApiError::new(ErrorCode::AuthTimeout, "Вход в браузере не завершён за 5 минут"))??;
    drop(listener);
    on(LoginStep { step: StepName::Xbox, url: None });

    let token = ms_token(
        client,
        ep,
        &[
            ("client_id", id),
            ("grant_type", "authorization_code"),
            ("code", &code),
            ("redirect_uri", &redirect),
            ("code_verifier", &verifier),
            ("scope", SCOPE),
        ],
    )
    .await?;
    let refresh = token.refresh_token.ok_or_else(|| failed("Microsoft не дал токен обновления"))?;
    let session = minecraft(client, ep, &token.access_token, now_ms, on).await?;
    Ok((session, refresh))
}

#[derive(Clone, Copy)]
pub enum Want {
    /// Годится токен из памяти, если он ещё действует.
    Valid,
    /// Нужна проверка, начатая не раньше этого времени.
    CheckedSince(Instant),
}

/// Сессия аккаунта: из памяти или по токену обновления. Вызывать, держа его очередь (`turn`).
pub async fn session(client: &reqwest::Client, ep: &Endpoints, id: &str, uuid: &str, want: Want, now_ms: i64) -> ApiResult<Session> {
    let known = lock(&SESSIONS).as_ref().and_then(|m| m.get(uuid).cloned());
    let fits = |s: &Session| {
        s.expires_at - now_ms > MIN_LEFT_MS
            && match want {
                Want::Valid => true,
                Want::CheckedSince(t) => s.got >= t,
            }
    };
    if let Some(s) = known.filter(fits) {
        return Ok(s);
    }
    let r = renew(client, ep, id, uuid, now_ms).await;
    match r.as_ref().map_err(|e| e.code) {
        // Отказ важнее ещё живого токена в памяти.
        Err(ErrorCode::AuthExpired) => drop_session(uuid),
        Err(ErrorCode::AuthNoGame) => {
            drop_session(uuid);
            let _store = lock(&STORE);
            let _ = vault::forget_confirmed(uuid);
        }
        _ => {}
    }
    r
}

async fn renew(client: &reqwest::Client, ep: &Endpoints, id: &str, uuid: &str, now_ms: i64) -> ApiResult<Session> {
    let refresh = vault::load(uuid)?.ok_or_else(expired)?;
    let token = ms_token(
        client,
        ep,
        &[("client_id", id), ("grant_type", "refresh_token"), ("refresh_token", &refresh), ("scope", SCOPE)],
    )
    .await?;
    // Прежний токен обновления уже погашен: новый сохраняем до остальных шагов.
    if let Some(next) = &token.refresh_token {
        if_signed_in(uuid, || vault::save(uuid, next))?;
    }
    let session = minecraft(client, ep, &token.access_token, now_ms, &|_| {}).await?;
    if session.uuid != uuid {
        return Err(expired());
    }
    if_signed_in(uuid, || {
        keep(&session, now_ms);
        Ok(())
    })?;
    Ok(session)
}

/// Пока шёл запрос, игрок мог выйти из аккаунта: тогда ничего не сохраняем.
fn if_signed_in(uuid: &str, save: impl FnOnce() -> ApiResult<()>) -> ApiResult<()> {
    let _store = lock(&STORE);
    vault::load(uuid)?.ok_or_else(expired)?;
    save()
}

/// Запоминает подтверждённую лицензию. Без записи о времени не выйдет только игра без связи.
fn keep(s: &Session, now_ms: i64) {
    let _ = vault::save_confirmed(&s.uuid, now_ms);
    lock(&SESSIONS).get_or_insert_with(HashMap::new).insert(s.uuid.clone(), s.clone());
}

fn drop_session(uuid: &str) {
    if let Some(m) = lock(&SESSIONS).as_mut() {
        m.remove(uuid);
    }
}

/// Можно ли играть без связи: лицензию подтверждали не больше 30 дней назад. Время из будущего
/// (часы перевели назад) не считается.
pub fn recently_confirmed(uuid: &str, now_ms: i64) -> bool {
    matches!(vault::load_confirmed(uuid), Ok(Some(at)) if (0..=WITHOUT_NETWORK_MS).contains(&(now_ms - at)))
}

/// Забыть аккаунт: память, токен и время подтверждения.
pub fn forget(uuid: &str) -> ApiResult<()> {
    let _store = lock(&STORE);
    drop_session(uuid);
    vault::forget(uuid)
}

fn random_token() -> ApiResult<String> {
    let mut b = [0u8; 32];
    getrandom::fill(&mut b).map_err(|_| failed("нет источника случайных чисел"))?;
    Ok(base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(b))
}

fn authorize_url(id: &str, redirect: &str, state: &str, verifier: &str) -> String {
    let challenge = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
    let query = encode_form(&[
        ("client_id", id),
        ("response_type", "code"),
        ("redirect_uri", redirect),
        ("response_mode", "query"),
        ("scope", SCOPE),
        ("state", state),
        ("code_challenge", &challenge),
        ("code_challenge_method", "S256"),
        ("prompt", "select_account"),
    ]);
    format!("{AUTHORIZE_URL}?{query}")
}

enum Answer {
    Code(String),
    /// Игрок отказался на странице Microsoft.
    Denied,
    /// Microsoft вернул другую ошибку, например из-за настроек приложения.
    Failed(String),
    /// Посторонний запрос (значок страницы, чужой `state`).
    Other,
}

/// Первая строка запроса браузера: `GET /?code=…&state=… HTTP/1.1`.
fn read_answer(line: &str, state: &str) -> Answer {
    let Some(query) = line.strip_prefix("GET /?").and_then(|r| r.split(' ').next()) else {
        return Answer::Other;
    };
    let q: HashMap<String, String> = query
        .split('&')
        .filter_map(|p| p.split_once('='))
        .map(|(k, v)| (decode(k), decode(v)))
        .collect();
    if q.get("state").map(String::as_str) != Some(state) {
        return Answer::Other;
    }
    match q.get("code") {
        Some(c) if !c.is_empty() => Answer::Code(c.clone()),
        _ => match q.get("error").map(String::as_str) {
            Some("access_denied") => Answer::Denied,
            e => Answer::Failed(plain(e.unwrap_or_default())),
        },
    }
}

async fn wait_code(listener: &TcpListener, state: &str, lang: Language) -> ApiResult<String> {
    loop {
        let (mut stream, _) = listener.accept().await?;
        let line = tokio::time::timeout(Duration::from_secs(5), read_head(&mut stream)).await;
        let Ok(Some(line)) = line else { continue };
        match read_answer(&line, state) {
            Answer::Other => respond(&mut stream, 404, "").await,
            Answer::Denied => {
                respond(&mut stream, 200, &page(lang, Page::Cancelled)).await;
                return Err(cancelled());
            }
            Answer::Failed(code) => {
                respond(&mut stream, 200, &page(lang, Page::Failed)).await;
                return Err(failed(&format!("Microsoft вернул ошибку {code}")));
            }
            Answer::Code(code) => {
                respond(&mut stream, 200, &page(lang, Page::Done)).await;
                return Ok(code);
            }
        }
    }
}

/// Первая строка запроса; остальные заголовки дочитываем и отбрасываем.
async fn read_head(stream: &mut TcpStream) -> Option<String> {
    let mut buf = Vec::new();
    let mut chunk = [0u8; 2048];
    while !buf.windows(4).any(|w| w == b"\r\n\r\n") {
        let n = stream.read(&mut chunk).await.ok()?;
        if n == 0 || buf.len() + n > 32 * 1024 {
            return None;
        }
        buf.extend_from_slice(&chunk[..n]);
    }
    let text = String::from_utf8_lossy(&buf);
    text.lines().next().map(str::to_string)
}

async fn respond(stream: &mut TcpStream, status: u16, body: &str) {
    let reason = if status == 200 { "OK" } else { "Not Found" };
    let head = format!(
        "HTTP/1.1 {status} {reason}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n",
        body.len()
    );
    let _ = stream.write_all(head.as_bytes()).await;
    let _ = stream.write_all(body.as_bytes()).await;
    let _ = stream.shutdown().await;
}

#[derive(Clone, Copy)]
enum Page {
    Done,
    Cancelled,
    Failed,
}

fn page(lang: Language, kind: Page) -> String {
    let (code, title, text) = match (lang, kind) {
        (Language::Ru, Page::Done) => ("ru", "Готово", "Можно закрыть вкладку и вернуться в Phase Core."),
        (Language::Ru, Page::Cancelled) => ("ru", "Вход отменён", "Вернись в Phase Core, чтобы попробовать ещё раз."),
        (Language::Ru, Page::Failed) => ("ru", "Вход не удался", "Microsoft ответил ошибкой. Вернись в Phase Core, чтобы попробовать ещё раз."),
        (Language::En, Page::Done) => ("en", "All set", "You can close this tab and go back to Phase Core."),
        (Language::En, Page::Cancelled) => ("en", "Sign-in cancelled", "Go back to Phase Core to try again."),
        (Language::En, Page::Failed) => ("en", "Sign-in failed", "Microsoft returned an error. Go back to Phase Core to try again."),
    };
    format!(
        "<!doctype html><html lang=\"{code}\"><meta charset=\"utf-8\"><title>Phase Core</title><style>html{{height:100%;background:#0b0b0d;color:#ede9e1;font:16px/1.5 'Segoe UI',system-ui,sans-serif}}body{{display:grid;place-content:center;min-height:100%;margin:0;padding:24px;text-align:center}}h1{{margin:0 0 8px;font-size:28px}}p{{margin:0;color:#a29e96}}</style><h1>{title}</h1><p>{text}</p></html>"
    )
}

// ------------------------------------------------------------------ кодирование

fn encode(s: &str) -> String {
    s.bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'.' | b'_' | b'~' => (b as char).to_string(),
            _ => format!("%{b:02X}"),
        })
        .collect()
}

fn encode_form(pairs: &[(&str, &str)]) -> String {
    pairs.iter().map(|(k, v)| format!("{k}={}", encode(v))).collect::<Vec<_>>().join("&")
}

fn decode(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        let hex = (b[i] == b'%').then(|| s.get(i + 1..i + 3).and_then(|h| u8::from_str_radix(h, 16).ok())).flatten();
        match hex {
            Some(v) => {
                out.push(v);
                i += 3;
            }
            None => {
                out.push(if b[i] == b'+' { b' ' } else { b[i] });
                i += 1;
            }
        }
    }
    String::from_utf8_lossy(&out).into_owned()
}

// ------------------------------------------------------------------ хранилище

/// Диспетчер учётных данных Windows. Запись не длиннее 2560 байт, поэтому токен режем на части.
/// Если пишут двое сразу, Windows отвечает «готово», но одна из записей может пропасть (проверено
/// 2027-01-01). Поэтому обращения идут по одному, а записанное перечитываем.
#[cfg(windows)]
mod vault {
    use super::{failed, lock, ApiResult};
    use std::sync::Mutex;
    use std::time::Duration;
    use windows_sys::Win32::Foundation::{GetLastError, ERROR_NOT_FOUND};
    use windows_sys::Win32::Security::Credentials::{
        CredDeleteW, CredFree, CredReadW, CredWriteW, CREDENTIALW, CRED_PERSIST_LOCAL_MACHINE, CRED_TYPE_GENERIC,
    };

    const PART: usize = 2048;
    const MAX_PARTS: usize = 8;
    /// Часть с временем последнего подтверждения лицензии, unix ms.
    const CONFIRMED: &str = "confirmed";

    static GATE: Mutex<()> = Mutex::new(());

    /// Повторяет действие, пока результат не виден при чтении.
    fn until(act: impl Fn() -> ApiResult<()>, done: impl Fn() -> ApiResult<bool>) -> ApiResult<()> {
        for _ in 0..5 {
            act()?;
            if done()? {
                return Ok(());
            }
            std::thread::sleep(Duration::from_millis(20));
        }
        Err(failed("хранилище Windows не приняло изменение"))
    }

    fn target(uuid: &str, part: &str) -> Vec<u16> {
        format!("Phase Core/microsoft/{uuid}/{part}").encode_utf16().chain([0]).collect()
    }

    fn write(uuid: &str, part: &str, data: &[u8]) -> ApiResult<()> {
        let mut name = target(uuid, part);
        let mut blob = data.to_vec();
        // SAFETY: структура из нулей допустима, указатели живы до конца вызова.
        let ok = unsafe {
            let mut c: CREDENTIALW = std::mem::zeroed();
            c.Type = CRED_TYPE_GENERIC;
            c.TargetName = name.as_mut_ptr();
            c.CredentialBlobSize = blob.len() as u32;
            c.CredentialBlob = blob.as_mut_ptr();
            c.Persist = CRED_PERSIST_LOCAL_MACHINE;
            CredWriteW(&c, 0)
        };
        if ok == 0 {
            return Err(failed("Windows не сохранил вход"));
        }
        Ok(())
    }

    fn read(uuid: &str, part: &str) -> ApiResult<Option<Vec<u8>>> {
        let name = target(uuid, part);
        let mut c: *mut CREDENTIALW = std::ptr::null_mut();
        // SAFETY: `c` заполняет Windows; читаем ровно `CredentialBlobSize` байт и освобождаем.
        unsafe {
            if CredReadW(name.as_ptr(), CRED_TYPE_GENERIC, 0, &mut c) == 0 {
                if GetLastError() == ERROR_NOT_FOUND {
                    return Ok(None);
                }
                return Err(failed("Windows не отдал сохранённый вход"));
            }
            let mut out = Vec::new();
            if (*c).CredentialBlobSize > 0 && !(*c).CredentialBlob.is_null() {
                out.extend_from_slice(std::slice::from_raw_parts((*c).CredentialBlob, (*c).CredentialBlobSize as usize));
            }
            CredFree(c as *const _);
            Ok(Some(out))
        }
    }

    fn remove(uuid: &str, part: &str) -> ApiResult<()> {
        let name = target(uuid, part);
        // SAFETY: строка с нулём на конце жива до конца вызова.
        unsafe {
            if CredDeleteW(name.as_ptr(), CRED_TYPE_GENERIC, 0) == 0 && GetLastError() != ERROR_NOT_FOUND {
                return Err(failed("Windows не удалил сохранённый вход"));
            }
        }
        Ok(())
    }

    /// Не вышло — прежний токен остаётся на месте.
    pub fn save(uuid: &str, secret: &str) -> ApiResult<()> {
        let _gate = lock(&GATE);
        let before = token(uuid)?;
        let Err(e) = put(uuid, secret) else { return Ok(()) };
        // Части разных токенов вместе бесполезны: если и прежний не вернуть, лучше войти заново.
        if !before.is_some_and(|b| put(uuid, &b).is_ok()) {
            let _ = delete_token(uuid, 0);
        }
        Err(e)
    }

    fn put(uuid: &str, secret: &str) -> ApiResult<()> {
        let parts: Vec<&[u8]> = secret.as_bytes().chunks(PART).collect();
        if parts.is_empty() || parts.len() > MAX_PARTS {
            return Err(failed("неожиданный токен"));
        }
        let all = || {
            parts.iter().enumerate().try_for_each(|(i, part)| write(uuid, &i.to_string(), part))?;
            delete_token(uuid, parts.len())
        };
        until(all, || Ok(token(uuid)?.as_deref() == Some(secret)))
    }

    fn token(uuid: &str) -> ApiResult<Option<String>> {
        let mut out = Vec::new();
        for i in 0..MAX_PARTS {
            match read(uuid, &i.to_string())? {
                Some(part) => out.extend(part),
                None => break,
            }
        }
        Ok(String::from_utf8(out).ok().filter(|s| !s.is_empty()))
    }

    fn delete(uuid: &str, part: &str) -> ApiResult<()> {
        until(|| remove(uuid, part), || Ok(read(uuid, part)?.is_none()))
    }

    fn delete_token(uuid: &str, first: usize) -> ApiResult<()> {
        (first..MAX_PARTS).try_for_each(|i| delete(uuid, &i.to_string()))
    }

    pub fn load(uuid: &str) -> ApiResult<Option<String>> {
        let _gate = lock(&GATE);
        token(uuid)
    }

    pub fn save_confirmed(uuid: &str, at_ms: i64) -> ApiResult<()> {
        let _gate = lock(&GATE);
        let text = at_ms.to_string();
        until(|| write(uuid, CONFIRMED, text.as_bytes()), || Ok(read(uuid, CONFIRMED)?.as_deref() == Some(text.as_bytes())))
    }

    pub fn load_confirmed(uuid: &str) -> ApiResult<Option<i64>> {
        let _gate = lock(&GATE);
        Ok(read(uuid, CONFIRMED)?.and_then(|b| String::from_utf8(b).ok()?.parse().ok()))
    }

    pub fn forget_confirmed(uuid: &str) -> ApiResult<()> {
        let _gate = lock(&GATE);
        delete(uuid, CONFIRMED)
    }

    /// Токен и время подтверждения.
    pub fn forget(uuid: &str) -> ApiResult<()> {
        let _gate = lock(&GATE);
        delete(uuid, CONFIRMED)?;
        delete_token(uuid, 0)
    }
}

#[cfg(not(windows))]
mod vault {
    use super::{failed, ApiResult};
    pub fn save(_: &str, _: &str) -> ApiResult<()> {
        Err(failed("вход доступен только в Windows"))
    }
    pub fn load(_: &str) -> ApiResult<Option<String>> {
        Ok(None)
    }
    pub fn save_confirmed(_: &str, _: i64) -> ApiResult<()> {
        Err(failed("вход доступен только в Windows"))
    }
    pub fn load_confirmed(_: &str) -> ApiResult<Option<i64>> {
        Ok(None)
    }
    pub fn forget_confirmed(_: &str) -> ApiResult<()> {
        Ok(())
    }
    pub fn forget(_: &str) -> ApiResult<()> {
        Ok(())
    }
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    #[test]
    fn client_id_is_a_guid() {
        assert!(is_client_id("00000000-1111-2222-3333-444444444444"));
        assert!(!is_client_id(""));
        assert!(!is_client_id("00000000-1111-2222-3333-44444444444&"));
    }

    #[test]
    fn authorize_url_has_pkce_and_no_verifier() {
        // Пример из RFC 7636, приложение B.
        let verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        let url = authorize_url("id", "http://localhost:5000", "st", verifier);
        assert!(url.contains("code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"));
        assert!(url.contains("redirect_uri=http%3A%2F%2Flocalhost%3A5000&"));
        assert!(url.contains("scope=XboxLive.signin%20offline_access"));
        assert!(!url.contains(verifier));
        assert_ne!(random_token().unwrap(), random_token().unwrap());
    }

    #[test]
    fn only_the_answer_with_our_state_counts() {
        let is = |l: &str| match read_answer(l, "abc") {
            Answer::Code(c) => c,
            Answer::Denied => "denied".into(),
            Answer::Failed(e) => format!("failed {e}"),
            Answer::Other => "other".into(),
        };
        assert_eq!(is("GET /?code=M.C5%2A1&state=abc HTTP/1.1"), "M.C5*1");
        assert_eq!(is("GET /?code=x&state=evil HTTP/1.1"), "other");
        assert_eq!(is("GET /?code=x HTTP/1.1"), "other");
        assert_eq!(is("GET /?error=access_denied&state=abc HTTP/1.1"), "denied");
        assert_eq!(is("GET /?error=unauthorized_client&error_description=x&state=abc HTTP/1.1"), "failed unauthorized_client");
        assert_eq!(is("GET /?error=%3Cscript%3E&state=abc HTTP/1.1"), "failed script");
        assert_eq!(is("GET /favicon.ico HTTP/1.1"), "other");
        assert_eq!(decode("a%2"), "a%2");
        assert_eq!(decode("%d0%af"), "Я");
    }

    #[test]
    fn xbox_refusals_are_explained() {
        assert_eq!(xsts_error(2148916233).code, ErrorCode::AuthNoXbox);
        assert_eq!(xsts_error(2148916235).code, ErrorCode::AuthRegion);
        assert_eq!(xsts_error(2148916238).code, ErrorCode::AuthAge);
        assert_eq!(xsts_error(1).code, ErrorCode::AuthFailed);
        assert_eq!(dashed("069A79F444E94726A5BEFCA90E38AAF5").unwrap(), "069a79f4-44e9-4726-a5be-fca90e38aaf5");
        assert!(dashed("069a79f4").is_none());
    }

    #[tokio::test]
    async fn browser_answer_reaches_the_launcher() {
        let l = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
        let addr = l.local_addr().unwrap();
        let browser = tokio::spawn(async move {
            let mut pages = Vec::new();
            for path in ["/favicon.ico", "/?code=bad&state=other", "/?code=good&state=st"] {
                let mut s = TcpStream::connect(addr).await.unwrap();
                s.write_all(format!("GET {path} HTTP/1.1\r\nHost: localhost\r\n\r\n").as_bytes()).await.unwrap();
                let mut out = String::new();
                s.read_to_string(&mut out).await.unwrap();
                pages.push(out);
            }
            pages
        });
        assert_eq!(wait_code(&l, "st", Language::Ru).await.unwrap(), "good");
        let pages = browser.await.unwrap();
        assert!(pages[0].starts_with("HTTP/1.1 404"));
        assert!(pages[1].starts_with("HTTP/1.1 404"));
        assert!(pages[2].contains("вернуться в Phase Core"));
    }

    pub(crate) struct Reply {
        /// 0 — оборвать связь, не ответив.
        status: u16,
        body: String,
        delay: Duration,
    }

    pub(crate) fn slow(status: u16, body: &str, ms: u64) -> Reply {
        Reply { status, body: body.into(), delay: Duration::from_millis(ms) }
    }

    impl From<(u16, &str)> for Reply {
        fn from((status, body): (u16, &str)) -> Self {
            slow(status, body, 0)
        }
    }

    type Seen = Arc<Mutex<Vec<String>>>;

    /// Отвечает по очереди готовыми телами, как серверы Microsoft, Xbox и Minecraft.
    pub(crate) fn fake<R: Into<Reply>>(replies: Vec<R>) -> (Endpoints, std::thread::JoinHandle<Vec<String>>) {
        let (ep, _, join) = watched(replies);
        (ep, join)
    }

    /// То же, но запросы видны сразу, а не только в конце.
    pub(crate) fn watched<R: Into<Reply>>(replies: Vec<R>) -> (Endpoints, Seen, std::thread::JoinHandle<Vec<String>>) {
        use std::io::Write;
        let replies: Vec<Reply> = replies.into_iter().map(Into::into).collect();
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let base = format!("http://{}", l.local_addr().unwrap());
        let seen = Seen::default();
        let log = seen.clone();
        let join = std::thread::spawn(move || {
            for r in replies {
                let (mut s, _) = l.accept().unwrap();
                let request = read_request(&mut s);
                lock(&log).push(request);
                std::thread::sleep(r.delay);
                if r.status != 0 {
                    // Отменённый вход уже закрыл соединение: ошибка записи здесь нормальна.
                    let _ = write!(s, "HTTP/1.1 {} X\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}", r.status, r.body.len(), r.body);
                }
            }
            lock(&log).clone()
        });
        let url = |p: &str| format!("{base}/{p}");
        let ep = Endpoints {
            token: url("token"),
            xbox: url("xbox"),
            xsts: url("xsts"),
            login: url("login"),
            store: url("store"),
            profile: url("profile"),
        };
        (ep, seen, join)
    }

    fn read_request(s: &mut std::net::TcpStream) -> String {
        use std::io::Read;
        s.set_read_timeout(Some(Duration::from_secs(5))).unwrap();
        let (mut req, mut buf) = (Vec::new(), [0u8; 4096]);
        loop {
            let text = String::from_utf8_lossy(&req).into_owned();
            if let Some((head, body)) = text.split_once("\r\n\r\n") {
                let len = head.lines().find_map(|l| l.to_ascii_lowercase().strip_prefix("content-length:")?.trim().parse().ok());
                if body.len() >= len.unwrap_or(0) {
                    return text;
                }
            }
            match s.read(&mut buf) {
                Ok(n) if n > 0 => req.extend_from_slice(&buf[..n]),
                _ => return text,
            }
        }
    }

    /// Вход в лаунчере один на всех: такие тесты идут по очереди.
    pub(crate) static ONE_LOGIN: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());

    pub(crate) const GAME: &str = r#"{"access_token":"secret-game","expires_in":86400}"#;
    pub(crate) const OWNED: &str = r#"{"items":[{"name":"product_minecraft"},{"name":"game_minecraft"}],"signature":"x"}"#;
    pub(crate) const XBOX: &str = r#"{"Token":"xbl","DisplayClaims":{"xui":[{"uhs":"77"}]}}"#;

    #[tokio::test]
    async fn chain_ends_with_nick_uuid_and_token() {
        let client = reqwest::Client::builder().no_proxy().build().unwrap();
        let (ep, server) = fake(vec![
            (200, r#"{"access_token":"ms","refresh_token":"r2"}"#),
            (200, XBOX),
            (200, r#"{"Token":"xsts","DisplayClaims":{"xui":[{"uhs":"77"}]}}"#),
            (200, r#"{"access_token":"game","expires_in":86400}"#),
            (200, OWNED),
            (200, r#"{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}"#),
        ]);
        let t = ms_token(&client, &ep, &[("refresh_token", "r1+/=")]).await.unwrap();
        assert_eq!(t.refresh_token.as_deref(), Some("r2"));
        let s = minecraft(&client, &ep, &t.access_token, 1000, &quiet).await.unwrap();
        assert_eq!((s.nick.as_str(), s.access_token.as_str(), s.expires_at), ("Notch", "game", 86_401_000));
        assert_eq!(s.uuid, "069a79f4-44e9-4726-a5be-fca90e38aaf5");
        assert!(!format!("{s:?}").contains("game"));
        let seen = server.join().unwrap();
        assert!(seen[0].ends_with("refresh_token=r1%2B%2F%3D"));
        assert!(seen[1].contains("\"RpsTicket\":\"d=ms\""));
        assert!(seen[3].contains("XBL3.0 x=77;xsts"));
        assert!(seen[4].starts_with("GET /store ") && seen[5].starts_with("GET /profile "));
        assert!(seen[4..].iter().all(|r| r.to_ascii_lowercase().contains("authorization: bearer game")));
    }

    #[tokio::test]
    async fn no_game_no_xbox_and_expired_have_their_own_codes() {
        let client = reqwest::Client::builder().no_proxy().build().unwrap();
        let (ep, server) = fake(vec![
            (200, XBOX),
            (200, XBOX),
            (200, r#"{"access_token":"game","expires_in":86400}"#),
            (200, r#"{"items":[]}"#),
            (200, XBOX),
            (401, r#"{"XErr":2148916233}"#),
            (400, r#"{"error":"invalid_grant","error_description":"secret"}"#),
        ]);
        assert_eq!(minecraft(&client, &ep, "ms", 0, &quiet).await.unwrap_err().code, ErrorCode::AuthNoGame);
        assert_eq!(minecraft(&client, &ep, "ms", 0, &quiet).await.unwrap_err().code, ErrorCode::AuthNoXbox);
        let e = ms_token(&client, &ep, &[]).await.err().unwrap();
        assert_eq!(e.code, ErrorCode::AuthExpired);
        assert!(!e.message.contains("secret"));
        server.join().unwrap();
    }

    fn quiet(_: LoginStep) {}

    pub(crate) fn client() -> reqwest::Client {
        reqwest::Client::builder().no_proxy().build().unwrap()
    }

    /// Браузер игрока: открывает адрес возврата с ответом Microsoft.
    pub(crate) fn browser(answer: &'static str) -> impl Fn(LoginStep) + Send + Sync {
        move |step| {
            let Some(url) = step.url else { return };
            let q: HashMap<String, String> =
                url.split_once('?').unwrap().1.split('&').filter_map(|p| p.split_once('=')).map(|(k, v)| (k.into(), decode(v))).collect();
            let port = q["redirect_uri"].strip_prefix("http://localhost:").unwrap().parse::<u16>().unwrap();
            let line = format!("GET /?{answer}&state={} HTTP/1.1\r\nHost: localhost\r\n\r\n", q["state"]);
            std::thread::spawn(move || {
                use std::io::{Read, Write};
                let mut s = std::net::TcpStream::connect(("127.0.0.1", port)).unwrap();
                s.write_all(line.as_bytes()).unwrap();
                let _ = s.read_to_string(&mut String::new());
            });
        }
    }

    async fn try_login(ep: &Endpoints, on: OnStep<'_>, limit: Duration) -> ApiResult<(Session, String)> {
        sign_in(&client(), ep, "app-id", limit, Language::Ru, 1000, on).await
    }

    const LONG: Duration = Duration::from_secs(20);

    #[tokio::test]
    async fn whole_login_exchanges_the_code_with_pkce() {
        let (ep, server) = fake(vec![
            (200, r#"{"access_token":"ms","refresh_token":"r1"}"#),
            (200, XBOX),
            (200, XBOX),
            (200, r#"{"access_token":"game","expires_in":86400}"#),
            (200, OWNED),
            (200, r#"{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}"#),
        ]);
        let (s, refresh) = try_login(&ep, &browser("code=M.C5"), LONG).await.unwrap();
        assert_eq!((s.nick.as_str(), refresh.as_str()), ("Notch", "r1"));
        let seen = server.join().unwrap();
        assert!(seen[0].contains("code=M.C5&redirect_uri=http%3A%2F%2Flocalhost%3A") && seen[0].contains("code_verifier="));
        assert!(!seen[0].contains("client_secret"));
    }

    #[tokio::test]
    async fn refusal_error_and_silence_in_the_browser_differ() {
        let (ep, server) = fake(Vec::<Reply>::new());
        server.join().unwrap();
        let code = |r: ApiResult<(Session, String)>| r.unwrap_err();
        assert_eq!(code(try_login(&ep, &browser("error=access_denied"), LONG).await).code, ErrorCode::AuthCancelled);
        let e = code(try_login(&ep, &browser("error=unauthorized_client&error_description=secret"), LONG).await);
        assert_eq!(e.code, ErrorCode::AuthFailed);
        assert!(e.message.contains("unauthorized_client") && !e.message.contains("secret"));
        assert_eq!(code(try_login(&ep, &quiet, Duration::from_millis(50)).await).code, ErrorCode::AuthTimeout);
    }

    #[tokio::test]
    async fn cancel_and_a_new_login_stop_the_old_one() {
        let _one = ONE_LOGIN.lock().await;
        let endless = || cancellable(std::future::pending::<ApiResult<()>>());
        let first = tokio::spawn(endless());
        tokio::time::sleep(Duration::from_millis(50)).await;
        let second = tokio::spawn(endless());
        assert_eq!(first.await.unwrap().unwrap_err().code, ErrorCode::AuthCancelled);
        assert!(!second.is_finished());
        cancel();
        assert_eq!(second.await.unwrap().unwrap_err().code, ErrorCode::AuthCancelled);
        assert_eq!(cancellable(async { Ok(1) }).await.unwrap(), 1);
    }

    #[tokio::test]
    async fn unapproved_app_is_told_apart_from_other_failures() {
        let body = r#"{"path":"/authentication/login_with_xbox","error":"FORBIDDEN","errorMessage":"Invalid app registration, see https://aka.ms/AppRegInfo for more information"}"#;
        let (ep, server) = fake(vec![(200, XBOX), (200, XBOX), (403, body), (200, XBOX), (200, XBOX), (401, "{}")]);
        assert_eq!(minecraft(&client(), &ep, "ms", 0, &quiet).await.unwrap_err().code, ErrorCode::AuthNotApproved);
        assert_eq!(minecraft(&client(), &ep, "ms", 0, &quiet).await.unwrap_err().code, ErrorCode::AuthFailed);
        server.join().unwrap();
    }

    #[tokio::test]
    async fn child_account_and_closed_country_have_their_own_codes() {
        let (ep, server) = fake(vec![(200, XBOX), (401, r#"{"XErr":2148916238}"#), (200, XBOX), (401, r#"{"XErr":2148916235}"#)]);
        assert_eq!(minecraft(&client(), &ep, "ms", 0, &quiet).await.unwrap_err().code, ErrorCode::AuthAge);
        assert_eq!(minecraft(&client(), &ep, "ms", 0, &quiet).await.unwrap_err().code, ErrorCode::AuthRegion);
        server.join().unwrap();
    }

    /// Обрыв на любом шаге и перегруженный сервер — это «нет связи», а не «вход не удался».
    #[tokio::test]
    async fn broken_connection_is_a_network_error() {
        let (ep, server) = fake(vec![(0, "")]);
        let e = ms_token(&client(), &ep, &[]).await.err().unwrap();
        assert_eq!(e.code, ErrorCode::Network);
        server.join().unwrap();
        let (ep, server) = fake(vec![(503, ""), (200, XBOX), (429, "")]);
        assert_eq!(ms_token(&client(), &ep, &[]).await.err().unwrap().code, ErrorCode::Network);
        assert_eq!(minecraft(&client(), &ep, "ms", 0, &quiet).await.unwrap_err().code, ErrorCode::Network);
        server.join().unwrap();
    }

    #[cfg(windows)]
    #[tokio::test]
    async fn launch_renews_the_token_and_reports_an_expired_one() {
        // Свой UUID у каждого прогона: настоящий вход в хранилище не задет.
        let id = format!("{:032x}", std::process::id());
        let key = dashed(&id).unwrap();
        assert_eq!(renew(&client(), &Endpoints::default(), "app-id", &key, 0).await.unwrap_err().code, ErrorCode::AuthExpired);
        vault::save(&key, "r1").unwrap();
        let own: &'static str = Box::leak(format!(r#"{{"id":"{id}","name":"Steve"}}"#).into_boxed_str());
        let game = (200, r#"{"access_token":"game","expires_in":86400}"#);
        let (ep, server) = fake(vec![
            (400, r#"{"error":"invalid_grant"}"#),
            (200, r#"{"access_token":"ms","refresh_token":"r2"}"#),
            (200, XBOX),
            (200, XBOX),
            game,
            (200, OWNED),
            (200, own),
            (200, r#"{"access_token":"ms","refresh_token":"r3"}"#),
            (200, XBOX),
            (200, XBOX),
            game,
            (200, OWNED),
            (200, r#"{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}"#),
        ]);
        let refused = renew(&client(), &ep, "app-id", &key, 0).await;
        let renewed = renew(&client(), &ep, "app-id", &key, 0).await;
        let stranger = renew(&client(), &ep, "app-id", &key, 0).await;
        let saved = vault::load(&key).unwrap();
        vault::forget(&key).unwrap();
        assert_eq!(refused.unwrap_err().code, ErrorCode::AuthExpired);
        assert_eq!(renewed.unwrap().nick, "Steve");
        assert_eq!(stranger.unwrap_err().code, ErrorCode::AuthExpired, "чужой профиль под этим UUID не отдаём");
        assert_eq!(saved.as_deref(), Some("r3"));
        let seen = server.join().unwrap();
        assert!(seen[1].contains("refresh_token=r1"), "отказ не стирает прежний токен");
        assert!(seen[7].contains("refresh_token=r2"));
    }

    /// Право на Java Edition дают покупка и Game Pass, но не Bedrock.
    #[tokio::test]
    async fn only_java_edition_counts_as_the_game() {
        const PROFILE: &str = r#"{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}"#;
        for (items, owned) in [
            (r#"{"name":"product_minecraft"}"#, true),
            (r#"{"name":"product_minecraft_bedrock"},{"name":"game_minecraft"}"#, true),
            (r#"{"name":"product_game_pass_pc"}"#, true),
            (r#"{"name":"product_game_pass_ultimate"}"#, true),
            (r#"{"name":"product_minecraft_bedrock"},{"name":"game_minecraft_bedrock"}"#, false),
            ("", false),
        ] {
            let store = format!(r#"{{"items":[{items}]}}"#);
            let mut replies = vec![(200, XBOX), (200, XBOX), (200, GAME), (200, store.as_str())];
            if owned {
                replies.push((200, PROFILE));
            }
            let (ep, server) = fake(replies);
            let r = minecraft(&client(), &ep, "ms", 0, &quiet).await;
            assert_eq!(r.map(|s| s.nick).map_err(|e| e.code), if owned { Ok("Notch".into()) } else { Err(ErrorCode::AuthNoGame) }, "{items}");
            server.join().unwrap();
        }
        // Непонятный ответ — не повод считать, что игры нет.
        let (ep, server) = fake(vec![(200, XBOX), (200, XBOX), (200, GAME), (200, "{}")]);
        assert_eq!(minecraft(&client(), &ep, "ms", 0, &quiet).await.unwrap_err().code, ErrorCode::AuthFailed);
        server.join().unwrap();
    }

    #[cfg(windows)]
    #[test]
    fn vault_keeps_long_tokens_and_forgets_them() {
        let id = format!("test-{}", std::process::id());
        let long = "x".repeat(5000) + "y";
        vault::save(&id, &long).unwrap();
        assert_eq!(vault::load(&id).unwrap().as_deref(), Some(long.as_str()));
        vault::save(&id, "short").unwrap();
        assert_eq!(vault::load(&id).unwrap().as_deref(), Some("short"), "хвост длинного токена убран");
        assert!(vault::save(&id, &"x".repeat(20_000)).is_err());
        assert_eq!(vault::load(&id).unwrap().as_deref(), Some("short"), "неудачная запись не портит прежний вход");
        assert_eq!(vault::load_confirmed(&id).unwrap(), None);
        vault::save_confirmed(&id, 1_798_761_600_000).unwrap();
        assert_eq!(vault::load_confirmed(&id).unwrap(), Some(1_798_761_600_000));
        vault::forget(&id).unwrap();
        assert_eq!((vault::load(&id).unwrap(), vault::load_confirmed(&id).unwrap()), (None, None));
        vault::forget(&id).unwrap();
    }

    #[cfg(windows)]
    pub(crate) mod stored {
        use super::super::vault;

        pub(crate) fn put(uuid: &str, token: &str, confirmed: Option<i64>) {
            vault::save(uuid, token).unwrap();
            if let Some(at) = confirmed {
                vault::save_confirmed(uuid, at).unwrap();
            }
        }

        pub(crate) fn get(uuid: &str) -> (Option<String>, Option<i64>) {
            (vault::load(uuid).unwrap(), vault::load_confirmed(uuid).unwrap())
        }
    }
}
