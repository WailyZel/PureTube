import { Bell, BellOff, Download, Plus, Trash2, Upload } from "lucide-react";
import { useState } from "react";
import { exportSubscriptionsCsv, parseTakeoutOrUrls } from "../services/storage";
import { isTauriRuntime, resolveChannel } from "../services/tauriBridge";
import type { ChannelItem, VideoItem } from "../types/models";

interface SubscriptionsViewProps {
  channels: ChannelItem[];
  onSubscribe: (channel: ChannelItem, recentVideos: VideoItem[]) => void;
  onUnsubscribe: (channelId: string) => void;
  onToggleBell: (channelId: string) => void;
}

export function SubscriptionsView({
  channels,
  onSubscribe,
  onUnsubscribe,
  onToggleBell,
}: SubscriptionsViewProps) {
  const [input, setInput] = useState("");
  const [importText, setImportText] = useState("");
  const [showImport, setShowImport] = useState(false);
  const [busy, setBusy] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const handleAddSingle = async (e: React.FormEvent) => {
    e.preventDefault();
    const raw = input.trim();
    if (!raw) return;
    if (!isTauriRuntime()) {
      setErrorMsg("Добавление каналов через yt-dlp работает в desktop-приложении Tauri.");
      return;
    }
    setBusy(true);
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const res = await resolveChannel(raw);
      onSubscribe(res.channel, res.videos);
      setInput("");
      setStatusMsg(`Подписка на «${res.channel.name}» добавлена (${res.videos.length} видео)`);
    } catch (err: any) {
      setErrorMsg(err?.message || String(err));
    } finally {
      setBusy(false);
    }
  };

  const handleBulkImport = async () => {
    const urls = parseTakeoutOrUrls(importText);
    if (urls.length === 0) {
      setErrorMsg("Не найдено корректных ссылок на каналы YouTube.");
      return;
    }
    setBusy(true);
    setErrorMsg(null);
    let ok = 0;
    for (const u of urls) {
      try {
        const res = await resolveChannel(u);
        onSubscribe(res.channel, res.videos);
        ok++;
      } catch {
        // continue remaining channels
      }
    }
    setBusy(false);
    setShowImport(false);
    setImportText("");
    setStatusMsg(`Импортировано каналов: ${ok} из ${urls.length}`);
  };

  const handleExportCsv = () => {
    const csv = exportSubscriptionsCsv(channels);
    const blob = new Blob([csv], { type: "text/csv;charset=utf-8;" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "puretube-subscriptions.csv";
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div>
      <div className="page-header">
        <div>
          <h1 className="page-title">Подписки ({channels.length})</h1>
          <div style={{ fontSize: 13, color: "var(--text-muted)", marginTop: 2 }}>
            Синхронизируются с Android PureTube через Firestore
          </div>
        </div>
        <div style={{ display: "flex", gap: 8 }}>
          <button className="btn btn-secondary" onClick={() => setShowImport((v) => !v)}>
            <Upload size={15} />
            Импорт Takeout CSV
          </button>
          <button
            className="btn btn-secondary"
            onClick={handleExportCsv}
            disabled={channels.length === 0}
          >
            <Download size={15} />
            Экспорт CSV
          </button>
        </div>
      </div>

      <form
        className="card-panel"
        onSubmit={handleAddSingle}
        style={{ display: "flex", gap: 10, alignItems: "center" }}
      >
        <input
          style={{ flex: 1 }}
          placeholder="Вставьте URL канала, UC... ID или @handle (например: @linustechtips)"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          disabled={busy}
        />
        <button className="btn btn-primary" type="submit" disabled={busy || !input.trim()}>
          <Plus size={16} />
          {busy ? "Загрузка..." : "Подписаться"}
        </button>
      </form>

      {showImport && (
        <div className="card-panel">
          <div style={{ fontWeight: 600, marginBottom: 8 }}>
            Импорт подписок из Google Takeout (subscriptions.csv) или списка URL
          </div>
          <textarea
            rows={5}
            style={{ width: "100%", marginBottom: 10 }}
            placeholder="Вставьте содержимое subscriptions.csv или ссылки построчно..."
            value={importText}
            onChange={(e) => setImportText(e.target.value)}
          />
          <div style={{ display: "flex", gap: 8, justifyContent: "flex-end" }}>
            <button className="btn btn-secondary" onClick={() => setShowImport(false)}>
              Отмена
            </button>
            <button className="btn btn-primary" onClick={handleBulkImport} disabled={busy}>
              Импортировать
            </button>
          </div>
        </div>
      )}

      {statusMsg && (
        <div className="banner-info" style={{ marginBottom: 14 }}>
          {statusMsg}
        </div>
      )}
      {errorMsg && (
        <div className="banner-error" style={{ marginBottom: 14 }}>
          {errorMsg}
        </div>
      )}

      {channels.length === 0 ? (
        <div className="empty-box">
          <div>У вас пока нет локальных или синхронизированных подписок.</div>
        </div>
      ) : (
        <div
          style={{
            display: "grid",
            gridTemplateColumns: "repeat(auto-fill, minmax(310px, 1fr))",
            gap: 12,
          }}
        >
          {channels.map((ch) => (
            <div
              key={ch.id}
              className="card-panel"
              style={{
                marginBottom: 0,
                display: "flex",
                alignItems: "center",
                gap: 12,
              }}
            >
              {ch.avatarUrl ? (
                <img
                  src={ch.avatarUrl}
                  alt={ch.name}
                  style={{ width: 46, height: 46, borderRadius: "50%", objectFit: "cover" }}
                />
              ) : (
                <div
                  style={{
                    width: 46,
                    height: 46,
                    borderRadius: "50%",
                    background: "var(--accent-soft)",
                    color: "var(--accent)",
                    display: "grid",
                    placeItems: "center",
                    fontWeight: 700,
                  }}
                >
                  {ch.name.slice(0, 1).toUpperCase()}
                </div>
              )}

              <div style={{ flex: 1, minWidth: 0 }}>
                <div
                  style={{
                    fontWeight: 600,
                    overflow: "hidden",
                    textOverflow: "ellipsis",
                    whiteSpace: "nowrap",
                  }}
                >
                  {ch.name}
                </div>
                <div style={{ fontSize: 12, color: "var(--text-muted)" }}>
                  {ch.subscriberCount > 0
                    ? `${ch.subscriberCount.toLocaleString()} подп.`
                    : ch.rawId || ch.id}
                </div>
              </div>

              <button
                className={`icon-btn ${ch.notificationsEnabled ? "active" : ""}`}
                onClick={() => onToggleBell(ch.id)}
                title="Уведомления о новых видео"
              >
                {ch.notificationsEnabled ? <Bell size={16} /> : <BellOff size={16} />}
              </button>
              <button
                className="icon-btn"
                onClick={() => onUnsubscribe(ch.id)}
                title="Отписаться"
              >
                <Trash2 size={16} />
              </button>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
