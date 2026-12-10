//! Краши: последний отчёт игры, подозреваемые моды и несовместимости Fabric.

use crate::content::{base_name, ContentKind, DISABLED_SUFFIX};
use crate::paths::is_safe_file_name;
use crate::worlds::PlayMeta;
use serde::Serialize;
use std::io::Read;
use std::path::Path;

const MAX_REPORT_BYTES: u64 = 2 << 20;
const MAX_REQUIREMENT_LINES: usize = 12;

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct SuspectMod {
    pub id: String,
    /// Имя из `fabric.mod.json`, если мод найден в `mods/`.
    pub name: Option<String>,
    /// Имя файла в `mods/` (с `.disabled`, если выключен): его принимает `content_set_enabled`.
    pub file: Option<String>,
    pub enabled: bool,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct CrashInfo {
    pub profile_id: String,
    /// Имя файла в `crash-reports/`; `None`, если игра упала до отчёта (несовместимые моды).
    pub report_file: Option<String>,
    /// Абсолютный путь отчёта.
    pub report_path: Option<String>,
    pub created_at: i64,
    pub description: Option<String>,
    pub suspects: Vec<SuspectMod>,
    /// Текст требований Fabric из «Incompatible mods found!».
    pub requirement: Option<String>,
}

#[derive(Debug, Default, PartialEq)]
pub struct ParsedCrash {
    pub description: Option<String>,
    pub mod_ids: Vec<String>,
}

fn valid_mod_id(s: &str) -> bool {
    (1..=64).contains(&s.len())
        && s.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'_' || b == b'-')
}

fn push_unique(v: &mut Vec<String>, id: &str) {
    let id = id.trim().to_string();
    if valid_mod_id(&id) && !v.contains(&id) {
        v.push(id);
    }
}

/// Разбирает текст отчёта: описание, моды из «Suspected Mod(s)» и миксин-ошибок.
pub fn parse_report(text: &str) -> ParsedCrash {
    let mut out = ParsedCrash::default();
    for line in text.lines() {
        let t = line.trim();
        if out.description.is_none() {
            if let Some(d) = t.strip_prefix("Description:") {
                let d = d.trim();
                if !d.is_empty() {
                    out.description = Some(d.chars().take(300).collect());
                }
            }
        }
        if let Some(rest) = t.strip_prefix("Suspected Mod").and_then(|r| r.split_once(':')).map(|(_, v)| v) {
            // «Name (id), Other (other-id)» или «None».
            for part in rest.split("), ") {
                let part = part.trim().trim_end_matches(')');
                if let Some((_, id)) = part.rsplit_once('(') {
                    push_unique(&mut out.mod_ids, id);
                }
            }
        }
        // Mixin apply for mod sodium failed ... / ... from mod sodium
        for marker in [" from mod ", "Mixin apply for mod "] {
            let mut rest = t;
            while let Some(i) = rest.find(marker) {
                rest = &rest[i + marker.len()..];
                let id: String = rest
                    .chars()
                    .take_while(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || *c == '_' || *c == '-')
                    .collect();
                push_unique(&mut out.mod_ids, &id);
            }
        }
    }
    out
}

/// «Incompatible mods found!» в логе: строки требований и id модов.
pub fn parse_incompatible(lines: &[String]) -> Option<(String, Vec<String>)> {
    let start = lines.iter().rposition(|l| l.contains("Incompatible mods found!"))?;
    let mut req: Vec<String> = Vec::new();
    let mut ids = Vec::new();
    for l in lines[start + 1..].iter() {
        let t = l.trim();
        if t.starts_with("- ") {
            if req.len() < MAX_REQUIREMENT_LINES {
                req.push(t.chars().take(300).collect());
            }
            // Mod 'Name' (id) ...
            let mut rest = t;
            while let Some(i) = rest.find("' (") {
                rest = &rest[i + 3..];
                let id: String = rest.chars().take_while(|c| *c != ')').collect();
                push_unique(&mut ids, &id);
            }
        } else if (!req.is_empty() && t.is_empty()) || req.len() >= MAX_REQUIREMENT_LINES {
            break;
        }
    }
    let text = if req.is_empty() { "Несовместимые моды".to_string() } else { req.join("\n") };
    Some((text, ids))
}

fn mod_id_and_name(jar: &Path) -> Option<(String, Option<String>)> {
    let mut zip = zip::ZipArchive::new(std::fs::File::open(jar).ok()?).ok()?;
    let mut entry = zip.by_name("fabric.mod.json").ok()?;
    if entry.size() > 256 * 1024 {
        return None;
    }
    let mut text = String::new();
    entry.read_to_string(&mut text).ok()?;
    let v: serde_json::Value = serde_json::from_str(text.trim_start_matches('\u{feff}')).ok()?;
    let id = v.get("id")?.as_str()?.to_string();
    let name = v.get("name").and_then(|n| n.as_str()).map(String::from).filter(|n| !n.contains("${"));
    Some((id, name))
}

/// Находит файлы модов по id из `fabric.mod.json`.
pub fn resolve_mods(game_dir: &Path, ids: &[String]) -> Vec<SuspectMod> {
    let mut found: Vec<SuspectMod> = Vec::new();
    if let Ok(entries) = std::fs::read_dir(ContentKind::Mod.dir(game_dir)) {
        for e in entries.flatten() {
            let file = e.file_name().to_string_lossy().to_string();
            if !is_safe_file_name(&file) || !base_name(&file).ends_with(".jar") || !e.path().is_file() {
                continue;
            }
            let Some((id, name)) = mod_id_and_name(&e.path()) else { continue };
            if ids.contains(&id) {
                found.push(SuspectMod { enabled: !file.ends_with(DISABLED_SUFFIX), id, name, file: Some(file) });
            }
        }
    }
    ids.iter()
        .flat_map(|id| {
            let mut mine: Vec<SuspectMod> = found.iter().filter(|m| &m.id == id).cloned().collect();
            if mine.is_empty() {
                mine.push(SuspectMod { id: id.clone(), name: None, file: None, enabled: true });
            }
            mine
        })
        .collect()
}

fn mtime_ms(p: &Path) -> Option<i64> {
    std::fs::metadata(p)
        .ok()?
        .modified()
        .ok()?
        .duration_since(std::time::UNIX_EPOCH)
        .ok()
        .map(|d| d.as_millis() as i64)
}

fn read_capped(path: &Path) -> Option<String> {
    let meta = std::fs::symlink_metadata(path).ok()?;
    if !meta.is_file() {
        return None;
    }
    let mut buf = Vec::new();
    std::fs::File::open(path).ok()?.take(MAX_REPORT_BYTES).read_to_end(&mut buf).ok()?;
    Some(String::from_utf8_lossy(&buf).into_owned())
}

/// Последний отчёт, новее последнего удачного запуска; иначе `None`.
pub fn latest_crash(profile_id: &str, game_dir: &Path) -> Option<CrashInfo> {
    let last_ok = PlayMeta::load(game_dir).last_ok_at.unwrap_or(0);
    let mut newest: Option<(i64, String)> = None;
    if let Ok(entries) = std::fs::read_dir(game_dir.join("crash-reports")) {
        for e in entries.flatten() {
            let name = e.file_name().to_string_lossy().to_string();
            if !is_safe_file_name(&name) || !name.ends_with(".txt") || !e.path().is_file() {
                continue;
            }
            if let Some(t) = mtime_ms(&e.path()) {
                if newest.as_ref().is_none_or(|(n, _)| t > *n) {
                    newest = Some((t, name));
                }
            }
        }
    }
    let report = newest.filter(|(t, _)| *t > last_ok);
    let log_path = game_dir.join("logs").join("latest.log");
    let log_fresh = mtime_ms(&log_path).is_some_and(|t| t > last_ok);
    let incompatible = if log_fresh {
        let log = crate::profiles::read_log_tail(game_dir);
        parse_incompatible(&log.lines)
    } else {
        None
    };
    if report.is_none() && incompatible.is_none() {
        return None;
    }
    let mut ids: Vec<String> = Vec::new();
    let mut description = None;
    let (mut created_at, mut report_file, mut report_path) = (0, None, None);
    if let Some((t, name)) = &report {
        let path = game_dir.join("crash-reports").join(name);
        let parsed = read_capped(&path).map(|s| parse_report(&s)).unwrap_or_default();
        description = parsed.description;
        ids = parsed.mod_ids;
        created_at = *t;
        report_file = Some(name.clone());
        report_path = Some(path.to_string_lossy().to_string());
    }
    let mut requirement = None;
    if let Some((text, more)) = incompatible {
        for id in &more {
            push_unique(&mut ids, id);
        }
        requirement = Some(text);
        if report.is_none() {
            created_at = mtime_ms(&log_path).unwrap_or(0);
            description = Some("Incompatible mods found!".into());
        }
    }
    Some(CrashInfo {
        profile_id: profile_id.to_string(),
        report_file,
        report_path,
        created_at,
        description,
        suspects: resolve_mods(game_dir, &ids),
        requirement,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;
    use std::io::Write;

    const REPORT: &str = "---- Minecraft Crash Report ----\n// Oops\n\nTime: 2026-12-01 10:00:00\nDescription: Rendering overlay\n\njava.lang.NullPointerException\n\tat x\n\n-- System Details --\nDetails:\n\tMinecraft Version: 1.21.1\n\tSuspected Mods: Sodium (sodium), Some Mod (some_mod)\n\tFabric Mods:\n\t\tsodium: Sodium 0.5\n";

    #[test]
    fn parses_report() {
        let p = parse_report(REPORT);
        assert_eq!(p.description.as_deref(), Some("Rendering overlay"));
        assert_eq!(p.mod_ids, ["sodium", "some_mod"]);
        let none = parse_report("Description: x\n\tSuspected Mod(s): None\n");
        assert!(none.mod_ids.is_empty());
        let single = parse_report("\tSuspected Mod(s): Iris Shaders (iris)\n");
        assert_eq!(single.mod_ids, ["iris"]);
        let mixin = parse_report("Mixin apply for mod lithium failed lithium.mixins.json:x from mod lithium -> y\nCaused by: ... from mod sodium\n");
        assert_eq!(mixin.mod_ids, ["lithium", "sodium"]);
        assert_eq!(parse_report("").mod_ids.len(), 0);
    }

    #[test]
    fn parses_incompatible() {
        let log: Vec<String> = [
            "[main/INFO]: Loading",
            "Incompatible mods found!",
            "net.fabricmc.loader.impl.FormattedException: Some of your mods are incompatible",
            "A potential solution has been determined:",
            "\t - Install fabric-api, any version.",
            "\t - Replace mod 'Sodium' (sodium) 0.5 with any version that is compatible with minecraft 1.21.1",
            "",
            "more text",
        ]
        .iter()
        .map(|s| s.to_string())
        .collect();
        let (text, ids) = parse_incompatible(&log).unwrap();
        assert!(text.contains("Install fabric-api"));
        assert!(text.lines().count() == 2);
        assert_eq!(ids, ["sodium"]);
        assert!(parse_incompatible(&log[..1]).is_none());
    }

    fn make_jar(path: &Path, id: &str) {
        let mut z = zip::ZipWriter::new(std::fs::File::create(path).unwrap());
        z.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
        z.write_all(format!(r#"{{"schemaVersion":1,"id":"{id}","name":"Name {id}","version":"1"}}"#).as_bytes()).unwrap();
        z.finish().unwrap();
    }

    #[test]
    fn latest_crash_maps_mods_and_respects_last_ok() {
        let d = TempDir::new("crash");
        let mods = d.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        make_jar(&mods.join("sodium-fabric-0.5.jar"), "sodium");
        make_jar(&mods.join("off.jar.disabled"), "some_mod");
        std::fs::create_dir_all(d.path().join("crash-reports")).unwrap();
        std::fs::write(d.path().join("crash-reports").join("crash-1.txt"), REPORT).unwrap();

        let c = latest_crash("default", d.path()).expect("crash");
        assert_eq!(c.report_file.as_deref(), Some("crash-1.txt"));
        assert_eq!(c.description.as_deref(), Some("Rendering overlay"));
        assert_eq!(c.suspects.len(), 2);
        assert_eq!(c.suspects[0].file.as_deref(), Some("sodium-fabric-0.5.jar"));
        assert!(c.suspects[0].enabled);
        assert_eq!(c.suspects[1].file.as_deref(), Some("off.jar.disabled"));
        assert!(!c.suspects[1].enabled);
        let v = serde_json::to_value(&c).unwrap();
        assert_eq!(v["reportFile"], "crash-1.txt");

        // удачный запуск после краша — карточки нет
        crate::worlds::record_ok(d.path(), crate::util::now_ms() + 60_000);
        assert!(latest_crash("default", d.path()).is_none());
    }

    #[test]
    fn unknown_mod_id_has_no_file() {
        let d = TempDir::new("crash2");
        let r = resolve_mods(d.path(), &["ghost".to_string()]);
        assert_eq!(r.len(), 1);
        assert!(r[0].file.is_none());
    }
}
