use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::sync::Arc;
use tauri::{AppHandle, Emitter, State};
use tokio::io::{AsyncBufReadExt, BufReader};
use tokio::process::Command;
use tokio::sync::{watch, Mutex, Semaphore};

#[derive(Clone)]
pub struct DownloadManager {
    active: Arc<Mutex<HashMap<String, watch::Sender<bool>>>>,
}

impl DownloadManager {
    pub fn new() -> Self {
        Self {
            active: Arc::new(Mutex::new(HashMap::new())),
        }
    }
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DependencyStatus {
    pub yt_dlp: Option<String>,
    pub ffmpeg: Option<String>,
    pub mpv: Option<String>,
    pub default_download_dir: String,
    pub os: String,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct VideoItemDto {
    pub id: String,
    pub title: String,
    pub url: String,
    pub thumbnail_url: String,
    pub duration_sec: i64,
    pub view_count: i64,
    pub uploaded_at_text: String,
    pub uploaded_at_epoch: i64,
    pub channel_id: String,
    pub channel_name: String,
    pub channel_url: String,
    pub channel_avatar_url: String,
    pub is_short: bool,
    pub source_type: String,
    pub description: String,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct ChannelInfoDto {
    pub id: String,
    pub raw_id: String,
    pub name: String,
    pub url: String,
    pub avatar_url: String,
    pub subscriber_count: i64,
    pub description: String,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ChannelResolveResult {
    pub channel: ChannelInfoDto,
    pub videos: Vec<VideoItemDto>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SearchResultDto {
    pub videos: Vec<VideoItemDto>,
    pub channels: Vec<ChannelInfoDto>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct VideoStreamDto {
    pub url: String,
    pub resolution: String,
    pub height: i64,
    pub fps: i64,
    pub mime_type: String,
    pub is_video_only: bool,
    pub bitrate: i64,
    pub codec: String,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioStreamDto {
    pub url: String,
    pub bitrate: i64,
    pub mime_type: String,
    pub language: Option<String>,
    pub track_id: String,
    pub track_name: String,
    pub track_role: String,
    pub codec: String,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SubtitleDto {
    pub url: String,
    pub language_code: String,
    pub display_name: String,
    pub is_auto_generated: bool,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct VideoDetailsDto {
    pub video: VideoItemDto,
    pub description: String,
    pub subscriber_count: i64,
    pub like_count: i64,
    pub video_streams: Vec<VideoStreamDto>,
    pub audio_streams: Vec<AudioStreamDto>,
    pub muxed_streams: Vec<VideoStreamDto>,
    pub subtitles: Vec<SubtitleDto>,
    pub related_videos: Vec<VideoItemDto>,
    pub hls_url: String,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct SponsorSegmentDto {
    pub uuid: String,
    pub category: String,
    pub start_sec: f64,
    pub end_sec: f64,
}

#[derive(Debug, Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct DownloadProgressEvent {
    pub id: String,
    pub video_id: String,
    pub status: String, // "Downloading" | "Completed" | "Failed" | "Cancelled"
    pub progress: f64,
    pub speed_text: String,
    pub eta_text: String,
    pub file_path: Option<String>,
    pub file_size_bytes: u64,
    pub error: Option<String>,
}

fn configure_cmd(cmd: &mut Command) {
    cmd.env("PYTHONIOENCODING", "utf-8");
    #[cfg(windows)]
    {
        const CREATE_NO_WINDOW: u32 = 0x08000000;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
}

fn find_binary(name: &str) -> Option<PathBuf> {
    let exe_name = if cfg!(windows) && !name.ends_with(".exe") {
        format!("{name}.exe")
    } else {
        name.to_string()
    };

    if let Some(path_var) = std::env::var_os("PATH") {
        for dir in std::env::split_paths(&path_var) {
            let candidate = dir.join(&exe_name);
            if candidate.is_file() {
                return Some(candidate);
            }
        }
    }

    let mut fallback_dirs: Vec<PathBuf> = Vec::new();
    if let Some(home) = dirs::home_dir() {
        fallback_dirs.push(home.join(".local/bin"));
        fallback_dirs.push(home.join("bin"));
        #[cfg(windows)]
        {
            fallback_dirs.push(home.join("scoop/shims"));
            fallback_dirs.push(home.join("AppData/Local/Microsoft/WinGet/Links"));
        }
    }
    #[cfg(unix)]
    {
        fallback_dirs.push(PathBuf::from("/usr/bin"));
        fallback_dirs.push(PathBuf::from("/usr/local/bin"));
    }
    #[cfg(windows)]
    {
        fallback_dirs.push(PathBuf::from("C:\\ProgramData\\chocolatey\\bin"));
        fallback_dirs.push(PathBuf::from("C:\\yt-dlp"));
    }

    for dir in fallback_dirs {
        let candidate = dir.join(&exe_name);
        if candidate.is_file() {
            return Some(candidate);
        }
    }
    None
}

fn require_yt_dlp() -> Result<PathBuf, String> {
    find_binary("yt-dlp").ok_or_else(|| {
        if cfg!(windows) {
            "Не найден yt-dlp.exe. Установите: winget install yt-dlp.yt-dlp (и ffmpeg: winget install Gyan.FFmpeg)".to_string()
        } else {
            "Не найден yt-dlp. Установите: sudo pacman -S yt-dlp ffmpeg mpv".to_string()
        }
    })
}

async fn binary_version(bin: &Path, args: &[&str]) -> Option<String> {
    let mut cmd = Command::new(bin);
    configure_cmd(&mut cmd);
    cmd.args(args)
        .stdout(Stdio::piped())
        .stderr(Stdio::null());
    let out = cmd.output().await.ok()?;
    if !out.status.success() {
        return None;
    }
    let first = String::from_utf8_lossy(&out.stdout)
        .lines()
        .next()
        .unwrap_or("")
        .trim()
        .to_string();
    if first.is_empty() {
        None
    } else {
        Some(first)
    }
}

pub fn default_download_dir() -> PathBuf {
    dirs::download_dir()
        .or_else(dirs::home_dir)
        .unwrap_or_else(|| PathBuf::from("."))
        .join("PureTube")
}

#[tauri::command]
pub async fn check_dependencies() -> Result<DependencyStatus, String> {
    let yt_dlp = match find_binary("yt-dlp") {
        Some(p) => binary_version(&p, &["--version"]).await,
        None => None,
    };
    let ffmpeg = match find_binary("ffmpeg") {
        Some(p) => binary_version(&p, &["-version"]).await,
        None => None,
    };
    let mpv = match find_binary("mpv") {
        Some(p) => binary_version(&p, &["--version"]).await,
        None => None,
    };

    Ok(DependencyStatus {
        yt_dlp,
        ffmpeg,
        mpv,
        default_download_dir: default_download_dir().to_string_lossy().to_string(),
        os: std::env::consts::OS.to_string(),
    })
}

fn val_str(v: &Value, key: &str) -> String {
    v.get(key)
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .trim()
        .to_string()
}

fn val_i64(v: &Value, key: &str, fallback: i64) -> i64 {
    v.get(key)
        .and_then(|x| x.as_i64().or_else(|| x.as_f64().map(|f| f as i64)))
        .unwrap_or(fallback)
}

fn best_thumbnail(v: &Value, id: &str) -> String {
    if let Some(t) = v.get("thumbnail").and_then(|x| x.as_str()) {
        if !t.trim().is_empty() {
            return t.trim().to_string();
        }
    }
    if let Some(arr) = v.get("thumbnails").and_then(|x| x.as_array()) {
        if let Some(last) = arr.last().and_then(|t| t.get("url")).and_then(|u| u.as_str()) {
            return last.trim().to_string();
        }
    }
    if !id.is_empty() {
        format!("https://i.ytimg.com/vi/{id}/hqdefault.jpg")
    } else {
        String::new()
    }
}

fn parse_upload_date_epoch(v: &Value) -> (String, i64) {
    if let Some(ts) = v.get("timestamp").and_then(|x| x.as_i64()) {
        if ts > 0 {
            return (format_relative_or_date(&val_str(v, "upload_date"), ts), ts * 1000);
        }
    }
    let upload_date = val_str(v, "upload_date"); // YYYYMMDD
    if upload_date.len() == 8 {
        if let (Ok(y), Ok(m), Ok(d)) = (
            upload_date[0..4].parse::<i64>(),
            upload_date[4..6].parse::<i64>(),
            upload_date[6..8].parse::<i64>(),
        ) {
            // Rough UTC midnight epoch ms for sorting; display stays DD.MM.YYYY
            let approx_days = (y - 1970) * 365 + (y - 1969) / 4 + (m - 1) * 30 + (d - 1);
            let epoch_ms = approx_days.max(0) * 86_400_000;
            return (format!("{d:02}.{m:02}.{y}"), epoch_ms);
        }
    }
    let rel = val_str(v, "release_timestamp");
    if let Ok(ts) = rel.parse::<i64>() {
        return (format!("{ts}"), ts * 1000);
    }
    ("Недавно".to_string(), 0)
}

fn format_relative_or_date(upload_date: &str, ts_sec: i64) -> String {
    let now_sec = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    let diff = now_sec - ts_sec;
    if diff >= 0 {
        if diff < 3600 {
            return "Только что".to_string();
        } else if diff < 86_400 {
            return format!("{} ч назад", diff / 3600);
        } else if diff < 86_400 * 7 {
            return format!("{} дн. назад", diff / 86_400);
        }
    }
    if upload_date.len() == 8 {
        return format!("{}.{}.{}", &upload_date[6..8], &upload_date[4..6], &upload_date[0..4]);
    }
    "Недавно".to_string()
}

fn value_to_video_item(v: &Value, source_type: &str) -> Option<VideoItemDto> {
    let id = val_str(v, "id");
    if id.is_empty() {
        return None;
    }
    let title = val_str(v, "title");
    if title.is_empty() || title == "[Deleted video]" || title == "[Private video]" {
        return None;
    }
    let raw_url = val_str(v, "webpage_url");
    let url = if raw_url.is_empty() {
        let u = val_str(v, "url");
        if u.starts_with("http") {
            u
        } else {
            format!("https://www.youtube.com/watch?v={id}")
        }
    } else {
        raw_url
    };

    let duration_sec = val_i64(v, "duration", 0).max(0);
    let view_count = val_i64(v, "view_count", -1);
    let (uploaded_at_text, uploaded_at_epoch) = parse_upload_date_epoch(v);

    let channel_id = {
        let cid = val_str(v, "channel_id");
        if !cid.is_empty() {
            cid
        } else {
            val_str(v, "uploader_id")
        }
    };
    let channel_name = {
        let cn = val_str(v, "channel");
        if !cn.is_empty() {
            cn
        } else {
            val_str(v, "uploader")
        }
    };
    let channel_url = {
        let cu = val_str(v, "channel_url");
        if !cu.is_empty() {
            cu
        } else {
            val_str(v, "uploader_url")
        }
    };
    let is_short = url.contains("/shorts/") || (duration_sec > 0 && duration_sec <= 62);

    Some(VideoItemDto {
        id: id.clone(),
        title,
        url,
        thumbnail_url: best_thumbnail(v, &id),
        duration_sec,
        view_count,
        uploaded_at_text,
        uploaded_at_epoch,
        channel_id,
        channel_name,
        channel_url,
        channel_avatar_url: String::new(),
        is_short,
        source_type: source_type.to_string(),
        description: val_str(v, "description"),
    })
}

async fn run_yt_dlp_json(args: &[String]) -> Result<Value, String> {
    let bin = require_yt_dlp()?;
    let mut cmd = Command::new(&bin);
    configure_cmd(&mut cmd);
    cmd.args(["--no-warnings", "--encoding", "utf-8"])
        .args(args)
        .stdout(Stdio::piped())
        .stderr(Stdio::piped());

    let output = cmd
        .output()
        .await
        .map_err(|e| format!("Ошибка запуска yt-dlp: {e}"))?;

    if !output.status.success() && output.stdout.is_empty() {
        let err = String::from_utf8_lossy(&output.stderr).trim().to_string();
        return Err(if err.is_empty() {
            "yt-dlp завершился с ошибкой".to_string()
        } else {
            err
        });
    }

    let stdout_str = String::from_utf8_lossy(&output.stdout);
    serde_json::from_str::<Value>(stdout_str.trim())
        .map_err(|e| format!("Ошибка разбора ответа yt-dlp: {e}"))
}

#[tauri::command]
pub async fn search_youtube(
    query: String,
    hide_shorts: bool,
    limit: Option<usize>,
) -> Result<SearchResultDto, String> {
    let clean = query.trim();
    if clean.is_empty() {
        return Ok(SearchResultDto {
            videos: vec![],
            channels: vec![],
        });
    }
    let count = limit.unwrap_or(24).clamp(5, 50);
    let target = if clean.starts_with("http://") || clean.starts_with("https://") {
        clean.to_string()
    } else {
        format!("ytsearch{count}:{clean}")
    };

    let json = run_yt_dlp_json(&[
        "--dump-single-json".to_string(),
        "--flat-playlist".to_string(),
        "--skip-download".to_string(),
        "--ignore-errors".to_string(),
        target,
    ])
    .await?;

    let mut videos = Vec::new();
    let channels = Vec::new();

    if let Some(entries) = json.get("entries").and_then(|x| x.as_array()) {
        for entry in entries {
            if let Some(v) = value_to_video_item(entry, "search") {
                if hide_shorts && v.is_short {
                    continue;
                }
                videos.push(v);
            }
        }
    } else if let Some(v) = value_to_video_item(&json, "search") {
        if !(hide_shorts && v.is_short) {
            videos.push(v);
        }
    }

    Ok(SearchResultDto { videos, channels })
}

fn normalize_channel_videos_url(input: &str) -> String {
    let trimmed = input.trim().trim_end_matches('/');
    let base = if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
        trimmed.to_string()
    } else if trimmed.starts_with('@') {
        format!("https://www.youtube.com/{trimmed}")
    } else if trimmed.starts_with("UC") && trimmed.len() >= 20 {
        format!("https://www.youtube.com/channel/{trimmed}")
    } else {
        format!("https://www.youtube.com/@{trimmed}")
    };

    if base.ends_with("/videos") || base.ends_with("/streams") || base.ends_with("/shorts") {
        base
    } else {
        format!("{base}/videos")
    }
}

#[tauri::command]
pub async fn resolve_channel(url_or_handle: String) -> Result<ChannelResolveResult, String> {
    let target = normalize_channel_videos_url(&url_or_handle);
    let json = run_yt_dlp_json(&[
        "--dump-single-json".to_string(),
        "--flat-playlist".to_string(),
        "--skip-download".to_string(),
        "--ignore-errors".to_string(),
        "--playlist-items".to_string(),
        "1:24".to_string(),
        target.clone(),
    ])
    .await?;

    let raw_channel_id = {
        let cid = val_str(&json, "channel_id");
        if !cid.is_empty() {
            cid
        } else {
            val_str(&json, "id")
        }
    };
    let clean_url = {
        let cu = val_str(&json, "channel_url");
        if !cu.is_empty() {
            cu
        } else {
            target.trim_end_matches("/videos").to_string()
        }
    };
    let name = {
        let c = val_str(&json, "channel");
        if !c.is_empty() {
            c
        } else {
            let t = val_str(&json, "title");
            t.replace(" - Videos", "").trim().to_string()
        }
    };
    let avatar_url = best_thumbnail(&json, "");
    let subscriber_count = val_i64(&json, "channel_follower_count", -1);

    let safe_id = if !raw_channel_id.is_empty() {
        raw_channel_id
            .chars()
            .map(|c| if c.is_ascii_alphanumeric() || c == '_' || c == '-' { c } else { '_' })
            .collect::<String>()
    } else {
        format!("ch_{}", name.chars().filter(|c| c.is_ascii_alphanumeric()).take(24).collect::<String>())
    };

    let channel = ChannelInfoDto {
        id: safe_id.clone(),
        raw_id: if raw_channel_id.is_empty() {
            safe_id.clone()
        } else {
            raw_channel_id
        },
        name: if name.is_empty() {
            "Канал YouTube".to_string()
        } else {
            name.clone()
        },
        url: clean_url.clone(),
        avatar_url: avatar_url.clone(),
        subscriber_count,
        description: val_str(&json, "description"),
    };

    let mut videos = Vec::new();
    if let Some(entries) = json.get("entries").and_then(|x| x.as_array()) {
        for entry in entries {
            if let Some(mut v) = value_to_video_item(entry, "subscription") {
                if v.channel_id.is_empty() {
                    v.channel_id = channel.id.clone();
                }
                if v.channel_name.is_empty() {
                    v.channel_name = channel.name.clone();
                }
                if v.channel_url.is_empty() {
                    v.channel_url = channel.url.clone();
                }
                if v.channel_avatar_url.is_empty() {
                    v.channel_avatar_url = channel.avatar_url.clone();
                }
                videos.push(v);
            }
        }
    }

    Ok(ChannelResolveResult { channel, videos })
}

#[tauri::command]
pub async fn get_channel_feed(channel_urls: Vec<String>) -> Result<Vec<VideoItemDto>, String> {
    let semaphore = Arc::new(Semaphore::new(4));
    let mut handles = Vec::new();

    for ch_url in channel_urls {
        let sem = Arc::clone(&semaphore);
        handles.push(tokio::spawn(async move {
            let _permit = sem.acquire().await.ok()?;
            let target = normalize_channel_videos_url(&ch_url);
            let json = run_yt_dlp_json(&[
                "--dump-single-json".to_string(),
                "--flat-playlist".to_string(),
                "--skip-download".to_string(),
                "--ignore-errors".to_string(),
                "--playlist-items".to_string(),
                "1:10".to_string(),
                target,
            ])
            .await
            .ok()?;

            let ch_name = val_str(&json, "channel");
            let ch_id = val_str(&json, "channel_id");
            let ch_avatar = best_thumbnail(&json, "");
            let mut out = Vec::new();
            if let Some(entries) = json.get("entries").and_then(|x| x.as_array()) {
                for entry in entries {
                    if let Some(mut v) = value_to_video_item(entry, "subscription") {
                        if v.channel_name.is_empty() && !ch_name.is_empty() {
                            v.channel_name = ch_name.clone();
                        }
                        if v.channel_id.is_empty() && !ch_id.is_empty() {
                            v.channel_id = ch_id.clone();
                        }
                        if v.channel_avatar_url.is_empty() && !ch_avatar.is_empty() {
                            v.channel_avatar_url = ch_avatar.clone();
                        }
                        out.push(v);
                    }
                }
            }
            Some(out)
        }));
    }

    let mut all_videos = Vec::new();
    for handle in handles {
        if let Ok(Some(list)) = handle.await {
            all_videos.extend(list);
        }
    }
    all_videos.sort_by(|a, b| b.uploaded_at_epoch.cmp(&a.uploaded_at_epoch));
    Ok(all_videos)
}

#[tauri::command]
pub async fn get_playlist_videos(playlist_url: String) -> Result<(String, Vec<VideoItemDto>), String> {
    let clean = playlist_url.trim().to_string();
    let json = run_yt_dlp_json(&[
        "--dump-single-json".to_string(),
        "--flat-playlist".to_string(),
        "--skip-download".to_string(),
        "--ignore-errors".to_string(),
        "--playlist-items".to_string(),
        "1:100".to_string(),
        clean,
    ])
    .await?;

    let title = {
        let t = val_str(&json, "title");
        if t.is_empty() {
            "Плейлист YouTube".to_string()
        } else {
            t
        }
    };
    let mut videos = Vec::new();
    if let Some(entries) = json.get("entries").and_then(|x| x.as_array()) {
        for entry in entries {
            if let Some(v) = value_to_video_item(entry, "playlist") {
                videos.push(v);
            }
        }
    }
    Ok((title, videos))
}

#[tauri::command]
pub async fn get_video_details(video_id_or_url: String) -> Result<VideoDetailsDto, String> {
    let target = if video_id_or_url.starts_with("http") {
        video_id_or_url
    } else {
        format!("https://www.youtube.com/watch?v={video_id_or_url}")
    };

    let json = run_yt_dlp_json(&[
        "-J".to_string(),
        "--no-playlist".to_string(),
        target,
    ])
    .await?;

    let video = value_to_video_item(&json, "feed")
        .ok_or_else(|| "Не удалось получить метаданные видео".to_string())?;

    let mut video_streams = Vec::new();
    let mut muxed_streams = Vec::new();
    let mut audio_streams = Vec::new();
    let mut hls_url = String::new();

    if let Some(formats) = json.get("formats").and_then(|f| f.as_array()) {
        for fmt in formats {
            let url = val_str(fmt, "url");
            if url.is_empty() {
                continue;
            }
            let protocol = val_str(fmt, "protocol");
            if protocol.contains("m3u8") && hls_url.is_empty() && url.contains(".m3u8") {
                hls_url = url.clone();
            }

            let vcodec = val_str(fmt, "vcodec");
            let acodec = val_str(fmt, "acodec");
            let ext = val_str(fmt, "ext");
            let height = val_i64(fmt, "height", 0);
            let fps = val_i64(fmt, "fps", 30);
            let tbr = (fmt.get("tbr").and_then(|x| x.as_f64()).unwrap_or(0.0) * 1000.0) as i64;

            if vcodec != "none" && !vcodec.is_empty() && height > 0 {
                let is_video_only = acodec == "none" || acodec.is_empty();
                let mime = match ext.as_str() {
                    "webm" => "video/webm",
                    _ => "video/mp4",
                }
                .to_string();
                let item = VideoStreamDto {
                    url: url.clone(),
                    resolution: format!("{height}p"),
                    height,
                    fps,
                    mime_type: mime,
                    is_video_only,
                    bitrate: tbr,
                    codec: vcodec.clone(),
                };
                if is_video_only {
                    video_streams.push(item);
                } else if protocol == "https" || protocol == "http" {
                    muxed_streams.push(item);
                }
            } else if (vcodec == "none" || vcodec.is_empty()) && acodec != "none" && !acodec.is_empty() {
                if protocol != "https" && protocol != "http" {
                    continue;
                }
                let lang = {
                    let l = val_str(fmt, "language");
                    if l.is_empty() { None } else { Some(l) }
                };
                let note = val_str(fmt, "format_note");
                let note_lower = note.to_lowercase();
                let role = if note_lower.contains("original") {
                    "ORIGINAL"
                } else if note_lower.contains("dub") {
                    "DUBBED"
                } else if note_lower.contains("descriptive") {
                    "DESCRIPTIVE"
                } else if lang.is_some() {
                    "SECONDARY"
                } else {
                    "UNKNOWN"
                };

                audio_streams.push(AudioStreamDto {
                    url,
                    bitrate: tbr,
                    mime_type: if ext == "webm" { "audio/webm" } else { "audio/mp4" }.to_string(),
                    language: lang.clone(),
                    track_id: val_str(fmt, "format_id"),
                    track_name: if !note.is_empty() {
                        note
                    } else {
                        lang.unwrap_or_else(|| "Основная дорожка".to_string())
                    },
                    track_role: role.to_string(),
                    codec: acodec,
                });
            }
        }
    }

    muxed_streams.sort_by(|a, b| b.height.cmp(&a.height).then(b.bitrate.cmp(&a.bitrate)));
    video_streams.sort_by(|a, b| b.height.cmp(&a.height).then(b.bitrate.cmp(&a.bitrate)));
    audio_streams.sort_by(|a, b| b.bitrate.cmp(&a.bitrate));

    let mut subtitles = Vec::new();
    if let Some(subs) = json.get("subtitles").and_then(|s| s.as_object()) {
        for (lang, list) in subs {
            if let Some(arr) = list.as_array() {
                if let Some(best) = arr.iter().find(|s| val_str(s, "ext") == "vtt").or_else(|| arr.first()) {
                    let sub_url = val_str(best, "url");
                    if !sub_url.is_empty() {
                        subtitles.push(SubtitleDto {
                            url: sub_url,
                            language_code: lang.clone(),
                            display_name: val_str(best, "name").if_empty_then(lang),
                            is_auto_generated: false,
                        });
                    }
                }
            }
        }
    }

    Ok(VideoDetailsDto {
        description: val_str(&json, "description"),
        subscriber_count: val_i64(&json, "channel_follower_count", -1),
        like_count: val_i64(&json, "like_count", 0),
        video,
        video_streams,
        audio_streams,
        muxed_streams,
        subtitles,
        related_videos: vec![],
        hls_url,
    })
}

trait EmptyFallback {
    fn if_empty_then(self, fallback: &str) -> String;
}
impl EmptyFallback for String {
    fn if_empty_then(self, fallback: &str) -> String {
        if self.trim().is_empty() {
            fallback.to_string()
        } else {
            self
        }
    }
}

#[tauri::command]
pub async fn fetch_sponsorblock(video_id: String) -> Result<Vec<SponsorSegmentDto>, String> {
    let url = format!(
        "https://sponsor.ajay.app/api/skipSegments?videoID={}&categories=%5B%22sponsor%22,%22selfpromo%22,%22interaction%22,%22intro%22,%22outro%22,%22preview%22%5D",
        url::form_urlencoded::byte_serialize(video_id.trim().as_bytes()).collect::<String>()
    );
    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(6))
        .build()
        .map_err(|e| e.to_string())?;
    let resp = client.get(&url).send().await.map_err(|e| e.to_string())?;
    if resp.status().as_u16() == 404 {
        return Ok(vec![]);
    }
    if !resp.status().is_success() {
        return Ok(vec![]);
    }
    let arr: Vec<Value> = resp.json().await.unwrap_or_default();
    let mut out = Vec::new();
    for item in arr {
        let seg = item.get("segment").and_then(|s| s.as_array());
        if let Some(bounds) = seg {
            if bounds.len() >= 2 {
                let start = bounds[0].as_f64().unwrap_or(0.0);
                let end = bounds[1].as_f64().unwrap_or(0.0);
                if end > start {
                    out.push(SponsorSegmentDto {
                        uuid: val_str(&item, "UUID"),
                        category: val_str(&item, "category"),
                        start_sec: start,
                        end_sec: end,
                    });
                }
            }
        }
    }
    Ok(out)
}

fn sanitize_filename(name: &str) -> String {
    let cleaned: String = name
        .chars()
        .map(|c| match c {
            '/' | '\\' | ':' | '*' | '?' | '"' | '<' | '>' | '|' => '_',
            _ if c.is_control() => ' ',
            _ => c,
        })
        .collect();
    let trimmed = cleaned.trim().trim_matches('.');
    if trimmed.is_empty() {
        "video".to_string()
    } else {
        trimmed.chars().take(120).collect()
    }
}

fn parse_progress_line(line: &str) -> Option<(f64, String, String)> {
    // Example: [download]  42.3% of  125.40MiB at    3.20MiB/s ETA 00:25
    if !line.contains("[download]") || !line.contains('%') {
        return None;
    }
    let pct_idx = line.find('%')?;
    let before = line[..pct_idx].trim();
    let num_token = before.split_whitespace().last()?;
    let pct = num_token.parse::<f64>().ok()?;

    let speed = if let Some(at_pos) = line.find(" at ") {
        let after_at = line[at_pos + 4..].trim();
        after_at
            .split(" ETA ")
            .next()
            .unwrap_or("")
            .trim()
            .to_string()
    } else {
        String::new()
    };

    let eta = if let Some(eta_pos) = line.find(" ETA ") {
        line[eta_pos + 5..].trim().to_string()
    } else {
        String::new()
    };

    Some((pct.clamp(0.0, 100.0), speed, eta))
}

#[tauri::command]
pub async fn start_download(
    app: AppHandle,
    state: State<'_, DownloadManager>,
    download_id: String,
    video_id: String,
    video_url: String,
    title: String,
    quality: String,
    prefer_original_audio: bool,
    output_dir: Option<String>,
) -> Result<(), String> {
    let bin = require_yt_dlp()?;
    let target_dir = output_dir
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .map(PathBuf::from)
        .unwrap_or_else(default_download_dir);

    tokio::fs::create_dir_all(&target_dir)
        .await
        .map_err(|e| format!("Не удалось создать папку загрузок: {e}"))?;

    let safe_title = sanitize_filename(&title);
    let template = target_dir
        .join(format!("{safe_title} [{video_id}].%(ext)s"))
        .to_string_lossy()
        .to_string();

    let audio_expr = if prefer_original_audio {
        "bestaudio[format_note*=original]/bestaudio"
    } else {
        "bestaudio"
    };

    let format_arg = match quality.as_str() {
        "AUDIO_ONLY" => audio_expr.to_string(),
        "Q360P" => format!("bestvideo[height<=360]+{audio_expr}/best[height<=360]/best"),
        "Q480P" => format!("bestvideo[height<=480]+{audio_expr}/best[height<=480]/best"),
        "Q720P" => format!("bestvideo[height<=720]+{audio_expr}/best[height<=720]/best"),
        _ => format!("bestvideo[height<=1080]+{audio_expr}/best[height<=1080]/best"),
    };

    let (cancel_tx, mut cancel_rx) = watch::channel(false);
    {
        let mut guard = state.active.lock().await;
        guard.insert(download_id.clone(), cancel_tx);
    }

    let manager_active = Arc::clone(&state.active);
    let dl_id = download_id.clone();
    let v_id = video_id.clone();

    tokio::spawn(async move {
        let mut cmd = Command::new(&bin);
        configure_cmd(&mut cmd);
        cmd.args([
            "--newline",
            "--progress",
            "--no-warnings",
            "--no-playlist",
            "--encoding",
            "utf-8",
            "-f",
            &format_arg,
            "-o",
            &template,
            "--print",
            "after_move:filepath",
        ]);

        if quality == "AUDIO_ONLY" {
            cmd.args(["-x", "--audio-format", "m4a"]);
        } else {
            cmd.args(["--merge-output-format", "mp4"]);
        }
        cmd.arg(&video_url);
        cmd.stdout(Stdio::piped()).stderr(Stdio::piped());

        let mut child = match cmd.spawn() {
            Ok(c) => c,
            Err(e) => {
                let _ = app.emit(
                    "download-progress",
                    DownloadProgressEvent {
                        id: dl_id.clone(),
                        video_id: v_id,
                        status: "Failed".to_string(),
                        progress: 0.0,
                        speed_text: String::new(),
                        eta_text: String::new(),
                        file_path: None,
                        file_size_bytes: 0,
                        error: Some(format!("Ошибка запуска yt-dlp: {e}")),
                    },
                );
                manager_active.lock().await.remove(&dl_id);
                return;
            }
        };

        let stdout = child.stdout.take();
        let stderr = child.stderr.take();

        let last_err = Arc::new(Mutex::new(String::new()));
        if let Some(err_pipe) = stderr {
            let err_store = Arc::clone(&last_err);
            tokio::spawn(async move {
                let mut reader = BufReader::new(err_pipe).lines();
                while let Ok(Some(line)) = reader.next_line().await {
                    let trimmed = line.trim();
                    if !trimmed.is_empty() {
                        *err_store.lock().await = trimmed.to_string();
                    }
                }
            });
        }

        let mut final_path: Option<String> = None;
        let mut cancelled = false;

        if let Some(out_pipe) = stdout {
            let mut reader = BufReader::new(out_pipe).lines();
            loop {
                tokio::select! {
                    _ = cancel_rx.changed() => {
                        if *cancel_rx.borrow() {
                            cancelled = true;
                            let _ = child.kill().await;
                            break;
                        }
                    }
                    line_res = reader.next_line() => {
                        match line_res {
                            Ok(Some(line)) => {
                                if let Some((pct, speed, eta)) = parse_progress_line(&line) {
                                    let _ = app.emit("download-progress", DownloadProgressEvent {
                                        id: dl_id.clone(),
                                        video_id: v_id.clone(),
                                        status: "Downloading".to_string(),
                                        progress: pct,
                                        speed_text: speed,
                                        eta_text: eta,
                                        file_path: None,
                                        file_size_bytes: 0,
                                        error: None,
                                    });
                                } else {
                                    let trimmed = line.trim();
                                    if !trimmed.is_empty() && !trimmed.starts_with('[') && Path::new(trimmed).exists() {
                                        final_path = Some(trimmed.to_string());
                                    }
                                }
                            }
                            Ok(None) | Err(_) => break,
                        }
                    }
                }
            }
        }

        let exit_ok = if cancelled {
            false
        } else {
            child.wait().await.map(|s| s.success()).unwrap_or(false)
        };

        manager_active.lock().await.remove(&dl_id);

        if cancelled {
            let _ = app.emit(
                "download-progress",
                DownloadProgressEvent {
                    id: dl_id,
                    video_id: v_id,
                    status: "Cancelled".to_string(),
                    progress: 0.0,
                    speed_text: String::new(),
                    eta_text: String::new(),
                    file_path: None,
                    file_size_bytes: 0,
                    error: None,
                },
            );
            return;
        }

        if exit_ok {
            let size_bytes = final_path
                .as_ref()
                .and_then(|p| std::fs::metadata(p).ok())
                .map(|m| m.len())
                .unwrap_or(0);
            let _ = app.emit(
                "download-progress",
                DownloadProgressEvent {
                    id: dl_id,
                    video_id: v_id,
                    status: "Completed".to_string(),
                    progress: 100.0,
                    speed_text: String::new(),
                    eta_text: String::new(),
                    file_path: final_path,
                    file_size_bytes: size_bytes,
                    error: None,
                },
            );
        } else {
            let err_msg = last_err.lock().await.clone();
            let _ = app.emit(
                "download-progress",
                DownloadProgressEvent {
                    id: dl_id,
                    video_id: v_id,
                    status: "Failed".to_string(),
                    progress: 0.0,
                    speed_text: String::new(),
                    eta_text: String::new(),
                    file_path: None,
                    file_size_bytes: 0,
                    error: Some(if err_msg.is_empty() {
                        "Загрузка не удалась".to_string()
                    } else {
                        err_msg
                    }),
                },
            );
        }
    });

    Ok(())
}

#[tauri::command]
pub async fn cancel_download(
    state: State<'_, DownloadManager>,
    download_id: String,
) -> Result<(), String> {
    let guard = state.active.lock().await;
    if let Some(tx) = guard.get(&download_id) {
        let _ = tx.send(true);
    }
    Ok(())
}

#[tauri::command]
pub async fn open_in_mpv(
    target: String,
    title: Option<String>,
    start_sec: Option<i64>,
) -> Result<(), String> {
    let mpv = find_binary("mpv").ok_or_else(|| {
        if cfg!(windows) {
            "Не найден mpv.exe. Установите: winget install mpv.net (или добавьте mpv в PATH)".to_string()
        } else {
            "Не найден mpv. Установите: sudo pacman -S mpv".to_string()
        }
    })?;

    let mut cmd = std::process::Command::new(mpv);
    cmd.arg("--force-window=yes");
    if let Some(t) = title.filter(|s| !s.trim().is_empty()) {
        cmd.arg(format!("--title={t}"));
    }
    if let Some(sec) = start_sec.filter(|&s| s > 2) {
        cmd.arg(format!("--start={sec}"));
    }
    cmd.arg(target);
    cmd.spawn()
        .map_err(|e| format!("Не удалось запустить mpv: {e}"))?;
    Ok(())
}

#[tauri::command]
pub async fn open_path_in_shell(path: String) -> Result<(), String> {
    let p = PathBuf::from(&path);
    let target = if p.is_file() {
        p.parent().unwrap_or(&p).to_path_buf()
    } else {
        p
    };
    #[cfg(target_os = "linux")]
    {
        std::process::Command::new("xdg-open")
            .arg(&target)
            .spawn()
            .map_err(|e| format!("Не удалось открыть папку: {e}"))?;
        return Ok(());
    }
    #[cfg(target_os = "windows")]
    {
        std::process::Command::new("explorer")
            .arg(&target)
            .spawn()
            .map_err(|e| format!("Не удалось открыть проводник: {e}"))?;
        return Ok(());
    }
    #[cfg(target_os = "macos")]
    {
        std::process::Command::new("open")
            .arg(&target)
            .spawn()
            .map_err(|e| format!("Не удалось открыть Finder: {e}"))?;
        return Ok(());
    }
    #[allow(unreachable_code)]
    Ok(())
}

#[tauri::command]
pub fn file_exists(path: String) -> bool {
    Path::new(&path).is_file()
}

#[tauri::command]
pub fn remove_local_file(path: String) -> Result<(), String> {
    let p = Path::new(&path);
    if p.is_file() {
        std::fs::remove_file(p).map_err(|e| format!("Не удалось удалить файл: {e}"))?;
    }
    Ok(())
}
