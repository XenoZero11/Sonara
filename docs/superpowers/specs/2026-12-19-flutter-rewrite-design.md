# Sonara — Desain Rewrite Penuh ke Flutter

**Tanggal:** 2026-12-19
**Status:** Menunggu approval
**Konteks:** Tugas kuliah (non-komersial). Lanjutan dari desain
`2026-12-18-supabase-music-player-design.md`; backend Supabase tidak berubah.

## Intent & Why

Sonara awalnya ditulis sebagai aplikasi Android native Kotlin (Compose + Hilt +
Media3) di `project/android/`. Ternyata tugas kuliah mewajibkan aplikasi dibuat
dengan **Flutter**. Karena backend Supabase (Auth, Postgres + RLS, Storage,
akun demo, dan 100 lagu contoh) sudah jadi dan tidak bergantung pada bahasa
client, aplikasi akan **ditulis ulang penuh di Flutter** dengan fitur setara
app Kotlin saat ini. Tujuannya satu aplikasi Flutter yang bisa dipakai untuk
demo tugas: login, upload lagu, kelola library/playlist, putar musik dengan
kontrol lengkap, dan data tersimpan di Supabase.

## Goals

- Aplikasi Flutter baru di `project/flutter/` dengan identitas **Sonara**
  (`applicationId`/package `com.sonara.app`, label Sonara, minSdk 24), memakai
  ulang project Supabase `fxogrzercuugoecgsrkd` tanpa perubahan skema.
- Paritas fitur dengan app Kotlin saat ini:
  - Auth email + password (Sign in / Create account), sesi bertahan setelah
    app ditutup, logout menghentikan pemutaran.
  - Upload MP3 (maks 50 MB) + metadata (judul, artis, album) + cover opsional
    (JPEG/PNG/WebP) ke Supabase Storage, lalu insert baris `tracks`.
  - Library dengan tab Songs / Liked / Playlists; hapus lagu dengan konfirmasi;
    liked songs bisa di-unlike lewat swipe; playlist CRUD, tambah/hapus lagu,
    dan urutkan ulang lagu (drag handle).
  - Now Playing: streaming via signed URL, play/pause, next/prev, seek, queue
    sheet, shuffle, repeat (NONE/ALL/ONE), like, volume + mute, kontrol
    notifikasi/lockscreen dan background playback.
  - Search library sendiri (judul/artis/album, debounce 300 ms), long-press
    untuk Play now / Add to playlist.
  - History 100 putaran terakhir dari `play_history`; tap untuk memutar lagi.
  - Settings: email, theme (YouTube Music / Dark), versi app, logout.
- Kualitas yang dipertahankan: error handling ramah pengguna, RLS + publishable
  key saja, kompensasi upload/delete agar tidak ada objek Storage yatim, dan
  layout Now Playing tidak overlap di layar pendek.
- TDD: setiap unit logika dan perilaku layar diuji dengan `flutter test`;
  verifikasi akhir di emulator dengan akun demo.

## Non-Goals

- Tidak menambah fitur baru di luar paritas (tidak ada offline cache/Room,
  halaman Album/Artis, profil/avatar, statistik, realtime multi-device,
  lirik, format selain MP3, upload banyak file sekaligus, atau bahasa
  Indonesia). Semua itu kandidat iterasi berikutnya.
- Tidak mengubah skema/RLS/bucket Supabase, tidak membuat project Supabase
  baru, tidak mengganti akun/data demo.
- Tidak memakai `server/`, `extension/`, `web-app/`, WebSocket remote, QR
  pairing, atau YouTube Music.
- Tidak menghapus/mengubah `project/android/` (tetap disimpan sebagai referensi
  perilaku sampai paritas terverifikasi). Tidak menyentuh
  `D:\Agent\OpenCode\youtube remote`.
- Tidak ada push ke remote; commit hanya lokal.

## Constraints

- Bahasa dokumentasi dan pesan ke pengguna: Indonesia; teks UI aplikasi
  mengikuti app Kotlin (Bahasa Inggris, sesuai string yang sudah ada).
- Hanya `SUPABASE_URL` dan publishable key (`sb_publishable_...`) yang masuk
  APK. Tidak pernah `service_role`. Kredensial tidak di-commit: file
  `flutter/config/supabase.json` di-.gitignore, contohnya
  `config/supabase.example.json` di-commit, dibaca lewat
  `--dart-define-from-file=config/supabase.json`.
- Toolchain terpasang: Flutter 3.50.0 / Dart 3.14.0 (`C:\src\flutter`),
  Android SDK platform 37 + build-tools 36, JDK Android Studio, emulator
  `Medium_Phone_API_37.0` (`emulator-5554`).
- Supabase Free plan: file audio maks 50 MB, bucket `audio` hanya
  `audio/mpeg`/`audio/mp3`, bucket `covers` maks 5 MB
  (`image/jpeg`, `image/png`, `image/webp`), signed URL TTL 3600 detik.
- Flutter dan Kotlin memakai `applicationId` yang sama (`com.sonara.app`);
  memasang APK Flutter di emulator akan menggantikan app Kotlin yang terpasang.
  Itu diterima; source Kotlin tetap utuh di repo.
- Tidak ada dependency code generation (tanpa `build_runner`), supaya alur
  build/test sederhana.

## Pendekatan yang Dipertimbangkan

1. **Rewrite penuh ke Flutter (dipilih)** — aplikasi Flutter mandiri di
   `project/flutter/`, memakai ulang backend, desain, dan akun demo. App
   Kotlin disimpan sebagai referensi. Trade-off: seluruh UI, state, playback
   service, dan upload ditulis ulang di Dart; tapi hasilnya satu codebase
   Flutter yang sesuai syarat tugas.
2. **Flutter MVP dulu, fitur menyusul** — Auth + Library + Now Playing +
   Upload dulu, sisanya kemudian. Lebih cepat terlihat jalan, tapi tugas
   berisiko dinilai belum lengkap dan paritas terbelah dua tahap.
3. **Hybrid Flutter + Kotlin** — Flutter hanya shell, pemutar lewat platform
   channel ke Media3 Kotlin. Ditolak: tetap butuh jembatan state/notifikasi
   yang rumit, sulit dijelaskan sebagai "aplikasi Flutter", dan lebih rapuh
   daripada rewrite.

Keputusan user: **opsi 1, rewrite penuh ke Flutter**.

### Keputusan teknis (call dari pembuat desain)

- **State management:** `flutter_riverpod` (Notifier/AsyncNotifier manual,
  tanpa codegen). Provider app-scoped untuk auth, player, theme; provider per
  fitur untuk library/search/history/upload/playlist.
- **Navigasi:** `go_router` dengan `StatefulShellRoute.indexedStack` untuk 5
  tab (`Library`, `Playing`, `Search`, `History`, `Settings`); route anak
  Library (`/library/upload`, `/library/playlists/:id`) berada di dalam branch
  Library sehingga bottom bar tetap tampil, sama seperti app Kotlin. Redirect
  auth berdasarkan state sesi.
- **Backend client:** `supabase_flutter` (Auth, Postgrest, Storage) —
  satu-satunya client Supabase. Sesi dipulihkan otomatis oleh SDK; status auth
  dibaca dari `onAuthStateChange`.
- **Playback:** `just_audio` + `just_audio_background` dengan satu
  `AudioPlayer` app-scoped. Queue direpresentasikan sebagai
  `ConcatenatingAudioSource` berisi `AudioSource.uri(signedUrl)` dengan
  `MediaItem` tag (id, title, artist, artUri) supaya notifikasi/lockscreen
  punya tombol prev/play-pause/next dan metadata. Signed URL audio untuk satu
  queue diambil segar (batch `createSignedUrls`, fallback per-track) saat queue
  dimulai. Controller membungkus engine di balik interface agar bisa diuji
  dengan fake tanpa platform channel.
- **Pemilih file:** `file_picker` untuk audio (MP3) dan cover
  (JPEG/PNG/WebP), tanpa plugin terpisah dan tanpa izin storage permanen.
- **Metadata file:** `audio_metadata_reader` untuk membaca durasi MP3 (fallback
  0 ms bila gagal, sama seperti Kotlin); judul default dari nama file.
- **Cover:** `cached_network_image` untuk menampilkan signed URL cover dari
  `covers` bucket (cache disk/memori bawaan).
- **Tema:** `shared_preferences`, key `theme`, nilai `youtube_music` (default)
  atau `dark_no_red`. Tidak memakai dynamic color di Flutter; kedua skema
  dipatok persis seperti skema brand Kotlin.
- **Versi package:** versi stable terbaru yang kompatibel dengan Flutter
  3.50.0 / Dart 3.14.0 di-resolve saat scaffold dan dicatat di `pubspec.lock`
  (mulai dari: `supabase_flutter`, `just_audio`, `just_audio_background`,
  `flutter_riverpod`, `go_router`, `file_picker`, `shared_preferences`,
  `cached_network_image`, `audio_metadata_reader`, `uuid`).

## Desain

### Struktur Project

```
project/flutter/
  pubspec.yaml
  config/supabase.example.json      # template di-commit
  config/supabase.json              # asli, di-.gitignore
  lib/
    main.dart                       # inisialisasi Supabase, just_audio_background, ProviderScope
    app.dart                        # MaterialApp.router + theme + router
    core/                           # config, supabase client, theme, error mapping, widget umum
    features/
      auth/                         # data (auth gateway), domain, presentation (AuthScreen)
      library/                      # tracks, liked, playlists, playlist detail
      upload/                       # upload flow + file picker/reader
      player/                       # playback engine, controller, Now Playing, queue sheet
      search/                       # search library + add-to-playlist sheet
      history/                      # history list
      settings/                     # theme repository, settings screen
  test/                             # unit + widget test per fitur, fake repository/engine
  android/                          # hasil flutter create, package com.sonara.app
```

Konfigurasi dibaca lewat `const String.fromEnvironment('SUPABASE_URL')` dan
`SUPABASE_ANON_KEY`. Jika kosong, app tetap start dan layar Auth menampilkan
pesan konfigurasi yang jelas (tidak crash), seperti perilaku
`SupabaseConfig` Kotlin. Perintah build/run standar:
`flutter run --dart-define-from-file=config/supabase.json`.

### Skema & Kontrak Supabase (tidak berubah)

Memakai `project/supabase/migrations/0001_init.sql`: tabel `profiles`,
`tracks`, `playlists`, `playlist_tracks`, `liked_songs`, `play_history`;
RLS `auth.uid() = user_id`; bucket private `audio` dan `covers`; trigger profil
dan `updated_at`. Semua repository Flutter meniru kontrak repository Kotlin:

- **AuthGateway**: `currentSession`, `signUp`, `signIn`, `signOut`. Validasi
  sebelum jaringan: email wajib, password minimal 6 karakter, konfirmasi
  password harus sama saat sign up. `signOut` selalu mengosongkan state lokal
  walau panggilan remote gagal. Pesan error Supabase dipetakan ke pesan yang
  bisa ditampilkan.
- **TrackRepository**:
  - `getTracks`: select `tracks` milik user, urut `created_at desc`; ambil
    `liked_songs` milik user; tanda tangani cover via `createSignedUrls` batch
    (TTL 3600, kegagalan cover → `null`, tidak menggagalkan daftar).
  - `searchTracks(query)`: trim; kosong → `[]`; `ilike` `%escaped%` pada
    title/artist/album (escape `\`, `%`, `_`), urut terbaru.
  - `uploadTrack`: validasi judul tidak blank, audio tidak kosong, ukuran
    audio/cover ≤ batas; UUID track dibuat client; upload audio ke
    `audio/<uid>/<id>.mp3` (`upsert: false`, content-type `audio/mpeg`), lalu
    cover ke `covers/<uid>/<id>.<ext>` (jpeg→jpg/png/webp), lalu insert row.
    Kompensasi: cover gagal → hapus audio; insert gagal → hapus cover lalu
    audio; batal/exception tetap membersihkan best-effort.
  - `deleteTrack`: hapus objek audio (dan cover bila ada) dulu, baru hapus row
    dengan filter `user_id` + `id` (cascade membersihkan relasi).
  - `getSignedAudioUrl`: signed URL TTL 3600 untuk `audio_path`.
  - `getLikedTracks`: urut `liked_at desc`, join ke `tracks`, cover ditandatangani.
  - `setLiked`: insert/delete `liked_songs`; idempoten (insert dengan
    `ignoreDuplicates` agar toggle ganda tidak error PK).
- **PlaylistRepository**:
  - `getPlaylists`: urut `created_at desc` + jumlah track dari `playlist_tracks`.
  - `getPlaylistTracks`: `playlist_tracks` urut `position`, dipetakan ke
    `tracks` (lengkapi cover signed).
  - `createPlaylist`: trim nama (wajib), deskripsi opsional; UUID client.
  - `deletePlaylist`: filter `user_id` + `id`.
  - `addTrack`: abaikan jika sudah ada; `position = max + 1`.
  - `removeTrack`: hapus baris lalu rapatkan posisi sisa menjadi `0..n-1`.
  - `reorderTracks(orderedIds)`: validasi daftar adalah permutasi persis dari
    track saat ini sebelum menulis ulang semua `position`.
- **HistoryRepository**:
  - `recordPlay(trackId)`: insert satu baris baru `play_history` setiap track
    mulai diputar (tanpa deduplikasi); kegagalan diabaikan dan tidak
    mengganggu playback.
  - `getRecent(limit ≤ 100)`: urut `played_at desc`, skip baris yang track-nya
    sudah dihapus; timestamp ISO diparse dan ditampilkan `yyyy-MM-dd HH:mm`
    (waktu lokal; fallback string bila parse gagal).

### Playback

- **State model** setara `PlaybackSnapshot` Kotlin: track aktif, queue,
  currentIndex, isPlaying, positionMs, durationMs, volume (0..1), muted,
  shuffle, repeatMode (`none`/`all`/`one`), likeStatus (dari `isLiked`), error.
- **Perilaku**:
  - `playTrack(track, queue, index)`: queue kosong → `[track]`; jika shuffle
    aktif, queue menjadi `[track] + sisa diacak`, current = 0; selain itu queue
    dan index sesuai pilihan. Resolve signed URL untuk queue, mulai playback,
    catat history sekali untuk track yang mulai diputar.
  - Next/Previous/PlayAt mengikuti aturan Kotlin: next di akhir hanya wrap bila
    repeat ALL, previous di awal wrap ke terakhir bila ALL (dan queue > 1),
    selain itu seek ke 0. Repeat ONE mengulang track saat habis; repeat ALL
    wrap; repeat NONE berhenti di akhir queue. Cycle repeat:
    NONE → ALL → ONE → NONE.
  - Shuffle on/off menyimpan urutan asli dan mengembalikannya saat off; track
    aktif tetap aktif.
  - Seek di-clamp `0..duration`; slider scrub ditahan lokal selama drag.
  - Volume + mute diterapkan ke player; audio focus/ducking mengandalkan
    `just_audio`/`audio_session` (music configuration).
  - Like toggle memanggil repository; sukses → update track aktif + queue;
    gagal → error ditampilkan tanpa mengubah state.
  - Error playback/like tampil sebagai snackbar dan tidak mematikan UI.
- **Notifikasi & background**: `JustAudioBackground.init` dengan channel
  `playback`; `MediaItem` membawa judul, artis, dan cover signed URL; tombol
  previous/play-pause/next di notifikasi dan lockscreen menggerakkan queue yang
  sama. Playback berlanjut saat app di background.
- **Batasan yang diketahui (sama dengan Kotlin):** signed URL berlaku 1 jam;
  tidak ada auto-refetch saat 403. Queue tidak dipersist antar restart app.

### Layar & Perilaku UI

Semua layar memakai Material 3 dark theme, teks UI Inggris seperti app Kotlin.

1. **Auth** (`/login`) — judul "Sonara", tagline, tab "Sign in" / "Create
   account", field Email, Password, Confirm password (sign up), validasi lokal,
   tombol submit dengan loading, error + Dismiss. Saat sesi loading tampil
   spinner; sukses masuk ke `/library`; logout kembali ke `/login`.
2. **Shell + bottom bar** — 5 tab label satu kata: `Library`, `Playing`,
   `Search`, `History`, `Settings`, ikon sesuai, label `maxLines: 1` dan tidak
   wrap di layar 360dp. Bottom bar tetap tampil di `/library/upload` dan
   `/library/playlists/:id`; tab aktif Library. State tiap tab dipertahankan.
3. **Library** (`/library`) — judul "Library", 3 tab `Songs` / `Liked` /
   `Playlists`, refresh saat layar kembali aktif/di-resume dan setelah mutasi.
   - Songs: tombol Play all + Shuffle; daftar lagu (cover 48dp, judul, artis,
     durasi, tombol hapus → dialog konfirmasi); empty state.
   - Liked: Play all + Shuffle; swipe kiri untuk unlike (baris kembali ke
     posisi bila gagal); tap memutar queue liked.
   - Playlists: grid adaptif kartu playlist (iklan cover/ikon, judul, jumlah
     track, tombol hapus → konfirmasi), FAB "+" membuka dialog New playlist
     (Title wajib, Description opsional). Setelah dibuat langsung buka detail.
     FAB Upload tampil di tab Songs/Liked.
4. **Playlist detail** (`/library/playlists/:id`) — top bar judul + hapus
   playlist, deskripsi, header Play all / Shuffle / Add songs + jumlah track;
   daftar lagu dengan drag handle di kiri untuk reorder (optimistic, revert +
   error bila gagal), tap untuk memutar dengan playlist sebagai queue, tombol
   hapus per baris. Add songs membuka bottom sheet berisi lagu library yang
   belum ada di playlist; tombol Add menambahkannya.
5. **Upload** (`/library/upload`) — pilih MP3, tampilkan nama file + durasi,
   field Judul (default nama file tanpa ekstensi), Artis, Album, pilih cover
   opsional (tampilkan nama file), tombol Upload dengan progress; validasi
   ukuran (audio ≤ 50 MB, cover ≤ 5 MB); sukses → kembali ke Library.
6. **Now Playing** (`/playing`) — header "Now Playing" + menu queue, background
   ambient dari artwork, artwork dengan ukuran adaptif (maks 82% lebar dan
   sisa tinggi tersedia; halaman bisa di-scroll, kontrol tidak overlap di layar
   pendek), judul (maks 2 baris), artis (1 baris), tombol like, seek bar +
   label waktu, kontrol shuffle/prev/play-pause/next/repeat, slider volume +
   mute, tombol Queue; empty state "Nothing playing". Queue sheet menampilkan
   urutan queue dengan track aktif ter-highlight; tap memutar index tersebut.
7. **Search** (`/search`) — field "Search your library" dengan clear, debounce
   300 ms + submit langsung, spinner, pesan hint saat kosong, pesan no results.
   Tap hasil memutar dengan hasil sebagai queue; long-press membuka bottom sheet
   Play now + daftar playlist untuk Add to playlist (memuat playlist saat
   dibuka, pesan sukses/gagal).
8. **History** (`/history`) — top bar "History", refresh saat resume, 100
   baris terbaru (cover, judul, artis, timestamp `yyyy-MM-dd HH:mm`, durasi),
   tap memutar dengan urutan history sebagai queue; empty state.
9. **Settings** (`/settings`) — section Account (email + "Signed in with
   Supabase"), Theme (radio "YouTube Music" dan "Dark" beserta deskripsi,
   tersimpan setelah restart), About (Sonara + versi), tombol Log out (merah,
   loading "Logging out…", menghentikan playback lalu sign out).

### Tema

- `AppTheme.youtubeMusic` (default): dark scheme dengan primary merah
  `#FF0000`, onPrimary putih, primaryContainer `#5C0000`, onPrimaryContainer
  `#FFDAD6`, secondary `#FF5252`, background/surface `#121212`, surfaceVariant
  `#282828`, onSurface `#F1F1F1`, onSurfaceVariant `#B3B3B3`, outline
  `#8E8E8E`.
- `AppTheme.darkNoRed` ("Dark"): primary biru `#8AB4F8`, onPrimary `#0A1A2F`,
  primaryContainer `#1F3A5F`, onPrimaryContainer `#D6E4FF`, secondary
  `#B0C4DE`, onSecondary `#0A1A2F`, background `#101214`, onBackground
  `#E5E7EB`, surface `#14171A`, onSurface `#E8EAED`, surfaceVariant `#262A2F`,
  onSurfaceVariant `#AFB4BB`, outline `#8A9099`.
- Tema dibaca sinkron sebelum runApp (SharedPreferences) agar tidak ada kilatan
  tema salah saat start.

### Penanganan Error

- Semua panggilan Supabase dibungkus helper yang memetakan exception ke pesan
  ramah pengguna (termasuk kasus tidak terkonfigurasi/tidak login), tanpa
  membocorkan key.
- Operasi gagal menampilkan snackbar/dialog dan tidak mengubah state optimistik
  secara permanen (revert untuk reorder; baris liked kembali).
- Pesan error utama mengikuti string Kotlin (mis. "Could not load your
  library.", "Could not play this song.", "Upload failed.", "Could not log
  out.").

### Strategi Pengujian & Verifikasi

- **Unit test (Dart, `flutter test`)** dengan fake gateway/repository/engine:
  validasi auth, pemetaan row → model, `escapeLikePattern`,
  `defaultTitleFromFileName`, aturan `getRecent` (limit, skip track hilang,
  format timestamp), densifikasi posisi playlist, validasi reorder, urutan
  upload + kompensasi, aturan queue/shuffle/repeat/history-hook di player
  controller, persistensi tema, mapping tema.
- **Widget test** dengan override provider: form auth (validasi + loading),
  bottom bar 5 label tidak wrap, tab Library, dialog konfirmasi hapus, form
  upload (tombol disabled sampai audio dipilih), kontrol Now Playing, search
  debounce/hasil, Settings ganti tema, redirect auth.
- **Analisis & build:** `flutter analyze` (0 issue), seluruh `flutter test`
  hijau, `flutter build apk --debug --dart-define-from-file=config/supabase.json`.
- **Verifikasi emulator** (`emulator-5554`, akun `demo@sonara.app`): login,
  daftar 100 lagu + cover, putar/pause/next/prev/seek/shuffle/repeat/volume/
  like, queue sheet, notifikasi/lockscreen muncul dan tombolnya berfungsi,
  search + add to playlist, buat/urutkan/hapus playlist, history bertambah,
  ganti tema "Dark" bertahan setelah app ditutup-buka, logout lalu login lagi.
  Upload diuji dengan file MP3 kecil buatan sendiri bila memungkinkan, lalu
  dihapus kembali.
- **Alur kerja:** TDD (test RED → implementasi GREEN), commit lokal per task,
  tanpa push.

### Yang Diserahkan ke Builder

- Versi package stable yang kompatibel dengan Flutter 3.50.0 dan detail
  konfigurasi Android (compileSdk/targetSdk, plugin just_audio_background di
  `AndroidManifest.xml`, ProGuard bila perlu).
- Pilihan widget persis (mis. `ReorderableListView`, `BackdropFilter`,
  `NavigationBar`) selama perilaku dan layout sesuai di atas.
- Detail implementasi `PlaybackEngine` (pembungkus just_audio) dan cara
  menyusun ulang queue/effective order saat shuffle/repeat tanpa mengubah
  kontrak perilaku.
- Daftar task/commit dan urutan pengerjaan pada plan berikutnya.
