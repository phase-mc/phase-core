//! Состояние приложения: один `AppState` с мьютексами.

use crate::capes::{self, CapeLibrary};
use crate::content::SearchCache;
use crate::game::{GameRuntime, GameState};
use crate::lan::LanCache;
use crate::paths::Paths;
use crate::playtime;
use crate::profiles::ProfilesState;
use crate::settings::{self, Settings};
use crate::skins::{self, SkinLibrary};
use crate::system::{self, SystemInfo};
use crate::util::now_ms;
use anyhow::Result;
use serde::Serialize;
use std::sync::{Mutex, MutexGuard};

pub struct AppState {
    pub paths: Paths,
    pub client: reqwest::Client,
    pub settings: Mutex<Settings>,
    pub profiles: Mutex<ProfilesState>,
    pub game: Mutex<GameRuntime>,
    /// Сериализует чтение-изменение-запись библиотек скинов и плащей.
    pub libraries: Mutex<()>,
    /// Сериализует чтение-изменение-запись `friends.json`.
    pub friends: Mutex<()>,
    /// Время в игре по отрезкам.
    pub playtime: Mutex<playtime::History>,
    pub search_cache: SearchCache,
    pub lan_cache: LanCache,
    /// Потолок ОЗУ для этого компьютера (память не меняется за сеанс).
    pub max_ram_mb: u32,
}

/// Блокировка с игнорированием «отравления»: данные в нашем случае всегда целы.
pub fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

impl AppState {
    /// Читает всё с диска: настройки (с миграцией v0.1), профили, библиотеку скинов.
    pub fn load(paths: Paths, client: reqwest::Client) -> Result<Self> {
        std::fs::create_dir_all(&paths.root)?;
        let now = now_ms();
        let total = system::total_memory_mb();
        let max_ram = settings::max_ram_mb(total);
        let safe_ram = settings::safe_default_ram(total, max_ram);
        let loaded = settings::load(&paths.settings_file(), max_ram, safe_ram);
        if loaded.migrated || !paths.settings_file().exists() {
            let _ = settings::save(&paths.settings_file(), &loaded.settings);
        }
        let mut profiles = ProfilesState::load(&paths, now, loaded.settings.language);
        // Игра, которую лаунчер не дождался: её время — в сумму профиля.
        let (playtime, torn) = playtime::History::load(&paths, now);
        if let Some(s) = &torn {
            profiles.record_session(&s.profile_id, s.start, s.secs());
        }
        // Миграции (имя по умолчанию, новые поля) пишем на диск; повреждённый файл не трогаем.
        let on_disk = std::fs::read_to_string(paths.profiles_file())
            .ok()
            .and_then(|t| serde_json::from_str::<ProfilesState>(&t).ok());
        if !paths.profiles_file().exists() || on_disk.is_some_and(|d| d != profiles) {
            let _ = profiles.save(&paths);
        }
        let _ = skins::load(&paths, loaded.legacy_skin.as_ref(), now);
        crate::selfupdate::clean(&paths);
        // Лаунчер мог упасть посреди отката мира или смены версии.
        if let Ok(_op) = crate::backups::begin() {
            for (p, dir) in profiles.profiles.iter().filter_map(|p| Some((p, paths.game_dir(&p.id)?))) {
                crate::backups::recover(&dir);
                crate::version_change::recover(&dir, &p.mc_version);
            }
        }
        Ok(Self {
            paths,
            client,
            settings: Mutex::new(loaded.settings),
            profiles: Mutex::new(profiles),
            game: Mutex::new(GameRuntime::new()),
            libraries: Mutex::new(()),
            friends: Mutex::new(()),
            playtime: Mutex::new(playtime),
            search_cache: SearchCache::default(),
            lan_cache: LanCache::default(),
            max_ram_mb: max_ram,
        })
    }

    pub fn settings_snapshot(&self) -> Settings {
        lock(&self.settings).clone()
    }

    pub fn save_settings(&self, s: &Settings) -> Result<()> {
        settings::save(&self.paths.settings_file(), s)
    }

    pub fn profiles_snapshot(&self) -> ProfilesState {
        lock(&self.profiles).clone()
    }

    /// Применяет изменение профилей и сохраняет результат.
    pub fn update_profiles<T>(
        &self,
        f: impl FnOnce(&mut ProfilesState) -> crate::error::ApiResult<T>,
    ) -> crate::error::ApiResult<(T, ProfilesState)> {
        let mut g = lock(&self.profiles);
        let mut next = g.clone();
        let out = f(&mut next)?;
        next.save(&self.paths)?;
        *g = next.clone();
        Ok((out, next))
    }

    pub fn update_settings<T>(
        &self,
        f: impl FnOnce(&mut Settings) -> crate::error::ApiResult<T>,
    ) -> crate::error::ApiResult<(T, Settings)> {
        let mut g = lock(&self.settings);
        let mut next = g.clone();
        let out = f(&mut next)?;
        self.save_settings(&next)?;
        *g = next.clone();
        Ok((out, next))
    }

    pub fn active_game_dir(&self) -> std::path::PathBuf {
        std::path::PathBuf::from(lock(&self.profiles).active().game_dir.clone())
    }

    pub fn system_info(&self) -> SystemInfo {
        let shaders = lock(&self.profiles).active().fps_preset == crate::profiles::FpsPreset::Shaders;
        let mut info = system::info(&self.paths, shaders);
        info.max_ram_mb = self.max_ram_mb;
        info
    }
}

#[derive(Serialize, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct Bootstrap {
    pub settings: Settings,
    pub profiles: ProfilesState,
    pub skins: SkinLibrary,
    pub capes: CapeLibrary,
    pub system: SystemInfo,
    pub game: GameState,
    /// Есть ли в этой сборке вход Microsoft (без него кнопки нет).
    pub microsoft_login: bool,
    /// Показывать ли кнопку «Пожертвовать».
    pub support_ready: bool,
}

pub fn bootstrap(state: &AppState) -> crate::error::ApiResult<Bootstrap> {
    let skins = {
        let _g = lock(&state.libraries);
        skins::load(&state.paths, None, now_ms())?.public()
    };
    let capes = {
        let _g = lock(&state.libraries);
        capes::load(&state.paths).public()
    };
    Ok(Bootstrap {
        settings: state.settings_snapshot(),
        profiles: state.profiles_snapshot(),
        skins,
        capes,
        system: state.system_info(),
        game: lock(&state.game).state.clone(),
        microsoft_login: crate::msauth::client_id().is_some(),
        support_ready: crate::support::SUPPORT_READY,
    })
}
