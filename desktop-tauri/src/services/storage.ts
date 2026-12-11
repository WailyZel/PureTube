import { evaluateSmartCollection } from "./smartCollections";
import {
  DEFAULT_SETTINGS,
  type AppSettings,
  type ChannelItem,
  type DownloadEntry,
  type PlaylistItem,
  type SmartCollectionRule,
  type VideoItem,
} from "../types/models";

export interface LocalStoreSnapshot {
  settings: AppSettings;
  channels: ChannelItem[];
  feedVideos: VideoItem[];
  watchLater: VideoItem[];
  history: VideoItem[];
  playlists: PlaylistItem[];
  smartCollections: SmartCollectionRule[];
  downloads: DownloadEntry[];
  searchHistory: string[];
  deletedCloudMarkers: {
    channels: string[];
    watchLater: string[];
    history: string[];
    playlists: string[];
    smartCollections: string[];
  };
}

const STORAGE_KEY = "puretube_desktop_store_v1";

export function createEmptyStore(): LocalStoreSnapshot {
  return {
    settings: { ...DEFAULT_SETTINGS },
    channels: [],
    feedVideos: [],
    watchLater: [],
    history: [],
    playlists: [],
    smartCollections: [],
    downloads: [],
    searchHistory: [],
    deletedCloudMarkers: {
      channels: [],
      watchLater: [],
      history: [],
      playlists: [],
      smartCollections: [],
    },
  };
}

export function loadLocalStore(): LocalStoreSnapshot {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return createEmptyStore();
    const parsed = JSON.parse(raw) as Partial<LocalStoreSnapshot>;
    const empty = createEmptyStore();
    return {
      ...empty,
      ...parsed,
      settings: { ...DEFAULT_SETTINGS, ...(parsed.settings ?? {}) },
      deletedCloudMarkers: {
        ...empty.deletedCloudMarkers,
        ...(parsed.deletedCloudMarkers ?? {}),
      },
    };
  } catch {
    return createEmptyStore();
  }
}

export function saveLocalStore(snapshot: LocalStoreSnapshot): void {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(snapshot));
  } catch {
    // Best effort if storage quota exceeded
  }
}

export function parseTakeoutOrUrls(rawInput: string): string[] {
  const urls = new Set<string>();
  const lines = rawInput.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);

  for (const line of lines) {
    if (/^channel id/i.test(line) || /^channel url/i.test(line)) continue;

    if (line.includes(",") && (/youtube\.com/i.test(line) || line.startsWith("UC"))) {
      const cols = splitCsvRow(line);
      const urlCol = cols.find((c) => /youtube\.com|youtu\.be/i.test(c));
      if (urlCol) {
        const norm = normalizeYouTubeUrl(urlCol);
        if (norm) urls.add(norm);
      } else if (cols[0]?.startsWith("UC")) {
        urls.add(`https://www.youtube.com/channel/${cols[0].trim()}`);
      }
    } else {
      const norm = normalizeYouTubeUrl(line);
      if (norm) urls.add(norm);
    }
  }
  return Array.from(urls);
}

export function exportSubscriptionsCsv(channels: ChannelItem[]): string {
  const lines = ["Channel Id,Channel Url,Channel Title"];
  for (const ch of channels) {
    const safeTitle = `"${ch.name.replace(/"/g, '""')}"`;
    lines.push(`${ch.rawId || ch.id},${ch.url},${safeTitle}`);
  }
  return lines.join("\n");
}

function normalizeYouTubeUrl(raw: string): string {
  const t = raw.trim().replace(/^"|"$/g, "");
  if (t.startsWith("http://") || t.startsWith("https://")) return t;
  if (t.startsWith("@")) return `https://www.youtube.com/${t}`;
  if (t.startsWith("UC") && t.length >= 20) return `https://www.youtube.com/channel/${t}`;
  if (t.includes("youtube.com")) return `https://${t}`;
  return "";
}

function splitCsvRow(line: string): string[] {
  const result: string[] = [];
  let cur = "";
  let inQuotes = false;
  for (const ch of line) {
    if (ch === '"') {
      inQuotes = !inQuotes;
    } else if (ch === "," && !inQuotes) {
      result.push(cur.trim());
      cur = "";
    } else {
      cur += ch;
    }
  }
  result.push(cur.trim());
  return result;
}

export function buildBackupJson(store: LocalStoreSnapshot): string {
  const backup = {
    version: 2,
    exportedAt: Date.now(),
    channels: store.channels,
    watchLaterVideoIds: store.watchLater.map((v) => v.id),
    playlists: store.playlists.map((p) => ({
      title: p.title,
      videoIds: p.videoIds,
    })),
    smartCollections: store.smartCollections,
    settings: store.settings,
  };
  return JSON.stringify(backup, null, 2);
}

export function mergeBackupIntoStore(
  current: LocalStoreSnapshot,
  rawJson: string
): LocalStoreSnapshot {
  const data = JSON.parse(rawJson);
  const channelMap = new Map(current.channels.map((c) => [c.id, c]));
  if (Array.isArray(data.channels)) {
    for (const ch of data.channels) {
      if (ch?.id && ch?.name) {
        channelMap.set(ch.id, {
          id: String(ch.id),
          rawId: ch.rawId || ch.id,
          name: String(ch.name),
          url: String(ch.url || ""),
          avatarUrl: String(ch.avatarUrl || ""),
          subscriberCount: Number(ch.subscriberCount ?? -1),
          notificationsEnabled: Boolean(ch.notificationsEnabled ?? true),
          subscribedAt: Number(ch.subscribedAt ?? Date.now()),
        });
      }
    }
  }

  const scMap = new Map(current.smartCollections.map((s) => [s.syncId, s]));
  if (Array.isArray(data.smartCollections)) {
    for (const sc of data.smartCollections) {
      const sid = String(sc.syncId || sc.id || crypto.randomUUID()).replace(/[^a-zA-Z0-9_-]/g, "_");
      scMap.set(sid, {
        syncId: sid,
        title: String(sc.title || "Подборка"),
        description: String(sc.description || ""),
        keywords: Array.isArray(sc.keywords) ? sc.keywords.map(String) : [],
        channelFilter: String(sc.channelFilter || ""),
        watchFilter: sc.watchFilter || "ANY",
        sourceScope: sc.sourceScope || "ALL_LOCAL",
        minDurationMin: Number(sc.minDurationMin ?? 0),
        maxDurationMin: Number(sc.maxDurationMin ?? 0),
        isPinned: Boolean(sc.isPinned ?? true),
        createdAt: Number(sc.createdAt ?? Date.now()),
        updatedAt: Number(sc.updatedAt ?? Date.now()),
      });
    }
  }

  return {
    ...current,
    channels: Array.from(channelMap.values()),
    smartCollections: Array.from(scMap.values()),
    settings: data.settings ? { ...current.settings, ...data.settings } : current.settings,
  };
}

export function evaluateAllCollections(store: LocalStoreSnapshot) {
  const allVideos = [
    ...store.feedVideos,
    ...store.watchLater,
    ...store.history,
  ];
  const subIds = new Set(store.channels.map((c) => c.id));
  const wlIds = new Set(store.watchLater.map((v) => v.id));
  const threshold = Math.max(0.5, Math.min(0.99, store.settings.watchedThresholdPercent / 100));

  return store.smartCollections.map((rule) => ({
    rule,
    videos: evaluateSmartCollection(rule, allVideos, subIds, wlIds, threshold),
  }));
}
