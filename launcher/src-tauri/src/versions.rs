//! Какие версии Minecraft умеет запускать лаунчер: релизы Mojang, для которых есть стабильный
//! Fabric, от 1.16.5 и новее. Список кэшируется в `<appData>/game-versions.json`.

use crate::error::{ApiError, ApiResult};
use crate::mc::{DEFAULT_MC_VERSION, MANIFEST_URL};
use crate::net;
use crate::paths::Paths;
use anyhow::{bail, Result};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::path::PathBuf;
use std::time::Duration;

const FABRIC_GAME_URL: &str = "https://meta.fabricmc.net/v2/versions/game";
const MIN: (u32, u32, u32) = (1, 16, 5);
/// С этой версии игра умеет quickPlay — прямой вход в мир или на сервер.
const QUICK_PLAY_SINCE: (u32, u32, u32) = (1, 20, 0);
const DEFAULT_RELEASE_TIME: &str = "2024-08-08T12:24:45+00:00";
const CACHE_TTL: Duration = Duration::from_secs(3600);
const FETCH_TIMEOUT: Duration = Duration::from_secs(20);

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Release {
    pub id: String,
    pub release_time: String,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GameVersion {
    pub id: String,
    pub release_time: String,
    pub recommended: bool,
    /// Есть подходящий jar мода Phase Core.
    pub phase_mod: bool,
}

#[derive(Deserialize)]
struct Manifest {
    versions: Vec<ManifestVersion>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct ManifestVersion {
    id: String,
    #[serde(rename = "type")]
    kind: String,
    release_time: String,
}

#[derive(Deserialize)]
struct FabricGame {
    version: String,
    #[serde(default)]
    stable: bool,
}

/// `1.21`, `1.21.1`, `26.4.1`: только цифры и точки. Строка идёт в пути и URL.
fn parse(id: &str) -> Option<(u32, u32, u32)> {
    let parts: Vec<&str> = id.split('.').collect();
    if !(2..=3).contains(&parts.len())
        || parts.iter().any(|p| !(1..=3).contains(&p.len()) || !p.bytes().all(|b| b.is_ascii_digit()))
    {
        return None;
    }
    let n = |i: usize| parts.get(i).and_then(|p| p.parse().ok()).unwrap_or(0);
    Some((n(0), n(1), n(2)))
}

pub fn is_valid_id(id: &str) -> bool {
    parse(id).is_some()
}

/// Мир, записанный игрой `world` (имя версии из `level.dat`), новее релиза `profile`.
/// Снимки (`25w14a`) номера релиза не имеют — о них предупреждаем всегда.
pub fn world_is_newer(world: &str, profile: &str) -> bool {
    let number: String = world.chars().take_while(|c| c.is_ascii_digit() || *c == '.').collect();
    match (parse(&number), parse(profile)) {
        (Some(w), Some(p)) => w > p,
        _ => world.as_bytes().get(2) == Some(&b'w'),
    }
}

/// Корректный номер релиза не старше 1.16.5 (есть ли он в списке — `ensure_supported`).
pub fn in_range(id: &str) -> bool {
    parse(id).is_some_and(|v| v >= MIN)
}

pub fn has_quick_play(id: &str) -> bool {
    parse(id).is_some_and(|v| v >= QUICK_PLAY_SINCE)
}

/// Релизы из манифеста Mojang, пересечённые со стабильными версиями Fabric; новые сверху.
pub fn filter_releases(manifest: &str, fabric: &str) -> Result<Vec<Release>> {
    let manifest: Manifest = serde_json::from_str(manifest)?;
    let fabric: Vec<FabricGame> = serde_json::from_str(fabric)?;
    let stable: HashSet<String> = fabric.into_iter().filter(|g| g.stable).map(|g| g.version).collect();
    let mut out: Vec<Release> = manifest
        .versions
        .into_iter()
        .filter(|v| v.kind == "release" && in_range(&v.id) && stable.contains(&v.id))
        .map(|v| Release { id: v.id, release_time: v.release_time })
        .collect();
    out.sort_by(|a, b| b.release_time.cmp(&a.release_time));
    if out.is_empty() {
        bail!("Список версий пуст");
    }
    Ok(out)
}

fn cache_file(paths: &Paths) -> PathBuf {
    paths.root.join("game-versions.json")
}

fn read_cache(paths: &Paths) -> Option<Vec<Release>> {
    let text = std::fs::read_to_string(cache_file(paths)).ok()?;
    let mut list: Vec<Release> = serde_json::from_str(&text).ok()?;
    list.retain(|r| in_range(&r.id));
    (!list.is_empty()).then_some(list)
}

fn cache_is_fresh(paths: &Paths) -> bool {
    std::fs::metadata(cache_file(paths))
        .and_then(|m| m.modified())
        .ok()
        .and_then(|t| t.elapsed().ok())
        .is_some_and(|age| age < CACHE_TTL)
}

/// Свежий ответ сети пишется в кэш; без него — кэш, без кэша — только версия по умолчанию.
fn settle(paths: &Paths, fetched: Result<Vec<Release>>) -> Vec<Release> {
    match fetched {
        Ok(list) => {
            if let Ok(text) = serde_json::to_vec(&list) {
                let _ = net::write_atomic(&cache_file(paths), &text);
            }
            list
        }
        Err(_) => read_cache(paths).unwrap_or_else(|| {
            vec![Release {
                id: DEFAULT_MC_VERSION.to_string(),
                release_time: DEFAULT_RELEASE_TIME.to_string(),
            }]
        }),
    }
}

async fn fetch(client: &reqwest::Client) -> Result<Vec<Release>> {
    let both = async {
        let (m, f) = futures::try_join!(net::get_text(client, MANIFEST_URL), net::get_text(client, FABRIC_GAME_URL))?;
        filter_releases(&m, &f)
    };
    tokio::time::timeout(FETCH_TIMEOUT, both)
        .await
        .map_err(|_| ApiError::network("Список версий не ответил вовремя"))?
}

pub async fn releases(client: &reqwest::Client, paths: &Paths) -> Vec<Release> {
    if cache_is_fresh(paths) {
        if let Some(list) = read_cache(paths) {
            return list;
        }
    }
    settle(paths, fetch(client).await)
}

pub fn describe(releases: Vec<Release>, has_mod: impl Fn(&str) -> bool) -> Vec<GameVersion> {
    releases
        .into_iter()
        .map(|r| {
            let phase_mod = has_mod(&r.id);
            GameVersion {
                id: r.id,
                release_time: r.release_time,
                recommended: phase_mod,
                phase_mod,
            }
        })
        .collect()
}

fn check_listed(id: &str, list: &[Release]) -> ApiResult<()> {
    if id == DEFAULT_MC_VERSION || (in_range(id) && list.iter().any(|r| r.id == id)) {
        Ok(())
    } else {
        Err(ApiError::invalid_input("Эта версия Minecraft не поддерживается"))
    }
}

/// Без сети и без кэша список состоит из одной версии по умолчанию: это не «не поддерживается».
fn judge(paths: &Paths, id: &str, list: &[Release]) -> ApiResult<()> {
    check_listed(id, list).map_err(|e| {
        if in_range(id) && read_cache(paths).is_none() {
            ApiError::network("Нет связи со списком версий Minecraft — проверьте интернет и повторите")
        } else {
            e
        }
    })
}

/// Проверка версии, пришедшей снаружи (создание профиля, модпак, поиск).
pub async fn ensure_supported(client: &reqwest::Client, paths: &Paths, id: &str) -> ApiResult<()> {
    if !in_range(id) {
        return check_listed(id, &[]);
    }
    if id == DEFAULT_MC_VERSION {
        return Ok(());
    }
    let list = releases(client, paths).await;
    judge(paths, id, &list)
}

#[cfg(test)]
mod tests {
    #[test]
    fn newer_worlds() {
        use super::world_is_newer as newer;
        assert!(newer("1.21.4", "1.21.1") && newer("26.1", "1.21.11") && newer("25w14a", "1.21.1"));
        assert!(!newer("1.21.1", "1.21.1") && !newer("1.20.4", "1.21.1") && !newer("1.21.1-rc1", "1.21.1"));
        assert!(!newer("1.21 Pre-Release 1", "1.21") && !newer("что-то", "1.21.1"));
    }

    use super::*;
    use crate::error::ErrorCode;
    use crate::util::TempDir;

    const MANIFEST: &str = r#"{"versions":[
        {"id":"26.5-snapshot-1","type":"snapshot","releaseTime":"2026-12-20T00:00:00+00:00"},
        {"id":"26.4.1","type":"release","releaseTime":"2026-12-17T00:00:00+00:00"},
        {"id":"1.21.1","type":"release","releaseTime":"2024-08-08T00:00:00+00:00"},
        {"id":"1.16.5","type":"release","releaseTime":"2021-01-14T00:00:00+00:00"},
        {"id":"1.16.4","type":"release","releaseTime":"2020-10-29T00:00:00+00:00"},
        {"id":"1.20.9","type":"release","releaseTime":"2025-01-01T00:00:00+00:00"}
    ]}"#;
    const FABRIC: &str = r#"[{"version":"26.5-snapshot-1","stable":false},{"version":"1.16.4","stable":true},
        {"version":"1.16.5","stable":true},{"version":"26.4.1","stable":true},{"version":"1.21.1","stable":true}]"#;

    #[test]
    fn unknown_list_is_a_network_error() {
        let d = TempDir::new("versions");
        let paths = Paths::new(d.path().to_path_buf());
        let fallback = settle(&paths, Err(anyhow::anyhow!("нет сети")));
        assert_eq!(judge(&paths, "1.20.1", &fallback).unwrap_err().code, ErrorCode::Network);
        assert_eq!(judge(&paths, "1.16.4", &fallback).unwrap_err().code, ErrorCode::InvalidInput);
        let online = settle(&paths, filter_releases(MANIFEST, FABRIC));
        assert_eq!(judge(&paths, "1.20.9", &online).unwrap_err().code, ErrorCode::InvalidInput);
        assert!(judge(&paths, "1.16.5", &online).is_ok());
    }

    #[test]
    fn list_is_stable_releases_from_1_16_5_newest_first() {
        let list = filter_releases(MANIFEST, FABRIC).unwrap();
        let ids: Vec<&str> = list.iter().map(|r| r.id.as_str()).collect();
        assert_eq!(ids, ["26.4.1", "1.21.1", "1.16.5"]);
        let out = describe(list, |v| v == "1.21.1");
        assert!(out[1].phase_mod && out[1].recommended && !out[0].phase_mod && !out[0].recommended);
        let json = serde_json::to_value(&out[0]).unwrap();
        assert!(json["releaseTime"].is_string() && json["phaseMod"].is_boolean());
        assert!(filter_releases(MANIFEST, "[]").is_err());
    }

    #[test]
    fn offline_uses_cache_then_default_only() {
        let d = TempDir::new("versions");
        let paths = Paths::new(d.path().to_path_buf());
        let offline = || Err(anyhow::anyhow!("нет сети"));
        let none = settle(&paths, offline());
        assert_eq!(none.len(), 1);
        assert_eq!(none[0].id, "1.21.1");
        let online = settle(&paths, filter_releases(MANIFEST, FABRIC));
        assert_eq!(settle(&paths, offline()), online);
        assert!(cache_is_fresh(&paths));
        std::fs::write(cache_file(&paths), r#"[{"id":"../evil","releaseTime":""}]"#).unwrap();
        assert_eq!(settle(&paths, offline())[0].id, "1.21.1");
    }

    #[test]
    fn foreign_strings_are_rejected() {
        let list = filter_releases(MANIFEST, FABRIC).unwrap();
        for bad in ["../evil", "1.21.1/..", "1.16.4", "1.21.99", "26", "", "1..2", "1.21.1?a=1", "1.21-pre1", "1.21.1111"] {
            assert_eq!(check_listed(bad, &list).unwrap_err().code, ErrorCode::InvalidInput, "{bad}");
        }
        assert!(check_listed("26.4.1", &list).is_ok());
        assert!(check_listed("1.21.1", &[]).is_ok());
    }

    #[test]
    fn quick_play_starts_at_1_20() {
        for no in ["1.16.5", "1.17.1", "1.19.4", "bad"] {
            assert!(!has_quick_play(no), "{no}");
        }
        for yes in ["1.20", "1.20.1", "1.21.1", "26.1", "26.4.1"] {
            assert!(has_quick_play(yes), "{yes}");
        }
    }
}
