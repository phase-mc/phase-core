//! Сеть: клиент с таймаутами, загрузка с проверкой хэша и атомарной записью.

use crate::error::ApiError;
use anyhow::{bail, Context, Result};
use futures::StreamExt;
use serde::de::DeserializeOwned;
use sha1::Sha1;
use sha2::{Digest, Sha256, Sha512};
use std::path::{Path, PathBuf};
use std::time::Duration;
use tokio::io::AsyncWriteExt;

pub const USER_AGENT: &str =
    concat!("phase-core-launcher/", env!("CARGO_PKG_VERSION"), " (phase.yeskendir.com)");
const BODY_TIMEOUT: Duration = Duration::from_secs(60);
const ATTEMPTS: u32 = 3;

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
];

pub fn client() -> Result<reqwest::Client> {
    reqwest::Client::builder()
        .user_agent(USER_AGENT)
        .connect_timeout(Duration::from_secs(15))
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
    let msg = if e.is_timeout() {
        format!("{host} не ответил вовремя. Попробуй ещё раз")
    } else if e.is_connect() {
        format!("Нет соединения с {host}. Проверь интернет")
    } else if let Some(status) = e.status() {
        format!("{host} вернул ошибку {}", status.as_u16())
    } else {
        format!("Ошибка сети при обращении к {host}")
    };
    ApiError::network(msg).into()
}

async fn send(client: &reqwest::Client, url: &str) -> Result<reqwest::Response> {
    ensure_allowed(url)?;
    client
        .get(url)
        .send()
        .await
        .and_then(|r| r.error_for_status())
        .map_err(|e| describe(e, url))
}

/// Отправляет запрос без проверки статуса (нужно, чтобы отличить 204/404).
pub async fn get_raw(client: &reqwest::Client, url: &str) -> Result<reqwest::Response> {
    ensure_allowed(url)?;
    client.get(url).send().await.map_err(|e| describe(e, url))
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
    let resp = client
        .post(url)
        .json(body)
        .timeout(Duration::from_secs(30))
        .send()
        .await
        .and_then(|r| r.error_for_status())
        .map_err(|e| describe(e, url))?;
    let text = resp.text().await.map_err(|e| describe(e, url))?;
    serde_json::from_str(&text).with_context(|| format!("Некорректный ответ от {}", host_of(url)))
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
    let mut last = None;
    for attempt in 0..ATTEMPTS {
        if attempt > 0 {
            tokio::time::sleep(Duration::from_millis(600 * attempt as u64)).await;
        }
        match try_download(client, url, dest, hash, max_bytes, on_progress).await {
            Ok(()) => return Ok(()),
            Err(e) => last = Some(e),
        }
    }
    Err(last.unwrap_or_else(|| ApiError::network("Загрузка не удалась").into()))
}

async fn try_download(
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
    let resp = send(client, url).await?;
    let total = resp.content_length();
    if let (Some(max), Some(t)) = (max_bytes, total) {
        if t > max {
            bail!("Файл с {} слишком большой", host_of(url));
        }
    }
    let tmp = part_path(dest);
    let mut file = tokio::fs::File::create(&tmp)
        .await
        .with_context(|| format!("Не удалось записать {}", tmp.display()))?;
    let mut hasher = hash.map(Hasher::for_hash);
    let mut got: u64 = 0;
    let mut stream = resp.bytes_stream();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk.map_err(|e| describe(e, url))?;
        got += chunk.len() as u64;
        if max_bytes.is_some_and(|m| got > m) {
            drop(file);
            let _ = tokio::fs::remove_file(&tmp).await;
            bail!("Файл с {} слишком большой", host_of(url));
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
            bail!("Файл с {} повреждён (не совпал хэш)", host_of(url));
        }
    }
    let _ = tokio::fs::remove_file(dest).await;
    tokio::fs::rename(&tmp, dest)
        .await
        .with_context(|| format!("Не удалось сохранить {}", dest.display()))?;
    Ok(())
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
}
