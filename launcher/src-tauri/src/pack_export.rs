//! Экспорт профиля в `.mrpack`: файлы с Modrinth — ссылками, остальное — внутрь архива.

use crate::content::{ContentKind, MrVersion};
use crate::error::{ApiError, ApiResult};
use crate::mrpack::{is_cdn_url, safe_rel_path, MAX_ENTRIES, MAX_FILE_BYTES, MAX_UNPACKED_BYTES};
use crate::net;
use crate::paths::is_safe_file_name;
use anyhow::{bail, Result};
use serde::Serialize;
use serde_json::json;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use zip::write::SimpleFileOptions;

const LOOKUP_URL: &str = "https://api.modrinth.com/v2/version_files";
/// Настройка мода больше этого — уже не настройка, а кэш или данные.
const MAX_CONFIG_BYTES: u64 = 4 << 20;
const MAX_CONFIG_FILES: usize = 5000;

pub struct ExportOptions {
    pub target: PathBuf,
    pub name: String,
    pub version: String,
    pub mc: String,
    pub loader: String,
    /// Класть ли папку `config`.
    pub configs: bool,
}

#[derive(Serialize, Debug, Clone, PartialEq, Default)]
#[serde(rename_all = "camelCase")]
pub struct PackExportResult {
    /// Сколько файлов записано ссылкой на Modrinth.
    pub linked: u32,
    /// Моды, ресурспаки и шейдеры, которых на Modrinth нет: они лежат внутри архива.
    pub inside: Vec<String>,
    /// Не попали: имя, которое другой лаунчер не примет, или слишком большой файл.
    pub skipped: Vec<String>,
}

struct Local {
    /// `mods/a.jar`
    rel: String,
    path: PathBuf,
    size: u64,
    /// Пусто у папок и настроек: их на Modrinth не ищем.
    sha1: Option<String>,
}

/// Куда и что пишем: проверенный путь, имя и версия.
pub fn check_options(path: &str, name: &str, version: &str) -> ApiResult<(PathBuf, String, String)> {
    let target = PathBuf::from(path);
    let ext_ok = target.extension().is_some_and(|e| e.eq_ignore_ascii_case("mrpack"));
    if !target.is_absolute() || !ext_ok || !target.parent().is_some_and(Path::is_dir) {
        return Err(ApiError::invalid_input("Выбери, куда сохранить файл .mrpack"));
    }
    let version = version.trim();
    if version.is_empty() || version.len() > 32 || !version.bytes().all(|b| b.is_ascii_alphanumeric() || b".-+_".contains(&b)) {
        return Err(ApiError::invalid_input("Версия модпака: латиница, цифры, точка и дефис"));
    }
    Ok((target, crate::profiles::validate_name(name)?, version.to_string()))
}

fn slashed(p: &Path) -> String {
    p.to_string_lossy().replace('\\', "/")
}

/// Обычные файлы папки со вложенными; ссылки и junction не раскрываются.
fn walk(dir: &Path, out: &mut Vec<PathBuf>, limit: usize) {
    let Ok(entries) = std::fs::read_dir(dir) else { return };
    let mut paths: Vec<PathBuf> = entries.flatten().map(|e| e.path()).collect();
    paths.sort();
    for p in paths {
        let Ok(m) = std::fs::symlink_metadata(&p) else { continue };
        if m.is_dir() {
            walk(&p, out, limit);
        } else if m.is_file() && out.len() < limit {
            out.push(p);
        }
    }
}

/// Из своей папки настроек — только сами настройки: друзья, скин и пути этого компьютера остаются дома.
fn is_shared_config(rel: &str) -> bool {
    let rel = rel.to_ascii_lowercase();
    match rel.strip_prefix("config/phase-core/") {
        Some(own) => own == "config.json" || (own.starts_with("configs/") && own.ends_with(".json")),
        // Sodium хранит здесь хеши имени игрока и папок этого компьютера.
        None => rel != "config/sodium-fingerprint.json",
    }
}

/// Включённые файлы профиля и, если просили, настройки.
fn collect(game_dir: &Path, configs: bool, skipped: &mut Vec<String>) -> Result<Vec<Local>> {
    let mut out = Vec::new();
    for kind in [ContentKind::Mod, ContentKind::Resourcepack, ContentKind::Shader] {
        let Ok(entries) = std::fs::read_dir(kind.dir(game_dir)) else { continue };
        let mut names: Vec<String> = entries.flatten().map(|e| e.file_name().to_string_lossy().to_string()).collect();
        names.sort();
        for name in names {
            let path = kind.dir(game_dir).join(&name);
            let Ok(meta) = std::fs::symlink_metadata(&path) else { continue };
            let rel = format!("{}/{name}", kind.dir_name());
            if meta.is_dir() && kind != ContentKind::Mod {
                let mut files = Vec::new();
                walk(&path, &mut files, MAX_ENTRIES);
                for f in files {
                    let size = f.metadata().map(|m| m.len()).unwrap_or(0);
                    out.push(Local { rel: slashed(f.strip_prefix(game_dir)?), path: f, size, sha1: None });
                }
            } else if meta.is_file() && name.to_lowercase().ends_with(kind.extension()) {
                if !is_safe_file_name(&name) || safe_rel_path(&rel).is_none() || meta.len() > MAX_FILE_BYTES {
                    skipped.push(rel);
                    continue;
                }
                let sha1 = net::sha1_hex(&std::fs::read(&path)?);
                out.push(Local { rel, path, size: meta.len(), sha1: Some(sha1) });
            }
        }
    }
    if configs {
        let mut files = Vec::new();
        walk(&game_dir.join("config"), &mut files, MAX_CONFIG_FILES);
        for path in files {
            let rel = slashed(path.strip_prefix(game_dir)?);
            let size = path.metadata().map(|m| m.len()).unwrap_or(0);
            if size <= MAX_CONFIG_BYTES && is_shared_config(&rel) {
                out.push(Local { rel, path, size, sha1: None });
            }
        }
    }
    out.retain(|l| safe_rel_path(&l.rel).is_some());
    Ok(out)
}

/// Запись `files[]`, если файл точно такой же лежит на Modrinth.
fn link(l: &Local, known: &HashMap<String, MrVersion>) -> Option<serde_json::Value> {
    let sha1 = l.sha1.as_deref()?;
    let file = known.get(sha1)?.files.iter().find(|f| f.hashes.sha1.as_deref().is_some_and(|h| h.eq_ignore_ascii_case(sha1)))?;
    let sha512 = file.hashes.sha512.as_deref()?;
    is_cdn_url(&file.url).then(|| {
        json!({
            "path": l.rel,
            "hashes": { "sha1": sha1, "sha512": sha512 },
            "downloads": [file.url],
            "fileSize": l.size,
        })
    })
}

fn write_pack(o: &ExportOptions, files: &[Local], known: &HashMap<String, MrVersion>) -> Result<PackExportResult> {
    let mut result = PackExportResult::default();
    let mut linked = Vec::new();
    let mut inside: Vec<&Local> = Vec::new();
    for l in files {
        match link(l, known) {
            Some(v) => linked.push(v),
            None => {
                if l.sha1.is_some() {
                    result.inside.push(l.rel.rsplit('/').next().unwrap_or(&l.rel).to_string());
                }
                inside.push(l);
            }
        }
    }
    if inside.iter().map(|l| l.size).sum::<u64>() > MAX_UNPACKED_BYTES || inside.len() >= MAX_ENTRIES {
        bail!(ApiError::invalid_input("Слишком много файлов, которых нет на Modrinth: такой модпак не откроется"));
    }
    result.linked = linked.len() as u32;
    let index = json!({
        "formatVersion": 1,
        "game": "minecraft",
        "versionId": o.version,
        "name": o.name,
        "files": linked,
        "dependencies": { "minecraft": o.mc, "fabric-loader": o.loader },
    });
    let part = o.target.with_extension("mrpack.part");
    let write = || -> Result<()> {
        let mut zip = zip::ZipWriter::new(std::fs::File::create(&part)?);
        let opts = SimpleFileOptions::default();
        zip.start_file("modrinth.index.json", opts)?;
        std::io::Write::write_all(&mut zip, serde_json::to_string_pretty(&index)?.as_bytes())?;
        for l in &inside {
            zip.start_file(format!("overrides/{}", l.rel), opts)?;
            std::io::copy(&mut std::fs::File::open(&l.path)?, &mut zip)?;
        }
        zip.finish()?.sync_all()?;
        std::fs::rename(&part, &o.target)?;
        Ok(())
    };
    write().inspect_err(|_| {
        let _ = std::fs::remove_file(&part);
    })?;
    Ok(result)
}

async fn blocking<T: Send + 'static>(f: impl FnOnce() -> Result<T> + Send + 'static) -> Result<T> {
    tokio::task::spawn_blocking(f).await?
}

pub async fn export(client: &reqwest::Client, game_dir: PathBuf, o: ExportOptions) -> Result<PackExportResult> {
    let configs = o.configs;
    let (files, skipped) = blocking(move || {
        let mut skipped = Vec::new();
        Ok((collect(&game_dir, configs, &mut skipped)?, skipped))
    })
    .await?;
    if files.iter().all(|l| l.sha1.is_none()) {
        bail!(ApiError::invalid_input("В профиле пока нет модов: запустите его один раз или добавьте моды"));
    }
    let hashes: Vec<&str> = files.iter().filter_map(|l| l.sha1.as_deref()).collect();
    // Без ответа Modrinth все моды легли бы внутрь архива: лучше сказать, что нет сети.
    let known: HashMap<String, MrVersion> =
        net::post_json(client, LOOKUP_URL, &json!({ "hashes": hashes, "algorithm": "sha1" })).await?;
    let mut result = blocking(move || write_pack(&o, &files, &known)).await?;
    result.skipped = skipped;
    Ok(result)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::mrpack::{extract_overrides, plan_files, read_pack};
    use crate::util::TempDir;

    fn put(dir: &Path, rel: &str, text: &str) {
        let p = dir.join(rel);
        std::fs::create_dir_all(p.parent().unwrap()).unwrap();
        std::fs::write(p, text).unwrap();
    }

    fn on_modrinth(content: &str, url: &str) -> (String, MrVersion) {
        let sha1 = net::sha1_hex(content.as_bytes());
        let v = json!({ "id": "v", "files": [{ "url": url, "filename": "x.jar", "hashes": { "sha1": sha1, "sha512": "ab" } }] });
        (sha1, serde_json::from_value(v).unwrap())
    }

    fn options(d: &Path) -> ExportOptions {
        ExportOptions {
            target: d.join("out.mrpack"),
            name: "Мой пак".into(),
            version: "2026.12.27".into(),
            mc: "1.21.1".into(),
            loader: "0.16.5".into(),
            configs: true,
        }
    }

    #[test]
    fn an_exported_pack_reads_back() {
        let d = TempDir::new("export");
        let game = d.path().join("game");
        put(&game, "mods/sodium.jar", "sodium");
        put(&game, "mods/own.jar", "own");
        put(&game, "mods/off.jar.disabled", "off");
        put(&game, "mods/notes.txt", "x");
        put(&game, "resourcepacks/Пак.zip", "pack");
        put(&game, "resourcepacks/folder/pack.mcmeta", "{}");
        put(&game, "config/sodium.json", "{}");
        put(&game, "config/sodium-fingerprint.json", "{}");
        put(&game, "config/phase-core/config.json", "{}");
        put(&game, "config/phase-core/configs/pvp.json", "{}");
        put(&game, "config/phase-core/friends.json", "secret");
        put(&game, "config/phase-core/skin.json", "secret");
        put(&game, "servers.dat", "secret");
        put(&game, "options.txt", "x");
        put(&game, ".phase/mod-groups.json", "{}");
        let known = HashMap::from([
            on_modrinth("sodium", "https://cdn.modrinth.com/data/AANobbMI/versions/abc/sodium.jar"),
            on_modrinth("pack", "https://example.com/pack.zip"),
        ]);
        let mut skipped = Vec::new();
        let files = collect(&game, true, &mut skipped).unwrap();
        let o = options(d.path());
        let r = write_pack(&o, &files, &known).unwrap();
        assert_eq!((r.linked, r.inside.clone()), (1, vec!["own.jar".to_string(), "Пак.zip".to_string()]));
        assert!(skipped.is_empty());

        let index = read_pack(&o.target).unwrap();
        assert_eq!((index.name.as_str(), index.mc_version(), index.loader_version()), ("Мой пак", "1.21.1", Some("0.16.5")));
        let plan = plan_files(&index).unwrap();
        assert_eq!(plan.downloads.len(), 1);
        assert_eq!(plan.downloads[0].rel_str, "mods/sodium.jar");
        let back = d.path().join("back");
        extract_overrides(&o.target, &back, &mut |_, _| {}).unwrap();
        for yes in ["mods/own.jar", "resourcepacks/Пак.zip", "resourcepacks/folder/pack.mcmeta", "config/sodium.json", "config/phase-core/configs/pvp.json"] {
            assert!(back.join(yes).is_file(), "{yes}");
        }
        for no in ["mods/sodium.jar", "mods/off.jar.disabled", "mods/notes.txt", "config/phase-core/friends.json", "config/phase-core/skin.json", "config/sodium-fingerprint.json", "servers.dat", "options.txt", ".phase/mod-groups.json"] {
            assert!(!back.join(no).exists(), "{no}");
        }
        assert!(!d.path().join("out.mrpack.part").exists());
    }

    #[test]
    fn configs_stay_home_when_not_asked() {
        let d = TempDir::new("export-noconf");
        put(d.path(), "mods/a.jar", "a");
        put(d.path(), "config/a.json", "{}");
        let files = collect(d.path(), false, &mut Vec::new()).unwrap();
        assert_eq!(files.iter().map(|l| l.rel.as_str()).collect::<Vec<_>>(), ["mods/a.jar"]);
    }

    #[test]
    fn target_and_version_are_checked() {
        let d = TempDir::new("export-path");
        let p = |n: &str| d.path().join(n).to_string_lossy().to_string();
        assert!(check_options(&p("a.mrpack"), "Имя", "1.0").is_ok());
        assert!(check_options(&p("a.exe"), "Имя", "1.0").is_err());
        assert!(check_options("a.mrpack", "Имя", "1.0").is_err());
        assert!(check_options(&p("none/a.mrpack"), "Имя", "1.0").is_err());
        assert!(check_options(&p("a.mrpack"), "Имя", "1/0").is_err());
        assert!(check_options(&p("a.mrpack"), "", "1.0").is_err());
    }
}
