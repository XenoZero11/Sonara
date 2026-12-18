# Sonara — Panduan Project

**Bahasa**: Indonesia.

**Sonara** adalah aplikasi remote/player YouTube Music untuk **tugas kuliah**. Isinya salinan mandiri dari project `ytmusic-remote` (folder asli: `D:\Agent\OpenCode\youtube remote\project\ytmusic-remote`). Folder asli itu project serius pemiliknya — **jangan pernah mengubah, meng-commit, atau mem-push apa pun ke sana dari sesi ini**.

## Aturan isolasi

- Lokasi repo git: `D:\Agent\OpenCode\Sonara\project\` (folder kerja sesi: `D:\Agent\OpenCode\Sonara`). Semua path di panduan ini relatif terhadap `project\`.
- Git: remote `origin` = `https://github.com/XenoZero11/Sonara.git` — repo GitHub **Sonara sendiri**, terpisah dari repo project asli. Boleh commit dan push ke `origin` (branch `main` atau branch kerja). **Jangan pernah push ke `XenoZero11/ytmusic-remote`** atau menambah remote ke repo asli.
- Identitas Android: `applicationId = "com.sonara.app"`, label aplikasi **Sonara**. Namespace dan package Kotlin internal masih `com.ytmusic.remote` (sengaja, tidak perlu di-refactor). APK Sonara aman dipasang berdampingan dengan aplikasi asli di emulator/HP yang sama.
- Port default Sonara **8766** (server, default URL extension, dan port pairing default Android), berbeda dari project asli yang memakai **8765**. Server Sonara dan server asli bisa berjalan bersamaan tanpa bentrok; port server tetap bisa di-override lewat env `PORT`.
- Jangan menyentuh `D:\Agent\OpenCode\youtube remote` (termasuk server/emulator yang sedang dipakainya).

## Struktur

| Folder | Isi |
|---|---|
| `android/` | Aplikasi Android native Kotlin: Compose Material3, Hilt, Retrofit + Moshi (KSP, **jangan kapt**), Room, Media3/ExoPlayer, OkHttp WebSocket. |
| `server/` | Server desktop Node/TypeScript (Express 4 + `ws`) port 8766, jembatan Python JSON-lines (`ytmusicapi` + `yt-dlp`). |
| `extension/` | Chrome extension Manifest V3 (unpacked) yang meneruskan cookie & kontrol tab YouTube Music desktop. Tanpa dependency npm. |
| `web-app/` | Halaman pairing/QR statis. |
| `docs/superpowers/` | Spec kontrak API native & plan lama dari project asli (referensi arsitektur, bukan aturan yang mengikat Sonara). |

## Menjalankan & menguji

- **Server** (dependencies sudah ter-install di `server/node_modules`):
  - `cd server; npm test` — Jest, 18 suite / 161 test.
  - `cd server; npx tsc --noEmit` — typecheck.
  - `cd server; npx tsx src/index.ts` — jalankan server (port 8766; override `PORT`).
  - Python global 3.14.11 tersedia dengan `ytmusicapi 1.12.4` dan `yt-dlp`; tidak ada `.venv`.
- **Extension**: `cd extension; npm test` (`node --test tests/`, 17 test). Muat unpacked dari `chrome://extensions` → folder `extension/`.
- **Android**: butuh `JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"`.
  - `cd android; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain` — 28 suite / 317 test + APK.
  - APK: `android\app\build\outputs\apk\debug\app-debug.apk`.
  - `connectedDebugAndroidTest` butuh emulator; test ini meng-uninstall app setelah selesai.
  - Toolchain: Gradle 9.5.0, AGP 9.3.3, compileSdk/targetSdk 37, minSdk 24, KSP 2.3.15, Hilt 2.61, Compose BOM 2025.06.01, Media3 1.7.1, Retrofit 3.0.0, OkHttp 5.1.0, Moshi 1.15.2, Room 2.8.5.
- **Emulator** (kalau tersedia): `adb` di `C:\Users\davai\AppData\Local\Android\Sdk\platform-tools\adb.exe`, AVD `Medium_Phone_API_37.0`. Untuk server lokal di PC dari emulator: `adb -s emulator-5554 reverse tcp:8766 tcp:8766`.

## Status fitur (salinan per 18 Des 2026)

- Sudah jalan & teruji di emulator: pairing (QR/manual), Now Playing live via WebSocket, Play/Pause/Next/Prev, Like/Dislike, Shuffle, Repeat, Mute, Seek, Volume, Queue, Start radio, Search lagu & video (debounce, pagination, history), Library (Liked Songs, Playlists, Create playlist), Settings (Save & reconnect, Clear cache, Log out).
- Diketahui belum didukung penuh: hasil search filter **Artists / Albums / Playlists** — server hanya menormalkan hasil berbentuk lagu, jadi chip tersebut saat ini menampilkan pesan error (`Search failed — the desktop app is not reachable.`). Perlu desain/plan baru kalau mau dibuat.
- Uji dengan cookie YouTube Music asli (library berisi data, simpan playlist) belum terverifikasi karena butuh ekstensi terpasang di Chrome dengan tab `music.youtube.com` yang login.
- Fitur yang sengaja ditunda di project asli: auto-refetch stream URL saat 403, antrean perintah offline.
- Dokumen di `docs/superpowers/` adalah plan/spec historis dari project asli dan masih menyebut port 8765; default Sonara sekarang 8766.
