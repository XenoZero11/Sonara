# Shared Catalog Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Semua user login melihat dan memutar lagu dari semua akun di Supabase (katalog bersama ala streaming), dengan file SQL untuk melonggarkan RLS yang dijalankan user di dashboard.

**Architecture:** Aplikasi berhenti memfilter `tracks` dengan `user_id` (list & search memakai seluruh tabel), `Track` membawa `ownerId` untuk membatasi tombol Delete, dan satu file migrasi SQL baru membuka SELECT `tracks` + signed URL storage untuk semua user authenticated serta melonggarkan policy `liked_songs`/`play_history`/`playlist_tracks`.

**Tech Stack:** Flutter/Dart (Riverpod, go_router, supabase_flutter), Supabase Postgres RLS, flutter_test.

**Spec:** `docs/superpowers/specs/2026-12-22-shared-catalog-design.md`

## Global Constraints

- Bahasa Indonesia untuk pesan/komentar yang menghadap user.
- Tanpa dependency baru; tanpa codegen.
- `flutter analyze` harus `No issues found!`; `flutter test` semua hijau.
- `flutter/config/supabase.json` gitignored — jangan pernah di-commit atau dicetak isinya.
- Jangan ubah skema tabel/bucket; RLS hanya lewat file SQL baru yang dijalankan user sendiri.
- TDD: tulis test gagal → implementasi minimal → test hijau → commit.
- Path relatif terhadap `project/flutter/` kecuali disebut lain.

## Review Focus

1. Lagu milik user lain (audio di folder `user-lain/…`) harus tetap bisa diputar: `getSignedAudioUrls` batch lalu fallback per-track saat sebagian gagal.
2. Track dengan `ownerId` null (data lama/test) atau `currentUserId` null tidak boleh menampilkan tombol Delete.
3. Liked id yang menunjuk track terhapus tidak boleh crash — dilewati, urutan `liked_at` dipertahankan.
4. Search query kosong/whitespace tidak memanggil remote.
5. Repo tanpa user login tetap melempar `ValidationException('Not signed in')` tanpa menyentuh remote/storage.

---

### Task 1: `Track.ownerId`, `currentUserIdProvider`, dan tombol Delete hanya untuk pemilik

**Files:**
- Modify: `lib/features/library/domain/track.dart`
- Modify: `lib/features/auth/presentation/auth_providers.dart`
- Modify: `lib/features/library/presentation/songs_tab.dart`
- Modify: `lib/features/library/presentation/library_screen.dart`
- Test: `test/features/library/library_screen_test.dart`

**Interfaces:**
- Consumes: `AuthSignedIn` dari `lib/features/auth/domain/auth_models.dart`, `sessionControllerProvider` di `auth_providers.dart`.
- Produces:
  - `Track({..., this.ownerId})` dengan `final String? ownerId;` dan `copyWith({..., Object? ownerId = _unset})`.
  - `final currentUserIdProvider = Provider<String?>((ref) { ... state is AuthSignedIn ? state.session.userId : null; });` di `auth_providers.dart`.
  - `SongsTab({super.key, required this.tracks, required this.onDelete, required this.currentUserId})`; `final String? currentUserId;`
  - `LibraryScreen` membaca `ref.watch(currentUserIdProvider)` dan meneruskan ke `SongsTab`.

- [ ] **Step 1: Update the widget-test helper and add the failing test**

Di `test/features/library/library_screen_test.dart`:
- Tambah import: `import 'package:sonara/features/auth/presentation/auth_providers.dart';`
- Ubah helper `track(...)` agar menerima `String? ownerId`:

```dart
Track track(
  String id, {
  int durationMs = 100000,
  bool isLiked = false,
  String? thumbnailUrl,
  String? ownerId,
}) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: durationMs,
    thumbnailUrl: thumbnailUrl,
    isLiked: isLiked,
    ownerId: ownerId,
  );
}
```

- Di `pumpLibrary` dan `pumpLibraryRouter`, tambahkan override `currentUserIdProvider.overrideWithValue(currentUserId)` dengan parameter `String? currentUserId = 'me'` pada `pumpLibrary(..., {String? currentUserId = 'me'})` dan `pumpLibraryRouter(..., {String? currentUserId = 'me'})`.
- Di semua test delete yang sudah ada (sekitar baris 169-223), beri `track('a', ownerId: 'me')`, `track('b', ownerId: 'me')` agar tombol Delete tetap muncul (currentUserId default `'me'`).
- Tambah test baru:

```dart
testWidgets('hides delete button for songs owned by other users', (
  tester,
) async {
  trackRepo
    ..tracks = [
      track('mine', ownerId: 'me'),
      track('other', ownerId: 'someone-else'),
    ]
    ..liked = [];
  await pumpLibrary(tester);

  expect(find.text('Track mine'), findsOneWidget);
  expect(find.text('Track other'), findsOneWidget);
  expect(find.byTooltip('Delete song'), findsOneWidget);

  await tester.tap(find.byTooltip('Delete song'));
  await tester.pumpAndSettle();
  await tester.tap(find.byKey(const Key('confirm-dialog-confirm')));
  await tester.pumpAndSettle();
  expect(trackRepo.deletedTracks.single.videoId, 'mine');
  expect(find.text('Track other'), findsOneWidget);
});

testWidgets('hides delete buttons when current user is unknown', (
  tester,
) async {
  trackRepo
    ..tracks = [track('a', ownerId: 'me')]
    ..liked = [];
  await pumpLibrary(tester, currentUserId: null);

  expect(find.byTooltip('Delete song'), findsNothing);
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `flutter test test/features/library/library_screen_test.dart`
Expected: FAIL (compile error: `ownerId` / `currentUserId` belum ada, atau tooltip delete ditemukan 2).

- [ ] **Step 3: Implement**

`lib/features/library/domain/track.dart`: tambah parameter `this.ownerId`, field `final String? ownerId;`, dan di `copyWith`:

```dart
Object? ownerId = _unset,
...
ownerId: identical(ownerId, _unset) ? this.ownerId : ownerId as String?,
```

`lib/features/auth/presentation/auth_providers.dart`: tambah di bawah `sessionControllerProvider`:

```dart
/// User id yang sedang login, atau null saat belum/sedang keluar.
final currentUserIdProvider = Provider<String?>((ref) {
  final state = ref.watch(sessionControllerProvider);
  return state is AuthSignedIn ? state.session.userId : null;
});
```

`lib/features/library/presentation/songs_tab.dart`: tambah `required this.currentUserId` (`final String? currentUserId;`). Di `trailing` Row, bungkus `IconButton` dengan syarat:

```dart
if (currentUserId != null && track.ownerId == currentUserId)
  IconButton(
    tooltip: 'Delete song',
    icon: const Icon(Icons.delete_outline),
    onPressed: () => onDelete(track),
  ),
```

`lib/features/library/presentation/library_screen.dart`: tambah import `../../../core/...` tidak perlu; tambah import `../../auth/presentation/auth_providers.dart`; di `_buildBody` teruskan `currentUserId: ...`. Ambil di `build`: `final currentUserId = ref.watch(currentUserIdProvider);` dan ubah `_buildBody(library, library.value, currentUserId)`.

- [ ] **Step 4: Run test to verify it passes**

Run: `flutter test test/features/library/library_screen_test.dart`
Expected: PASS semua.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib/features/library/domain/track.dart flutter/lib/features/auth/presentation/auth_providers.dart flutter/lib/features/library/presentation/songs_tab.dart flutter/lib/features/library/presentation/library_screen.dart flutter/test/features/library/library_screen_test.dart
git commit -m "feat: only show delete button for songs owned by the current user"
```

---

### Task 2: Katalog bersama di query repository & remote data source

**Files:**
- Modify: `lib/core/supabase/gateways.dart`
- Modify: `lib/core/supabase/supabase_gateways.dart`
- Modify: `lib/features/library/data/supabase_track_repository.dart`
- Test: `test/features/library/supabase_track_repository_test.dart`

**Interfaces:**
- Consumes: `TrackRow` (`lib/core/supabase/rows.dart`), `Track` dengan `ownerId` (Task 1).
- Produces:
  - `TrackRemoteDataSource.listTracks()` (tanpa parameter) dan `TrackRemoteDataSource.searchTracks(String pattern)`.
  - `SupabaseTrackRemoteDataSource` mengembalikan semua baris `tracks` (tanpa `.eq('user_id', ...)`), search dengan `.or(buildSearchFilter(pattern))`.
  - `SupabaseTrackRepository.getTracks()` / `searchTracks()` / `getLikedTracks()` memakai katalog bersama; `_toTrack` mengisi `ownerId: row.userId`.

- [ ] **Step 1: Update fake & tests first (failing)**

Di `test/features/library/supabase_track_repository_test.dart`:
- `FakeTrackRemoteDataSource`:
  - `Future<List<TrackRow>> listTracks()` (hapus `String userId`)
  - `Future<List<TrackRow>> searchTracks(String pattern)` dan ganti `searchCalls` menjadi `final List<String> searchPatterns = [];` (tambahkan pattern).
- `row(...)` helper tambah parameter `String userId = 'user-1'` dan teruskan ke `TrackRow(userId: userId, ...)`.
- Ubah ekspektasi search:
  - `expect(remote.searchPatterns.single, r'%50\%\_off\\x%');`
  - `expect(remote.searchPatterns.single, '%song%');`
- Tambah test:

```dart
test('getTracks includes songs from other users and maps ownerId', () async {
  remote.tracks = [
    row(id: 'a', userId: 'user-1'),
    row(id: 'b', userId: 'user-2'),
  ];
  final tracks = await repo.getTracks();
  expect(tracks.map((t) => t.videoId), ['a', 'b']);
  expect(tracks.map((t) => t.ownerId), ['user-1', 'user-2']);
});

test('getLikedTracks resolves liked songs from other owners', () async {
  remote.likedIds = ['b'];
  remote.tracks = [
    row(id: 'a', userId: 'user-1'),
    row(id: 'b', userId: 'user-2'),
  ];
  final tracks = await repo.getLikedTracks();
  expect(tracks.single.videoId, 'b');
  expect(tracks.single.ownerId, 'user-2');
  expect(tracks.single.isLiked, isTrue);
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `flutter test test/features/library/supabase_track_repository_test.dart`
Expected: FAIL (signature mismatch / `ownerId` tidak ada).

- [ ] **Step 3: Implement**

`lib/core/supabase/gateways.dart`: ubah abstraksi menjadi:

```dart
Future<List<TrackRow>> listTracks();
Future<List<TrackRow>> searchTracks(String pattern);
```

`lib/core/supabase/supabase_gateways.dart`: hapus `.eq('user_id', userId)` pada `listTracks` dan `searchTracks`; ganti parameter `String userId` menjadi `String pattern` pada `searchTracks`.

`lib/features/library/data/supabase_track_repository.dart`:
- `getTracks()`: `final rows = await remote.listTracks();` (tetap `_requireUserId()` untuk liked ids).
- `searchTracks(query)`: `final rows = await remote.searchTracks(pattern);`.
- `getLikedTracks()`: `final rows = await remote.listTracks();`.
- `_toTrack`: tambah `ownerId: row.userId,`.
- Di `uploadTrack` saat membuat `Track` hasil upload: tambah `ownerId: userId,`.
- `getSignedAudioUrl(s)` tetap memanggil `_requireUserId()`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `flutter test test/features/library/supabase_track_repository_test.dart`
Expected: PASS semua.

- [ ] **Step 5: Run whole suite + analyze**

Run: `flutter analyze && flutter test`
Expected: `No issues found!` dan semua test lulus.

- [ ] **Step 6: Commit**

```bash
git add flutter/lib/core/supabase/gateways.dart flutter/lib/core/supabase/supabase_gateways.dart flutter/lib/features/library/data/supabase_track_repository.dart flutter/test/features/library/supabase_track_repository_test.dart
git commit -m "feat: load shared song catalog from all users in library and search"
```

---

### Task 3: SQL migrasi RLS katalog bersama + dokumentasi

**Files:**
- Create: `supabase/migrations/0002_shared_catalog.sql`
- Modify: `supabase/README.md`

**Interfaces:**
- Consumes: nama policy dari `supabase/migrations/0001_init.sql` (`tracks_select_own`, `liked_songs_all_own`, `play_history_insert_own`, `playlist_tracks_all_own`, `storage_audio_covers_select_own`).
- Produces: policy baru `tracks_select_authenticated`, `liked_songs_all_authenticated`, `play_history_insert_authenticated`, `playlist_tracks_all_playlist_owner`, `storage_audio_covers_select_authenticated`.

- [ ] **Step 1: Write `supabase/migrations/0002_shared_catalog.sql`**

```sql
-- 0002_shared_catalog.sql
-- Katalog bersama: semua user yang login bisa melihat & memutar lagu semua akun.
-- Jalankan manual di Supabase Dashboard -> SQL Editor (butuh akses admin project).
-- Upload/update/delete track dan file storage tetap hanya untuk pemiliknya.

begin;

drop policy if exists "tracks_select_own" on public.tracks;
drop policy if exists "tracks_select_authenticated" on public.tracks;
create policy "tracks_select_authenticated" on public.tracks
  for select using (auth.role() = 'authenticated');

drop policy if exists "liked_songs_all_own" on public.liked_songs;
drop policy if exists "liked_songs_all_authenticated" on public.liked_songs;
create policy "liked_songs_all_authenticated" on public.liked_songs
  for all
  using (user_id = auth.uid())
  with check (user_id = auth.uid());

drop policy if exists "play_history_insert_own" on public.play_history;
drop policy if exists "play_history_insert_authenticated" on public.play_history;
create policy "play_history_insert_authenticated" on public.play_history
  for insert with check (user_id = auth.uid());

drop policy if exists "playlist_tracks_all_own" on public.playlist_tracks;
drop policy if exists "playlist_tracks_all_playlist_owner" on public.playlist_tracks;
create policy "playlist_tracks_all_playlist_owner" on public.playlist_tracks
  for all
  using (
    exists (select 1 from public.playlists p
            where p.id = playlist_id and p.user_id = auth.uid())
  )
  with check (
    exists (select 1 from public.playlists p
            where p.id = playlist_id and p.user_id = auth.uid())
  );

drop policy if exists "storage_audio_covers_select_own" on storage.objects;
drop policy if exists "storage_audio_covers_select_authenticated" on storage.objects;
create policy "storage_audio_covers_select_authenticated" on storage.objects
  for select using (
    bucket_id in ('audio', 'covers')
    and auth.role() = 'authenticated'
  );

commit;
```

- [ ] **Step 2: Tambahkan catatan singkat di `supabase/README.md`**

Tambahkan bagian setelah langkah migrasi:

```markdown
## Migrasi 0002 — katalog bersama

`migrations/0002_shared_catalog.sql` membuat semua user yang login bisa melihat dan
memutar lagu semua akun (Library & Search jadi katalog bersama). Upload/hapus lagu
tetap hanya untuk pemiliknya. Jalankan file ini sekali lewat Supabase Dashboard →
SQL Editor setelah `0001_init.sql`.
```

- [ ] **Step 3: Commit**

```bash
git add supabase/migrations/0002_shared_catalog.sql supabase/README.md
git commit -m "feat: add shared-catalog RLS migration for cross-account playback"
```

---

### Task 4: Verifikasi akhir & build APK

**Files:**
- None (verifikasi); commit spec & plan jika belum.

**Interfaces:**
- Consumes: semua hasil Task 1-3.

- [ ] **Step 1: Run analyze + full tests**

Run: `flutter analyze && flutter test`
Expected: `No issues found!`, seluruh test hijau.

- [ ] **Step 2: Build APK debug** (butuh `flutter/config/supabase.json` lokal)

Run: `flutter build apk --debug --dart-define-from-file=config/supabase.json`
Expected: `Built build\app\outputs\flutter-apk\app-debug.apk`.

- [ ] **Step 3: Install & uji di emulator**

```powershell
$adb = "C:\Users\davai\AppData\Local\Android\Sdk\platform-tools\adb.exe"
& $adb install -r flutter\build\app\outputs\flutter-apk\app-debug.apk
```

Setelah user menjalankan SQL `0002_shared_catalog.sql` di dashboard: buka app →
Login akun mana pun → tab Songs menampilkan lagu akun lain, bisa diputar; tombol
Delete hanya ada di lagu milik sendiri.

- [ ] **Step 4: Commit dokumen + perubahan tersisa (bila ada)**

```bash
git add docs/superpowers/specs/2026-12-22-shared-catalog-design.md docs/superpowers/plans/2026-12-22-shared-catalog.md
git commit -m "docs: shared catalog design and implementation plan"
```
