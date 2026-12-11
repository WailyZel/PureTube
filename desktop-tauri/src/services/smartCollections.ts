import {
  watchedProgress,
  type SmartCollectionRule,
  type SmartSourceScope,
  type SmartWatchFilter,
  type VideoItem,
} from "../types/models";

export interface SmartCollectionTemplate {
  label: string;
  title: string;
  description: string;
  keywords: string[];
  channelFilter?: string;
  watchFilter?: SmartWatchFilter;
  sourceScope?: SmartSourceScope;
  minDurationMin?: number;
}

export const SMART_COLLECTION_TEMPLATES: SmartCollectionTemplate[] = [
  {
    label: "Недосмотренные",
    title: "Видео, которые я не досмотрел",
    description: "Автосбор всех видео на паузе от 5% до 85% просмотра",
    keywords: [],
    watchFilter: "IN_PROGRESS",
  },
  {
    label: "Изучить Linux",
    title: "Начать изучать Linux",
    description: "Гайды по Linux, CachyOS, Arch, Bash и администрированию",
    keywords: ["linux", "arch", "cachyos", "cosmic", "bash", "линукс"],
    watchFilter: "UNWATCHED_ONLY",
  },
  {
    label: "Kubernetes",
    title: "Видео, которые упоминают Kubernetes",
    description: "Ролики про Kubernetes, k8s, Helm и оркестрацию",
    keywords: ["kubernetes", "k8s", "helm", "кубернетес", "kubectl"],
  },
  {
    label: "Автор про Docker",
    title: "Видео выбранного автора про Docker",
    description: "Фильтр по автору и теме Docker / контейнеры",
    keywords: ["docker", "compose", "контейнер"],
    channelFilter: "",
  },
  {
    label: "Текущий проект",
    title: "Видео по моему текущему проекту",
    description: "Подборка по ключевым словам рабочего проекта",
    keywords: ["rust", "tauri", "typescript", "kotlin"],
    watchFilter: "UNWATCHED_ONLY",
  },
];

export function evaluateSmartCollection(
  rule: SmartCollectionRule,
  allVideos: VideoItem[],
  subscribedChannelIds: Set<string>,
  watchLaterIds: Set<string>,
  watchedThresholdFraction = 0.85
): VideoItem[] {
  const cleanKeywords = rule.keywords.map((k) => k.trim().toLowerCase()).filter(Boolean);
  const cleanChannel = rule.channelFilter.trim().toLowerCase();

  const deduped = new Map<string, VideoItem>();
  for (const v of allVideos) {
    if (!v.isShort && !deduped.has(v.id)) {
      deduped.set(v.id, v);
    }
  }

  return Array.from(deduped.values())
    .filter((video) => {
      const matchesScope =
        rule.sourceScope === "ALL_LOCAL"
          ? true
          : rule.sourceScope === "SUBSCRIPTIONS_ONLY"
          ? subscribedChannelIds.has(video.channelId) || video.sourceType === "subscription"
          : watchLaterIds.has(video.id) || video.isInWatchLater;
      if (!matchesScope) return false;

      const prog = watchedProgress(video);
      const isCompleted = video.isWatched || prog >= watchedThresholdFraction;
      const isStarted = prog >= 0.05 && !isCompleted;

      const matchesWatch =
        rule.watchFilter === "ANY"
          ? true
          : rule.watchFilter === "UNWATCHED_ONLY"
          ? !isCompleted && prog < 0.05
          : rule.watchFilter === "IN_PROGRESS"
          ? isStarted
          : isCompleted;
      if (!matchesWatch) return false;

      if (rule.minDurationMin > 0 && video.durationSec < rule.minDurationMin * 60) {
        return false;
      }
      if (rule.maxDurationMin > 0 && video.durationSec > rule.maxDurationMin * 60) {
        return false;
      }

      if (cleanChannel) {
        const matched =
          video.channelName.toLowerCase().includes(cleanChannel) ||
          video.channelId.toLowerCase() === cleanChannel;
        if (!matched) return false;
      }

      if (cleanKeywords.length > 0) {
        const haystack = [video.title, video.channelName, video.description]
          .filter(Boolean)
          .join("\n")
          .toLowerCase();
        if (!cleanKeywords.some((kw) => haystack.includes(kw))) {
          return false;
        }
      }

      return true;
    })
    .sort((a, b) => {
      const aDone = a.isWatched || watchedProgress(a) >= watchedThresholdFraction ? 1 : 0;
      const bDone = b.isWatched || watchedProgress(b) >= watchedThresholdFraction ? 1 : 0;
      if (aDone !== bDone) return aDone - bDone;
      return b.uploadedAtEpoch - a.uploadedAtEpoch;
    });
}
