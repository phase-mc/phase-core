mod accounts;
mod backups;
mod bring;
mod capes;
mod clips;
mod commands;
mod configs;
mod content;
mod core;
mod crash;
mod culprit;
mod dropin;
mod error;
mod fabric_meta;
mod friends;
mod game;
mod java;
mod jvm;
mod lan;
mod lan_session;
mod launch;
mod license;
mod mc;
mod mod_groups;
mod modcheck;
mod msauth;
mod mrpack;
mod nbt;
mod net;
mod old_progress;
mod pack_export;
mod paths;
mod playtime;
mod presets;
#[cfg(test)]
mod probe;
mod profiles;
mod progress;
mod project_page;
mod screenshots;
mod selfupdate;
mod server_ping;
mod servers;
mod settings;
mod shell;
mod shortcut;
mod skins;
mod sounds;
mod state;
mod support;
mod system;
mod updates;
mod util;
mod version_change;
mod versions;
mod worlds;
mod worlds_edit;

use commands::*;
use paths::Paths;
use state::AppState;
use tauri::{Emitter, Manager};

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        // Первым: второй запуск должен отдать аргументы и выйти, не тронув ничего на диске.
        .plugin(tauri_plugin_single_instance::init(|app, args, _cwd| {
            if let Some(intent) = shortcut::from_os_args(args.into_iter().map(Into::into)) {
                app.state::<shortcut::IntentSlot>().put(intent);
                let _ = app.emit(shortcut::EVENT, ());
            }
            // Во время старта окна может ещё не быть: намерение дождётся в хранилище.
            if let Some(window) = app.get_webview_window("main") {
                let _ = window.show();
                let _ = window.unminimize();
                let _ = window.set_focus();
            }
        }))
        // Видео клипов для плеера: файл читается кусками, окно от этого не ждёт.
        .register_asynchronous_uri_scheme_protocol(clips::SCHEME, |ctx, request, responder| {
            let app = ctx.app_handle().clone();
            tauri::async_runtime::spawn_blocking(move || {
                responder.respond(clips::serve(&request, |id| game_dir_of(app.try_state::<AppState>()?.inner(), id).ok()))
            });
        })
        // До setup: второй запуск может прийти, пока тот ещё идёт.
        .manage(shortcut::IntentSlot::new(shortcut::from_os_args(std::env::args_os())))
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_opener::init())
        .setup(|app| {
            let root = app.path().app_data_dir()?;
            let client = net::client()?;
            app.manage(AppState::load(Paths::new(root), client)?);
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            app_bootstrap,
            launcher_update_check,
            launcher_update_install,
            launcher_update_page,
            settings_update,
            account_ms_login,
            account_ms_cancel,
            account_refresh,
            account_remove,
            account_set_active,
            account_bring_progress,
            old_nick_forget,
            profiles_list,
            list_game_versions,
            profile_create,
            profile_rename,
            profile_duplicate,
            profile_delete,
            profile_set_active,
            profile_set_preset,
            profile_set_companion,
            profile_set_core,
            profile_set_ram,
            profile_import_mrpack,
            profile_export_mrpack,
            profile_latest_log,
            profile_worlds,
            world_backups,
            world_backup_create,
            world_backup_restore,
            world_backup_delete,
            world_copy,
            world_rename,
            world_export,
            world_delete,
            profile_servers,
            server_add,
            server_update,
            server_remove,
            server_move,
            server_status,
            profile_screenshots,
            backdrop_screenshots,
            screenshot_image,
            screenshot_delete,
            screenshot_reveal,
            profile_clips,
            clip_delete,
            clip_reveal,
            clip_save_vertical,
            continue_list,
            profile_crash,
            mods_check,
            mods_install_need,
            culprit_state,
            culprit_start,
            culprit_answer,
            culprit_finish,
            profile_overview,
            playtime_get,
            open_folder,
            content_list,
            content_set_enabled,
            content_delete,
            content_set_pinned,
            mod_groups,
            mod_group_save,
            mod_group_delete,
            mod_group_set_enabled,
            content_updates,
            bring_sources,
            bring_copy,
            drop_inspect,
            drop_install,
            content_update,
            profile_version_check,
            profile_set_version,
            profile_configs,
            config_import_code,
            config_export_code,
            config_copy,
            config_delete,
            friends_get,
            friends_add,
            friends_remove,
            profile_sounds,
            sound_add,
            sound_remove,
            catalog_search,
            catalog_project,
            catalog_install,
            catalog_install_modpack,
            core_status,
            skins_list,
            skin_add_nick,
            skin_import,
            skin_set_active,
            skin_set_model,
            skin_set_mascot,
            skin_rename,
            skin_delete,
            skin_texture,
            capes_list,
            cape_import,
            cape_set_active,
            cape_delete,
            cape_texture,
            system_info,
            cache_info,
            cache_clear,
            game_play,
            game_stop,
            game_state,
            game_logs,
            shortcut_create,
            launch_intent,
            lan_status,
            lan_launch,
            lan_session,
            lan_join,
            lan_open_site,
            minecraft_site_open,
            support_open
        ])
        .run(tauri::generate_context!())
        .expect("error while running Phase Core");
}
