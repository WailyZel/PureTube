import { useEffect, useMemo, useRef, useState } from "react";
import { convertFileSrc } from "@tauri-apps/api/core";
import {
  Bookmark,
  Download,
  ExternalLink,
  ListPlus,
  MonitorPlay,
  ShieldCheck,
  UserPlus,
  X,
} from "lucide-react";
import {
  fetchSponsorBlock,
  getVideoDetails,
  isTauriRuntime,
  openInMpv,
} from "../services/tauriBridge";
import {
  formatViews,
  type AppSettings,
  type SponsorSegment,
  type VideoDetails,
  type VideoItem,
} from "../types/models";

interface PlayerModalProps {
  video: VideoItem;
  settings: AppSettings;
  isSubscribed: boolean;
  isInWatchLater: boolean;
  onClose: () => void;
  onProgressUpdate: (video: VideoItem, positionSec: number, completed: boolean) => void;
  onToggleSubscribe: (video: VideoItem) => void;
  onToggleWatchLater: (video: VideoItem) => void;
  onDownload: (video: VideoItem) => void;
  onAddToPlaylist: (video: VideoItem) => void;
}

export function PlayerModal({
  video,
  settings,
  isSubscribed,
  isInWatchLater,
  onClose,
  onProgressUpdate,
  onToggleSubscribe,
  onToggleWatchLater,
  onDownload,
  onAddToPlaylist,
}: PlayerModalProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [details, setDetails] = useState<VideoDetails | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [selectedUrl, setSelectedUrl] = useState<string>("");
  const [selectedLabel, setSelectedLabel] = useState<string>("Авто");
  const [playbackRate, setPlaybackRate] = useState<number>(1);
  const [segments, setSegments] = useState<SponsorSegment[]>([]);
  const [skippedToast, setSkippedToast] = useState<string | null>(null);
  const skippedIdsRef = useRef<Set<string>>(new Set());

  const localSrc = useMemo(() => {
    if (video.downloadedFilePath && isTauriRuntime()) {
      return convertFileSrc(video.downloadedFilePath);
    }
    return "";
  }, [video.downloadedFilePath]);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setError(null);
    skippedIdsRef.current.clear();

    async function load() {
      if (localSrc) {
        setSelectedUrl(localSrc);
        setSelectedLabel("Локальный файл");
        setLoading(false);
        return;
      }

      if (!isTauriRuntime()) {
        setError("Потоковое воспроизведение работает в desktop-среде Tauri с yt-dlp.");
        setLoading(false);
        return;
      }

      try {
        const [d, sb] = await Promise.all([
          getVideoDetails(video.url || video.id),
          settings.sponsorBlockEnabled
            ? fetchSponsorBlock(video.id).catch(() => [])
            : Promise.resolve([]),
        ]);
        if (cancelled) return;
        setDetails(d);
        setSegments(sb);

        if (settings.defaultPlaybackQuality === "AUDIO_ONLY" && d.audioStreams.length > 0) {
          const orig =
            (settings.preferOriginalAudio &&
              d.audioStreams.find((a) => a.trackRole === "ORIGINAL")) ||
            d.audioStreams[0];
          setSelectedUrl(orig.url);
          setSelectedLabel(`Аудио: ${orig.trackName}`);
        } else if (d.muxedStreams.length > 0) {
          const targetH =
            settings.defaultPlaybackQuality === "Q360P"
              ? 360
              : settings.defaultPlaybackQuality === "Q480P"
              ? 480
              : 720;
          const bestMux =
            d.muxedStreams.find((s) => s.height <= targetH) ?? d.muxedStreams[0];
          setSelectedUrl(bestMux.url);
          setSelectedLabel(`${bestMux.resolution} (встроенный плеер)`);
        } else if (d.hlsUrl) {
          setSelectedUrl(d.hlsUrl);
          setSelectedLabel("HLS");
        } else {
          setError("Не найден прямой muxed-поток для HTML5. Нажмите «Открыть в mpv».");
        }
      } catch (e: any) {
        if (!cancelled) {
          setError(e?.message || String(e));
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    }

    load();
    return () => {
      cancelled = true;
    };
  }, [video.id, video.url, localSrc, settings]);

  useEffect(() => {
    const el = videoRef.current;
    if (el) {
      el.playbackRate = playbackRate;
    }
  }, [playbackRate, selectedUrl]);

  useEffect(() => {
    const el = videoRef.current;
    if (!el || !selectedUrl) return;
    if (video.watchedPositionSec > 3 && video.watchedPositionSec < (video.durationSec || 999999) - 5) {
      const seekHandler = () => {
        try {
          el.currentTime = video.watchedPositionSec;
        } catch {
          // ignore
        }
      };
      el.addEventListener("loadedmetadata", seekHandler, { once: true });
      return () => el.removeEventListener("loadedmetadata", seekHandler);
    }
  }, [selectedUrl]);

  const lastSavedRef = useRef<number>(0);

  const handleTimeUpdate = () => {
    const el = videoRef.current;
    if (!el) return;
    const nowSec = el.currentTime;

    if (settings.sponsorBlockEnabled && segments.length > 0) {
      for (const seg of segments) {
        if (
          nowSec >= seg.startSec &&
          nowSec < seg.endSec - 0.5 &&
          !skippedIdsRef.current.has(seg.uuid)
        ) {
          skippedIdsRef.current.add(seg.uuid);
          el.currentTime = seg.endSec;
          setSkippedToast(`SponsorBlock: пропущен фрагмент (${seg.category})`);
          window.setTimeout(() => setSkippedToast(null), 3000);
          break;
        }
      }
    }

    if (settings.watchHistoryEnabled && Math.abs(nowSec - lastSavedRef.current) >= 5) {
      lastSavedRef.current = nowSec;
      const dur = el.duration || video.durationSec || 0;
      const threshold = Math.max(0.5, Math.min(0.99, settings.watchedThresholdPercent / 100));
      const completed = dur > 0 && nowSec / dur >= threshold;
      onProgressUpdate(video, Math.floor(nowSec), completed);
    }
  };

  const handleLaunchMpv = async () => {
    const target = video.downloadedFilePath || video.url || `https://www.youtube.com/watch?v=${video.id}`;
    try {
      await openInMpv(target, video.title, Math.floor(videoRef.current?.currentTime || video.watchedPositionSec || 0));
      videoRef.current?.pause();
    } catch (e: any) {
      setError(e?.message || String(e));
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="player-modal" onClick={(e) => e.stopPropagation()}>
        <div
          style={{
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            padding: "12px 18px",
            borderBottom: "1px solid var(--border)",
          }}
        >
          <div style={{ fontWeight: 700, fontSize: 15, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
            {video.title}
          </div>
          <button className="icon-btn" onClick={onClose} title="Закрыть">
            <X size={18} />
          </button>
        </div>

        <div className="player-scroll">
          <div className="video-stage">
            {loading ? (
              <div style={{ width: "100%", height: "100%", display: "grid", placeItems: "center", color: "#94a3b8" }}>
                Загрузка потоков yt-dlp...
              </div>
            ) : selectedUrl ? (
              <video
                ref={videoRef}
                src={selectedUrl}
                controls
                autoPlay
                onTimeUpdate={handleTimeUpdate}
                onEnded={() => {
                  const dur = Math.floor(videoRef.current?.duration || video.durationSec || 0);
                  if (settings.watchHistoryEnabled) {
                    onProgressUpdate(video, dur, true);
                  }
                }}
              />
            ) : (
              <div style={{ width: "100%", height: "100%", display: "grid", placeItems: "center", padding: 24, textAlign: "center" }}>
                <button className="btn btn-primary" onClick={handleLaunchMpv}>
                  <MonitorPlay size={16} />
                  Воспроизвести через mpv
                </button>
              </div>
            )}
          </div>

          {skippedToast && (
            <div className="banner-info">
              <span style={{ display: "inline-flex", alignItems: "center", gap: 8 }}>
                <ShieldCheck size={16} />
                {skippedToast}
              </span>
            </div>
          )}

          {error && <div className="banner-error">{error}</div>}

          <div
            style={{
              display: "flex",
              flexWrap: "wrap",
              alignItems: "center",
              justifyContent: "space-between",
              gap: 12,
            }}
          >
            <div>
              <div style={{ fontWeight: 700, fontSize: 16 }}>{video.channelName || "Канал"}</div>
              <div className="video-meta">
                {video.viewCount >= 0 && <span>{formatViews(video.viewCount)}</span>}
                {details?.likeCount ? <span>• {details.likeCount.toLocaleString()} лайков</span> : null}
                {segments.length > 0 && (
                  <span>• SponsorBlock: {segments.length} сегм.</span>
                )}
                <span>• Поток: {selectedLabel}</span>
              </div>
            </div>

            <div style={{ display: "flex", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
              {details && (details.muxedStreams.length > 0 || details.audioStreams.length > 0) && (
                <select
                  value={selectedUrl}
                  onChange={(e) => {
                    const url = e.target.value;
                    setSelectedUrl(url);
                    const opt = e.target.selectedOptions[0];
                    if (opt) setSelectedLabel(opt.text);
                  }}
                >
                  {details.muxedStreams.map((s, i) => (
                    <option key={`m-${i}`} value={s.url}>
                      {s.resolution} ({s.fps}fps)
                    </option>
                  ))}
                  {details.audioStreams.slice(0, 6).map((a, i) => (
                    <option key={`a-${i}`} value={a.url}>
                      Аудио: {a.trackName} ({a.trackRole === "ORIGINAL" ? "Оригинал" : a.language || "auto"})
                    </option>
                  ))}
                </select>
              )}

              <select
                value={playbackRate}
                onChange={(e) => setPlaybackRate(Number(e.target.value))}
                title="Скорость воспроизведения"
              >
                {[0.5, 0.75, 1, 1.25, 1.5, 1.75, 2].map((r) => (
                  <option key={r} value={r}>
                    {r}x
                  </option>
                ))}
              </select>

              <button className="btn btn-primary" onClick={handleLaunchMpv}>
                <MonitorPlay size={15} />
                Открыть в mpv (1080p/4K)
              </button>

              <button
                className={`btn ${isSubscribed ? "btn-secondary" : "btn-primary"}`}
                onClick={() => onToggleSubscribe(video)}
              >
                <UserPlus size={15} />
                {isSubscribed ? "Вы подписаны" : "Подписаться"}
              </button>

              <button className="btn btn-secondary" onClick={() => onToggleWatchLater(video)}>
                <Bookmark size={15} />
                {isInWatchLater ? "В списке" : "Позже"}
              </button>

              <button className="btn btn-secondary" onClick={() => onDownload(video)}>
                <Download size={15} />
                Скачать
              </button>

              <button className="btn btn-secondary" onClick={() => onAddToPlaylist(video)}>
                <ListPlus size={15} />
                Плейлист
              </button>

              <a
                className="btn btn-ghost"
                href={video.url || `https://www.youtube.com/watch?v=${video.id}`}
                target="_blank"
                rel="noreferrer"
              >
                <ExternalLink size={15} />
              </a>
            </div>
          </div>

          {(details?.description || video.description) && (
            <div
              className="card-panel"
              style={{
                marginBottom: 0,
                fontSize: 13,
                lineHeight: 1.55,
                color: "var(--text-muted)",
                whiteSpace: "pre-wrap",
                maxHeight: 220,
                overflowY: "auto",
              }}
            >
              {details?.description || video.description}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
