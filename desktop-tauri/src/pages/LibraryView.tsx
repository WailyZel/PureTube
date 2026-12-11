import {
  Bookmark,
  FolderOpen,
  History,
  ListVideo,
  MonitorPlay,
  Play,
  Plus,
  Sparkles,
  Trash2,
  X,
} from "lucide-react";
import { useMemo, useState } from "react";
import { VideoCard } from "../components/VideoCard";
import { SMART_COLLECTION_TEMPLATES, evaluateSmartCollection } from "../services/smartCollections";
import { getPlaylistVideos, openInMpv, openPathInShell } from "../services/tauriBridge";
import {
  formatBytes,
  type AppSettings,
  type ChannelItem,
  type DownloadEntry,
  type LibrarySubTab,
  type PlaylistItem,
  type SmartCollectionRule,
  type SmartSourceScope,
  type SmartWatchFilter,
  type VideoItem,
} from "../types/models";

interface LibraryViewProps {
  subTab: LibrarySubTab;
  onChangeSubTab: (t: LibrarySubTab) => void;
  smartCollections: SmartCollectionRule[];
  playlists: PlaylistItem[];
  watchLater: VideoItem[];
  history: VideoItem[];
  downloads: DownloadEntry[];
  feedVideos: VideoItem[];
  channels: ChannelItem[];
  settings: AppSettings;
  onSaveSmartCollection: (rule: SmartCollectionRule) => void;
  onDeleteSmartCollection: (syncId: string) => void;
  onCreatePlaylist: (title: string, initialVideos?: VideoItem[]) => void;
  onDeletePlaylist: (syncId: string) => void;
  onRemoveFromPlaylist: (playlistSyncId: string, videoId: string) => void;
  onCancelDownload: (id: string) => void;
  onDeleteDownload: (entry: DownloadEntry) => void;
  onClearHistory: () => void;
  onPlay: (v: VideoItem) => void;
  onOpenMpv: (v: VideoItem) => void;
  onToggleWatchLater: (v: VideoItem) => void;
  onDownload: (v: VideoItem) => void;
  onAddToPlaylist: (v: VideoItem) => void;
}

export function LibraryView({
  subTab,
  onChangeSubTab,
  smartCollections,
  playlists,
  watchLater,
  history,
  downloads,
  feedVideos,
  channels,
  settings,
  onSaveSmartCollection,
  onDeleteSmartCollection,
  onCreatePlaylist,
  onDeletePlaylist,
  onRemoveFromPlaylist,
  onCancelDownload,
  onDeleteDownload,
  onClearHistory,
  onPlay,
  onOpenMpv,
  onToggleWatchLater,
  onDownload,
  onAddToPlaylist,
}: LibraryViewProps) {
  const [selectedCollectionId, setSelectedCollectionId] = useState<string | null>(null);
  const [showCollectionForm, setShowCollectionForm] = useState(false);
  const [scTitle, setScTitle] = useState("");
  const [scDesc, setScDesc] = useState("");
  const [scKeywords, setScKeywords] = useState("");
  const [scChannel, setScChannel] = useState("");
  const [scWatch, setScWatch] = useState<SmartWatchFilter>("ANY");
  const [scScope, setScScope] = useState<SmartSourceScope>("ALL_LOCAL");

  const [newPlTitle, setNewPlTitle] = useState("");
  const [ytPlUrl, setYtPlUrl] = useState("");
  const [plBusy, setPlBusy] = useState(false);
  const [plError, setPlError] = useState<string | null>(null);
  const [openPlaylistId, setOpenPlaylistId] = useState<string | null>(null);

  const watchLaterIds = useMemo(() => new Set(watchLater.map((v) => v.id)), [watchLater]);
  const downloadedIds = useMemo(
    () => new Set(downloads.filter((d) => d.status === "Completed").map((d) => d.videoId)),
    [downloads]
  );
  const subscribedIds = useMemo(() => new Set(channels.map((c) => c.id)), [channels]);

  const allVideos = useMemo(() => {
    const map = new Map<string, VideoItem>();
    for (const v of [...history, ...watchLater, ...feedVideos]) {
      if (!map.has(v.id)) map.set(v.id, v);
    }
    return Array.from(map.values());
  }, [history, watchLater, feedVideos]);

  const evaluatedCollections = useMemo(() => {
    const threshold = Math.max(0.5, Math.min(0.99, settings.watchedThresholdPercent / 100));
    return smartCollections.map((rule) => ({
      rule,
      videos: evaluateSmartCollection(rule, allVideos, subscribedIds, watchLaterIds, threshold),
    }));
  }, [smartCollections, allVideos, subscribedIds, watchLaterIds, settings.watchedThresholdPercent]);

  const activeCollection = evaluatedCollections.find((c) => c.rule.syncId === selectedCollectionId);
  const activePlaylist = playlists.find((p) => p.syncId === openPlaylistId);

  const handleCreateRule = (e: React.FormEvent) => {
    e.preventDefault();
    if (!scTitle.trim()) return;
    const now = Date.now();
    onSaveSmartCollection({
      syncId: `sc_${now}`,
      title: scTitle.trim(),
      description: scDesc.trim(),
      keywords: scKeywords
        .split(",")
        .map((k) => k.trim())
        .filter(Boolean),
      channelFilter: scChannel.trim(),
      watchFilter: scWatch,
      sourceScope: scScope,
      minDurationMin: 0,
      maxDurationMin: 0,
      isPinned: true,
      createdAt: now,
      updatedAt: now,
    });
    setScTitle("");
    setScDesc("");
    setScKeywords("");
    setScChannel("");
    setShowCollectionForm(false);
  };

  const handleImportYtPlaylist = async () => {
    if (!ytPlUrl.trim()) return;
    setPlBusy(true);
    setPlError(null);
    try {
      const res = await getPlaylistVideos(ytPlUrl.trim());
      onCreatePlaylist(res.title, res.videos);
      setYtPlUrl("");
    } catch (e: any) {
      setPlError(e?.message || String(e));
    } finally {
      setPlBusy(false);
    }
  };

  return (
    <div>
      <div className="page-header">
        <h1 className="page-title">Библиотека</h1>
      </div>

      <div className="chips-row">
        <button
          className={`chip ${subTab === "collections" ? "active" : ""}`}
          onClick={() => onChangeSubTab("collections")}
        >
          <Sparkles size={13} style={{ marginRight: 6, verticalAlign: "-2px" }} />
          Умные коллекции ({smartCollections.length})
        </button>
        <button
          className={`chip ${subTab === "downloads" ? "active" : ""}`}
          onClick={() => onChangeSubTab("downloads")}
        >
          Скачанные ({downloads.length})
        </button>
        <button
          className={`chip ${subTab === "playlists" ? "active" : ""}`}
          onClick={() => onChangeSubTab("playlists")}
        >
          <ListVideo size={13} style={{ marginRight: 6, verticalAlign: "-2px" }} />
          Плейлисты ({playlists.length})
        </button>
        <button
          className={`chip ${subTab === "watchLater" ? "active" : ""}`}
          onClick={() => onChangeSubTab("watchLater")}
        >
          <Bookmark size={13} style={{ marginRight: 6, verticalAlign: "-2px" }} />
          Смотреть позже ({watchLater.length})
        </button>
        <button
          className={`chip ${subTab === "history" ? "active" : ""}`}
          onClick={() => onChangeSubTab("history")}
        >
          <History size={13} style={{ marginRight: 6, verticalAlign: "-2px" }} />
          История ({history.length})
        </button>
      </div>

      {subTab === "collections" && (
        <div>
          <div style={{ display: "flex", flexWrap: "wrap", gap: 8, marginBottom: 14 }}>
            <button
              className="btn btn-primary"
              onClick={() => setShowCollectionForm((v) => !v)}
            >
              <Plus size={15} />
              Новая умная коллекция
            </button>
            {SMART_COLLECTION_TEMPLATES.map((tpl) => (
              <button
                key={tpl.label}
                className="btn btn-secondary"
                onClick={() => {
                  const now = Date.now();
                  onSaveSmartCollection({
                    syncId: `sc_${now}_${Math.random().toString(36).slice(2, 6)}`,
                    title: tpl.title,
                    description: tpl.description,
                    keywords: tpl.keywords,
                    channelFilter: tpl.channelFilter || "",
                    watchFilter: tpl.watchFilter || "ANY",
                    sourceScope: tpl.sourceScope || "ALL_LOCAL",
                    minDurationMin: tpl.minDurationMin || 0,
                    maxDurationMin: 0,
                    isPinned: true,
                    createdAt: now,
                    updatedAt: now,
                  });
                }}
              >
                + {tpl.label}
              </button>
            ))}
          </div>

          {showCollectionForm && (
            <form className="card-panel" onSubmit={handleCreateRule} style={{ display: "grid", gap: 10 }}>
              <input
                placeholder="Название коллекции (например: Rust и CachyOS)"
                value={scTitle}
                onChange={(e) => setScTitle(e.target.value)}
                required
              />
              <input
                placeholder="Ключевые слова через запятую (rust, linux, cosmic)"
                value={scKeywords}
                onChange={(e) => setScKeywords(e.target.value)}
              />
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr 1fr", gap: 10 }}>
                <input
                  placeholder="Фильтр по автору (опционально)"
                  value={scChannel}
                  onChange={(e) => setScChannel(e.target.value)}
                />
                <select value={scWatch} onChange={(e) => setScWatch(e.target.value as SmartWatchFilter)}>
                  <option value="ANY">Любой статус</option>
                  <option value="UNWATCHED_ONLY">Непросмотренные</option>
                  <option value="IN_PROGRESS">Недосмотренные</option>
                  <option value="WATCHED_ONLY">Просмотренные</option>
                </select>
                <select value={scScope} onChange={(e) => setScScope(e.target.value as SmartSourceScope)}>
                  <option value="ALL_LOCAL">Все источники</option>
                  <option value="SUBSCRIPTIONS_ONLY">Только подписки</option>
                  <option value="WATCH_LATER_ONLY">Смотреть позже</option>
                </select>
              </div>
              <input
                placeholder="Описание (опционально)"
                value={scDesc}
                onChange={(e) => setScDesc(e.target.value)}
              />
              <div style={{ display: "flex", gap: 8, justifyContent: "flex-end" }}>
                <button type="button" className="btn btn-secondary" onClick={() => setShowCollectionForm(false)}>
                  Отмена
                </button>
                <button type="submit" className="btn btn-primary">
                  Создать правило
                </button>
              </div>
            </form>
          )}

          {evaluatedCollections.length === 0 ? (
            <div className="empty-box">
              <div>Создайте правило или выберите готовый шаблон выше.</div>
            </div>
          ) : (
            <div
              style={{
                display: "grid",
                gridTemplateColumns: "repeat(auto-fill, minmax(280px, 1fr))",
                gap: 12,
                marginBottom: 20,
              }}
            >
              {evaluatedCollections.map(({ rule, videos }) => (
                <div
                  key={rule.syncId}
                  className="card-panel"
                  style={{
                    marginBottom: 0,
                    cursor: "pointer",
                    borderColor:
                      selectedCollectionId === rule.syncId ? "var(--accent)" : undefined,
                  }}
                  onClick={() => setSelectedCollectionId(rule.syncId)}
                >
                  <div style={{ display: "flex", justifyContent: "space-between", alignItems: "start", gap: 8 }}>
                    <div style={{ fontWeight: 700 }}>{rule.title}</div>
                    <button
                      className="icon-btn"
                      onClick={(e) => {
                        e.stopPropagation();
                        onDeleteSmartCollection(rule.syncId);
                      }}
                    >
                      <Trash2 size={15} />
                    </button>
                  </div>
                  {rule.description && (
                    <div style={{ fontSize: 12, color: "var(--text-muted)", marginTop: 4 }}>
                      {rule.description}
                    </div>
                  )}
                  <div style={{ fontSize: 12, color: "var(--accent)", fontWeight: 600, marginTop: 10 }}>
                    Найдено видео: {videos.length}
                  </div>
                </div>
              ))}
            </div>
          )}

          {activeCollection && (
            <div>
              <h3 style={{ margin: "12px 0" }}>
                {activeCollection.rule.title} ({activeCollection.videos.length})
              </h3>
              <div className="video-grid">
                {activeCollection.videos.map((v) => (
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
            </div>
          )}
        </div>
      )}

      {subTab === "downloads" && (
        <div>
          {downloads.length === 0 ? (
            <div className="empty-box">
              <div>Скачанных видео пока нет. Нажмите иконку загрузки на любой карточке.</div>
            </div>
          ) : (
            <div style={{ display: "grid", gap: 10 }}>
              {downloads.map((d) => (
                <div
                  key={d.id}
                  className="card-panel"
                  style={{
                    marginBottom: 0,
                    display: "flex",
                    alignItems: "center",
                    gap: 14,
                    flexWrap: "wrap",
                  }}
                >
                  <div style={{ flex: 1, minWidth: 240 }}>
                    <div style={{ fontWeight: 600 }}>{d.title}</div>
                    <div style={{ fontSize: 12, color: "var(--text-muted)", marginTop: 4 }}>
                      {d.channelName} • {d.status === "Downloading"
                        ? `${d.progress.toFixed(1)}% ${d.speedText} ${d.etaText ? `• ETA ${d.etaText}` : ""}`
                        : d.status === "Completed"
                        ? `Готово ${d.fileSizeBytes ? `• ${formatBytes(d.fileSizeBytes)}` : ""}`
                        : d.status === "Cancelled"
                        ? "Отменено"
                        : `Ошибка: ${d.error || "неизвестно"}`}
                    </div>
                    {d.status === "Downloading" && (
                      <div
                        style={{
                          marginTop: 8,
                          height: 6,
                          borderRadius: 999,
                          background: "var(--surface-2)",
                          overflow: "hidden",
                        }}
                      >
                        <div
                          style={{
                            width: `${d.progress}%`,
                            height: "100%",
                            background: "var(--accent)",
                          }}
                        />
                      </div>
                    )}
                  </div>

                  <div style={{ display: "flex", gap: 6 }}>
                    {d.status === "Downloading" ? (
                      <button className="btn btn-danger" onClick={() => onCancelDownload(d.id)}>
                        <X size={14} />
                        Отмена
                      </button>
                    ) : (
                      <>
                        {d.filePath && (
                          <>
                            <button
                              className="btn btn-primary"
                              onClick={() =>
                                onPlay({
                                  id: d.videoId,
                                  title: d.title,
                                  url: d.url,
                                  thumbnailUrl: d.thumbnailUrl,
                                  durationSec: d.durationSec,
                                  viewCount: -1,
                                  uploadedAtText: "",
                                  uploadedAtEpoch: d.createdAt,
                                  channelId: "",
                                  channelName: d.channelName,
                                  channelUrl: "",
                                  channelAvatarUrl: "",
                                  isShort: false,
                                  watchedPositionSec: 0,
                                  isWatched: false,
                                  isDownloaded: true,
                                  isInWatchLater: false,
                                  downloadedFilePath: d.filePath,
                                  sourceType: "download",
                                  description: "",
                                })
                              }
                            >
                              <Play size={14} />
                              Открыть
                            </button>
                            <button
                              className="btn btn-secondary"
                              onClick={() => openInMpv(d.filePath!, d.title).catch(() => {})}
                              title="Открыть в mpv"
                            >
                              <MonitorPlay size={14} />
                            </button>
                            <button
                              className="btn btn-secondary"
                              onClick={() => openPathInShell(d.filePath!).catch(() => {})}
                              title="Открыть папку"
                            >
                              <FolderOpen size={14} />
                            </button>
                          </>
                        )}
                        <button className="icon-btn" onClick={() => onDeleteDownload(d)}>
                          <Trash2 size={15} />
                        </button>
                      </>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {subTab === "playlists" && (
        <div>
          <div
            className="card-panel"
            style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 12 }}
          >
            <div style={{ display: "flex", gap: 8 }}>
              <input
                style={{ flex: 1 }}
                placeholder="Название нового плейлиста..."
                value={newPlTitle}
                onChange={(e) => setNewPlTitle(e.target.value)}
              />
              <button
                className="btn btn-primary"
                onClick={() => {
                  if (!newPlTitle.trim()) return;
                  onCreatePlaylist(newPlTitle.trim());
                  setNewPlTitle("");
                }}
              >
                Создать
              </button>
            </div>
            <div style={{ display: "flex", gap: 8 }}>
              <input
                style={{ flex: 1 }}
                placeholder="Импорт публичного плейлиста YouTube (URL)..."
                value={ytPlUrl}
                onChange={(e) => setYtPlUrl(e.target.value)}
              />
              <button className="btn btn-secondary" onClick={handleImportYtPlaylist} disabled={plBusy}>
                {plBusy ? "Импорт..." : "Импорт"}
              </button>
            </div>
          </div>

          {plError && <div className="banner-error" style={{ marginBottom: 14 }}>{plError}</div>}

          {playlists.length === 0 ? (
            <div className="empty-box">
              <div>Плейлистов пока нет.</div>
            </div>
          ) : (
            <div
              style={{
                display: "grid",
                gridTemplateColumns: "repeat(auto-fill, minmax(260px, 1fr))",
                gap: 12,
                marginBottom: 20,
              }}
            >
              {playlists.map((pl) => (
                <div
                  key={pl.syncId}
                  className="card-panel"
                  style={{
                    marginBottom: 0,
                    cursor: "pointer",
                    borderColor: openPlaylistId === pl.syncId ? "var(--accent)" : undefined,
                  }}
                  onClick={() => setOpenPlaylistId(pl.syncId)}
                >
                  <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
                    <div style={{ fontWeight: 700 }}>{pl.title}</div>
                    <button
                      className="icon-btn"
                      onClick={(e) => {
                        e.stopPropagation();
                        onDeletePlaylist(pl.syncId);
                      }}
                    >
                      <Trash2 size={15} />
                    </button>
                  </div>
                  <div style={{ fontSize: 12, color: "var(--text-muted)", marginTop: 6 }}>
                    Видео: {pl.videoIds.length}
                  </div>
                </div>
              ))}
            </div>
          )}

          {activePlaylist && (
            <div>
              <h3 style={{ margin: "12px 0" }}>
                {activePlaylist.title} ({activePlaylist.videoIds.length})
              </h3>
              <div className="video-grid">
                {activePlaylist.videoIds
                  .map((id) => allVideos.find((v) => v.id === id))
                  .filter((v): v is VideoItem => Boolean(v))
                  .map((v) => (
                    <div key={v.id} style={{ position: "relative" }}>
                      <VideoCard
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
                      <button
                        className="btn btn-danger"
                        style={{ marginTop: 6, width: "100%", fontSize: 12 }}
                        onClick={() => onRemoveFromPlaylist(activePlaylist.syncId, v.id)}
                      >
                        Убрать из плейлиста
                      </button>
                    </div>
                  ))}
              </div>
            </div>
          )}
        </div>
      )}

      {subTab === "watchLater" && (
        watchLater.length === 0 ? (
          <div className="empty-box">
            <div>Список «Смотреть позже» пуст.</div>
          </div>
        ) : (
          <div className="video-grid">
            {watchLater.map((v) => (
              <VideoCard
                key={v.id}
                video={v}
                isInWatchLater={true}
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
        )
      )}

      {subTab === "history" && (
        <div>
          {history.length > 0 && (
            <div style={{ display: "flex", justifyContent: "flex-end", marginBottom: 12 }}>
              <button className="btn btn-danger" onClick={onClearHistory}>
                <Trash2 size={14} />
                Очистить историю
              </button>
            </div>
          )}
          {history.length === 0 ? (
            <div className="empty-box">
              <div>История просмотров пуста.</div>
            </div>
          ) : (
            <div className="video-grid">
              {history.map((v) => (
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
      )}
    </div>
  );
}
