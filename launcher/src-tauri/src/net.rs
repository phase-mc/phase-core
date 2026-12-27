//! Сеть: клиент с таймаутами, загрузка с проверкой хэша и атомарной записью.

use crate::error::ApiError;
use anyhow::{bail, Context, Result};
use futures::StreamExt;
use serde::de::DeserializeOwned;
use sha1::Sha1;
use sha2::{Digest, Sha256, Sha512};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt};

pub const USER_AGENT: &str =
    concat!("phase-core-launcher/", env!("CARGO_PKG_VERSION"), " (phase.yeskendir.com)");
const BODY_TIMEOUT: Duration = Duration::from_secs(60);
/// Столько попыток подряд без единого нового байта — и загрузка считается неудачной.
const ATTEMPTS: u32 = 3;
/// Общий предел: даже если связь рвётся, но файл понемногу растёт.
const MAX_ATTEMPTS: u32 = 20;
/// Сколько помним, что адрес не отвечает.
const DOWN_WINDOW: Duration = Duration::from_secs(15);

/// Официальные источники, к которым лаунчер обращается.
const ALLOWED_HOSTS: &[&str] = &[
    "piston-meta.mojang.com",
    "launchermeta.mojang.com",
    "libraries.minecraft.net",
    "resources.download.minecraft.net",
    "piston-data.mojang.com",
    "api.mojang.com",
    "sessionserver.mojang.com",
    "textures.minecraft.net",
    "meta.fabricmc.net",
    "maven.fabricmc.net",
    "api.modrinth.com",
    "cdn.modrinth.com",
    "api.adoptium.net",
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
    "github-releases.githubusercontent.com",
    // Вход Microsoft (по желанию игрока).
    "login.microsoftonline.com",
    "user.auth.xboxlive.com",
    "xsts.auth.xboxlive.com",
    "api.minecraftservices.com",
];

pub fn client() -> Result<reqwest::Client> {
    reqwest::Client::builder()
        .user_agent(USER_AGENT)
        .connect_timeout(Duration::from_secs(8))
        .read_timeout(Duration::from_secs(30))
        .redirect(reqwest::redirect::Policy::custom(|attempt| {
            if attempt.previous().len() >= 5 {
                return attempt.error("слишком много перенаправлений");
            }
            if ensure_allowed(attempt.url().as_str()).is_ok() {
                attempt.follow()
            } else {
                attempt.error("перенаправление на неофициальный адрес")
            }
        }))
        .build()
        .context("Не удалось инициализировать сетевой клиент")
}

pub fn host_of(url: &str) -> &str {
    let rest = url.split("://").nth(1).unwrap_or(url);
    rest.split(['/', '?', ':']).next().unwrap_or(rest)
}

pub fn ensure_allowed(url: &str) -> Result<()> {
    // Тестам нужен свой сервер на этом же компьютере.
    if cfg!(test) && url.starts_with("http://127.0.0.1:") {
        return Ok(());
    }
    if !url.starts_with("https://") {
        bail!("Небезопасный адрес загрузки: {url}");
    }
    let host = host_of(url);
    if ALLOWED_HOSTS.contains(&host) {
        Ok(())
    } else {
        bail!("Адрес {host} не входит в список официальных источников")
    }
}

fn describe(e: reqwest::Error, url: &str) -> anyhow::Error {
    let host = host_of(url);
    if e.is_connect() {
        return no_connection(host);
    }
    let msg = if e.is_timeout() {
        format!("{host} не ответил вовремя. Попробуй ещё раз")
    } else if let Some(status) = e.status() {
        format!("{host} вернул ошибку {}", status.as_u16())
    } else {
        format!("Ошибка сети при обращении к {host}")
    };
    ApiError::network(msg).into()
}

/// Адреса, до которых недавно не удалось достучаться. Без сети запуск не ждёт каждый по очереди:
/// тот же адрес, а после двух разных — и любой, отвечает ошибкой сразу, пока не пройдёт `DOWN_WINDOW`.
#[derive(Default)]
struct Outage(Vec<(String, Instant)>);

impl Outage {
    fn is_down(&mut self, host: &str, now: Instant) -> bool {
        self.0.retain(|(_, at)| now.duration_since(*at) < DOWN_WINDOW);
        self.0.len() >= 2 || self.0.iter().any(|(h, _)| h == host)
    }
    fn any(&mut self, now: Instant) -> bool {
        self.0.retain(|(_, at)| now.duration_since(*at) < DOWN_WINDOW);
        !self.0.is_empty()
    }
    fn failed(&mut self, host: &str, now: Instant) {
        self.0.retain(|(h, _)| h != host);
        self.0.push((host.to_string(), now));
    }
}

static OUTAGE: Mutex<Outage> = Mutex::new(Outage(Vec::new()));

fn outage() -> std::sync::MutexGuard<'static, Outage> {
    OUTAGE.lock().unwrap_or_else(|e| e.into_inner())
}

/// Забыть недавние сбои: игрок сам нажал «Играть», и сеть могла вернуться.
pub fn forget_failures() {
    outage().0.clear();
}

/// Короткий запрос; к недоступному адресу второй раз подряд не идёт. Статус не проверяет.
async fn request(req: reqwest::RequestBuilder, url: &str) -> Result<reqwest::Response> {
    let host = host_of(url);
    if outage().is_down(host, Instant::now()) {
        return Err(no_connection(host));
    }
    // Разовый обрыв на слабой связи не должен закрывать адрес: отказ сразу пробуем ещё дважды,
    // молчание (8 с) — ещё раз, а если молчит уже второй адрес, сети нет и ждать незачем.
    let mut left = 2;
    loop {
        let (Some(again), true) = (req.try_clone(), left > 0) else {
            return request_file(req, url).await;
        };
        match again.send().await {
            Ok(r) => {
                forget_failures();
                return Ok(r);
            }
            Err(e) if e.is_connect() => {
                if e.is_timeout() && outage().any(Instant::now()) {
                    outage().failed(host, Instant::now());
                    return Err(describe(e, url));
                }
                left = if e.is_timeout() { 0 } else { left - 1 };
                tokio::time::sleep(Duration::from_millis(500)).await;
            }
            Err(e) => return Err(describe(e, url)),
        }
    }
}

/// Запрос файла: пробует всегда, чтобы один сбой не оборвал соседние загрузки.
async fn request_file(req: reqwest::RequestBuilder, url: &str) -> Result<reqwest::Response> {
    let host = host_of(url);
    match req.send().await {
        Ok(r) => {
            forget_failures();
            Ok(r)
        }
        Err(e) => {
            if e.is_connect() {
                outage().failed(host, Instant::now());
            }
            Err(describe(e, url))
        }
    }
}

fn no_connection(host: &str) -> anyhow::Error {
    ApiError::network(format!("Нет соединения с {host}. Проверь интернет")).into()
}

async fn send(client: &reqwest::Client, url: &str) -> Result<reqwest::Response> {
    ensure_allowed(url)?;
    let mut resp = request(client.get(url), url).await?;
    // Разовый сбой на стороне сервера — ещё одна попытка.
    if matches!(resp.status().as_u16(), 429 | 502 | 503 | 504) {
        tokio::time::sleep(Duration::from_secs(1)).await;
        resp = request(client.get(url), url).await?;
    }
    resp.error_for_status().map_err(|e| describe(e, url))
}

/// Отправляет запрос без проверки статуса (нужно, чтобы отличить 204/404).
pub async fn get_raw(client: &reqwest::Client, url: &str) -> Result<reqwest::Response> {
    ensure_allowed(url)?;
    request(client.get(url), url).await
}

pub async fn get_json<T: DeserializeOwned>(client: &reqwest::Client, url: &str) -> Result<T> {
    let text = get_text(client, url).await?;
    serde_json::from_str(&text).with_context(|| format!("Некорректный ответ от {}", host_of(url)))
}

/// POST с JSON-телом; весь запрос (с ответом) — не дольше 30 с.
pub async fn post_json<B: serde::Serialize, T: DeserializeOwned>(
    client: &reqwest::Client,
    url: &str,
    body: &B,
) -> Result<T> {
    ensure_allowed(url)?;
    let resp = request(client.post(url).json(body).timeout(Duration::from_secs(30)), url)
        .await?
        .error_for_status()
        .map_err(|e| describe(e, url))?;
    let text = resp.text().await.map_err(|e| describe(e, url))?;
    serde_json::from_str(&text).with_context(|| format!("Некорректный ответ от {}", host_of(url)))
}

/// Запросы входа: возвращают статус и тело, потому что причина отказа лежит в теле. Не дольше 30 с.
async fn status_text(req: reqwest::RequestBuilder, url: &str) -> Result<(u16, String)> {
    ensure_allowed(url)?;
    let resp = request(req.timeout(Duration::from_secs(30)), url).await?;
    let status = resp.status().as_u16();
    Ok((status, resp.text().await.map_err(|e| describe(e, url))?))
}

pub async fn post_form(client: &reqwest::Client, url: &str, body: &str) -> Result<(u16, String)> {
    let req = client
        .post(url)
        .header(reqwest::header::CONTENT_TYPE, "application/x-www-form-urlencoded")
        .body(body.to_string());
    status_text(req, url).await
}

pub async fn post_json_raw(client: &reqwest::Client, url: &str, body: &serde_json::Value) -> Result<(u16, String)> {
    status_text(client.post(url).header(reqwest::header::ACCEPT, "application/json").json(body), url).await
}

pub async fn get_bearer(client: &reqwest::Client, url: &str, token: &str) -> Result<(u16, String)> {
    status_text(client.get(url).bearer_auth(token), url).await
}

pub async fn get_text(client: &reqwest::Client, url: &str) -> Result<String> {
    let resp = send(client, url).await?;
    read_text(resp, url).await
}

pub async fn read_text(resp: reqwest::Response, url: &str) -> Result<String> {
    tokio::time::timeout(BODY_TIMEOUT, resp.text())
        .await
        .map_err(|_| timeout_err(url))?
        .map_err(|e| describe(e, url))
}

fn timeout_err(url: &str) -> anyhow::Error {
    ApiError::network(format!("{} не ответил вовремя", host_of(url))).into()
}

/// Загрузка в память с жёстким пределом размера.
pub async fn get_bytes_max(client: &reqwest::Client, url: &str, max: u64) -> Result<Vec<u8>> {
    let resp = send(client, url).await?;
    if resp.content_length().map(|l| l > max).unwrap_or(false) {
        bail!("Файл с {} слишком большой", host_of(url));
    }
    let mut out = Vec::new();
    let mut stream = resp.bytes_stream();
    let read = async {
        while let Some(chunk) = stream.next().await {
            let chunk = chunk.map_err(|e| describe(e, url))?;
            if out.len() as u64 + chunk.len() as u64 > max {
                bail!("Файл с {} слишком большой", host_of(url));
            }
            out.extend_from_slice(&chunk);
        }
        Ok(())
    };
    tokio::time::timeout(BODY_TIMEOUT, read)
        .await
        .map_err(|_| timeout_err(url))??;
    Ok(out)
}

#[derive(Clone, Debug, PartialEq)]
pub enum Hash {
    Sha1(String),
    Sha256(String),
    Sha512(String),
}

#[derive(Clone)]
enum Hasher {
    Sha1(Sha1),
    Sha256(Sha256),
    Sha512(Sha512),
}

impl Hasher {
    fn for_hash(h: &Hash) -> Self {
        match h {
            Hash::Sha1(_) => Hasher::Sha1(Sha1::new()),
            Hash::Sha256(_) => Hasher::Sha256(Sha256::new()),
            Hash::Sha512(_) => Hasher::Sha512(Sha512::new()),
        }
    }
    fn update(&mut self, data: &[u8]) {
        match self {
            Hasher::Sha1(h) => h.update(data),
            Hasher::Sha256(h) => h.update(data),
            Hasher::Sha512(h) => h.update(data),
        }
    }
    fn finish(self) -> String {
        match self {
            Hasher::Sha1(h) => hex(&h.finalize()),
            Hasher::Sha256(h) => hex(&h.finalize()),
            Hasher::Sha512(h) => hex(&h.finalize()),
        }
    }
}

pub fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

pub fn blake3_hex(data: &[u8]) -> String {
    blake3::hash(data).to_hex().to_string()
}

pub fn sha1_hex(data: &[u8]) -> String {
    hex(&Sha1::digest(data))
}

fn expected(h: &Hash) -> String {
    match h {
        Hash::Sha1(s) | Hash::Sha256(s) | Hash::Sha512(s) => s.to_ascii_lowercase(),
    }
}

pub fn bytes_match(data: &[u8], hash: &Hash) -> bool {
    let mut h = Hasher::for_hash(hash);
    h.update(data);
    h.finish() == expected(hash)
}

/// Проверяет, что файл существует и совпадает по хэшу.
pub async fn file_matches(path: &Path, hash: &Hash) -> bool {
    match tokio::fs::read(path).await {
        Ok(data) => bytes_match(&data, hash),
        Err(_) => false,
    }
}

fn part_path(dest: &Path) -> PathBuf {
    let mut s = dest.as_os_str().to_owned();
    s.push(".part");
    PathBuf::from(s)
}

pub type ProgressFn<'a> = &'a (dyn Fn(u64, Option<u64>) + Send + Sync);

/// Скачивает файл во временный `.part`, проверяет хэш и переименовывает.
/// Если хэш известен, оборванная загрузка продолжается с того же места, в том числе после перезапуска.
/// `on_progress(получено, всего)` вызывается по мере загрузки.
pub async fn download(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    hash: Option<&Hash>,
    on_progress: ProgressFn<'_>,
) -> Result<()> {
    download_max(client, url, dest, hash, None, on_progress).await
}

/// То же, что `download`, но с жёстким пределом размера (`max_bytes`).
pub async fn download_max(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    hash: Option<&Hash>,
    max_bytes: Option<u64>,
    on_progress: ProgressFn<'_>,
) -> Result<()> {
    ensure_allowed(url)?;
    fetch_file(client, url, dest, hash, max_bytes, on_progress).await
}

/// Почему попытка не удалась: можно пробовать ещё или бесполезно.
enum Fail {
    Retry(anyhow::Error),
    Stop(anyhow::Error),
}

impl<E: Into<anyhow::Error>> From<E> for Fail {
    fn from(e: E) -> Self {
        Fail::Retry(e.into())
    }
}

async fn part_len(dest: &Path) -> u64 {
    tokio::fs::metadata(part_path(dest)).await.map(|m| m.len()).unwrap_or(0)
}

/// Попытки с докачкой. Адрес уже проверен.
async fn fetch_file(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    hash: Option<&Hash>,
    max_bytes: Option<u64>,
    on_progress: ProgressFn<'_>,
) -> Result<()> {
    if let Some(parent) = dest.parent() {
        tokio::fs::create_dir_all(parent)
            .await
            .with_context(|| format!("Не удалось создать папку {}", parent.display()))?;
    }
    let mut idle = 0;
    let mut total = 0;
    loop {
        let before = part_len(dest).await;
        let e = match try_download(client, url, dest, hash, max_bytes, on_progress).await {
            Ok(()) => return Ok(()),
            Err(Fail::Stop(e)) => return Err(e),
            Err(Fail::Retry(e)) => e,
        };
        total += 1;
        idle = if hash.is_some() && part_len(dest).await > before { 0 } else { idle + 1 };
        if idle >= ATTEMPTS || total >= MAX_ATTEMPTS {
            return Err(e);
        }
        tokio::time::sleep(Duration::from_millis(600 * idle.max(1) as u64)).await;
    }
}

/// Хэш уже скачанной части.
async fn hash_part(path: &Path, mut hasher: Hasher) -> Result<(Hasher, u64)> {
    let mut file = tokio::fs::File::open(path).await?;
    let mut buf = vec![0u8; 1 << 20];
    let mut len = 0u64;
    loop {
        let n = file.read(&mut buf).await?;
        if n == 0 {
            return Ok((hasher, len));
        }
        hasher.update(&buf[..n]);
        len += n as u64;
    }
}

/// `Content-Range: bytes 100-…` начинается ровно с `from`.
fn range_starts_at(resp: &reqwest::Response, from: u64) -> bool {
    resp.headers()
        .get(reqwest::header::CONTENT_RANGE)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.strip_prefix("bytes "))
        .and_then(|v| v.split('-').next())
        .and_then(|v| v.trim().parse::<u64>().ok())
        == Some(from)
}

async fn finish_part(tmp: &Path, dest: &Path) -> Result<(), Fail> {
    let _ = tokio::fs::remove_file(dest).await;
    tokio::fs::rename(tmp, dest)
        .await
        .with_context(|| format!("Не удалось сохранить {}", dest.display()))?;
    Ok(())
}

async fn try_download(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    hash: Option<&Hash>,
    max_bytes: Option<u64>,
    on_progress: ProgressFn<'_>,
) -> Result<(), Fail> {
    let host = host_of(url);
    let too_big = || Fail::Stop(anyhow::anyhow!("Файл с {host} слишком большой"));
    let tmp = part_path(dest);

    // Продолжаем только то, что потом проверим по хэшу.
    let mut got = 0u64;
    let mut hasher = hash.map(Hasher::for_hash);
    if let Some(h) = hash {
        if part_len(dest).await > 0 {
            if let Ok((done, len)) = hash_part(&tmp, Hasher::for_hash(h)).await {
                if done.clone().finish() == expected(h) {
                    return finish_part(&tmp, dest).await;
                }
                got = len;
                hasher = Some(done);
            }
        }
    }

    let mut req = client.get(url);
    if got > 0 {
        req = req.header(reqwest::header::RANGE, format!("bytes={got}-"));
    }
    let resp = request_file(req, url).await?;
    let status = resp.status().as_u16();
    if got > 0 && (status == 416 || (status == 206 && !range_starts_at(&resp, got))) {
        // Часть не от этого файла: следующая попытка начнёт сначала.
        let _ = tokio::fs::remove_file(&tmp).await;
        return Err(Fail::Retry(anyhow::anyhow!("{host} не продолжил загрузку")));
    }
    let permanent = matches!(status, 400..=499) && !matches!(status, 408 | 429);
    let resp = resp.error_for_status().map_err(|e| {
        let e = describe(e, url);
        if permanent {
            Fail::Stop(e)
        } else {
            Fail::Retry(e)
        }
    })?;
    if got > 0 && status != 206 {
        got = 0;
        hasher = hash.map(Hasher::for_hash);
    }

    let total = resp.content_length().map(|l| l + got);
    if let (Some(max), Some(t)) = (max_bytes, total) {
        if t > max {
            return Err(too_big());
        }
    }
    let mut file = tokio::fs::OpenOptions::new()
        .write(true)
        .create(true)
        .append(got > 0)
        .truncate(got == 0)
        .open(&tmp)
        .await
        .with_context(|| format!("Не удалось записать {}", tmp.display()))?;
    let mut stream = resp.bytes_stream();
    while let Some(chunk) = stream.next().await {
        let chunk = match chunk {
            Ok(c) => c,
            Err(e) => {
                let _ = file.flush().await;
                return Err(Fail::Retry(describe(e, url)));
            }
        };
        got += chunk.len() as u64;
        if max_bytes.is_some_and(|m| got > m) {
            drop(file);
            let _ = tokio::fs::remove_file(&tmp).await;
            return Err(too_big());
        }
        if let Some(h) = hasher.as_mut() {
            h.update(&chunk);
        }
        file.write_all(&chunk).await.context("Ошибка записи на диск")?;
        on_progress(got, total);
    }
    file.flush().await?;
    drop(file);
    if let (Some(h), Some(exp)) = (hasher, hash) {
        if h.finish() != expected(exp) {
            let _ = tokio::fs::remove_file(&tmp).await;
            return Err(Fail::Retry(anyhow::anyhow!("Файл с {host} повреждён (не совпал хэш)")));
        }
    }
    finish_part(&tmp, dest).await
}

/// Атомарная запись небольшого файла.
pub fn write_atomic(path: &Path, data: &[u8]) -> Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)
            .with_context(|| format!("Не удалось создать папку {}", parent.display()))?;
    }
    let tmp = part_path(path);
    std::fs::write(&tmp, data).with_context(|| format!("Не удалось записать {}", tmp.display()))?;
    std::fs::rename(&tmp, path).with_context(|| format!("Не удалось сохранить {}", path.display()))?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn host_parsing() {
        assert_eq!(host_of("https://api.modrinth.com/v2/x?y=1"), "api.modrinth.com");
        assert!(ensure_allowed("https://cdn.modrinth.com/data/a.jar").is_ok());
        assert!(ensure_allowed("https://example.com/a.jar").is_err());
        assert!(ensure_allowed("http://cdn.modrinth.com/a.jar").is_err());
    }

    #[test]
    fn sha1_known() {
        assert_eq!(sha1_hex(b"abc"), "a9993e364706816aba3e25717850c26c9cd0d89d");
        assert!(bytes_match(
            b"abc",
            &Hash::Sha1("A9993E364706816ABA3E25717850C26C9CD0D89D".into())
        ));
    }

    /// Мини-сервер: на каждое соединение отвечает очередной функцией и закрывает его.
    fn serve(replies: Vec<fn(&str) -> Vec<u8>>) -> (String, std::thread::JoinHandle<Vec<String>>) {
        use std::io::{Read, Write};
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}/f.bin", l.local_addr().unwrap());
        let join = std::thread::spawn(move || {
            let mut seen = Vec::new();
            for reply in replies {
                let (mut s, _) = l.accept().unwrap();
                let mut buf = [0u8; 4096];
                let n = s.read(&mut buf).unwrap();
                let req = String::from_utf8_lossy(&buf[..n]).to_ascii_lowercase();
                s.write_all(&reply(&req)).unwrap();
                seen.push(req);
            }
            seen
        });
        (url, join)
    }

    const BODY: &[u8] = b"0123456789";

    fn cut(_: &str) -> Vec<u8> {
        [b"HTTP/1.1 200 OK\r\nContent-Length: 10\r\nConnection: close\r\n\r\n".as_slice(), &BODY[..4]].concat()
    }
    fn whole(_: &str) -> Vec<u8> {
        [b"HTTP/1.1 200 OK\r\nContent-Length: 10\r\nConnection: close\r\n\r\n".as_slice(), BODY].concat()
    }
    fn rest(_: &str) -> Vec<u8> {
        [
            b"HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 4-9/10\r\nContent-Length: 6\r\nConnection: close\r\n\r\n".as_slice(),
            &BODY[4..],
        ]
        .concat()
    }
    fn missing(_: &str) -> Vec<u8> {
        b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_vec()
    }

    async fn fetch(url: &str, dest: &Path, hash: Option<&Hash>) -> Result<()> {
        let client = reqwest::Client::builder().no_proxy().build().unwrap();
        fetch_file(&client, url, dest, hash, None, &|_, _| {}).await
    }

    #[tokio::test]
    async fn a_broken_download_continues_from_the_same_byte() {
        let d = crate::util::TempDir::new("net-resume");
        let dest = d.path().join("f.bin");
        let hash = Hash::Sha1(sha1_hex(BODY));
        let (url, server) = serve(vec![cut, rest]);
        fetch(&url, &dest, Some(&hash)).await.unwrap();
        assert_eq!(std::fs::read(&dest).unwrap(), BODY);
        assert!(!part_path(&dest).exists());
        let seen = server.join().unwrap();
        assert!(!seen[0].contains("range:"));
        assert!(seen[1].contains("range: bytes=4-"));
    }

    #[tokio::test]
    async fn a_server_without_ranges_and_a_foreign_part_start_over() {
        let d = crate::util::TempDir::new("net-restart");
        let dest = d.path().join("f.bin");
        let hash = Hash::Sha1(sha1_hex(BODY));
        // Чужой хвост от другой версии файла: сервер «продолжает», хэш не сходится, вторая попытка с нуля.
        std::fs::write(part_path(&dest), b"abcd").unwrap();
        let (url, server) = serve(vec![rest, whole]);
        fetch(&url, &dest, Some(&hash)).await.unwrap();
        assert_eq!(std::fs::read(&dest).unwrap(), BODY);
        assert!(!server.join().unwrap()[1].contains("range:"));
        // Сервер не умеет продолжать и отдаёт всё целиком.
        std::fs::write(part_path(&dest), &BODY[..4]).unwrap();
        let (url, server) = serve(vec![whole]);
        fetch(&url, &dest, Some(&hash)).await.unwrap();
        assert_eq!(std::fs::read(&dest).unwrap(), BODY);
        server.join().unwrap();
        // Готовая часть не требует сети.
        std::fs::write(part_path(&dest), BODY).unwrap();
        fetch("http://127.0.0.1:1/f.bin", &dest, Some(&hash)).await.unwrap();
    }

    #[tokio::test]
    async fn without_a_hash_nothing_is_continued_and_404_is_final() {
        let d = crate::util::TempDir::new("net-nohash");
        let dest = d.path().join("f.bin");
        std::fs::write(part_path(&dest), b"abcd").unwrap();
        let (url, server) = serve(vec![whole]);
        fetch(&url, &dest, None).await.unwrap();
        assert_eq!(std::fs::read(&dest).unwrap(), BODY);
        assert!(!server.join().unwrap()[0].contains("range:"));
        let (url, server) = serve(vec![missing]);
        assert!(fetch(&url, &d.path().join("g.bin"), None).await.is_err());
        server.join().unwrap();
    }

    #[tokio::test]
    async fn one_dropped_connection_does_not_fail_a_short_request() {
        // Порт свободен, но слушатель появится только через секунду: первые попытки получат отказ.
        let probe = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = probe.local_addr().unwrap();
        drop(probe);
        let server = std::thread::spawn(move || {
            use std::io::{Read, Write};
            std::thread::sleep(Duration::from_millis(600));
            let l = std::net::TcpListener::bind(addr).unwrap();
            let (mut s, _) = l.accept().unwrap();
            let _ = s.read(&mut [0u8; 2048]).unwrap();
            s.write_all(&whole("")).unwrap();
        });
        let client = reqwest::Client::builder().no_proxy().build().unwrap();
        assert_eq!(get_text(&client, &format!("http://{addr}/x")).await.unwrap(), "0123456789");
        server.join().unwrap();
    }

    #[test]
    fn silent_hosts_are_remembered_for_a_while() {
        let t = Instant::now();
        let mut o = Outage::default();
        assert!(!o.is_down("a", t));
        o.failed("a", t);
        o.failed("a", t);
        assert!(o.is_down("a", t));
        assert!(!o.is_down("b", t), "один сбойный адрес не закрывает остальные");
        o.failed("b", t);
        assert!(o.is_down("c", t), "два разных — сети нет");
        assert!(!o.is_down("a", t + DOWN_WINDOW));
    }
}
