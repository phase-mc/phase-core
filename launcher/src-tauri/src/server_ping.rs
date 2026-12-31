//! Живой статус сервера для карточек «Продолжить»: тот же запрос, которым список серверов в самой игре узнаёт число
//! игроков (Server List Ping). Отвечает только сервер игрока, больше никуда ничего не уходит.

use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;

const DEFAULT_PORT: u16 = 25565;
/// На всё вместе: адрес, соединение, ответ.
const TIMEOUT: Duration = Duration::from_secs(5);
/// Ответ с иконкой сервера занимает десятки килобайт; больше читать незачем.
const MAX_RESPONSE: usize = 512 * 1024;

#[derive(Serialize, Debug, Clone, PartialEq, Default)]
#[serde(rename_all = "camelCase")]
pub struct ServerStatus {
    pub online: bool,
    pub players: Option<u32>,
    pub max_players: Option<u32>,
    pub ping_ms: Option<u32>,
}

/// Статус по адресу `host[:port]`. Любая неудача — «не отвечает», а не ошибка.
pub async fn status(address: &str) -> ServerStatus {
    match tokio::time::timeout(TIMEOUT, query(address)).await {
        Ok(Ok(s)) => s,
        _ => ServerStatus::default(),
    }
}

async fn query(address: &str) -> std::io::Result<ServerStatus> {
    let (host, port) = target(address).await.ok_or_else(|| bad("address"))?;
    let mut stream = TcpStream::connect((host.as_str(), port)).await?;
    stream.set_nodelay(true)?;
    stream.write_all(&hello(&host, port)).await?;
    let (players, max_players) = read_status(&mut stream).await?;
    let ping_ms = ping(&mut stream).await.ok();
    Ok(ServerStatus { online: true, players, max_players, ping_ms })
}

/// Куда стучаться. Без порта в адресе игра сначала спрашивает у DNS запись `_minecraft._tcp`.
async fn target(address: &str) -> Option<(String, u16)> {
    if !crate::launch::valid_server_address(address) {
        return None;
    }
    if let Some((host, port)) = address.split_once(':') {
        return Some((host.to_string(), port.parse().ok()?));
    }
    let host = address.to_string();
    if host.contains('.') && host.parse::<std::net::IpAddr>().is_err() {
        let name = format!("_minecraft._tcp.{host}");
        if let Ok(Some(found)) = tokio::task::spawn_blocking(move || srv(&name)).await {
            return Some(found);
        }
    }
    Some((host, DEFAULT_PORT))
}

#[cfg(windows)]
fn srv(name: &str) -> Option<(String, u16)> {
    use windows_sys::Win32::NetworkManagement::Dns::{
        DnsFree, DnsFreeRecordList, DnsQuery_W, DNS_QUERY_STANDARD, DNS_RECORDA, DNS_TYPE_SRV,
    };
    let wide: Vec<u16> = name.encode_utf16().chain([0]).collect();
    let mut list: *mut DNS_RECORDA = std::ptr::null_mut();
    // SAFETY: имя заканчивается нулём и живёт до конца вызова; список освобождается ниже.
    let code = unsafe {
        DnsQuery_W(wide.as_ptr(), DNS_TYPE_SRV, DNS_QUERY_STANDARD, std::ptr::null_mut(), &mut list, std::ptr::null_mut())
    };
    let mut found = None;
    if code == 0 {
        let mut at = list;
        while !at.is_null() && found.is_none() {
            // SAFETY: `at` — звено списка, который вернула DnsQuery_W и который ещё не освобождён.
            let record = unsafe { &*at };
            if record.wType == DNS_TYPE_SRV {
                // SAFETY: у записи этого типа заполнено поле SRV; строки в ответе DnsQuery_W — UTF-16 с нулём в конце.
                let (host, port) = unsafe {
                    let data = record.Data.SRV;
                    (windows_core::PCWSTR(data.pNameTarget as *const u16).to_string().unwrap_or_default(), data.wPort)
                };
                let host = host.trim_end_matches('.').to_string();
                if port != 0 && crate::launch::valid_server_address(&host) {
                    found = Some((host, port));
                }
            }
            at = record.pNext;
        }
    }
    if !list.is_null() {
        // SAFETY: список получен от DnsQuery_W и освобождается один раз.
        unsafe { DnsFree(list as *const _, DnsFreeRecordList) };
    }
    found
}

#[cfg(not(windows))]
fn srv(_name: &str) -> Option<(String, u16)> {
    None
}

/// Рукопожатие «хочу статус» и сам запрос.
fn hello(host: &str, port: u16) -> Vec<u8> {
    let mut body = vec![0x00];
    // Версия протокола −1: спрашиваем статус, а не входим.
    varint(&mut body, u32::MAX);
    varint(&mut body, host.len() as u32);
    body.extend_from_slice(host.as_bytes());
    body.extend_from_slice(&port.to_be_bytes());
    body.push(0x01);
    let mut out = Vec::with_capacity(body.len() + 4);
    varint(&mut out, body.len() as u32);
    out.extend_from_slice(&body);
    out.extend_from_slice(&[0x01, 0x00]);
    out
}

#[derive(Deserialize)]
struct Reply {
    players: Option<Players>,
}

#[derive(Deserialize)]
struct Players {
    online: Option<i64>,
    max: Option<i64>,
}

async fn read_status(stream: &mut (impl AsyncRead + Unpin)) -> std::io::Result<(Option<u32>, Option<u32>)> {
    let _packet = read_varint(stream).await?;
    if read_varint(stream).await? != 0 {
        return Err(bad("packet"));
    }
    let len = read_varint(stream).await? as usize;
    if len == 0 || len > MAX_RESPONSE {
        return Err(bad("length"));
    }
    let mut json = vec![0; len];
    stream.read_exact(&mut json).await?;
    let reply: Reply = serde_json::from_slice(&json).map_err(|_| bad("json"))?;
    let count = |n: Option<i64>| n.and_then(|n| u32::try_from(n).ok());
    Ok(reply.players.map_or((None, None), |p| (count(p.online), count(p.max))))
}

async fn ping(stream: &mut TcpStream) -> std::io::Result<u32> {
    let start = Instant::now();
    let mut packet = vec![9, 0x01];
    packet.extend_from_slice(&1u64.to_be_bytes());
    stream.write_all(&packet).await?;
    let mut answer = [0; 10];
    tokio::time::timeout(Duration::from_millis(1500), stream.read_exact(&mut answer))
        .await
        .map_err(|_| bad("ping"))??;
    Ok(start.elapsed().as_millis().clamp(1, 9999) as u32)
}

fn varint(out: &mut Vec<u8>, mut v: u32) {
    while v >= 0x80 {
        out.push(v as u8 | 0x80);
        v >>= 7;
    }
    out.push(v as u8);
}

async fn read_varint(stream: &mut (impl AsyncRead + Unpin)) -> std::io::Result<u32> {
    let mut v = 0u32;
    for shift in (0..35).step_by(7) {
        let b = stream.read_u8().await?;
        v |= u32::from(b & 0x7f) << shift;
        if b & 0x80 == 0 {
            return Ok(v);
        }
    }
    Err(bad("varint"))
}

fn bad(what: &str) -> std::io::Error {
    std::io::Error::new(std::io::ErrorKind::InvalidData, what.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::net::TcpListener;

    fn reply(json: &str) -> Vec<u8> {
        let mut body = vec![0x00];
        varint(&mut body, json.len() as u32);
        body.extend_from_slice(json.as_bytes());
        let mut out = Vec::new();
        varint(&mut out, body.len() as u32);
        out.extend_from_slice(&body);
        out
    }

    /// Сервер на своём компьютере: отвечает `answer`, затем возвращает пинг, если просили.
    async fn serve(answer: Vec<u8>, pong: bool) -> String {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap().to_string();
        tokio::spawn(async move {
            let (mut s, _) = listener.accept().await.unwrap();
            let len = read_varint(&mut s).await.unwrap() as usize;
            let mut hello = vec![0; len + 2];
            s.read_exact(&mut hello).await.unwrap();
            assert_eq!(&hello[len - 1..], &[0x01, 0x01, 0x00]);
            s.write_all(&answer).await.unwrap();
            let mut ping = [0; 10];
            if s.read_exact(&mut ping).await.is_ok() && pong {
                s.write_all(&ping).await.unwrap();
            }
        });
        addr
    }

    #[test]
    fn varint_matches_protocol() {
        for (v, bytes) in [(0, vec![0]), (127, vec![0x7f]), (128, vec![0x80, 1]), (u32::MAX, vec![0xff, 0xff, 0xff, 0xff, 0x0f])] {
            let mut out = Vec::new();
            varint(&mut out, v);
            assert_eq!(out, bytes);
        }
    }

    #[tokio::test]
    async fn reads_players_and_ping() {
        let json = r#"{"version":{"name":"1.21.1","protocol":767},"players":{"max":100,"online":7},"description":"x"}"#;
        let s = status(&serve(reply(json), true).await).await;
        assert!(s.online && s.ping_ms.is_some());
        assert_eq!((s.players, s.max_players), (Some(7), Some(100)));
    }

    #[tokio::test]
    async fn hides_players_when_server_does() {
        let s = status(&serve(reply(r#"{"description":{"text":""}}"#), true).await).await;
        assert_eq!((s.online, s.players, s.max_players), (true, None, None));
        let s = status(&serve(reply(r#"{"players":{"max":-1,"online":-5}}"#), true).await).await;
        assert_eq!((s.online, s.players, s.max_players), (true, None, None));
    }

    #[tokio::test]
    async fn garbage_and_silence_mean_offline() {
        let mut huge = vec![0x05, 0x00];
        varint(&mut huge, u32::MAX);
        for answer in [reply("not json"), huge, vec![0xff; 12], vec![0x02, 0x09, 0x00]] {
            assert_eq!(status(&serve(answer, false).await).await, ServerStatus::default());
        }
        let free = TcpListener::bind("127.0.0.1:0").await.unwrap().local_addr().unwrap();
        assert_eq!(status(&free.to_string()).await, ServerStatus::default());
        assert_eq!(status("bad host").await, ServerStatus::default());
    }

    #[tokio::test]
    async fn explicit_port_skips_dns() {
        assert_eq!(target("play.example.net:25570").await, Some(("play.example.net".into(), 25570)));
        assert_eq!(target("192.168.0.5").await, Some(("192.168.0.5".into(), DEFAULT_PORT)));
        assert_eq!(target("localhost").await, Some(("localhost".into(), DEFAULT_PORT)));
    }
}
