import { Search } from "lucide-react";
import { useState } from "react";
import { VideoCard } from "../components/VideoCard";
import { isTauriRuntime, searchYouTube } from "../services/tauriBridge";
import type { AppSettings, VideoItem } from "../types/models";

interface SearchViewProps {
  initialQuery: string;
  searchHistory: string[];
  watchLaterIds: Set<string>;
  downloadedIds: Set<string>;
  settings: AppSettings;
  onAddSearchHistory: (q: string) => void;
  onPlay: (v: VideoItem) => void;
  onOpenMpv: (v: VideoItem) => void;
  onToggleWatchLater: (v: VideoItem) => void;
  onDownload: (v: VideoItem) => void;
  onAddToPlaylist: (v: VideoItem) => void;
}

export function SearchView({
  initialQuery,
  searchHistory,
  watchLaterIds,
  downloadedIds,
  settings,
  onAddSearchHistory,
  onPlay,
  onOpenMpv,
  onToggleWatchLater,
  onDownload,
  onAddToPlaylist,
}: SearchViewProps) {
  const [query, setQuery] = useState(initialQuery);
  const [hideShorts, setHideShorts] = useState(true);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [results, setResults] = useState<VideoItem[]>([]);

  const executeSearch = async (text: string) => {
    const clean = text.trim();
    if (!clean) return;
    setQuery(clean);
    onAddSearchHistory(clean);
    if (!isTauriRuntime()) {
      setError("Поиск через yt-dlp доступен в запущенном приложении Tauri.");
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const res = await searchYouTube(clean, hideShorts, 28);
      setResults(res.videos);
    } catch (e: any) {
      setError(e?.message || String(e));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div>
      <div className="page-header">
        <h1 className="page-title">Поиск YouTube</h1>
      </div>

      <form
        className="card-panel"
        onSubmit={(e) => {
          e.preventDefault();
          executeSearch(query);
        }}
        style={{ display: "flex", gap: 10, alignItems: "center", flexWrap: "wrap" }}
      >
        <input
          style={{ flex: 1, minWidth: 240 }}
          placeholder="Запрос или прямая ссылка на видео YouTube..."
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
        <label style={{ display: "inline-flex", alignItems: "center", gap: 6, fontSize: 13 }}>
          <input
            type="checkbox"
            checked={hideShorts}
            onChange={(e) => setHideShorts(e.target.checked)}
          />
          Скрывать Shorts
        </label>
        <button className="btn btn-primary" type="submit" disabled={loading || !query.trim()}>
          <Search size={15} />
          {loading ? "Поиск..." : "Найти"}
        </button>
      </form>

      {searchHistory.length > 0 && (
        <div className="chips-row">
          {searchHistory.slice(0, 10).map((item) => (
            <button key={item} className="chip" onClick={() => executeSearch(item)}>
              {item}
            </button>
          ))}
        </div>
      )}

      {error && <div className="banner-error" style={{ marginBottom: 14 }}>{error}</div>}

      {results.length === 0 && !loading ? (
        <div className="empty-box">
          <div>Введите запрос или вставьте ссылку на ролик YouTube.</div>
        </div>
      ) : (
        <div className="video-grid">
          {results.map((v) => (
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
