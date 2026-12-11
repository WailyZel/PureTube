import { RefreshCw, Tv } from "lucide-react";
import { useMemo, useState } from "react";
import { VideoCard } from "../components/VideoCard";
import {
  watchedProgress,
  type AppSettings,
  type HomeFilter,
  type VideoItem,
} from "../types/models";

interface HomeViewProps {
  videos: VideoItem[];
  history: VideoItem[];
  watchLaterIds: Set<string>;
  downloadedIds: Set<string>;
  hasSubscriptions: boolean;
  isRefreshing: boolean;
  settings: AppSettings;
  onRefresh: () => void;
  onGoToSubscriptions: () => void;
  onPlay: (v: VideoItem) => void;
  onOpenMpv: (v: VideoItem) => void;
  onToggleWatchLater: (v: VideoItem) => void;
  onDownload: (v: VideoItem) => void;
  onAddToPlaylist: (v: VideoItem) => void;
}

const FILTER_LABELS: { id: HomeFilter; label: string }[] = [
  { id: "ALL", label: "Все" },
  { id: "TODAY", label: "Сегодня" },
  { id: "THIS_WEEK", label: "На этой неделе" },
  { id: "LONG", label: "Длинные (>20 мин)" },
  { id: "UNWATCHED", label: "Непросмотренные" },
];

export function HomeView({
  videos,
  history,
  watchLaterIds,
  downloadedIds,
  hasSubscriptions,
  isRefreshing,
  settings,
  onRefresh,
  onGoToSubscriptions,
  onPlay,
  onOpenMpv,
  onToggleWatchLater,
  onDownload,
  onAddToPlaylist,
}: HomeViewProps) {
  const [filter, setFilter] = useState<HomeFilter>("ALL");

  const historyMap = useMemo(() => new Map(history.map((h) => [h.id, h])), [history]);

  const enriched = useMemo(() => {
    const threshold = Math.max(0.5, Math.min(0.99, settings.watchedThresholdPercent / 100));
    const now = Date.now();
    const dayAgo = now - 86_400_000;
    const weekAgo = now - 7 * 86_400_000;

    return videos
      .filter((v) => !v.isShort)
      .map((v) => {
        const h = historyMap.get(v.id);
        if (!h) return v;
        const pos = Math.max(v.watchedPositionSec, h.watchedPositionSec);
        const dur = v.durationSec || h.durationSec;
        const done = h.isWatched || (dur > 0 && pos / dur >= threshold);
        return {
          ...v,
          watchedPositionSec: pos,
          isWatched: done,
        };
      })
      .filter((v) => {
        const prog = watchedProgress(v);
        const isDone = v.isWatched || prog >= threshold;
        if (settings.watchedDisplayMode === "HIDE_FULLY_WATCHED" && isDone) return false;
        if (settings.watchedDisplayMode === "HIDE_ALL_WATCHED" && (isDone || prog >= 0.05))
          return false;

        if (filter === "TODAY" && v.uploadedAtEpoch > 0 && v.uploadedAtEpoch < dayAgo)
          return false;
        if (filter === "THIS_WEEK" && v.uploadedAtEpoch > 0 && v.uploadedAtEpoch < weekAgo)
          return false;
        if (filter === "LONG" && v.durationSec < 1200) return false;
        if (filter === "UNWATCHED" && isDone) return false;
        return true;
      })
      .sort((a, b) => {
        const aDone = a.isWatched || watchedProgress(a) >= threshold ? 1 : 0;
        const bDone = b.isWatched || watchedProgress(b) >= threshold ? 1 : 0;
        if (aDone !== bDone) return aDone - bDone;
        return b.uploadedAtEpoch - a.uploadedAtEpoch;
      });
  }, [videos, historyMap, filter, settings]);

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Главная лента</h1>
          <div style={{ fontSize: 13, color: "var(--text-muted)", marginTop: 2 }}>
            Свежие видео из ваших подписок ({enriched.length})
          </div>
        </div>
        <button className="btn btn-secondary" onClick={onRefresh} disabled={isRefreshing}>
          <RefreshCw size={15} className={isRefreshing ? "spin" : ""} />
          {isRefreshing ? "Обновление..." : "Обновить ленту"}
        </button>
      </div>

      <div className="chips-row">
        {FILTER_LABELS.map((f) => (
          <button
            key={f.id}
            className={`chip ${filter === f.id ? "active" : ""}`}
            onClick={() => setFilter(f.id)}
          >
            {f.label}
          </button>
        ))}
      </div>

      {!hasSubscriptions && enriched.length === 0 ? (
        <div className="empty-box">
          <Tv size={36} />
          <div style={{ fontWeight: 600, color: "var(--text)", fontSize: 16 }}>
            Подписок пока нет
          </div>
          <div>
            Добавьте каналы YouTube или импортируйте Google Takeout CSV во вкладке «Подписки»,
            либо войдите в Google-аккаунт в «Настройках» для облачной синхронизации.
          </div>
          <button className="btn btn-primary" onClick={onGoToSubscriptions}>
            Перейти к подпискам
          </button>
        </div>
      ) : enriched.length === 0 ? (
        <div className="empty-box">
          <div>Нет видео под выбранный фильтр. Попробуйте обновить ленту.</div>
        </div>
      ) : (
        <div className="video-grid">
          {enriched.map((v) => (
            <VideoCard
              key={v.id}
              video={v}
              isInWatchLater={watchLaterIds.has(v.id)}
              isDownloaded={downloadedIds.has(v.id)}
              watchedThresholdPercent={settings.watchedThresholdPercent}
              watchedDisplayMode={settings.watchedDisplayMode}
              onPlay={onPlay}
              onOpenMpv={onOpenMpv}
              onToggleWatchLater={onToggleWatchLater}
              onDownload={onDownload}
              onAddToPlaylist={onAddToPlaylist}
            />
          ))}
        </div>
      )}
    </div>
  );
}
