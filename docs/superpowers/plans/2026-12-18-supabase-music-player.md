# Sonara Supabase Music Player Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mengubah Sonara menjadi pemutar musik mandiri untuk lagu MP3 milik pengguna, memakai Supabase Auth + Postgres + Storage sebagai backend dan Media3 ExoPlayer sebagai pemutar lokal.

**Architecture:** Supabase Auth menjadi sumber sesi; `SessionManager` menerjemahkan sesi menjadi `AuthState`. Repository tipis (`TrackRepository`, `MusicPlaylistRepository`, `HistoryRepository`) membungkus remote data source PostgREST + `StorageGateway` yang bisa di-fake di unit test. `PlayerController` lokal memiliki queue, signed URL, history, shuffle/repeat/like, audio focus, dan mengendalikan `ExoPlayerWrapper`; `PlaybackService`, notifikasi, dan MediaSession memakai controller itu. UI lama dipertahankan sedapat mungkin, dengan layar Login/Register/Upload/History baru dan Library/Playlists/Liked/Now Playing/Settings yang diadaptasi ke Supabase. Kode remote lama (WebSocket/server/Room/YouTube) tetap terkompilasi sebagai referensi, tetapi tidak dipakai runtime maupun navigasi baru.

**Tech Stack:** Kotlin + Jetpack Compose Material3 + Hilt 2.61 + Media3 1.7.1 + supabase-kt **3.5.0** (`auth-kt`, `postgrest-kt`, `storage-kt`, `bom`) + Ktor `ktor-client-okhttp` **3.4.2** + `kotlinx-serialization-json` **1.10.0** + `org.jetbrains.kotlin.plugin.serialization` **2.3.20** + core library desugaring **2.1.5**.

**Spec:** `docs/superpowers/specs/2026-12-18-supabase-music-player-design.md`

**Path convention:** Semua path di rencana ini relatif terhadap root repo git `project/` (mis. `android/app/...`, `supabase/...`, `docs/...`). Command dijalankan dari folder `project/`.

## Global Constraints

- Git tetap lokal: tidak ada remote, tidak ada commit/push ke GitHub; jangan menyentuh `D:\Agent\OpenCode\youtube remote`.
- `server/`, `extension/`, dan `web-app/` tidak dipakai runtime, tidak diubah, dan tidak dihapus pada iterasi ini.
- Identitas Android dipertahankan: `applicationId = "com.sonara.app"`, label **Sonara**, namespace/package internal tetap `com.ytmusic.remote`.
- Toolchain dipertahankan: compileSdk/targetSdk 37, minSdk 24, Gradle 9.5.0, AGP 9.3.3, Kotlin 2.3.20, Hilt 2.61, Compose BOM 2025.06.01, Media3 1.7.1, KSP (bukan kapt), Java 17.
- Jangan menaikkan supabase-kt ke 3.6.0+ atau 3.7.0+: versi itu memakai Kotlin/Ktor yang tidak cocok dengan toolchain. Gunakan BOM 3.5.0 dan Ktor 3.4.2.
- Hanya `SUPABASE_URL` dan anon/publishable key di BuildConfig/APK. Jangan pernah menaruh `service_role` key di source, BuildConfig, test, atau dokumen. Keamanan data lewat RLS + Auth.
- `local.properties` tidak di-commit. Build harus tetap berhasil dan APK tidak crash saat kredensial kosong; error konfigurasi ditampilkan di layar auth.
- Supabase Free plan: satu file audio maksimal 50 MB (52.428.800 byte), bucket `audio` hanya `audio/mpeg`/`audio/mp3`, bucket `covers` hanya gambar.
- Tidak ada offline playback/cache Room baru, tidak ada realtime sync, tidak ada YouTube Music/radio/WebSocket/QR pairing di runtime baru. Refetch data saat layar dibuka/resume dan setelah mutasi.
- Semua test JVM memakai fake; jangan memanggil jaringan Supabase asli di unit test.
- **Testing note (`PlayerController` ticker):** `PlayerController` menjalankan ticker 500 ms di `scope`. Test yang memakai `PlayerController` asli dengan `backgroundScope` wajib memakai `runCurrent()`/`advanceTimeBy(...)`, **jangan** `advanceUntilIdle()` (scheduler virtual tidak akan pernah idle). Test lain yang tidak memakai `PlayerController` tetap boleh memakai `advanceUntilIdle()`.

## Review Focus

Lima failure mode yang wajib dicegah dan test pemiliknya:

1. **Kebocoran data/credential & RLS terlewat.** Jangan pernah memakai `service_role`; semua query data pengguna memfilter `user_id`/ID milik user dan RLS mencakup semua tabel + Storage folder `auth.uid()`. Pemilik: Task 1 (`MigrationContractTest`), Task 2 (`SupabaseConfigTest`), Task 4/5 (fake gateway + query tests), Task 6/7 (repository wajib memakai sesi login, gagal saat signed out).
2. **Upload/hapus tidak konsisten atau file > 50 MB.** Validasi ukuran sebelum upload, compensating delete jika insert/upload cover gagal, delete Storage sebelum row `tracks`, dan error tidak boleh meninggalkan track yatim. Pemilik: Task 6 (`SupabaseTrackRepositoryTest`).
3. **Race signed URL / track lama menimpa track baru, atau history tercatat ganda.** `PlayerController` memakai generation token saat menunggu `getSignedAudioUrl`; history hanya dicatat saat track mulai dimuat (bukan resume/seek), dan hasil lookup basi diabaikan. Pemilik: Task 10 (`PlayerControllerCoreTest`).
4. **Batas queue/shuffle/repeat/end salah atau state UI tidak sinkron.** `next/previous`, akhir queue, `RepeatMode.ONE/ALL/NONE`, shuffle on/off, dan event `ENDED` harus teruji; notifikasi/MediaSession harus menggerakkan controller lokal yang sama, bukan transport remote. Pemilik: Task 11 (`PlayerControllerQueueTest`), Task 12 (`MediaSessionManagerTest`, `NotificationManagerTest`).
5. **Alur remote lama masih aktif atau logout/error memutus aplikasi.** Navigasi baru tidak boleh memakai `PlaybackTransport`/`PairingSocket`/`ConnectionMonitor`; logout menghentikan player dan kembali ke Login lewat `AuthState`; BuildConfig kosong menampilkan error, bukan crash. Pemilik: Task 13 (`AuthViewModelTest`), Task 14–18 (ViewModel/Navigation tests), Task 19 (grep audit + full build).

## File Structure

**Baru — Supabase/backend**

- `supabase/migrations/0001_init.sql` — tabel, trigger profil, index, RLS, bucket + policy Storage.
- `supabase/README.md` — panduan setup dashboard, SQL, Confirm email off, kredensial `local.properties`, uji manual.

**Baru — Android data/auth**

- `android/app/src/main/java/com/ytmusic/remote/data/supabase/SupabaseConfig.kt` — validasi URL/anon key dari BuildConfig.
- `.../data/supabase/SupabaseClientProvider.kt` — lazy client; `Result<SupabaseClient>` jika belum dikonfigurasi.
- `.../data/supabase/SupabaseResult.kt` — helper `safeSupabaseCall` (rethrow `CancellationException`).
- `.../data/supabase/RemoteDataSources.kt` — interface `TrackRemoteDataSource`, `MusicPlaylistRemoteDataSource`, `HistoryRemoteDataSource`.
- `.../data/supabase/SupabaseRemoteDataSource.kt` — implementasi PostgREST ketiganya.
- `.../data/supabase/StorageGateway.kt` + `SupabaseStorageGateway.kt` — upload/signed URL/delete.
- `.../data/supabase/dto/SupabaseDtos.kt` — `@Serializable` row/insert DTO.
- `.../data/supabase/SupabaseMappers.kt` — mapper DTO → domain + escape `ilike`.
- `.../data/auth/AuthGateway.kt` + `SupabaseAuthGateway.kt` — seam auth supabase-kt.
- `.../data/auth/SupabaseSessionManager.kt` — implementasi `SessionManager`, `StateFlow<AuthState>`.
- `.../data/repository/TrackRepository.kt` + `SupabaseTrackRepository.kt`.
- `.../data/repository/MusicPlaylistRepository.kt` + `SupabaseMusicPlaylistRepository.kt`.
- `.../data/repository/HistoryRepository.kt` + `SupabaseHistoryRepository.kt`.
- `.../data/media/MediaFileReader.kt` + `AndroidMediaFileReader.kt`.
- `.../di/SupabaseModule.kt` — binding Hilt untuk auth, data source, storage, repository, media reader.

**Baru — Android playback/UI**

- `.../playback/PlayerController.kt` — queue lokal, signed URL, history, shuffle/repeat/like, ticker, audio focus.
- `.../presentation/common/AppRoot.kt` — gerbang `AuthState` (Loading/SignedOut/SignedIn).
- `.../presentation/auth/AuthViewModel.kt`, `AuthScreen.kt` (satu layar dengan mode Sign in / Create account).
- `.../presentation/upload/UploadViewModel.kt`, `UploadScreen.kt`.
- `.../presentation/history/HistoryViewModel.kt`, `HistoryScreen.kt`.

**Diubah**

- `android/gradle/libs.versions.toml`, `android/build.gradle.kts`, `android/app/build.gradle.kts` — dependency, plugin serialization, BuildConfig, desugaring.
- `.../data/model/Track.kt` — tambah `audioPath`, `coverPath`.
- `.../data/model/HistoryEntry.kt` (baru), `.../data/model/UploadTrackInput.kt` (baru), `.../domain/auth/AuthState.kt`, `SessionManager.kt` (baru).
- `.../playback/ExoPlayerWrapper.kt`, `PlaybackService.kt`, `MediaSessionManager.kt`, `NotificationManager.kt`, `AudioFocusManager.kt`.
- `.../di/PlaybackModule.kt` — provider `Random`; bridge tetap; binding launcher.
- `.../MainActivity.kt` — pakai `AppRoot`; hapus injeksi pairing lama.
- `.../presentation/common/NavigationGraph.kt` — rute upload/history baru, start Library, bottom bar 5 tab, tanpa pairing (auth diurus `AppRoot`).
- `.../presentation/library/LibraryViewModel.kt`, `LibraryScreen.kt`, `SongsScreen.kt` (baru), `PlaylistsScreen.kt`, `LikedSongsScreen.kt`, `PlaylistDetailViewModel.kt`, `PlaylistDetailScreen.kt`, `PlaylistEditorDialog.kt`.
- `.../presentation/search/SearchViewModel.kt`, `SearchScreen.kt`, `SearchResultItem.kt`.
- `.../presentation/nowplaying/NowPlayingViewModel.kt`, `NowPlayingScreen.kt`, `components/LikeButton.kt` (baru, menggantikan `components/LikeDislikeButtons.kt` yang dihapus), `components/TrackMenu.kt`, `components/QueueSheet.kt`.
- `.../presentation/settings/SettingsViewModel.kt`, `SettingsScreen.kt`.
- `android/app/src/main/AndroidManifest.xml` — hapus `CAMERA`, `uses-feature camera`, `usesCleartextTraffic`.
- Test baru: `AuthViewModelTest`, `HistoryViewModelTest`, `UploadViewModelTest`, `Supabase*Test`, `MediaFileReaderTest`, `PlayerControllerCoreTest`, `PlayerControllerQueueTest`. Test lama yang terdampak (ditulis ulang): `NavigationTest`, `LibraryViewModelTest`, `PlaylistDetailViewModelTest`, `NowPlayingViewModelTest`, `SettingsViewModelTest`, `SearchViewModelTest`, `MediaSessionManagerTest`, `NotificationManagerTest`, `ExoPlayerWrapperTest`; fake `FakePlaybackEngine` ditambah method baru. Test remote lama (`YTMusicApiTest`, repository WS/Room, usecase, WebSocket) dibiarkan hijau karena kode lama tetap ada.

**Tidak diubah/dihapus pada iterasi ini:** `server/`, `extension/`, `web-app/`, `presentation/pairing/`, `data/ws/`, `data/api/`, `data/db/`, `data/repository/*Repository.kt` lama, usecase remote lama, `domain/PlaybackTransport.kt`.

---

### Task 1: Migrasi SQL Supabase + panduan setup

**Files:**
- Create: `supabase/migrations/0001_init.sql`
- Create: `supabase/README.md`
- Create: `android/app/src/test/java/com/ytmusic/remote/supabase/MigrationContractTest.kt`

**Interfaces:**
- Menghasilkan tabel `profiles`, `tracks`, `playlists`, `playlist_tracks`, `liked_songs`, `play_history`; trigger `on_auth_user_created`; bucket `audio`/`covers`; policy RLS.
- Tidak ada API Kotlin di task ini.

- [ ] **Step 1: Tulis test kontrak migrasi yang gagal.** Test membaca `File("../../supabase/migrations/0001_init.sql")` relatif modul `android/app` dan memastikan: (a) file ada; (b) setiap tabel pengguna punya `alter table public.<tabel> enable row level security`; (c) ada policy `storage.objects` yang mengecek `storage.foldername(name)` terhadap `auth.uid()`; (d) bucket `audio` dibuat dengan limit `52428800` dan MIME `audio/mpeg`; (e) trigger `on_auth_user_created` ada; (f) tidak ada string `service_role`.
- [ ] **Step 2: Jalankan test, pastikan gagal karena file belum ada.**
  ```powershell
  $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
  cd android
  .\gradlew.bat :app:testDebugUnitTest --tests "com.ytmusic.remote.supabase.MigrationContractTest" --no-daemon --console=plain
  ```
- [ ] **Step 3: Tulis `supabase/migrations/0001_init.sql`.** Isi minimal:
  ```sql
  -- profiles
  create table if not exists public.profiles (
    id uuid primary key references auth.users(id) on delete cascade,
    display_name text,
    avatar_url text,
    created_at timestamptz not null default now()
  );

  -- tracks
  create table if not exists public.tracks (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references auth.users(id) on delete cascade,
    title text not null,
    artist text,
    album text,
    duration_ms int,
    audio_path text not null,
    cover_path text,
    created_at timestamptz not null default now()
  );

  -- playlists
  create table if not exists public.playlists (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references auth.users(id) on delete cascade,
    name text not null,
    description text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
  );

  -- playlist_tracks
  create table if not exists public.playlist_tracks (
    playlist_id uuid not null references public.playlists(id) on delete cascade,
    track_id uuid not null references public.tracks(id) on delete cascade,
    position int not null,
    added_at timestamptz not null default now(),
    primary key (playlist_id, track_id)
  );

  -- liked_songs
  create table if not exists public.liked_songs (
    user_id uuid not null references auth.users(id) on delete cascade,
    track_id uuid not null references public.tracks(id) on delete cascade,
    liked_at timestamptz not null default now(),
    primary key (user_id, track_id)
  );

  -- play_history
  create table if not exists public.play_history (
    id bigint generated always as identity primary key,
    user_id uuid not null references auth.users(id) on delete cascade,
    track_id uuid not null references public.tracks(id) on delete cascade,
    played_at timestamptz not null default now()
  );

  create index if not exists tracks_user_created_idx on public.tracks (user_id, created_at desc);
  create index if not exists play_history_user_played_idx on public.play_history (user_id, played_at desc);

  create or replace function public.handle_new_user()
  returns trigger
  language plpgsql
  security definer set search_path = public
  as $$
  begin
    insert into public.profiles (id, display_name)
    values (new.id, new.raw_user_meta_data ->> 'display_name')
    on conflict (id) do nothing;
    return new;
  end;
  $$;

  drop trigger if exists on_auth_user_created on auth.users;
  create trigger on_auth_user_created
    after insert on auth.users
    for each row execute function public.handle_new_user();

  create or replace function public.touch_updated_at()
  returns trigger language plpgsql as $$
  begin
    new.updated_at = now();
    return new;
  end;
  $$;

  drop trigger if exists playlists_touch_updated_at on public.playlists;
  create trigger playlists_touch_updated_at
    before update on public.playlists
    for each row execute function public.touch_updated_at();

  alter table public.profiles enable row level security;
  alter table public.tracks enable row level security;
  alter table public.playlists enable row level security;
  alter table public.playlist_tracks enable row level security;
  alter table public.liked_songs enable row level security;
  alter table public.play_history enable row level security;

  create policy "profiles_select_own" on public.profiles for select using (id = auth.uid());
  create policy "profiles_insert_own" on public.profiles for insert with check (id = auth.uid());
  create policy "profiles_update_own" on public.profiles for update using (id = auth.uid()) with check (id = auth.uid());

  create policy "tracks_select_own" on public.tracks for select using (user_id = auth.uid());
  create policy "tracks_insert_own" on public.tracks for insert with check (user_id = auth.uid());
  create policy "tracks_update_own" on public.tracks for update using (user_id = auth.uid()) with check (user_id = auth.uid());
  create policy "tracks_delete_own" on public.tracks for delete using (user_id = auth.uid());

  create policy "playlists_select_own" on public.playlists for select using (user_id = auth.uid());
  create policy "playlists_insert_own" on public.playlists for insert with check (user_id = auth.uid());
  create policy "playlists_update_own" on public.playlists for update using (user_id = auth.uid()) with check (user_id = auth.uid());
  create policy "playlists_delete_own" on public.playlists for delete using (user_id = auth.uid());

  create policy "playlist_tracks_all_own" on public.playlist_tracks
    for all
    using (
      exists (select 1 from public.playlists p where p.id = playlist_id and p.user_id = auth.uid())
      and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
    )
    with check (
      exists (select 1 from public.playlists p where p.id = playlist_id and p.user_id = auth.uid())
      and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
    );

  create policy "liked_songs_all_own" on public.liked_songs
    for all
    using (
      user_id = auth.uid()
      and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
    )
    with check (
      user_id = auth.uid()
      and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
    );

  create policy "play_history_select_own" on public.play_history
    for select using (user_id = auth.uid());
  create policy "play_history_insert_own" on public.play_history
    for insert with check (
      user_id = auth.uid()
      and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
    );

  insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
  values
    ('audio', 'audio', false, 52428800, array['audio/mpeg', 'audio/mp3']),
    ('covers', 'covers', false, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
  on conflict (id) do update set
    public = excluded.public,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

  create policy "storage_audio_covers_select_own" on storage.objects
    for select using (
      bucket_id in ('audio', 'covers')
      and (storage.foldername(name))[1] = auth.uid()::text
    );
  create policy "storage_audio_covers_insert_own" on storage.objects
    for insert with check (
      bucket_id in ('audio', 'covers')
      and (storage.foldername(name))[1] = auth.uid()::text
    );
  create policy "storage_audio_covers_update_own" on storage.objects
    for update using (
      bucket_id in ('audio', 'covers')
      and (storage.foldername(name))[1] = auth.uid()::text
    ) with check (
      bucket_id in ('audio', 'covers')
      and (storage.foldername(name))[1] = auth.uid()::text
    );
  create policy "storage_audio_covers_delete_own" on storage.objects
    for delete using (
      bucket_id in ('audio', 'covers')
      and (storage.foldername(name))[1] = auth.uid()::text
    );
  ```
  Catatan: migrasi ini dijalankan di project Supabase baru. Jika dijalankan ulang pada project yang sudah punya policy bernama sama, drop policy lama dulu atau reset project; README menjelaskan hal ini.
- [ ] **Step 4: Tulis `supabase/README.md`** berisi urutan: buat project Supabase gratis → buka SQL Editor → paste `0001_init.sql` → Authentication → Providers → Email → matikan **Confirm email** → Settings → API → salin Project URL dan **anon/publishable** key (bukan `service_role`) ke `android/local.properties`:
  ```properties
  SUPABASE_URL=https://<project-ref>.supabase.co
  SUPABASE_ANON_KEY=<anon-publishable-key>
  ```
  Tambahkan cara build/install, cara daftar akun demo, upload MP3 ≤ 50 MB, cek tabel di Table Editor, cek bucket di Storage, dan peringatan bahwa `local.properties` gitignored.
- [ ] **Step 5: Jalankan `MigrationContractTest` dan pastikan hijau.** Commit lokal:
  ```powershell
  git add supabase android/app/src/test/java/com/ytmusic/remote/supabase/MigrationContractTest.kt
  git commit -m "feat(supabase): add schema, RLS, storage buckets and setup guide"
  ```

---

### Task 2: Gradle, BuildConfig Supabase, desugaring minSdk 24

**Files:**
- Modify: `android/gradle/libs.versions.toml`
- Modify: `android/build.gradle.kts`
- Modify: `android/app/build.gradle.kts`
- Create: `android/app/src/main/java/com/ytmusic/remote/data/supabase/SupabaseConfig.kt`
- Create: `android/app/src/test/java/com/ytmusic/remote/data/supabase/SupabaseConfigTest.kt`

**Interfaces:**
- `SupabaseConfig(val url: String, val anonKey: String)` dengan `val isConfigured: Boolean`, `fun missingFields(): List<String>`, `companion object { fun fromBuildConfig(): SupabaseConfig }`.
- `BuildConfig.SUPABASE_URL`, `BuildConfig.SUPABASE_ANON_KEY` bertipe `String`, default `""` bila tidak ada di `local.properties`/env.
- Plugin `org.jetbrains.kotlin.plugin.serialization` 2.3.20 aktif; `buildFeatures.buildConfig = true`; `isCoreLibraryDesugaringEnabled = true`.

- [ ] **Step 1: Tulis `SupabaseConfigTest` gagal.** Test: `SupabaseConfig("", "")` → `isConfigured == false`, `missingFields() == listOf("SUPABASE_URL", "SUPABASE_ANON_KEY")`; `SupabaseConfig("https://x.supabase.co", "key")` → configured; whitespace di-trim; `fromBuildConfig()` tidak melempar exception dan mengembalikan nilai `BuildConfig` (boleh kosong di mesin tanpa kredensial).
- [ ] **Step 2: Jalankan test, pastikan gagal compile karena class belum ada.**
- [ ] **Step 3: Ubah version catalog dan Gradle.**
  - Tambah versi: `supabase = "3.5.0"`, `ktor = "3.4.2"`, `serializationJson = "1.10.0"`, `desugarJdkLibs = "2.1.5"`.
  - Tambah libraries:
    ```toml
    supabase-bom = { group = "io.github.jan-tennert.supabase", name = "bom", version.ref = "supabase" }
    supabase-auth = { group = "io.github.jan-tennert.supabase", name = "auth-kt" }
    supabase-postgrest = { group = "io.github.jan-tennert.supabase", name = "postgrest-kt" }
    supabase-storage = { group = "io.github.jan-tennert.supabase", name = "storage-kt" }
    ktor-client-core = { group = "io.ktor", name = "ktor-client-core", version.ref = "ktor" }
    ktor-client-okhttp = { group = "io.ktor", name = "ktor-client-okhttp", version.ref = "ktor" }
    ktor-client-content-negotiation = { group = "io.ktor", name = "ktor-client-content-negotiation", version.ref = "ktor" }
    ktor-serialization-kotlinx-json = { group = "io.ktor", name = "ktor-serialization-kotlinx-json", version.ref = "ktor" }
    kotlinx-serialization-json = { group = "org.jetbrains.kotlinx", name = "kotlinx-serialization-json", version.ref = "serializationJson" }
    desugar-jdk-libs = { group = "com.android.tools", name = "desugar_jdk_libs", version.ref = "desugarJdkLibs" }
    ```
  - Tambah plugin `kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }`.
  - Root `android/build.gradle.kts`: `alias(libs.plugins.kotlin.serialization) apply false`.
  - `android/app/build.gradle.kts`: tambahkan plugin `alias(libs.plugins.kotlin.serialization)`; baca `local.properties` (fallback `System.getenv`) untuk `SUPABASE_URL`/`SUPABASE_ANON_KEY`; definisikan helper escaping backslash dan kutip; set `buildConfigField("String", "SUPABASE_URL", ...)` dan `SUPABASE_ANON_KEY` di `defaultConfig`; tambahkan `buildConfig = true` di `buildFeatures`; tambahkan `isCoreLibraryDesugaringEnabled = true` di `compileOptions`; tambahkan dependencies:
    ```kotlin
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.storage)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    ```
- [ ] **Step 4: Implementasi `SupabaseConfig`.** `fromBuildConfig()` membaca `BuildConfig.SUPABASE_URL.trim()` dan `BuildConfig.SUPABASE_ANON_KEY.trim()`; jangan log key.
- [ ] **Step 5: Verifikasi compile + test Task 2.**
  ```powershell
  .\gradlew.bat :app:testDebugUnitTest --tests "com.ytmusic.remote.data.supabase.SupabaseConfigTest" --no-daemon --console=plain
  ```
  Pastikan dependency ter-resolve (Kotlin 2.3.20/Ktor 3.4.2) dan tidak ada konflik versi Kotlin. Commit lokal:
  ```powershell
  git add android/gradle/libs.versions.toml android/build.gradle.kts android/app/build.gradle.kts android/app/src/main/java/com/ytmusic/remote/data/supabase/SupabaseConfig.kt android/app/src/test/java/com/ytmusic/remote/data/supabase/SupabaseConfigTest.kt
  git commit -m "build(android): add supabase-kt, serialization, BuildConfig and desugaring"
  ```

---

### Task 3: Model domain + kontrak auth + `SupabaseSessionManager`

**Files:**
- Modify: `android/app/src/main/java/com/ytmusic/remote/data/model/Track.kt`
- Create: `.../data/model/HistoryEntry.kt`, `.../data/model/UploadTrackInput.kt`
- Create: `.../domain/auth/AuthState.kt`, `SessionManager.kt`, `AuthGateway.kt`
- Create: `.../data/auth/SupabaseSessionManager.kt`
- Create tests: `.../data/auth/SupabaseSessionManagerTest.kt`, `.../fake/FakeAuthGateway.kt`

**Interfaces:**
```kotlin
data class Track(
    val videoId: String, val title: String, val artist: String, val album: String?,
    val durationMs: Long, val thumbnailUrl: String? = null,
    val isLiked: Boolean = false, val setVideoId: String? = null,
    val audioPath: String? = null, val coverPath: String? = null,
)

data class HistoryEntry(val track: Track, val playedAt: String)
data class UploadTrackInput(
    val title: String, val artist: String?, val album: String?,
    val durationMs: Long, val audioBytes: ByteArray,
    val coverBytes: ByteArray? = null, val coverExtension: String? = null,
)

sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    data class SignedIn(val userId: String, val email: String) : AuthState
}

data class AuthUser(val userId: String, val email: String)
data class AuthSession(val userId: String, val email: String)

interface AuthGateway {
    suspend fun currentSession(): AuthSession?
    suspend fun signUp(email: String, password: String): Result<AuthUser>
    suspend fun signIn(email: String, password: String): Result<AuthUser>
    suspend fun signOut(): Result<Unit>
}

interface SessionManager {
    val authState: StateFlow<AuthState>
    fun currentUserId(): String?
    suspend fun initialize()
    suspend fun signIn(email: String, password: String): Result<Unit>
    suspend fun signUp(email: String, password: String): Result<Unit>
    suspend fun signOut(): Result<Unit>
}
```
`SupabaseSessionManager(authGateway: AuthGateway)` implements `SessionManager`; `initialize()` idempotent, memanggil `currentSession()`; `signIn/signUp` memvalidasi email `trim().isNotBlank()` dan password minimal 6 karakter sebelum memanggil gateway; sukses mengubah state `SignedIn`; gagal mengembalikan `Result.failure` tanpa mengubah state SignedIn sebelumnya; `signOut()` selalu memanggil gateway, apa pun hasilnya state berubah menjadi `SignedOut` (agar logout lokal selalu berhasil), dan mengembalikan hasil asli gateway agar UI bisa menampilkan error bila perlu. `currentUserId()` membaca `authState.value` SignedIn.

- [ ] **Step 1: Tulis `FakeAuthGateway` + `SupabaseSessionManagerTest` gagal.** Kasus: initialize dengan sesi → SignedIn; tanpa sesi → SignedOut; signIn sukses/gagal; validasi email kosong & password < 6 tidak memanggil gateway; signUp sukses; signOut memanggil gateway dan state SignedOut; `initialize()` dua kali hanya memanggil `currentSession` sekali; `currentUserId()` null saat SignedOut.
- [ ] **Step 2: Jalankan test, pastikan gagal compile.**
- [ ] **Step 3: Implementasi model + interface + `SupabaseSessionManager` minimal sampai test hijau.**
- [ ] **Step 4: Jalankan `SupabaseSessionManagerTest`, pastikan hijau.** Commit lokal:
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/data/model android/app/src/main/java/com/ytmusic/remote/domain/auth android/app/src/main/java/com/ytmusic/remote/data/auth android/app/src/test/java/com/ytmusic/remote/data/auth android/app/src/test/java/com/ytmusic/remote/fake/FakeAuthGateway.kt
  git commit -m "feat(auth): add session manager contract and auth state"
  ```

---

### Task 4: Supabase client lazy + `SupabaseAuthGateway` + DI auth

**Files:**
- Create: `.../data/supabase/SupabaseClientProvider.kt`
- Create: `.../data/auth/SupabaseAuthGateway.kt`
- Create: `.../di/SupabaseModule.kt` (bagian auth dulu; binding repository menyusul di Task 8)
- Create test: `.../data/supabase/SupabaseClientProviderTest.kt` (gunakan config murni/constructor injectable tanpa Android Context bila memungkinkan)

**Interfaces:**
```kotlin
@Singleton
class SupabaseClientProvider @Inject constructor(
    private val config: SupabaseConfig,
) {
    val isConfigured: Boolean get() = config.isConfigured
    fun client(): Result<SupabaseClient>
}

class SupabaseAuthGateway @Inject constructor(
    private val clientProvider: SupabaseClientProvider,
) : AuthGateway
```
`client()` membuat `createSupabaseClient(config.url, config.anonKey) { install(Auth); install(Postgrest); install(Storage) }` secara lazy dan cache; bila `!isConfigured` mengembalikan `Result.failure(IllegalStateException("Supabase is not configured. Add SUPABASE_URL and SUPABASE_ANON_KEY to android/local.properties."))`. Engine HTTP memakai Ktor OkHttp (dependency `ktor-client-okhttp`; supabase-kt Android memilih engine yang tersedia). `SupabaseAuthGateway`:
- `currentSession()` → `client.auth.awaitInitialization(); client.auth.currentSessionOrNull()` → map `user.id` dan `user.email.orEmpty()`; exception → null? Untuk initialize sebaiknya failure berarti SignedOut; tangkap exception dan return null sambil tidak crash.
- `signUp/signIn` → `client.auth.signUpWith(Email) { this.email = email; this.password = password }` / `signInWith(Email) { ... }`; hasilkan `AuthUser` dari `user.id` dan email input bila `user.email` null. Tangkap error lewat `safeSupabaseCall` dan kembalikan `Result.failure` dengan pesan yang bisa ditampilkan (`e.message ?: "Authentication failed"`).
- `signOut()` → `client.auth.signOut()`; bila client belum dikonfigurasi, kembalikan `Result.success(Unit)` agar user tetap bisa keluar dari state SignedIn lokal. Catatan: jangan pernah memakai `service_role`.
Hilt: `SupabaseModule` `@Provides @Singleton fun provideSupabaseConfig(): SupabaseConfig = SupabaseConfig.fromBuildConfig()` dan `@Binds @Singleton fun bindSessionManager(impl: SupabaseSessionManager): SessionManager`, `@Binds fun bindAuthGateway(impl: SupabaseAuthGateway): AuthGateway`. `SupabaseSessionManager` dan `SupabaseAuthGateway` memakai `@Inject constructor`/`@Singleton`.

- [ ] **Step 1: Tulis `SupabaseClientProviderTest` gagal.** Konfigurasi kosong → `client()` failure dengan pesan yang menyebut `SUPABASE_URL`/`SUPABASE_ANON_KEY`, tidak melempar; config terisi tapi tanpa jaringan tidak boleh dipanggil di test (hanya cek `isConfigured`).
- [ ] **Step 2: Jalankan test gagal.**
- [ ] **Step 3: Implementasi `SupabaseClientProvider`, `SupabaseAuthGateway`, binding auth di `SupabaseModule` + `safeSupabaseCall` (rethrow `CancellationException`).** Pastikan `buildConfigField` kosong tidak membuat `SupabaseClientProvider` crash saat dibuat.
- [ ] **Step 4: Compile + jalankan test auth/konfigurasi:** `SupabaseConfigTest`, `SupabaseClientProviderTest`, `SupabaseSessionManagerTest`. Commit lokal:
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/data/supabase/SupabaseClientProvider.kt android/app/src/main/java/com/ytmusic/remote/data/supabase/SupabaseResult.kt android/app/src/main/java/com/ytmusic/remote/data/auth/SupabaseAuthGateway.kt android/app/src/main/java/com/ytmusic/remote/di/SupabaseModule.kt android/app/src/test/java/com/ytmusic/remote/data/supabase/SupabaseClientProviderTest.kt
  git commit -m "feat(auth): wire lazy Supabase client and auth gateway"
  ```

---

### Task 5: DTO, mapper, remote data source PostgREST, `StorageGateway`

**Files:**
- Create: `android/app/src/main/java/com/ytmusic/remote/data/supabase/dto/SupabaseDtos.kt`
- Create: `.../data/supabase/SupabaseMappers.kt`
- Create: `.../data/supabase/RemoteDataSources.kt`
- Create: `.../data/supabase/SupabaseRemoteDataSource.kt`
- Create: `.../data/supabase/StorageGateway.kt` (interface + constants)
- Create: `.../data/supabase/SupabaseStorageGateway.kt`
- Create test: `.../data/supabase/SupabaseMappersTest.kt`

**Interfaces:**
```kotlin
@Serializable data class TrackRow(
    val id: String,
    @SerialName("user_id") val userId: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("duration_ms") val durationMs: Int? = null,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("cover_path") val coverPath: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)
@Serializable data class NewTrackRow(
    val id: String, @SerialName("user_id") val userId: String, val title: String,
    val artist: String? = null, val album: String? = null,
    @SerialName("duration_ms") val durationMs: Int? = null,
    @SerialName("audio_path") val audioPath: String,
    @SerialName("cover_path") val coverPath: String? = null,
)
// PlaylistRow/NewPlaylistRow, PlaylistTrackRow/NewPlaylistTrackRow,
// LikedSongRow/NewLikedSongRow, PlayHistoryRow/NewPlayHistoryRow mengikuti kolom SQL Task 1.

interface TrackRemoteDataSource {
    suspend fun listTracks(userId: String): List<TrackRow>
    suspend fun searchTracks(userId: String, likePattern: String): List<TrackRow>
    suspend fun insertTrack(row: NewTrackRow)
    suspend fun deleteTrack(userId: String, trackId: String)
    suspend fun listLikedSongIds(userId: String): List<String>
    suspend fun insertLikedSong(userId: String, trackId: String)
    suspend fun deleteLikedSong(userId: String, trackId: String)
}
interface MusicPlaylistRemoteDataSource {
    suspend fun listPlaylists(userId: String): List<PlaylistRow>
    suspend fun listAllPlaylistTracks(): List<PlaylistTrackRow>
    suspend fun listPlaylistTracks(playlistId: String): List<PlaylistTrackRow>
    suspend fun insertPlaylist(row: NewPlaylistRow)
    suspend fun deletePlaylist(userId: String, playlistId: String)
    suspend fun insertPlaylistTrack(row: NewPlaylistTrackRow)
    suspend fun deletePlaylistTrack(playlistId: String, trackId: String)
    suspend fun updatePlaylistTrackPosition(playlistId: String, trackId: String, position: Int)
}
interface HistoryRemoteDataSource {
    suspend fun insertPlayHistory(row: NewPlayHistoryRow)
    suspend fun listPlayHistory(userId: String, limit: Int): List<PlayHistoryRow>
}
interface StorageGateway {
    suspend fun upload(bucket: String, path: String, bytes: ByteArray, contentType: String)
    suspend fun signedUrl(bucket: String, path: String, expiresInSeconds: Long): String
    suspend fun delete(bucket: String, path: String)
}
object SupabaseBuckets { const val AUDIO = "audio"; const val COVERS = "covers" }
```
Mapper:
- `TrackRow.toDomain(isLiked: Boolean, coverUrl: String?): Track` — `videoId = id`, `artist.orEmpty()`, `durationMs = (durationMs ?: 0).toLong().coerceAtLeast(0L)`, `audioPath`, `coverPath`.
- `NewTrackRow.toDomain()` untuk hasil upload (`isLiked = false`, `thumbnailUrl = null`).
- `PlaylistRow.toDomain(trackCount: Int): Playlist` — `playlistId = id`, `title = name`, `isOwner = true`, `thumbnailUrl = null`.
- `escapeLikePattern(raw: String): String` mengganti `\` → `\\`, `%` → `\%`, `_` → `\_`.

Implementasi `SupabaseRemoteDataSource.kt` memakai `clientProvider.client().getOrThrow()` dan `safeSupabaseCall`:
- `select { filter { eq(...) }; order(...) }.decodeList<T>()`; `tracks` order `created_at DESCENDING`; `searchTracks` `filter { eq("user_id", userId); or { ilike("title", likePattern); ilike("artist", likePattern); ilike("album", likePattern) } }` (filter `or` terverifikasi di docs supabase-kt 3.x); `liked_songs` order `liked_at DESCENDING`; `play_history` filter `user_id`, order `played_at DESCENDING`, `limit(limit)`.
- Insert memakai DTO `New*` sehingga kolom default (`id` sudah eksplisit untuk track/playlist, timestamp default DB) tidak dikirim sebagai null.
- Update posisi: `update({ set("position", position) }) { filter { eq("playlist_id", playlistId); eq("track_id", trackId) } }`.
- Delete memakai `delete { filter { eq(...) } }`; semua delete track/playlist menyertakan `user_id` (defense in depth selain RLS).
- `SupabaseStorageGateway`: `storage.from(bucket).upload(path, bytes) { contentType = contentType; upsert = false }`; signed URL `createSignedUrl(path, expiresInSeconds.seconds).signedURL`; delete `storage.from(bucket).delete(path)`.

- [ ] **Step 1: Tulis `SupabaseMappersTest` gagal.** Tes: `TrackRow` → `Track` memetakan UUID ke `videoId`, artist null → `""`, duration null/negatif → 0, like/cover URL diteruskan; `PlaylistRow` → `Playlist`; `escapeLikePattern("50%_a\\b") == "50\\%\\_a\\\\b"`; deserialisasi JSON contoh `{"id":"t1","user_id":"u1","title":"Song","artist":null,"album":null,"duration_ms":123000,"audio_path":"u1/t1.mp3","cover_path":null,"created_at":"2026-12-18T00:00:00Z"}` dengan `Json { ignoreUnknownKeys = true }` berhasil.
- [ ] **Step 2: Jalankan test gagal, lalu implementasi DTO + mapper + data source + storage gateway.**
- [ ] **Step 3: Jalankan `SupabaseMappersTest`; jalankan `:app:compileDebugKotlin` untuk memastikan API supabase-kt/Ktor 3.5.0/3.4.2 terkompilasi. Bila nama properti signed URL berbeda di library, sesuaikan hanya di `SupabaseStorageGateway` dan catat di commit.** Commit lokal:
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/data/supabase
  git commit -m "feat(supabase): add DTO mappers, PostgREST data sources and storage gateway"
  ```

---

### Task 6: `TrackRepository` (list/search/upload/delete/signed URL/liked)

**Files:**
- Create: `.../data/repository/TrackRepository.kt` (interface)
- Create: `.../data/repository/SupabaseTrackRepository.kt`
- Create: `.../data/repository/IdGenerator.kt`
- Create tests: `.../data/repository/SupabaseTrackRepositoryTest.kt`, `.../fake/FakeSessionManager.kt`, `.../fake/FakeTrackRemoteDataSource.kt`, `.../fake/FakeStorageGateway.kt`

**Interfaces:**
```kotlin
fun interface IdGenerator { fun newId(): String }

interface TrackRepository {
    suspend fun getTracks(): Result<List<Track>>
    suspend fun searchTracks(query: String): Result<List<Track>>
    suspend fun uploadTrack(input: UploadTrackInput): Result<Track>
    suspend fun deleteTrack(track: Track): Result<Unit>
    suspend fun getSignedAudioUrl(track: Track): Result<String>
    suspend fun getLikedTracks(): Result<List<Track>>
    suspend fun setLiked(trackId: String, liked: Boolean): Result<Unit>
}

@Singleton
class SupabaseTrackRepository @Inject constructor(
    private val remote: TrackRemoteDataSource,
    private val storage: StorageGateway,
    private val sessionManager: SessionManager,
    private val idGenerator: IdGenerator,
) : TrackRepository
```
Perilaku wajib:
- Semua method data membutuhkan `sessionManager.currentUserId()`; null → `Result.failure(IllegalStateException("Not signed in"))` tanpa memanggil remote/storage.
- `getTracks`: `remote.listTracks(userId)` + `remote.listLikedSongIds(userId)`; signed cover URL per track dengan `storage.signedUrl(COVERS, coverPath, 3600)`; kegagalan signed cover → `thumbnailUrl = null` tanpa menggagalkan list.
- `searchTracks`: trim query; kosong → `Result.success(emptyList())` tanpa remote; `likePattern = "%${escapeLikePattern(trimmed)}%"`; hasil dipetakan dengan liked + signed cover.
- `uploadTrack`:
  1. Validasi `title.trim().isNotBlank()`; `audioBytes.size <= 50L * 1024 * 1024` dan tidak kosong; selain itu failure tanpa upload.
  2. `trackId = idGenerator.newId()`, `audioPath = "$userId/$trackId.mp3"`, `coverPath = coverBytes?.let { "$userId/$trackId.${normalizedExtension(coverExtension)}" }`.
  3. Upload audio ke bucket `AUDIO` content type `"audio/mpeg"`. Gagal → failure, tidak insert.
  4. Bila ada cover: upload cover ke `COVERS`; gagal → `storage.delete(AUDIO, audioPath)` lalu failure.
  5. `remote.insertTrack(NewTrackRow(...))`; gagal → hapus cover (bila ada) lalu hapus audio lalu failure.
  6. Sukses → `Track` domain dengan `videoId = trackId`, `title = title.trim()`, `artist.orEmpty()`, `album`, `durationMs.coerceAtLeast(0)`, `audioPath`, `coverPath`.
- `deleteTrack`: hapus objek audio dan cover (bila ada) lewat storage; jika salah satu delete Storage gagal → failure dan jangan hapus row; setelah Storage sukses, `remote.deleteTrack(userId, track.videoId)`. Jika remote delete gagal, kembalikan failure (catat bahwa objek sudah terhapus; UI akan refetch).
- `getSignedAudioUrl`: `track.audioPath` null/blank → failure; `storage.signedUrl(AUDIO, audioPath, 3600)`.
- `getLikedTracks`: `listLikedSongIds` (urutan liked terbaru) + `listTracks`; pertahankan urutan liked, skip id yang track-nya tidak ada; signed cover; `isLiked = true`.
- `setLiked`: `liked == true` → `insertLikedSong`, false → `deleteLikedSong`.

- [ ] **Step 1: Tulis fake + test gagal** mencakup: signed out gagal tanpa panggilan remote; getTracks mapping like/cover + cover signing gagal jadi null; search blank/escape; upload validasi judul/ukuran 50 MB+1; upload sukses path & content type & insert; audio upload gagal; cover upload gagal → delete audio; insert gagal → delete cover+audio; delete track sukses urutan delete Storage lalu row; delete Storage gagal → row tidak dihapus; track tanpa cover tidak memanggil delete cover; signed URL null path gagal & TTL 3600; liked order; setLiked insert/delete.
- [ ] **Step 2: Jalankan test gagal, implementasi `SupabaseTrackRepository` + helper ekstensi cover (`jpg/jpeg` → `jpg` + `image/jpeg`, `png`, `webp`; default `jpg`/`image/jpeg`).**
- [ ] **Step 3: Jalankan `SupabaseTrackRepositoryTest`, pastikan semua hijau.** Commit lokal:
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/data/repository android/app/src/test/java/com/ytmusic/remote/data/repository/SupabaseTrackRepositoryTest.kt android/app/src/test/java/com/ytmusic/remote/fake
  git commit -m "feat(library): add Supabase track repository with safe upload/delete"
  ```

---

### Task 7: `MusicPlaylistRepository` + `HistoryRepository`

**Files:**
- Create: `.../data/repository/MusicPlaylistRepository.kt`, `SupabaseMusicPlaylistRepository.kt`
- Create: `.../data/repository/HistoryRepository.kt`, `SupabaseHistoryRepository.kt`
- Create fakes: `.../fake/FakeMusicPlaylistRemoteDataSource.kt`, `.../fake/FakeHistoryRemoteDataSource.kt`, `.../fake/FakeTrackRepository.kt`
- Create tests: `.../data/repository/SupabaseMusicPlaylistRepositoryTest.kt`, `SupabaseHistoryRepositoryTest.kt`

**Interfaces:**
```kotlin
interface MusicPlaylistRepository {
    suspend fun getPlaylists(): Result<List<Playlist>>
    suspend fun getPlaylistTracks(playlistId: String): Result<List<Track>>
    suspend fun createPlaylist(name: String, description: String?): Result<Playlist>
    suspend fun deletePlaylist(playlistId: String): Result<Unit>
    suspend fun addTrack(playlistId: String, trackId: String): Result<Unit>
    suspend fun removeTrack(playlistId: String, trackId: String): Result<Unit>
    suspend fun reorderTracks(playlistId: String, orderedTrackIds: List<String>): Result<Unit>
}

interface HistoryRepository {
    suspend fun recordPlay(trackId: String): Result<Unit>
    suspend fun getRecent(limit: Int = 100): Result<List<HistoryEntry>>
}

@Singleton
class SupabaseMusicPlaylistRepository @Inject constructor(
    private val remote: MusicPlaylistRemoteDataSource,
    private val trackRepository: TrackRepository,
    private val sessionManager: SessionManager,
    private val idGenerator: IdGenerator,
) : MusicPlaylistRepository

@Singleton
class SupabaseHistoryRepository @Inject constructor(
    private val remote: HistoryRemoteDataSource,
    private val trackRepository: TrackRepository,
    private val sessionManager: SessionManager,
) : HistoryRepository
```
Perilaku `SupabaseMusicPlaylistRepository`:
- Signed out → failure untuk semua operasi.
- `getPlaylists`: `remote.listPlaylists(userId)` + `remote.listAllPlaylistTracks()`; hitung jumlah per `playlistId` di Kotlin (select biasa, RLS membatasi baris); map ke `Playlist`.
- `getPlaylistTracks`: `remote.listPlaylistTracks(playlistId)` urut `position`; `trackRepository.getTracks()`; map id → track dengan urutan playlist, skip track yang hilang.
- `createPlaylist`: `name.trim()` kosong → failure; id dari `idGenerator`; insert `NewPlaylistRow(id, userId, name.trim(), description?.trim()?.takeIf { it.isNotEmpty() })`; return `Playlist(id, name, description, null, 0, true)`.
- `deletePlaylist`: `remote.deletePlaylist(userId, playlistId)` (cascade `playlist_tracks`).
- `addTrack`: ambil rows playlist; bila `trackId` sudah ada → `Result.success(Unit)` tanpa insert; posisi baru = `(rows.maxOfOrNull { it.position } ?: -1) + 1`; insert.
- `removeTrack`: delete row; lalu ambil ulang rows terurut dan update posisi menjadi `0..n-1`; kegagalan salah satu update dikembalikan failure.
- `reorderTracks`: ambil rows; validasi `orderedTrackIds.toSet() == rows.map { it.trackId }.toSet()` dan ukuran sama; jika tidak cocok → failure tanpa update; selain itu update posisi tiap track sesuai index.

Perilaku `SupabaseHistoryRepository`:
- `recordPlay`: signed out → failure; `remote.insertPlayHistory(NewPlayHistoryRow(userId, trackId))`. Tidak ada deduplikasi.
- `getRecent(limit)`: signed out → failure; `effectiveLimit = limit.coerceIn(1, 100)`; ambil `remote.listPlayHistory(userId, effectiveLimit)` lalu `trackRepository.getTracks()`; map berurutan berdasarkan history, skip track yang tidak ditemukan; `HistoryEntry(track, playedAt)`.

- [ ] **Step 1: Tulis fake + test gagal** untuk playlist: counts; urutan detail; create validasi nama; add posisi 0 lalu max+1; duplicate idempotent; remove compact posisi; reorder valid & mismatch; signed out; error remote diteruskan. History: record insert; signed out; getRecent mempertahankan urutan + skip missing + clamp limit maksimal 100.
- [ ] **Step 2: Jalankan test gagal, implementasi kedua repository.**
- [ ] **Step 3: Jalankan kedua test hijau.** Commit lokal:
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/data/repository android/app/src/test/java/com/ytmusic/remote/data/repository/SupabaseMusicPlaylistRepositoryTest.kt android/app/src/test/java/com/ytmusic/remote/data/repository/SupabaseHistoryRepositoryTest.kt android/app/src/test/java/com/ytmusic/remote/fake
  git commit -m "feat(library): add Supabase playlist and history repositories"
  ```

---

### Task 8: Hilt wiring lengkap + `MediaFileReader`

**Files:**
- Modify: `.../di/SupabaseModule.kt`
- Create: `.../data/media/MediaFileReader.kt`, `AndroidMediaFileReader.kt`
- Create test: `.../data/media/MediaFileReaderTest.kt`

**Interfaces:**
```kotlin
data class PickedAudio(val fileName: String, val durationMs: Long, val bytes: ByteArray)
data class PickedImage(val bytes: ByteArray, val extension: String)
interface MediaFileReader {
    fun readAudio(uriString: String): Result<PickedAudio>
    fun readImage(uriString: String): Result<PickedImage>
}
fun defaultTitleFromFileName(fileName: String): String // hapus ekstensi, trim, fallback "Untitled"
class AndroidMediaFileReader @Inject constructor(@ApplicationContext private val context: Context) : MediaFileReader
```
`AndroidMediaFileReader`: `context.contentResolver.openInputStream(Uri.parse(uriString))` untuk membaca bytes; `MediaMetadataRetriever` dari `setDataSource(context, uri)` untuk `METADATA_KEY_DURATION` (fallback 0); ambil display name via `OpenableColumns.DISPLAY_NAME` (fallback `"track.mp3"`); untuk gambar tentukan ekstensi dari MIME (`image/png` → `png`, `image/webp` → `webp`, default `jpg`). Jangan membaca file > 50 MB ke memori: cek `OpenableColumns.SIZE` lebih dulu bila tersedia, kembalikan failure `"File is larger than 50 MB"`.

Hilt di `SupabaseModule`:
- `@Provides @Singleton fun provideSupabaseConfig(): SupabaseConfig = SupabaseConfig.fromBuildConfig()`
- `@Provides @Singleton fun provideIdGenerator(): IdGenerator = IdGenerator { UUID.randomUUID().toString() }`
- `@Binds @Singleton` untuk: `SessionManager` ← `SupabaseSessionManager`, `AuthGateway` ← `SupabaseAuthGateway`, `TrackRemoteDataSource` ← `SupabaseTrackRemoteDataSource`, `MusicPlaylistRemoteDataSource` ← `SupabasePlaylistRemoteDataSource`, `HistoryRemoteDataSource` ← `SupabaseHistoryRemoteDataSource`, `StorageGateway` ← `SupabaseStorageGateway`, `TrackRepository` ← `SupabaseTrackRepository`, `MusicPlaylistRepository` ← `SupabaseMusicPlaylistRepository`, `HistoryRepository` ← `SupabaseHistoryRepository`, `MediaFileReader` ← `AndroidMediaFileReader`.

- [ ] **Step 1: Tulis `MediaFileReaderTest` gagal** untuk `defaultTitleFromFileName("My Song.mp3") == "My Song"`, nama tanpa ekstensi, spasi, nama kosong → `"Untitled"`, dan `".mp3"` → `"Untitled"`.
- [ ] **Step 2: Implementasi `MediaFileReader` + wiring DI; jalankan `MediaFileReaderTest` dan `:app:compileDebugKotlin`.** Commit lokal:
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/data/media android/app/src/main/java/com/ytmusic/remote/di/SupabaseModule.kt android/app/src/test/java/com/ytmusic/remote/data/media
  git commit -m "feat(di): wire Supabase repositories and media file reader"
  ```

---

### Task 9: Upload ViewModel + Upload Screen (SAF picker)

**Files:**
- Create: `.../presentation/upload/UploadViewModel.kt`
- Create: `.../presentation/upload/UploadScreen.kt`
- Create fakes: `.../fake/FakeMediaFileReader.kt`
- Create test: `.../presentation/upload/UploadViewModelTest.kt`

**Interfaces:**
```kotlin
data class UploadUiState(
    val hasAudio: Boolean = false,
    val fileName: String? = null,
    val durationMs: Long = 0L,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val hasCover: Boolean = false,
    val coverName: String? = null,
    val isUploading: Boolean = false,
    val error: String? = null,
    val isUploaded: Boolean = false,
)

@HiltViewModel
class UploadViewModel @Inject constructor(
    private val reader: MediaFileReader,
    private val trackRepository: TrackRepository,
) : ViewModel() {
    val uiState: StateFlow<UploadUiState>
    fun onAudioPicked(uriString: String)
    fun onCoverPicked(uriString: String)
    fun onTitleChange(value: String)
    fun onArtistChange(value: String)
    fun onAlbumChange(value: String)
    fun onSubmit()
    fun onErrorDismissed()
}
```
Perilaku:
- `onAudioPicked`: `reader.readAudio`; sukses menyimpan `PickedAudio` di field privat, mengisi `hasAudio`, `fileName`, `durationMs`, dan `title = defaultTitleFromFileName(fileName)` bila title masih kosong; gagal → `error = "Could not read that audio file."`.
- `onCoverPicked`: `reader.readImage`; simpan `PickedImage`; isi `hasCover`/`coverName = "cover.$extension"`; gagal → error.
- `onSubmit`: tolak bila belum ada audio, title blank, atau `isUploading`; panggil `trackRepository.uploadTrack(UploadTrackInput(title.trim(), artist.trim().takeIf { it.isNotEmpty() }, album.trim().takeIf { it.isNotEmpty() }, durationMs, pickedAudio.bytes, pickedCover?.bytes, pickedCover?.extension))`; sukses `isUploaded = true`; gagal `error = it.message ?: "Upload failed."`; `isUploading` selalu kembali false.
- `UploadScreen(onBack: () -> Unit)`: Scaffold + TopAppBar kembali; tombol **Choose MP3** (`ActivityResultContracts.OpenDocument()` dengan `arrayOf("audio/mpeg", "audio/mp3")`) dan **Choose cover (optional)** (`arrayOf("image/jpeg", "image/png", "image/webp")`); field Judul/Artis/Album; info nama file & durasi; tombol Upload disabled saat `isUploading`/belum ada audio; progress indicator; `LaunchedEffect(state.isUploaded) { if (state.isUploaded) onBack() }`. Tidak memakai `READ_EXTERNAL_STORAGE`; SAF memberi akses per-URI.

- [ ] **Step 1: Tulis `FakeMediaFileReader` + `UploadViewModelTest` gagal.** Kasus: audio valid mengisi title dari nama file + durasi; title yang sudah diketik tidak ditimpa; cover opsional; submit tanpa audio / title blank tidak memanggil repository; submit sukses memanggil input yang benar dan `isUploaded`; repository failure menampilkan error; `onSubmit` kedua saat upload berlangsung diabaikan.
- [ ] **Step 2: Implementasi VM + screen, jalankan test hijau.**
- [ ] **Step 3: Compile debug, lalu commit lokal:**
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/presentation/upload android/app/src/test/java/com/ytmusic/remote/presentation/upload android/app/src/test/java/com/ytmusic/remote/fake/FakeMediaFileReader.kt
  git commit -m "feat(upload): add MP3 upload flow with SAF picker"
  ```

---

### Task 10: Playback engine progress + `PlayerController` core

**Files:**
- Modify: `.../playback/ExoPlayerWrapper.kt`
- Modify: `.../playback/AudioFocusManager.kt` (dokumentasi; API tetap)
- Create: `.../playback/PlayerController.kt` (bagian core; queue lengkap di Task 11)
- Create fakes: `.../fake/FakeAudioFocusHandle.kt`, `.../fake/FakeHistoryRepository.kt`, update `.../fake/FakePlaybackEngine.kt` dan `.../fake/FakeTrackRepository.kt`
- Modify tests: `.../playback/ExoPlayerWrapperTest.kt`
- Create test: `.../playback/PlayerControllerCoreTest.kt`

**Interfaces — `PlaybackEngine`/`ExoPlayerWrapper`:**
```kotlin
interface PlaybackEngine {
    fun setListener(listener: (PlaybackState) -> Unit)
    fun prepareAndPlay(source: StreamSource)
    fun pause(); fun resume(); fun seekTo(positionMs: Long)
    fun setVolume(volume: Float); fun release()
    fun currentPositionMs(): Long
    fun durationMs(): Long
    fun stop()
}
// ExoPlayerWrapper tambah:
fun currentPositionMs(): Long
fun durationMs(): Long
fun stop() // engine.stop(); currentSource = null; state IDLE
```
`ExoPlayerEngine`: gunakan `setUserAgent(source.userAgent ?: "Sonara/1.0")`; `currentPositionMs = player.currentPosition.coerceAtLeast(0L)`; `durationMs = player.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L`; `stop = player.stop()`. Test wrapper: fake engine mengembalikan posisi/durasi; `stop()` membersihkan `currentSource/currentVideoId` dan state `IDLE`; `seekTo` clamp; `setVolume` clamp.

**Interfaces — `PlayerController` core:**
```kotlin
@Singleton
class PlayerController @Inject constructor(
    private val player: ExoPlayerWrapper,
    private val trackRepository: TrackRepository,
    private val historyRepository: HistoryRepository,
    private val audioFocus: AudioFocusManager,
    private val serviceLauncher: PlaybackServiceLauncher,
    private val random: Random,
    @ApplicationScope private val scope: CoroutineScope,
) {
    val state: StateFlow<PlaybackSnapshot>
    suspend fun playTrack(track: Track, queue: List<Track> = listOf(track), index: Int = 0): Result<Unit>
    suspend fun togglePlayPause(): Result<Unit>
    suspend fun pause(); suspend fun resume(): Result<Unit>
    fun seekTo(positionMs: Long)
    fun stop()
}
```
Tanggung jawab Task 10:
- State awal `PlaybackSnapshot(track = null)`; `state` adalah satu-satunya sumber UI/notifikasi. `originalQueue` disimpan untuk shuffle Task 11.
- `playTrack`: validasi `queue` berisi track (bila index di luar batas, cari index berdasarkan `videoId`; fallback index 0); increment `generation: Long`; langsung update state `track`, `queue`, `currentIndex`, `isPlaying = false`, `positionMs = 0`, `likeStatus = if (track.isLiked) LIKE else INDIFFERENT`, sambil mempertahankan `volume`, `muted`, `shuffle`, `repeatMode`. Ambil `trackRepository.getSignedAudioUrl(track)`; sebelum dan sesudah suspend cek `generation` (hasil basi diabaikan dan return success tanpa menyentuh player/history); kegagalan pada generasi aktif → state `isPlaying=false`, return failure. Sukses → `player.setVolume(effectiveVolume())`, `player.play(StreamSource(track.videoId, url))`, `audioFocus.requestFocus()`, state `isPlaying=true`, `serviceLauncher.start()`, catat `historyRepository.recordPlay(track.videoId)` (hasil diabaikan; hanya sekali per load, bukan resume/seek).
- `pause`: `player.pause()`, state `isPlaying=false` (tidak melepas audio focus).
- `resume`: bila `state.track == null` → failure; bila `player.currentVideoId != track.videoId` → failure `"No audio source loaded"`; `player.resume()`, `audioFocus.requestFocus()`, state `isPlaying=true`, `serviceLauncher.start()`; tidak memanggil signed URL/history.
- `togglePlayPause`: `pause()` bila playing, `resume()` bila tidak.
- `seekTo`: clamp `0..durationMs` (bila `durationMs > 0`), panggil `player.seekTo`, update `positionMs`.
- `stop`: increment `generation`, `player.stop()`, `audioFocus.abandonFocus()`, `serviceLauncher.stop()`, reset state (`track=null`, `queue=emptyList`, `currentIndex=0`, `isPlaying=false`, `positionMs=0`, `likeStatus=INDIFFERENT`, `shuffle=false`, `repeatMode=NONE`; pertahankan volume/muted).
- `init`: kumpulkan `audioFocus.pauseRequests` → `pause()`; kumpulkan `audioFocus.isDucked` → `player.setVolume(effectiveVolume())` (duck = 0.2f × volume); `effectiveVolume()` = 0f bila muted, 0.2f × volume bila ducked, selain volume.
- `AudioFocusManager` tetap menyediakan `requestFocus`, `abandonFocus`, `pauseRequests`, `isDucked`; comment diperbarui bahwa pemilik playback lokal adalah `PlayerController`, bukan service.

- [ ] **Step 1: Update `FakePlaybackEngine` + tulis `ExoPlayerWrapperTest` baru dan `PlayerControllerCoreTest` gagal.** `FakeTrackRepository` mendukung `signedUrlResults`/`CompletableDeferred<Result<String>>` per track untuk uji race; fake mencatat pemanggilan. Kasus inti:
  - `playTrack` sukses: state track/queue/index/isPlaying, `player.play` menerima `StreamSource(videoId, signedUrl)`, `serviceLauncher.start()` sekali, `historyRepository.recordPlay(trackId)` sekali, `audioFocus.hasFocus == true`.
  - signed URL gagal: `Result.failure`, state tidak playing, tidak ada `player.play`/history/service start.
  - race: panggil `playTrack(A)` dengan deferred; panggil `playTrack(B)` sampai sukses; selesaikan deferred A → source tetap B, state B, history hanya B.
  - resume setelah pause tidak memanggil `getSignedAudioUrl`/history lagi; toggle play/pause; seek clamp; stop mengosongkan state, memanggil `player.stop` dan `serviceLauncher.stop`, audio focus dilepas.
  - focus loss memanggil pause; duck menurunkan volume ke 0.2×; gain mengembalikan volume.
- [ ] **Step 2: Jalankan test gagal, implementasi `PlaybackEngine`/`ExoPlayerEngine`/`ExoPlayerWrapper` + `PlayerController` core, jalankan test hijau.** Commit lokal:
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/playback android/app/src/test/java/com/ytmusic/remote/playback/ExoPlayerWrapperTest.kt android/app/src/test/java/com/ytmusic/remote/playback/PlayerControllerCoreTest.kt android/app/src/test/java/com/ytmusic/remote/fake
  git commit -m "feat(playback): add local player controller core with signed stream URLs"
  ```

---

### Task 11: `PlayerController` queue, shuffle/repeat, like, volume, ticker, ended

**Files:**
- Modify: `.../playback/PlayerController.kt`
- Modify test: `.../playback/PlayerControllerCoreTest.kt` (bila perlu)
- Create test: `.../playback/PlayerControllerQueueTest.kt`
- Update fakes: `.../fake/FakeTrackRepository.kt`, `.../fake/FakeHistoryRepository.kt`, `.../fake/FakePlaybackEngine.kt`

**Interfaces tambahan:**
```kotlin
suspend fun next(): Result<Unit>
suspend fun previous(): Result<Unit>
suspend fun playAt(index: Int): Result<Unit>
fun setShuffle(enabled: Boolean)
fun setRepeat(mode: RepeatMode)
fun cycleRepeat()
fun setVolume(volume: Float)
fun setMuted(muted: Boolean)
fun toggleMute()
suspend fun toggleLike(): Result<Unit>
suspend fun setLiked(liked: Boolean): Result<Unit>
```
Perilaku wajib:
- **Load internal:** semua perpindahan track memakai satu helper `loadQueueIndex(index, recordHistory = true)` yang mengikuti aturan generation/race Task 10. History dicatat sekali setiap load baru.
- **`next()`:** track null/queue kosong → `Result.success(Unit)` tanpa efek. `index < lastIndex` → load `index + 1`. Di akhir: `RepeatMode.ALL` → load index 0; `NONE`/`ONE` → no-op (track tetap). Repeat `ONE` tidak menghalangi tombol Next manual.
- **`previous()`:** track null → success no-op. `index > 0` → load `index - 1`. Di index 0: `RepeatMode.ALL` dan queue > 1 → load last; selain itu `seekTo(0)` tanpa load ulang/tanpa history.
- **`playAt(index)`:** validasi index; load track di index tersebut dengan queue yang sama; error bila index invalid.
- **`setShuffle(true)`:** simpan `originalQueue = state.queue` (jika belum), pertahankan track saat ini di posisi 0, acak sisa queue dengan `random`, update `state.queue = listOf(current) + shuffledRest`, `currentIndex = 0`, `shuffle = true`; playback tidak di-restart. `setShuffle(false)`: kembalikan `originalQueue` (bila ada), cari index track saat ini, `shuffle = false`, playback tidak di-restart. `playTrack` saat `shuffle == true`: `originalQueue = queueMasuk`, queue dimulai dengan track terpilih lalu sisa diacak.
- **`setRepeat`/`cycleRepeat`:** NONE → ALL → ONE → NONE; update snapshot.
- **`setVolume`/`setMuted`/`toggleMute`:** clamp volume 0..1; `player.setVolume(effectiveVolume())`; muted 0f; duck 0.2×volume; state `volume`/`muted` selalu memperlihatkan nilai pilihan user (bukan nilai duck).
- **Like:** `toggleLike` menghitung target dari `state.track?.isLiked == true` (atau `likeStatus == LIKE`) lalu memanggil `setLiked(!liked)`. `setLiked(liked)`: tanpa track → failure; panggil `trackRepository.setLiked(trackId, liked)`; sukses → update `likeStatus` (`LIKE`/`INDIFFERENT`) dan ganti track saat ini + entri queue yang cocok dengan `copy(isLiked = liked)`; gagal → state tidak berubah dan kembalikan failure.
- **Ended:** di `init`, kumpulkan `player.playbackStateFlow`; hanya transisi ke `ENDED` (bukan event berulang) yang memicu `onTrackEnded()`:
  - `RepeatMode.ONE`: `seekTo(0)`, `player.resume()`, state `isPlaying=true`, `positionMs=0`, **tanpa** history baru.
  - `RepeatMode.ALL`: load index berikutnya dengan wrap (queue satu track → load ulang track itu, history baru).
  - `RepeatMode.NONE`: bila ada track berikutnya → load berikutnya; bila di track terakhir → state `isPlaying=false`, `positionMs = track.durationMs` (tidak memanggil `next()` manual).
- **Ticker posisi:** di `init` jalankan loop di `scope`: tiap 500 ms, bila `state.isPlaying && state.track != null`, baca `player.currentPositionMs()`, clamp ke `0..durationMs` (bila duration > 0), update `state.positionMs` hanya bila berubah. Loop dibatalkan lewat scope aplikasi. **Catatan test:** karena loop ini ber-jeda 500 ms selamanya, test yang memakai `PlayerController` asli dengan `backgroundScope` harus memakai `runCurrent()`/`advanceTimeBy(...)`, bukan `advanceUntilIdle()`.
- Tidak ada pemanggilan `PlaybackTransport`/`PlaybackCommand` di `PlayerController`.

- [ ] **Step 1: Tulis `PlayerControllerQueueTest` gagal** dengan fake dan seeded `Random(0)`:
  - `next` maju, `previous` mundur, previous di index 0 restart tanpa history;
  - next di track terakhir: NONE no-op, ALL wrap, ONE tetap maju saat manual;
  - ended: ONE replay tanpa history, ALL wrap dan mencatat history, NONE auto-lanjut ke track berikutnya, NONE di track terakhir berhenti di posisi durasi;
  - `playAt(index)` dan invalid index;
  - shuffle on mempertahankan current di index 0 dan mengacak sisa; shuffle off mengembalikan urutan asli; `playTrack` saat shuffle aktif mengacak sisa;
  - `setVolume` clamp, mute → fake player volume 0, unmute → volume user, duck → 0.2× volume user;
  - like sukses mengubah `likeStatus` + track di queue dan memanggil repo; like gagal tidak mengubah state;
  - ticker: `advanceTimeBy(500)` memperbarui `positionMs` dari fake engine; pause menghentikan pembaruan posisi.
- [ ] **Step 2: Implementasi, jalankan `PlayerControllerCoreTest` + `PlayerControllerQueueTest` hijau.** Commit lokal:
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/playback/PlayerController.kt android/app/src/test/java/com/ytmusic/remote/playback android/app/src/test/java/com/ytmusic/remote/fake
  git commit -m "feat(playback): add queue, shuffle, repeat, like and position ticker"
  ```

---

### Task 12: Service foreground, notifikasi, MediaSession, audio focus lokal

**Files:**
- Modify: `.../di/PlaybackModule.kt` (tambah provider `Random`)
- Modify: `.../playback/PlaybackService.kt`
- Modify: `.../playback/MediaSessionManager.kt`
- Modify: `.../playback/NotificationManager.kt`
- Modify tests: `.../playback/MediaSessionManagerTest.kt`, `.../playback/NotificationManagerTest.kt`, `.../playback/AudioFocusManagerTest.kt` (bila assertion terkait remote perlu disesuaikan)

**Interfaces:**
```kotlin
@Singleton
class MediaSessionManager @Inject constructor(
    private val controller: PlayerController,
    private val bridge: MediaSessionBridge,
    @ApplicationScope private val scope: CoroutineScope,
)
```
`PlaybackService` inject hanya: `NotificationManager`, `MediaSessionManager`, `PlayerController`. Tidak ada lagi `PlaybackTransport`, `GetStreamUrlUseCase`, `ExoPlayerWrapper`, `AudioFocusManager` di service.

Perilaku:
- `PlaybackModule`: tambah
  ```kotlin
  @Provides @Singleton fun provideRandom(): Random = Random.Default
  ```
  Provider `AudioFocusHandle`, `ExoPlayer`, `PlaybackEngine`, `ExoPlayerWrapper`, `MediaSessionBridge`, `PlaybackServiceLauncher` tetap.
- `NotificationManager.NotificationContent.from`: judul `"Nothing playing"`; artist fallback `"Sonara"` (bukan `"YT Music Remote"`); progress clamp tetap; actions tetap PREVIOUS/TOGGLE/NEXT; action intent tetap ke `PlaybackService`. `PlaybackService` tetap `NOTIFICATION_ID = 1001`.
- `MediaSessionManager`: callback bridge diarahkan ke `PlayerController`:
  - `onPlay` → `scope.launch { controller.resume() }`;
  - `onPause` → `scope.launch { controller.pause() }`;
  - `onSeekTo(pos)` → `controller.seekTo(pos)`;
  - `onSkipToNext`/`onSkipToPrevious` → `scope.launch { controller.next()/previous() }`;
  - `onSetRating`: THUMB_UP/HEART → `scope.launch { controller.setLiked(true) }`; THUMB_DOWN → `scope.launch { controller.setLiked(false) }`.
  - `Media3SessionBridge`: forwarding player tetap tidak memanggil `super` untuk play/pause/seek/next/previous karena callback di atas yang menggerakkan `PlayerController` → `ExoPlayerWrapper` (ExoPlayer yang sama); perbarui komentar dari "remote-only" menjadi "local controller bridge". `currentMediaId()` tetap membaca `currentMediaItem?.mediaId` (UUID track dari `ExoPlayerEngine`). Session ID boleh tetap `"ytmusic_remote_session"` agar tidak mengubah test lain.
- `PlaybackService`:
  - `onCreate`: buat channel; `scope.launch { controller.state.collect { state -> latestState = state; if (foregroundStarted && state.track != null) updateNotification(state) } }`. Hapus semua collect `transport`, `getStreamUrl`, `syncLocalPlayback`.
  - `onStartCommand`: `latestState = controller.state.value`; `ensureForeground()` di setiap action; action:
    - `ACTION_PLAY` → `scope.launch { controller.resume() }`
    - `ACTION_PAUSE` → `scope.launch { controller.pause() }`
    - `ACTION_TOGGLE_PLAY_PAUSE` → `scope.launch { controller.togglePlayPause() }`
    - `ACTION_NEXT` → `scope.launch { controller.next() }`
    - `ACTION_PREVIOUS` → `scope.launch { controller.previous() }`
    - `ACTION_START` → no-op (foreground sudah dinaikkan)
    - `ACTION_STOP` → `stopForeground(STOP_FOREGROUND_REMOVE)`, `notifications.cancel()`, `stopSelf()` **tanpa** memanggil `controller.stop()` (mencegah loop: `controller.stop()` memanggil `serviceLauncher.stop()` yang mengirim `ACTION_STOP`).
  - `ensureForeground`: pakai `notifications.build(latestState, latestState.positionMs, mediaSessionManager.mediaSession())`; API O+ `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`; set `foregroundStarted = true`; `updateNotification(state)` memakai `notifications.update(state, state.positionMs, session)`. Karena ticker controller memperbarui `positionMs`, notifikasi ikut terbarui. `onDestroy`: cancel scope, `foregroundStarted=false`, jangan release singleton ExoPlayer/session; jangan panggil transport. `START_NOT_STICKY`.
- Test:
  - `MediaSessionManagerTest` (baru): pakai `PlayerController` asli + fake repos/engine/focus + `FakeMediaSessionBridge` dan `TestScope`; verifikasi callback onPlay/onPause/seek/next/previous/rating memanggil aksi controller yang benar (mis. onNext memuat track berikutnya dan signed URL dipanggil; onSetRating LIKE memanggil `trackRepository.setLiked(id, true)`).
  - `NotificationManagerTest`: fallback artist `"Sonara"`; judul kosong `"Nothing playing"`; progress clamp tetap.
  - `AudioFocusManagerTest`: perilaku manager tetap; tambahkan bila perlu bahwa `AudioFocusManager` tidak lagi mengirim remote command (sudah tidak ada dependency).

- [ ] **Step 1: Update test yang gagal terlebih dahulu**, lalu implementasi service/session/notification/provider.
- [ ] **Step 2: Jalankan `MediaSessionManagerTest`, `NotificationManagerTest`, `AudioFocusManagerTest`, `PlayerControllerCoreTest`, `PlayerControllerQueueTest` hijau.**
- [ ] **Step 3: `:app:compileDebugKotlin` untuk memastikan graph Hilt baru valid (tidak ada cycle). Commit lokal:**
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/di/PlaybackModule.kt android/app/src/main/java/com/ytmusic/remote/playback android/app/src/test/java/com/ytmusic/remote/playback
  git commit -m "feat(playback): drive foreground service and media session from local controller"
  ```

### Task 13: Auth ViewModel + Login/Register screen + `AppRoot` + `MainActivity`

**Files:**
- Create: `.../presentation/auth/AuthViewModel.kt`
- Create: `.../presentation/auth/AuthScreen.kt`
- Create: `.../presentation/common/AppRoot.kt` (berisi `AppRootViewModel` + `AppRoot`)
- Modify: `.../MainActivity.kt`
- Modify: `.../fake/FakeSessionManager.kt` (tambah kontrol `authState`, hasil `signIn/signUp/signOut`, dan gate opsional untuk menguji in-flight)
- Create test: `.../presentation/auth/AuthViewModelTest.kt`

**Interfaces:**
```kotlin
enum class AuthMode { SIGN_IN, SIGN_UP }

data class AuthUiState(
    val mode: AuthMode = AuthMode.SIGN_IN,
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val sessionManager: SessionManager,
) : ViewModel() {
    val uiState: StateFlow<AuthUiState>
    fun onModeChange(mode: AuthMode)
    fun onEmailChange(value: String)
    fun onPasswordChange(value: String)
    fun onConfirmPasswordChange(value: String)
    fun onSubmit()
    fun onErrorDismissed()
}

@HiltViewModel
class AppRootViewModel @Inject constructor(
    private val sessionManager: SessionManager,
) : ViewModel() {
    val authState: StateFlow<AuthState> = sessionManager.authState
    init {
        viewModelScope.launch { sessionManager.initialize() }
    }
}

@Composable
fun AppRoot(
    modifier: Modifier = Modifier,
    viewModel: AppRootViewModel = hiltViewModel(),
)
```
Perilaku `AuthViewModel`:
- `onSubmit`: return bila `isLoading`; `email = state.email.trim()`; validasi berurutan: email kosong → `"Email is required."`; `password.length < 6` → `"Password must be at least 6 characters."`; bila `mode == SIGN_UP` dan `confirmPassword != password` → `"Passwords do not match."`; kegagalan validasi tidak memanggil `SessionManager`.
- Valid: set `isLoading = true, error = null`; launch `sessionManager.signIn(email, password)` atau `signUp(email, password)` sesuai mode; sukses → `isLoading = false, error = null, password = "", confirmPassword = ""`; gagal → `isLoading = false, error = it.message ?: "Authentication failed."`.
- `onModeChange`: ganti mode, hapus error dan `confirmPassword`; email dipertahankan.
- `onErrorDismissed`: `error = null`.
- Tidak ada callback navigasi di VM: perpindahan layar murni dari `AuthState` yang di-observe `AppRoot`.

Perilaku `AppRoot`:
- collect `authState` dengan `collectAsStateWithLifecycle`; `AuthState.Loading` → `Box(fillMaxSize, center) { CircularProgressIndicator() }`; `AuthState.SignedOut` → `AuthScreen()`; `AuthState.SignedIn` → `AppNavHost()`.
- `AppRootViewModel.init` memanggil `sessionManager.initialize()` sekali per instance VM; `SupabaseSessionManager.initialize()` sudah idempotent (Task 3).
- `MainActivity`: hapus injeksi `PreferencesManager` dan `PairingSocket`, hapus import `AppNavigation`/`AppNavHost`; `setContent { YTMusicTheme { AppRoot() } }`.

Perilaku `AuthScreen`:
- Root `Column` dengan `verticalScroll` + `imePadding`, judul `"Sonara"`, subjudul `"Your music, your library."`.
- Pemilih mode: `TabRow`/`SegmentedButton` dua opsi **Sign in** dan **Create account** yang memanggil `onModeChange`.
- Field Email (`KeyboardType.Email`, singleLine), Password (`PasswordVisualTransformation`, singleLine), dan Confirm password (hanya saat `SIGN_UP`).
- Pesan error ditampilkan di bawah field (teks `MaterialTheme.colorScheme.error`) dan bisa di-dismiss.
- Tombol utama `"Sign in"` / `"Create account"`: disabled saat `isLoading`; menampilkan `CircularProgressIndicator` kecil saat loading; onClick `viewModel.onSubmit()`.
- Tidak memakai `OfflineBanner`/`ConnectionMonitor`; tidak ada navigasi manual — `AppRoot` berpindah otomatis setelah `AuthState` berubah.
- Catatan transisi: setelah task ini `SignedIn` masih merender `AppNavHost()` lama (start pairing) sampai Task 15 mengganti graf; itu sementara dan build tetap hijau.

- [ ] **Step 1: Lengkapi `FakeSessionManager` + tulis `AuthViewModelTest` gagal.** Kasus: sign-in mem-trim email dan memanggil `sessionManager.signIn(email, password)`, sukses membersihkan password; sign-up memanggil `signUp`; email kosong / password < 6 / konfirmasi tidak cocok tidak memanggil `SessionManager` dan mengisi `error`; failure menampilkan pesan dari exception (fallback `"Authentication failed."`) dan `isLoading` kembali false; `onSubmit` kedua selama in-flight diabaikan (gunakan gate `CompletableDeferred` di fake); `onModeChange` menghapus error + confirmPassword tetapi mempertahankan email; `onErrorDismissed` menghapus error.
- [ ] **Step 2: Implementasi `AuthViewModel`, `AuthScreen`, `AppRoot`/`AppRootViewModel`, update `MainActivity`; jalankan `AuthViewModelTest` hijau.**
- [ ] **Step 3: `:app:compileDebugKotlin` memastikan graph Hilt + `AppRoot` valid. Commit lokal:**
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/presentation/auth android/app/src/main/java/com/ytmusic/remote/presentation/common/AppRoot.kt android/app/src/main/java/com/ytmusic/remote/MainActivity.kt android/app/src/test/java/com/ytmusic/remote/presentation/auth android/app/src/test/java/com/ytmusic/remote/fake/FakeSessionManager.kt
  git commit -m "feat(auth): add login/register UI and auth-gated app root"
  ```

---

### Task 14: History ViewModel + History screen

**Files:**
- Create: `.../presentation/history/HistoryViewModel.kt`
- Create: `.../presentation/history/HistoryScreen.kt`
- Modify: `.../fake/FakeHistoryRepository.kt` (tambah gate `CompletableDeferred` opsional untuk `getRecent`)
- Create test: `.../presentation/history/HistoryViewModelTest.kt`

**Interfaces:**
```kotlin
data class HistoryUiState(
    val entries: List<HistoryEntry> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val historyRepository: HistoryRepository,
    private val playerController: PlayerController,
) : ViewModel() {
    val uiState: StateFlow<HistoryUiState>
    fun refresh()
    fun onEntryClick(entry: HistoryEntry)
    fun onErrorDismissed()
}
```
Perilaku:
- `refresh()`: bila `isLoading` return; set `isLoading = true, error = null`; panggil `historyRepository.getRecent(100)`; sukses → `entries = result`, `isLoading = false`; gagal → `isLoading = false, error = "Could not load your history."` dengan `entries` lama dipertahankan.
- `onEntryClick(entry)`: ambil snapshot `entries`; tentukan `index` dari `entries.indexOfFirst { it === entry }` (fallback cocok `playedAt` + `track.videoId`, fallback 0); `queue = entries.map { it.track }`; launch `playerController.playTrack(entry.track, queue, index)`; failure → `error = it.message ?: "Could not play that song."`; sukses → `error = null`.
- Tidak ada deduplikasi tampilan: setiap baris `play_history` tampil apa adanya (termasuk lagu yang sama berulang), maksimal 100 baris dari repository.

Perilaku `HistoryScreen`:
- `Scaffold`/`Column` dengan judul `"History"`; `LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }` dari `androidx.lifecycle.compose`.
- Snackbar error + `onErrorDismissed`; loading spinner saat `isLoading && entries.isEmpty()`; empty state `"No plays yet. Play a song from your library."`.
- `LazyColumn` `itemsIndexed(entries, key = { index, entry -> "${entry.playedAt}-${entry.track.videoId}-$index" })`: baris `TrackArtwork(artworkUrl = entry.track.thumbnailUrl, title = entry.track.title)` + judul + artis + timestamp terformat (`formatHistoryTimestamp(playedAt)` helper murni: ganti `T` dengan spasi, buang `Z`, ambil 16 karakter pertama, mis. `"2026-12-18 10:30"`) + durasi; klik memanggil `onEntryClick(entry)`.
- Tanpa parameter callback navigasi (bottom bar disediakan `AppNavHost`).

- [ ] **Step 1: Tulis `HistoryViewModelTest` gagal** memakai `FakeHistoryRepository` + `PlayerController` asli dengan fake playback/repo (Task 10–11) di `backgroundScope`: refresh sukses mengisi entries; refresh gagal mempertahankan entries lama + error; `onEntryClick` memutar track yang diklik dengan queue berurutan sesuai history dan signed URL dipanggil; kegagalan signed URL menampilkan error; `onErrorDismissed`; `refresh` kedua saat `isLoading` diabaikan (pakai deferred di fake).
- [ ] **Step 2: Implementasi VM + screen, jalankan test hijau.**
- [ ] **Step 3: Compile + commit lokal:**
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/presentation/history android/app/src/test/java/com/ytmusic/remote/presentation/history
  git commit -m "feat(history): add play history screen backed by Supabase"
  ```

---

### Task 15: Library Supabase + navigasi utama baru

**Files:**
- Modify: `.../presentation/library/LibraryViewModel.kt` (rewrite)
- Modify: `.../presentation/library/LibraryScreen.kt` (rewrite)
- Create: `.../presentation/library/SongsScreen.kt`
- Modify: `.../presentation/library/PlaylistsScreen.kt` (tambah aksi hapus)
- Modify: `.../presentation/library/LikedSongsScreen.kt` (copy empty state)
- Modify: `.../presentation/common/NavigationGraph.kt` (rewrite)
- Create fake: `.../fake/FakeMusicPlaylistRepository.kt` (hasil configurable, pencatat panggilan, gate `CompletableDeferred` opsional; dipakai Task 15–17)
- Modify tests: `.../presentation/library/LibraryViewModelTest.kt` (rewrite), `.../navigation/NavigationTest.kt` (rewrite)

**Interfaces — `LibraryViewModel`:**
```kotlin
enum class LibraryTab(val label: String) {
    SONGS("Songs"),
    LIKED("Liked"),
    PLAYLISTS("Playlists"),
}

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.SONGS,
    val tracks: List<Track> = emptyList(),
    val likedSongs: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val createdPlaylistId: String? = null,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val trackRepository: TrackRepository,
    private val playlistRepository: MusicPlaylistRepository,
    private val playerController: PlayerController,
) : ViewModel() {
    val uiState: StateFlow<LibraryUiState>
    fun refresh()
    fun onTabSelected(tab: LibraryTab)
    fun onSongsTrackClick(track: Track)
    fun onLikedTrackClick(track: Track)
    fun onPlaySongsAll()
    fun onShuffleSongs()
    fun onPlayLikedAll()
    fun onShuffleLiked()
    fun onDeleteTrack(track: Track)
    fun onRemoveLiked(track: Track)
    fun onCreatePlaylist(title: String, description: String?)
    fun onDeletePlaylist(playlist: Playlist)
    fun onCreatedPlaylistHandled()
    fun onErrorDismissed()
    fun onMessageDismissed()
}
```
Perilaku `LibraryViewModel`:
- `refresh()`: set `isLoading = true, error = null`; panggil `trackRepository.getTracks()`, `trackRepository.getLikedTracks()`, `playlistRepository.getPlaylists()` berurutan; masing-masing sukses memperbarui `tracks`/`likedSongs`/`playlists`; bila ada yang gagal set `error = LOAD_FAILED` (list lama dipertahankan); terakhir `isLoading = false`.
- Playback helper privat `playQueue(queue: List<Track>, index: Int, shuffle: Boolean? = null)` di `viewModelScope`: return bila queue kosong/index invalid; bila `shuffle != null` panggil `playerController.setShuffle(shuffle)`; panggil `playerController.playTrack(queue[index], queue, index)`; failure → `error = it.message ?: PLAYBACK_FAILED`.
- `onSongsTrackClick`/`onLikedTrackClick`: cari index di list masing-masing lalu `playQueue`.
- `onPlaySongsAll`/`onPlayLikedAll`: `playQueue(list, 0, shuffle = false)`; `onShuffleSongs`/`onShuffleLiked`: `playQueue(list, 0, shuffle = true)`.
- `onRemoveLiked(track)`: `trackRepository.setLiked(track.videoId, false)`; sukses → `likedSongs` filterNot id, `tracks` map `copy(isLiked = false)` untuk id tersebut, `message = REMOVED_MESSAGE`, `error = null`; gagal → `error = it.message ?: UPDATE_FAILED`.
- `onDeleteTrack(track)`: `trackRepository.deleteTrack(track)`; sukses → buang dari `tracks` & `likedSongs`, `message = "Deleted \"${track.title}\""`, lalu panggil `refresh()` (memperbarui `trackCount` playlist setelah cascade); gagal → `error = it.message ?: DELETE_TRACK_FAILED`. Konfirmasi dilakukan di UI sebelum memanggil method ini.
- `onCreatePlaylist(title, description)`: trim title; kosong → `TITLE_REQUIRED` tanpa memanggil repo; trim description → null bila kosong; `playlistRepository.createPlaylist(...)`; sukses → tambah ke `playlists` (distinctBy `playlistId`, sort `title.lowercase()`), `createdPlaylistId = id`, `message = "Created \"$trimmedTitle\""`; gagal → `error = it.message ?: CREATE_FAILED`.
- `onDeletePlaylist(playlist)`: `playlistRepository.deletePlaylist(playlist.playlistId)`; sukses → hapus dari `playlists`, `message = "Deleted \"${playlist.title}\""`; gagal → `error = it.message ?: DELETE_PLAYLIST_FAILED`.
- `onCreatedPlaylistHandled`/`onErrorDismissed`/`onMessageDismissed` reset field masing-masing.
- Konstanta: `LOAD_FAILED = "Could not load your library."`, `TITLE_REQUIRED = "Playlist title can't be empty."`, `CREATE_FAILED = "Could not create the playlist."`, `DELETE_TRACK_FAILED = "Could not delete this track."`, `DELETE_PLAYLIST_FAILED = "Could not delete this playlist."`, `PLAYBACK_FAILED = "Could not play this song."`, `UPDATE_FAILED = "Could not update liked songs."`, `REMOVED_MESSAGE = "Removed from liked songs"`.
- Tidak ada `ConnectionMonitor`, `PlaybackCommand`, `PlaybackServiceLauncher`, atau use case remote di VM.

**UI Library:**
- `LibraryScreen(modifier, onOpenPlaylist: (String) -> Unit, onUploadClick: () -> Unit, viewModel)`: `Scaffold` dengan `SnackbarHost` dan `FloatingActionButton` (ikon `Icons.Default.Upload`, contentDescription `"Upload"`, onClick `onUploadClick`); judul `"Library"`; `LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }`; `TabRow` 3 tab; snackbar `error`/`message`; `LaunchedEffect(createdPlaylistId)` → `onOpenPlaylist(id)` + `onCreatedPlaylistHandled()`.
- Tab `SONGS` → `SongsScreen(tracks = state.tracks, isLoading = state.isLoading, onTrackClick = viewModel::onSongsTrackClick, onDeleteTrack = { pendingDeleteTrack = it }, onPlayAll = viewModel::onPlaySongsAll, onShuffle = viewModel::onShuffleSongs)`.
- Tab `LIKED` → `LikedSongsScreen(tracks = state.likedSongs, isLoading = state.isLoading, onTrackClick = viewModel::onLikedTrackClick, onRemoveLiked = viewModel::onRemoveLiked, onPlayAll = viewModel::onPlayLikedAll, onShuffle = viewModel::onShuffleLiked)`.
- Tab `PLAYLISTS` → `PlaylistsScreen(playlists = state.playlists, isLoading = state.isLoading, onPlaylistClick = { onOpenPlaylist(it.playlistId) }, onCreateClick = { showCreateDialog = true }, onDeleteClick = { pendingDeletePlaylist = it })`.
- Dialog konfirmasi hapus lagu (`AlertDialog`: judul `"Delete song?"`, teks `"\"${track.title}\" will be removed from your library, along with its audio file."`, tombol Delete memanggil `viewModel.onDeleteTrack(track)`) dan hapus playlist (`"Delete playlist?"`, `"\"${playlist.title}\" and its track list will be removed."`, memanggil `viewModel.onDeletePlaylist(playlist)`); state dialog `remember { mutableStateOf<Track?>(null) }` / `Playlist?`.
- `SongsScreen` (file baru): header `Play all` + `Shuffle` seperti `LikedSongsScreen`; empty state `"No songs yet. Tap Upload to add an MP3."`; `LazyColumn` keyed `track.videoId`; baris berisi `TrackArtwork`, judul, artis, durasi, dan `IconButton` `Icons.Default.Delete` (contentDescription `"Delete song"`, onClick `{ onDeleteTrack(track) }`); klik baris memutar.
- `PlaylistsScreen`: tambah parameter `onDeleteClick: (Playlist) -> Unit`; setiap kartu diberi `IconButton` hapus (ikon `Icons.Default.Delete`, contentDescription `"Delete playlist"`) di pojok kanan atas gambar; update komentar "create and delete".
- `LikedSongsScreen`: ganti teks empty menjadi `"No liked songs yet. Tap the like button on Now Playing to save one."`; perilaku swipe tetap.

**Navigasi baru (`NavigationGraph.kt`):**
```kotlin
object AppNavigation {
    const val LIBRARY = "library"
    const val NOW_PLAYING = "nowplaying"
    const val SEARCH = "search"
    const val HISTORY = "history"
    const val UPLOAD = "upload"
    const val SETTINGS = "settings"
    const val PLAYLIST_DETAIL = "playlist_detail/{playlistId}"
    const val PLAYLIST_ID_ARG = "playlistId"
    private const val PLAYLIST_DETAIL_PREFIX = "playlist_detail/"

    const val START_DESTINATION = LIBRARY

    val allRoutes: Set<String> = setOf(
        LIBRARY, NOW_PLAYING, SEARCH, HISTORY, UPLOAD, SETTINGS, PLAYLIST_DETAIL,
    )
    val topLevelRoutes: List<String> = listOf(LIBRARY, NOW_PLAYING, SEARCH, HISTORY, SETTINGS)

    fun playlistDetailRoute(playlistId: String): String
    fun playlistIdFromRoute(route: String?): String?

    /** Bottom bar tampil di lima tab dan di layar anak Library (upload, playlist detail). */
    fun showBottomBar(route: String?): Boolean = selectedTopLevelRoute(route) != null

    fun selectedTopLevelRoute(route: String?): String? = when (route) {
        LIBRARY, NOW_PLAYING, SEARCH, HISTORY, SETTINGS -> route
        UPLOAD, PLAYLIST_DETAIL -> LIBRARY
        else -> null
    }
}
```
- Hapus dari `AppNavigation`: `PAIRING`, `shouldNavigateToNowPlaying`, `routeAfterConnect`, `shouldNavigateToPairing`, `routeAfterLogout`, `shouldAutoConnect`; hapus import `ConnectionState`, `PairingScreen`.
- `bottomBarItems` urut: Library (`Icons.Filled.LibraryMusic`), Now playing (`PlayCircle`), Search (`Search`), History (`History`), Settings (`Settings`).
- `AppNavHost(navController: NavHostController = rememberNavController())` tanpa parameter `autoConnect/onAutoConnect`; Scaffold bottom bar logic tetap memakai `AppNavigation.showBottomBar`/`selectedTopLevelRoute`; `NavHost(startDestination = AppNavigation.START_DESTINATION)` dengan composable:
  - `LIBRARY` → `LibraryScreen(onOpenPlaylist = { navController.navigate(AppNavigation.playlistDetailRoute(it)) }, onUploadClick = { navController.navigate(AppNavigation.UPLOAD) })`
  - `NOW_PLAYING` → `NowPlayingScreen()`
  - `SEARCH` → `SearchScreen()`
  - `HISTORY` → `HistoryScreen()`
  - `UPLOAD` → `UploadScreen(onBack = { navController.popBackStack() })`
  - `SETTINGS` → `SettingsScreen()` (parameter lama punya default; dirapikan di Task 19)
  - `PLAYLIST_DETAIL` → arg `playlistId` → `PlaylistDetailScreen(playlistId, onBack = { navController.popBackStack() })`
- Komentar `AppNavHost` diperbarui: tidak ada pairing/auto-connect; sesi login diurus `AppRoot`.

- [ ] **Step 1: Rewrite `NavigationTest` gagal** untuk kontrak baru: `START_DESTINATION == "library"`; `allRoutes` berisi 7 route dan tidak berisi `pairing`; `topLevelRoutes` 5 route; `playlistDetailRoute("abc/def 1")` roundtrip via `playlistIdFromRoute`; `playlistIdFromRoute` menolak null/prefix salah/template `{playlistId}`/segmen berisi `/`; `showBottomBar` true untuk 5 tab + `upload` + `playlist_detail/...`, false untuk null/route tak dikenal; `selectedTopLevelRoute("upload") == LIBRARY` dan `selectedTopLevelRoute("playlist_detail/x") == LIBRARY`.
- [ ] **Step 2: Rewrite `LibraryViewModelTest` gagal** memakai `FakeTrackRepository`, `FakeMusicPlaylistRepository`, dan `PlayerController` asli (fake playback/repos, `backgroundScope`): refresh mengisi 3 list; refresh gagal sebagian memasang `LOAD_FAILED` tanpa menghapus list sukses; tab select; klik lagu Songs/Liked memutar dengan queue & index benar; Play all mematikan shuffle lalu memutar track pertama; Shuffle menyalakan shuffle lalu memutar track pertama; list kosong tidak memutar; delete track sukses membuang dari `tracks` & `likedSongs`, memanggil `deleteTrack`, dan memicu refresh; delete track gagal memasang error; remove liked memanggil `setLiked(id, false)` dan memperbarui kedua list; create playlist validasi judul kosong/sukses/gagal; delete playlist sukses/gagal; `onCreatedPlaylistHandled`; dismiss error/message.
- [ ] **Step 3: Implementasi `LibraryViewModel`, `SongsScreen`, update `LibraryScreen`/`PlaylistsScreen`/`LikedSongsScreen`, lalu `NavigationGraph.kt`; jalankan `LibraryViewModelTest` + `NavigationTest` hijau.**
- [ ] **Step 4: `:app:compileDebugKotlin` untuk memastikan semua composable baru terhubung. Commit lokal:**
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/presentation/library android/app/src/main/java/com/ytmusic/remote/presentation/common/NavigationGraph.kt android/app/src/test/java/com/ytmusic/remote/presentation/library/LibraryViewModelTest.kt android/app/src/test/java/com/ytmusic/remote/navigation/NavigationTest.kt
  git commit -m "feat(library): back library, playlists and new navigation with Supabase"
  ```

### Task 16: Playlist detail Supabase (tambah/hapus/urut/hapus playlist)

**Files:**
- Modify: `.../presentation/library/PlaylistDetailViewModel.kt` (rewrite)
- Modify: `.../presentation/library/PlaylistDetailScreen.kt` (rewrite komponen yang memakai `setVideoId`/remote, tambah sheet Add songs + hapus playlist)
- Modify test: `.../presentation/library/PlaylistDetailViewModelTest.kt` (rewrite)

**Interfaces:**
```kotlin
data class PlaylistDetailUiState(
    val playlistId: String = "",
    val title: String = "",
    val description: String? = null,
    val tracks: List<Track> = emptyList(),
    val availableTracks: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingAvailable: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val isDeleted: Boolean = false,
)

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    private val playlistRepository: MusicPlaylistRepository,
    private val trackRepository: TrackRepository,
    private val playerController: PlayerController,
) : ViewModel() {
    val uiState: StateFlow<PlaylistDetailUiState>
    fun load(playlistId: String)
    fun onTrackMoved(fromIndex: Int, toIndex: Int)
    fun onRemoveTrack(track: Track)
    fun onAddSongsOpen()
    fun onAddTrack(track: Track)
    fun onTrackClick(index: Int)
    fun onPlayAllClick()
    fun onShuffleClick()
    fun onDeletePlaylist()
    fun onErrorDismissed()
    fun onMessageDismissed()
}
```
Perilaku:
- `load(playlistId)`: simpan `loadedId = playlistId`, set `playlistId`, `isLoading = true, error = null`; launch: `playlistRepository.getPlaylists()` → cari playlist untuk `title`/`description` (bila tidak ada biarkan); `playlistRepository.getPlaylistTracks(playlistId)` → sukses set `tracks` dan `isLoading = false`; gagal (hanya bila `loadedId == playlistId`) set `isLoading = false, error = LOAD_FAILED`. Respons lama dari `loadedId` berbeda diabaikan.
- `onTrackMoved(fromIndex, toIndex)`: guard sama seperti sekarang (indices valid, `reorderJob?.isActive != true`, from == to return); reorder list secara optimistis; panggil `playlistRepository.reorderTracks(playlistId, reordered.map { it.videoId })` di `reorderJob`; sukses `error = null`; gagal rollback `tracks = current` dan `error = REORDER_FAILED` (bila masih playlist yang sama).
- `onRemoveTrack(track)`: panggil `playlistRepository.removeTrack(playlistId, track.videoId)` (tidak lagi memakai `setVideoId`); sukses filter dari `tracks`, `message = REMOVED_MESSAGE`, `error = null`; gagal `error = REMOVE_FAILED`.
- `onAddSongsOpen()`: `isLoadingAvailable = true, error = null`; launch `trackRepository.getTracks()`; sukses `availableTracks = tracks.filterNot { it.videoId in currentTrackIds }`, `isLoadingAvailable = false`; gagal `isLoadingAvailable = false, error = LOAD_AVAILABLE_FAILED`.
- `onAddTrack(track)`: panggil `playlistRepository.addTrack(playlistId, track.videoId)`; sukses append `track` ke `tracks` bila belum ada, buang dari `availableTracks`, `message = ADDED_MESSAGE`, `error = null`; gagal `error = ADD_FAILED`.
- Helper playback privat `playQueue(queue: List<Track>, index: Int, shuffle: Boolean? = null)` di `viewModelScope`: return bila queue kosong/index invalid; bila `shuffle != null` panggil `playerController.setShuffle(shuffle)`; panggil `playerController.playTrack(queue[index], queue, index)`; failure `error = it.message ?: PLAYBACK_FAILED`; sukses `error = null`.
- `onTrackClick(index)` → `playQueue(tracks, index)` (shuffle tetap); `onPlayAllClick` → `playQueue(tracks, 0, shuffle = false)`; `onShuffleClick` → `playQueue(tracks, 0, shuffle = true)`.
- `onDeletePlaylist()`: `playlistRepository.deletePlaylist(playlistId)`; sukses `isDeleted = true`, `error = null`; gagal `error = DELETE_FAILED`.
- Konstanta: `LOAD_FAILED = "Could not load this playlist."`, `LOAD_AVAILABLE_FAILED = "Could not load your library."`, `ADD_FAILED = "Could not add the track to this playlist."`, `REMOVE_FAILED = "Could not remove the track from this playlist."`, `REORDER_FAILED = "Could not reorder this playlist."`, `DELETE_FAILED = "Could not delete this playlist."`, `PLAYBACK_FAILED = "Could not play this song."`, `ADDED_MESSAGE = "Added to playlist"`, `REMOVED_MESSAGE = "Removed from playlist"`.
- Hapus semua import use case remote/`ConnectionMonitor`/`PlaybackCommand`/`PlaybackServiceLauncher`/`TrackMove`.

**UI `PlaylistDetailScreen`:**
- Signature tetap `PlaylistDetailScreen(playlistId: String, modifier: Modifier = Modifier, onBack: () -> Unit = {}, viewModel: PlaylistDetailViewModel = hiltViewModel())`.
- `LaunchedEffect(playlistId) { viewModel.load(playlistId) }`; `LaunchedEffect(state.isDeleted) { if (state.isDeleted) onBack() }`; snackbar `error`/`message` seperti sekarang.
- `TopAppBar`: tambah `IconButton` hapus (ikon `Icons.Default.Delete`, contentDescription `"Delete playlist"`) yang membuka `AlertDialog` konfirmasi (`"Delete playlist?"`, `"\"${state.title}\" and its track list will be removed."`, tombol Delete memanggil `viewModel.onDeletePlaylist()`).
- Hapus `OfflineBanner` dan komentar "rename/delete tidak tersedia".
- Header row: `Button` Play all, `OutlinedButton` Shuffle, `OutlinedButton` **Add songs** (ikon `Icons.Default.Add`) yang set `showAddSheet = true`, dan label jumlah track; empty state `"This playlist is empty. Tap Add songs to add from your library."`.
- `LazyColumn` key menjadi `track.videoId` (bukan `setVideoId`); `PlaylistTrackRow` tetap memakai drag handle; hapus pengecekan `setVideoId` di layar (VM yang menangani).
- `ModalBottomSheet` Add songs: saat dibuka panggil `viewModel.onAddSongsOpen()` via `LaunchedEffect(Unit) { viewModel.onAddSongsOpen() }` di dalam sheet; loading spinner bila `isLoadingAvailable && availableTracks.isEmpty()`; bila kosong tampilkan `"All songs in your library are already in this playlist."`; selain itu `LazyColumn` `itemsIndexed(availableTracks, key = { _, t -> t.videoId })` berisi judul/artis + tombol `Add` yang memanggil `viewModel.onAddTrack(track)`; `onDismissRequest = { showAddSheet = false }`. Sheet tetap terbuka setelah menambah agar bisa menambah beberapa lagu.

- [ ] **Step 1: Rewrite `PlaylistDetailViewModelTest` gagal** memakai `FakeMusicPlaylistRepository`, `FakeTrackRepository`, `PlayerController` asli (`backgroundScope`): load title/description + tracks dan urutan; load gagal; reorder sukses mengirim ordered ids sesuai urutan baru; reorder gagal rollback + error; remove memanggil `removeTrack(playlistId, videoId)` dan membuang baris; remove gagal; `onAddSongsOpen` memuat library minus track yang sudah ada; add track sukses append + hilangkan dari available + message; add gagal error; track click/play all/shuffle memanggil controller dengan queue benar (play all `shuffle=false`, shuffle `shuffle=true`); playlist kosong tidak memutar; `onDeletePlaylist` sukses set `isDeleted`, gagal error; dismiss error/message.
- [ ] **Step 2: Implementasi VM + screen; jalankan `PlaylistDetailViewModelTest` hijau.**
- [ ] **Step 3: Compile + commit lokal:**
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/presentation/library/PlaylistDetailViewModel.kt android/app/src/main/java/com/ytmusic/remote/presentation/library/PlaylistDetailScreen.kt android/app/src/test/java/com/ytmusic/remote/presentation/library/PlaylistDetailViewModelTest.kt
  git commit -m "feat(playlists): manage playlist tracks and deletion with Supabase"
  ```

---

### Task 17: Search library-only (Supabase `ilike`)

**Files:**
- Modify: `.../presentation/search/SearchViewModel.kt` (rewrite)
- Modify: `.../presentation/search/SearchScreen.kt` (rewrite bagian filter/history/radio/load-more)
- Modify test: `.../presentation/search/SearchViewModelTest.kt` (rewrite)

**Interfaces:**
```kotlin
data class SearchUiState(
    val query: String = "",
    val results: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val menuTrack: Track? = null,
    val playlists: List<Playlist> = emptyList(),
    val message: String? = null,
) {
    val showSuggestions: Boolean get() = query.isBlank()
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val trackRepository: TrackRepository,
    private val playlistRepository: MusicPlaylistRepository,
    private val playerController: PlayerController,
) : ViewModel() {
    val uiState: StateFlow<SearchUiState>
    fun onQueryChange(query: String)
    fun onSearchSubmit(query: String)
    fun onResultClick(track: Track)
    fun onResultLongClick(track: Track)
    fun onAddToPlaylistClick(playlistId: String)
    fun onMenuDismissed()
    fun onErrorDismissed()
    fun onMessageDismissed()
}
```
Perilaku:
- `onQueryChange(query)`: update `query`, `error = null`; batalkan `searchJob`; bila `query.trim()` kosong → `results = emptyList(), isLoading = false`, return; selain itu set `results = emptyList(), isLoading = true`; launch `delay(DEBOUNCE_MS)` lalu `runSearch(query.trim())`.
- `onSearchSubmit(query)`: update `query`, `error = null`; batalkan `searchJob`; launch langsung (tanpa delay) `runSearch(query.trim())`.
- `runSearch(query)`: kosong → `results = emptyList(), isLoading = false`; panggil `trackRepository.searchTracks(query)`; sukses → `results = tracks.distinctBy { it.videoId }`, `isLoading = false, error = null`; gagal → `isLoading = false, results = emptyList(), error = SEARCH_FAILED`. Karena job lama dibatalkan saat query berubah, hasil query lama tidak menimpa query baru.
- `onResultClick(track)`: `results = state.results`; `index = results.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 } ?: 0`; `queue = if (results.isEmpty()) listOf(track) else results`; launch `playerController.playTrack(track, queue, index)`; sukses `menuTrack = null, error = null`; gagal `menuTrack = null, error = it.message ?: PLAYBACK_FAILED`.
- `onResultLongClick(track)`: set `menuTrack = track, playlists = emptyList()`; launch `playlistRepository.getPlaylists()`; sukses isi `playlists`; gagal `error = it.message ?: PLAYLISTS_FAILED` (menu tetap terbuka).
- `onAddToPlaylistClick(playlistId)`: `track = menuTrack ?: return`; `title = playlists.firstOrNull { it.playlistId == playlistId }?.title`; launch `playlistRepository.addTrack(playlistId, track.videoId)`; sukses `menuTrack = null, message = if (title != null) "Added to $title" else "Added to playlist"`; gagal `menuTrack = null, error = ADD_FAILED`.
- `onMenuDismissed`/`onErrorDismissed`/`onMessageDismissed` reset field.
- Hapus `SearchFilter`, history, pagination, `hasMore`, `isLoadingMore`, `isOffline`, `ConnectionMonitor`, `PlaybackCommand`, `PlaybackServiceLauncher`, use case remote. Konstanta: `DEBOUNCE_MS = 300L`, `SEARCH_FAILED = "Could not search your library."`, `PLAYBACK_FAILED = "Could not play this song."`, `PLAYLISTS_FAILED = "Could not load your playlists."`, `ADD_FAILED = "Could not add the track to that playlist."`.

**UI `SearchScreen`:**
- Pertahankan `Scaffold` + snackbar error/message; field pencarian dengan placeholder `"Search your library"`; hapus deretan `FilterChip` dan import `SearchFilter`; tidak ada `horizontalScroll`/`rememberScrollState`.
- Hapus `LaunchedEffect(listState)` pagination; tidak ada `onLoadMore`/footer loading.
- Konten: `isLoading && results.isEmpty()` → spinner; `showSuggestions` → teks `"Search songs, artists or albums in your library."`; `results.isEmpty() && !isLoading` → `"No songs in your library match \"${query.trim()}\"."`; else `LazyColumn(itemsIndexed(results, key = { _, t -> t.videoId }))` dengan `SearchResultItem(onClick = onResultClick, onLongClick = onResultLongClick)`.
- `TrackActionsSheet`: hanya judul/artis, aksi `"Play now"`, dan daftar playlist `"Add to playlist"`; hapus aksi `"Start radio"` dan import ikon `Radio`; teks playlists kosong `"No playlists yet. Create one in Library first."`.
- Hapus import `OfflineBanner`, `History`, `PlayArrow`? (`PlayArrow` masih dipakai Play now), `snapshotFlow`, `distinctUntilChanged`, `rememberLazyListState`, `items`, `FilterChip`, `horizontalScroll`.

- [ ] **Step 1: Rewrite `SearchViewModelTest` gagal** dengan `FakeTrackRepository`, `FakeMusicPlaylistRepository`, `PlayerController` asli (`backgroundScope`): debounce 300 ms (advance 299 ms belum panggil repo, +1 ms memanggil); query berubah sebelum debounce hanya query terakhir yang dicari; query kosong membersihkan hasil tanpa memanggil repo; `onSearchSubmit` langsung mencari tanpa menunggu debounce; hasil dobel di-dedup by `videoId`; failure menampilkan `SEARCH_FAILED` dan hasil kosong; klik hasil memutar track dengan queue = hasil dan index benar; klik saat hasil kosong memutar track tunggal; kegagalan signed URL menampilkan error playback; long press memuat playlist; gagal memuat playlist menampilkan error sementara menu tetap; add to playlist sukses memanggil repo, menutup menu, dan message `"Added to <title>"`; add gagal menutup menu + `ADD_FAILED`; `onMenuDismissed`/`onErrorDismissed`/`onMessageDismissed`.
- [ ] **Step 2: Implementasi VM + screen; jalankan `SearchViewModelTest` hijau.**
- [ ] **Step 3: Compile + commit lokal:**
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/presentation/search android/app/src/test/java/com/ytmusic/remote/presentation/search/SearchViewModelTest.kt
  git commit -m "feat(search): search only the user's Supabase library"
  ```

### Task 18: Now Playing lokal (`PlayerController`)

**Files:**
- Modify: `.../presentation/nowplaying/NowPlayingViewModel.kt` (rewrite)
- Modify: `.../presentation/nowplaying/NowPlayingScreen.kt`
- Modify: `.../presentation/nowplaying/components/TrackMenu.kt` (hapus aksi radio)
- Create: `.../presentation/nowplaying/components/LikeButton.kt`
- Delete: `.../presentation/nowplaying/components/LikeDislikeButtons.kt`
- Modify test: `.../presentation/nowplaying/NowPlayingViewModelTest.kt` (rewrite)
- Modify fakes (bila perlu): `.../fake/FakePlaybackEngine.kt` (pastikan `stop`/`currentPositionMs`/`durationMs` dapat diatur)

**Interfaces:**
```kotlin
data class NowPlayingUiState(
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.NONE,
    val likeStatus: LikeStatus = LikeStatus.INDIFFERENT,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = 0,
    val error: String? = null,
) {
    val hasTrack: Boolean get() = track != null
    val progress: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

@HiltViewModel
class NowPlayingViewModel @Inject constructor(
    private val controller: PlayerController,
) : ViewModel() {
    val uiState: StateFlow<NowPlayingUiState>
    fun onPlayClick()
    fun onPauseClick()
    fun onNextClick()
    fun onPreviousClick()
    fun onSeek(positionMs: Long)
    fun onSeekFinished(positionMs: Long)
    fun onVolumeChange(volume: Float)
    fun onVolumeChangeFinished(volume: Float)
    fun onShuffleClick()
    fun onRepeatClick()
    fun onLikeClick()
    fun onMuteClick()
    fun onQueueTrackClick(index: Int)
    fun onErrorDismissed()
}
```
Perilaku `NowPlayingViewModel`:
- Field privat `scrubPosition = MutableStateFlow<Long?>(null)` dan `error = MutableStateFlow<String?>(null)`.
- `uiState = combine(controller.state, scrubPosition, error) { snapshot, scrub, errorMessage -> NowPlayingUiState(track = snapshot.track, isPlaying = snapshot.isPlaying, positionMs = (scrub ?: snapshot.positionMs).coerceAtLeast(0L), durationMs = snapshot.track?.durationMs?.coerceAtLeast(0L) ?: 0L, volume = snapshot.volume, muted = snapshot.muted, shuffle = snapshot.shuffle, repeatMode = snapshot.repeatMode, likeStatus = snapshot.likeStatus, queue = snapshot.queue, currentIndex = snapshot.currentIndex, error = errorMessage) }.stateIn(viewModelScope, SharingStarted.Eagerly, NowPlayingUiState())`.
- Ticker `PlayerController` (500 ms) memperbarui `controller.state`, sehingga `uiState` ikut segar tanpa override volume; `scrubPosition` hanya diisi selama drag dan dibersihkan di `onSeekFinished`.
- `onPlayClick`: launch; `controller.resume()`; sukses `error = null`; gagal `error = it.message ?: PLAYBACK_FAILED`.
- `onPauseClick`: launch; `controller.pause()`; `error = null`.
- `onNextClick`/`onPreviousClick`: launch `controller.next()`/`controller.previous()`; sukses `error = null`; gagal `error = it.message ?: PLAYBACK_FAILED`.
- `onSeek(positionMs)`: `scrubPosition.value = clampPosition(positionMs)` (tidak memanggil controller).
- `onSeekFinished(positionMs)`: `clamped = clampPosition(positionMs)`; `controller.seekTo(clamped)`; `scrubPosition.value = null`.
- `onVolumeChange(volume)` dan `onVolumeChangeFinished(volume)`: `controller.setVolume(volume.coerceIn(0f, 1f))`.
- `onShuffleClick`: `controller.setShuffle(!uiState.value.shuffle)`.
- `onRepeatClick`: `controller.cycleRepeat()`.
- `onLikeClick`: launch `controller.toggleLike()`; sukses `error = null`; gagal `error = it.message ?: LIKE_FAILED`.
- `onMuteClick`: `controller.toggleMute()`.
- `onQueueTrackClick(index)`: launch `controller.playAt(index)`; sukses `error = null`; gagal `error = it.message ?: PLAYBACK_FAILED`.
- `onErrorDismissed`: `error.value = null`.
- `clampPosition` sama seperti lama (`coerceAtLeast(0)`, lalu `coerceAtMost(durationMs)` bila `durationMs > 0`).
- Hapus `onDislikeClick`, `onRadioClick`, `isOffline`, `ConnectionMonitor`, `PlaybackCommand`, `ObservePlaybackStateUseCase`, `ObserveQueueUseCase`, `SendPlaybackCommandUseCase`, `ExoPlayerWrapper`, `PlaybackServiceLauncher`, `NOT_CONNECTED`. Konstanta: `PLAYBACK_FAILED = "Could not play this song."`, `LIKE_FAILED = "Could not update liked songs."`.

**UI:**
- `LikeButton.kt`: `@Composable fun LikeButton(likeStatus: LikeStatus, enabled: Boolean, onLikeClick: () -> Unit, modifier: Modifier = Modifier)` — satu `IconButton` thumbs-up (`Icons.Filled.ThumbUp` bila `LIKE`, `Icons.Outlined.ThumbUp` lainnya, tint primary saat liked, contentDescription `"Liked"`/`"Like"`). Hapus `LikeDislikeButtons.kt` (`Remove-Item` di PowerShell) dan import-nya di `NowPlayingScreen`.
- `TrackMenu.kt`: hapus parameter `onRadioClick` dan item `"Start radio"` + import `Radio`; sisakan item `"Queue"` dengan ikon `QueueMusic`. KDoc menjadi "Overflow menu: open the play queue."
- `NowPlayingScreen.kt`: hapus import `OfflineBanner` dan blok `if (state.isOffline) { OfflineBanner() }`; `TrackMenu(enabled = state.hasTrack, onQueueClick = { showQueue = true })`; teks artis kosong menjadi `"Pick a song from your library"`; ganti `LikeDislikeButtons(...)` menjadi `LikeButton(likeStatus = state.likeStatus, enabled = state.hasTrack, onLikeClick = viewModel::onLikeClick)`; sisanya (artwork, judul, seek, controls, volume, queue sheet, snackbar error) dipertahankan.
- `QueueSheet` tidak berubah; ia membaca `queue`, `currentIndex`, dan `onTrackClick(index)` → `viewModel.onQueueTrackClick(index)`.

- [ ] **Step 1: Rewrite `NowPlayingViewModelTest` gagal.** Pakai `MainDispatcherRule`, `PlayerController` asli dengan `FakeTrackRepository`/`FakeHistoryRepository`/`FakeAudioFocusHandle`/`FakePlaybackEngine`/`FakePlaybackServiceLauncher` dan `backgroundScope` (sebagai `scope` controller). **Gunakan `runCurrent()`/`advanceTimeBy(...)`, jangan `advanceUntilIdle()`** karena ticker 500 ms di `backgroundScope` tidak pernah idle. Kasus: state awal kosong; setelah `controller.playTrack(track, queue, 0)` uiState memantulkan track/queue/index/like; `onPlayClick`/`onPauseClick` memanggil controller (isPlaying toggle; resume tanpa track gagal → `PLAYBACK_FAILED`); `onNextClick`/`onPreviousClick` berpindah track (kegagalan signed URL → error); `onSeek(5000)` hanya mengubah tampilan `positionMs` tanpa memanggil `seek`, `onSeekFinished(5000)` memanggil controller (state positionMs = 5000, scrub hilang) dan clamp ke durasi; `onVolumeChange(0.4f)` mengubah volume controller; `onMuteClick` toggle muted; `onShuffleClick` toggle shuffle; `onRepeatClick` siklus NONE→ALL→ONE→NONE; `onLikeClick` memanggil `setLiked(id, true)` dan `likeStatus` menjadi LIKE, kegagalan repo → `LIKE_FAILED` dan state tetap; `onQueueTrackClick(1)` memutar track index 1; `onQueueTrackClick` invalid tidak crash; `onErrorDismissed`.
- [ ] **Step 2: Implementasi VM + komponen UI; jalankan `NowPlayingViewModelTest` hijau.**
- [ ] **Step 3: `:app:compileDebugKotlin` + commit lokal:**
  ```powershell
  Remove-Item android/app/src/main/java/com/ytmusic/remote/presentation/nowplaying/components/LikeDislikeButtons.kt
  git add -A android/app/src/main/java/com/ytmusic/remote/presentation/nowplaying android/app/src/test/java/com/ytmusic/remote/presentation/nowplaying/NowPlayingViewModelTest.kt android/app/src/test/java/com/ytmusic/remote/fake
  git commit -m "feat(nowplaying): drive Now Playing from local PlayerController"
  ```

---

### Task 19: Settings lokal (email, versi, logout)

**Files:**
- Modify: `.../presentation/settings/SettingsViewModel.kt` (rewrite)
- Modify: `.../presentation/settings/SettingsScreen.kt` (rewrite)
- Modify test: `.../presentation/settings/SettingsViewModelTest.kt` (rewrite)

**Interfaces:**
```kotlin
data class SettingsUiState(
    val email: String? = null,
    val appVersion: String = "",
    val isLoggingOut: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val playerController: PlayerController,
    appInfo: AppInfo,
) : ViewModel() {
    val uiState: StateFlow<SettingsUiState>
    fun onLogout()
    fun onErrorDismissed()
}
```
Perilaku:
- State awal: `email = (sessionManager.authState.value as? AuthState.SignedIn)?.email`, `appVersion = appInfo.versionName`.
- `init`: launch di `viewModelScope` mengumpulkan `sessionManager.authState`; setiap emisi `SignedIn` → `email = state.email`; `SignedOut`/`Loading` → `email = null`.
- `onLogout()`: bila `isLoggingOut` return; set `isLoggingOut = true, error = null`; launch: `playerController.stop()` (selalu menghentikan player lebih dulu), lalu `sessionManager.signOut()`; sukses → `isLoggingOut = false` (AppRoot otomatis berpindah ke `AuthScreen` saat `authState` menjadi `SignedOut`); gagal → `isLoggingOut = false, error = it.message ?: LOGOUT_FAILED`. Tidak ada callback navigasi/logout-handled di VM.
- `onErrorDismissed`: `error = null`.
- Konstanta: `LOGOUT_FAILED = "Could not log out."`.
- Hapus semua import/dependency `PreferencesManager`, `PairingSocket`, `ClearCacheUseCase`, `PlaybackServiceLauncher`, `ConnectionState`, `PairingPayloadParser`; hapus `onServerUrlChange`, `onSaveServerUrl`, `onClearCache`, `onLogoutHandled`, `onMessageDismissed`.

**UI `SettingsScreen`:**
- Signature baru: `SettingsScreen(modifier: Modifier = Modifier, viewModel: SettingsViewModel = hiltViewModel())` (hapus `onBack`/`onLoggedOut`).
- `Scaffold` + `SnackbarHost`; `TopAppBar` judul `"Settings"` tanpa tombol back; `LaunchedEffect(state.error)` → `showSnackbar(message = error, actionLabel = "Dismiss")` lalu `onErrorDismissed()`.
- Konten `Column` verticalScroll:
  - Section `"Account"`: `ListItem` headline `state.email ?: "Not signed in"`, supporting `"Signed in with Supabase"`, leading `Icons.Default.AccountCircle`.
  - `HorizontalDivider`; Section `"About"`: `ListItem` headline `"Sonara"`, supporting `"Version ${state.appVersion}"`, leading `Icons.Default.Info` (boleh pertahankan dialog lisensi lama bila tidak menambah dependency; bila dipertahankan, tidak boleh memakai string desktop).
  - `HorizontalDivider`; tombol logout penuh lebar (`Button` dengan `containerColor = MaterialTheme.colorScheme.error`, `enabled = !state.isLoggingOut`, onClick `viewModel::onLogout`), teks `"Logging out…"` saat proses atau `"Log out"`, leading ikon `Icons.Default.Logout`.
- Hapus `OfflineBanner`, indikator koneksi, field server URL, Room ID, Clear cache, dan semua string terkait desktop/pairing.

- [ ] **Step 1: Rewrite `SettingsViewModelTest` gagal** memakai `FakeSessionManager` + `PlayerController` asli (fake playback/repos, `backgroundScope`; `runCurrent()`/`advanceTimeBy()`, jangan `advanceUntilIdle()`): state awal menampilkan email SignedIn + versi app; `authState` berubah ke SignedOut mengosongkan email; `onLogout` sukses memanggil `sessionManager.signOut()`, menghentikan player (`controller.state.value.track == null`, fake engine `stop` terpanggil), dan `isLoggingOut` kembali false; `onLogout` gagal (signOut failure) memanggil stop tetap, mengisi `error` dengan pesan exception (fallback `LOGOUT_FAILED`), dan `isLoggingOut` false; panggilan `onLogout` kedua saat in-flight diabaikan (gate `CompletableDeferred` di fake); `onErrorDismissed`.
- [ ] **Step 2: Implementasi VM + screen; jalankan `SettingsViewModelTest` hijau.**
- [ ] **Step 3: `:app:compileDebugKotlin` + commit lokal:**
  ```powershell
  git add android/app/src/main/java/com/ytmusic/remote/presentation/settings android/app/src/test/java/com/ytmusic/remote/presentation/settings/SettingsViewModelTest.kt
  git commit -m "feat(settings): show account info and log out of Supabase"
  ```

---

### Task 20: Manifest cleanup, audit runtime lama, verifikasi penuh

**Files:**
- Modify: `android/app/src/main/AndroidManifest.xml`
- Modify (bila audit menemukan sisa): file presentation/playback yang masih mengimpor API runtime lama
- Modify: `project/docs/superpowers/plans/2026-12-18-supabase-music-player.md` (centang step bila perlu; opsional)

**Perubahan manifest:**
- Hapus `<uses-permission android:name="android.permission.CAMERA" />`.
- Hapus blok `<uses-feature android:name="android.hardware.camera" ... />`.
- Hapus atribut `android:usesCleartextTraffic="true"` beserta komentar alasannya (Supabase memakai HTTPS; cleartext tidak lagi dibutuhkan).
- Pertahankan: `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `application` (tetap `android:name=".YTMusicApplication"`, `allowBackup="false"`), `MainActivity`, `PlaybackService` (`foregroundServiceType="mediaPlayback"`).

**Audit (jalankan dari `project\android`):**
```powershell
# Tidak boleh ada pemakaian API remote/pairing di UI baru, navigasi, PlayerController, service/session/notification
Select-String -Path app\src\main\java\com\ytmusic\remote\presentation\**\*.kt -Pattern "ConnectionMonitor|PlaybackCommand|PairingSocket|OfflineBanner|PlaybackServiceLauncher" -List
Select-String -Path app\src\main\java\com\ytmusic\remote\presentation\auth\*.kt, app\src\main\java\com\ytmusic\remote\presentation\common\AppRoot.kt, app\src\main\java\com\ytmusic\remote\presentation\common\NavigationGraph.kt, app\src\main\java\com\ytmusic\remote\presentation\library\*.kt, app\src\main\java\com\ytmusic\remote\presentation\search\*.kt, app\src\main\java\com\ytmusic\remote\presentation\nowplaying\*.kt, app\src\main\java\com\ytmusic\remote\presentation\settings\*.kt, app\src\main\java\com\ytmusic\remote\presentation\upload\*.kt, app\src\main\java\com\ytmusic\remote\presentation\history\*.kt, app\src\main\java\com\ytmusic\remote\playback\PlayerController.kt, app\src\main\java\com\ytmusic\remote\playback\PlaybackService.kt, app\src\main\java\com\ytmusic\remote\playback\MediaSessionManager.kt -Pattern "ConnectionMonitor|PlaybackCommand|PairingSocket|PairingScreen|YTMusicApi|SearchFilter|PlayRadio|Start radio|desktop"
Select-String -Path app\src\main\java\com\ytmusic\remote\playback\PlaybackService.kt -Pattern "PlaybackTransport|GetStreamUrlUseCase|syncLocalPlayback"
# Rahasia: pastikan tidak ada service_role key dan local.properties tidak terlacak
Select-String -Path app\src\main\java\**\*.kt, app\build.gradle.kts, gradle\libs.versions.toml -Pattern "service_role" -SimpleMatch
git status --short
git check-ignore -v android/local.properties
```
Yang diharapkan: perintah UI baru/PlayerController/service tidak mengembalikan match (kode remote lama seperti `PairingScreen`, `YTMusicApi`, use case remote, repository lama boleh tetap ada dan terkompilasi sebagai referensi, tetapi tidak direferensikan dari alur runtime baru); `service_role` tidak ditemukan di source/build script; `android/local.properties` ter-ignore; `.gitignore` sudah mengabaikan `local.properties`. Bila `Select-String` pada `presentation\**\*.kt` masih menemukan `OfflineBanner`/`PlaybackServiceLauncher` di layar lama yang tidak terpakai (mis. `PairingScreen.kt`), pastikan itu bukan bagian dari file yang di-rewrite Task 13–19 dan tidak di-import dari file baru; catat hasil audit di ringkasan commit.

- [ ] **Step 1: Edit manifest + jalankan audit; perbaiki sisa import yang terbawa di file yang di-rewrite.**
- [ ] **Step 2: Verifikasi penuh (satu perintah):**
  ```powershell
  cd project\android
  $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
  .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain
  ```
  Harapkan: semua unit test hijau (termasuk suite baru `SupabaseConfigTest`, `SupabaseSessionManagerTest`, `SupabaseClientProviderTest`, `SupabaseMappersTest`, `SupabaseTrackRepositoryTest`, `SupabaseMusicPlaylistRepositoryTest`, `SupabaseHistoryRepositoryTest`, `MediaFileReaderTest`, `UploadViewModelTest`, `ExoPlayerWrapperTest`, `PlayerControllerCoreTest`, `PlayerControllerQueueTest`, `MediaSessionManagerTest`, `NotificationManagerTest`, `AuthViewModelTest`, `HistoryViewModelTest`, `LibraryViewModelTest`, `PlaylistDetailViewModelTest`, `SearchViewModelTest`, `NowPlayingViewModelTest`, `SettingsViewModelTest`, `NavigationTest`) dan APK debug ter-build di `project\android\app\build\outputs\apk\debug\app-debug.apk`.
- [ ] **Step 3: Catat bila ada test lama yang sengaja dihapus/diganti; commit lokal:**
  ```powershell
  git add android/app/src/main/AndroidManifest.xml
  git commit -m "chore(android): drop desktop pairing permissions and cleartext flag"
  ```
- [ ] **Step 4: Setelah user membuat project Supabase dan mengisi `SUPABASE_URL`/`SUPABASE_ANON_KEY` di `project/android/local.properties`, rebuild dengan perintah Step 2 lalu lakukan uji manual sesuai `project/supabase/README.md`: daftar/login → upload MP3 → putar → like → playlist → history → logout.**

---

## Self-Review

**1. Spec coverage**

| Spec / keputusan | Task |
|---|---|
| SQL migrasi (tabel, trigger profil, index, RLS, bucket `audio`/`covers` + policy, MIME audio) | Task 1 |
| Panduan setup Supabase + Confirm email off + local.properties | Task 1, Task 2 |
| Version catalog: supabase-kt 3.5.0, Ktor 3.4.2, serialization plugin 2.3.20, desugaring 2.1.5, BuildConfig | Task 2 |
| Hanya anon key, tanpa service_role, lazy client aman saat kredensial kosong | Task 2, Task 4, Task 20 (audit) |
| Auth email+password, sesi persist, validasi, logout menghentikan player | Task 3, Task 4, Task 13, Task 19 |
| Login/Register UI + auth gating (`AppRoot`), tanpa deep link | Task 13 |
| `profiles` otomatis via trigger | Task 1 |
| Track model + repository: list/search/upload/delete/signed URL/liked, compensating delete, batas 50 MB, cover opsional | Task 3, Task 5, Task 6 |
| Playlists: CRUD, tambah/hapus lagu, urutan `position`, count `trackCount` | Task 1, Task 5, Task 7, Task 15, Task 16 |
| Liked Songs dari `liked_songs` | Task 1, Task 6, Task 15 |
| History: insert tiap mulai putar tanpa dedup, 100 terbaru, tap untuk memutar | Task 1, Task 7, Task 10–11, Task 14 |
| Upload: SAF MP3, metadata judul/artis/album/cover, durasi `MediaMetadataRetriever` | Task 8, Task 9 |
| Playback lokal: signed URL → ExoPlayer, queue, shuffle, repeat, volume/mute, seek, audio focus, ticker posisi, ended | Task 10, Task 11 |
| Foreground service + notifikasi + MediaSession menggerakkan player lokal | Task 12 |
| Library UI: daftar lagu + Upload, tab Liked/Playlists, hapus lagu dengan konfirmasi, hapus playlist | Task 15 |
| Navigasi baru (Library start, 5 tab + Upload/PlaylistDetail, tanpa pairing) | Task 15 |
| Playlist detail: tambah lagu dari library, hapus, reorder, play/shuffle/delete | Task 16 |
| Search library-only via `ilike`, debounce, tanpa YouTube/radio/history server | Task 17 |
| Now Playing lokal: UI lama tanpa dislike/radio/offline, like/mute/shuffle/repeat/seek/queue | Task 18 |
| Settings: email, versi, logout | Task 19 |
| Manifest bersih (tanpa CAMERA/cleartext), audit kode remote tak terpakai di runtime, build + test penuh | Task 20 |
| Git lokal tanpa remote; server/extension/web-app tidak disentuh | Global Constraints, semua commit |

**2. Placeholder & konsistensi yang diperbaiki saat review**

- Tidak ada `TODO`/`TBD` tersisa; semua keputusan yang tadinya bercabang sudah ditetapkan: `signOut()` selalu mengubah state lokal ke `SignedOut` sambil mengembalikan hasil gateway; `SupabaseAuthGateway.signOut()` saat client belum dikonfigurasi → `Result.success(Unit)`; `PlaylistDetailViewModel.playQueue(queue, index, shuffle: Boolean? = null)` memanggil `setShuffle` hanya bila non-null.
- Nama API dipakai konsisten lintas task: `SessionManager`, `TrackRepository`, `MusicPlaylistRepository`, `HistoryRepository`, `PlayerController` (state `PlaybackSnapshot`), `UploadScreen(onBack)`, `HistoryEntry(track, playedAt)`, `SupabaseBuckets.AUDIO/COVERS`, `AppNavigation.playlistDetailRoute/playlistIdFromRoute`.
- **Fake interface yang belum eksplisit dibuat:** tambahkan `FakeMusicPlaylistRepository.kt` di Task 15 (dipakai Task 15, 16, 17) dengan method hasil configurable, pencatat panggilan, dan gate `CompletableDeferred` opsional; `FakeHistoryRepository.kt` (Task 10) ditambah gate deferred di Task 14; `FakeSessionManager.kt` (Task 6) dilengkapi di Task 13.
- **Peringatan ticker di test:** `PlayerController` menjalankan loop 500 ms di `scope`. Test yang memakai `PlayerController` asli dengan `backgroundScope` wajib memakai `runCurrent()`/`advanceTimeBy(...)`; jangan `advanceUntilIdle()` (scheduler virtual tidak akan pernah idle). Test tanpa `PlayerController` (mis. `UploadViewModelTest`, `Supabase*Test`) tetap boleh memakai `advanceUntilIdle()`.
- **UI transisi antar-task:** setelah Task 13 `AppRoot` merender `AppNavHost()` lama; setelah Task 15 `AppNavHost` memanggil `NowPlayingScreen()`, `SearchScreen()`, `SettingsScreen()` yang masih versi lama (masih terkompilasi karena signature dipertahankan/diberi default); Task 18–19 mengganti isinya. Build tetap hijau di setiap task; jangan menjalankan uji manual sebelum Task 20.
- **LikeStatus:** `LikeStatus.DISLIKE` tidak lagi dipakai UI/runtime baru (tidak ada dislike di `liked_songs`); enum dibiarkan agar model remote lama tetap terkompilasi.
- **Cover URL** diambil repository sebagai signed URL 1 jam dan dipetakan ke `Track.thumbnailUrl`; layar me-refresh data saat resume sehingga URL kedaluwarsa diperbarui.
- **Durasi di Now Playing** berasal dari `Track.durationMs` (metadata upload). Bila metadata tidak terbaca (0), seek slider tetap 0 dan playback tetap berjalan; `PlayerController` memakai `durationMs` engine untuk clamp di `seekTo`/ticker.

**3. Review Focus — pemilik test**

| Failure mode | Task pemilik test |
|---|---|
| RLS/Storage policy salah atau bocor lintas user | Task 1 (SQL) + verifikasi manual Task 20 Step 4 |
| Sesi Supabase bocor / crash tanpa kredensial / `service_role` masuk APK | Task 2, Task 3, Task 4, Task 20 |
| Upload/delete gagal sebagian meninggalkan objek atau baris yatim | Task 6 |
| Race `playTrack` ganda / signed URL basi / history ganda / loop stop service | Task 10, Task 11, Task 12 |
| UI baru masih memakai state remote (offline banner, PlaybackCommand, radio, pairing) | Task 13–18 + audit Task 20 |

---

## Execution Handoff

Rencana selesai dan siap dieksekusi. Dua pilihan:

1. **Subagent-Driven (direkomendasikan)** — saya dispatch subagent baru per task, review hasil antar-task, lalu lanjut ke task berikutnya. Cocok karena 20 task terpisah dengan commit lokal dan test per task.
2. **Inline Execution** — saya kerjakan semua task berurutan di sesi ini dengan checkpoint setelah tiap commit.

Silakan review rencana di `project/docs/superpowers/plans/2026-12-18-supabase-music-player.md` lalu pilih metode eksekusi. Saya belum menulis kode implementasi apa pun sebelum Anda setuju.

