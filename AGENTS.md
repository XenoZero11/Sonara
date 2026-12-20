# Sonara — Panduan Project

**Bahasa**: Indonesia.

**Sonara** adalah aplikasi mobile Flutter/Dart untuk **tugas kuliah**: player/remote YouTube Music dengan backend Supabase. Project asalnya (`ytmusic-remote`) ada di `D:\Agent\OpenCode\youtube remote\project\ytmusic-remote` — folder itu milik pemiliknya, **jangan pernah mengubah, meng-commit, atau mem-push apa pun ke sana dari sesi ini**.

## Aturan isolasi

- Lokasi repo git: `D:\Agent\OpenCode\Sonara\project\` (folder kerja sesi: `D:\Agent\OpenCode\Sonara`). Semua path di panduan ini relatif terhadap `project\`.
- Git: remote `origin` = `https://github.com/XenoZero11/Sonara.git` — repo GitHub **Sonara sendiri**. Boleh commit dan push ke `origin` (branch `main` atau branch kerja). **Jangan pernah push ke `XenoZero11/ytmusic-remote`** atau menambah remote ke repo asli.
- Identitas Android: `applicationId = "com.sonara.app"`, label aplikasi **Sonara**, ditulis dengan Flutter/Dart di `flutter/`.
- Backend Supabase hosted adalah sumber data bersama — **jangan ubah skema/RLS/bucket**. Hanya publishable/anon key yang boleh masuk aplikasi; jangan pernah `service_role`. File `flutter/config/supabase.json` gitignored dan **tidak boleh di-commit atau dicetak isinya**.
- Jangan menyentuh `D:\Agent\OpenCode\youtube remote` (termasuk server/emulator yang sedang dipakainya).
- Aplikasi Kotlin lama sudah dihapus dari repo Sonara (masih ada di riwayat git).

## Struktur

| Folder | Isi |
|---|---|
| `flutter/` | Aplikasi Sonara (Flutter/Dart): `lib/` kode, `test/` test. Fitur di `lib/features/` (auth, library, player, search, upload, history, settings), inti di `lib/core/`. |
| `supabase/` | Migrasi SQL (`migrations/0001_init.sql`) dan panduan setup backend (`README.md`). |
| `server/` | Arsip komponen remote desktop lama: Node/TypeScript (Express 4 + `ws`) port 8766, jembatan Python JSON-lines (`ytmusicapi` + `yt-dlp`). |
| `extension/` | Arsip Chrome extension Manifest V3 lama (unpacked), tanpa dependency npm. |
| `web-app/` | Arsip halaman pairing/QR statis lama. |
| `docs/superpowers/` | Spec & plan pengembangan (historis; sebagian masih menyebut app Kotlin/port 8765). |

## Menjalankan & menguji

- **Flutter** (dari `flutter/`):
  - `flutter test` — seluruh suite (saat ini 277 test).
  - `flutter analyze` — harus `No issues found!`.
  - `flutter build apk --debug --dart-define-from-file=config/supabase.json` — butuh `flutter/config/supabase.json` lokal (salin dari `flutter/config/supabase.example.json`).
  - APK: `flutter\build\app\outputs\flutter-apk\app-debug.apk`.
  - Toolchain: Flutter 3.50 / Dart 3.14; Riverpod (manual Notifier/AsyncNotifier), go_router, just_audio + just_audio_background + audio_session, supabase_flutter, cached_network_image, file_picker, audio_metadata_reader, shared_preferences, uuid. Tanpa codegen.
- **Emulator** (kalau tersedia): `adb` di `C:\Users\davai\AppData\Local\Android\Sdk\platform-tools\adb.exe`, AVD `Medium_Phone_API_37.0`.
- **Server lama** (arsip, dependencies di `server/node_modules`): `cd server; npm test` (Jest, 18 suite / 161 test); `npx tsc --noEmit`; `npx tsx src/index.ts` (port 8766). Python global 3.14.11 dengan `ytmusicapi` 1.12.4 dan `yt-dlp`.
- **Extension lama** (arsip): `cd extension; npm test` (`node --test tests/`, 17 test).

## Status fitur

- Sudah jalan & teruji di emulator: auth (daftar/masuk/keluar), Library (Songs, Liked, Playlists + detail/edit), Search, Upload MP3 + cover, Now Playing (play/pause/next/prev/seek/volume/mute/shuffle/repeat/like/queue), notifikasi media di shade, History, Settings (tema + logout), upload cleanup.
- Belum terverifikasi: kontrol media di **lockscreen** (keyguard emulator nonaktif); perlu uji di perangkat/keyguard aktif.
- Bukan bagian aplikasi Flutter: `server/`, `extension/`, `web-app/` (komponen remote lama yang diarsipkan).
- Dokumen di `docs/superpowers/` adalah spec/plan historis (termasuk plan rewrite Flutter dan plan app Kotlin yang sudah dihapus).
