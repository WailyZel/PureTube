# PureTube Desktop (Tauri v2 — Linux CachyOS/COSMIC & Windows)

Десктопная версия PureTube с общей облачной синхронизацией (Firestore) с Android-приложением, поиском и загрузкой видео через `yt-dlp`, автопропуском рекламы через **SponsorBlock** и запуском 1080p/4K в `mpv`.

---

## 1. Настройка `.env` (опционально для Cloud Sync)

Без `.env` приложение работает полностью локально. Чтобы подключить ваш Google-аккаунт и синхронизацию с Android PureTube:

1. Скопируйте `.env.example` в `.env`:
   ```bash
   cp .env.example .env
   ```
2. В Firebase Console (`gen-lang-client-0825041451`) добавьте **Web App** и впишите `VITE_FIREBASE_API_KEY` и `VITE_FIREBASE_APP_ID`.
3. В Google Cloud Console создайте **OAuth 2.0 Client ID** с типом **Desktop app** и впишите `VITE_GOOGLE_OAUTH_CLIENT_ID` (и `VITE_GOOGLE_OAUTH_CLIENT_SECRET`, если выдан).

> Вход в Google на Linux и Windows работает через системный браузер по **Loopback + PKCE** (`127.0.0.1`), без ограничений WebView.

---

## 2. Сборка на CachyOS + COSMIC (Arch Linux / Wayland)

Установите системные зависимости:
```bash
sudo pacman -S --needed base-devel webkit2gtk-4.1 gtk3 libayatana-appindicator \
  openssl librsvg rust nodejs npm yt-dlp ffmpeg mpv
```

Запуск в режиме разработки:
```bash
cd desktop-tauri
npm install
npm run tauri dev
```

Сборка и установка нативного пакета в систему через `makepkg`:
```bash
cd desktop-tauri
makepkg -si
```
После установки PureTube появится в лаунчере **COSMIC**.

*Примечание для NVIDIA на Wayland*: если в редких случаях окно WebKitGTK отображается пустым, запускайте с переменной:
```bash
WEBKIT_DISABLE_DMABUF_RENDERER=1 puretube
```

---

## 3. Сборка на Windows 10 / 11

Установите зависимости (PowerShell):
```powershell
winget install Rustlang.Rustup OpenJS.NodeJS.LTS Microsoft.VisualStudio.2022.BuildTools yt-dlp.yt-dlp Gyan.FFmpeg
# Опционально для внешнего плеера:
winget install mpv.net
```
*(В Visual Studio Build Tools выберите рабочую нагрузку «Разработка классических приложений на C++».)*

Сборка `.msi` и `.exe` установщика:
```powershell
cd desktop-tauri
npm install
npm run tauri build
```
Готовые установщики появятся в `desktop-tauri/src-tauri/target/release/bundle/`.
