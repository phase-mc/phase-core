//! Вход Microsoft по желанию, рядом с оффлайн-никами: браузер → токен → Xbox → Minecraft.
//! Токен обновления лежит только в диспетчере учётных данных Windows, токен игры — только в памяти.
//! Без идентификатора приложения (`PHASE_MS_CLIENT_ID` при сборке) вход недоступен и кнопки нет.

use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net;
use crate::settings::Language;
use base64::Engine;
use serde::de::DeserializeOwned;
use serde::Deserialize;
use serde_json::json;
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::sync::Mutex;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::oneshot;

const AUTHORIZE_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize";
const SCOPE: &str = "XboxLive.signin offline_access";
/// Сколько ждём, пока игрок войдёт в браузере.
const LOGIN_TIMEOUT: Duration = Duration::from_secs(300);
/// Токен игры берём заново, если ему осталось меньше.
const MIN_LEFT_MS: i64 = 10 * 60 * 1000;

pub struct Endpoints {
    pub token: String,
    pub xbox: String,
    pub xsts: String,
    pub login: String,
    pub profile: String,
}

impl Default for Endpoints {
    fn default() -> Self {
        Self {
            token: "https://login.microsoftonline.com/consumers/oauth2/v2.0/token".into(),
            xbox: "https://user.auth.xboxlive.com/user/authenticate".into(),
            xsts: "https://xsts.auth.xboxlive.com/xsts/authorize".into(),
            login: "https://api.minecraftservices.com/authentication/login_with_xbox".into(),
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
        return Err(ApiError::new(ErrorCode::AuthExpired, "Вход Microsoft устарел — войди ещё раз"));
    }
    if status == 429 || status >= 500 {
        return Err(ApiError::network(format!("Microsoft вернул ошибку {status}. Попробуй позже")));
    }
    Err(failed(&format!("Microsoft вернул ошибку {status}")))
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

/// Токен Microsoft → Xbox → XSTS → Minecraft → ник и UUID.
async fn minecraft(client: &reqwest::Client, ep: &Endpoints, ms_access: &str, now_ms: i64) -> ApiResult<Session> {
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

    let body = json!({ "identityToken": format!("XBL3.0 x={uhs};{}", xsts.token) });
    let (status, text) = net::post_json_raw(client, &ep.login, &body).await?;
    check(status, "Minecraft")?;
    let mc: McLogin = parse(&text, "ответ Minecraft")?;

    let (status, text) = net::get_bearer(client, &ep.profile, &mc.access_token).await?;
    if status == 404 {
        return Err(ApiError::new(ErrorCode::AuthNoGame, "На этой учётной записи нет Minecraft: Java Edition"));
    }
    check(status, "Minecraft")?;
    let profile: McProfile = parse(&text, "профиль Minecraft")?;
    Ok(Session {
        uuid: dashed(&profile.id).ok_or_else(|| failed("профиль Minecraft"))?,
        nick: Some(profile.name).filter(|n| is_nick(n)).ok_or_else(|| failed("профиль Minecraft"))?,
        access_token: mc.access_token,
        expires_at: now_ms + mc.expires_in.clamp(0, 7 * 86_400) * 1000,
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

fn cancelled() -> ApiError {
    ApiError::new(ErrorCode::AuthCancelled, "Вход отменён")
}

pub fn cancel() {
    LOGIN.lock().unwrap_or_else(|e| e.into_inner()).take();
}

/// Полный вход: открывает браузер, ждёт ответ на локальном адресе и сохраняет токен обновления.
pub async fn login(client: &reqwest::Client, lang: Language, now_ms: i64, open: impl Fn(&str) -> ApiResult<()>) -> ApiResult<Session> {
    let id = client_id().ok_or_else(|| ApiError::new(ErrorCode::AuthFailed, "В этой сборке нет входа Microsoft"))?;
    let (tx, rx) = oneshot::channel();
    *LOGIN.lock().unwrap_or_else(|e| e.into_inner()) = Some(tx);

    let listener = TcpListener::bind(("127.0.0.1", 0)).await?;
    let redirect = format!("http://localhost:{}", listener.local_addr()?.port());
    let verifier = random_token()?;
    let state = random_token()?;
    open(&authorize_url(id, &redirect, &state, &verifier))?;

    let code = tokio::select! {
        r = tokio::time::timeout(LOGIN_TIMEOUT, wait_code(&listener, &state, lang)) => r.map_err(|_| failed("прошло 5 минут"))??,
        _ = rx => return Err(cancelled()),
    };
    drop(listener);

    let ep = Endpoints::default();
    let token = ms_token(
        client,
        &ep,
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
    let session = minecraft(client, &ep, &token.access_token, now_ms).await?;
    vault::save(&session.uuid, &refresh)?;
    remember(&session);
    Ok(session)
}

/// Сессия для запуска: из памяти или по токену обновления.
pub async fn session(client: &reqwest::Client, uuid: &str, now_ms: i64) -> ApiResult<Session> {
    let known = SESSIONS.lock().unwrap_or_else(|e| e.into_inner()).as_ref().and_then(|m| m.get(uuid).cloned());
    if let Some(s) = known.filter(|s| s.expires_at - now_ms > MIN_LEFT_MS) {
        return Ok(s);
    }
    let id = client_id().ok_or_else(|| ApiError::new(ErrorCode::AuthFailed, "В этой сборке нет входа Microsoft"))?;
    let expired = || ApiError::new(ErrorCode::AuthExpired, "Вход Microsoft устарел — войди ещё раз");
    let refresh = vault::load(uuid)?.ok_or_else(expired)?;
    let ep = Endpoints::default();
    let token = ms_token(
        client,
        &ep,
        &[("client_id", id), ("grant_type", "refresh_token"), ("refresh_token", &refresh), ("scope", SCOPE)],
    )
    .await?;
    // Прежний токен обновления уже погашен: новый сохраняем до остальных шагов.
    if let Some(next) = &token.refresh_token {
        vault::save(uuid, next)?;
    }
    let session = minecraft(client, &ep, &token.access_token, now_ms).await?;
    if session.uuid != uuid {
        return Err(expired());
    }
    remember(&session);
    Ok(session)
}

fn remember(s: &Session) {
    SESSIONS
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .get_or_insert_with(HashMap::new)
        .insert(s.uuid.clone(), s.clone());
}

/// Забыть аккаунт: память и хранилище Windows.
pub fn forget(uuid: &str) -> ApiResult<()> {
    if let Some(m) = SESSIONS.lock().unwrap_or_else(|e| e.into_inner()).as_mut() {
        m.remove(uuid);
    }
    vault::delete(uuid)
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
    Denied,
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
        _ => Answer::Denied,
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
                respond(&mut stream, 200, &page(lang, false)).await;
                return Err(cancelled());
            }
            Answer::Code(code) => {
                respond(&mut stream, 200, &page(lang, true)).await;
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

fn page(lang: Language, ok: bool) -> String {
    let (code, title, text) = match (lang, ok) {
        (Language::Ru, true) => ("ru", "Готово", "Можно закрыть вкладку и вернуться в Phase Core."),
        (Language::Ru, false) => ("ru", "Вход отменён", "Вернись в Phase Core, чтобы попробовать ещё раз."),
        (Language::En, true) => ("en", "All set", "You can close this tab and go back to Phase Core."),
        (Language::En, false) => ("en", "Sign-in cancelled", "Go back to Phase Core to try again."),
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
#[cfg(windows)]
mod vault {
    use super::{failed, ApiResult};
    use windows_sys::Win32::Foundation::{GetLastError, ERROR_NOT_FOUND};
    use windows_sys::Win32::Security::Credentials::{
        CredDeleteW, CredFree, CredReadW, CredWriteW, CREDENTIALW, CRED_PERSIST_LOCAL_MACHINE, CRED_TYPE_GENERIC,
    };

    const PART: usize = 2048;
    const MAX_PARTS: usize = 8;

    fn target(uuid: &str, part: usize) -> Vec<u16> {
        format!("Phase Core/microsoft/{uuid}/{part}").encode_utf16().chain([0]).collect()
    }

    pub fn save(uuid: &str, secret: &str) -> ApiResult<()> {
        let parts: Vec<&[u8]> = secret.as_bytes().chunks(PART).collect();
        if parts.is_empty() || parts.len() > MAX_PARTS {
            return Err(failed("неожиданный токен"));
        }
        for (i, part) in parts.iter().enumerate() {
            let mut name = target(uuid, i);
            let mut blob = part.to_vec();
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
                // Части разных токенов вместе бесполезны: лучше войти заново.
                let _ = delete_from(uuid, 0);
                return Err(failed("Windows не сохранил вход"));
            }
        }
        delete_from(uuid, parts.len())
    }

    pub fn load(uuid: &str) -> ApiResult<Option<String>> {
        let mut out = Vec::new();
        for i in 0..MAX_PARTS {
            let name = target(uuid, i);
            let mut c: *mut CREDENTIALW = std::ptr::null_mut();
            // SAFETY: `c` заполняет Windows; читаем ровно `CredentialBlobSize` байт и освобождаем.
            unsafe {
                if CredReadW(name.as_ptr(), CRED_TYPE_GENERIC, 0, &mut c) == 0 {
                    if GetLastError() == ERROR_NOT_FOUND {
                        break;
                    }
                    return Err(failed("Windows не отдал сохранённый вход"));
                }
                if (*c).CredentialBlobSize > 0 && !(*c).CredentialBlob.is_null() {
                    out.extend_from_slice(std::slice::from_raw_parts((*c).CredentialBlob, (*c).CredentialBlobSize as usize));
                }
                CredFree(c as *const _);
            }
        }
        Ok(String::from_utf8(out).ok().filter(|s| !s.is_empty()))
    }

    pub fn delete(uuid: &str) -> ApiResult<()> {
        delete_from(uuid, 0)
    }

    fn delete_from(uuid: &str, first: usize) -> ApiResult<()> {
        for i in first..MAX_PARTS {
            let name = target(uuid, i);
            // SAFETY: строка с нулём на конце жива до конца вызова.
            unsafe {
                if CredDeleteW(name.as_ptr(), CRED_TYPE_GENERIC, 0) == 0 && GetLastError() != ERROR_NOT_FOUND {
                    return Err(failed("Windows не удалил сохранённый вход"));
                }
            }
        }
        Ok(())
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
    pub fn delete(_: &str) -> ApiResult<()> {
        Ok(())
    }
}

#[cfg(test)]
mod tests {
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
            Answer::Other => "other".into(),
        };
        assert_eq!(is("GET /?code=M.C5%2A1&state=abc HTTP/1.1"), "M.C5*1");
        assert_eq!(is("GET /?code=x&state=evil HTTP/1.1"), "other");
        assert_eq!(is("GET /?code=x HTTP/1.1"), "other");
        assert_eq!(is("GET /?error=access_denied&state=abc HTTP/1.1"), "denied");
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

    /// Отвечает по очереди готовыми телами, как серверы Microsoft, Xbox и Minecraft.
    fn fake(replies: Vec<(u16, &'static str)>) -> (Endpoints, std::thread::JoinHandle<Vec<String>>) {
        use std::io::{Read, Write};
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let base = format!("http://{}", l.local_addr().unwrap());
        let join = std::thread::spawn(move || {
            let mut seen = Vec::new();
            for (status, body) in replies {
                let (mut s, _) = l.accept().unwrap();
                s.set_read_timeout(Some(Duration::from_millis(300))).unwrap();
                let (mut req, mut buf) = (Vec::new(), [0u8; 4096]);
                loop {
                    match s.read(&mut buf) {
                        Ok(n) if n > 0 => req.extend_from_slice(&buf[..n]),
                        _ => break,
                    }
                }
                write!(s, "HTTP/1.1 {status} X\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len()).unwrap();
                seen.push(String::from_utf8_lossy(&req).into_owned());
            }
            seen
        });
        let url = |p: &str| format!("{base}/{p}");
        let ep = Endpoints { token: url("token"), xbox: url("xbox"), xsts: url("xsts"), login: url("login"), profile: url("profile") };
        (ep, join)
    }

    const XBOX: &str = r#"{"Token":"xbl","DisplayClaims":{"xui":[{"uhs":"77"}]}}"#;

    #[tokio::test]
    async fn chain_ends_with_nick_uuid_and_token() {
        let client = reqwest::Client::builder().no_proxy().build().unwrap();
        let (ep, server) = fake(vec![
            (200, r#"{"access_token":"ms","refresh_token":"r2"}"#),
            (200, XBOX),
            (200, r#"{"Token":"xsts","DisplayClaims":{"xui":[{"uhs":"77"}]}}"#),
            (200, r#"{"access_token":"game","expires_in":86400}"#),
            (200, r#"{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}"#),
        ]);
        let t = ms_token(&client, &ep, &[("refresh_token", "r1+/=")]).await.unwrap();
        assert_eq!(t.refresh_token.as_deref(), Some("r2"));
        let s = minecraft(&client, &ep, &t.access_token, 1000).await.unwrap();
        assert_eq!((s.nick.as_str(), s.access_token.as_str(), s.expires_at), ("Notch", "game", 86_401_000));
        assert_eq!(s.uuid, "069a79f4-44e9-4726-a5be-fca90e38aaf5");
        assert!(!format!("{s:?}").contains("game"));
        let seen = server.join().unwrap();
        assert!(seen[0].ends_with("refresh_token=r1%2B%2F%3D"));
        assert!(seen[1].contains("\"RpsTicket\":\"d=ms\""));
        assert!(seen[3].contains("XBL3.0 x=77;xsts"));
        assert!(seen[4].to_ascii_lowercase().contains("authorization: bearer game"));
    }

    #[tokio::test]
    async fn no_game_no_xbox_and_expired_have_their_own_codes() {
        let client = reqwest::Client::builder().no_proxy().build().unwrap();
        let (ep, server) = fake(vec![
            (200, XBOX),
            (200, XBOX),
            (200, r#"{"access_token":"game","expires_in":86400}"#),
            (404, "{}"),
            (200, XBOX),
            (401, r#"{"XErr":2148916233}"#),
            (400, r#"{"error":"invalid_grant","error_description":"secret"}"#),
        ]);
        assert_eq!(minecraft(&client, &ep, "ms", 0).await.unwrap_err().code, ErrorCode::AuthNoGame);
        assert_eq!(minecraft(&client, &ep, "ms", 0).await.unwrap_err().code, ErrorCode::AuthNoXbox);
        let e = ms_token(&client, &ep, &[]).await.err().unwrap();
        assert_eq!(e.code, ErrorCode::AuthExpired);
        assert!(!e.message.contains("secret"));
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
        vault::delete(&id).unwrap();
        assert_eq!(vault::load(&id).unwrap(), None);
        vault::delete(&id).unwrap();
    }
}
