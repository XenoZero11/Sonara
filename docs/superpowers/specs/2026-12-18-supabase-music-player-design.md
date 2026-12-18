# Sonara — Desain Pemutar Musik dengan Supabase

**Tanggal:** 2026-12-18
**Status:** Menunggu approval
**Konteks:** Tugas kuliah (non-komersial), project terpisah dari `ytmusic-remote`.

## Intent & Why

Sonara saat ini adalah salinan `ytmusic-remote`: aplikasi Android yang bisa
mengontrol YouTube Music di browser desktop lewat server Node + Chrome
extension. Untuk tugas kuliah, Sonara diposisikan ulang menjadi **pemutar
musik mandiri** untuk lagu milik sendiri (file MP3), tanpa ketergantungan pada
browser, cookie YouTube, atau server desktop.

Tugas mewajibkan penggunaan database. Supabase dipilih karena menyediakan
PostgreSQL, Auth, Storage, dan API siap pakai dalam satu layanan, sehingga
cocok untuk demo relasi tabel, RLS, dan CRUD tanpa mengelola server database
sendiri. Project ini tidak akan dikomersialkan.

## Goals

- Pengguna bisa daftar/login dengan Supabase Auth (email + password).
- Pengguna bisa meng-upload file MP3 miliknya ke Supabase Storage dan mengisi
  metadata lagu.
- Data `profiles`, `tracks`, `playlists`, `playlist_tracks`, `liked_songs`,
  dan `play_history` disimpan di Supabase Postgres dengan RLS per pengguna.
- Android memutar lagu dari Supabase Storage memakai Media3 ExoPlayer
  (streaming via signed URL, bukan mengunduh seluruh file lebih dulu).
- Fitur pemutar: Now Playing, play/pause, next/prev, seek, queue, shuffle,
  repeat, favorit (like), playlist (buat, tambah/hapus lagu, urutkan),
  riwayat putar, hapus lagu dari library, dan pencarian di library milik
  pengguna.
- UI Android yang sudah ada dipertahankan sedapat mungkin (Compose Material3,
  Hilt, Media3); layar pairing/remote diganti dengan alur login dan library
  milik sendiri.
- Menyertakan file migrasi SQL Supabase (`project/supabase/migrations/`) yang
  membuat tabel, trigger, RLS, bucket Storage, dan policy, plus panduan
  langkah setup di dashboard Supabase.

## Non-Goals

- Tidak ada kontrol YouTube Music di browser, tidak ada WebSocket remote,
  tidak ada QR pairing.
- Tidak memakai server Sonara (`server/`), Chrome extension (`extension/`),
  atau `web-app/` saat runtime. Folder-folder itu dibiarkan sebagai referensi
  dan tidak dihapus pada iterasi ini.
- Tidak ada integrasi YouTube Music/`ytmusicapi`/`yt-dlp`, tidak ada streaming
  lagu komersial dari internet.
- Tidak ada fitur sosial, berbagi library antar pengguna, atau kolaborasi
  playlist.
- Offline playback dan sinkronisasi cache Room bukan prioritas tahap pertama.
  Room yang sudah ada boleh dibiarkan tidak terpakai atau dibersihkan nanti.
- Tidak ada sinkronisasi realtime antar perangkat; data di-refetch saat layar
  dibuka/di-resume dan setelah mutasi.
- Email confirmation Supabase tidak dipakai untuk demo (lihat Setup Supabase);
  deep link/App Link untuk verifikasi email di luar cakupan.

## Constraints

- Git tetap lokal: tidak ada remote, tidak ada push ke GitHub. Jangan
  menyentuh `D:\Agent\OpenCode\youtube remote`.
- Supabase Free plan: maksimal ukuran satu file Storage 50 MB; kuota total
  terbatas. Bucket audio dibatasi `audio/mpeg`/`audio/mp3` dan 50 MB.
- Kunci Supabase yang ditanam di APK hanya `anon`/publishable key. Jangan
  pernah menaruh `service_role` key di aplikasi. Keamanan data mengandalkan
  RLS + Supabase Auth.
- Toolchain Android yang sudah ada dipertahankan: compileSdk/targetSdk 37,
  minSdk 24, Gradle 9.5.0, AGP 9.3.3, Kotlin bawaan AGP 9, Hilt 2.61,
  Compose BOM 2025.06.01, Media3 1.7.1, KSP (bukan kapt).

## Pendekatan yang Dipertimbangkan

1. **Room/SQLite lokal saja** — paling ringan dan sudah ada di project, tapi
   tidak menunjukkan database terpusat/relasional yang bisa didemokan lewat
   dashboard, dan data tidak sinkron antar perangkat.
2. **Supabase Postgres + Storage + Auth (dipilih)** — database PostgreSQL
   dengan dashboard/ERD, RLS, Storage untuk file MP3, Auth siap pakai.
   Kekurangan: butuh internet dan client Supabase di Android.
3. **Supabase + server Sonara untuk audio** — mempertahankan `ytmusicapi` +
   `yt-dlp` sebagai sumber lagu. Ditolak karena ketergantungan cookie
   browser, risiko rate limit, dan tidak sesuai fokus "lagu milik sendiri".

Dipilih pendekatan 2 karena paling sesuai dengan syarat tugas, paling
sederhana secara operasional, dan tidak melanggar batasan non-komersial.

## Desain

### Skema Database (Supabase Postgres)

Semua tabel data pengguna memiliki `user_id` dan RLS `auth.uid() = user_id`.

```sql
profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text,
  avatar_url text,
  created_at timestamptz not null default now()
)

tracks (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  title text not null,
  artist text,
  album text,
  duration_ms int,
  audio_path text not null,        -- <user_id>/<track_id>.mp3 di bucket audio
  cover_path text,                 -- opsional, bucket covers
  created_at timestamptz not null default now()
)

playlists (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  name text not null,
  description text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
)

playlist_tracks (
  playlist_id uuid not null references playlists(id) on delete cascade,
  track_id uuid not null references tracks(id) on delete cascade,
  position int not null,
  added_at timestamptz not null default now(),
  primary key (playlist_id, track_id)
)

liked_songs (
  user_id uuid not null references auth.users(id) on delete cascade,
  track_id uuid not null references tracks(id) on delete cascade,
  liked_at timestamptz not null default now(),
  primary key (user_id, track_id)
)

play_history (
  id bigint generated always as identity primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  track_id uuid not null references tracks(id) on delete cascade,
  played_at timestamptz not null default now()
)
```

- Trigger membuat baris `profiles` otomatis saat user baru mendaftar.
- Index: `tracks(user_id, created_at desc)`, `play_history(user_id, played_at desc)`.
- RLS policy untuk setiap tabel: user hanya bisa select/insert/update/delete
  baris miliknya. Untuk `liked_songs` dan `playlist_tracks`, kepemilikan
  dicek lewat `user_id`/playlist/track yang bersangkutan.

### Supabase Storage

- Bucket `audio` (private), limit 50 MB, MIME `audio/mpeg`/`audio/mp3`.
  Path objek: `<user_id>/<track_id>.mp3`.
- Bucket `covers` (private, opsional), path `<user_id>/<track_id>.<ext>`.
- Policy Storage: user hanya boleh upload/read/delete objek yang foldernya
  diawali `auth.uid()`.
- Playback: Android meminta **signed URL** (`createSignedUrl`, TTL ±1 jam)
  lalu memberikan URL itu ke ExoPlayer. Signed URL tidak disimpan permanen
  di database; diambil ulang saat track diputar.

### Android App

- Tambah `supabase-kt` (modul `auth-kt`, `postgrest-kt`, `storage-kt` beserta
  engine HTTP yang kompatibel) lewat version catalog Gradle. URL dan anon key
  Supabase dibaca dari `local.properties`/BuildConfig (tidak di-hardcode di
  source; `local.properties` sudah di-.gitignore).
- **Auth**: layar Login dan Register (email + password). Sesi disimpan oleh
  SessionManager `supabase-kt`. Logout menghapus sesi dan menghentikan player.
  Untuk demo, **Confirm email dimatikan** di dashboard Supabase (Authentication
  → Sign In / Providers → Email) supaya `signUp` langsung mengembalikan sesi
  dan masuk ke Library.
- **Navigasi/layar**:
  - Login/Register
  - Home/Library: daftar lagu milik user + tombol Upload
  - Upload: pilih file MP3 dari storage HP (SAF/document picker), isi/konfirmasi
    judul, artis, album, cover opsional; upload file ke Storage lalu insert
    metadata ke `tracks`. Durasi dibaca dari file (MediaMetadataRetriever).
  - Playlists: daftar playlist, buat/hapus, detail playlist (tambah/hapus lagu,
    atur urutan).
  - Liked Songs: daftar lagu yang di-like.
  - History: riwayat putar dari `play_history` (tampilkan 100 terbaru), bisa
    tap untuk memutar lagi. Setiap track mulai diputar dicatat sebagai baris
    baru (tanpa deduplikasi).
  - Now Playing: UI yang sudah ada dipertahankan (cover, judul, progress/seek,
    play/pause, next/prev, shuffle, repeat, queue, like).
  - Settings: tampilkan email user, tombol Logout.
- **Hapus lagu**: dari Library/detail track, dengan konfirmasi. Hapus objek
  Storage `audio/<user_id>/<track_id>.mp3` (dan cover bila ada) lalu hapus
  baris `tracks`; relasi di `playlist_tracks`/`liked_songs`/`play_history`
  ikut terhapus lewat cascade.
- **Upload gagal sebagian**: upload file dulu dengan UUID track yang sudah
  ditentukan, lalu insert baris `tracks`. Jika insert gagal, hapus objek
  Storage yang sudah ter-upload (compensating delete).
- **Repository layer**: repository Supabase menggantikan repository berbasis
  Retrofit/WebSocket/Room untuk alur library, playlist, like, history, dan
  playback. Model domain yang sudah ada dipertahankan sedapat mungkin agar UI
  tidak banyak berubah.
- **Playback**: ExoPlayer/Media3 tetap dipakai. Saat track dipilih, repository
  mengambil signed URL dari Storage, lalu ExoPlayer streaming dari URL
  tersebut. Queue, shuffle, repeat, MediaSession, notifikasi, audio focus
  memakai mekanisme yang sudah ada. Saat track mulai diputar, insert baris ke
  `play_history`.
- **Pencarian**: pencarian di library sendiri berdasarkan judul/artis/album
  (query ke Postgres dengan `ilike`, dibatasi milik user). Searching YouTube
  Music dan radio dihapus dari UI Sonara.

### Alur Utama

1. **Daftar/Login**: user mendaftar via Supabase Auth → trigger membuat
   `profiles` → masuk ke Library.
2. **Upload lagu**: pilih MP3 → upload ke `audio/<user_id>/<track_id>.mp3` →
   insert `tracks` → lagu muncul di Library.
3. **Putar lagu**: tap lagu → ambil signed URL → ExoPlayer play → catat
   `play_history`.
4. **Like**: toggle baris di `liked_songs`.
5. **Playlist**: CRUD `playlists` + `playlist_tracks` dengan urutan `position`.
6. **Hapus lagu**: hapus objek Storage → hapus baris `tracks`.

### Setup Supabase & Konfigurasi

- Deliverable SQL: `project/supabase/migrations/0001_init.sql` berisi tabel,
  trigger profil, index, RLS policy, pembuatan bucket `audio`/`covers`, dan
  policy `storage.objects`. Dijalankan lewat Supabase SQL Editor (atau CLI).
- Panduan langkah: buat project Supabase gratis → jalankan SQL → matikan
  Confirm email → salin Project URL dan anon/publishable key ke
  `project/android/local.properties` (misal `SUPABASE_URL=...`,
  `SUPABASE_ANON_KEY=...`), yang dibaca ke BuildConfig saat build.
- Karena project hosted belum ada, verifikasi build dilakukan lewat kompilasi
  dan unit test dengan fake repository/client; uji runtime manual dilakukan
  setelah user membuat project Supabase dan mengisi kredensial.

### Yang Diserahkan ke Builder

- Versi `supabase-kt` dan engine Ktor yang kompatibel dengan toolchain saat
  ini, serta detail konfigurasi BOM/version catalog.
- Detail migrasi file/screen lama yang tidak terpakai (boleh dibiarkan atau
  dihapus selama build tetap hijau).
- Bentuk UI persis layar Upload/Login selama mengikuti gaya Material3 yang
  sudah ada.
- Daftar PR/commit lokal yang diperlukan; tidak ada remote/push.
