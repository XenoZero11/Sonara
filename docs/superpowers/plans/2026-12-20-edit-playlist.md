# Edit Playlist Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Menambahkan fitur edit judul dan deskripsi playlist yang tersimpan di Supabase, sehingga item Update pada checklist Project AAS terpenuhi lewat form.

**Architecture:** Tambah satu operasi update di lapisan data (`PlaylistRemoteDataSource` + `PlaylistRepository`), satu method di `PlaylistDetailController`, lalu tombol Edit + dialog form di `PlaylistDetailScreen`. Hanya memakai kolom `playlists.name`, `description`, `updated_at` dan RLS yang sudah ada.

**Tech Stack:** Flutter 3.50 / Dart 3.14, Riverpod manual, go_router, Supabase Flutter, `flutter_test`.

**Spec:** `docs/superpowers/specs/2026-12-20-edit-playlist-design.md`

## Global Constraints

- Flutter 3.50 / Dart 3.14, Riverpod manual + go_router, tanpa dependency baru dan tanpa codegen.
- `flutter analyze` 0 issue, seluruh `flutter test` hijau (277 test lama + test baru), dikerjakan TDD (RED → GREEN).
- Skema, RLS, dan bucket Supabase tidak boleh diubah; hanya publishable/anon key yang boleh masuk aplikasi.
- `flutter/config/supabase.json` tetap gitignored dan tidak pernah dicetak atau di-commit.
- Jangan menyentuh `D:\Agent\OpenCode\youtube remote` dan jangan push ke `XenoZero11/ytmusic-remote`.
- Jalankan perintah `flutter` dari `project/flutter/`; jalankan perintah `git` dari `project/`.

## Review Focus

- Judul hanya spasi/baris baru hasil paste → ditolak dengan `Title is required.` di dialog dan `ValidationException('Playlist name is required')` di repository tanpa menulis ke remote.
- Mengosongkan deskripsi → remote menerima `description: null` dan teks deskripsi hilang dari header setelah simpan.
- Gagal jaringan/server saat simpan → dialog tetap terbuka, input tidak hilang, pesan `Could not update this playlist.` tampil di dialog.
- Tap Save saat request masih berjalan → tombol Save disabled dan hanya satu panggilan `updatePlaylist` yang terjadi.
- Playlist belum termuat (`getPlaylists` gagal) → tombol Edit tidak tampil.

## File Structure

- Modify `flutter/lib/core/supabase/gateways.dart` — tambah `PlaylistRemoteDataSource.updatePlaylistRow`.
- Modify `flutter/lib/core/supabase/supabase_gateways.dart` — implementasi update `playlists` di Supabase.
- Modify `flutter/lib/features/library/domain/playlist_repository.dart` — tambah `PlaylistRepository.updatePlaylist`.
- Modify `flutter/lib/features/library/data/supabase_playlist_repository.dart` — validasi/normalisasi + panggil remote.
- Modify `flutter/lib/features/library/presentation/playlist_detail_controller.dart` — update state playlist setelah sukses.
- Modify `flutter/lib/features/library/presentation/playlist_detail_screen.dart` — tombol Edit di AppBar + dialog `_EditPlaylistDialog`.
- Modify `flutter/test/features/player/support/player_fakes.dart` — dukung `updatePlaylist` di `FakePlaylistRepository`.
- Modify `flutter/test/features/library/supabase_playlist_repository_test.dart` — test repository.
- Modify `flutter/test/features/library/playlist_detail_controller_test.dart` — test controller.
- Modify `flutter/test/features/library/playlist_detail_screen_test.dart` — test widget dialog edit.
- Modify `README.md` — sebut fitur edit playlist di daftar fitur.
- Create `docs/superpowers/specs/2026-12-20-edit-playlist-design.md` (sudah ditulis) dan `docs/superpowers/plans/2026-12-20-edit-playlist.md` (dokumen ini).

---

### Task 1: Data Layer — Remote & Repository Update Playlist

**Files:**
- Modify: `flutter/lib/core/supabase/gateways.dart`
- Modify: `flutter/lib/core/supabase/supabase_gateways.dart`
- Modify: `flutter/lib/features/library/domain/playlist_repository.dart`
- Modify: `flutter/lib/features/library/data/supabase_playlist_repository.dart`
- Test: `flutter/test/features/library/supabase_playlist_repository_test.dart`

**Interfaces:**
- Consumes: `PlaylistRemoteDataSource`, `SupabasePlaylistRepository` (existing).
- Produces:
  - `PlaylistRemoteDataSource.updatePlaylistRow({required String userId, required String playlistId, required String name, String? description}) → Future<void>`
  - `PlaylistRepository.updatePlaylist(String playlistId, String name, String? description) → Future<void>`

- [ ] **Step 1: Write the failing tests**

Di `flutter/test/features/library/supabase_playlist_repository_test.dart`, tambah method ini ke `FakePlaylistRemoteDataSource`:

```dart
final List<
  ({String userId, String playlistId, String name, String? description})
>
updatedPlaylists = [];

@override
Future<void> updatePlaylistRow({
  required String userId,
  required String playlistId,
  required String name,
  String? description,
}) async {
  calls.add('updatePlaylistRow');
  updatedPlaylists.add((
    userId: userId,
    playlistId: playlistId,
    name: name,
    description: description,
  ));
}
```

Tambahkan `() => repo.updatePlaylist('p1', 'Mix', null),` ke daftar `operations` pada test `unsigned repo rejects every operation without touching remote or storage`.

Lalu tambahkan tiga test di group `SupabasePlaylistRepository`:

```dart
test('updatePlaylist trims name and normalizes blank description to null', () async {
  await repo.updatePlaylist('p1', '  New Mix  ', '   ');
  expect(remote.updatedPlaylists.single, (
    userId: 'u1',
    playlistId: 'p1',
    name: 'New Mix',
    description: null,
  ));
});

test('updatePlaylist trims nonblank description and keeps it', () async {
  await repo.updatePlaylist('p1', 'New Mix', '  Fresh  ');
  expect(remote.updatedPlaylists.single, (
    userId: 'u1',
    playlistId: 'p1',
    name: 'New Mix',
    description: 'Fresh',
  ));
});

test('updatePlaylist rejects blank or whitespace-only name without writing', () async {
  for (final name in ['', '   ', '\n\t ']) {
    await expectLater(
      repo.updatePlaylist('p1', name, 'desc'),
      throwsA(
        isA<ValidationException>().having(
          (e) => e.message,
          'message',
          'Playlist name is required',
        ),
      ),
    );
  }
  expect(remote.updatedPlaylists, isEmpty);
});
```

- [ ] **Step 2: Run test to verify it fails**

Run (dari `project/flutter/`): `flutter test test/features/library/supabase_playlist_repository_test.dart`
Expected: FAIL — `repo.updatePlaylist` belum ada (compile error).

- [ ] **Step 3: Implement data layer**

Di `flutter/lib/core/supabase/gateways.dart`, tambah ke `PlaylistRemoteDataSource`:

```dart
Future<void> updatePlaylistRow({
  required String userId,
  required String playlistId,
  required String name,
  String? description,
});
```

Di `flutter/lib/core/supabase/supabase_gateways.dart`, implementasi di `SupabasePlaylistRemoteDataSource`:

```dart
@override
Future<void> updatePlaylistRow({
  required String userId,
  required String playlistId,
  required String name,
  String? description,
}) async {
  await _client
      .from('playlists')
      .update({
        'name': name,
        'description': description,
        'updated_at': DateTime.now().toUtc().toIso8601String(),
      })
      .eq('user_id', userId)
      .eq('id', playlistId);
}
```

Di `flutter/lib/features/library/domain/playlist_repository.dart`, tambah ke `PlaylistRepository`:

```dart
Future<void> updatePlaylist(
  String playlistId,
  String name,
  String? description,
);
```

Di `flutter/lib/features/library/data/supabase_playlist_repository.dart`, tambah method di `SupabasePlaylistRepository`:

```dart
@override
Future<void> updatePlaylist(
  String playlistId,
  String name,
  String? description,
) async {
  final userId = _requireUserId();
  final trimmedName = name.trim();
  if (trimmedName.isEmpty) {
    throw const ValidationException('Playlist name is required');
  }
  final trimmedDescription = description?.trim();
  final normalizedDescription =
      (trimmedDescription == null || trimmedDescription.isEmpty)
      ? null
      : trimmedDescription;
  await remote.updatePlaylistRow(
    userId: userId,
    playlistId: playlistId,
    name: trimmedName,
    description: normalizedDescription,
  );
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `flutter test test/features/library/supabase_playlist_repository_test.dart`
Expected: PASS (semua test repository, termasuk 3 test baru).

- [ ] **Step 5: Commit**

Dari `project/`:

```powershell
git add flutter/lib/core/supabase/gateways.dart flutter/lib/core/supabase/supabase_gateways.dart flutter/lib/features/library/domain/playlist_repository.dart flutter/lib/features/library/data/supabase_playlist_repository.dart flutter/test/features/library/supabase_playlist_repository_test.dart
git commit -m "feat(flutter): add playlist update to repository and remote data source"
```

---

### Task 2: Controller & Test Fake

**Files:**
- Modify: `flutter/lib/features/library/presentation/playlist_detail_controller.dart`
- Modify: `flutter/test/features/player/support/player_fakes.dart`
- Test: `flutter/test/features/library/playlist_detail_controller_test.dart`

**Interfaces:**
- Consumes: `PlaylistRepository.updatePlaylist(String playlistId, String name, String? description) → Future<void>` (Task 1).
- Produces: `PlaylistDetailController.updatePlaylist(String title, String? description) → Future<void>`; `FakePlaylistRepository.updatePlaylist`, field `updateCalls` (`List<(String, String, String?)>`), `failUpdate`, `updateCompleter`.

- [ ] **Step 1: Write the failing tests**

Di `flutter/test/features/player/support/player_fakes.dart`, tambah ke `FakePlaylistRepository`:

```dart
final List<(String, String, String?)> updateCalls = [];
bool failUpdate = false;
Completer<void>? updateCompleter;

@override
Future<void> updatePlaylist(
  String playlistId,
  String name,
  String? description,
) async {
  updateCalls.add((playlistId, name, description));
  final gate = updateCompleter;
  if (gate != null) await gate.future;
  if (failUpdate) throw Exception('updatePlaylist failed');
  final index = playlists.indexWhere((p) => p.playlistId == playlistId);
  if (index < 0) return;
  final old = playlists[index];
  final trimmedDescription = description?.trim();
  playlists[index] = Playlist(
    playlistId: old.playlistId,
    title: name.trim(),
    description: trimmedDescription == null || trimmedDescription.isEmpty
        ? null
        : trimmedDescription,
    thumbnailUrl: old.thumbnailUrl,
    trackCount: old.trackCount,
    isOwner: old.isOwner,
  );
}
```

Lalu tambah empat test di `flutter/test/features/library/playlist_detail_controller_test.dart`:

```dart
test('updatePlaylist trims input, updates metadata, and preserves other fields', () async {
  repo.playlists = [
    const Playlist(
      playlistId: 'p1',
      title: 'Mix',
      description: 'Chill songs',
      thumbnailUrl: 'https://cover',
      trackCount: 4,
    ),
  ];
  final controller = createController();
  await controller.load();

  await controller.updatePlaylist('  New Mix  ', '  Fresh  ');

  expect(repo.updateCalls.single, ('p1', 'New Mix', 'Fresh'));
  final updated = controller.playlist!;
  expect(updated.title, 'New Mix');
  expect(updated.description, 'Fresh');
  expect(updated.thumbnailUrl, 'https://cover');
  expect(updated.trackCount, 4);
  expect(updated.isOwner, isTrue);
});

test('updatePlaylist normalizes blank description to null', () async {
  final controller = createController();
  await controller.load();

  await controller.updatePlaylist('Mix', '   ');

  expect(repo.updateCalls.single, ('p1', 'Mix', null));
  expect(controller.playlist!.description, isNull);
});

test('updatePlaylist failure keeps old metadata and throws AppException', () async {
  final controller = createController();
  await controller.load();
  repo.failUpdate = true;

  await expectLater(
    controller.updatePlaylist('New Mix', 'Fresh'),
    throwsA(
      isA<AppException>().having(
        (e) => e.message,
        'message',
        'Could not update this playlist.',
      ),
    ),
  );
  expect(controller.playlist!.title, 'Mix');
  expect(controller.playlist!.description, 'Chill songs');
});

test('updatePlaylist before load throws and does not call repository', () async {
  final controller = createController();

  await expectLater(
    controller.updatePlaylist('New Mix', null),
    throwsA(
      isA<AppException>().having(
        (e) => e.message,
        'message',
        'Could not update this playlist.',
      ),
    ),
  );
  expect(repo.updateCalls, isEmpty);
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `flutter test test/features/library/playlist_detail_controller_test.dart`
Expected: FAIL — `updatePlaylist` belum ada di controller (compile error).

- [ ] **Step 3: Implement controller method**

Di `flutter/lib/features/library/presentation/playlist_detail_controller.dart`, tambah method di `PlaylistDetailController`:

```dart
Future<void> updatePlaylist(String title, String? description) async {
  final current = _playlist;
  if (current == null) {
    throw const AppException('Could not update this playlist.');
  }
  final trimmedTitle = title.trim();
  final trimmedDescription = description?.trim();
  final normalizedDescription =
      (trimmedDescription == null || trimmedDescription.isEmpty)
      ? null
      : trimmedDescription;
  try {
    await playlistRepository.updatePlaylist(
      playlistId,
      trimmedTitle,
      normalizedDescription,
    );
  } catch (e) {
    throw AppException(
      friendlyErrorMessage(e, fallback: 'Could not update this playlist.'),
    );
  }
  _playlist = Playlist(
    playlistId: current.playlistId,
    title: trimmedTitle,
    description: normalizedDescription,
    thumbnailUrl: current.thumbnailUrl,
    trackCount: current.trackCount,
    isOwner: current.isOwner,
  );
  _notify();
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `flutter test test/features/library/playlist_detail_controller_test.dart`
Expected: PASS (semua test controller, termasuk 4 test baru).

- [ ] **Step 5: Commit**

Dari `project/`:

```powershell
git add flutter/lib/features/library/presentation/playlist_detail_controller.dart flutter/test/features/player/support/player_fakes.dart flutter/test/features/library/playlist_detail_controller_test.dart
git commit -m "feat(flutter): add updatePlaylist to playlist detail controller"
```

---

### Task 3: UI — Tombol Edit & Dialog Form

**Files:**
- Modify: `flutter/lib/features/library/presentation/playlist_detail_screen.dart`
- Test: `flutter/test/features/library/playlist_detail_screen_test.dart`

**Interfaces:**
- Consumes: `PlaylistDetailController.updatePlaylist(String title, String? description) → Future<void>` (Task 2).
- Produces: widget keys `edit-playlist-button`, `edit-playlist-title-field`, `edit-playlist-description-field`, `edit-playlist-error`, `edit-playlist-cancel`, `edit-playlist-save`; dialog title `Edit playlist`; pesan validasi `Title is required.`.

- [ ] **Step 1: Write the failing widget tests**

Di `flutter/test/features/library/playlist_detail_screen_test.dart`, tambah import `import 'dart:async';` di paling atas, lalu tambah tujuh testWidgets berikut sebelum penutup `main()`:

```dart
testWidgets('edit button opens prefilled dialog', (tester) async {
  await pumpDetail(tester);
  await tester.tap(find.byKey(const Key('edit-playlist-button')));
  await tester.pumpAndSettle();

  expect(find.text('Edit playlist'), findsOneWidget);
  final titleField = tester.widget<TextField>(
    find.byKey(const Key('edit-playlist-title-field')),
  );
  final descField = tester.widget<TextField>(
    find.byKey(const Key('edit-playlist-description-field')),
  );
  expect(titleField.controller!.text, 'Mix');
  expect(descField.controller!.text, 'Chill songs');
});

testWidgets('saving edit updates repo, closes dialog, and refreshes header', (tester) async {
  await pumpDetail(tester);
  await tester.tap(find.byKey(const Key('edit-playlist-button')));
  await tester.pumpAndSettle();

  await tester.enterText(find.byKey(const Key('edit-playlist-title-field')), '  Road Trip  ');
  await tester.enterText(find.byKey(const Key('edit-playlist-description-field')), '  Driving songs  ');
  await tester.tap(find.byKey(const Key('edit-playlist-save')));
  await tester.pumpAndSettle();

  expect(playlistRepo.updateCalls.single, ('p1', 'Road Trip', 'Driving songs'));
  expect(find.text('Edit playlist'), findsNothing);
  expect(find.text('Road Trip'), findsNWidgets(2));
  expect(find.text('Driving songs'), findsOneWidget);
  expect(find.text('Mix'), findsNothing);
});

testWidgets('blank title shows inline error and does not save', (tester) async {
  await pumpDetail(tester);
  await tester.tap(find.byKey(const Key('edit-playlist-button')));
  await tester.pumpAndSettle();

  await tester.enterText(find.byKey(const Key('edit-playlist-title-field')), '   ');
  await tester.tap(find.byKey(const Key('edit-playlist-save')));
  await tester.pumpAndSettle();

  expect(find.text('Title is required.'), findsOneWidget);
  expect(playlistRepo.updateCalls, isEmpty);
  expect(find.text('Edit playlist'), findsOneWidget);
});

testWidgets('clearing description removes it from header and sends null', (tester) async {
  await pumpDetail(tester);
  await tester.tap(find.byKey(const Key('edit-playlist-button')));
  await tester.pumpAndSettle();

  await tester.enterText(find.byKey(const Key('edit-playlist-description-field')), '   ');
  await tester.tap(find.byKey(const Key('edit-playlist-save')));
  await tester.pumpAndSettle();

  expect(playlistRepo.updateCalls.single, ('p1', 'Mix', null));
  expect(find.text('Chill songs'), findsNothing);
});

testWidgets('save failure keeps dialog open with error message', (tester) async {
  playlistRepo.failUpdate = true;
  await pumpDetail(tester);
  await tester.tap(find.byKey(const Key('edit-playlist-button')));
  await tester.pumpAndSettle();

  await tester.enterText(find.byKey(const Key('edit-playlist-title-field')), 'Road Trip');
  await tester.tap(find.byKey(const Key('edit-playlist-save')));
  await tester.pumpAndSettle();

  expect(find.text('Could not update this playlist.'), findsOneWidget);
  expect(find.text('Edit playlist'), findsOneWidget);
  final titleField = tester.widget<TextField>(
    find.byKey(const Key('edit-playlist-title-field')),
  );
  expect(titleField.controller!.text, 'Road Trip');
  expect(find.text('Mix'), findsNWidgets(2));
});

testWidgets('save button is disabled while update is in flight', (tester) async {
  final gate = Completer<void>();
  playlistRepo.updateCompleter = gate;
  await pumpDetail(tester);
  await tester.tap(find.byKey(const Key('edit-playlist-button')));
  await tester.pumpAndSettle();

  await tester.enterText(find.byKey(const Key('edit-playlist-title-field')), 'Road Trip');
  await tester.tap(find.byKey(const Key('edit-playlist-save')));
  await tester.pump();

  final saveButton = tester.widget<FilledButton>(
    find.byKey(const Key('edit-playlist-save')),
  );
  expect(saveButton.onPressed, isNull);
  expect(playlistRepo.updateCalls, hasLength(1));

  gate.complete();
  await tester.pumpAndSettle();
  expect(playlistRepo.updateCalls, hasLength(1));
  expect(find.text('Edit playlist'), findsNothing);
});

testWidgets('edit button is hidden when playlist metadata failed to load', (tester) async {
  playlistRepo.failGetPlaylists = true;
  await pumpDetail(tester);

  expect(find.text('Could not load this playlist.'), findsOneWidget);
  expect(find.byKey(const Key('edit-playlist-button')), findsNothing);
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `flutter test test/features/library/playlist_detail_screen_test.dart`
Expected: FAIL — tombol `edit-playlist-button` belum ada.

- [ ] **Step 3: Implement edit button and dialog**

Di `flutter/lib/features/library/presentation/playlist_detail_screen.dart`:

1. Tambah method di `_PlaylistDetailScreenState`:

```dart
Future<void> _openEdit() async {
  final playlist = _controller().playlist;
  if (playlist == null) return;
  await showDialog<void>(
    context: context,
    builder: (_) => _EditPlaylistDialog(controller: _controller()),
  );
}
```

2. Di `build`, di dalam `AppBar.actions` sebelum tombol delete, tambahkan:

```dart
if (controller.playlist != null)
  IconButton(
    key: const Key('edit-playlist-button'),
    tooltip: 'Edit playlist',
    icon: const Icon(Icons.edit_outlined),
    onPressed: _openEdit,
  ),
```

3. Tambahkan widget `_EditPlaylistDialog` (StatefulWidget) di akhir file:

- `widget.controller.playlist?.title ?? ''` mengisi `_titleController`.
- `widget.controller.playlist?.description ?? ''` mengisi `_descriptionController`.
- Dispose kedua controller.
- `_save()`:
  - `if (_saving) return;`
  - Ambil `title = _titleController.text.trim()`. Jika kosong: `setState(() => _error = 'Title is required.'); return;`
  - `setState(() { _saving = true; _error = null; });`
  - `final description = _descriptionController.text.trim();`
  - `await widget.controller.updatePlaylist(title, description.isEmpty ? null : description);`
  - Jika sukses dan masih `mounted`: `Navigator.of(context).pop();`
  - Catch error: jika masih `mounted`, `setState(() { _saving = false; _error = e is AppException ? e.message : friendlyErrorMessage(e, fallback: 'Could not update this playlist.'); });`
  - Import yang dibutuhkan (`app_exception.dart`, `friendly_error.dart`) sudah ada di file.
- `AlertDialog` berisi:
  - `title: const Text('Edit playlist')`
  - `content: Column(mainAxisSize: MainAxisSize.min, children: [...])` dengan `TextField` title (`key: const Key('edit-playlist-title-field')`, label `Title`, `autofocus: true`), `TextField` description (`key: const Key('edit-playlist-description-field')`, label `Description`), dan bila `_error != null` tampilkan `Text(_error!, key: const Key('edit-playlist-error'), style: TextStyle(color: Theme.of(context).colorScheme.error))`.
  - `actions`: `TextButton` Cancel (`key: const Key('edit-playlist-cancel')`, disabled saat `_saving`) dan `FilledButton` Save (`key: const Key('edit-playlist-save')`, `onPressed: _saving ? null : _save`, child `_saving` → `SizedBox(width: 20, height: 20, child: CircularProgressIndicator(strokeWidth: 2))` selain itu `Text('Save')`).

- [ ] **Step 4: Run test to verify it passes**

Run: `flutter test test/features/library/playlist_detail_screen_test.dart`
Expected: PASS (semua test widget detail playlist, termasuk 7 test baru).

- [ ] **Step 5: Commit**

Dari `project/`:

```powershell
git add flutter/lib/features/library/presentation/playlist_detail_screen.dart flutter/test/features/library/playlist_detail_screen_test.dart
git commit -m "feat(flutter): add edit playlist dialog to playlist detail screen"
```

---

### Task 4: Dokumentasi & Verifikasi Penuh

**Files:**
- Modify: `README.md`
- Add (commit): `docs/superpowers/specs/2026-12-20-edit-playlist-design.md`
- Add (commit): `docs/superpowers/plans/2026-12-20-edit-playlist.md`

**Interfaces:**
- Consumes: seluruh hasil Task 1–3.
- Produces: README menyebut edit judul/deskripsi playlist; spec & plan ter-commit; verifikasi penuh hijau.

- [ ] **Step 1: Update README**

Di `README.md`, ubah baris fitur Library menjadi:

```markdown
- **Library**: daftar lagu beserta cover, lagu yang disukai (Liked), playlist (buat, edit judul/deskripsi, hapus, tambah lagu, ubah urutan, hapus lagu).
```

- [ ] **Step 2: Run full verification**

Dari `project/flutter/`:

```powershell
flutter analyze
```
Expected: `No issues found!`

```powershell
flutter test
```
Expected: `All tests passed!` (277 test lama + 14 test baru = 291 test).

- [ ] **Step 3: Verify git diff scope**

Dari `project/`:

```powershell
git status --short
```
Expected: hanya file yang tercantum di plan (plus spec/plan docs dan README) yang berubah; tidak ada `flutter/config/supabase.json` atau artefak build.

- [ ] **Step 4: Commit docs**

Dari `project/`:

```powershell
git add README.md docs/superpowers/specs/2026-12-20-edit-playlist-design.md docs/superpowers/plans/2026-12-20-edit-playlist.md
git commit -m "docs: add edit playlist design, plan, and README note"
```
