import { Bookmark, Check, Download, ListPlus, MonitorPlay, Play } from "lucide-react";
import {
  formatDuration,
  formatViews,
  watchedProgress,
  type VideoItem,
  type WatchedDisplayMode,
} from "../types/models";

interface VideoCardProps {
  video: VideoItem;
  isInWatchLater: boolean;
  isDownloaded: boolean;
  watchedThresholdPercent: number;
  watchedDisplayMode: WatchedDisplayMode;
  onPlay: (video: VideoItem) => void;
  onOpenMpv: (video: VideoItem) => void;
  onToggleWatchLater: (video: VideoItem) => void;
  onDownload: (video: VideoItem) => void;
  onAddToPlaylist: (video: VideoItem) => void;
}

export function VideoCard({
  video,
  isInWatchLater,
  isDownloaded,
  watchedThresholdPercent,
  watchedDisplayMode,
  onPlay,
  onOpenMpv,
  onToggleWatchLater,
  onDownload,
  onAddToPlaylist,
}: VideoCardProps) {
  const prog = watchedProgress(video);
  const threshold = Math.max(0.5, Math.min(0.99, watchedThresholdPercent / 100));
  const isCompleted = video.isWatched || prog >= threshold;
  const shouldDim =
    watchedDisplayMode === "DIM_AND_BADGE" && (isCompleted || prog >= 0.05);

  return (
    <article className={`video-card ${shouldDim ? "dimmed" : ""}`}>
      <div className="thumb-wrap" onClick={() => onPlay(video)}>
        {video.thumbnailUrl ? (
          <img src={video.thumbnailUrl} alt={video.title} loading="lazy" />
        ) : (
          <div style={{ width: "100%", height: "100%", display: "grid", placeItems: "center" }}>
            <Play size={34} />
          </div>
        )}
        {isCompleted && watchedDisplayMode === "DIM_AND_BADGE" && (
          <span className="watched-pill">Просмотрено</span>
        )}
        {video.durationSec > 0 && (
          <span className="thumb-badge">{formatDuration(video.durationSec)}</span>
        )}
        {prog > 0.02 && (
          <div className="progress-track">
            <div className="progress-fill" style={{ width: `${Math.round(prog * 100)}%` }} />
          </div>
        )}
      </div>

      <div className="video-body">
        <div className="video-title" title={video.title} onClick={() => onPlay(video)}>
          {video.title}
        </div>
        <div className="video-meta">
          <span>{video.channelName || "Канал"}</span>
          {video.viewCount >= 0 && <span>• {formatViews(video.viewCount)}</span>}
          {video.uploadedAtText && <span>• {video.uploadedAtText}</span>}
        </div>

        <div className="video-actions">
          <button
            className="btn btn-ghost"
            style={{ fontSize: 12, padding: "5px 8px" }}
            onClick={() => onPlay(video)}
            title="Смотреть"
          >
            <Play size={14} />
            Смотреть
          </button>

          <div style={{ display: "flex", gap: 2 }}>
            <button
              className="icon-btn"
              onClick={() => onOpenMpv(video)}
              title="Открыть в mpv (VA-API / Vulkan)"
            >
              <MonitorPlay size={16} />
            </button>
            <button
              className={`icon-btn ${isInWatchLater ? "active" : ""}`}
              onClick={() => onToggleWatchLater(video)}
              title={isInWatchLater ? "Убрать из Смотреть позже" : "Смотреть позже"}
            >
              <Bookmark size={16} fill={isInWatchLater ? "currentColor" : "none"} />
            </button>
            <button
              className={`icon-btn ${isDownloaded ? "active" : ""}`}
              onClick={() => onDownload(video)}
              title={isDownloaded ? "Скачано" : "Скачать"}
            >
              {isDownloaded ? <Check size={16} /> : <Download size={16} />}
            </button>
            <button
              className="icon-btn"
              onClick={() => onAddToPlaylist(video)}
              title="Добавить в плейлист"
            >
              <ListPlus size={16} />
            </button>
          </div>
        </div>
      </div>
    </article>
  );
}
