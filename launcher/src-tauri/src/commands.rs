//! Команды Tauri. Все возвращают `Result<T, ApiError>`.

use crate::accounts;
use crate::bring::{self, BringResult, BringSource};
use crate::dropin::{self, DropItem, DropResult};
use crate::backups::{self, BackupKind, BackupProgress, WorldBackup};
use crate::capes::{self, CapeLibrary};
use crate::configs::{self, ConfigInfo};
use crate::content::{self, CatalogKind, CatalogPage, CatalogQuery, ContentKind, InstalledItem};
use crate::core::{self, CoreModStatus};
use crate::crash::{self, CrashInfo};
use crate::error::{ApiError, ApiResult, ErrorCode};
use crate::friends::{self, FriendList};
use crate::game::{self, GameState, PlayResult};
use crate::lan::{self, LanStatus};
use crate::lan_session::{self, LanSession};
use crate::launch::QuickPlay;
use crate::license;
use crate::mod_groups::{self, ModGroup, ModGroupToggle};
use crate::modcheck::{self, ModProblem};
use crate::project_page::{self, ProjectPage};
use crate::paths::Paths;
use crate::playtime::Playtime;
use crate::mrpack::{self, PackImportResult};
use crate::server_ping;
use crate::servers;
use crate::profiles::{self, FpsPreset, ProfileBase, ProfileLog, ProfileOverview, ProfilesState};
use crate::clips::{self, ClipInfo};
use crate::screenshots::{self, ScreenshotInfo};
use crate::updates::{self, UpdateItem};
use crate::worlds::{self, ContinueItem, ServerInfo, WorldInfo};
use crate::worlds_edit;
use crate::progress::{TauriContentSink, TauriPackSink, TauriReporter};
use crate::culprit::{self, CulpritSearch};
use crate::pack_export::{self, ExportOptions, PackExportResult};
use crate::selfupdate::{self, LauncherUpdate};
use crate::settings::{self, Settings, SettingsPatch};
use crate::shortcut::{self, IntentSlot, LaunchIntent, ShortcutResult};
use crate::skins::{self, Mascot, SkinLibrary};
use crate::sounds::{self, ProfileSounds, SoundKind};
use crate::msauth::{self, Endpoints, LoginStep};
use crate::old_progress::{self, ProgressResult};
use crate::state::{self, lock, AppState, Bootstrap};
use crate::support;
use crate::system::{self, CacheInfo, SystemInfo};
use crate::util::now_ms;
use crate::mc::DEFAULT_MC_VERSION;
use crate::version_change::{self, VersionChange, VersionChangeResult, VersionProgress};
use crate::versions::{self, GameVersion};
use serde::Deserialize;
use std::path::{Path, PathBuf};
use tauri::{AppHandle, Emitter, Manager, State};
use tauri_plugin_opener::OpenerExt;

type S<'a> = State<'a, AppState>;

pub fn game_dir_of(state: &AppState, profile_id: &str) -> ApiResult<PathBuf> {
    state.profiles_snapshot().get(profile_id)?;
    state
        .paths
        .game_dir(profile_id)
        .ok_or_else(|| ApiError::invalid_input("Некорректный id профиля"))
}

fn mc_of(state: &AppState, profile_id: &str) -> ApiResult<String> {
    Ok(state.profiles_snapshot().get(profile_id)?.mc_version.clone())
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
pub async fn launcher_update_check(state: S<'_>) -> ApiResult<Option<LauncherUpdate>> {
    selfupdate::check(&state.client).await
}

/// Скачивает, проверяет подпись, запускает установщик и закрывает лаунчер.
#[tauri::command]
pub async fn launcher_update_install(app: AppHandle, state: S<'_>, version: String) -> ApiResult<()> {
    let idle = || {
        if lock(&state.game).state.phase == game::GamePhase::Idle {
            Ok(())
        } else {
            Err(ApiError::new(ErrorCode::GameRunning, "Сначала закройте игру"))
        }
    };
    idle()?;
    let shown = std::sync::atomic::AtomicU64::new(u64::MAX);
    let progress = |got: u64, total: Option<u64>| {
        let percent = total.map_or(0, |t| got * 100 / t.max(1));
        if shown.swap(percent, std::sync::atomic::Ordering::Relaxed) != percent {
            let _ = app.emit(selfupdate::EVENT, percent);
        }
    };
    let installer = selfupdate::fetch(&state.client, &state.paths, &version, &progress).await?;
    // Пока качали, могли запустить игру или копирование мира: установщик закрыл бы лаунчер посередине.
    let _op = backups::begin()?;
    idle()?;
    selfupdate::launch(&installer)?;
    app.exit(0);
    Ok(())
}

#[tauri::command]
pub async fn launcher_update_page(app: AppHandle, version: String) -> ApiResult<()> {
    app.opener()
        .open_url(selfupdate::page_url(&version), None::<&str>)
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Не удалось открыть браузер: {e}")))
}

/// Выход из аккаунта.
#[tauri::command]
pub async fn account_remove(state: S<'_>, uuid: String) -> ApiResult<Settings> {
    license::sign_out(&state, &uuid)
}

/// Вход Microsoft в браузере игрока; отвечает, когда вход завершён, отменён или прошло 5 минут.
#[tauri::command]
pub async fn account_ms_login(app: AppHandle, state: S<'_>) -> ApiResult<Settings> {
    let id = msauth::client_id().ok_or_else(msauth::no_client_id)?;
    let on = |step: LoginStep| {
        let _ = app.emit(msauth::STEP_EVENT, &step);
        if let Some(url) = &step.url {
            // Браузер не открылся — адрес уже у интерфейса, и вход ещё можно закончить.
            let _ = app.opener().open_url(url, None::<&str>);
        }
    };
    license::sign_in(&state, &Endpoints::default(), id, now_ms(), &on).await
}

/// Тихая проверка активного аккаунта сразу после старта.
#[tauri::command]
pub async fn account_refresh(state: S<'_>) -> ApiResult<Settings> {
    Ok(license::refresh(&state, &Endpoints::default(), msauth::client_id(), now_ms()).await)
}

/// Копирует прогресс прежнего ника в активный аккаунт во всех мирах профиля.
#[tauri::command]
pub async fn account_bring_progress(app: AppHandle, state: S<'_>, old_uuid: String, profile_id: String) -> ApiResult<ProgressResult> {
    let new_uuid = accounts::heir(&state.settings_snapshot(), &old_uuid)?;
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        let mut shown = (String::new(), u64::MAX);
        old_progress::bring(&dir, &old_uuid, &new_uuid, now_ms(), &mut |world, current, total| {
            let now = (world.to_string(), current * 100 / total.max(1));
            if now != shown {
                shown = now;
                let ev = BackupProgress { profile_id: profile_id.clone(), world: world.to_string(), current, total };
                let _ = app.emit(backups::BACKUP_EVENT, ev);
            }
        })
    })
    .await?
}

#[tauri::command]
pub async fn old_nick_forget(state: S<'_>, uuid: String) -> ApiResult<Settings> {
    accounts::check_uuid(&uuid)?;
    let ((), s) = state.update_settings(|s| {
        s.old_nicks.retain(|o| o.uuid != uuid);
        Ok(())
    })?;
    Ok(s)
}

#[tauri::command]
pub async fn account_ms_cancel() -> ApiResult<()> {
    msauth::cancel();
    Ok(())
}

#[tauri::command]
pub async fn account_set_active(state: S<'_>, uuid: String) -> ApiResult<Settings> {
    accounts::check_uuid(&uuid)?;
    let ((), s) = state.update_settings(|s| accounts::set_active(s, &uuid))?;
    Ok(s)
}

// ---------- профили ----------

#[tauri::command]
pub async fn profiles_list(state: S<'_>) -> ApiResult<ProfilesState> {
    Ok(state.profiles_snapshot())
}

/// Релизы с Fabric от 1.16.5, новые сверху.
#[tauri::command]
pub async fn list_game_versions(state: S<'_>) -> ApiResult<Vec<GameVersion>> {
    let list = versions::releases(&state.client, &state.paths).await;
    blocking(move || versions::describe(list, core::local_mod_support())).await
}

#[tauri::command]
pub async fn profile_create(
    state: S<'_>,
    name: String,
    base: Option<ProfileBase>,
    mc_version: Option<String>,
) -> ApiResult<ProfilesState> {
    let paths = state.paths.clone();
    let base = base.unwrap_or_default();
    let mc = mc_version.unwrap_or_else(|| DEFAULT_MC_VERSION.to_string());
    versions::ensure_supported(&state.client, &paths, &mc).await?;
    let (_, s) = state.update_profiles(|p| p.create(&paths, &name, base, &mc, now_ms()))?;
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
    // Идущая копия или откат воссоздали бы папку удалённого профиля.
    let _op = backups::begin()?;
    let running = running_profile(&state);
    let ((), s) = state.update_profiles(|p| p.delete(&paths, &id, running.as_deref()))?;
    lock(&state.playtime).forget(&paths, &id);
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
pub async fn playtime_get(state: S<'_>) -> ApiResult<Playtime> {
    Ok(lock(&state.playtime).view())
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

/// Замок копий и проверка, что профиль не в игре. Порядок важен: запуск меняет фазу под этим же замком.
fn backup_op(app: &AppHandle, profile_id: &str) -> ApiResult<backups::Operation> {
    let op = backups::begin()?;
    not_running(&app.state::<AppState>(), profile_id)?;
    Ok(op)
}

fn not_running(state: &AppState, profile_id: &str) -> ApiResult<()> {
    if running_profile(state).as_deref() == Some(profile_id) {
        return Err(ApiError::new(ErrorCode::GameRunning, "Сначала закройте игру"));
    }
    Ok(())
}

/// События `backup://progress`, не чаще одного на процент.
fn backup_progress(app: AppHandle, profile_id: String, world: String) -> impl FnMut(u64, u64) {
    let mut shown = u64::MAX;
    move |current, total| {
        let percent = current * 100 / total.max(1);
        if percent != shown {
            shown = percent;
            let ev = BackupProgress { profile_id: profile_id.clone(), world: world.clone(), current, total };
            let _ = app.emit(backups::BACKUP_EVENT, ev);
        }
    }
}

#[tauri::command]
pub async fn world_backups(state: S<'_>, profile_id: String) -> ApiResult<Vec<WorldBackup>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        if let Ok(_op) = backups::begin() {
            backups::recover(&dir);
        }
        backups::list(&dir)
    })
    .await
}

#[tauri::command]
pub async fn world_backup_create(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    world: String,
) -> ApiResult<Vec<WorldBackup>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        let mut progress = backup_progress(app, profile_id, world.clone());
        backups::create(&dir, &world, BackupKind::Manual, now_ms(), &mut progress)?;
        Ok(backups::list(&dir))
    })
    .await?
}

#[tauri::command]
pub async fn world_backup_restore(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    world: String,
    id: String,
) -> ApiResult<Vec<WorldBackup>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        let mut progress = backup_progress(app, profile_id, world.clone());
        backups::restore(&dir, &world, &id, now_ms(), &mut progress)?;
        Ok(backups::list(&dir))
    })
    .await?
}

#[tauri::command]
pub async fn world_backup_delete(
    state: S<'_>,
    profile_id: String,
    world: String,
    id: String,
) -> ApiResult<Vec<WorldBackup>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backups::begin()?;
        backups::delete(&dir, &world, &id)?;
        Ok(backups::list(&dir))
    })
    .await?
}

// ---------- перенос из других установок ----------

/// Копия мира в профиль `to`, можно в тот же. Ответ — папка копии.
#[tauri::command]
pub async fn world_copy(app: AppHandle, state: S<'_>, profile_id: String, world: String, to: String) -> ApiResult<String> {
    let (from, target) = (game_dir_of(&state, &profile_id)?, game_dir_of(&state, &to)?);
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        not_running(&app.state::<AppState>(), &to)?;
        let mut progress = backup_progress(app, profile_id, world.clone());
        worlds_edit::copy(&from, &world, &target, &mut progress)
    })
    .await?
}

#[tauri::command]
pub async fn world_rename(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    world: String,
    name: String,
) -> ApiResult<Vec<WorldInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        worlds_edit::rename(&dir, &world, &name)?;
        Ok(worlds::list_worlds(&dir))
    })
    .await?
}

#[tauri::command]
pub async fn world_export(app: AppHandle, state: S<'_>, profile_id: String, world: String, path: String) -> ApiResult<()> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        let mut progress = backup_progress(app, profile_id, world.clone());
        worlds_edit::export(&dir, &world, Path::new(&path), &mut progress)
    })
    .await?
}

#[tauri::command]
pub async fn world_delete(app: AppHandle, state: S<'_>, profile_id: String, world: String) -> ApiResult<Vec<WorldInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        worlds_edit::delete(&dir, &world, crate::shell::recycle)?;
        Ok(worlds::list_worlds(&dir))
    })
    .await?
}

#[tauri::command]
pub async fn bring_sources(state: S<'_>, profile_id: String, folder: Option<String>) -> ApiResult<Vec<BringSource>> {
    let mc = mc_of(&state, &profile_id)?;
    blocking(move || bring::sources(&bring::Roots::system(), folder.as_deref(), &mc)).await?
}

#[tauri::command]
pub async fn bring_copy(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    source: String,
    worlds: Vec<String>,
    servers: bool,
) -> ApiResult<BringResult> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        let reporter = TauriReporter { app: app.clone(), profile_id };
        bring::copy(&bring::Roots::system(), &source, &dir, &worlds, servers, &reporter)
    })
    .await?
}

// ---------- файлы, брошенные на окно ----------

#[tauri::command]
pub async fn drop_inspect(state: S<'_>, profile_id: String, paths: Vec<String>) -> ApiResult<Vec<DropItem>> {
    let mc = mc_of(&state, &profile_id)?;
    blocking(move || dropin::inspect(&paths, &mc)).await?
}

#[tauri::command]
pub async fn drop_install(app: AppHandle, state: S<'_>, profile_id: String, paths: Vec<String>) -> ApiResult<DropResult> {
    let dir = game_dir_of(&state, &profile_id)?;
    let backup = state.settings_snapshot().backup_worlds;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        // Новая версия мода может изменить мир: как и при обновлении, без копии не заменяем.
        dropin::install(&dir, &paths, &mut || !backup || backup_outdated(&app, &profile_id, &dir).is_ok())
    })
    .await?
}

#[tauri::command]
pub async fn profile_servers(state: S<'_>, profile_id: String) -> ApiResult<Vec<ServerInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    let direct = versions::has_quick_play(&state.profiles_snapshot().get(&profile_id)?.mc_version);
    let mut servers = blocking(move || worlds::list_servers(&dir)).await?;
    servers.iter_mut().for_each(|s| s.quick_play &= direct);
    Ok(servers)
}

/// Правит `servers.dat` профиля и отдаёт новый список. Пока профиль в игре, файл пишет она.
async fn edit_servers(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    change: impl FnOnce(&Path) -> ApiResult<()> + Send + 'static,
) -> ApiResult<Vec<ServerInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    let id = profile_id.clone();
    blocking(move || -> ApiResult<()> {
        let _op = backup_op(&app, &id)?;
        change(&dir)
    })
    .await??;
    profile_servers(state, profile_id).await
}

#[tauri::command]
pub async fn server_add(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    name: String,
    address: String,
) -> ApiResult<Vec<ServerInfo>> {
    edit_servers(app, state, profile_id, move |dir| servers::add(dir, &name, &address)).await
}

#[tauri::command]
pub async fn server_update(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    index: usize,
    was: String,
    name: String,
    address: String,
) -> ApiResult<Vec<ServerInfo>> {
    edit_servers(app, state, profile_id, move |dir| servers::update(dir, index, &was, &name, &address)).await
}

#[tauri::command]
pub async fn server_remove(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    index: usize,
    was: String,
) -> ApiResult<Vec<ServerInfo>> {
    edit_servers(app, state, profile_id, move |dir| servers::remove(dir, index, &was)).await
}

#[tauri::command]
pub async fn server_move(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    index: usize,
    was: String,
    to: usize,
) -> ApiResult<Vec<ServerInfo>> {
    edit_servers(app, state, profile_id, move |dir| servers::reorder(dir, index, &was, to)).await
}

/// Статус сервера из списка игрока. Чужие адреса не опрашиваются: только те, что есть в `servers.dat` профиля.
#[tauri::command]
pub async fn server_status(state: S<'_>, profile_id: String, address: String) -> ApiResult<server_ping::ServerStatus> {
    let dir = game_dir_of(&state, &profile_id)?;
    let known = blocking(move || worlds::list_servers(&dir)).await?;
    if !known.iter().any(|s| s.address == address) {
        return Err(ApiError::not_found("Сервер не найден"));
    }
    Ok(server_ping::status(&address).await)
}

#[tauri::command]
pub async fn continue_list(state: S<'_>, profile_id: String) -> ApiResult<Vec<ContinueItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    let direct = versions::has_quick_play(&state.profiles_snapshot().get(&profile_id)?.mc_version);
    let mut items = blocking(move || worlds::continue_list(&dir)).await?;
    items.iter_mut().for_each(|i| i.quick_play &= direct);
    Ok(items)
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
pub async fn screenshot_delete(state: S<'_>, profile_id: String, file: String) -> ApiResult<()> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || screenshots::delete(&dir, &file, crate::shell::recycle)).await?
}

#[tauri::command]
pub async fn screenshot_reveal(state: S<'_>, profile_id: String, file: String) -> ApiResult<()> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || reveal(screenshots::file_path(&dir, &file)?)).await?
}

#[tauri::command]
pub async fn profile_clips(state: S<'_>, profile_id: String, limit: u32) -> ApiResult<Vec<ClipInfo>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || clips::list(&profile_id, &dir, limit as usize)).await
}

#[tauri::command]
pub async fn clip_delete(state: S<'_>, profile_id: String, file: String) -> ApiResult<()> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || clips::delete(&dir, &file, crate::shell::recycle)).await?
}

#[tauri::command]
pub async fn clip_reveal(state: S<'_>, profile_id: String, file: String) -> ApiResult<()> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || reveal(clips::file_path(&dir, &file)?)).await?
}

/// Вертикальная копия клипа. Само видео идёт телом запроса, профиль и файл — заголовками (`encodeURIComponent`).
#[tauri::command]
pub async fn clip_save_vertical(state: S<'_>, request: tauri::ipc::Request<'_>) -> ApiResult<String> {
    let header = |name: &str| {
        let value = request.headers().get(name).and_then(|v| v.to_str().ok()).unwrap_or_default();
        percent_encoding::percent_decode_str(value).decode_utf8().map(|v| v.to_string()).unwrap_or_default()
    };
    let (profile_id, file) = (header("x-profile"), header("x-file"));
    let tauri::ipc::InvokeBody::Raw(data) = request.body() else {
        return Err(ApiError::invalid_input("Нет видео"));
    };
    let (dir, data) = (game_dir_of(&state, &profile_id)?, data.clone());
    blocking(move || clips::save_vertical(&dir, &file, &data)).await?
}

/// Проводник с выделенным файлом.
fn reveal(path: PathBuf) -> ApiResult<()> {
    tauri_plugin_opener::reveal_item_in_dir(path)
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Проводник не открылся: {e}")))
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

/// Моды, с которыми игра не откроется. `refused` — запуск уже отказал: показываем всё, что он нашёл бы снова.
#[tauri::command]
pub async fn mods_check(state: S<'_>, profile_id: String, refused: bool) -> ApiResult<Vec<ModProblem>> {
    let profile = state.profiles_snapshot().get(&profile_id)?.clone();
    let dir = game_dir_of(&state, &profile_id)?;
    let env = modcheck::remembered(&profile_id, &profile.mc_version).unwrap_or_else(|| modcheck::Env {
        mc: profile.mc_version.clone(),
        loader: profile.pinned_loader().map(String::from),
        java: None,
    });
    blocking(move || if refused { modcheck::check(&dir, &env) } else { modcheck::check_idle(&dir, &env, profile.core) }).await
}

/// Ставит с Modrinth мод, на id которого указала проверка; `replace` — файл не той версии, его выключаем.
#[tauri::command]
pub async fn mods_install_need(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    need: String,
    wants: Vec<String>,
    replace: Option<String>,
) -> ApiResult<Vec<InstalledItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    let mc = mc_of(&state, &profile_id)?;
    not_running(&state, &profile_id)?;
    let (project, version) = modcheck::find_project(&state.client, &need, &wants, &mc).await?;
    not_running(&state, &profile_id)?;
    let file =
        content::install(&state.client, &TauriContentSink(app), &profile_id, &dir, &project, ContentKind::Mod, &mc, Some(&version)).await?;
    modcheck::settle(&dir, &file, replace.as_deref())?;
    Ok(content::list_items(&dir, ContentKind::Mod))
}

#[tauri::command]
pub async fn culprit_state(state: S<'_>, profile_id: String) -> ApiResult<Option<CulpritSearch>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || culprit::current(&dir)).await?
}

/// Меняет моды профиля под тем же замком, что запуск и копии миров.
async fn culprit_op<T: Send + 'static>(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    f: impl FnOnce(&std::path::Path) -> ApiResult<T> + Send + 'static,
) -> ApiResult<T> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || {
        let _op = backup_op(&app, &profile_id)?;
        f(&dir)
    })
    .await?
}

#[tauri::command]
pub async fn culprit_start(app: AppHandle, state: S<'_>, profile_id: String) -> ApiResult<CulpritSearch> {
    culprit_op(app, state, profile_id, culprit::start).await
}

#[tauri::command]
pub async fn culprit_answer(app: AppHandle, state: S<'_>, profile_id: String, broken: bool) -> ApiResult<CulpritSearch> {
    culprit_op(app, state, profile_id, move |d| culprit::answer(d, broken)).await
}

#[tauri::command]
pub async fn culprit_finish(app: AppHandle, state: S<'_>, profile_id: String, keep_off: bool) -> ApiResult<()> {
    culprit_op(app, state, profile_id, move |d| culprit::finish(d, keep_off)).await
}

/// Сохраняет профиль файлом `.mrpack`, который откроет любой лаунчер с поддержкой Modrinth.
#[tauri::command]
pub async fn profile_export_mrpack(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    path: String,
    name: String,
    version: String,
    configs: bool,
) -> ApiResult<PackExportResult> {
    let dir = game_dir_of(&state, &profile_id)?;
    let (target, name, version) = pack_export::check_options(&path, &name, &version)?;
    let runtime = tokio::runtime::Handle::current();
    // Замок держим до конца: смена версии или копия миров не должны менять файлы под экспортом.
    blocking(move || -> ApiResult<PackExportResult> {
        let state = app.state::<AppState>();
        let _op = backup_op(&app, &profile_id)?;
        culprit::ensure_idle(&dir)?;
        let profile = state.profiles_snapshot().get(&profile_id)?.clone();
        runtime.block_on(async {
            let loader = match profile.loader_version {
                Some(v) => v,
                None => crate::mc::latest_loader(&state.client, &profile.mc_version).await?,
            };
            let options = ExportOptions { target, name, version, mc: profile.mc_version, loader, configs };
            Ok(pack_export::export(&state.client, dir, options).await?)
        })
    })
    .await?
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
    /// `<gameDir>/clips` — видео модуля «Клипы».
    Clips,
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
        OpenTarget::Clips => game_dir.join("clips"),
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
pub async fn content_set_pinned(
    state: S<'_>,
    profile_id: String,
    file_name: String,
    pinned: bool,
) -> ApiResult<Vec<InstalledItem>> {
    not_running(&state, &profile_id)?;
    let dir = game_dir_of(&state, &profile_id)?;
    content::set_pinned(&dir, &file_name, pinned)?;
    Ok(content::list_items(&dir, ContentKind::Mod))
}

#[tauri::command]
pub async fn mod_groups(state: S<'_>, profile_id: String) -> ApiResult<Vec<ModGroup>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || mod_groups::list(&dir)).await?
}

#[tauri::command]
pub async fn mod_group_save(
    state: S<'_>,
    profile_id: String,
    id: Option<String>,
    name: String,
    files: Vec<String>,
) -> ApiResult<Vec<ModGroup>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || mod_groups::save(&dir, id.as_deref(), &name, &files)).await?
}

#[tauri::command]
pub async fn mod_group_delete(state: S<'_>, profile_id: String, id: String) -> ApiResult<Vec<ModGroup>> {
    let dir = game_dir_of(&state, &profile_id)?;
    blocking(move || mod_groups::delete(&dir, &id)).await?
}

/// Переименовывает файлы, поэтому под тем же замком, что запуск и копии миров.
#[tauri::command]
pub async fn mod_group_set_enabled(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    id: String,
    enabled: bool,
) -> ApiResult<ModGroupToggle> {
    culprit_op(app, state, profile_id, move |d| mod_groups::set_enabled(d, &id, enabled)).await
}

#[tauri::command]
pub async fn content_updates(state: S<'_>, profile_id: String) -> ApiResult<Vec<UpdateItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    let mc = mc_of(&state, &profile_id)?;
    Ok(updates::check(&state.client, &dir, &mc).await?)
}

/// Автоматические копии изменившихся миров; вызывать под замком копий.
fn backup_outdated(app: &AppHandle, profile_id: &str, dir: &Path) -> ApiResult<()> {
    for world in backups::outdated(dir) {
        let mut progress = backup_progress(app.clone(), profile_id.to_string(), world.clone());
        backups::create(dir, &world, BackupKind::Auto, now_ms(), &mut progress)?;
    }
    Ok(())
}

/// Профиль и новая версия игры годятся для смены.
async fn change_target(state: &AppState, id: &str, mc: &str) -> ApiResult<PathBuf> {
    let dir = game_dir_of(state, id)?;
    if mc_of(state, id)? == mc {
        return Err(ApiError::invalid_input("Профиль уже на этой версии"));
    }
    culprit::ensure_idle(&dir)?;
    versions::ensure_supported(&state.client, &state.paths, mc).await?;
    Ok(dir)
}

#[tauri::command]
pub async fn profile_version_check(state: S<'_>, id: String, mc_version: String) -> ApiResult<VersionChange> {
    let dir = change_target(&state, &id, &mc_version).await?;
    let steps = version_change::check(&state.client, &dir, &mc_version).await?;
    Ok(VersionChange { mods: steps.into_iter().map(|s| s.item).collect(), unpinned: version_change::pinned_names(&dir) })
}

#[tauri::command]
pub async fn profile_set_version(app: AppHandle, state: S<'_>, id: String, mc_version: String) -> ApiResult<VersionChangeResult> {
    let dir = change_target(&state, &id, &mc_version).await?;
    let runtime = tokio::runtime::Handle::current();
    // Замок копий не переносится между потоками, поэтому вся смена идёт в одном блокирующем.
    blocking(move || -> ApiResult<VersionChangeResult> {
        let state = app.state::<AppState>();
        let _op = backup_op(&app, &id)?;
        // При старте лаунчера замок мог быть занят, и прошлая оборванная смена ещё не отменена.
        version_change::recover(&dir, &mc_of(&state, &id)?);
        culprit::ensure_idle(&dir)?;
        if state.settings_snapshot().backup_worlds {
            backup_outdated(&app, &id, &dir)?;
        }
        let progress = |current, total| {
            let ev = VersionProgress { profile_id: id.clone(), current, total };
            let _ = app.emit(version_change::VERSION_EVENT, ev);
        };
        let ready = runtime.block_on(version_change::prepare(&state.client, &dir, &mc_version, &progress))?;
        let unpinned = version_change::pinned_names(&dir);
        let (profiles, updated, disabled) = version_change::apply(&dir, ready, || {
            let ((), profiles) = state.update_profiles(|p| p.set_mc_version(&id, &mc_version))?;
            Ok(profiles)
        })?;
        Ok(VersionChangeResult { profiles, updated, disabled, unpinned })
    })
    .await?
}

#[tauri::command]
pub async fn content_update(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    file: String,
) -> ApiResult<Vec<InstalledItem>> {
    if running_profile(&state).as_deref() == Some(profile_id.as_str()) {
        return Err(ApiError::new(ErrorCode::GameRunning, "Закрой игру перед обновлением модов"));
    }
    let dir = game_dir_of(&state, &profile_id)?;
    let mc = mc_of(&state, &profile_id)?;
    updates::ensure_unpinned(&dir, &file)?;
    if state.settings_snapshot().backup_worlds {
        // Новая версия мода может изменить мир. Без копии не обновляем.
        let dir = dir.clone();
        blocking(move || -> ApiResult<()> {
            let _op = backup_op(&app, &profile_id)?;
            backup_outdated(&app, &profile_id, &dir)
        })
        .await??;
    }
    updates::apply(&state.client, &state.paths, &dir, &file, &mc).await?;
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

/// Версия из запроса (проверенная), иначе версия профиля, иначе активного.
async fn catalog_version(state: &AppState, profile_id: Option<&str>, mc: Option<String>) -> ApiResult<String> {
    match (mc, profile_id) {
        (Some(mc), _) => {
            versions::ensure_supported(&state.client, &state.paths, &mc).await?;
            Ok(mc)
        }
        (None, Some(id)) => mc_of(state, id),
        (None, None) => Ok(state.profiles_snapshot().active().mc_version.clone()),
    }
}

#[tauri::command]
pub async fn catalog_search(
    state: S<'_>,
    query: CatalogQuery,
    profile_id: Option<String>,
    mc_version: Option<String>,
) -> ApiResult<CatalogPage> {
    let mc = catalog_version(&state, profile_id.as_deref(), mc_version).await?;
    let profile_id = profile_id.unwrap_or_else(|| state.profiles_snapshot().active_id.clone());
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
    Ok(content::search(&state.client, &state.search_cache, &query, &installed, &mc).await?)
}

/// Страница проекта: описание, снимки и версии под игру профиля.
#[tauri::command]
pub async fn catalog_project(state: S<'_>, profile_id: String, project_id: String, kind: CatalogKind) -> ApiResult<ProjectPage> {
    let dir = game_dir_of(&state, &profile_id)?;
    let mc = mc_of(&state, &profile_id)?;
    project_page::load(&state.client, &project_id, kind, &mc, &dir).await
}

#[tauri::command]
pub async fn catalog_install_modpack(
    app: AppHandle,
    state: S<'_>,
    project_id: String,
    name: Option<String>,
    mc_version: Option<String>,
    version_id: Option<String>,
) -> ApiResult<PackImportResult> {
    let mc = catalog_version(&state, None, mc_version).await?;
    let sink = std::sync::Arc::new(TauriPackSink(app));
    let r = mrpack::install_from_catalog(&state, sink, project_id, name, &mc, version_id.as_deref()).await?;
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
    version_id: Option<String>,
) -> ApiResult<Vec<InstalledItem>> {
    let dir = game_dir_of(&state, &profile_id)?;
    let sink = TauriContentSink(app);
    let mc = mc_of(&state, &profile_id)?;
    content::install(&state.client, &sink, &profile_id, &dir, &project_id, kind, &mc, version_id.as_deref()).await?;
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
pub async fn game_play(app: AppHandle, profile_id: String, quick: Option<QuickPlay>, anyway: Option<bool>) -> ApiResult<PlayResult> {
    game::play(app, profile_id, quick, anyway.unwrap_or(false)).await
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

// ---------- ярлыки ----------

#[tauri::command]
pub async fn shortcut_create(
    app: AppHandle,
    state: S<'_>,
    profile_id: String,
    target: Option<QuickPlay>,
    name: String,
) -> ApiResult<ShortcutResult> {
    let profile = state.profiles_snapshot().get(&profile_id)?.clone();
    let paths = state.paths.clone();
    let desktop = app
        .path()
        .desktop_dir()
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Рабочий стол не найден: {e}")))?;
    let exe = std::env::current_exe()?;
    blocking(move || shortcut::create(&desktop, &exe, &profile, &paths, target.as_ref(), &name)).await?
}

#[tauri::command]
pub async fn launch_intent(intents: State<'_, IntentSlot>) -> ApiResult<Option<LaunchIntent>> {
    Ok(intents.take())
}

// ---------- Phase LAN ----------

async fn local_lan() -> lan::LocalLan {
    tokio::task::spawn_blocking(lan::local_status).await.unwrap_or_default()
}

#[tauri::command]
pub async fn lan_status(state: S<'_>) -> ApiResult<LanStatus> {
    let mc = state.profiles_snapshot().active().mc_version.clone();
    let lookup = lan::companion_lookup(&state.client, &state.lan_cache, &mc).await;
    Ok(lan::make_status(local_lan().await, lookup.status))
}

#[tauri::command]
pub async fn lan_launch(state: S<'_>) -> ApiResult<LanStatus> {
    let local = start_lan(None).await?;
    let mc = state.profiles_snapshot().active().mc_version.clone();
    let lookup = lan::companion_lookup(&state.client, &state.lan_cache, &mc).await;
    Ok(lan::make_status(local, lookup.status))
}

/// Запускает Phase LAN или выводит вперёд его открытое окно.
async fn start_lan(link: Option<&str>) -> ApiResult<lan::LocalLan> {
    let mut local = local_lan().await;
    let Some(exe) = local.exe_path.clone() else {
        return Err(ApiError::not_found("Phase LAN не установлен"));
    };
    lan::launch(&exe, link)?;
    local.running = true;
    Ok(local)
}

#[tauri::command]
pub async fn lan_session() -> ApiResult<Option<LanSession>> {
    blocking(lan_session::read).await
}

/// Приглашение друга — в окно Phase LAN: соединяет он и только с согласия игрока.
#[tauri::command]
pub async fn lan_join(invite: String) -> ApiResult<()> {
    let link = lan_session::join_argument(&invite)?;
    start_lan(Some(&link)).await.map(drop)
}

#[tauri::command]
pub async fn lan_open_site(app: AppHandle) -> ApiResult<()> {
    app.opener()
        .open_url(lan::SITE_URL, None::<&str>)
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Не удалось открыть сайт: {e}")))
}

/// Официальный сайт Minecraft в браузере: купить игру или создать ник.
#[tauri::command]
pub async fn minecraft_site_open(app: AppHandle) -> ApiResult<()> {
    app.opener()
        .open_url("https://www.minecraft.net", None::<&str>)
        .map_err(|e| ApiError::new(ErrorCode::Io, format!("Не удалось открыть браузер: {e}")))
}

/// Страница добровольной поддержки в браузере; адрес выбирает лаунчер по языку.
#[tauri::command]
pub async fn support_open(app: AppHandle, state: S<'_>) -> ApiResult<()> {
    if !support::SUPPORT_READY {
        return Err(ApiError::not_found("Страница поддержки ещё не открыта"));
    }
    app.opener()
        .open_url(support::url(state.settings_snapshot().language), None::<&str>)
        .map_err(|e| ApiError::new(ErrorCode::Unknown, format!("Не удалось открыть браузер: {e}")))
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
        assert_eq!(target_dir(&paths, &game, OpenTarget::Clips), PathBuf::from("/data/game/clips"));
        assert!(matches!(serde_json::from_str::<OpenTarget>("\"clips\""), Ok(OpenTarget::Clips)));
        assert!(matches!(serde_json::from_str::<OpenTarget>("\"sounds\""), Ok(OpenTarget::Sounds)));
        assert!(matches!(serde_json::from_str::<OpenTarget>("\"screenshots\""), Ok(OpenTarget::Screenshots)));
        assert!(matches!(serde_json::from_str::<SoundKind>("\"kill\""), Ok(SoundKind::Kill)));
        assert!(serde_json::from_str::<SoundKind>("\"../hit\"").is_err());
        let t: OpenTarget = serde_json::from_str("\"resourcepacks\"").unwrap();
        assert!(matches!(t, OpenTarget::Resourcepacks));
        assert!(serde_json::from_str::<OpenTarget>("\"../etc\"").is_err());
    }
}
