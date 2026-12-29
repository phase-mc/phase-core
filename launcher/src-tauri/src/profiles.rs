//! Профили: `<appData>/profiles.json`, создание, копирование, удаление, обзор.

use crate::content::{self, ContentKind};
use crate::core::{self, CoreModStatus};
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::net;
use crate::paths::{self, Paths, DEFAULT_PROFILE};
use crate::settings::{self, Language};
use crate::util;
use anyhow::Result;
use serde::{Deserialize, Serialize};
use std::path::Path;

use crate::mc::DEFAULT_MC_VERSION;
use crate::versions;
/// Прежнее имя профиля по умолчанию (до v0.2.1); при загрузке заменяется локализованным.
const LEGACY_DEFAULT_NAME: &str = "Phase Core";

/// Имя профиля по умолчанию для языка интерфейса.
pub fn default_name(lang: Language) -> &'static str {
    match lang {
        Language::Ru => "Основной",
        Language::En => "Main",
    }
}

/// Лимит чтения хвоста лога.
pub const LOG_TAIL_BYTES: u64 = 512 * 1024;
pub const LOG_TAIL_LINES: usize = 2000;

fn default_true() -> bool {
    true
}

fn default_mc_version() -> String {
    DEFAULT_MC_VERSION.to_string()
}

/// Основа нового профиля: с ядром оптимизации или чистый Fabric.
#[derive(Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum ProfileBase {
    #[default]
    Phase,
    Fabric,
}

/// Источник модпака.
#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PackSource {
    pub name: String,
    #[serde(default)]
    pub version: Option<String>,
    #[serde(default)]
    pub project_id: Option<String>,
}

#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq, Eq, Default)]
#[serde(rename_all = "lowercase")]
pub enum FpsPreset {
    Max,
    #[default]
    Balanced,
    Shaders,
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Profile {
    pub id: String,
    pub name: String,
    /// Версия игры — источник истины для запуска, модов и каталога.
    #[serde(default = "default_mc_version")]
    pub mc_version: String,
    pub loader: String,
    pub loader_version: Option<String>,
    pub fps_preset: FpsPreset,
    pub companion: bool,
    pub created_at: i64,
    pub last_played_at: Option<i64>,
    pub playtime_sec: u64,
    pub game_dir: String,
    pub hue: u32,
    /// FPS-ядро включено.
    #[serde(default = "default_true")]
    pub core: bool,
    /// Своя память профиля; `None` — общая из настроек.
    #[serde(default)]
    pub ram_mb: Option<u32>,
    /// Источник, если профиль создан из модпака.
    #[serde(default)]
    pub pack: Option<PackSource>,
}

impl Profile {
    /// Точная версия Fabric Loader: только для профилей из модпака.
    pub fn pinned_loader(&self) -> Option<&str> {
        self.pack.as_ref().and(self.loader_version.as_deref())
    }
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ProfilesState {
    pub profiles: Vec<Profile>,
    pub active_id: String,
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ProfileOverview {
    pub profile_id: String,
    pub mods: u32,
    pub resourcepacks: u32,
    pub shaders: u32,
    pub ram_mb: u32,
    pub size_bytes: u64,
    pub core: Vec<CoreModStatus>,
    /// Под версию профиля есть мод Phase Core.
    pub phase_mod: bool,
    /// Версия умеет прямой вход в мир и на сервер.
    pub quick_play: bool,
}

/// Цвет значка 0..359 из id.
pub fn hue_for(id: &str) -> u32 {
    let h = blake3::hash(id.as_bytes());
    let b = h.as_bytes();
    u32::from_le_bytes([b[0], b[1], b[2], b[3]]) % 360
}

pub fn validate_name(name: &str) -> ApiResult<String> {
    let name = name.trim();
    let n = name.chars().count();
    if !(1..=32).contains(&n) || name.chars().any(|c| c.is_control()) {
        return Err(ApiError::invalid_input("Название профиля: от 1 до 32 символов"));
    }
    Ok(name.to_string())
}

fn make_profile(paths: &Paths, id: &str, name: &str, mc: &str, now: i64) -> Profile {
    Profile {
        id: id.to_string(),
        name: name.to_string(),
        mc_version: mc.to_string(),
        loader: "fabric".to_string(),
        loader_version: None,
        fps_preset: FpsPreset::Balanced,
        companion: false,
        created_at: now,
        last_played_at: None,
        playtime_sec: 0,
        game_dir: paths
            .game_dir(id)
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_default(),
        hue: hue_for(id),
        core: true,
        ram_mb: None,
        pack: None,
    }
}

impl ProfilesState {
    pub fn fresh(paths: &Paths, now: i64, lang: Language) -> Self {
        Self {
            profiles: vec![make_profile(paths, DEFAULT_PROFILE, default_name(lang), DEFAULT_MC_VERSION, now)],
            active_id: DEFAULT_PROFILE.to_string(),
        }
    }

    /// Читает profiles.json; при отсутствии или порче создаёт профиль `default`.
    pub fn load(paths: &Paths, now: i64, lang: Language) -> Self {
        let parsed = std::fs::read_to_string(paths.profiles_file())
            .ok()
            .and_then(|t| serde_json::from_str::<ProfilesState>(&t).ok());
        let mut state = match parsed {
            Some(s) => s,
            None => return Self::fresh(paths, now, lang),
        };
        state.profiles.retain(|p| paths::is_safe_id(&p.id));
        for p in &mut state.profiles {
            p.game_dir = paths
                .game_dir(&p.id)
                .map(|d| d.to_string_lossy().to_string())
                .unwrap_or_default();
            p.hue %= 360;
            // Строка идёт в пути и адреса: испорченная правкой файла заменяется.
            if !versions::is_valid_id(&p.mc_version) {
                p.mc_version = default_mc_version();
            }
            if p.id == DEFAULT_PROFILE && p.name == LEGACY_DEFAULT_NAME {
                p.name = default_name(lang).to_string();
            }
        }
        if state.profiles.is_empty() {
            return Self::fresh(paths, now, lang);
        }
        if !state.profiles.iter().any(|p| p.id == state.active_id) {
            state.active_id = state.profiles[0].id.clone();
        }
        state
    }

    pub fn save(&self, paths: &Paths) -> Result<()> {
        let text = serde_json::to_string_pretty(self)?;
        net::write_atomic(&paths.profiles_file(), text.as_bytes())
    }

    pub fn get(&self, id: &str) -> ApiResult<&Profile> {
        self.profiles
            .iter()
            .find(|p| p.id == id)
            .ok_or_else(|| ApiError::not_found("Профиль не найден"))
    }

    fn get_mut(&mut self, id: &str) -> ApiResult<&mut Profile> {
        self.profiles
            .iter_mut()
            .find(|p| p.id == id)
            .ok_or_else(|| ApiError::not_found("Профиль не найден"))
    }

    pub fn active(&self) -> &Profile {
        self.profiles
            .iter()
            .find(|p| p.id == self.active_id)
            .unwrap_or(&self.profiles[0])
    }

    pub fn new_id(&self, name: &str) -> String {
        let base = paths::slugify(name, "profile");
        let taken = |id: &str| self.profiles.iter().any(|p| p.id == id);
        if !taken(&base) && base != DEFAULT_PROFILE {
            return base;
        }
        for n in 2..1000 {
            let suffix = format!("-{n}");
            let head: String = base.chars().take(40 - suffix.len()).collect();
            let id = format!("{}{suffix}", head.trim_end_matches('-'));
            if !taken(&id) && id != DEFAULT_PROFILE {
                return id;
            }
        }
        paths::gen_id("profile", name, &taken)
    }

    /// `mc` уже проверена по списку версий (`versions::ensure_supported`).
    pub fn create(&mut self, paths: &Paths, name: &str, base: ProfileBase, mc: &str, now: i64) -> ApiResult<Profile> {
        let name = validate_name(name)?;
        let id = self.new_id(&name);
        let mut profile = make_profile(paths, &id, &name, mc, now);
        profile.core = base == ProfileBase::Phase;
        std::fs::create_dir_all(&profile.game_dir)?;
        self.profiles.push(profile.clone());
        self.active_id = id;
        Ok(profile)
    }

    /// Добавляет профиль из импортированного модпака (папка уже создана) и делает его активным.
    pub fn add_imported(
        &mut self,
        paths: &Paths,
        id: &str,
        name: &str,
        mc: &str,
        pack: PackSource,
        loader_version: Option<String>,
        now: i64,
    ) -> ApiResult<Profile> {
        if self.profiles.iter().any(|p| p.id == id) {
            return Err(ApiError::busy("Профиль с таким id уже появился, повтори импорт"));
        }
        let mut profile = make_profile(paths, id, name, mc, now);
        profile.core = false;
        profile.loader_version = loader_version;
        profile.pack = Some(pack);
        self.profiles.push(profile.clone());
        self.active_id = id.to_string();
        Ok(profile)
    }

    pub fn rename(&mut self, id: &str, name: &str) -> ApiResult<()> {
        let name = validate_name(name)?;
        self.get_mut(id)?.name = name;
        Ok(())
    }

    pub fn set_active(&mut self, id: &str) -> ApiResult<()> {
        self.get(id)?;
        self.active_id = id.to_string();
        Ok(())
    }

    /// Смена версии игры: прежний Fabric Loader (в том числе пин модпака) к новой не относится.
    pub fn set_mc_version(&mut self, id: &str, mc: &str) -> ApiResult<()> {
        let p = self.get_mut(id)?;
        p.mc_version = mc.to_string();
        p.loader_version = None;
        Ok(())
    }

    pub fn set_preset(&mut self, id: &str, preset: FpsPreset) -> ApiResult<()> {
        self.get_mut(id)?.fps_preset = preset;
        Ok(())
    }

    pub fn set_companion(&mut self, id: &str, enabled: bool) -> ApiResult<()> {
        self.get_mut(id)?.companion = enabled;
        Ok(())
    }

    pub fn set_core(&mut self, id: &str, enabled: bool) -> ApiResult<()> {
        self.get_mut(id)?.core = enabled;
        Ok(())
    }

    /// `None` — общая память из настроек; иначе значение приводится как у `settings.ramMb`.
    pub fn set_ram(&mut self, id: &str, ram_mb: Option<u32>, max_ram: u32) -> ApiResult<()> {
        self.get_mut(id)?.ram_mb = ram_mb.map(|v| settings::normalize_ram(v, max_ram));
        Ok(())
    }

    pub fn set_loader_version(&mut self, id: &str, version: &str) {
        if let Ok(p) = self.get_mut(id) {
            p.loader_version = Some(version.to_string());
        }
    }

    pub fn duplicate(&mut self, paths: &Paths, id: &str, name: &str, now: i64) -> ApiResult<Profile> {
        let src = self.get(id)?.clone();
        let name = validate_name(name)?;
        let new_id = self.new_id(&name);
        let mut copy = make_profile(paths, &new_id, &name, &src.mc_version, now);
        copy.fps_preset = src.fps_preset;
        copy.companion = src.companion;
        copy.loader_version = src.loader_version.clone();
        copy.core = src.core;
        copy.ram_mb = src.ram_mb;
        copy.pack = src.pack.clone();
        let from = Path::new(&src.game_dir);
        let to = Path::new(&copy.game_dir);
        std::fs::create_dir_all(to)?;
        for part in ["config", "mods", "resourcepacks", "shaderpacks", "options.txt", ".phase"] {
            let p = from.join(part);
            if p.exists() {
                util::copy_recursive(&p, &to.join(part))?;
            }
        }
        // Оборванная смена версии отменяется и в копии.
        crate::version_change::recover(to, &src.mc_version);
        // Идёт поиск виновного мода: в копии он не нужен, выключенные им моды включаем. Битый файл поиска
        // копия покажет сама, как и исходный профиль.
        let _ = crate::culprit::finish(to, false);
        self.profiles.push(copy.clone());
        self.active_id = copy.id.clone();
        Ok(copy)
    }

    /// `running_id` — профиль, который сейчас запускается или играет.
    pub fn delete(&mut self, paths: &Paths, id: &str, running_id: Option<&str>) -> ApiResult<()> {
        let dir = self.get(id)?.game_dir.clone();
        if running_id == Some(id) {
            return Err(ApiError::new(ErrorCode::GameRunning, "Профиль сейчас запущен"));
        }
        if self.profiles.len() <= 1 {
            return Err(ApiError::new(
                ErrorCode::LastProfile,
                "Нельзя удалить последний профиль",
            ));
        }
        let dir = Path::new(&dir);
        if paths.is_deletable_game_dir(dir) && dir.exists() {
            std::fs::remove_dir_all(dir)?;
        }
        self.profiles.retain(|p| p.id != id);
        if self.active_id == id {
            self.active_id = self.profiles[0].id.clone();
        }
        Ok(())
    }

    /// Учёт сессии: `lastPlayedAt` = старт, `playtimeSec` += длительность.
    pub fn record_session(&mut self, id: &str, started_at_ms: i64, secs: u64) {
        if let Ok(p) = self.get_mut(id) {
            p.last_played_at = Some(started_at_ms);
            p.playtime_sec += secs;
        }
    }
}

/// Память профиля: своя или общая (в пределах потолка).
pub fn effective_ram(profile: &Profile, shared_mb: u32, max_ram: u32) -> u32 {
    settings::normalize_ram(profile.ram_mb.unwrap_or(shared_mb), max_ram)
}

pub fn overview(profile: &Profile, ram_mb: u32) -> ProfileOverview {
    let dir = Path::new(&profile.game_dir);
    let count = |kind: ContentKind| content::count_items(dir, kind);
    ProfileOverview {
        profile_id: profile.id.clone(),
        mods: count(ContentKind::Mod),
        resourcepacks: count(ContentKind::Resourcepack),
        shaders: count(ContentKind::Shader),
        ram_mb,
        size_bytes: util::dir_size(dir),
        core: core::status(dir, profile.fps_preset),
        phase_mod: core::local_mod_support()(&profile.mc_version),
        quick_play: versions::has_quick_play(&profile.mc_version),
    }
}

#[derive(Serialize, Debug, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ProfileLog {
    pub lines: Vec<String>,
    pub modified_at: Option<i64>,
}

/// Хвост `logs/latest.log`: до 512 КБ с конца и до 2000 строк.
pub fn read_log_tail(game_dir: &Path) -> ProfileLog {
    use std::io::{Read, Seek, SeekFrom};
    let empty = ProfileLog {
        lines: Vec::new(),
        modified_at: None,
    };
    let path = game_dir.join("logs").join("latest.log");
    // Ссылки не читаем: файл должен лежать в самой папке профиля.
    let Ok(meta) = std::fs::symlink_metadata(&path) else {
        return empty;
    };
    if !meta.is_file() {
        return empty;
    }
    let modified_at = meta
        .modified()
        .ok()
        .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
        .map(|d| d.as_millis() as i64);
    let Ok(mut file) = std::fs::File::open(&path) else {
        return empty;
    };
    let len = meta.len();
    let start = len.saturating_sub(LOG_TAIL_BYTES);
    let mut buf = Vec::new();
    if file.seek(SeekFrom::Start(start)).is_err() || file.take(LOG_TAIL_BYTES).read_to_end(&mut buf).is_err() {
        return empty;
    }
    let text = String::from_utf8_lossy(&buf);
    let mut lines: Vec<String> = text.lines().map(str::to_string).collect();
    if start > 0 && !lines.is_empty() {
        // Первая строка могла обрезаться посередине.
        lines.remove(0);
    }
    if lines.len() > LOG_TAIL_LINES {
        lines.drain(..lines.len() - LOG_TAIL_LINES);
    }
    ProfileLog { lines, modified_at }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::util::TempDir;

    fn setup() -> (TempDir, Paths) {
        let dir = TempDir::new("profiles");
        let paths = Paths::new(dir.path().to_path_buf());
        (dir, paths)
    }

    #[test]
    fn fresh_state_has_default_profile() {
        let (_d, paths) = setup();
        let s = ProfilesState::load(&paths, 5, Language::Ru);
        assert_eq!(s.profiles.len(), 1);
        assert_eq!(s.active_id, "default");
        assert_eq!(s.profiles[0].name, "Основной");
        assert!(s.profiles[0].core);
        assert_eq!(s.profiles[0].ram_mb, None);
        assert_eq!(s.profiles[0].pack, None);
        assert_eq!(s.profiles[0].mc_version, "1.21.1");
        assert_eq!(s.profiles[0].fps_preset, FpsPreset::Balanced);
        assert!(Path::new(&s.profiles[0].game_dir).ends_with("game"));
        assert!(s.profiles[0].hue < 360);
        let v = serde_json::to_value(&s).unwrap();
        assert_eq!(v["activeId"], "default");
        assert_eq!(v["profiles"][0]["fpsPreset"], "balanced");
        assert!(v["profiles"][0]["lastPlayedAt"].is_null());
    }

    #[test]
    fn generated_ids_are_safe_and_unique() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        let a = s.create(&paths, "Survival", ProfileBase::Phase, "1.21.1", 1).unwrap();
        let b = s.create(&paths, "Survival", ProfileBase::Phase, "1.21.1", 2).unwrap();
        let c = s.create(&paths, "Привет!", ProfileBase::Phase, "1.21.1", 3).unwrap();
        let d = s.create(&paths, "Default", ProfileBase::Phase, "1.21.1", 4).unwrap();
        let ids = [&a.id, &b.id, &c.id, &d.id];
        for id in ids {
            assert!(paths::is_safe_id(id), "{id}");
        }
        assert_eq!(a.id, "survival");
        assert_eq!(b.id, "survival-2");
        assert_eq!(c.id, "profile");
        assert_ne!(d.id, "default");
        assert_eq!(s.active_id, d.id);
        let mut all: Vec<_> = s.profiles.iter().map(|p| p.id.clone()).collect();
        all.sort();
        all.dedup();
        assert_eq!(all.len(), s.profiles.len());
        assert!(Path::new(&a.game_dir).starts_with(paths.profiles_root()));
        assert!(s.create(&paths, "   ", ProfileBase::Phase, "1.21.1", 5).is_err());
        assert!(s.create(&paths, &"x".repeat(33), ProfileBase::Phase, "1.21.1", 5).is_err());
    }

    #[test]
    fn cannot_delete_last_or_running_profile() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        let err = s.delete(&paths, "default", None).unwrap_err();
        assert_eq!(err.code, ErrorCode::LastProfile);
        let p = s.create(&paths, "Second", ProfileBase::Phase, "1.21.1", 1).unwrap();
        let err = s.delete(&paths, &p.id, Some(&p.id)).unwrap_err();
        assert_eq!(err.code, ErrorCode::GameRunning);
        assert_eq!(s.delete(&paths, "nope", None).unwrap_err().code, ErrorCode::NotFound);
        assert!(Path::new(&p.game_dir).exists());
        s.delete(&paths, &p.id, None).unwrap();
        assert!(!Path::new(&p.game_dir).exists());
        assert_eq!(s.active_id, "default");
        assert_eq!(s.profiles.len(), 1);
    }

    #[test]
    fn duplicate_copies_selected_parts() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        let src = paths.game_dir("default").unwrap();
        std::fs::create_dir_all(src.join("mods")).unwrap();
        std::fs::create_dir_all(src.join("saves/world")).unwrap();
        std::fs::create_dir_all(src.join(".phase")).unwrap();
        std::fs::write(src.join("mods/a.jar"), b"x").unwrap();
        std::fs::write(src.join("saves/world/level.dat"), b"x").unwrap();
        std::fs::write(src.join("options.txt"), b"lang:ru_ru\n").unwrap();
        std::fs::write(src.join(".phase/content.json"), br#"{"items":{"mods/a.jar":{"pinned":true}}}"#).unwrap();
        std::fs::write(src.join(".phase/mod-groups.json"), br#"{"groups":[]}"#).unwrap();
        s.set_preset("default", FpsPreset::Max).unwrap();
        let copy = s.duplicate(&paths, "default", "Копия", 9).unwrap();
        let dst = Path::new(&copy.game_dir);
        assert!(dst.join("mods/a.jar").is_file());
        assert!(dst.join("options.txt").is_file());
        assert!(dst.join(".phase/content.json").is_file());
        assert!(dst.join(".phase/mod-groups.json").is_file());
        assert!(crate::content::is_pinned(&dst, "a.jar"));
        assert!(!dst.join("saves").exists());
        assert_eq!(copy.fps_preset, FpsPreset::Max);
        assert_eq!(s.active_id, copy.id);
    }

    #[test]
    fn session_and_save_roundtrip() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        s.record_session("default", 1000, 60);
        s.record_session("default", 2000, 30);
        s.set_loader_version("default", "0.16.5");
        s.save(&paths).unwrap();
        let back = ProfilesState::load(&paths, 99, Language::Ru);
        let p = back.get("default").unwrap();
        assert_eq!(p.playtime_sec, 90);
        assert_eq!(p.last_played_at, Some(2000));
        assert_eq!(p.loader_version.as_deref(), Some("0.16.5"));
        assert_eq!(back.get("zzz").unwrap_err().code, ErrorCode::NotFound);
    }

    #[test]
    fn imported_profile_is_pack_without_core() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        let pack = PackSource { name: "P".into(), version: Some("1".into()), project_id: None };
        let p = s.add_imported(&paths, "pack-x", "Pack", "26.4.1", pack.clone(), Some("0.16.5".into()), 3).unwrap();
        assert!(!p.core && p.pack == Some(pack.clone()));
        assert_eq!(p.pinned_loader(), Some("0.16.5"));
        let mut changed = s.clone();
        changed.set_mc_version(&p.id, "1.21.11").unwrap();
        let moved = changed.get(&p.id).unwrap();
        assert_eq!((moved.mc_version.as_str(), moved.pinned_loader(), moved.pack.clone()), ("1.21.11", None, p.pack.clone()));
        assert_eq!(s.active_id, "pack-x");
        assert_eq!(s.add_imported(&paths, "pack-x", "Pack", "26.4.1", pack, None, 4).unwrap_err().code, ErrorCode::Busy);
        let v = serde_json::to_value(&p).unwrap();
        assert_eq!(v["pack"]["name"], "P");
        assert!(v["pack"]["projectId"].is_null());
        let plain = s.get("default").unwrap();
        assert_eq!(plain.pinned_loader(), None);
    }

    #[test]
    fn create_with_base_sets_core() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        let a = s.create(&paths, "A", ProfileBase::Phase, "1.21.1", 1).unwrap();
        assert!(a.core);
        let b = s.create(&paths, "B", ProfileBase::Fabric, "1.21.1", 2).unwrap();
        assert!(!b.core);
        assert_eq!(s.active_id, b.id);
        assert_eq!(serde_json::from_str::<ProfileBase>("\"fabric\"").unwrap(), ProfileBase::Fabric);
        assert_eq!(ProfileBase::default(), ProfileBase::Phase);
        s.set_core(&a.id, false).unwrap();
        assert!(!s.get(&a.id).unwrap().core);
        assert_eq!(s.set_core("zzz", true).unwrap_err().code, ErrorCode::NotFound);
    }

    #[test]
    fn old_profiles_json_reads_with_defaults() {
        let (_d, paths) = setup();
        std::fs::write(
            paths.profiles_file(),
            r#"{"profiles":[{"id":"default","name":"Phase Core","mcVersion":"1.21.1","loader":"fabric",
            "loaderVersion":null,"fpsPreset":"max","companion":false,"createdAt":1,"lastPlayedAt":null,
            "playtimeSec":0,"gameDir":"x","hue":10}],"activeId":"default"}"#,
        )
        .unwrap();
        let s = ProfilesState::load(&paths, 0, Language::En);
        let p = &s.profiles[0];
        assert!(p.core);
        assert_eq!(p.ram_mb, None);
        assert_eq!(p.pack, None);
        assert_eq!(p.fps_preset, FpsPreset::Max);
        assert_eq!(p.name, "Main");
        let v = serde_json::to_value(p).unwrap();
        assert_eq!(v["core"], true);
        assert!(v["ramMb"].is_null());
    }

    #[test]
    fn profile_version_is_kept_and_sanitized() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        let p = s.create(&paths, "Старый", ProfileBase::Phase, "1.16.5", 1).unwrap();
        assert_eq!(s.duplicate(&paths, &p.id, "Копия", 2).unwrap().mc_version, "1.16.5");
        s.profiles[0].mc_version = "../evil".into();
        s.save(&paths).unwrap();
        let back = ProfilesState::load(&paths, 0, Language::Ru);
        assert_eq!(back.profiles[0].mc_version, "1.21.1");
        assert_eq!(back.get(&p.id).unwrap().mc_version, "1.16.5");
        let text = std::fs::read_to_string(paths.profiles_file()).unwrap().replace(r#""mcVersion": "1.16.5","#, "");
        std::fs::write(paths.profiles_file(), text).unwrap();
        assert_eq!(ProfilesState::load(&paths, 0, Language::Ru).get(&p.id).unwrap().mc_version, "1.21.1");
    }

    #[test]
    fn default_name_migration_only_for_untouched_default() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        s.rename("default", "Моя сборка").unwrap();
        s.save(&paths).unwrap();
        assert_eq!(ProfilesState::load(&paths, 0, Language::En).profiles[0].name, "Моя сборка");
        let other = s.create(&paths, "Phase Core", ProfileBase::Phase, "1.21.1", 1).unwrap();
        s.save(&paths).unwrap();
        let back = ProfilesState::load(&paths, 0, Language::En);
        assert_eq!(back.get(&other.id).unwrap().name, "Phase Core");
        s.rename("default", "Phase Core").unwrap();
        s.save(&paths).unwrap();
        assert_eq!(ProfilesState::load(&paths, 0, Language::En).profiles[0].name, "Main");
        assert_eq!(default_name(Language::Ru), "Основной");
    }

    #[test]
    fn ram_is_clamped_and_effective() {
        let (_d, paths) = setup();
        let mut s = ProfilesState::load(&paths, 0, Language::Ru);
        s.set_ram("default", Some(5000), 8192).unwrap();
        assert_eq!(s.get("default").unwrap().ram_mb, Some(5120));
        s.set_ram("default", Some(100), 8192).unwrap();
        assert_eq!(s.get("default").unwrap().ram_mb, Some(2048));
        s.set_ram("default", Some(99999), 8192).unwrap();
        assert_eq!(s.get("default").unwrap().ram_mb, Some(8192));
        let p = s.get("default").unwrap().clone();
        assert_eq!(effective_ram(&p, 4096, 8192), 8192);
        s.set_ram("default", None, 8192).unwrap();
        let p = s.get("default").unwrap().clone();
        assert_eq!(effective_ram(&p, 4096, 8192), 4096);
        assert_eq!(overview(&p, 4096).ram_mb, 4096);
    }

    #[test]
    fn log_tail_limits_and_missing_file() {
        let d = TempDir::new("logtail");
        let empty = read_log_tail(d.path());
        assert!(empty.lines.is_empty() && empty.modified_at.is_none());
        std::fs::create_dir_all(d.path().join("logs")).unwrap();
        let log = d.path().join("logs/latest.log");
        let text: String = (0..3000).map(|i| format!("line {i}\n")).collect();
        std::fs::write(&log, text).unwrap();
        let t = read_log_tail(d.path());
        assert_eq!(t.lines.len(), LOG_TAIL_LINES);
        assert_eq!(t.lines.last().unwrap(), "line 2999");
        assert!(t.modified_at.is_some());
        let big = "x".repeat(100) + "\n";
        std::fs::write(&log, big.repeat(10_000)).unwrap();
        let t = read_log_tail(d.path());
        assert!(t.lines.len() <= LOG_TAIL_LINES);
        assert!(t.lines.iter().map(|l| l.len() as u64 + 1).sum::<u64>() <= LOG_TAIL_BYTES);
        std::fs::write(&log, b"ok \xff\xfe\n").unwrap();
        assert_eq!(read_log_tail(d.path()).lines.len(), 1);
    }
}
