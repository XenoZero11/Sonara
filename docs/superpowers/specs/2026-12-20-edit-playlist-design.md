# Sonara — Edit Playlist (Update Data)

**Tanggal:** 2026-12-20
**Status:** Menunggu approval
**Konteks:** Menutup item **Update** pada checklist Project AAS (PPTX
`p12-Pemrograman mobile`) tanpa mengubah skema/RLS/bucket Supabase.

## Intent & Why

Saat ini "Update" di aplikasi baru berupa ubah urutan lagu di playlist dan
like/unlike. Untuk demo, dosen kemungkinan menguji "Update mengubah data
sesuai input terbaru" lewat form edit. Tabel `playlists` sudah punya kolom
`name`, `description`, `updated_at` dan policy `playlists_update_own`, jadi
fitur edit playlist bisa ditambahkan hanya di Flutter.

## Goals

- Tombol **Edit** di AppBar detail playlist membuka dialog form berisi judul
  dan deskripsi playlist saat ini.
- Simpan mengubah baris `playlists` di Supabase (judul, deskripsi,
  `updated_at`) dan langsung memperbarui header/AppBar detail playlist.
- Kembali ke Library memuat ulang daftar sehingga judul baru terlihat di
  kartu playlist.
- Validasi: judul wajib diisi (trim); deskripsi opsional dan kosong
  dinormalisasi menjadi `null`; error validasi dan error simpan tampil di
  dalam dialog.
- Kembali dari detail playlist ke Library memicu refresh yang sudah ada.

## Non-Goals

- Edit metadata lagu, ganti cover, atau hapus file storage.
- Ubah skema, RLS, bucket, atau backend Supabase.
- Playlist publik/berbagi, rename inline di kartu Library, atau undo.

## Constraints

- Flutter 3.50 / Dart 3.14, Riverpod manual + go_router, tanpa dependency
  baru dan tanpa codegen.
- `flutter analyze` 0 issue, seluruh `flutter test` hijau (277 test lama +
  test baru), dikerjakan TDD (RED → GREEN).
- `flutter/config/supabase.json` tetap gitignored dan tidak pernah dicetak.

## Approaches

1. **Edit playlist (judul + deskripsi) — dipilih.**
   Perubahan kecil dan risiko rendah: hanya kolom teks `playlists`, tanpa
   menyentuh file audio/cover di Storage. Menutup item Update dengan jelas
   lewat form.
2. **Edit metadata lagu (judul/artis/album) saja.**
   Lebih terasa sebagai data utama, tetapi tidak mengubah playlist yang
   sudah punya `updated_at` dan policy update siap pakai.
3. **Keduanya + ganti cover.**
   Paling lengkap, tetapi ganti cover menambah kerumitan upload/hapus objek
   Storage dan pembersihan saat gagal; di luar kebutuhan minimum.

## Design

### Lapisan data

- `PlaylistRemoteDataSource.updatePlaylistRow({userId, playlistId, name,
  description})` (interface di `lib/core/supabase/gateways.dart`).
  Implementasi Supabase: `update({'name': name, 'description': description,
  'updated_at': <UTC ISO now>})` dengan filter `.eq('user_id', userId)` dan
  `.eq('id', playlistId)`.
- `PlaylistRepository.updatePlaylist(playlistId, name, description)`:
  `SupabasePlaylistRepository` mewajibkan sesi login (`Not signed in`),
  men-trim judul, menolak judul kosong dengan
  `ValidationException('Playlist name is required')`, menormalisasi
  deskripsi kosong menjadi `null`, lalu memanggil remote.
- `Playlist` tetap immutable; controller membentuk instance baru dengan
  `playlistId`, `thumbnailUrl`, `trackCount`, dan `isOwner` yang sama.

### Controller

- `PlaylistDetailController.updatePlaylist(String title, String? description)`:
  memanggil repository, memperbarui `_playlist` setelah sukses, lalu
  `_notify()`. Tidak ada optimistic update supaya data di layar tidak
  berubah bila server gagal. Error dibungkus
  `AppException('Could not update this playlist.')` (fallback).

### UI

- `PlaylistDetailScreen`: tambah `IconButton` di AppBar dengan tooltip
  `Edit playlist` dan `Key('edit-playlist-button')`, aktif bila
  `controller.playlist != null` (tombol disembunyikan/di-disable saat data
  belum termuat).
- Dialog `_EditPlaylistDialog`:
  - Judul `Edit playlist`, field `Title` (`Key('edit-playlist-title-field')`,
    terisi judul lama) dan `Description`
    (`Key('edit-playlist-description-field')`, terisi deskripsi lama atau
    kosong).
  - Tombol `Cancel` (`Key('edit-playlist-cancel')`) dan `Save`
    (`Key('edit-playlist-save')`).
  - Saat `Save`: trim judul; bila kosong tampilkan `Title is required.` di
    dialog dan jangan panggil repository. Selama menyimpan tombol disabled
    dan menampilkan progress indicator kecil.
  - Sukses: tutup dialog. Gagal: tampilkan pesan error dari
    `AppException`/`friendlyErrorMessage` di dalam dialog, input tidak
    hilang.
- Teks header (`title`, `description`) dan judul AppBar otomatis berubah
  karena `ListenableBuilder` sudah mendengarkan controller.

### Test (TDD)

- Repository: unsigned menolak tanpa menyentuh remote; judul di-trim; judul
  kosong ditolak tanpa menulis; deskripsi kosong menjadi `null`; pemanggilan
  remote membawa `userId`, `playlistId`, `name`, `description` yang benar.
- Controller: sukses memperbarui `playlist` dan mempertahankan field lain;
  gagal melempar `AppException('Could not update this playlist.')` dan data
  lama tetap.
- Widget/screen: tombol edit membuka dialog prefilled; judul kosong
  menampilkan `Title is required.` dan tidak menyimpan; simpan sukses
  menutup dialog dan memperbarui AppBar + header; gagal menampilkan error di
  dialog dan dialog tetap terbuka.
- Update `FakePlaylistRepository` (test fakes) dengan `updatePlaylist`.
