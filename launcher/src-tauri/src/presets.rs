//! Пресеты FPS: слияние `options.txt` и `config/sodium-options.json`,
//! `launcher-sync.json` для мода.

use crate::net;
use crate::paths::config_dir;
use crate::profiles::FpsPreset;
use crate::settings::{Accent, Language, Settings, Theme};
use anyhow::{Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use std::path::{Path, PathBuf};

pub const SYNC_SCHEMA: u32 = 1;

pub fn options_path(game_dir: &Path) -> PathBuf {
    game_dir.join("options.txt")
}

fn sodium_path(game_dir: &Path) -> PathBuf {
    game_dir.join("config").join("sodium-options.json")
}

fn applied_path(game_dir: &Path) -> PathBuf {
    game_dir.join(".phase").join("preset.json")
}

fn sync_path(game_dir: &Path) -> PathBuf {
    config_dir(game_dir).join("launcher-sync.json")
}

/// Значения `options.txt` (в формате файла: строки с кавычками включены).
pub fn options_for(preset: FpsPreset) -> Vec<(&'static str, &'static str)> {
    match preset {
        FpsPreset::Max => vec![
            ("renderDistance", "8"),
            ("simulationDistance", "6"),
            ("graphicsMode", "0"),
            ("ao", "false"),
            ("biomeBlendRadius", "0"),
            ("entityShadows", "false"),
            ("particles", "2"),
            ("mipmapLevels", "0"),
            ("renderClouds", "\"false\""),
            ("entityDistanceScaling", "0.75"),
            ("maxFps", "260"),
            ("enableVsync", "false"),
        ],
        FpsPreset::Balanced | FpsPreset::Shaders => {
            let shaders = preset == FpsPreset::Shaders;
            vec![
                ("renderDistance", if shaders { "10" } else { "12" }),
                ("simulationDistance", "8"),
                ("graphicsMode", "1"),
                ("ao", "true"),
                ("biomeBlendRadius", "2"),
                ("entityShadows", "true"),
                ("particles", "1"),
                ("mipmapLevels", "4"),
                ("renderClouds", if shaders { "\"true\"" } else { "\"fast\"" }),
                ("entityDistanceScaling", "1.0"),
                ("maxFps", "260"),
                ("enableVsync", "false"),
            ]
        }
    }
}

/// Вливает ключи в содержимое `options.txt`: существующие обновляются на месте,
/// недостающие дописываются, остальные строки не трогаются.
pub fn merge_options(existing: &str, kv: &[(&str, &str)]) -> String {
    let mut lines: Vec<String> = existing.lines().map(String::from).collect();
    for (key, value) in kv {
        let prefix = format!("{key}:");
        let new_line = format!("{key}:{value}");
        match lines.iter_mut().find(|l| l.starts_with(&prefix)) {
            Some(line) => *line = new_line,
            None => lines.push(new_line),
        }
    }
    let mut out = lines.join("\n");
    out.push('\n');
    out
}

fn obj_entry<'a>(root: &'a mut Map<String, Value>, key: &str) -> &'a mut Map<String, Value> {
    let slot = root.entry(key.to_string()).or_insert_with(|| json!({}));
    if !slot.is_object() {
        *slot = json!({});
    }
    slot.as_object_mut().expect("object")
}

/// Вливает настройки пресета в `sodium-options.json`, сохраняя чужие ключи.
pub fn merge_sodium(existing: Option<Value>, preset: FpsPreset) -> Value {
    let mut root = match existing {
        Some(Value::Object(m)) => m,
        _ => Map::new(),
    };
    let max = preset == FpsPreset::Max;
    {
        let q = obj_entry(&mut root, "quality");
        let level = if max { "FAST" } else { "DEFAULT" };
        q.insert("weather_quality".into(), json!(level));
        q.insert("leaves_quality".into(), json!(level));
        if max {
            q.insert("enable_vignette".into(), json!(false));
        }
    }
    let p = obj_entry(&mut root, "performance");
    p.insert("chunk_builder_threads".into(), json!(0));
    p.insert("chunk_build_defer_mode".into(), json!("ALWAYS"));
    for key in [
        "animate_only_visible_textures",
        "use_entity_culling",
        "use_fog_occlusion",
        "use_block_face_culling",
        "use_no_error_g_l_context",
    ] {
        p.insert(key.into(), json!(true));
    }
    Value::Object(root)
}

#[derive(Serialize, Deserialize)]
struct Applied {
    preset: FpsPreset,
}

pub fn last_applied(game_dir: &Path) -> Option<FpsPreset> {
    std::fs::read_to_string(applied_path(game_dir))
        .ok()
        .and_then(|t| serde_json::from_str::<Applied>(&t).ok())
        .map(|a| a.preset)
}

/// Применяет пресет, если он отличается от последнего применённого или `options.txt` ещё нет.
/// Возвращает `true`, если файлы менялись.
pub fn apply_preset(game_dir: &Path, preset: FpsPreset) -> Result<bool> {
    let options = options_path(game_dir);
    if last_applied(game_dir) == Some(preset) && options.is_file() {
        return Ok(false);
    }
    let current = std::fs::read_to_string(&options).unwrap_or_default();
    let merged = merge_options(&current, &options_for(preset));
    net::write_atomic(&options, merged.as_bytes()).context("Не удалось записать options.txt")?;

    let sodium_file = sodium_path(game_dir);
    let existing = std::fs::read_to_string(&sodium_file).ok();
    let parsed = existing.as_deref().and_then(|t| serde_json::from_str::<Value>(t).ok());
    if existing.is_some() && parsed.is_none() {
        // Файл повреждён: оставляем копию и пишем заново.
        let _ = std::fs::rename(&sodium_file, sodium_file.with_extension("json.bak"));
    }
    let merged = merge_sodium(parsed, preset);
    net::write_atomic(&sodium_file, serde_json::to_string_pretty(&merged)?.as_bytes())
        .context("Не удалось записать sodium-options.json")?;

    let text = serde_json::to_string(&Applied { preset })?;
    net::write_atomic(&applied_path(game_dir), text.as_bytes())?;
    Ok(true)
}

/// Каждый запуск: язык и полноэкранный режим.
pub fn apply_launch_options(game_dir: &Path, language: Language, fullscreen: bool) -> Result<()> {
    let lang = match language {
        Language::Ru => "ru_ru",
        Language::En => "en_us",
    };
    let current = std::fs::read_to_string(options_path(game_dir)).unwrap_or_default();
    let merged = merge_options(
        &current,
        &[("lang", lang), ("fullscreen", if fullscreen { "true" } else { "false" })],
    );
    net::write_atomic(&options_path(game_dir), merged.as_bytes()).context("Не удалось записать options.txt")
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct LauncherSync {
    pub schema: u32,
    pub language: Language,
    pub profile_id: String,
    pub profile_name: String,
    pub fps_preset: FpsPreset,
    pub launcher_version: String,
    #[serde(default)]
    pub accent: Accent,
    #[serde(default)]
    pub theme: Theme,
}

impl LauncherSync {
    pub fn new(language: Language, profile_id: &str, profile_name: &str, preset: FpsPreset) -> Self {
        Self {
            schema: SYNC_SCHEMA,
            language,
            profile_id: profile_id.to_string(),
            profile_name: profile_name.to_string(),
            fps_preset: preset,
            launcher_version: env!("CARGO_PKG_VERSION").to_string(),
            accent: Accent::default(),
            theme: Theme::default(),
        }
    }

    pub fn with_look(mut self, theme: Theme, accent: Accent) -> Self {
        self.theme = theme;
        self.accent = accent;
        self
    }
}

pub fn write_sync(game_dir: &Path, sync: &LauncherSync) -> Result<()> {
    let text = serde_json::to_string_pretty(sync)?;
    net::write_atomic(&sync_path(game_dir), text.as_bytes()).context("Не удалось записать launcher-sync.json")
}

/// Поля `launcher-sync.json`, которые мод может переписать в игре. Недопустимое значение — `None`.
#[derive(Debug, Clone, Copy, PartialEq, Default)]
pub struct SyncBack {
    pub language: Option<Language>,
    pub accent: Option<Accent>,
}

pub fn read_back(game_dir: &Path) -> SyncBack {
    let Some(v) = std::fs::read_to_string(sync_path(game_dir))
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
    else {
        return SyncBack::default();
    };
    let field = |k: &str| v.get(k).filter(|x| x.is_string()).cloned();
    SyncBack {
        language: field("language").and_then(|x| serde_json::from_value(x).ok()),
        accent: field("accent").and_then(|x| serde_json::from_value(x).ok()),
    }
}

/// Язык, который мод мог поменять в игре.
#[cfg(test)]
pub fn read_language(game_dir: &Path) -> Option<Language> {
    read_back(game_dir).language
}

/// Переносит в настройки язык и акцент, сменённые в игре: берётся только то, что отличается
/// от записанного перед запуском (выбор в лаунчере во время игры не откатывается).
/// Возвращает `true`, если настройки изменились.
pub fn adopt_sync(s: &mut Settings, back: SyncBack, written: (Language, Accent)) -> bool {
    let mut changed = false;
    if let Some(l) = back.language.filter(|&l| l != written.0 && l != s.language) {
        s.language = l;
        changed = true;
    }
    if let Some(a) = back.accent.filter(|&a| a != written.1 && a != s.accent) {
        s.accent = a;
        changed = true;
    }
    changed
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn value_of(text: &str, key: &str) -> Option<String> {
        let prefix = format!("{key}:");
        text.lines().find_map(|l| l.strip_prefix(&prefix).map(String::from))
    }

    #[test]
    fn merges_options_and_keeps_foreign_keys() {
        let existing = "version:3955\nlang:en_us\nrenderDistance:32\nkey_key.jump:key.keyboard.space\nautoJump:false\n";
        let merged = merge_options(existing, &options_for(FpsPreset::Max));
        assert_eq!(value_of(&merged, "renderDistance").as_deref(), Some("8"));
        assert_eq!(value_of(&merged, "renderClouds").as_deref(), Some("\"false\""));
        assert_eq!(value_of(&merged, "particles").as_deref(), Some("2"));
        assert_eq!(value_of(&merged, "enableVsync").as_deref(), Some("false"));
        // чужие ключи и порядок сохранены
        assert_eq!(value_of(&merged, "autoJump").as_deref(), Some("false"));
        assert_eq!(value_of(&merged, "key_key.jump").as_deref(), Some("key.keyboard.space"));
        assert_eq!(value_of(&merged, "lang").as_deref(), Some("en_us"));
        assert!(merged.starts_with("version:3955\nlang:en_us\nrenderDistance:8\n"));
        // повторное слияние ничего не дублирует
        assert_eq!(merge_options(&merged, &options_for(FpsPreset::Max)), merged);
        assert_eq!(merged.lines().filter(|l| l.starts_with("maxFps:")).count(), 1);
    }

    #[test]
    fn preset_values() {
        let get = |p: FpsPreset, k: &str| {
            options_for(p).into_iter().find(|(key, _)| *key == k).map(|(_, v)| v)
        };
        assert_eq!(get(FpsPreset::Balanced, "renderDistance"), Some("12"));
        assert_eq!(get(FpsPreset::Balanced, "simulationDistance"), Some("8"));
        assert_eq!(get(FpsPreset::Balanced, "renderClouds"), Some("\"fast\""));
        assert_eq!(get(FpsPreset::Shaders, "renderDistance"), Some("10"));
        assert_eq!(get(FpsPreset::Shaders, "renderClouds"), Some("\"true\""));
        assert_eq!(get(FpsPreset::Shaders, "mipmapLevels"), Some("4"));
        assert_eq!(get(FpsPreset::Max, "entityDistanceScaling"), Some("0.75"));
    }

    #[test]
    fn merges_sodium_options() {
        let existing = json!({
            "quality": {"weather_quality": "FANCY", "cloud_quality": "FAST"},
            "performance": {"chunk_builder_threads": 4, "some_future_key": 1},
            "advanced": {"x": true}
        });
        let max = merge_sodium(Some(existing.clone()), FpsPreset::Max);
        assert_eq!(max["quality"]["weather_quality"], "FAST");
        assert_eq!(max["quality"]["leaves_quality"], "FAST");
        assert_eq!(max["quality"]["enable_vignette"], false);
        assert_eq!(max["quality"]["cloud_quality"], "FAST");
        assert_eq!(max["performance"]["chunk_builder_threads"], 0);
        assert_eq!(max["performance"]["use_entity_culling"], true);
        assert_eq!(max["performance"]["use_no_error_g_l_context"], true);
        assert_eq!(max["performance"]["some_future_key"], 1);
        assert_eq!(max["advanced"]["x"], true);
        let bal = merge_sodium(Some(existing), FpsPreset::Balanced);
        assert_eq!(bal["quality"]["weather_quality"], "DEFAULT");
        assert!(bal["quality"].get("enable_vignette").is_none());
        let fresh = merge_sodium(None, FpsPreset::Shaders);
        assert_eq!(fresh["performance"]["chunk_build_defer_mode"], "ALWAYS");
        let garbage = merge_sodium(Some(json!([1])), FpsPreset::Max);
        assert!(garbage.is_object());
    }

    #[test]
    fn applies_only_when_preset_changes() {
        let d = TempDir::new("presets");
        let g = d.path();
        assert!(apply_preset(g, FpsPreset::Balanced).unwrap());
        assert!(options_path(g).is_file() && g.join("config/sodium-options.json").is_file());
        assert_eq!(last_applied(g), Some(FpsPreset::Balanced));
        // игрок поменял дистанцию — тот же пресет её не трогает
        let text = std::fs::read_to_string(options_path(g)).unwrap().replace("renderDistance:12", "renderDistance:20");
        std::fs::write(options_path(g), text).unwrap();
        assert!(!apply_preset(g, FpsPreset::Balanced).unwrap());
        assert_eq!(value_of(&std::fs::read_to_string(options_path(g)).unwrap(), "renderDistance").as_deref(), Some("20"));
        assert!(apply_preset(g, FpsPreset::Max).unwrap());
        assert_eq!(value_of(&std::fs::read_to_string(options_path(g)).unwrap(), "renderDistance").as_deref(), Some("8"));
        // нет options.txt — применяем заново
        std::fs::remove_file(options_path(g)).unwrap();
        assert!(apply_preset(g, FpsPreset::Max).unwrap());
    }

    #[test]
    fn launch_options_set_lang_and_fullscreen() {
        let d = TempDir::new("launchopts");
        std::fs::write(options_path(d.path()), "lang:en_us\nautoJump:true\nfullscreen:true\n").unwrap();
        apply_launch_options(d.path(), Language::Ru, false).unwrap();
        let t = std::fs::read_to_string(options_path(d.path())).unwrap();
        assert_eq!(t, "lang:ru_ru\nautoJump:true\nfullscreen:false\n");
        apply_launch_options(d.path(), Language::En, true).unwrap();
        let t = std::fs::read_to_string(options_path(d.path())).unwrap();
        assert!(t.contains("lang:en_us") && t.contains("fullscreen:true"));
    }

    #[test]
    fn launcher_sync_roundtrip() {
        let d = TempDir::new("sync");
        let s = LauncherSync::new(Language::Ru, "default", "Phase Core", FpsPreset::Balanced)
            .with_look(Theme::Light, Accent::Ice);
        write_sync(d.path(), &s).unwrap();
        let text = std::fs::read_to_string(d.path().join("config/phase-core/launcher-sync.json")).unwrap();
        let v: Value = serde_json::from_str(&text).unwrap();
        assert_eq!(v["schema"], 1);
        assert_eq!(v["language"], "ru");
        assert_eq!(v["profileId"], "default");
        assert_eq!(v["profileName"], "Phase Core");
        assert_eq!(v["fpsPreset"], "balanced");
        assert_eq!(v["launcherVersion"], env!("CARGO_PKG_VERSION"));
        assert_eq!(v["accent"], "ice");
        assert_eq!(v["theme"], "light");
        assert_eq!(serde_json::from_str::<LauncherSync>(&text).unwrap(), s);
        assert_eq!(read_language(d.path()), Some(Language::Ru));
        // мод переписал только language
        let changed = text.replace("\"ru\"", "\"en\"");
        std::fs::write(d.path().join("config/phase-core/launcher-sync.json"), changed).unwrap();
        assert_eq!(read_language(d.path()), Some(Language::En));
        std::fs::write(d.path().join("config/phase-core/launcher-sync.json"), r#"{"language":"xx"}"#).unwrap();
        assert_eq!(read_language(d.path()), None);
    }

    #[test]
    fn accent_read_back() {
        let d = TempDir::new("sync-accent");
        let file = d.path().join("config/phase-core/launcher-sync.json");
        assert_eq!(read_back(d.path()), SyncBack::default());
        let s = LauncherSync::new(Language::Ru, "default", "Основной", FpsPreset::Balanced).with_look(Theme::Dark, Accent::Sun);
        write_sync(d.path(), &s).unwrap();
        let written = (Language::Ru, Accent::Sun);
        assert_eq!(read_back(d.path()), SyncBack { language: Some(Language::Ru), accent: Some(Accent::Sun) });
        // мод переписал только accent, остальные поля как есть
        let text = std::fs::read_to_string(&file).unwrap().replace("\"sun\"", "\"mint\"");
        std::fs::write(&file, text).unwrap();
        let back = read_back(d.path());
        assert_eq!(back, SyncBack { language: Some(Language::Ru), accent: Some(Accent::Mint) });
        let mut settings = Settings::default();
        assert!(adopt_sync(&mut settings, back, written));
        assert_eq!((settings.language, settings.accent), (Language::Ru, Accent::Mint));
        // повтор — без изменений
        assert!(!adopt_sync(&mut settings, back, written));
        // в игре ничего не меняли, а в лаунчере во время игры выбрали «Коралл» — не откатываем
        let mut chosen = Settings { accent: Accent::Coral, ..Settings::default() };
        let same = SyncBack { language: Some(Language::Ru), accent: Some(Accent::Sun) };
        assert!(!adopt_sync(&mut chosen, same, written));
        assert_eq!(chosen.accent, Accent::Coral);
        // язык и акцент вместе
        let mut both = Settings::default();
        assert!(adopt_sync(&mut both, SyncBack { language: Some(Language::En), accent: Some(Accent::Ice) }, written));
        assert_eq!((both.language, both.accent), (Language::En, Accent::Ice));
        // недопустимые значения пропускаются
        std::fs::write(&file, r#"{"language":"de","accent":"neon"}"#).unwrap();
        assert_eq!(read_back(d.path()), SyncBack::default());
        std::fs::write(&file, r#"{"language":1,"accent":["ice"]}"#).unwrap();
        assert_eq!(read_back(d.path()), SyncBack::default());
        std::fs::write(&file, "{oops").unwrap();
        assert_eq!(read_back(d.path()), SyncBack::default());
    }
}
