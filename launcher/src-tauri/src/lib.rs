mod accounts;
mod capes;
mod commands;
mod configs;
mod content;
mod core;
mod crash;
mod error;
mod fabric_meta;
mod friends;
mod game;
mod java;
mod jvm;
mod lan;
mod launch;
mod mc;
mod mrpack;
mod nbt;
mod net;
mod paths;
mod presets;
#[cfg(test)]
mod probe;
mod profiles;
mod progress;
mod screenshots;
mod settings;
mod skins;
mod sounds;
mod state;
mod system;
mod updates;
mod util;
mod worlds;

use commands::*;
use paths::Paths;
use state::AppState;
use tauri::Manager;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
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
            settings_update,
            account_add,
            account_remove,
            account_set_active,
            profiles_list,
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
            profile_latest_log,
            profile_worlds,
            profile_servers,
            profile_screenshots,
            backdrop_screenshots,
            screenshot_image,
            continue_list,
            profile_crash,
            profile_overview,
            open_folder,
            content_list,
            content_set_enabled,
            content_delete,
            content_updates,
            content_update,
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
            lan_status,
            lan_launch,
            lan_open_site
        ])
        .run(tauri::generate_context!())
        .expect("error while running Phase Core");
}
