import { invoke } from "@tauri-apps/api/core";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";
import type {
  ChannelItem,
  DependencyStatus,
  SponsorSegment,
  VideoDetails,
  VideoItem,
  VideoQualityPreference,
} from "../types/models";

export interface DownloadProgressPayload {
  id: string;
  videoId: string;
  status: "Downloading" | "Completed" | "Failed" | "Cancelled";
  progress: number;
  speedText: string;
  etaText: string;
  filePath?: string | null;
  fileSizeBytes: number;
  error?: string | null;
}

export function isTauriRuntime(): boolean {
  return typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;
}

export async function checkDependencies(): Promise<DependencyStatus> {
  return invoke<DependencyStatus>("check_dependencies");
}

export async function startGoogleOAuthPkce(
  clientId: string,
  clientSecret?: string
): Promise<{ idToken: string; accessToken?: string }> {
  return invoke("start_google_oauth_pkce", {
    clientId,
    clientSecret: clientSecret || null,
  });
}

export async function searchYouTube(
  query: string,
  hideShorts: boolean,
  limit = 24
): Promise<{ videos: VideoItem[]; channels: ChannelItem[] }> {
  const res = await invoke<{ videos: any[]; channels: any[] }>("search_youtube", {
    query,
    hideShorts,
    limit,
  });
  return {
    videos: res.videos.map((v) => ({
      ...v,
      watchedPositionSec: 0,
      isWatched: false,
      isDownloaded: false,
      isInWatchLater: false,
    })),
    channels: [],
  };
}

export async function resolveChannel(
  urlOrHandle: string
): Promise<{ channel: ChannelItem; videos: VideoItem[] }> {
  const res = await invoke<{ channel: any; videos: any[] }>("resolve_channel", {
    urlOrHandle,
  });
  return {
    channel: {
      id: res.channel.id,
      rawId: res.channel.rawId,
      name: res.channel.name,
      url: res.channel.url,
      avatarUrl: res.channel.avatarUrl,
      subscriberCount: res.channel.subscriberCount ?? -1,
      notificationsEnabled: true,
      subscribedAt: Date.now(),
    },
    videos: res.videos.map((v) => ({
      ...v,
      watchedPositionSec: 0,
      isWatched: false,
      isDownloaded: false,
      isInWatchLater: false,
    })),
  };
}

export async function getChannelFeed(channelUrls: string[]): Promise<VideoItem[]> {
  if (channelUrls.length === 0) return [];
  const videos = await invoke<any[]>("get_channel_feed", { channelUrls });
  return videos.map((v) => ({
    ...v,
    watchedPositionSec: 0,
    isWatched: false,
    isDownloaded: false,
    isInWatchLater: false,
  }));
}

export async function getPlaylistVideos(
  playlistUrl: string
): Promise<{ title: string; videos: VideoItem[] }> {
  const [title, videos] = await invoke<[string, any[]]>("get_playlist_videos", {
    playlistUrl,
  });
  return {
    title,
    videos: videos.map((v) => ({
      ...v,
      watchedPositionSec: 0,
      isWatched: false,
      isDownloaded: false,
      isInWatchLater: false,
    })),
  };
}

export async function getVideoDetails(videoIdOrUrl: string): Promise<VideoDetails> {
  const details = await invoke<any>("get_video_details", { videoIdOrUrl });
  return {
    ...details,
    video: {
      ...details.video,
      watchedPositionSec: 0,
      isWatched: false,
      isDownloaded: false,
      isInWatchLater: false,
    },
  };
}

export async function fetchSponsorBlock(videoId: string): Promise<SponsorSegment[]> {
  return invoke<SponsorSegment[]>("fetch_sponsorblock", { videoId });
}

export async function startDownload(params: {
  downloadId: string;
  videoId: string;
  videoUrl: string;
  title: string;
  quality: VideoQualityPreference;
  preferOriginalAudio: boolean;
  outputDir?: string;
}): Promise<void> {
  return invoke("start_download", {
    downloadId: params.downloadId,
    videoId: params.videoId,
    videoUrl: params.videoUrl,
    title: params.title,
    quality: params.quality,
    preferOriginalAudio: params.preferOriginalAudio,
    outputDir: params.outputDir || null,
  });
}

export async function cancelDownload(downloadId: string): Promise<void> {
  return invoke("cancel_download", { downloadId });
}

export async function openInMpv(
  target: string,
  title?: string,
  startSec?: number
): Promise<void> {
  return invoke("open_in_mpv", {
    target,
    title: title || null,
    startSec: startSec ?? null,
  });
}

export async function openPathInShell(path: string): Promise<void> {
  return invoke("open_path_in_shell", { path });
}

export async function fileExists(path: string): Promise<boolean> {
  return invoke<boolean>("file_exists", { path });
}

export async function removeLocalFile(path: string): Promise<void> {
  return invoke("remove_local_file", { path });
}

export async function listenDownloadProgress(
  handler: (payload: DownloadProgressPayload) => void
): Promise<UnlistenFn> {
  return listen<DownloadProgressPayload>("download-progress", (ev) => {
    handler(ev.payload);
  });
}
