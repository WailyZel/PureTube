import { open as openDialog } from "@tauri-apps/plugin-dialog";
import {
  CheckCircle2,
  Cloud,
  Download,
  FolderOpen,
  LogOut,
  RefreshCw,
  Terminal,
  Upload,
} from "lucide-react";
import { useEffect, useState } from "react";
import {
  isFirebaseConfigured,
  isGoogleDesktopOAuthConfigured,
  signInWithGoogleDesktop,
  signOutDesktop,
} from "../services/firebase";
import { buildBackupJson, type LocalStoreSnapshot } from "../services/storage";
import { checkDependencies, isTauriRuntime } from "../services/tauriBridge";
import {
  ACCENT_PRESETS,
  QUALITY_LABELS,
  THEME_LABELS,
  WATCHED_MODE_LABELS,
  type AccentPreset,
  type AppSettings,
  type CloudSyncStatus,
  type CloudUserInfo,
  type DependencyStatus,
  type ThemeMode,
  type VideoQualityPreference,
  type WatchedDisplayMode,
} from "../types/models";

interface SettingsViewProps {
  store: LocalStoreSnapshot;
  user: CloudUserInfo | null;
  syncStatus: CloudSyncStatus;
  onUpdateSettings: (patch: Partial<AppSettings>) => void;
  onSyncNow: () => void;
  onImportBackupJson: (jsonText: string) => void;
}

export function SettingsView({
  store,
  user,
  syncStatus,
  onUpdateSettings,
  onSyncNow,
  onImportBackupJson,
}: SettingsViewProps) {
  const { settings } = store;
  const [deps, setDeps] = useState<DependencyStatus | null>(null);
  const [authError, setAuthError] = useState<string | null>(null);
  const [authBusy, setAuthBusy] = useState(false);

  const firebaseReady = isFirebaseConfigured();
  const oauthReady = isGoogleDesktopOAuthConfigured();

  useEffect(() => {
    if (isTauriRuntime()) {
      checkDependencies()
        .then(setDeps)
        .catch(() => {});
    }
  }, []);

  const handleSignIn = async () => {
    setAuthBusy(true);
    setAuthError(null);
    try {
      await signInWithGoogleDesktop();
    } catch (e: any) {
      setAuthError(e?.message || String(e));
    } finally {
      setAuthBusy(false);
    }
  };

  const handleChooseDownloadDir = async () => {
    if (!isTauriRuntime()) return;
    const selected = await openDialog({ directory: true, multiple: false });
    if (typeof selected === "string" && selected) {
      onUpdateSettings({
        downloadDirectoryPath: selected,
        downloadDirectoryLabel: selected,
      });
    }
  };

  const handleExportBackup = () => {
    const raw = buildBackupJson(store);
    const blob = new Blob([raw], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `puretube-backup-${new Date().toISOString().slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleImportBackupFile = (ev: React.ChangeEvent<HTMLInputElement>) => {
    const file = ev.target.files?.[0];
    if (!file) return;
    file.text().then(onImportBackupJson).catch(() => {});
  };

  return (
    <div style={{ maxWidth: 920 }}>
      <div className="page-header">
        <h1 className="page-title">Настройки</h1>
      </div>

      {/* Cloud Sync Card */}
      <section className="card-panel">
        <div style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 12 }}>
          <Cloud size={20} color="var(--accent)" />
          <h3 style={{ margin: 0 }}>Облачная синхронизация Google & Firestore</h3>
        </div>

        {!firebaseReady || !oauthReady ? (
          <div style={{ fontSize: 13, color: "var(--text-muted)", lineHeight: 1.5 }}>
            Чтобы включить синхронизацию с Android PureTube, скопируйте{" "}
            <code>desktop-tauri/.env.example</code> в <code>desktop-tauri/.env</code> и укажите{" "}
            <code>VITE_FIREBASE_API_KEY</code>, <code>VITE_FIREBASE_APP_ID</code> и{" "}
            <code>VITE_GOOGLE_OAUTH_CLIENT_ID</code>. Приложение полностью работает и без входа в
            аккаунт (локально).
          </div>
        ) : user ? (
          <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", flexWrap: "wrap", gap: 12 }}>
            <div style={{ display: "flex", alignItems: "center", gap: 12 }}>
              {user.photoUrl ? (
                <img
                  src={user.photoUrl}
                  alt={user.displayName}
                  style={{ width: 44, height: 44, borderRadius: "50%" }}
                />
              ) : (
                <div
                  style={{
                    width: 44,
                    height: 44,
                    borderRadius: "50%",
                    background: "var(--accent)",
                    color: "#fff",
                    display: "grid",
                    placeItems: "center",
                    fontWeight: 700,
                  }}
                >
                  {(user.displayName || user.email || "U").slice(0, 1).toUpperCase()}
                </div>
              )}
              <div>
                <div style={{ fontWeight: 700 }}>{user.displayName || "Google-аккаунт"}</div>
                <div style={{ fontSize: 12, color: "var(--text-muted)" }}>{user.email}</div>
                <div style={{ fontSize: 12, marginTop: 2 }}>
                  {syncStatus.state === "syncing" && "Синхронизация с Firestore..."}
                  {syncStatus.state === "synced" && (
                    <span style={{ color: "var(--success)" }}>
                      Синхронизировано ({new Date(syncStatus.timestamp).toLocaleTimeString()})
                    </span>
                  )}
                  {syncStatus.state === "error" && (
                    <span style={{ color: "var(--danger)" }}>{syncStatus.message}</span>
                  )}
                </div>
              </div>
            </div>

            <div style={{ display: "flex", gap: 8 }}>
              <button className="btn btn-secondary" onClick={onSyncNow}>
                <RefreshCw size={14} />
                Синхронизировать
              </button>
              <button className="btn btn-danger" onClick={() => signOutDesktop()}>
                <LogOut size={14} />
                Выйти
              </button>
            </div>
          </div>
        ) : (
          <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", flexWrap: "wrap", gap: 12 }}>
            <div style={{ fontSize: 13, color: "var(--text-muted)" }}>
              Вход выполняется через системный браузер (Loopback + PKCE) — совместимо с CachyOS/COSMIC и Windows.
            </div>
            <button className="btn btn-primary" onClick={handleSignIn} disabled={authBusy}>
              {authBusy ? "Ожидание браузера..." : "Войти через Google"}
            </button>
          </div>
        )}

        {authError && <div className="banner-error" style={{ marginTop: 10 }}>{authError}</div>}
      </section>

      {/* Theme & Accent */}
      <section className="card-panel">
        <h3 style={{ marginTop: 0 }}>Внешний вид</h3>
        <div style={{ marginBottom: 12 }}>
          <div style={{ fontSize: 13, color: "var(--text-muted)", marginBottom: 8 }}>Тема</div>
          <div className="chips-row" style={{ marginBottom: 0 }}>
            {(Object.keys(THEME_LABELS) as ThemeMode[]).map((mode) => (
              <button
                key={mode}
                className={`chip ${settings.themeMode === mode ? "active" : ""}`}
                onClick={() => onUpdateSettings({ themeMode: mode })}
              >
                {THEME_LABELS[mode]}
              </button>
            ))}
          </div>
        </div>

        <div>
          <div style={{ fontSize: 13, color: "var(--text-muted)", marginBottom: 8 }}>Акцентный цвет</div>
          <div className="chips-row" style={{ marginBottom: 0 }}>
            {(Object.keys(ACCENT_PRESETS) as AccentPreset[]).map((preset) => (
              <button
                key={preset}
                className={`chip ${settings.accentPreset === preset ? "active" : ""}`}
                onClick={() => onUpdateSettings({ accentPreset: preset })}
              >
                <span
                  style={{
                    display: "inline-block",
                    width: 10,
                    height: 10,
                    borderRadius: "50%",
                    background: ACCENT_PRESETS[preset].darkHex,
                    marginRight: 6,
                  }}
                />
                {ACCENT_PRESETS[preset].label}
              </button>
            ))}
          </div>
        </div>
      </section>

      {/* Playback & Downloads */}
      <section className="card-panel" style={{ display: "grid", gap: 14 }}>
        <h3 style={{ margin: 0 }}>Плеер, загрузки и история</h3>

        <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 12 }}>
          <label style={{ display: "grid", gap: 6, fontSize: 13 }}>
            <span>Качество воспроизведения по умолчанию</span>
            <select
              value={settings.defaultPlaybackQuality}
              onChange={(e) =>
                onUpdateSettings({ defaultPlaybackQuality: e.target.value as VideoQualityPreference })
              }
            >
              {(Object.keys(QUALITY_LABELS) as VideoQualityPreference[]).map((q) => (
                <option key={q} value={q}>
                  {QUALITY_LABELS[q]}
                </option>
              ))}
            </select>
          </label>

          <label style={{ display: "grid", gap: 6, fontSize: 13 }}>
            <span>Качество загрузки по умолчанию</span>
            <select
              value={settings.defaultDownloadQuality}
              onChange={(e) =>
                onUpdateSettings({ defaultDownloadQuality: e.target.value as VideoQualityPreference })
              }
            >
              {(Object.keys(QUALITY_LABELS) as VideoQualityPreference[]).map((q) => (
                <option key={q} value={q}>
                  {QUALITY_LABELS[q]}
                </option>
              ))}
            </select>
          </label>
        </div>

        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 12 }}>
          <div>
            <div style={{ fontSize: 14, fontWeight: 600 }}>Папка загрузок</div>
            <div style={{ fontSize: 12, color: "var(--text-muted)" }}>
              {settings.downloadDirectoryPath || deps?.defaultDownloadDir || "Папка загрузок (PureTube)"}
            </div>
          </div>
          <button className="btn btn-secondary" onClick={handleChooseDownloadDir}>
            <FolderOpen size={15} />
            Выбрать папку
          </button>
        </div>

        <label style={{ display: "flex", alignItems: "center", justifyContent: "space-between", fontSize: 14 }}>
          <span>SponsorBlock (автопропуск рекламы и интро)</span>
          <input
            type="checkbox"
            checked={settings.sponsorBlockEnabled}
            onChange={(e) => onUpdateSettings({ sponsorBlockEnabled: e.target.checked })}
          />
        </label>

        <label style={{ display: "flex", alignItems: "center", justifyContent: "space-between", fontSize: 14 }}>
          <span>Предпочитать оригинальную аудиодорожку</span>
          <input
            type="checkbox"
            checked={settings.preferOriginalAudio}
            onChange={(e) => onUpdateSettings({ preferOriginalAudio: e.target.checked })}
          />
        </label>

        <label style={{ display: "flex", alignItems: "center", justifyContent: "space-between", fontSize: 14 }}>
          <span>Сохранять историю и прогресс просмотра</span>
          <input
            type="checkbox"
            checked={settings.watchHistoryEnabled}
            onChange={(e) => onUpdateSettings({ watchHistoryEnabled: e.target.checked })}
          />
        </label>

        <label style={{ display: "grid", gap: 6, fontSize: 13 }}>
          <span>Отображение просмотренных видео в ленте</span>
          <select
            value={settings.watchedDisplayMode}
            onChange={(e) =>
              onUpdateSettings({ watchedDisplayMode: e.target.value as WatchedDisplayMode })
            }
          >
            {(Object.keys(WATCHED_MODE_LABELS) as WatchedDisplayMode[]).map((m) => (
              <option key={m} value={m}>
                {WATCHED_MODE_LABELS[m].label} — {WATCHED_MODE_LABELS[m].subtitle}
              </option>
            ))}
          </select>
        </label>

        <label style={{ display: "grid", gap: 6, fontSize: 13 }}>
          <span>Порог засчитывания просмотра: {settings.watchedThresholdPercent}%</span>
          <input
            type="range"
            min={50}
            max={99}
            value={settings.watchedThresholdPercent}
            onChange={(e) => onUpdateSettings({ watchedThresholdPercent: Number(e.target.value) })}
          />
        </label>
      </section>

      {/* System Dependencies */}
      <section className="card-panel">
        <div style={{ display: "flex", alignItems: "center", gap: 8, marginBottom: 10 }}>
          <Terminal size={18} color="var(--accent)" />
          <h3 style={{ margin: 0 }}>Системные компоненты ({deps?.os || "desktop"})</h3>
        </div>
        <div style={{ display: "grid", gap: 8, fontSize: 13 }}>
          <div>
            <strong>yt-dlp:</strong>{" "}
            {deps?.ytDlp ? (
              <span style={{ color: "var(--success)" }}>
                <CheckCircle2 size={13} style={{ verticalAlign: "-2px", marginRight: 4 }} />
                {deps.ytDlp}
              </span>
            ) : (
              <span style={{ color: "var(--warning)" }}>
                Не найден (CachyOS: <code>sudo pacman -S yt-dlp</code> | Windows:{" "}
                <code>winget install yt-dlp.yt-dlp</code>)
              </span>
            )}
          </div>
          <div>
            <strong>ffmpeg:</strong>{" "}
            {deps?.ffmpeg ? (
              <span style={{ color: "var(--success)" }}>{deps.ffmpeg}</span>
            ) : (
              <span style={{ color: "var(--warning)" }}>
                Не найден (нужен для склейки 1080p/4K при скачивании)
              </span>
            )}
          </div>
          <div>
            <strong>mpv:</strong>{" "}
            {deps?.mpv ? (
              <span style={{ color: "var(--success)" }}>{deps.mpv}</span>
            ) : (
              <span style={{ color: "var(--text-muted)" }}>
                Опционально — аппаратный Wayland/Vulkan-плеер (CachyOS: <code>sudo pacman -S mpv</code>)
              </span>
            )}
          </div>
        </div>
      </section>

      {/* Backup */}
      <section className="card-panel" style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 12, flexWrap: "wrap" }}>
        <div>
          <div style={{ fontWeight: 700 }}>Резервная копия JSON (совместима с Android)</div>
          <div style={{ fontSize: 12, color: "var(--text-muted)" }}>
            Экспорт и импорт подписок, умных коллекций и настроек
          </div>
        </div>
        <div style={{ display: "flex", gap: 8 }}>
          <button className="btn btn-secondary" onClick={handleExportBackup}>
            <Download size={14} />
            Экспорт JSON
          </button>
          <label className="btn btn-secondary" style={{ cursor: "pointer" }}>
            <Upload size={14} />
            Импорт JSON
            <input type="file" accept=".json" hidden onChange={handleImportBackupFile} />
          </label>
        </div>
      </section>
    </div>
  );
}
