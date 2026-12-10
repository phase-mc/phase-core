//! Команды Tauri. Все возвращают `Result<T, ApiError>`.

use crate::accounts;
use crate::capes::{self, CapeLibrary};
use crate::configs::{self, ConfigInfo};
use crate::content::{self, CatalogKind, CatalogPage, CatalogQuery, ContentKind, InstalledItem};
use crate::core::{self, CoreModStatus};
use crate::crash::{self, CrashInfo};
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::friends::{self, FriendList};
use crate::game::{self, GameState};
use crate::lan::{self, LanStatus};
use crate::launch::QuickPlay;
use crate::paths::Paths;
use crate::mrpack::{self, PackImportResult};
use crate::profiles::{self, FpsPreset, ProfileBase, ProfileLog, ProfileOverview, ProfilesState};
use crate::screenshots::{self, ScreenshotInfo};
use crate::updates::{self, UpdateItem};
use crate::worlds::{self, ContinueItem, ServerInfo, WorldInfo};
use crate::progress::{TauriContentSink, TauriPackSink};
use crate::settings::{self, Settings, SettingsPatch};
use crate::skins::{self, Mascot, SkinLibrary};
use crate::sounds::{self, ProfileSounds, SoundKind};
use crate::state::{self, lock, AppState, Bootstrap};
use crate::system::{self, CacheInfo, SystemInfo};
use crate::util::now_ms;
use serde::Deserialize;
use std::path::PathBuf;
use tauri::{AppHandle, State};
use tauri_plugin_opener::OpenerExt;

type S<'a> = State<'a, AppState>;

fn game_dir_of(state: &AppState, profile_id: &str) -> ApiResult<PathBuf> {
    state.profiles_snapshot().get(profile_id)?;
    state
        .paths
        .game_dir(profile_id)
        .ok_or_else(|| ApiError::invalid_input("Некорректный id профиля"))
}

fn running_profile(state: &AppState) -> Option<String> {
    let g = lock(&state.game);
    (g.state.phase != game::GamePhase::Idle)
        .then(|| g.state.profile_id.clone())
        .flatten()
}

/// Переписывает `skin.json` активного профиля после смены скина или плаща.
fn refresh_skin_json(state: &AppState) {
    let _ = skins::sync_skin_json(&state.paths, &state.active_game_dir());
}

// ---------- старт и настройки ----------

#[tauri::command]
pub async fn app_bootstrap(state: S<'_>) -> ApiResult<Bootstrap> {
    state::bootstrap(&state)
}

#[tauri::command]
pub async fn settings_update(state: S<'_>, patch: SettingsPatch) -> ApiResult<Settings> {
    let max = state.max_ram_mb;
    let ((), s) = state.update_settings(|s| settings::apply_patch(s, patch, max))?;
    Ok(s)
}

#[tauri::command]
pub async fn account_add(state: S<'_>, nick: String) -> ApiResult<Settings> {
    let ((), s) = state.update_settings(|s| accounts::add(s, &nick, now_ms()))?;
    Ok(s)
}

#[tauri::command]
pub async fn account_remove(state: S<'_>, nick: String) -> ApiResult<Settings> {
    let ((), s) = state.update_settings(|s| accounts::remove(s, &nick))?;
    Ok(s)
}

#[tauri::command]
pub async fn account_set_active(state: S<'_>, nick: String) -> ApiResult<Settings> {
    let ((), s) = state.update_settings(|s| accounts::set_active(s, &nick))?;
    Ok(s)
}

// ---------- профили ----------

#[tauri::command]
pub async fn profiles_list(state: S<'_>) -> ApiResult<ProfilesState> {
    Ok(state.profiles_snapshot())
}

#[tauri::command]
pub async fn profile_create(state: S<'_>, name: String, base: Option<ProfileBase>) -> ApiResult<ProfilesState> {
    let paths = state.paths.clone();
    let base = base.unwrap_or_default();
    let (_, s) = state.update_profiles(|p| p.create(&paths, &name, base, now_ms()))?;
    Ok(s)
}

#[tauri::command]
pub async fn profile_rename(state: S<'_>, id: String, name: String) -> ApiResult<ProfilesState> {
    let ((), s) = state.update_profiles(|p| p.rename(&id, &name))?;
    Ok(s)
}

#[tauri::command]
pub async fn profile_duplicate(state: S<'_>, id: String, name: String) -> ApiResult<ProfilesState> {
    let paths = state.paths.clone();
    let (_, s) = state.update_profiles(|p| p.duplicate(&paths, &id, &name, now_ms()))?;
    Ok(s)
}

#[tauri::command]
pub async fn profile_delete(state: S<'_>, id: String) -> ApiResult<ProfilesState> {
    let paths = state.paths.clone();
    let running = running_profile(&state);
    let ((), s) = state.update_profiles(|p| p.delete(&paths, &id, running.as_deref()))?;
    Ok(s)
}

#[tauri::command]
pub async fn profile_set_active(state: S<'_>, id: String) -> ApiResult<ProfilesState> {
    let ((), s) = state.update_profiles(|p| p.set_active(&id))?;
    refresh_skin_json(&state);
    Ok(s)
}

#[tauri::command]
pub async fn profile_set_preset(state: S<'_>, id: String, preset: FpsPreset) -> ApiResult<ProfilesState> {
    let ((), s) = state.update_profiles(|p| p.set_preset(&id, preset))?;
    Ok(s)
}

#[tauri::command]
pub async fn profile_set_companion(state: S<'_>, id: String, enabled: bool) -> ApiResult<ProfilesState> {
    let ((), s) = state.update_profiles(|p| p.set_companion(&id, enabled))?;
    Ok(s)
}

#[tauri::command]
pub async fn profile_set_core(state: S<'_>, id: String, enabled: bool) -> ApiResult<ProfilesState> {
    let ((), s) = state.update_profiles(|p| p.set_core(&id, enabled))?;
    Ok(s)
}

#[tauri::command]
pub async fn profile_set_ram(state: S<'_>, id: String, ram_mb: Option<u32>) -> ApiResult<ProfilesState> {
    let max = state.max_ram_mb;
    let ((), s) = state.update_profiles(|p| p.set_ram(&id, ram_mb, max))?;
    Ok(s)
}

#[tauri::command]
pub async fn profile_overview(state: S<'_>, id: String) -> ApiResult<ProfileOverview> {
    let profile = state.profiles_snapshot().get(&id)?.clone();
    let ram = profiles::effective_ram(&profile, state.settings_snapshot().ram_mb, state.max_ram_mb);
    Ok(profiles::overview(&profile, ram))
}

#[tauri::command]
pub async fn profile_latest_log(state: S<'_>, id: String) -> ApiResult<ProfileLog> {
    let dir = game_dir_of(&state, &id)?;
    tokio::task::spawn_blocking(move || profiles::read_log_tail(&dir))
        .await
        .map_err(|e| ApiError::new(ErrorCode::Unknown, e.to_string()))
}

async fn blocking<T: Send + 'static>(f: impl FnOnce() -> T + Send + 'static) -> ApiResult<T> {
    tokio::task::spawn_blocking(f)
        .await
        .map_err(|e| ApiError::new(ErrorCode::Unknown, e.to_string()))
}

#[tauri::command]
pub async fn profile_worlds(state: S<'_>, profile_id: String) -> ApiResult<Vec<WorldInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || worlds::list_worlds(&dir)).await
}

#[tauri::command]
pub async fn profile_servers(state: S<'_>, profile_id: String) -> ApiResult<Vec<ServerInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || worlds::list_servers(&dir)).await
}

#[tauri::command]
pub async fn continue_list(state: S<'_>, profile_id: String) -> ApiResult<Vec<ContinueItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || worlds::continue_list(&dir)).await
}

#[tauri::command]
pub async fn profile_screenshots(state: S<'_>, profile_id: String, limit: u32) -> ApiResult<Vec<ScreenshotInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || screenshots::list(&profile_id, &dir, limit as usize)).await
}

#[tauri::command]
pub async fn backdrop_screenshots(state: S<'_>, limit: u32) -> ApiResult<Vec<ScreenshotInfo>> {
    let paths = state.paths.clone();
    let ids: Vec<String> = state.profiles_snapshot().profiles.iter().map(|p| p.id.clone()).collect();
    blocking(move || screenshots::list_all(&paths, &ids, limit as usize)).await
}

#[tauri::command]
pub async fn screenshot_image(
    state: S<'_>,
    profile_id: String,
    file: String,
    max_width: Option<u32>,
) -> ApiResult<String> {
    let dir = game_dir_of(&state, &profile_id)?;
    let paths = state.paths.clone();
    blocking(move || screenshots::image_data_url(&paths, &profile_id, &dir, &file, max_width))
        .await?
        .map_err(Into::into)
}

#[tauri::command]
pub async fn profile_crash(state: S<'_>, profile_id: String) -> ApiResult<Option<CrashInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || crash::latest_crash(&profile_id, &dir)).await
}

#[tauri::command]
pub async fn profile_import_mrpack(
    app: AppHandle,
    state: S<'_>,
    path: String,
    name: Option<String>,
) -> ApiResult<PackImportResult> {
    let sink = std::sync::Arc::new(TauriPackSink(app));
    let r = mrpack::import(&state, sink, PathBuf::from(path), name, None, None).await?;
    refresh_skin_json(&state);
    Ok(r)
}

#[derive(Deserialize, Debug, Clone, Copy)]
#[serde(rename_all = "lowercase")]
pub enum OpenTarget {
    Game,
    Mods,
    Resourcepacks,
    Shaderpacks,
    Logs,
    Data,
    /// `<gameDir>/config/phase-core/sounds` с папками `hit` и `kill`.
    Sounds,
    /// `<gameDir>/screenshots` — снимки F2, из них фон «Играть» и обложки профилей.
    Screenshots,
}

pub fn target_dir(paths: &Paths, game_dir: &std::path::Path, target: OpenTarget) -> PathBuf {
    match target {
        OpenTarget::Game => game_dir.to_path_buf(),
        OpenTarget::Mods => game_dir.join("mods"),
        OpenTarget::Resourcepacks => game_dir.join("resourcepacks"),
        OpenTarget::Shaderpacks => game_dir.join("shaderpacks"),
        OpenTarget::Logs => game_dir.join("logs"),
        OpenTarget::Data => paths.root.clone(),
        OpenTarget::Sounds => crate::paths::config_dir(game_dir).join("sounds"),
        OpenTarget::Screenshots => game_dir.join("screenshots"),
    }
}

#[tauri::command]
pub async fn open_folder(
    app: AppHandle,
    state: S<'_>,
    target: OpenTarget,
    profile_id: Option<String>,
) -> ApiResult<()> {
    let game_dir = match profile_id {
        Some(id) => game_dir_of(&state, &id)?,
        None => state.active_game_dir(),
    };
    let dir = match target {
        OpenTarget::Sounds => sounds::ensure_dirs(&game_dir)?,
        _ => target_dir(&state.paths, &game_dir, target),
    };
    std::fs::create_dir_all(&dir)?;
    app.opener()
        .open_path(dir.to_string_lossy().to_string(), None::<&str>)
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Не удалось открыть папку: {e}")))
}

// ---------- контент и каталог ----------

#[tauri::command]
pub async fn content_list(state: S<'_>, profile_id: String, kind: ContentKind) -> ApiResult<Vec<InstalledItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    Ok(content::list_items(&dir, kind))
}

#[tauri::command]
pub async fn content_set_enabled(
    state: S<'_>,
    profile_id: String,
    kind: ContentKind,
    file_name: String,
    enabled: bool,
) -> ApiResult<Vec<InstalledItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    content::set_enabled(&dir, kind, &file_name, enabled)?;
    Ok(content::list_items(&dir, kind))
}

#[tauri::command]
pub async fn content_delete(
    state: S<'_>,
    profile_id: String,
    kind: ContentKind,
    file_name: String,
) -> ApiResult<Vec<InstalledItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    content::delete_item(&dir, kind, &file_name)?;
    Ok(content::list_items(&dir, kind))
}

#[tauri::command]
pub async fn content_updates(state: S<'_>, profile_id: String) -> ApiResult<Vec<UpdateItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    Ok(updates::check(&state.client, &dir).await?)
}

#[tauri::command]
pub async fn content_update(state: S<'_>, profile_id: String, file: String) -> ApiResult<Vec<InstalledItem>> {
    if running_profile(&state).as_deref() == Some(profile_id.as_str()) {
        return Err(ApiError::new(ErrorCode::GameRunning, "Закрой игру перед обновлением модов"));
    }
    let dir = game_dir_of(&state, &profile_id)?;
    updates::apply(&state.client, &state.paths, &dir, &file).await?;
    Ok(content::list_items(&dir, ContentKind::Mod))
}

// ---------- конфиги, друзья, звуки ----------

#[tauri::command]
pub async fn profile_configs(state: S<'_>, profile_id: String) -> ApiResult<Vec<ConfigInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || configs::list(&dir)).await
}

#[tauri::command]
pub async fn config_import_code(state: S<'_>, profile_id: String, code: String) -> ApiResult<Vec<ConfigInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        configs::import_code(&dir, &code, now_ms())?;
        Ok(configs::list(&dir))
    })
    .await?
}

#[tauri::command]
pub async fn config_export_code(state: S<'_>, profile_id: String, id: String) -> ApiResult<String> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || configs::export_code(&dir, &id)).await?
}

#[tauri::command]
pub async fn config_copy(
    state: S<'_>,
    from_profile_id: String,
    id: String,
    to_profile_id: String,
) -> ApiResult<Vec<ConfigInfo>> {
    let from = game_dir_of(&state, &from_profile_id)?;
    let to = game_dir_of(&state, &to_profile_id)?;
    blocking(move || {
        configs::copy(&from, &id, &to)?;
        Ok(configs::list(&to))
    })
    .await?
}

#[tauri::command]
pub async fn config_delete(state: S<'_>, profile_id: String, id: String) -> ApiResult<Vec<ConfigInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        configs::delete(&dir, &id)?;
        Ok(configs::list(&dir))
    })
    .await?
}

#[tauri::command]
pub async fn friends_get(state: S<'_>) -> ApiResult<FriendList> {
    let _g = lock(&state.friends);
    Ok(friends::load(&state.paths))
}

#[tauri::command]
pub async fn friends_add(state: S<'_>, name: String) -> ApiResult<FriendList> {
    let _g = lock(&state.friends);
    friends::add(&state.paths, &name, now_ms())
}

#[tauri::command]
pub async fn friends_remove(state: S<'_>, name: String) -> ApiResult<FriendList> {
    let _g = lock(&state.friends);
    friends::remove(&state.paths, &name, now_ms())
}

#[tauri::command]
pub async fn profile_sounds(state: S<'_>, profile_id: String) -> ApiResult<ProfileSounds> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || sounds::list(&dir)).await
}

#[tauri::command]
pub async fn sound_add(state: S<'_>, profile_id: String, kind: SoundKind, path: String) -> ApiResult<ProfileSounds> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        sounds::add(&dir, kind, &path)?;
        Ok(sounds::list(&dir))
    })
    .await?
}

#[tauri::command]
pub async fn sound_remove(state: S<'_>, profile_id: String, kind: SoundKind, name: String) -> ApiResult<ProfileSounds> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        sounds::remove(&dir, kind, &name)?;
        Ok(sounds::list(&dir))
    })
    .await?
}

#[tauri::command]
pub async fn catalog_search(state: S<'_>, query: CatalogQuery, profile_id: String) -> ApiResult<CatalogPage> {
    let dir = game_dir_of(&state, &profile_id)?;
    let installed = if query.kind == CatalogKind::Modpack {
        let s = state.profiles_snapshot();
        s.profiles
            .iter()
            .filter_map(|p| p.pack.as_ref().and_then(|k| k.project_id.clone()))
            .collect()
    } else {
        content::installed_project_ids(&dir)
    };
    Ok(content::search(&state.client, &state.search_cache, &query, &installed).await?)
}

#[tauri::command]
pub async fn catalog_install_modpack(
    app: AppHandle,
    state: S<'_>,
    project_id: String,
    name: Option<String>,
) -> ApiResult<PackImportResult> {
    let sink = std::sync::Arc::new(TauriPackSink(app));
    let r = mrpack::install_from_catalog(&state, sink, project_id, name).await?;
    refresh_skin_json(&state);
    Ok(r)
}

#[tauri::command]
pub async fn catalog_install(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    project_id: String,
    kind: ContentKind,
) -> ApiResult<Vec<InstalledItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    let sink = TauriContentSink(app);
    content::install(&state.client, &sink, &profile_id, &dir, &project_id, kind).await?;
    Ok(content::list_items(&dir, kind))
}

#[tauri::command]
pub async fn core_status(state: S<'_>, profile_id: String) -> ApiResult<Vec<CoreModStatus>> {
    let profile = state.profiles_snapshot().get(&profile_id)?.clone();
    let dir = game_dir_of(&state, &profile_id)?;
    Ok(core::status(&dir, profile.fps_preset))
}

// ---------- скины ----------

#[tauri::command]
pub async fn skins_list(state: S<'_>) -> ApiResult<SkinLibrary> {
    let _g = lock(&state.libraries);
    Ok(skins::load(&state.paths, None, now_ms())?.public())
}

#[tauri::command]
pub async fn skin_add_nick(state: S<'_>, nick: String) -> ApiResult<SkinLibrary> {
    let nick = nick.trim().to_string();
    if !settings::valid_nick(&nick) {
        return Err(ApiError::new(ErrorCode::InvalidNick, "Ник: 3–16 символов, латиница, цифры и _"));
    }
    let (png, slim) = skins::fetch_mojang(&state.client, &nick).await?;
    let public = {
        let _g = lock(&state.libraries);
        let mut lib = skins::load(&state.paths, None, now_ms())?;
        skins::add_nick(&state.paths, &mut lib, &nick, &png, slim, now_ms())?;
        lib.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn skin_import(state: S<'_>, path: String, slim: bool) -> ApiResult<SkinLibrary> {
    let public = {
        let _g = lock(&state.libraries);
        let mut lib = skins::load(&state.paths, None, now_ms())?;
        skins::import_file(&state.paths, &mut lib, &path, slim, now_ms())?;
        lib.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn skin_set_active(state: S<'_>, id: String) -> ApiResult<SkinLibrary> {
    let public = {
        let _g = lock(&state.libraries);
        let mut lib = skins::load(&state.paths, None, now_ms())?;
        skins::set_active(&state.paths, &mut lib, &id)?;
        lib.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn skin_set_model(state: S<'_>, id: String, slim: bool) -> ApiResult<SkinLibrary> {
    let public = {
        let _g = lock(&state.libraries);
        let mut lib = skins::load(&state.paths, None, now_ms())?;
        skins::set_model(&state.paths, &mut lib, &id, slim)?;
        lib.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn skin_set_mascot(state: S<'_>, mascot: Mascot) -> ApiResult<SkinLibrary> {
    let public = {
        let _g = lock(&state.libraries);
        let mut lib = skins::load(&state.paths, None, now_ms())?;
        skins::set_mascot(&state.paths, &mut lib, mascot)?;
        lib.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn skin_rename(state: S<'_>, id: String, name: String) -> ApiResult<SkinLibrary> {
    let _g = lock(&state.libraries);
    let mut lib = skins::load(&state.paths, None, now_ms())?;
    skins::rename(&state.paths, &mut lib, &id, &name)?;
    Ok(lib.public())
}

#[tauri::command]
pub async fn skin_delete(state: S<'_>, id: String) -> ApiResult<SkinLibrary> {
    let public = {
        let _g = lock(&state.libraries);
        let mut lib = skins::load(&state.paths, None, now_ms())?;
        skins::delete(&state.paths, &mut lib, &id)?;
        lib.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn skin_texture(state: S<'_>, id: String) -> ApiResult<String> {
    let _g = lock(&state.libraries);
    let lib = skins::load(&state.paths, None, now_ms())?;
    skins::texture(&state.paths, &lib, &id)
}

// ---------- плащи ----------

#[tauri::command]
pub async fn capes_list(state: S<'_>) -> ApiResult<CapeLibrary> {
    let _g = lock(&state.libraries);
    Ok(capes::load(&state.paths).public())
}

#[tauri::command]
pub async fn cape_import(state: S<'_>, path: String) -> ApiResult<CapeLibrary> {
    let public = {
        let _g = lock(&state.libraries);
        let mut caps = capes::load(&state.paths);
        capes::import(&state.paths, &mut caps, &path, now_ms())?;
        caps.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn cape_set_active(state: S<'_>, id: Option<String>) -> ApiResult<CapeLibrary> {
    let public = {
        let _g = lock(&state.libraries);
        let mut caps = capes::load(&state.paths);
        capes::set_active(&state.paths, &mut caps, id.as_deref())?;
        caps.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn cape_delete(state: S<'_>, id: String) -> ApiResult<CapeLibrary> {
    let public = {
        let _g = lock(&state.libraries);
        let mut caps = capes::load(&state.paths);
        capes::delete(&state.paths, &mut caps, &id)?;
        caps.public()
    };
    refresh_skin_json(&state);
    Ok(public)
}

#[tauri::command]
pub async fn cape_texture(state: S<'_>, id: String) -> ApiResult<String> {
    let _g = lock(&state.libraries);
    let caps = capes::load(&state.paths);
    capes::texture(&state.paths, &caps, &id)
}

// ---------- система ----------

#[tauri::command]
pub async fn system_info(state: S<'_>) -> ApiResult<SystemInfo> {
    Ok(state.system_info())
}

#[tauri::command]
pub async fn cache_info(state: S<'_>) -> ApiResult<CacheInfo> {
    Ok(system::cache_info(&state.paths))
}

#[tauri::command]
pub async fn cache_clear(state: S<'_>) -> ApiResult<CacheInfo> {
    state.search_cache.clear();
    Ok(system::cache_clear(&state.paths)?)
}

// ---------- игра ----------

#[tauri::command]
pub async fn game_play(app: AppHandle, profile_id: String, quick: Option<QuickPlay>) -> ApiResult<()> {
    game::play(app, profile_id, quick).await
}

#[tauri::command]
pub async fn game_stop(app: AppHandle) -> ApiResult<()> {
    game::stop(&app)
}

#[tauri::command]
pub async fn game_state(state: S<'_>) -> ApiResult<GameState> {
    Ok(lock(&state.game).state.clone())
}

#[tauri::command]
pub async fn game_logs(state: S<'_>) -> ApiResult<Vec<String>> {
    Ok(lock(&state.game).logs.lines())
}

// ---------- Phase LAN ----------

async fn local_lan() -> lan::LocalLan {
    tokio::task::spawn_blocking(lan::local_status).await.unwrap_or_default()
}

#[tauri::command]
pub async fn lan_status(state: S<'_>) -> ApiResult<LanStatus> {
    let lookup = lan::companion_lookup(&state.client, &state.lan_cache).await;
    Ok(lan::make_status(local_lan().await, lookup.status))
}

#[tauri::command]
pub async fn lan_launch(state: S<'_>) -> ApiResult<LanStatus> {
    let mut local = local_lan().await;
    let Some(exe) = local.exe_path.clone() else {
        return Err(ApiError::not_found("Phase LAN не установлен"));
    };
    if !local.running {
        lan::launch(&exe)?;
        local.running = true;
    }
    let lookup = lan::companion_lookup(&state.client, &state.lan_cache).await;
    Ok(lan::make_status(local, lookup.status))
}

#[tauri::command]
pub async fn lan_open_site(app: AppHandle) -> ApiResult<()> {
    app.opener()
        .open_url(lan::SITE_URL, None::<&str>)
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Не удалось открыть сайт: {e}")))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn open_targets_map_to_folders() {
        let paths = Paths::new(PathBuf::from("/data"));
        let game = PathBuf::from("/data/game");
        assert_eq!(target_dir(&paths, &game, OpenTarget::Mods), PathBuf::from("/data/game/mods"));
        assert_eq!(target_dir(&paths, &game, OpenTarget::Shaderpacks), PathBuf::from("/data/game/shaderpacks"));
        assert_eq!(target_dir(&paths, &game, OpenTarget::Logs), PathBuf::from("/data/game/logs"));
        assert_eq!(target_dir(&paths, &game, OpenTarget::Data), PathBuf::from("/data"));
        assert_eq!(
            target_dir(&paths, &game, OpenTarget::Sounds),
            PathBuf::from("/data/game/config/phase-core/sounds")
        );
        assert_eq!(target_dir(&paths, &game, OpenTarget::Screenshots), PathBuf::from("/data/game/screenshots"));
        assert!(matches!(serde_json::from_str::<OpenTarget>("\"sounds\""), Ok(OpenTarget::Sounds)));
        assert!(matches!(serde_json::from_str::<OpenTarget>("\"screenshots\""), Ok(OpenTarget::Screenshots)));
        assert!(matches!(serde_json::from_str::<SoundKind>("\"kill\""), Ok(SoundKind::Kill)));
        assert!(serde_json::from_str::<SoundKind>("\"../hit\"").is_err());
        let t: OpenTarget = serde_json::from_str("\"resourcepacks\"").unwrap();
        assert!(matches!(t, OpenTarget::Resourcepacks));
        assert!(serde_json::from_str::<OpenTarget>("\"../etc\"").is_err());
    }
}
