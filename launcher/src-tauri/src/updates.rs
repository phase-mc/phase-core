//! Обновления модов профиля через Modrinth (`version_files/update`).

use crate::content::{self, ContentIndex, ContentKind, ContentRecord, MrFile, MrVersion, DISABLED_SUFFIX};
use crate::error::{ApiError, ErrorCode};
use crate::fabric_meta;
use crate::net::{self, Hash};
use crate::paths::{is_safe_file_name, Paths};
use anyhow::{bail, Result};
use serde::{Deserialize, Serialize};
use serde_json::json;
use std::collections::HashMap;
use std::path::{Path, PathBuf};

const API: &str = "https://api.modrinth.com/v2";
const MAX_MODS: usize = 400;
pub(crate) const MAX_JAR_BYTES: u64 = 200 << 20;

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct UpdateItem {
    /// Файл в `mods/` (его принимает `content_update`).
    pub file: String,
    pub project_id: String,
    pub name: String,
    pub icon_url: Option<String>,
    pub current_version: Option<String>,
    pub new_version: String,
    pub version_id: String,
}

#[derive(Deserialize, Debug)]
struct MrProjectLite {
    id: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    icon_url: Option<String>,
}

pub(crate) fn mod_files(game_dir: &Path) -> Vec<(String, PathBuf)> {
    let Ok(entries) = std::fs::read_dir(ContentKind::Mod.dir(game_dir)) else {
        return Vec::new();
    };
    let mut out: Vec<(String, PathBuf)> = entries
        .flatten()
        .filter_map(|e| {
            let name = e.file_name().to_string_lossy().to_string();
            let meta = std::fs::symlink_metadata(e.path()).ok()?;
            (is_safe_file_name(&name)
                && content::base_name(&name).ends_with(".jar")
                && meta.is_file()
                && meta.len() <= MAX_JAR_BYTES)
                .then(|| (name, e.path()))
        })
        .collect();
    out.sort();
    out.truncate(MAX_MODS);
    out
}

pub(crate) fn sha1_of(path: &Path) -> Option<String> {
    Some(net::sha1_hex(&std::fs::read(path).ok()?))
}

fn query_body(hashes: &[String], mc: &str) -> serde_json::Value {
    json!({
        "hashes": hashes,
        "algorithm": "sha1",
        "loaders": ["fabric"],
        "game_versions": [mc],
    })
}

/// Основной (или первый подходящий) `.jar` версии.
pub(crate) fn pick_jar(v: &MrVersion) -> Option<&MrFile> {
    let ok = |f: &&MrFile| is_safe_file_name(&f.filename) && f.filename.to_lowercase().ends_with(".jar");
    v.files.iter().filter(ok).find(|f| f.primary).or_else(|| v.files.iter().find(ok))
}

pub(crate) fn fits_game(v: &MrVersion, mc: &str) -> bool {
    v.game_versions.iter().any(|g| g == mc) && v.loaders.iter().any(|l| l == "fabric")
}

/// Сводит локальные моды и ответы Modrinth в список обновлений.
pub fn build_updates(
    local: &[(String, String)],
    latest: &HashMap<String, MrVersion>,
    current: &HashMap<String, MrVersion>,
    index: &ContentIndex,
    projects: &HashMap<String, (String, Option<String>)>,
    mc: &str,
) -> Vec<UpdateItem> {
    let mut out = Vec::new();
    let mut seen_projects: Vec<&str> = Vec::new();
    for (file, hash) in local {
        let Some(new) = latest.get(hash) else { continue };
        if !fits_game(new, mc) {
            continue;
        }
        let Some(new_file) = pick_jar(new) else { continue };
        if new_file.hashes.sha1.as_deref().is_some_and(|h| h.eq_ignore_ascii_case(hash)) {
            continue;
        }
        let cur = current.get(hash);
        // Не меняем релиз на менее стабильную сборку.
        if cur.is_some_and(|c| content::rank(&new.version_type) > content::rank(&c.version_type)) {
            continue;
        }
        if cur.is_some_and(|c| c.id == new.id) {
            continue;
        }
        if seen_projects.contains(&new.project_id.as_str()) {
            continue;
        }
        let rec = index.record(ContentKind::Mod, file);
        // Ядро лаунчер обновляет сам при запуске — совместимой связкой. Закреплённое не предлагаем.
        if rec.is_some_and(|r| r.core || r.pinned) {
            continue;
        }
        seen_projects.push(&new.project_id);
        let proj = projects.get(&new.project_id);
        let name = rec
            .and_then(|r| r.name.clone())
            .or_else(|| proj.map(|p| p.0.clone()).filter(|n| !n.is_empty()))
            .unwrap_or_else(|| content::base_name(file).trim_end_matches(".jar").to_string());
        out.push(UpdateItem {
            file: file.clone(),
            project_id: new.project_id.clone(),
            name,
            icon_url: rec.and_then(|r| r.icon_url.clone()).or_else(|| proj.and_then(|p| p.1.clone())),
            current_version: rec
                .and_then(|r| r.version.clone())
                .or_else(|| cur.map(|c| c.version_number.clone()).filter(|v| !v.is_empty())),
            new_version: new.version_number.clone(),
            version_id: new.id.clone(),
        });
    }
    out
}

/// Названия и значки проектов по их id; сбой запроса — пустой список, это только оформление.
pub(crate) async fn projects<'a>(
    client: &reqwest::Client,
    ids: impl Iterator<Item = &'a str>,
) -> Result<HashMap<String, (String, Option<String>)>> {
    let mut ids: Vec<&str> = ids.filter(|i| content::is_modrinth_id(i)).collect();
    ids.sort();
    ids.dedup();
    if ids.is_empty() {
        return Ok(HashMap::new());
    }
    let url = reqwest::Url::parse_with_params(&format!("{API}/projects"), [("ids", serde_json::to_string(&ids)?)])?;
    let list = net::get_json::<Vec<MrProjectLite>>(client, url.as_str()).await.unwrap_or_default();
    Ok(list.into_iter().map(|p| (p.id, (p.title, p.icon_url))).collect())
}

/// Версии Modrinth, которым принадлежат файлы с этими sha1; незнакомых в ответе нет.
pub(crate) async fn known_versions(client: &reqwest::Client, hashes: &[String]) -> Result<HashMap<String, MrVersion>> {
    net::post_json(client, &format!("{API}/version_files"), &json!({ "hashes": hashes, "algorithm": "sha1" })).await
}

pub async fn check(client: &reqwest::Client, game_dir: &Path, mc: &str) -> Result<Vec<UpdateItem>> {
    let dir = game_dir.to_path_buf();
    let local: Vec<(String, String)> = tokio::task::spawn_blocking(move || {
        mod_files(&dir).into_iter().filter_map(|(n, p)| Some((n, sha1_of(&p)?))).collect()
    })
    .await?;
    if local.is_empty() {
        return Ok(Vec::new());
    }
    let hashes: Vec<String> = local.iter().map(|(_, h)| h.clone()).collect();
    let latest: HashMap<String, MrVersion> =
        net::post_json(client, &format!("{API}/version_files/update"), &query_body(&hashes, mc)).await?;
    if latest.is_empty() {
        return Ok(Vec::new());
    }
    let known: Vec<String> = hashes.into_iter().filter(|h| latest.contains_key(h)).collect();
    let current = known_versions(client, &known).await.unwrap_or_default();
    let projects = projects(client, latest.values().map(|v| v.project_id.as_str())).await?;
    let index = ContentIndex::load(game_dir);
    Ok(build_updates(&local, &latest, &current, &index, &projects, mc))
}

/// Почему новая версия мода не уживётся с включёнными модами папки; `None` — уживётся
/// (или не удалось прочитать метаданные — тогда решит Fabric Loader).
fn conflict_with_installed(game_dir: &Path, old_file: &str, new_jar: &Path) -> Option<String> {
    let new = fabric_meta::read_jar(new_jar)?;
    mod_files(game_dir)
        .into_iter()
        .filter(|(name, _)| name != old_file && !name.ends_with(DISABLED_SUFFIX))
        .filter_map(|(_, p)| fabric_meta::read_jar(&p))
        .find_map(|m| fabric_meta::conflict(&new, &m))
}

/// Ставит скачанный файл на место старого: новое имя сохраняет состояние «выключен».
pub fn swap_in(game_dir: &Path, old_file: &str, new_name: &str, downloaded: &Path, rec: ContentRecord) -> Result<String> {
    if !is_safe_file_name(old_file) || !is_safe_file_name(new_name) {
        bail!(ApiError::invalid_input("Недопустимое имя файла"));
    }
    let dir = ContentKind::Mod.dir(game_dir);
    let _files = content::lock_files();
    // Пока качали, мод могли выключить (тогда новый тоже выключен) или удалить.
    let Some(old_file) = content::current_name(&dir, old_file) else {
        bail!(ApiError::not_found("Пока качалось обновление, мод удалили — новая версия не установлена"));
    };
    let old_file = old_file.as_str();
    let old = dir.join(old_file);
    let disabled = old_file.ends_with(DISABLED_SUFFIX);
    let final_name = if disabled { format!("{new_name}{DISABLED_SUFFIX}") } else { new_name.to_string() };
    let target = dir.join(&final_name);
    if target != old && std::fs::symlink_metadata(&target).is_ok() {
        bail!(ApiError::invalid_input("Файл с таким именем уже существует"));
    }
    if std::fs::rename(downloaded, &target).is_err() {
        // Другой диск: копия идёт под скрытым именем, чтобы обрыв не оставил в папке недописанный мод.
        let part = dir.join(format!("{}{new_name}", content::STAGED_PREFIX));
        let placed = std::fs::copy(downloaded, &part).and_then(|_| std::fs::rename(&part, &target));
        if let Err(e) = placed {
            let _ = std::fs::remove_file(&part);
            bail!(ApiError::new(ErrorCode::Io, format!("Не удалось поставить новую версию мода: {e}")));
        }
        let _ = std::fs::remove_file(downloaded);
    }
    if target != old {
        // Старый файл занят: две версии одного мода уронили бы запуск.
        if let Err(e) = std::fs::remove_file(&old) {
            let _ = std::fs::remove_file(&target);
            bail!(ApiError::new(ErrorCode::Io, format!("Не удалось убрать старую версию мода: {e}")));
        }
    }
    let mut index = ContentIndex::load(game_dir);
    index.items.remove(&content::index_key(ContentKind::Mod, old_file));
    index.items.insert(content::index_key(ContentKind::Mod, &final_name), rec);
    index.save(game_dir)?;
    Ok(final_name)
}

/// Закреплённый мод не обновляется.
pub fn ensure_unpinned(game_dir: &Path, file: &str) -> Result<(), ApiError> {
    if content::is_pinned(game_dir, file) {
        return Err(ApiError::invalid_input("Версия мода закреплена. Открепите, чтобы обновить"));
    }
    Ok(())
}

pub async fn apply(client: &reqwest::Client, paths: &Paths, game_dir: &Path, file: &str, mc: &str) -> Result<()> {
    if !is_safe_file_name(file) || !content::base_name(file).ends_with(".jar") {
        bail!(ApiError::invalid_input("Недопустимое имя файла"));
    }
    ensure_unpinned(game_dir, file)?;
    let old = ContentKind::Mod.dir(game_dir).join(file);
    let old_meta = std::fs::symlink_metadata(&old).map_err(|_| ApiError::not_found("Мод не найден"))?;
    if !old_meta.is_file() || old_meta.len() > MAX_JAR_BYTES {
        bail!(ApiError::invalid_input("Недопустимый файл мода"));
    }
    let hash = sha1_of(&old).ok_or_else(|| ApiError::new(ErrorCode::Io, "Не удалось прочитать мод"))?;
    let mut latest: HashMap<String, MrVersion> =
        net::post_json(client, &format!("{API}/version_files/update"), &query_body(std::slice::from_ref(&hash), mc)).await?;
    let Some(version) = latest.remove(&hash) else {
        bail!(ApiError::not_found("Для этого мода нет обновлений на Modrinth"));
    };
    if !fits_game(&version, mc) {
        bail!(ApiError::not_found(format!("Обновление не подходит для Minecraft {mc} и Fabric")));
    }
    let new_file = pick_jar(&version).ok_or_else(|| ApiError::not_found("В версии нет подходящего файла"))?;
    if new_file.hashes.sha1.as_deref().is_some_and(|h| h.eq_ignore_ascii_case(&hash)) {
        bail!(ApiError::invalid_input("Уже установлена последняя версия"));
    }
    let expected: Hash = new_file.hash()?;
    let tmp_dir = paths.cache_dir().join("updates");
    let tmp = tmp_dir.join(format!("{}-{}", &net::blake3_hex(file.as_bytes())[..12], new_file.filename));
    net::download_max(client, &new_file.url, &tmp, Some(&expected), Some(MAX_JAR_BYTES), &|_, _| {}).await?;

    // Выключенный мод не грузится — проверяем только включённый.
    if !file.ends_with(DISABLED_SUFFIX) {
        let (gd, f, t) = (game_dir.to_path_buf(), file.to_string(), tmp.clone());
        let clash = tokio::task::spawn_blocking(move || conflict_with_installed(&gd, &f, &t)).await.ok().flatten();
        if let Some(reason) = clash {
            let _ = std::fs::remove_file(&tmp);
            bail!(ApiError::invalid_input(format!(
                "Новая версия не встанет с другими модами: {reason}. Обновите сначала их или дождитесь их новых версий"
            )));
        }
    }

    // Замки и диск — в блокирующем потоке: замок наборов бывает занят чтением всех модов.
    let (gd, old, new_name, staged) = (game_dir.to_path_buf(), file.to_string(), new_file.filename.clone(), tmp.clone());
    let result = tokio::task::spawn_blocking(move || {
        crate::mod_groups::learn(&gd, &old, &version.project_id);
        let prev = ContentIndex::load(&gd).record(ContentKind::Mod, &old).cloned().unwrap_or_default();
        let rec = ContentRecord {
            project_id: Some(version.project_id.clone()),
            version: Some(version.version_number.clone()).filter(|v| !v.is_empty()),
            ..prev
        };
        swap_in(&gd, &old, &new_name, &staged, rec)
    })
    .await?;
    if result.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    result.map(|_| ())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    // Ответ POST /v2/version_files/update: хэш → версия.
    const RESPONSE: &str = r#"{
      "aaaa1111": {"id":"NEWV","project_id":"AANobbMI","version_number":"0.6.0","version_type":"release",
        "game_versions":["1.21.1"],"loaders":["fabric"],"date_published":"2026-01-01T00:00:00Z",
        "files":[{"url":"https://cdn.modrinth.com/data/AANobbMI/versions/NEWV/sodium-0.6.0.jar","filename":"sodium-0.6.0.jar","primary":true,
                  "hashes":{"sha1":"bbbb2222","sha512":"cc"}}]},
      "same0000": {"id":"V2","project_id":"P2","version_number":"1.0","version_type":"release",
        "game_versions":["1.21.1"],"loaders":["fabric"],
        "files":[{"url":"https://cdn.modrinth.com/data/P2/versions/V2/x.jar","filename":"x.jar","primary":true,"hashes":{"sha1":"same0000"}}]},
      "beta0000": {"id":"V3","project_id":"P3","version_number":"2.0-beta","version_type":"beta",
        "game_versions":["1.21.1"],"loaders":["fabric"],
        "files":[{"url":"https://cdn.modrinth.com/data/P3/versions/V3/y.jar","filename":"y.jar","primary":true,"hashes":{"sha1":"ffff"}}]}
    }"#;
    const CURRENT: &str = r#"{
      "aaaa1111": {"id":"OLDV","project_id":"AANobbMI","version_number":"0.5.0","version_type":"release","game_versions":["1.21.1"],"loaders":["fabric"],"files":[]},
      "beta0000": {"id":"V3old","project_id":"P3","version_number":"1.0","version_type":"release","game_versions":["1.21.1"],"loaders":["fabric"],"files":[]}
    }"#;

    #[test]
    fn builds_update_list_from_modrinth_response() {
        let latest: HashMap<String, MrVersion> = serde_json::from_str(RESPONSE).unwrap();
        let current: HashMap<String, MrVersion> = serde_json::from_str(CURRENT).unwrap();
        let local = vec![
            ("sodium-0.5.0.jar".to_string(), "aaaa1111".to_string()),
            ("x.jar".to_string(), "same0000".to_string()),
            ("y.jar".to_string(), "beta0000".to_string()),
            ("unknown.jar".to_string(), "zzzz".to_string()),
        ];
        let projects = HashMap::from([("AANobbMI".to_string(), ("Sodium".to_string(), Some("https://cdn.modrinth.com/i.png".to_string())))]);
        let items = build_updates(&local, &latest, &current, &ContentIndex::default(), &projects, "1.21.1");
        assert_eq!(items.len(), 1);
        let u = &items[0];
        assert_eq!(u.file, "sodium-0.5.0.jar");
        assert_eq!(u.name, "Sodium");
        assert_eq!(u.current_version.as_deref(), Some("0.5.0"));
        assert_eq!(u.new_version, "0.6.0");
        assert_eq!(u.version_id, "NEWV");
        let v = serde_json::to_value(u).unwrap();
        assert_eq!(v["versionId"], "NEWV");
        assert_eq!(v["currentVersion"], "0.5.0");
        assert_eq!(query_body(&["h".into()], "1.21.1")["game_versions"][0], "1.21.1");
        assert_eq!(query_body(&["h".into()], "1.21.1")["loaders"][0], "fabric");
    }

    #[test]
    fn core_mods_are_left_to_the_launcher() {
        let latest: HashMap<String, MrVersion> = serde_json::from_str(RESPONSE).unwrap();
        let current: HashMap<String, MrVersion> = serde_json::from_str(CURRENT).unwrap();
        let mut idx = ContentIndex::default();
        idx.items.insert("mods/sodium-0.5.0.jar".into(), ContentRecord { core: true, ..Default::default() });
        let local = vec![("sodium-0.5.0.jar".to_string(), "aaaa1111".to_string())];
        assert!(build_updates(&local, &latest, &current, &idx, &HashMap::new(), "1.21.1").is_empty());
    }

    #[test]
    fn update_that_breaks_an_installed_mod_is_refused() {
        let d = TempDir::new("updguard");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        let jar = |json: &str| fabric_meta::test_jar(json);
        std::fs::write(mods.join("sodium-0.8.14.jar"), jar(r#"{"id":"sodium","name":"Sodium","version":"0.8.14"}"#)).unwrap();
        std::fs::write(
            mods.join("rso.jar"),
            jar(r#"{"id":"reeses-sodium-options","name":"Reese's Sodium Options","version":"2.2.7","depends":{"sodium":"=0.8.14"}}"#),
        )
        .unwrap();
        std::fs::write(mods.join("old.jar.disabled"), jar(r#"{"id":"old","version":"1","depends":{"sodium":"0.1"}}"#)).unwrap();
        let new = d.path().join("sodium-0.8.15.jar");
        std::fs::write(&new, jar(r#"{"id":"sodium","name":"Sodium","version":"0.8.15"}"#)).unwrap();
        let why = conflict_with_installed(d.path(), "sodium-0.8.14.jar", &new).unwrap();
        assert!(why.contains("Reese's Sodium Options 2.2.7 требует Sodium =0.8.14"), "{why}");
        // Тот же Sodium без Reese's — можно (выключенные моды не мешают).
        std::fs::rename(mods.join("rso.jar"), mods.join("rso.jar.disabled")).unwrap();
        assert!(conflict_with_installed(d.path(), "sodium-0.8.14.jar", &new).is_none());
    }

    #[test]
    fn swap_replaces_and_keeps_disabled_state() {
        let d = TempDir::new("swap");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join("a-1.jar.disabled"), b"old").unwrap();
        let tmp = d.path().join("dl.jar");
        std::fs::write(&tmp, b"new").unwrap();
        let mut idx = ContentIndex::default();
        idx.items.insert("mods/a-1.jar".into(), ContentRecord { project_id: Some("P".into()), ..Default::default() });
        idx.save(d.path()).unwrap();
        let rec = ContentRecord { project_id: Some("P".into()), version: Some("2".into()), ..Default::default() };
        let name = swap_in(d.path(), "a-1.jar.disabled", "a-2.jar", &tmp, rec).unwrap();
        assert_eq!(name, "a-2.jar.disabled");
        assert!(!mods.join("a-1.jar.disabled").exists());
        assert_eq!(std::fs::read(mods.join("a-2.jar.disabled")).unwrap(), b"new");
        let idx = ContentIndex::load(d.path());
        assert!(idx.items.get("mods/a-1.jar").is_none());
        assert_eq!(idx.items["mods/a-2.jar"].version.as_deref(), Some("2"));
        // небезопасное имя и занятая цель
        assert!(swap_in(d.path(), "a-2.jar.disabled", "../evil.jar", &tmp, Default::default()).is_err());
        std::fs::write(mods.join("b.jar"), b"b").unwrap();
        std::fs::write(&tmp, b"n2").unwrap();
        assert!(swap_in(d.path(), "a-2.jar.disabled", "b.jar", &tmp, Default::default()).is_ok_and(|n| n == "b.jar.disabled"));
        std::fs::write(mods.join("c.jar"), b"c").unwrap();
        std::fs::write(&tmp, b"n3").unwrap();
        assert!(swap_in(d.path(), "c.jar", "b.jar.disabled", &tmp, Default::default()).is_err());
        assert_eq!(std::fs::read(mods.join("c.jar")).unwrap(), b"c");
    }

    #[test]
    fn lists_only_safe_jars() {
        let d = TempDir::new("modfiles");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        for n in ["a.jar", "b.jar.disabled", "c.txt", ".hidden.jar"] {
            std::fs::write(mods.join(n), b"x").unwrap();
        }
        let names: Vec<_> = mod_files(d.path()).into_iter().map(|f| f.0).collect();
        assert_eq!(names, ["a.jar", "b.jar.disabled"]);
    }

    #[test]
    fn pinned_mods_are_neither_offered_nor_updated() {
        let latest: HashMap<String, MrVersion> = serde_json::from_str(RESPONSE).unwrap();
        let current: HashMap<String, MrVersion> = serde_json::from_str(CURRENT).unwrap();
        let mut idx = ContentIndex::default();
        idx.items.insert("mods/sodium-0.5.0.jar".into(), ContentRecord { pinned: true, ..Default::default() });
        let local = vec![("sodium-0.5.0.jar".to_string(), "aaaa1111".to_string())];
        assert!(build_updates(&local, &latest, &current, &idx, &HashMap::new(), "1.21.1").is_empty());
        let d = TempDir::new("updpin");
        idx.save(d.path()).unwrap();
        assert_eq!(ensure_unpinned(d.path(), "sodium-0.5.0.jar").unwrap_err().code, ErrorCode::InvalidInput);
        assert!(ensure_unpinned(d.path(), "other.jar").is_ok());
    }
}
