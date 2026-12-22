# Supabase Setup — Sonara

Panduan menyiapkan project Supabase gratis untuk backend Sonara (auth, database, Storage).

## 1. Buat project Supabase gratis

1. Buka <https://supabase.com/dashboard> dan login.
2. Klik **New project**, pilih organization, isi nama project (misalnya `sonara`), buat database password, dan pilih region terdekat (misalnya Singapore).
3. Pilih plan **Free**. Tunggu sampai project selesai provisioning.

## 2. Jalankan migrasi SQL

1. Buka **SQL Editor** di dashboard project → **New query**.
2. Salin seluruh isi [`migrations/0001_init.sql`](migrations/0001_init.sql) ke editor, lalu klik **Run**.
3. Query akan membuat tabel `profiles`, `tracks`, `playlists`, `playlist_tracks`, `liked_songs`, `play_history`, trigger `on_auth_user_created` (membuat baris `profiles` otomatis saat sign-up), policy RLS, dan bucket Storage `audio` serta `covers`.

> **Menjalankan ulang migrasi:** `0001_init.sql` ditujukan untuk project Supabase baru. Tabel, fungsi, trigger, index, dan bucket sudah idempoten, tetapi `create policy` akan gagal jika policy dengan nama yang sama sudah ada. Untuk project yang sudah pernah menjalankan migrasi ini, drop policy lama terlebih dahulu (misalnya lewat SQL Editor) atau reset project, baru jalankan ulang file migrasi.

## Migrasi 0002 — katalog bersama

`migrations/0002_shared_catalog.sql` membuat semua user yang login bisa melihat dan
memutar lagu semua akun (Library & Search jadi katalog bersama). Upload/hapus lagu
tetap hanya untuk pemiliknya. Jalankan file ini sekali lewat Supabase Dashboard →
SQL Editor setelah `0001_init.sql`.

## 3. Atur Authentication (Email tanpa konfirmasi)

1. Buka **Authentication → Providers → Email**.
2. Pastikan provider Email aktif.
3. Matikan **Confirm email** (toggle off), lalu **Save**. Dengan ini akun demo bisa langsung login setelah daftar.

## 4. Salin URL dan anon/publishable key ke `flutter/config/supabase.json`

1. Buka **Project Settings → API** (di dashboard baru: **Project Settings → API Keys**).
2. Salin **Project URL** dan **anon/publishable key**. Jangan pernah memakai `service_role` key di aplikasi.
3. Salin `flutter/config/supabase.example.json` menjadi `flutter/config/supabase.json`, lalu isi:

```json
{
  "SUPABASE_URL": "https://<project-ref>.supabase.co",
  "SUPABASE_ANON_KEY": "<anon-publishable-key>"
}
```

> **Peringatan:** `flutter/config/supabase.json` sudah ada di `.gitignore` dan **tidak boleh di-commit**. File ini menyimpan konfigurasi lokal tiap developer. Hanya `flutter/config/supabase.example.json` yang di-commit.

## 5. Build dan install aplikasi

Dari folder `flutter/` (PowerShell):

```powershell
flutter pub get
flutter build apk --debug --dart-define-from-file=config/supabase.json
```

APK debug ada di `flutter\build\app\outputs\flutter-apk\app-debug.apk`. Install ke emulator/HP:

```powershell
adb install -r flutter\build\app\outputs\flutter-apk\app-debug.apk
```

## 6. Verifikasi manual

1. **Daftar akun demo:** buka aplikasi, daftar dengan email + password (misalnya `demo@example.com` / `demo12345`). Karena **Confirm email** dimatikan, akun langsung aktif dan bisa login.
2. **Upload MP3 ≤ 50 MB:** upload lagu MP3 dari aplikasi. Batas bucket `audio` adalah 50 MB (52.428.800 byte) dengan MIME `audio/mpeg` / `audio/mp3`; file lebih besar atau format lain akan ditolak. Cover (bucket `covers`) hanya menerima gambar JPEG/PNG/WebP ≤ 5 MB.
3. **Cek tabel di Table Editor:** buka **Table Editor** di dashboard. Pastikan muncul baris di `profiles` untuk user baru, dan setelah upload lagu/playlist muncul baris di `tracks`, `playlists`, `playlist_tracks`, `liked_songs`, `play_history`.
4. **Cek bucket di Storage:** buka **Storage**. Pastikan bucket **audio** dan **covers** ada, bersifat private (`public = false`), dengan file tersimpan di folder `<uid-user>/...` sehingga policy `storage.foldername(name)` cocok dengan `auth.uid()`.
