import type { User } from "firebase/auth";
import {
  Cloud,
  FolderHeart,
  Home,
  Search,
  Settings as SettingsIcon,
  Tv,
  X,
} from "lucide-react";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { PlayerModal } from "./components/PlayerModal";
import { HomeView } from "./pages/HomeView";
import { LibraryView } from "./pages/LibraryView";
import { SearchView } from "./pages/SearchView";
import { SettingsView } from "./pages/SettingsView";
import { SubscriptionsView } from "./pages/SubscriptionsView";
import {
  DesktopCloudSync,
  safeDocId,
  subscribeAuthState,
} from "./services/firebase";
import {
  loadLocalStore,
  mergeBackupIntoStore,
  saveLocalStore,
  type LocalStoreSnapshot,
} from "./services/storage";
import {
  cancelDownload,
  getChannelFeed,
  isTauriRuntime,
  listenDownloadProgress,
  openInMpv,
  removeLocalFile,
  startDownload,
} from "./services/tauriBridge";
import {
  ACCENT_PRESETS,
  type AppSettings,
  type ChannelItem,
  type CloudSyncStatus,
  type CloudUserInfo,
  type DownloadEntry,
  type LibrarySubTab,
  type NavTab,
  type PlaylistItem,
  type SmartCollectionRule,
  type VideoItem,
} from "./types/models";

export function App() {
  const [store, setStore] = useState<LocalStoreSnapshot>(() => loadLocalStore());
  const storeRef = useRef(store);
  storeRef.current = store;

  const [tab, setTab] = useState<NavTab>("home");
  const [libSubTab, setLibSubTab] = useState<LibrarySubTab>("collections");
  const [quickSearch, setQuickSearch] = useState("");
  const [searchSeed, setSearchSeed] = useState("");
  const [isRefreshingFeed, setIsRefreshingFeed] = useState(false);

  const [activeVideo, setActiveVideo] = useState<VideoItem | null>(null);
  const [playlistTargetVideo, setPlaylistTargetVideo] = useState<VideoItem | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  const [userInfo, setUserInfo] = useState<CloudUserInfo | null>(null);
  const rawUserRef = useRef<User | null>(null);
  const [syncStatus, setSyncStatus] = useState<CloudSyncStatus>({ state: "idle" });
  const cloudSyncRef = useRef(new DesktopCloudSync());

  const showToast = useCallback((msg: string) => {
    setToast(msg);
    window.setTimeout(() => {
      setToast((cur) => (cur === msg ? null : cur));
    }, 3200);
  }, []);

  const updateStore = useCallback(
    (updater: (prev: LocalStoreSnapshot) => LocalStoreSnapshot) => {
      setStore((prev) => {
        const next = updater(prev);
        saveLocalStore(next);
        return next;
      });
    },
    []
  );

  // Apply dynamic theme & accent CSS variables
  useEffect(() => {
    const { themeMode, accentPreset } = store.settings;
    const prefersLight =
      typeof window !== "undefined" &&
      window.matchMedia?.("(prefers-color-scheme: light)").matches;
    const isLight = themeMode === "LIGHT" || (themeMode === "SYSTEM" && prefersLight);

    const palette =
      themeMode === "OLED"
        ? {
            bg: "#000000",
            surface: "#0a0a0c",
            surface2: "#141418",
            hover: "#1e1e24",
            border: "#25252d",
            text: "#f8fafc",
            muted: "#94a3b8",
          }
        : themeMode === "MIDNIGHT"
        ? {
            bg: "#08101e",
            surface: "#0f192d",
            surface2: "#16233d",
            hover: "#1f3052",
            border: "#263a61",
            text: "#f1f5f9",
            muted: "#93a7c7",
          }
        : isLight
        ? {
            bg: "#f4f6f9",
            surface: "#ffffff",
            surface2: "#eef2f6",
            hover: "#e2e8f0",
            border: "#d8e0ea",
            text: "#0f172a",
            muted: "#475569",
          }
        : {
            bg: "#0f1117",
            surface: "#171b24",
            surface2: "#1f2532",
            hover: "#262e3e",
            border: "#2a3244",
            text: "#f1f5f9",
            muted: "#94a3b8",
          };

    const accent = ACCENT_PRESETS[accentPreset] ?? ACCENT_PRESETS.CORAL;
    const hex = isLight ? accent.lightHex : accent.darkHex;

    const root = document.documentElement.style;
    root.setProperty("--bg", palette.bg);
    root.setProperty("--surface", palette.surface);
    root.setProperty("--surface-2", palette.surface2);
    root.setProperty("--surface-hover", palette.hover);
    root.setProperty("--border", palette.border);
    root.setProperty("--text", palette.text);
    root.setProperty("--text-muted", palette.muted);
    root.setProperty("--accent", hex);
    root.setProperty("--accent-soft", `${hex}28`);
  }, [store.settings.themeMode, store.settings.accentPreset]);

  // Listen to Firebase Auth & start Firestore sync
  useEffect(() => {
    const unsub = subscribeAuthState((info, rawUser) => {
      setUserInfo(info);
      rawUserRef.current = rawUser;
      if (rawUser) {
        cloudSyncRef.current.syncNow(
          rawUser,
          () => storeRef.current,
          updateStore,
          setSyncStatus
        );
      } else {
        cloudSyncRef.current.stop();
        setSyncStatus({ state: "idle" });
      }
    });
    return () => {
      unsub();
      cloudSyncRef.current.stop();
    };
  }, [updateStore]);

  // Listen to Rust yt-dlp download progress events
  useEffect(() => {
    if (!isTauriRuntime()) return;
    let unlisten: (() => void) | null = null;
    listenDownloadProgress((ev) => {
      updateStore((prev) => ({
        ...prev,
        downloads: prev.downloads.map((d) =>
          d.id === ev.id
            ? {
                ...d,
                status: ev.status,
                progress: ev.progress,
                speedText: ev.speedText,
                etaText: ev.etaText,
                filePath: ev.filePath ?? d.filePath,
                fileSizeBytes: ev.fileSizeBytes || d.fileSizeBytes,
                error: ev.error ?? undefined,
              }
            : d
        ),
      }));
    })
      .then((fn) => {
        unlisten = fn;
      })
      .catch(() => {});

    return () => {
      if (unlisten) unlisten();
    };
  }, [updateStore]);

  const watchLaterIds = useMemo(
    () => new Set(store.watchLater.map((v) => v.id)),
    [store.watchLater]
  );
  const subscribedIds = useMemo(
    () => new Set(store.channels.map((c) => c.id)),
    [store.channels]
  );
  const downloadedMap = useMemo(() => {
    const m = new Map<string, string>();
    for (const d of store.downloads) {
      if (d.status === "Completed" && d.filePath) {
        m.set(d.videoId, d.filePath);
      }
    }
    return m;
  }, [store.downloads]);
  const downloadedIds = useMemo(() => new Set(downloadedMap.keys()), [downloadedMap]);

  const handleRefreshFeed = useCallback(async () => {
    if (!isTauriRuntime() || storeRef.current.channels.length === 0) return;
    setIsRefreshingFeed(true);
    try {
      const urls = storeRef.current.channels.map((c) => c.url).filter(Boolean);
      const feed = await getChannelFeed(urls);
      updateStore((prev) => ({ ...prev, feedVideos: feed }));
      showToast(`Лента обновлена: ${feed.length} видео`);
    } catch (e: any) {
      showToast(e?.message || "Не удалось обновить ленту");
    } finally {
      setIsRefreshingFeed(false);
    }
  }, [updateStore, showToast]);

  const handleSubscribeChannel = (ch: ChannelItem, recentVideos: VideoItem[]) => {
    updateStore((prev) => {
      const exists = prev.channels.some((c) => c.id === ch.id);
      const nextChannels = exists
        ? prev.channels.map((c) => (c.id === ch.id ? ch : c))
        : [ch, ...prev.channels];
      const mergedFeed = new Map(prev.feedVideos.map((v) => [v.id, v]));
      for (const v of recentVideos) mergedFeed.set(v.id, v);
      return {
        ...prev,
        channels: nextChannels,
        feedVideos: Array.from(mergedFeed.values()).sort(
          (a, b) => b.uploadedAtEpoch - a.uploadedAtEpoch
        ),
      };
    });
    if (userInfo) cloudSyncRef.current.pushChannel(userInfo.uid, ch).catch(() => {});
  };

  const handleUnsubscribe = (channelId: string) => {
    updateStore((prev) => ({
      ...prev,
      channels: prev.channels.filter((c) => c.id !== channelId),
      feedVideos: prev.feedVideos.filter((v) => v.channelId !== channelId),
    }));
    if (userInfo) cloudSyncRef.current.deleteChannel(userInfo.uid, channelId).catch(() => {});
  };

  const handleToggleBell = (channelId: string) => {
    let updated: ChannelItem | null = null;
    updateStore((prev) => ({
      ...prev,
      channels: prev.channels.map((c) => {
        if (c.id !== channelId) return c;
        updated = { ...c, notificationsEnabled: !c.notificationsEnabled };
        return updated;
      }),
    }));
    if (userInfo && updated) {
      cloudSyncRef.current.pushChannel(userInfo.uid, updated).catch(() => {});
    }
  };

  const handleToggleSubscribeFromVideo = (v: VideoItem) => {
    const cid = safeDocId(v.channelId || v.channelName);
    if (subscribedIds.has(cid)) {
      handleUnsubscribe(cid);
    } else {
      const ch: ChannelItem = {
        id: cid,
        rawId: v.channelId || cid,
        name: v.channelName || "Канал",
        url: v.channelUrl || `https://www.youtube.com/channel/${v.channelId}`,
        avatarUrl: v.channelAvatarUrl || "",
        subscriberCount: -1,
        notificationsEnabled: true,
        subscribedAt: Date.now(),
      };
      handleSubscribeChannel(ch, []);
    }
  };

  const handleToggleWatchLater = (v: VideoItem) => {
    const isAlready = watchLaterIds.has(v.id);
    if (isAlready) {
      updateStore((prev) => ({
        ...prev,
        watchLater: prev.watchLater.filter((x) => x.id !== v.id),
      }));
      if (userInfo) cloudSyncRef.current.deleteWatchLater(userInfo.uid, v.id).catch(() => {});
      showToast("Удалено из «Смотреть позже»");
    } else {
      const item: VideoItem = { ...v, isInWatchLater: true, addedAt: Date.now() };
      updateStore((prev) => ({
        ...prev,
        watchLater: [item, ...prev.watchLater.filter((x) => x.id !== v.id)],
      }));
      if (userInfo) cloudSyncRef.current.pushWatchLater(userInfo.uid, item).catch(() => {});
      showToast("Добавлено в «Смотреть позже»");
    }
  };

  const handleProgressUpdate = (v: VideoItem, positionSec: number, completed: boolean) => {
    const updated: VideoItem = {
      ...v,
      watchedPositionSec: positionSec,
      isWatched: completed,
      watchedAt: Date.now(),
      watchCount: (v.watchCount ?? 0) + 1,
    };
    updateStore((prev) => ({
      ...prev,
      history: [updated, ...prev.history.filter((x) => x.id !== v.id)].slice(0, 200),
    }));
    if (userInfo) {
      cloudSyncRef.current.pushHistory(userInfo.uid, updated).catch(() => {});
    }
  };

  const handleStartDownload = async (v: VideoItem) => {
    if (!isTauriRuntime()) {
      showToast("Скачивание доступно только в desktop-приложении Tauri.");
      return;
    }
    const id = `dl_${v.id}_${Date.now()}`;
    const entry: DownloadEntry = {
      id,
      videoId: v.id,
      title: v.title,
      channelName: v.channelName,
      thumbnailUrl: v.thumbnailUrl,
      url: v.url || `https://www.youtube.com/watch?v=${v.id}`,
      quality: store.settings.defaultDownloadQuality,
      status: "Downloading",
      progress: 0,
      speedText: "",
      etaText: "",
      fileSizeBytes: 0,
      durationSec: v.durationSec,
      createdAt: Date.now(),
    };
    updateStore((prev) => ({
      ...prev,
      downloads: [entry, ...prev.downloads],
    }));
    showToast(`Загрузка начата: ${v.title}`);
    try {
      await startDownload({
        downloadId: id,
        videoId: v.id,
        videoUrl: entry.url,
        title: v.title,
        quality: store.settings.defaultDownloadQuality,
        preferOriginalAudio: store.settings.preferOriginalAudio,
        outputDir: store.settings.downloadDirectoryPath || undefined,
      });
    } catch (e: any) {
      updateStore((prev) => ({
        ...prev,
        downloads: prev.downloads.map((d) =>
          d.id === id ? { ...d, status: "Failed", error: e?.message || String(e) } : d
        ),
      }));
    }
  };

  const handleOpenMpv = (v: VideoItem) => {
    const target =
      downloadedMap.get(v.id) ||
      v.downloadedFilePath ||
      v.url ||
      `https://www.youtube.com/watch?v=${v.id}`;
    openInMpv(target, v.title, v.watchedPositionSec).catch((e) =>
      showToast(e?.message || "Не удалось запустить mpv")
    );
  };

  const handlePlay = (v: VideoItem) => {
    const localFile = downloadedMap.get(v.id);
    setActiveVideo(localFile ? { ...v, downloadedFilePath: localFile, isDownloaded: true } : v);
  };

  const handleUpdateSettings = (patch: Partial<AppSettings>) => {
    let nextSettings: AppSettings = store.settings;
    updateStore((prev) => {
      nextSettings = { ...prev.settings, ...patch };
      return { ...prev, settings: nextSettings };
    });
    if (userInfo) {
      cloudSyncRef.current.pushSettings(userInfo.uid, nextSettings).catch(() => {});
    }
  };

  const handleSaveSmartCollection = (rule: SmartCollectionRule) => {
    updateStore((prev) => ({
      ...prev,
      smartCollections: [
        rule,
        ...prev.smartCollections.filter((r) => r.syncId !== rule.syncId),
      ],
    }));
    if (userInfo) {
      cloudSyncRef.current.pushSmartCollection(userInfo.uid, rule).catch(() => {});
    }
  };

  const handleDeleteSmartCollection = (syncId: string) => {
    updateStore((prev) => ({
      ...prev,
      smartCollections: prev.smartCollections.filter((r) => r.syncId !== syncId),
    }));
    if (userInfo) {
      cloudSyncRef.current.deleteSmartCollection(userInfo.uid, syncId).catch(() => {});
    }
  };

  const handleCreatePlaylist = (title: string, initialVideos: VideoItem[] = []) => {
    const now = Date.now();
    const pl: PlaylistItem = {
      syncId: `pl_${now}`,
      title,
      videoIds: initialVideos.map((v) => v.id),
      previewThumbnailUrl: initialVideos[0]?.thumbnailUrl,
      createdAt: now,
      updatedAt: now,
    };
    updateStore((prev) => {
      const merged = new Map(prev.feedVideos.map((v) => [v.id, v]));
      for (const v of initialVideos) merged.set(v.id, v);
      return {
        ...prev,
        playlists: [pl, ...prev.playlists],
        feedVideos: Array.from(merged.values()),
      };
    });
    if (userInfo) {
      cloudSyncRef.current
        .pushPlaylist(userInfo.uid, pl, [...storeRef.current.feedVideos, ...initialVideos])
        .catch(() => {});
    }
    showToast(`Плейлист «${title}» создан`);
  };

  const handleAddVideoToPlaylist = (playlistSyncId: string, video: VideoItem) => {
    let updatedPl: PlaylistItem | null = null;
    updateStore((prev) => {
      const mergedFeed = prev.feedVideos.some((x) => x.id === video.id)
        ? prev.feedVideos
        : [video, ...prev.feedVideos];
      return {
        ...prev,
        feedVideos: mergedFeed,
        playlists: prev.playlists.map((pl) => {
          if (pl.syncId !== playlistSyncId) return pl;
          if (pl.videoIds.includes(video.id)) {
            updatedPl = pl;
            return pl;
          }
          updatedPl = {
            ...pl,
            videoIds: [...pl.videoIds, video.id],
            previewThumbnailUrl: pl.previewThumbnailUrl || video.thumbnailUrl,
            updatedAt: Date.now(),
          };
          return updatedPl;
        }),
      };
    });
    if (userInfo && updatedPl) {
      cloudSyncRef.current
        .pushPlaylist(userInfo.uid, updatedPl, [...storeRef.current.feedVideos, video])
        .catch(() => {});
    }
    setPlaylistTargetVideo(null);
    showToast("Добавлено в плейлист");
  };

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-mark">P</div>
          <div className="brand-text">
            <div className="brand-title">PureTube</div>
            <div className="brand-sub">Desktop • Linux & Windows</div>
          </div>
        </div>

        <button
          className={`nav-btn ${tab === "home" ? "active" : ""}`}
          onClick={() => setTab("home")}
        >
          <Home size={18} />
          <span className="nav-label">Главная</span>
        </button>
        <button
          className={`nav-btn ${tab === "subscriptions" ? "active" : ""}`}
          onClick={() => setTab("subscriptions")}
        >
          <Tv size={18} />
          <span className="nav-label">Подписки</span>
        </button>
        <button
          className={`nav-btn ${tab === "library" ? "active" : ""}`}
          onClick={() => setTab("library")}
        >
          <FolderHeart size={18} />
          <span className="nav-label">Библиотека</span>
        </button>
        <button
          className={`nav-btn ${tab === "search" ? "active" : ""}`}
          onClick={() => setTab("search")}
        >
          <Search size={18} />
          <span className="nav-label">Поиск</span>
        </button>
        <button
          className={`nav-btn ${tab === "settings" ? "active" : ""}`}
          onClick={() => setTab("settings")}
        >
          <SettingsIcon size={18} />
          <span className="nav-label">Настройки</span>
        </button>

        <div className="sidebar-footer">
          <div style={{ display: "flex", alignItems: "center", gap: 6, fontWeight: 600 }}>
            <Cloud size={14} color="var(--accent)" />
            {userInfo ? userInfo.displayName || userInfo.email : "Локальный режим"}
          </div>
          <div style={{ color: "var(--text-muted)", fontSize: 11 }}>
            {syncStatus.state === "synced"
              ? "Firestore синхронизирован"
              : syncStatus.state === "syncing"
              ? "Синхронизация..."
              : syncStatus.state === "error"
              ? "Ошибка Cloud Sync"
              : "Подключите Google в настройках"}
          </div>
        </div>
      </aside>

      <main className="main-area">
        <header className="topbar">
          <form
            className="topbar-search"
            onSubmit={(e) => {
              e.preventDefault();
              if (!quickSearch.trim()) return;
              setSearchSeed(quickSearch.trim());
              setTab("search");
            }}
          >
            <Search size={16} color="var(--text-muted)" />
            <input
              placeholder="Быстрый поиск по YouTube или URL видео..."
              value={quickSearch}
              onChange={(e) => setQuickSearch(e.target.value)}
            />
          </form>

          {toast && (
            <div
              style={{
                padding: "7px 14px",
                borderRadius: 999,
                background: "var(--accent-soft)",
                border: "1px solid var(--accent)",
                fontSize: 12,
                fontWeight: 600,
              }}
            >
              {toast}
            </div>
          )}
        </header>

        <div className="content-scroll">
          {tab === "home" && (
            <HomeView
              videos={store.feedVideos}
              history={store.history}
              watchLaterIds={watchLaterIds}
              downloadedIds={downloadedIds}
              hasSubscriptions={store.channels.length > 0}
              isRefreshing={isRefreshingFeed}
              settings={store.settings}
              onRefresh={handleRefreshFeed}
              onGoToSubscriptions={() => setTab("subscriptions")}
              onPlay={handlePlay}
              onOpenMpv={handleOpenMpv}
              onToggleWatchLater={handleToggleWatchLater}
              onDownload={handleStartDownload}
              onAddToPlaylist={setPlaylistTargetVideo}
            />
          )}

          {tab === "subscriptions" && (
            <SubscriptionsView
              channels={store.channels}
              onSubscribe={handleSubscribeChannel}
              onUnsubscribe={handleUnsubscribe}
              onToggleBell={handleToggleBell}
            />
          )}

          {tab === "library" && (
            <LibraryView
              subTab={libSubTab}
              onChangeSubTab={setLibSubTab}
              smartCollections={store.smartCollections}
              playlists={store.playlists}
              watchLater={store.watchLater}
              history={store.history}
              downloads={store.downloads}
              feedVideos={store.feedVideos}
              channels={store.channels}
              settings={store.settings}
              onSaveSmartCollection={handleSaveSmartCollection}
              onDeleteSmartCollection={handleDeleteSmartCollection}
              onCreatePlaylist={handleCreatePlaylist}
              onDeletePlaylist={(syncId) => {
                updateStore((prev) => ({
                  ...prev,
                  playlists: prev.playlists.filter((p) => p.syncId !== syncId),
                }));
                if (userInfo) cloudSyncRef.current.deletePlaylist(userInfo.uid, syncId).catch(() => {});
              }}
              onRemoveFromPlaylist={(playlistSyncId, videoId) => {
                let updated: PlaylistItem | null = null;
                updateStore((prev) => ({
                  ...prev,
                  playlists: prev.playlists.map((p) => {
                    if (p.syncId !== playlistSyncId) return p;
                    updated = {
                      ...p,
                      videoIds: p.videoIds.filter((id) => id !== videoId),
                      updatedAt: Date.now(),
                    };
                    return updated;
                  }),
                }));
                if (userInfo && updated) {
                  cloudSyncRef.current
                    .pushPlaylist(userInfo.uid, updated, storeRef.current.feedVideos)
                    .catch(() => {});
                }
              }}
              onCancelDownload={(id) => cancelDownload(id).catch(() => {})}
              onDeleteDownload={(entry) => {
                if (entry.filePath) {
                  removeLocalFile(entry.filePath).catch(() => {});
                }
                updateStore((prev) => ({
                  ...prev,
                  downloads: prev.downloads.filter((d) => d.id !== entry.id),
                }));
              }}
              onClearHistory={() => {
                updateStore((prev) => ({ ...prev, history: [] }));
                showToast("Локальная история очищена");
              }}
              onPlay={handlePlay}
              onOpenMpv={handleOpenMpv}
              onToggleWatchLater={handleToggleWatchLater}
              onDownload={handleStartDownload}
              onAddToPlaylist={setPlaylistTargetVideo}
            />
          )}

          {tab === "search" && (
            <SearchView
              initialQuery={searchSeed}
              searchHistory={store.searchHistory}
              watchLaterIds={watchLaterIds}
              downloadedIds={downloadedIds}
              settings={store.settings}
              onAddSearchHistory={(q) =>
                updateStore((prev) => ({
                  ...prev,
                  searchHistory: [q, ...prev.searchHistory.filter((x) => x !== q)].slice(0, 15),
                }))
              }
              onPlay={handlePlay}
              onOpenMpv={handleOpenMpv}
              onToggleWatchLater={handleToggleWatchLater}
              onDownload={handleStartDownload}
              onAddToPlaylist={setPlaylistTargetVideo}
            />
          )}

          {tab === "settings" && (
            <SettingsView
              store={store}
              user={userInfo}
              syncStatus={syncStatus}
              onUpdateSettings={handleUpdateSettings}
              onSyncNow={() => {
                if (rawUserRef.current) {
                  cloudSyncRef.current.syncNow(
                    rawUserRef.current,
                    () => storeRef.current,
                    updateStore,
                    setSyncStatus
                  );
                }
              }}
              onImportBackupJson={(raw) => {
                try {
                  updateStore((prev) => mergeBackupIntoStore(prev, raw));
                  showToast("Резервная копия успешно импортирована");
                } catch {
                  showToast("Некорректный JSON-файл резервной копии");
                }
              }}
            />
          )}
        </div>
      </main>

      {activeVideo && (
        <PlayerModal
          video={activeVideo}
          settings={store.settings}
          isSubscribed={subscribedIds.has(safeDocId(activeVideo.channelId || activeVideo.channelName))}
          isInWatchLater={watchLaterIds.has(activeVideo.id)}
          onClose={() => setActiveVideo(null)}
          onProgressUpdate={handleProgressUpdate}
          onToggleSubscribe={handleToggleSubscribeFromVideo}
          onToggleWatchLater={handleToggleWatchLater}
          onDownload={handleStartDownload}
          onAddToPlaylist={setPlaylistTargetVideo}
        />
      )}

      {playlistTargetVideo && (
        <div className="modal-backdrop" onClick={() => setPlaylistTargetVideo(null)}>
          <div
            className="card-panel"
            style={{ width: 420, marginBottom: 0 }}
            onClick={(e) => e.stopPropagation()}
          >
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginBottom: 12 }}>
              <div style={{ fontWeight: 700 }}>Добавить в плейлист</div>
              <button className="icon-btn" onClick={() => setPlaylistTargetVideo(null)}>
                <X size={16} />
              </button>
            </div>
            {store.playlists.length === 0 ? (
              <div style={{ fontSize: 13, color: "var(--text-muted)", marginBottom: 12 }}>
                Плейлистов нет. Создайте первый плейлист ниже:
              </div>
            ) : (
              <div style={{ display: "grid", gap: 8, marginBottom: 12 }}>
                {store.playlists.map((pl) => (
                  <button
                    key={pl.syncId}
                    className="btn btn-secondary"
                    style={{ justifyContent: "space-between" }}
                    onClick={() => handleAddVideoToPlaylist(pl.syncId, playlistTargetVideo)}
                  >
                    <span>{pl.title}</span>
                    <span style={{ color: "var(--text-muted)" }}>{pl.videoIds.length}</span>
                  </button>
                ))}
              </div>
            )}
            <button
              className="btn btn-primary"
              style={{ width: "100%" }}
              onClick={() => {
                handleCreatePlaylist("Избранное", [playlistTargetVideo]);
                setPlaylistTargetVideo(null);
              }}
            >
              Создать «Избранное» и добавить
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
export default App;
