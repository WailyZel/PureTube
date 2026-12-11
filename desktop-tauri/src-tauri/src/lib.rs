mod oauth;
mod youtube;

use youtube::DownloadManager;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_shell::init())
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_fs::init())
        .manage(DownloadManager::new())
        .invoke_handler(tauri::generate_handler![
            oauth::start_google_oauth_pkce,
            youtube::check_dependencies,
            youtube::search_youtube,
            youtube::resolve_channel,
            youtube::get_channel_feed,
            youtube::get_playlist_videos,
            youtube::get_video_details,
            youtube::fetch_sponsorblock,
            youtube::start_download,
            youtube::cancel_download,
            youtube::open_in_mpv,
            youtube::open_path_in_shell,
            youtube::file_exists,
            youtube::remove_local_file,
        ])
        .run(tauri::generate_context!())
        .expect("error while running PureTube desktop application");
}
