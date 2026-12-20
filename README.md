# Sonara

Aplikasi mobile Flutter untuk YouTube Music — library, pencarian, upload MP3, playlist, riwayat pemutaran, dan pemutar audio dengan kontrol media di notifikasi — memakai backend Supabase. Dibuat untuk tugas kuliah.

Aplikasi ditulis dengan **Flutter/Dart** di folder `flutter/` dan memakai backend Supabase yang sama (Postgres + RLS + Storage).

## Fitur

- **Autentikasi**: daftar, masuk, dan keluar dengan email + password via Supabase Auth.
- **Library**: daftar lagu beserta cover, lagu yang disukai (Liked), playlist (buat, edit judul/deskripsi, hapus, tambah lagu, ubah urutan, hapus lagu).
- **Pencarian**: cari lagu dengan debounce 300 ms; putar langsung atau tambahkan ke playlist.
- **Upload**: unggah MP3 (maks. 50 MB) dengan cover opsional (JPEG/PNG/WebP, maks. 5 MB).
- **Now Playing**: play/pause, next/previous, seek, volume/mute, shuffle, repeat, like/dislike, antrean (queue), dan pemutaran latar belakang dengan notifikasi media.
- **Riwayat**: daftar lagu yang pernah diputar lengkap dengan timestamp.
- **Pengaturan**: tema (YouTube Music, Dark, Dark no-red), info versi, dan logout.

## Teknologi

- **Aplikasi**: Flutter 3.50 / Dart 3.14, Riverpod (Notifier/AsyncNotifier), go_router, `just_audio` + `just_audio_background` + `audio_session`, `supabase_flutter`, `cached_network_image`, `file_picker`, `audio_metadata_reader`, `shared_preferences`, `uuid`.
- **Backend**: Supabase (Auth, Postgres dengan RLS, Storage).

## Struktur repo

| Path | Isi |
|---|---|
| `flutter/` | Aplikasi Sonara (Flutter/Dart): kode di `lib/`, test di `test/`. |
| `supabase/` | Migrasi SQL dan panduan setup backend. |
| `docs/superpowers/` | Spec dan plan pengembangan (dokumen historis). |
| `server/`, `extension/`, `web-app/` | Komponen remote desktop lama (server Node/TypeScript, Chrome extension, halaman pairing) yang masih disimpan sebagai arsip. |

## Menyiapkan & menjalankan

1. Siapkan project Supabase dan jalankan migrasi sesuai [`supabase/README.md`](supabase/README.md).
2. Salin konfigurasi contoh ke file lokal (tidak di-commit):
   ```powershell
   Copy-Item flutter\config\supabase.example.json flutter\config\supabase.json
   ```
   Isi `SUPABASE_URL` dan `SUPABASE_ANON_KEY` dengan URL project dan **publishable/anon key** dari Supabase. Jangan pernah menaruh `service_role` key di aplikasi.
3. Ambil dependency dan jalankan aplikasi:
   ```powershell
   cd flutter
   flutter pub get
   flutter run
   ```

## Test & build

Dari folder `flutter/`:

```powershell
flutter test      # 277 test
flutter analyze   # harus 0 issue
```

Build APK debug dengan konfigurasi Supabase:

```powershell
flutter build apk --debug --dart-define-from-file=config/supabase.json
```

APK ada di `flutter\build\app\outputs\flutter-apk\app-debug.apk`.

## Catatan

- Aplikasi utama ada di `flutter/` dan ditulis dengan Flutter/Dart.
- `server/`, `extension/`, dan `web-app/` hanya arsip komponen remote desktop lama dan bukan bagian dari aplikasi Flutter.
