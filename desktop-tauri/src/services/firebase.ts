import { initializeApp, getApps, type FirebaseApp } from "firebase/app";
import {
  getAuth,
  GoogleAuthProvider,
  onAuthStateChanged,
  signInWithCredential,
  signOut,
  type Auth,
  type User,
} from "firebase/auth";
import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  getFirestore,
  onSnapshot,
  serverTimestamp,
  setDoc,
  type DocumentData,
  type DocumentReference,
  type Firestore,
  type Unsubscribe,
} from "firebase/firestore";
import { startGoogleOAuthPkce } from "./tauriBridge";
import type { LocalStoreSnapshot } from "./storage";
import {
  DEFAULT_SETTINGS,
  type AppSettings,
  type ChannelItem,
  type CloudSyncStatus,
  type CloudUserInfo,
  type PlaylistItem,
  type SmartCollectionRule,
  type VideoItem,
} from "../types/models";

const DATABASE_ID =
  import.meta.env.VITE_FIREBASE_DATABASE_ID ||
  "ai-studio-android-puretube-b3a03401-5d4d-45b5-b5e9-08d91a58308d";

export function isFirebaseConfigured(): boolean {
  return Boolean(
    import.meta.env.VITE_FIREBASE_API_KEY &&
      import.meta.env.VITE_FIREBASE_PROJECT_ID &&
      import.meta.env.VITE_FIREBASE_APP_ID
  );
}

export function isGoogleDesktopOAuthConfigured(): boolean {
  return Boolean(import.meta.env.VITE_GOOGLE_OAUTH_CLIENT_ID);
}

let cachedApp: FirebaseApp | null = null;
let cachedAuth: Auth | null = null;
let cachedDb: Firestore | null = null;

function ensureFirebase(): { app: FirebaseApp; auth: Auth; db: Firestore } | null {
  if (!isFirebaseConfigured()) return null;
  if (!cachedApp) {
    const config = {
      apiKey: import.meta.env.VITE_FIREBASE_API_KEY,
      authDomain: import.meta.env.VITE_FIREBASE_AUTH_DOMAIN,
      projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID,
      storageBucket: import.meta.env.VITE_FIREBASE_STORAGE_BUCKET,
      messagingSenderId: import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID,
      appId: import.meta.env.VITE_FIREBASE_APP_ID,
    };
    cachedApp = getApps().length > 0 ? getApps()[0] : initializeApp(config);
    cachedAuth = getAuth(cachedApp);
    cachedDb = getFirestore(cachedApp, DATABASE_ID);
  }
  return { app: cachedApp!, auth: cachedAuth!, db: cachedDb! };
}

export function safeDocId(raw: string): string {
  const cleaned = (raw || "").trim().replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
  return cleaned || "doc_" + Date.now();
}

export function subscribeAuthState(
  onUser: (user: CloudUserInfo | null, rawUser: User | null) => void
): () => void {
  const fb = ensureFirebase();
  if (!fb) {
    onUser(null, null);
    return () => {};
  }
  return onAuthStateChanged(fb.auth, (u) => {
    if (!u) {
      onUser(null, null);
    } else {
      onUser(
        {
          uid: u.uid,
          displayName: u.displayName || "",
          email: u.email || "",
          photoUrl: u.photoURL,
        },
        u
      );
    }
  });
}

export async function signInWithGoogleDesktop(): Promise<CloudUserInfo> {
  const fb = ensureFirebase();
  if (!fb) {
    throw new Error(
      "Firebase не настроен. Заполните desktop-tauri/.env (по шаблону .env.example)."
    );
  }
  const clientId = import.meta.env.VITE_GOOGLE_OAUTH_CLIENT_ID || "";
  const clientSecret = import.meta.env.VITE_GOOGLE_OAUTH_CLIENT_SECRET || "";
  if (!clientId) {
    throw new Error("Не указан VITE_GOOGLE_OAUTH_CLIENT_ID в desktop-tauri/.env");
  }

  const tokens = await startGoogleOAuthPkce(clientId, clientSecret);
  const credential = GoogleAuthProvider.credential(tokens.idToken, tokens.accessToken);
  const result = await signInWithCredential(fb.auth, credential);
  return {
    uid: result.user.uid,
    displayName: result.user.displayName || "",
    email: result.user.email || "",
    photoUrl: result.user.photoURL,
  };
}

export async function signOutDesktop(): Promise<void> {
  const fb = ensureFirebase();
  if (!fb) return;
  await signOut(fb.auth);
}

/**
 * Mirrors Android's CloudSyncManager.upsertPreservingCreatedAt so firestore.rules
 * immutable createdAt constraint never fails on document updates.
 */
async function upsertPreservingCreatedAt(
  ref: DocumentReference<DocumentData>,
  fields: Record<string, unknown>
): Promise<void> {
  let existingCreatedAt: unknown = null;
  try {
    const snap = await getDoc(ref);
    if (snap.exists()) {
      existingCreatedAt = snap.data()?.createdAt ?? null;
    }
  } catch {
    // Ignore read error and fall back to serverTimestamp()
  }

  await setDoc(ref, {
    ...fields,
    createdAt: existingCreatedAt ?? serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
}

export class DesktopCloudSync {
  private unsubscribers: Unsubscribe[] = [];
  private activeUid: string | null = null;

  stop(): void {
    this.activeUid = null;
    for (const u of this.unsubscribers) {
      try {
        u();
      } catch {
        // ignore
      }
    }
    this.unsubscribers = [];
  }

  async syncNow(
    user: User,
    getStore: () => LocalStoreSnapshot,
    applyRemotePatch: (updater: (prev: LocalStoreSnapshot) => LocalStoreSnapshot) => void,
    onStatus: (status: CloudSyncStatus) => void
  ): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    const uid = safeDocId(user.uid);
    this.activeUid = uid;
    onStatus({ state: "syncing" });

    try {
      await this.ensureUserProfile(fb.db, user);
      await this.pushLocalSnapshot(fb.db, uid, getStore());
      this.attachListeners(fb.db, uid, getStore, applyRemotePatch, onStatus);
      onStatus({ state: "synced", timestamp: Date.now() });
    } catch (err: any) {
      onStatus({
        state: "error",
        message: err?.message || "Ошибка синхронизации с Firestore",
      });
    }
  }

  private async ensureUserProfile(db: Firestore, user: User): Promise<void> {
    const uid = safeDocId(user.uid);
    const ref = doc(db, "users", uid);
    const payload: Record<string, unknown> = {
      uid,
      displayName: (user.displayName || "").slice(0, 120),
      email: (user.email || "").slice(0, 200),
    };
    if (user.photoURL) {
      payload.photoUrl = user.photoURL.slice(0, 500);
    }
    await upsertPreservingCreatedAt(ref, payload);
  }

  async pushSettings(uid: string, settings: AppSettings): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    const ref = doc(fb.db, "users", safeDocId(uid), "settings", "preferences");
    await setDoc(ref, {
      themeMode: settings.themeMode,
      accentPreset: settings.accentPreset,
      dynamicColor: Boolean(settings.dynamicColor),
      defaultPlaybackQuality: settings.defaultPlaybackQuality,
      defaultDownloadQuality: settings.defaultDownloadQuality,
      wifiOnlyDownloads: Boolean(settings.wifiOnlyDownloads),
      sponsorBlockEnabled: Boolean(settings.sponsorBlockEnabled),
      watchHistoryEnabled: Boolean(settings.watchHistoryEnabled),
      preferOriginalAudio: Boolean(settings.preferOriginalAudio),
      watchedDisplayMode: settings.watchedDisplayMode,
      watchedThresholdPercent: Math.max(50, Math.min(99, Math.round(settings.watchedThresholdPercent))),
      updatedAt: serverTimestamp(),
    });
  }

  async pushChannel(uid: string, ch: ChannelItem): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    const channelId = safeDocId(ch.id);
    const ref = doc(fb.db, "users", safeDocId(uid), "subscriptions", channelId);
    const fields: Record<string, unknown> = {
      channelId,
      name: (ch.name || "Канал").slice(0, 200),
      url: (ch.url || "").slice(0, 500),
      avatarUrl: (ch.avatarUrl || "").slice(0, 500),
      subscriberCount: Math.max(-1, Math.trunc(ch.subscriberCount ?? -1)),
      notificationsEnabled: Boolean(ch.notificationsEnabled),
      subscribedAt: Math.max(0, Math.trunc(ch.subscribedAt || Date.now())),
    };
    if (ch.rawId) fields.rawChannelId = ch.rawId.slice(0, 128);
    await upsertPreservingCreatedAt(ref, fields);
  }

  async deleteChannel(uid: string, channelId: string): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    await deleteDoc(doc(fb.db, "users", safeDocId(uid), "subscriptions", safeDocId(channelId)));
  }

  async pushWatchLater(uid: string, v: VideoItem): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    const videoId = safeDocId(v.id);
    const ref = doc(fb.db, "users", safeDocId(uid), "watchLater", videoId);
    await upsertPreservingCreatedAt(ref, {
      videoId,
      title: (v.title || "Без названия").slice(0, 300),
      url: (v.url || "").slice(0, 500),
      thumbnailUrl: (v.thumbnailUrl || "").slice(0, 500),
      durationSec: Math.max(0, Math.trunc(v.durationSec || 0)),
      viewCount: Math.max(-1, Math.trunc(v.viewCount ?? -1)),
      uploadedAtText: (v.uploadedAtText || "").slice(0, 100),
      uploadedAtEpoch: Math.max(0, Math.trunc(v.uploadedAtEpoch || 0)),
      channelId: (v.channelId || "").slice(0, 128),
      channelName: (v.channelName || "").slice(0, 200),
      channelUrl: (v.channelUrl || "").slice(0, 500),
      channelAvatarUrl: (v.channelAvatarUrl || "").slice(0, 500),
      addedAt: Math.max(0, Math.trunc(v.addedAt || Date.now())),
    });
  }

  async deleteWatchLater(uid: string, videoId: string): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    await deleteDoc(doc(fb.db, "users", safeDocId(uid), "watchLater", safeDocId(videoId)));
  }

  async pushHistory(uid: string, v: VideoItem): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    const videoId = safeDocId(v.id);
    const ref = doc(fb.db, "users", safeDocId(uid), "history", videoId);
    await upsertPreservingCreatedAt(ref, {
      videoId,
      title: (v.title || "Без названия").slice(0, 300),
      url: (v.url || "").slice(0, 500),
      thumbnailUrl: (v.thumbnailUrl || "").slice(0, 500),
      durationSec: Math.max(0, Math.trunc(v.durationSec || 0)),
      channelId: (v.channelId || "").slice(0, 128),
      channelName: (v.channelName || "").slice(0, 200),
      channelAvatarUrl: (v.channelAvatarUrl || "").slice(0, 500),
      positionSec: Math.max(0, Math.trunc(v.watchedPositionSec || 0)),
      watchCount: Math.max(1, Math.trunc(v.watchCount || 1)),
      watchedAt: Math.max(0, Math.trunc(v.watchedAt || Date.now())),
    });
  }

  async pushPlaylist(uid: string, p: PlaylistItem, allVideos: VideoItem[]): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    const playlistSyncId = safeDocId(p.syncId);
    const pRef = doc(fb.db, "users", safeDocId(uid), "playlists", playlistSyncId);
    const payload: Record<string, unknown> = {
      playlistSyncId,
      title: (p.title || "Плейлист").slice(0, 150),
      videoIds: p.videoIds.slice(0, 200).map((id) => safeDocId(id)),
    };
    if (p.previewThumbnailUrl) {
      payload.previewThumbnailUrl = p.previewThumbnailUrl.slice(0, 500);
    }
    await upsertPreservingCreatedAt(pRef, payload);

    const videoMap = new Map(allVideos.map((v) => [safeDocId(v.id), v]));
    for (let idx = 0; idx < p.videoIds.length && idx < 200; idx++) {
      const vid = safeDocId(p.videoIds[idx]);
      const v = videoMap.get(vid);
      if (!v) continue;
      const itemRef = doc(fb.db, "users", safeDocId(uid), "playlists", playlistSyncId, "items", vid);
      await upsertPreservingCreatedAt(itemRef, {
        videoId: vid,
        title: (v.title || "Без названия").slice(0, 300),
        url: (v.url || "").slice(0, 500),
        thumbnailUrl: (v.thumbnailUrl || "").slice(0, 500),
        durationSec: Math.max(0, Math.trunc(v.durationSec || 0)),
        channelId: (v.channelId || "").slice(0, 128),
        channelName: (v.channelName || "").slice(0, 200),
        channelAvatarUrl: (v.channelAvatarUrl || "").slice(0, 500),
        sortOrder: idx,
        addedAt: Math.max(0, Math.trunc(v.addedAt || Date.now())),
      });
    }
  }

  async deletePlaylist(uid: string, syncId: string): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    await deleteDoc(doc(fb.db, "users", safeDocId(uid), "playlists", safeDocId(syncId)));
  }

  async pushSmartCollection(uid: string, rule: SmartCollectionRule): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    const collectionSyncId = safeDocId(rule.syncId);
    const ref = doc(fb.db, "users", safeDocId(uid), "smartCollections", collectionSyncId);
    await upsertPreservingCreatedAt(ref, {
      collectionSyncId,
      title: (rule.title || "Подборка").slice(0, 150),
      description: (rule.description || "").slice(0, 400),
      keywords: rule.keywords.slice(0, 25).map((k) => k.slice(0, 80)),
      channelFilter: (rule.channelFilter || "").slice(0, 150),
      watchFilter: rule.watchFilter,
      sourceScope: rule.sourceScope,
      minDurationMin: Math.max(0, Math.min(1440, Math.trunc(rule.minDurationMin || 0))),
      maxDurationMin: Math.max(0, Math.min(1440, Math.trunc(rule.maxDurationMin || 0))),
      pinned: Boolean(rule.isPinned),
    });
  }

  async deleteSmartCollection(uid: string, syncId: string): Promise<void> {
    const fb = ensureFirebase();
    if (!fb) return;
    await deleteDoc(doc(fb.db, "users", safeDocId(uid), "smartCollections", safeDocId(syncId)));
  }

  private async pushLocalSnapshot(
    db: Firestore,
    uid: string,
    store: LocalStoreSnapshot
  ): Promise<void> {
    await this.pushSettings(uid, store.settings);

    const existingSubs = await getDocs(collection(db, "users", uid, "subscriptions"));
    if (existingSubs.empty) {
      for (const ch of store.channels) {
        await this.pushChannel(uid, ch);
      }
    }

    const existingWl = await getDocs(collection(db, "users", uid, "watchLater"));
    if (existingWl.empty) {
      for (const v of store.watchLater) {
        await this.pushWatchLater(uid, v);
      }
    }

    for (const h of store.history.slice(0, 50)) {
      await this.pushHistory(uid, h);
    }

    const allKnownVideos = [...store.feedVideos, ...store.watchLater, ...store.history];
    for (const pl of store.playlists) {
      await this.pushPlaylist(uid, pl, allKnownVideos);
    }

    for (const sc of store.smartCollections) {
      await this.pushSmartCollection(uid, sc);
    }
  }

  private attachListeners(
    db: Firestore,
    uid: string,
    _getStore: () => LocalStoreSnapshot,
    applyRemotePatch: (updater: (prev: LocalStoreSnapshot) => LocalStoreSnapshot) => void,
    onStatus: (status: CloudSyncStatus) => void
  ): void {
    this.stop();
    this.activeUid = uid;
    const userRef = doc(db, "users", uid);

    this.unsubscribers.push(
      onSnapshot(
        doc(userRef, "settings", "preferences"),
        (snap) => {
          if (this.activeUid !== uid || !snap.exists() || snap.metadata.hasPendingWrites) return;
          const d = snap.data();
          applyRemotePatch((prev) => ({
            ...prev,
            settings: {
              ...prev.settings,
              themeMode: d.themeMode ?? prev.settings.themeMode ?? DEFAULT_SETTINGS.themeMode,
              accentPreset: d.accentPreset ?? prev.settings.accentPreset,
              dynamicColor: Boolean(d.dynamicColor),
              defaultPlaybackQuality: d.defaultPlaybackQuality ?? prev.settings.defaultPlaybackQuality,
              defaultDownloadQuality: d.defaultDownloadQuality ?? prev.settings.defaultDownloadQuality,
              wifiOnlyDownloads: Boolean(d.wifiOnlyDownloads),
              sponsorBlockEnabled: Boolean(d.sponsorBlockEnabled),
              watchHistoryEnabled: Boolean(d.watchHistoryEnabled),
              preferOriginalAudio: Boolean(d.preferOriginalAudio),
              watchedDisplayMode: d.watchedDisplayMode ?? prev.settings.watchedDisplayMode,
              watchedThresholdPercent:
                typeof d.watchedThresholdPercent === "number"
                  ? d.watchedThresholdPercent
                  : prev.settings.watchedThresholdPercent,
            },
          }));
        },
        (err) => onStatus({ state: "error", message: err.message })
      )
    );

    this.unsubscribers.push(
      onSnapshot(
        collection(userRef, "subscriptions"),
        (snap) => {
          if (this.activeUid !== uid || snap.metadata.hasPendingWrites) return;
          const channels: ChannelItem[] = snap.docs.map((d) => {
            const x = d.data();
            return {
              id: x.channelId || d.id,
              rawId: x.rawChannelId || x.channelId || d.id,
              name: x.name || "Канал",
              url: x.url || "",
              avatarUrl: x.avatarUrl || "",
              subscriberCount: Number(x.subscriberCount ?? -1),
              notificationsEnabled: Boolean(x.notificationsEnabled ?? true),
              subscribedAt: Number(x.subscribedAt ?? 0),
            };
          });
          applyRemotePatch((prev) => ({ ...prev, channels }));
        },
        (err) => onStatus({ state: "error", message: err.message })
      )
    );

    this.unsubscribers.push(
      onSnapshot(
        collection(userRef, "watchLater"),
        (snap) => {
          if (this.activeUid !== uid || snap.metadata.hasPendingWrites) return;
          const watchLater: VideoItem[] = snap.docs.map((d) => {
            const x = d.data();
            return {
              id: x.videoId || d.id,
              title: x.title || "",
              url: x.url || `https://www.youtube.com/watch?v=${x.videoId || d.id}`,
              thumbnailUrl: x.thumbnailUrl || "",
              durationSec: Number(x.durationSec ?? 0),
              viewCount: Number(x.viewCount ?? -1),
              uploadedAtText: x.uploadedAtText || "",
              uploadedAtEpoch: Number(x.uploadedAtEpoch ?? 0),
              channelId: x.channelId || "",
              channelName: x.channelName || "",
              channelUrl: x.channelUrl || "",
              channelAvatarUrl: x.channelAvatarUrl || "",
              isShort: false,
              watchedPositionSec: 0,
              isWatched: false,
              isDownloaded: false,
              isInWatchLater: true,
              sourceType: "watchLater",
              description: "",
              addedAt: Number(x.addedAt ?? 0),
            };
          });
          applyRemotePatch((prev) => ({ ...prev, watchLater }));
        },
        (err) => onStatus({ state: "error", message: err.message })
      )
    );

    this.unsubscribers.push(
      onSnapshot(
        collection(userRef, "history"),
        (snap) => {
          if (this.activeUid !== uid || snap.metadata.hasPendingWrites) return;
          const history: VideoItem[] = snap.docs
            .map((d) => {
              const x = d.data();
              const dur = Number(x.durationSec ?? 0);
              const pos = Number(x.positionSec ?? 0);
              return {
                id: x.videoId || d.id,
                title: x.title || "",
                url: x.url || `https://www.youtube.com/watch?v=${x.videoId || d.id}`,
                thumbnailUrl: x.thumbnailUrl || "",
                durationSec: dur,
                viewCount: -1,
                uploadedAtText: "",
                uploadedAtEpoch: Number(x.watchedAt ?? 0),
                channelId: x.channelId || "",
                channelName: x.channelName || "",
                channelUrl: "",
                channelAvatarUrl: x.channelAvatarUrl || "",
                isShort: false,
                watchedPositionSec: pos,
                isWatched: dur > 0 && pos / dur >= 0.85,
                isDownloaded: false,
                isInWatchLater: false,
                sourceType: "history",
                description: "",
                watchedAt: Number(x.watchedAt ?? 0),
                watchCount: Number(x.watchCount ?? 1),
              };
            })
            .sort((a, b) => (b.watchedAt ?? 0) - (a.watchedAt ?? 0));
          applyRemotePatch((prev) => ({ ...prev, history }));
        },
        (err) => onStatus({ state: "error", message: err.message })
      )
    );

    this.unsubscribers.push(
      onSnapshot(
        collection(userRef, "playlists"),
        (snap) => {
          if (this.activeUid !== uid || snap.metadata.hasPendingWrites) return;
          const playlists: PlaylistItem[] = snap.docs.map((d) => {
            const x = d.data();
            return {
              syncId: x.playlistSyncId || d.id,
              title: x.title || "Плейлист",
              videoIds: Array.isArray(x.videoIds) ? x.videoIds.map(String) : [],
              previewThumbnailUrl: x.previewThumbnailUrl || undefined,
              createdAt: x.createdAt?.toMillis?.() ?? Date.now(),
              updatedAt: x.updatedAt?.toMillis?.() ?? Date.now(),
            };
          });
          applyRemotePatch((prev) => ({ ...prev, playlists }));
        },
        (err) => onStatus({ state: "error", message: err.message })
      )
    );

    this.unsubscribers.push(
      onSnapshot(
        collection(userRef, "smartCollections"),
        (snap) => {
          if (this.activeUid !== uid || snap.metadata.hasPendingWrites) return;
          const smartCollections: SmartCollectionRule[] = snap.docs.map((d) => {
            const x = d.data();
            return {
              syncId: x.collectionSyncId || d.id,
              title: x.title || "Подборка",
              description: x.description || "",
              keywords: Array.isArray(x.keywords) ? x.keywords.map(String) : [],
              channelFilter: x.channelFilter || "",
              watchFilter: x.watchFilter || "ANY",
              sourceScope: x.sourceScope || "ALL_LOCAL",
              minDurationMin: Number(x.minDurationMin ?? 0),
              maxDurationMin: Number(x.maxDurationMin ?? 0),
              isPinned: Boolean(x.pinned ?? true),
              createdAt: x.createdAt?.toMillis?.() ?? Date.now(),
              updatedAt: x.updatedAt?.toMillis?.() ?? Date.now(),
            };
          });
          applyRemotePatch((prev) => ({ ...prev, smartCollections }));
        },
        (err) => onStatus({ state: "error", message: err.message })
      )
    );
  }
}
