# Shared Catalog (Streaming-style Library) — Design

Date: 2026-12-22

## Intent

Semua user yang login melihat dan memutar lagu dari **semua akun** yang ada di
Supabase (katalog bersama), bukan hanya lagu miliknya sendiri. Akun baru
langsung melihat lagu yang sudah ada, seperti aplikasi streaming.

## Goals

- Library → Songs menampilkan semua track di tabel `tracks` (semua user),
  terbaru dulu.
- Search mencari di semua track.
- Lagu milik user lain bisa diputar, di-like, masuk history, dan ditambahkan
  ke playlist pribadi.
- Tombol Delete hanya muncul untuk lagu milik sendiri.
- Upload dan delete tetap hanya bisa dilakukan pemilik track (RLS tetap).

## Non-goals

- Tidak mengubah skema tabel atau bucket Storage.
- Tidak menambah sumber katalog eksternal (YouTube Music dsb.).
- Tidak merombak tampilan UI.

## Constraints

- Aplikasi hanya memegang anon key → perubahan RLS harus dijalankan user
  sendiri lewat SQL Editor Supabase Dashboard.
- Aturan project melarang mengubah RLS/skema/bucket hosted secara sepihak;
  user memilih opsi katalog bersama dan akan menjalankan SQL sendiri.
- Tanpa dependency baru / codegen.

## Approaches

1. **Katalog bersama via pelonggaran RLS** (dipilih) — ubah query aplikasi agar
   tidak memfilter `user_id`, plus policy SQL agar user login bisa membaca
   track/storage milik orang lain.
2. **Satu akun bersama** — tanpa ubah backend, semua orang login ke akun yang
   sama. Ditolak: bukan katalog publik dan password jadi diketahui semua orang.

## Design

### Flutter

- `lib/core/supabase/gateways.dart` + `supabase_gateways.dart`
  - `listTracks()` dan `searchTracks(pattern)` tanpa parameter `userId` dan
    tanpa `.eq('user_id', ...)`.
  - `deleteTrackRow(userId, trackId)` tetap (delete tetap owner-only).
- `lib/features/library/domain/track.dart`
  - Tambah field `ownerId` (`String?`) pada `Track` + `copyWith`.
- `lib/features/library/data/supabase_track_repository.dart`
  - `getTracks()` → `remote.listTracks()`.
  - `searchTracks()` → `remote.searchTracks(pattern)`.
  - `getLikedTracks()` → ambil semua track, filter berdasarkan `likedIds` milik
    user.
  - `_toTrack()` mengisi `ownerId: row.userId`.
- `lib/features/library/presentation/songs_tab.dart` + `library_screen.dart`
  - Tombol Delete hanya tampil jika `track.ownerId` sama dengan user yang login.
- History, liked, playlist tetap per-user tetapi bisa merujuk lagu siapa pun.

### Supabase SQL — `supabase/migrations/0002_shared_catalog.sql`

Dijalankan manual oleh user di Supabase Dashboard → SQL Editor:

- `tracks`: ganti policy `tracks_select_own` menjadi select untuk semua
  authenticated. Policy insert/update/delete tetap owner-only.
- `liked_songs`: ganti `liked_songs_all_own` menjadi hanya cek
  `user_id = auth.uid()`.
- `play_history`: ganti `play_history_insert_own` menjadi
  `with check (user_id = auth.uid())`.
- `playlist_tracks`: ganti `playlist_tracks_all_own` menjadi cek kepemilikan
  playlist saja.
- `storage.objects`: ganti `storage_audio_covers_select_own` menjadi select
  authenticated untuk bucket `audio`/`covers` (agar signed URL file user lain
  bisa dibuat). Policy insert/update/delete tetap owner-only.

## Testing

- Update `test/features/library/supabase_track_repository_test.dart` untuk
  signature baru.
- Test widget: delete hanya muncul untuk lagu milik sendiri.
- `flutter analyze` → 0 issue; `flutter test` → semua hijau.

## Cara pakai

1. User menjalankan `supabase/migrations/0002_shared_catalog.sql` di SQL Editor.
2. Aplikasi build ulang, login akun mana pun → Songs menampilkan katalog
   bersama dan bisa diputar.
