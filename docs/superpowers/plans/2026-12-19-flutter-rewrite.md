# Sonara Flutter Rewrite Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Menulis ulang Sonara sebagai aplikasi Flutter mandiri di `project/flutter/` dengan paritas fitur app Kotlin, memakai backend Supabase yang sama tanpa mengubah skema/RLS/bucket.

**Architecture:** Satu aplikasi Flutter Material 3 dark dengan `flutter_riverpod` (Notifier/AsyncNotifier manual), `go_router` (`StatefulShellRoute.indexedStack` 5 tab), dan `supabase_flutter` sebagai satu-satunya client Auth/PostgREST/Storage. Repository tipis membungkus data source & `StorageGateway` yang bisa di-fake; `PlayerController` app-scoped memiliki queue/shuffle/repeat/like/history dan mengendalikan `PlaybackEngine` di balik interface (implementasi nyata `just_audio` + `just_audio_background`).

**Tech Stack:** Flutter 3.50.0 / Dart 3.14.0, `supabase_flutter`, `just_audio`, `just_audio_background`, `audio_session`, `flutter_riverpod`, `go_router`, `file_picker`, `shared_preferences`, `cached_network_image`, `audio_metadata_reader`, `uuid`; test `flutter_test`, `fake_async`.

**Spec:** `docs/superpowers/specs/2026-12-19-flutter-rewrite-design.md`

## Global Constraints

- Semua path relatif terhadap `project/`; aplikasi baru di `project/flutter/`; jangan mengubah backend `supabase/`, app Kotlin `android/`, atau `D:\Agent\OpenCode\youtube remote`.
- Identitas Android: `applicationId` & namespace `com.sonara.app`, label `Sonara`, minSdk 24.
- Project Supabase tetap `fxogrzercuugoecgsrkd` (`https://fxogrzercuugoecgsrkd.supabase.co`), tanpa perubahan skema/RLS/bucket.
- Hanya publishable key (`sb_publishable_...`) yang masuk APK; jangan pernah `service_role`. `flutter/config/supabase.json` di-.gitignore, `flutter/config/supabase.example.json` di-commit.
- Flutter 3.50.0 / Dart 3.14.0; tanpa code generation (`build_runner`).
- Teks UI aplikasi Bahasa Inggris mengikuti string Kotlin; dokumentasi dan komunikasi Bahasa Indonesia.
- Batas Supabase Free: audio ≤ 50 MB (`audio/mpeg`/`audio/mp3`), cover ≤ 5 MB (`image/jpeg`, `image/png`, `image/webp`), signed URL TTL 3600 detik.
- TDD wajib: test RED → implementasi GREEN; commit lokal per task; tanpa push.
- `flutter analyze` 0 issue; seluruh `flutter test` hijau; build: `flutter build apk --debug --dart-define-from-file=config/supabase.json`.
- Non-goal: offline cache, halaman Album/Artis, lirik, format selain MP3, upload banyak file, bahasa Indonesia di UI, auto-refetch 403, persistensi queue antar restart.

## Review Focus

Input/condition berikut tidak eksplisit di semua bagian spec tetapi berisiko merusak aplikasi; test-nya dipaku di task pemilik:

1. **Query pencarian berisi `%`, `_`, `\`, koma, atau kutip** — harus diperlakukan literal, tidak membocorkan wildcard dan tidak membuat filter PostgREST error. Test: Task 2 (`escapeLikePattern`/`buildSearchFilter`) + Task 3 (`searchTracks`).
2. **Hasil async basi/race** — `playTrack` kedua selesai sebelum signed URL pertama; respons search lama tiba setelah query baru; double-tap submit upload/auth. Test: Task 8 (generation), Task 14 (search token), Task 6/13 (loading guard).
3. **Batas ukuran & file rusak** — audio tepat 50 MB vs 50 MB+1 byte, cover tepat 5 MB vs 5 MB+1 byte, MP3 tanpa durasi valid → durasi 0 ms, nama file `.mp3`/tanpa ekstensi → judul `Untitled`. Test: Task 2, Task 3, Task 13.
4. **Queue dengan track tanpa audio / signed URL gagal** — track aktif gagal → error `Could not play this song.` dan tidak ada playback; sebagian gagal → sisa track playable tetap menjadi queue; like gagal tidak mengubah state; reorder/unlike gagal revert. Test: Task 3, Task 4, Task 8, Task 11.
5. **Tanpa sesi / Supabase belum dikonfigurasi / logout remote gagal** — repository melempar `Not signed in` tanpa menyentuh remote/storage; layar Auth menampilkan pesan konfigurasi; logout tetap mengosongkan state lokal setelah playback dihentikan. Test: Task 3, Task 4, Task 5, Task 6, Task 15.

---

## Struktur File

```
project/flutter/
  pubspec.yaml
  config/supabase.example.json
  config/supabase.json                 # gitignored
  lib/main.dart
  lib/app.dart
  lib/core/
    providers.dart
    app_info.dart
    config/supabase_config.dart
    errors/app_exception.dart
    errors/friendly_error.dart
    utils/formatters.dart
    theme/app_theme.dart
    theme/app_theme_data.dart
    supabase/rows.dart
    supabase/gateways.dart
    supabase/supabase_gateways.dart
    router/app_router.dart
    navigation/app_shell.dart
    navigation/placeholder_screen.dart
    widgets/cover_art.dart
    widgets/confirm_dialog.dart
  lib/features/
    auth/domain/auth_models.dart
    auth/domain/auth_gateway.dart
    auth/data/supabase_auth_gateway.dart
    auth/presentation/auth_providers.dart
    auth/presentation/auth_screen.dart
    library/domain/track.dart
    library/domain/playlist.dart
    library/domain/track_repository.dart
    library/domain/playlist_repository.dart
    library/data/supabase_track_repository.dart
    library/data/supabase_playlist_repository.dart
    library/presentation/library_providers.dart
    library/presentation/library_screen.dart
    library/presentation/songs_tab.dart
    library/presentation/liked_tab.dart
    library/presentation/playlists_tab.dart
    library/presentation/playlist_detail_controller.dart
    library/presentation/playlist_detail_screen.dart
    library/presentation/add_songs_sheet.dart
    upload/domain/upload_track_input.dart
    upload/domain/media_file_reader.dart
    upload/data/file_picker_media_reader.dart
    upload/presentation/upload_providers.dart
    upload/presentation/upload_controller.dart
    upload/presentation/upload_screen.dart
    player/domain/playback_models.dart
    player/domain/playback_engine.dart
    player/domain/player_controller.dart
    player/data/just_audio_engine.dart
    player/presentation/player_providers.dart
    player/presentation/now_playing_screen.dart
    player/presentation/queue_sheet.dart
    search/presentation/search_controller.dart
    search/presentation/search_providers.dart
    search/presentation/search_screen.dart
    history/domain/history_entry.dart
    history/domain/history_repository.dart
    history/data/supabase_history_repository.dart
    history/presentation/history_providers.dart
    history/presentation/history_screen.dart
    settings/domain/theme_repository.dart
    settings/data/shared_prefs_theme_repository.dart
    settings/presentation/theme_providers.dart
    settings/presentation/settings_screen.dart
  test/...
```

---

### Task 1: Scaffold Flutter, Konfigurasi Supabase, dan Tema

**Files:**
- Create: `flutter/` via `flutter create --org com.sonara --project-name sonara --platforms android .`
- Create: `flutter/config/supabase.example.json` (commit) dan `flutter/config/supabase.json` (gitignored; isi dari `android/local.properties` `SUPABASE_URL`/`SUPABASE_ANON_KEY`)
- Modify: `flutter/.gitignore`, `flutter/pubspec.yaml`, `flutter/android/app/build.gradle.kts`, `flutter/android/app/src/main/AndroidManifest.xml`, `flutter/android/app/src/main/kotlin/com/sonara/app/MainActivity.kt` (path package disesuaikan)
- Create: `flutter/lib/core/config/supabase_config.dart`, `flutter/lib/core/theme/app_theme.dart`, `flutter/lib/core/theme/app_theme_data.dart`, `flutter/lib/core/providers.dart`, `flutter/lib/app.dart`, `flutter/lib/main.dart`
- Test: `flutter/test/core/config/supabase_config_test.dart`, `flutter/test/core/theme/app_theme_test.dart`, `flutter/test/app_test.dart`

**Interfaces:**
- Consumes: —
- Produces:
  - `class SupabaseConfig { const SupabaseConfig({required String url, required String anonKey}); factory SupabaseConfig.fromEnvironment(); SupabaseConfig trimmed(); List<String> missingFields(); bool get isConfigured; }`
  - `enum AppTheme { youtubeMusic('youtube_music'), darkNoRed('dark_no_red'); final String storageKey; static const AppTheme defaultTheme; static AppTheme fromStorage(String? value); }`
  - `ThemeData buildThemeData(AppTheme theme)`
  - `const kSupabaseNotConfiguredMessage = 'Supabase is not configured. Add config/supabase.json and rebuild.'`
  - `final sharedPreferencesProvider = Provider<SharedPreferences>(...)`
  - `final supabaseConfigProvider = Provider<SupabaseConfig>((ref) => SupabaseConfig.fromEnvironment())`
  - `final supabaseClientProvider = Provider<SupabaseClient>((ref) => Supabase.instance.client)`
  - `class SonaraApp extends StatelessWidget { const SonaraApp({super.key, required AppTheme theme}); }`

- [ ] **Step 1: Scaffold dan dependency**

Jalankan di `project/flutter/` (buat folder dulu):
`flutter create --org com.sonara --project-name sonara --platforms android .`
Lalu `flutter pub add supabase_flutter just_audio just_audio_background audio_session flutter_riverpod go_router file_picker shared_preferences cached_network_image audio_metadata_reader uuid` dan `flutter pub add --dev fake_async`. Biarkan versi stable yang di-resolve Flutter 3.50.0 tercatat di `pubspec.lock`.

- [ ] **Step 2: Konfigurasi Android & config**

Ubah `android/app/build.gradle.kts`: `namespace = "com.sonara.app"`, `applicationId = "com.sonara.app"`, `minSdk = 24`. Pindahkan `MainActivity.kt` ke package `com.sonara.app`. `AndroidManifest.xml`: `android:label="Sonara"`, izin `android.permission.WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`; activity utama memakai `android:name="com.ryanheise.audioservice.AudioServiceActivity"`; tambahkan service `com.ryanheise.audioservice.AudioService` (`android:foregroundServiceType="mediaPlayback"`, exported true, intent-filter `android.media.browse.MediaBrowserService`) dan receiver `com.ryanheise.audioservice.MediaButtonReceiver`. Salin `config/supabase.example.json` berisi `{"SUPABASE_URL":"https://your-project.supabase.co","SUPABASE_ANON_KEY":"sb_publishable_your_key"}`; buat `config/supabase.json` dari `android/local.properties`; tambahkan `config/supabase.json` ke `.gitignore`.

- [ ] **Step 3: Tulis test yang gagal**

```dart
// test/core/config/supabase_config_test.dart
test('trims values and reports missing fields', () {
  final config = const SupabaseConfig(url: ' https://x.supabase.co ', anonKey: ' key ').trimmed();
  expect(config.url, 'https://x.supabase.co');
  expect(config.anonKey, 'key');
  expect(config.isConfigured, isTrue);
});
test('missingFields lists SUPABASE_URL and SUPABASE_ANON_KEY when blank', () {
  const config = SupabaseConfig(url: '', anonKey: '  ');
  expect(config.missingFields(), ['SUPABASE_URL', 'SUPABASE_ANON_KEY']);
  expect(config.isConfigured, isFalse);
});
// test/core/theme/app_theme_test.dart
test('fromStorage defaults to youtube_music and parses dark_no_red', () {
  expect(AppTheme.fromStorage(null), AppTheme.youtubeMusic);
  expect(AppTheme.fromStorage('dark_no_red'), AppTheme.darkNoRed);
  expect(AppTheme.fromStorage('nope'), AppTheme.youtubeMusic);
});
test('youtubeMusic theme pins Kotlin brand colors', () {
  final t = buildThemeData(AppTheme.youtubeMusic);
  expect(t.brightness, Brightness.dark);
  expect(t.useMaterial3, isTrue);
  expect(t.colorScheme.primary, const Color(0xFFFF0000));
  expect(t.colorScheme.onPrimary, const Color(0xFFFFFFFF));
  expect(t.colorScheme.secondary, const Color(0xFFFF5252));
  expect(t.colorScheme.surface, const Color(0xFF121212));
  expect(t.scaffoldBackgroundColor, const Color(0xFF121212));
  expect(t.colorScheme.onSurface, const Color(0xFFF1F1F1));
  expect(t.colorScheme.onSurfaceVariant, const Color(0xFFB3B3B3));
  expect(t.colorScheme.outline, const Color(0xFF8E8E8E));
});
test('darkNoRed theme pins Kotlin blue scheme', () {
  final t = buildThemeData(AppTheme.darkNoRed);
  expect(t.colorScheme.primary, const Color(0xFF8AB4F8));
  expect(t.colorScheme.onPrimary, const Color(0xFF0A1A2F));
  expect(t.colorScheme.secondary, const Color(0xFFB0C4DE));
  expect(t.colorScheme.surface, const Color(0xFF14171A));
  expect(t.scaffoldBackgroundColor, const Color(0xFF101214));
  expect(t.colorScheme.onSurface, const Color(0xFFE8EAED));
  expect(t.colorScheme.onSurfaceVariant, const Color(0xFFAFB4BB));
  expect(t.colorScheme.outline, const Color(0xFF8A9099));
});
// test/app_test.dart
testWidgets('SonaraApp renders Sonara with the given theme', (tester) async {
  await tester.pumpWidget(const SonaraApp(theme: AppTheme.youtubeMusic));
  expect(find.text('Sonara'), findsOneWidget);
  final materialApp = tester.widget<MaterialApp>(find.byType(MaterialApp));
  expect(materialApp.theme!.colorScheme.primary, const Color(0xFFFF0000));
});
```

- [ ] **Step 4: Jalankan test untuk memastikan gagal**

Run: `flutter test test/core/config/supabase_config_test.dart test/core/theme/app_theme_test.dart test/app_test.dart`
Expected: FAIL karena file/class belum ada.

- [ ] **Step 5: Implementasi config, tema, dan bootstrap**

`SupabaseConfig.trimmed()` memangkas spasi; `missingFields()` mengembalikan nama field yang kosong sesuai urutan (`SUPABASE_URL`, lalu `SUPABASE_ANON_KEY`). `AppTheme.fromStorage` mengembalikan default untuk nilai null/unknown. `buildThemeData` memakai `ColorScheme` dark eksplisit dengan nilai di test; untuk `youtubeMusic`: primaryContainer `#5C0000`, onPrimaryContainer `#FFDAD6`, surfaceContainerHighest `#282828`; untuk `darkNoRed`: primaryContainer `#1F3A5F`, onPrimaryContainer `#D6E4FF`, onSecondary `#0A1A2F`, surfaceContainerHighest `#262A2F`, onBackground `#E5E7EB`. `SonaraApp` sementara menampilkan `Scaffold(body: Center(child: Text('Sonara')))` dengan `theme: buildThemeData(theme)` dan `debugShowCheckedModeBanner: false`.

`main.dart`:
```dart
WidgetsFlutterBinding.ensureInitialized();
final prefs = await SharedPreferences.getInstance();
final config = SupabaseConfig.fromEnvironment();
if (config.isConfigured) {
  await Supabase.initialize(url: config.url, publishableKey: config.anonKey);
}
await JustAudioBackground.init(
  androidNotificationChannelId: 'com.sonara.app.channel.playback',
  androidNotificationChannelName: 'Playback',
  androidNotificationOngoing: true,
);
runApp(ProviderScope(overrides: [
  sharedPreferencesProvider.overrideWithValue(prefs),
  supabaseConfigProvider.overrideWithValue(config),
], child: const SonaraApp(theme: AppTheme.youtubeMusic)));
```
(Tema awal dari prefs baru disambungkan di Task 7.)

- [ ] **Step 6: Jalankan test untuk memastikan lulus**

Run: `flutter test test/core/config/supabase_config_test.dart test/core/theme/app_theme_test.dart test/app_test.dart`
Expected: semua PASS.

- [ ] **Step 7: Commit**

```bash
git add flutter
git commit -m "feat(flutter): scaffold app with Supabase config and themes"
```

---

### Task 2: Model Domain, Formatter, Error, dan Capability Publikasi

**Files:**
- Create: `flutter/lib/features/library/domain/track.dart`, `flutter/lib/features/library/domain/playlist.dart`, `flutter/lib/features/history/domain/history_entry.dart`, `flutter/lib/features/upload/domain/upload_track_input.dart`, `flutter/lib/features/player/domain/playback_models.dart`, `flutter/lib/features/auth/domain/auth_models.dart`, `flutter/lib/core/utils/formatters.dart`, `flutter/lib/core/errors/app_exception.dart`, `flutter/lib/core/errors/friendly_error.dart`
- Test: `flutter/test/core/utils/formatters_test.dart`, `flutter/test/features/player/playback_models_test.dart`

**Interfaces:**
- Consumes: —
- Produces:
  - `class Track { final String videoId, title; final String artist; final String? album, thumbnailUrl, setVideoId, audioPath, coverPath; final int durationMs; final bool isLiked; const Track({required this.videoId, required this.title, this.artist = '', this.album, this.durationMs = 0, this.thumbnailUrl, this.isLiked = false, this.setVideoId, this.audioPath, this.coverPath}); String get durationLabel; Track copyWith({...}); }`
  - `class Playlist { final String playlistId, title; final String? description, thumbnailUrl; final int trackCount; final bool isOwner; const Playlist({required this.playlistId, required this.title, this.description, this.thumbnailUrl, this.trackCount = 0, this.isOwner = true}); }`
  - `class HistoryEntry { final Track track; final String playedAt; }`
  - `class UploadTrackInput { final String title; final String? artist, album, coverExtension; final int durationMs; final Uint8List audioBytes; final Uint8List? coverBytes; }`
  - `enum RepeatMode { none, all, one }`; `enum LikeStatus { like, dislike, indifferent }`; `class PlaybackSnapshot { final Track? track; final List<Track> queue; final int currentIndex, positionMs, durationMs; final bool isPlaying, muted, shuffle; final double volume; final RepeatMode repeatMode; final LikeStatus likeStatus; final String? error; const PlaybackSnapshot({... defaults: queue const [], currentIndex 0, positionMs 0, durationMs 0, isPlaying false, volume 1.0, muted false, shuffle false, repeatMode RepeatMode.none, likeStatus LikeStatus.indifferent, error null}); PlaybackSnapshot copyWith({...}); }`
  - `class AuthUser { final String userId, email; }`, `class AuthSession { final String userId, email; }`, `sealed class AuthState`, `class AuthLoading extends AuthState`, `class AuthSignedOut extends AuthState`, `class AuthSignedIn extends AuthState { final AuthSession session; }`
  - `String escapeLikePattern(String raw)`; `String buildSearchFilter(String pattern)`; `String defaultTitleFromFileName(String fileName)`; `String formatDuration(int durationMs)`; `String formatPlayedAt(String iso)`; `int clampDurationMs(int raw)` (clamp `0..2147483647`)
  - `class AppException implements Exception { final String message; const AppException(this.message); }`; `class ValidationException extends AppException { const ValidationException(super.message); }`
  - `String friendlyErrorMessage(Object error, {required String fallback})`

- [ ] **Step 1: Tulis test yang gagal**

```dart
// test/core/utils/formatters_test.dart
test('escapeLikePattern escapes backslash first then percent and underscore', () {
  expect(escapeLikePattern(r'a\%_b'), r'a\\\%\_b');
});
test('buildSearchFilter quotes each ilike pattern for title, artist, album', () {
  expect(buildSearchFilter(r'%a,b"c%'),
    r'title.ilike."%a,b\"c%",artist.ilike."%a,b\"c%",album.ilike."%a,b\"c%"');
});
test('defaultTitleFromFileName strips last extension and falls back to Untitled', () {
  expect(defaultTitleFromFileName('My Song.mp3'), 'My Song');
  expect(defaultTitleFromFileName('a.b.mp3'), 'a.b');
  expect(defaultTitleFromFileName('.mp3'), 'Untitled');
  expect(defaultTitleFromFileName('   '), 'Untitled');
  expect(defaultTitleFromFileName('noext'), 'noext');
});
test('formatDuration renders m:ss with zero padding', () {
  expect(formatDuration(0), '0:00');
  expect(formatDuration(212000), '3:32');
  expect(formatDuration(3599999), '59:59');
});
test('formatPlayedAt formats ISO locally and falls back to raw string', () {
  expect(formatPlayedAt('2026-12-18T10:30:45'), '2026-12-18 10:30');
  expect(formatPlayedAt('not-a-date'), 'not-a-date');
});
test('clampDurationMs clamps negative and over Int.MAX_VALUE', () {
  expect(clampDurationMs(-5), 0);
  expect(clampDurationMs(2147483648), 2147483647);
});
// test/features/player/playback_models_test.dart
test('PlaybackSnapshot defaults match Kotlin snapshot defaults', () {
  const s = PlaybackSnapshot();
  expect(s.volume, 1.0);
  expect(s.repeatMode, RepeatMode.none);
  expect(s.likeStatus, LikeStatus.indifferent);
  expect(s.queue, isEmpty);
});
test('Track.durationLabel uses formatDuration', () {
  expect(const Track(videoId: 't1', title: 'T', durationMs: 212000).durationLabel, '3:32');
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/core/utils/formatters_test.dart test/features/player/playback_models_test.dart`
Expected: FAIL karena file belum ada.

- [ ] **Step 3: Implementasi model & helper**

`formatPlayedAt`: `DateTime.tryParse(iso)` → jika null kembalikan `iso`; selain itu `.toLocal()` dan format `yyyy-MM-dd HH:mm` zero-padded. `escapeLikePattern` urutan replace `\` → `\\`, `%` → `\%`, `_` → `\_`. `buildSearchFilter`: escape value untuk double-quote PostgREST (`\` → `\\`, `"` → `\"`) setelah `escapeLikePattern`, lalu hasilkan tiga klausa `title.ilike."<v>"`, `artist.ilike."<v>"`, `album.ilike."<v>"` dipisah koma. `friendlyErrorMessage`: `AppException` → `message`; `AuthException` dengan pesan `Invalid login credentials` → `Invalid email or password.`, `User already registered` → `An account with this email already exists.`, `Email not confirmed` → `Please confirm your email before signing in.`; pesan yang mengandung `SocketException`/`TimeoutException`/`Failed host lookup` → `Network error. Check your connection and try again.`; selain itu `fallback`.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/core/utils/formatters_test.dart test/features/player/playback_models_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib flutter/test
git commit -m "feat(flutter): add domain models, formatters, and error types"
```

---

### Task 3: Track Repository, Rows, Gateway, dan Implementasi Supabase

**Files:**
- Create: `flutter/lib/core/supabase/rows.dart`, `flutter/lib/core/supabase/gateways.dart`, `flutter/lib/core/supabase/supabase_gateways.dart`, `flutter/lib/features/library/domain/track_repository.dart`, `flutter/lib/features/library/data/supabase_track_repository.dart`
- Test: `flutter/test/features/library/supabase_track_repository_test.dart`

**Interfaces:**
- Consumes: Task 2 models/formatters/errors.
- Produces:
  - `class TrackRow { final String id, userId, title; final String? artist, album, audioPath, coverPath; final int? durationMs; factory TrackRow.fromMap(Map<String, dynamic> map); Map<String, dynamic> toInsertMap(); }`
  - `class PlaylistRow { final String id, userId, name; final String? description; final int trackCount; factory PlaylistRow.fromMap(Map<String, dynamic> map); }`
  - `class PlaylistTrackRow { final int position; final TrackRow track; String get trackId => track.id; factory PlaylistTrackRow.fromMap(Map<String, dynamic> map); }`
  - `class HistoryRow { final String trackId, playedAt; const HistoryRow({required this.trackId, required this.playedAt}); factory HistoryRow.fromMap(Map<String, dynamic> map); }`
  - `abstract class TrackRemoteDataSource { Future<List<TrackRow>> listTracks(String userId); Future<List<TrackRow>> searchTracks(String userId, String pattern); Future<List<String>> listLikedSongIds(String userId); Future<void> insertTrack(TrackRow row); Future<void> deleteTrackRow(String userId, String trackId); Future<void> insertLikedSong(String userId, String trackId); Future<void> deleteLikedSong(String userId, String trackId); }`
  - `abstract class StorageGateway { Future<void> upload({required String bucket, required String path, required Uint8List bytes, required String contentType}); Future<String?> createSignedUrl(String bucket, String path, {int expiresIn = 3600}); Future<Map<String, String?>> createSignedUrls(String bucket, List<String> paths, {int expiresIn = 3600}); Future<void> remove(String bucket, List<String> paths); }`
  - `abstract class TrackRepository { Future<List<Track>> getTracks(); Future<List<Track>> searchTracks(String query); Future<Track> uploadTrack(UploadTrackInput input); Future<void> deleteTrack(Track track); Future<String> getSignedAudioUrl(Track track); Future<Map<String, String>> getSignedAudioUrls(List<Track> tracks); Future<List<Track>> getLikedTracks(); Future<void> setLiked(String trackId, bool liked); }`
  - `class SupabaseTrackRepository implements TrackRepository { SupabaseTrackRepository({required TrackRemoteDataSource remote, required StorageGateway storage, required String? Function() currentUserId, String Function()? idGenerator}); }`
  - `class SupabaseTrackRemoteDataSource implements TrackRemoteDataSource` (constructor `SupabaseClient client`), `class SupabaseStorageGateway implements StorageGateway` (constructor `SupabaseClient client`)

- [ ] **Step 1: Tulis test yang gagal**

`test/features/library/supabase_track_repository_test.dart` memakai fake `TrackRemoteDataSource` dan `StorageGateway` (+ `Completer` untuk race) serta `currentUserId: () => userId` / `() => null`. Test wajib:
```dart
test('unsigned repo throws ValidationException(Not signed in) without touching remote', () async {
  await expectLater(repo.getTracks(), throwsA(isA<ValidationException>().having((e) => e.message, 'message', 'Not signed in')));
  expect(remote.calls, isEmpty);
});
test('getTracks maps rows with liked set and batch-signed covers', () async {
  remote.tracks = [row(id: 'a', cover: 'u/a.jpg'), row(id: 'b')];
  remote.likedIds = ['b'];
  storage.signedUrls['covers'] = ['u/a.jpg': 'https://cover-a'];
  final tracks = await repo.getTracks();
  expect(tracks.map((t) => t.thumbnailUrl), ['https://cover-a', null]);
  expect(tracks.map((t) => t.isLiked), [false, true]);
  expect(tracks.first.artist, '');
  expect(tracks.first.durationMs, 0);
  expect(storage.signedBatchCalls, 1);
});
test('getTracks still succeeds with null covers when signing throws', () async {
  remote.tracks = [row(id: 'a', cover: 'u/a.jpg')];
  storage.failSignedUrls = true;
  final tracks = await repo.getTracks();
  expect(tracks.single.thumbnailUrl, isNull);
});
test('searchTracks trims, returns [] without remote for blank, escapes wildcard', () async {
  expect(await repo.searchTracks('   '), isEmpty);
  expect(remote.searchCalls, isEmpty);
  await repo.searchTracks(r' 50%_off\x ');
  expect(remote.searchCalls.single, (userId: 'user-1', pattern: r'%50\%\_off\\x%'));
});
test('upload validates title, empty audio, and 50 MB + 1 byte', () async {
  await expectLater(repo.uploadTrack(input(title: '  ')), throwsA(predicate((e) => e.toString().contains('Title is required'))));
  await expectLater(repo.uploadTrack(input(audioBytes: Uint8List(0))), throwsA(predicate((e) => e.toString().contains('Audio file is empty'))));
  await expectLater(repo.uploadTrack(input(audioBytes: Uint8List(50 * 1024 * 1024 + 1))), throwsA(predicate((e) => e.toString().contains('Audio file exceeds the 50 MB limit'))));
});
test('upload accepts exactly 50 MB and uploads audio, cover, then inserts row', () async {
  storage.uploadOrder = [];
  final track = await repo.uploadTrack(input(audioBytes: Uint8List(50 * 1024 * 1024), coverBytes: Uint8List.fromList([1]), coverExtension: '.PNG'));
  expect(storage.uploadOrder, ['audio:user-1/track-1.mp3:audio/mpeg', 'covers:user-1/track-1.png:image/png']);
  expect(remote.inserted!.toInsertMap(), containsPair('cover_path', 'user-1/track-1.png'));
  expect(track.videoId, 'track-1');
  expect(track.isLiked, isFalse);
  expect(track.thumbnailUrl, isNull);
});
test('cover extension defaults jpg and maps jpeg/jpg/webp', () async {
  for (final entry in {'jpg': 'jpg', 'jpeg': 'jpg', 'WEBP': 'webp', 'gif': 'jpg'}.entries) {
    // upload with coverExtension entry.key -> cover path ends with .entry.value and content type sesuai
  }
});
test('upload duration is clamped 0..Int.MAX_VALUE', () async {
  final low = await repo.uploadTrack(input(durationMs: -1));
  final high = await repo.uploadTrack(input(durationMs: 2147483648));
  expect(remote.insertedRows.last.durationMs, 2147483647);
  expect(low.durationMs, 0);
});
test('cover upload failure compensates by deleting audio and rethrows', () async {
  storage.failUploadBucket = 'covers';
  await expectLater(repo.uploadTrack(input(coverBytes: Uint8List.fromList([1]))), throwsA(isA<Exception>()));
  expect(storage.removed, [('audio', ['user-1/track-1.mp3'])]);
  expect(remote.inserted, isNull);
});
test('row insert failure deletes cover then audio; cleanup failure does not mask original', () async {
  remote.failInsert = true;
  storage.failRemove = true;
  await expectLater(repo.uploadTrack(input(coverBytes: Uint8List.fromList([1]))), throwsA(isA<Exception>()));
  expect(storage.removalAttempts, [('covers', ['user-1/track-1.jpg']), ('audio', ['user-1/track-1.mp3'])]);
});
test('deleteTrack removes audio, then cover, then row and skips blank cover', () async {
  await repo.deleteTrack(Track(videoId: 't1', title: 'T', audioPath: 'u/t1.mp3', coverPath: 'u/t1.jpg'));
  expect(storage.removed, [('audio', ['u/t1.mp3']), ('covers', ['u/t1.jpg'])]);
  expect(remote.deletedRows, [('user-1', 't1')]);
});
test('getSignedAudioUrl throws Track has no audio for blank path', () async {
  await expectLater(repo.getSignedAudioUrl(const Track(videoId: 't', title: 'T')), throwsA(predicate((e) => e.toString().contains('Track has no audio'))));
});
test('getSignedAudioUrls batches and falls back per missing/failed track', () async {
  storage.signedUrls['audio'] = ['u/a.mp3': 'https://a'];
  // batch mengembalikan a saja; b dipanggil per-track -> 'https://b'; c gagal -> tidak ada di map
  final urls = await repo.getSignedAudioUrls([trackWithPath('a'), trackWithPath('b'), trackWithPath('c')]);
  expect(urls, {'a': 'https://a', 'b': 'https://b'});
});
test('getLikedTracks preserves liked_at order and skips missing tracks', () async {
  remote.likedIds = ['c', 'gone', 'a'];
  remote.tracks = [row(id: 'a'), row(id: 'c')];
  final tracks = await repo.getLikedTracks();
  expect(tracks.map((t) => t.videoId), ['c', 'a']);
  expect(tracks.every((t) => t.isLiked), isTrue);
});
test('setLiked inserts when liked and deletes when unliked', () async {
  await repo.setLiked('t1', true);
  await repo.setLiked('t1', false);
  expect(remote.likedOps, [('insert', 'user-1', 't1'), ('delete', 'user-1', 't1')]);
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/library/supabase_track_repository_test.dart`
Expected: FAIL karena class belum ada.

- [ ] **Step 3: Implementasi rows, gateway, repository, dan Supabase wrapper**

`TrackRow.fromMap` mengikuti kolom `0001_init.sql`; `PlaylistTrackRow.fromMap` membaca map `{position, track: {...}}` (gateway mengubah nested select menjadi bentuk ini); `HistoryRow.fromMap` membaca `track_id` dan `played_at`.
`SupabaseTrackRepository` aturan:
- Cek `currentUserId()` di awal semua method; null → `throw const ValidationException('Not signed in')` tanpa memanggil remote/storage.
- `getTracks`: panggil `listTracks(userId)` dan `listLikedSongIds(userId)`; batch sign cover unik nonblank via `storage.createSignedUrls('covers', paths)` dalam try/catch (gagal → map kosong); map `TrackRow` → `Track(videoId: id, title, artist: artist ?? '', album, durationMs: clampDurationMs(durationMs ?? 0), thumbnailUrl: signed[coverPath], isLiked: liked.contains(id), audioPath, coverPath)`.
- `searchTracks`: trim; kosong → `[]` tanpa remote; pattern `%${escapeLikePattern(trimmed)}%`; panggil `remote.searchTracks(userId, pattern)` lalu seperti `getTracks` (cover batch, liked set).
- `uploadTrack`: validasi berurutan `Title is required` (judul trim kosong), `Audio file is empty` (`audioBytes.isEmpty`), `Audio file exceeds the 50 MB limit` (`> 50*1024*1024`); `trackId = (idGenerator ?? const Uuid().v4)()`; `audioPath = '$userId/$trackId.mp3'`; format cover dari `coverExtension` trim/lowercase/strip titik: `jpg|jpeg` → `(jpg, image/jpeg)`, `png` → `(png, image/png)`, `webp` → `(webp, image/webp)`, lainnya → `(jpg, image/jpeg)`; cover path `'$userId/$trackId.$ext'`; `storage.upload(bucket:'audio', path: audioPath, bytes: input.audioBytes, contentType:'audio/mpeg')`; lalu cover jika ada; cover gagal → `remove('audio', [audioPath])` best-effort lalu rethrow; lalu `remote.insertTrack(TrackRow(... durationMs: clampDurationMs(input.durationMs), artist: input.artist, album: input.album ...))`; insert gagal → hapus cover (jika ada) lalu audio best-effort, rethrow; return `Track` hasil mapping row (thumbnail null, isLiked false).
- `deleteTrack`: jika `audioPath` nonblank hapus `storage.remove('audio', [audioPath])`; jika `coverPath` nonblank hapus cover; baru `remote.deleteTrackRow(userId, track.videoId)`. Jangan best-effort pada delete storage: kegagalan menghentikan sebelum row dihapus.
- `getSignedAudioUrl`: cek audioPath nonblank else `ValidationException('Track has no audio')`; `storage.createSignedUrl('audio', audioPath, expiresIn: 3600)`; null → throw `AppException('Track has no audio')`.
- `getSignedAudioUrls`: tracks dengan audioPath nonblank; kosong → `{}`; coba batch `createSignedUrls('audio', paths)` (catch → map kosong); hasilkan map `trackId -> url`; untuk setiap track yang belum punya url, coba `getSignedAudioUrl(track)` satu per satu dan abaikan kegagalan per-track; return map.
- `getLikedTracks`: `likedIds = await listLikedSongIds(userId)`; `rowsById` dari `listTracks`; `likedIds.mapNotNull { rowsById[it] }` dengan `isLiked: true` + signed cover (batch untuk cover yang ada di hasil).
- `setLiked`: `liked ? insertLikedSong : deleteLikedSong`.

`SupabaseTrackRemoteDataSource` memakai untyped `client.from('tracks')`/`from('liked_songs')` (tanpa codegen): select `.eq('user_id', userId).order('created_at', ascending: false)`; search `.eq('user_id', userId).or(buildSearchFilter(pattern)).order('created_at', ascending: false)`; liked IDs `.from('liked_songs').select('track_id').eq('user_id', userId).order('liked_at', ascending: false)`; insert `TrackRow.toInsertMap()`; delete `.delete().eq('user_id', userId).eq('id', trackId)`; insert liked `.upsert({'user_id': userId, 'track_id': trackId}, ignoreDuplicates: true)`; delete liked `.delete().eq('user_id', userId).eq('track_id', trackId)`.
`SupabaseStorageGateway`: `uploadBinary(path, bytes, fileOptions: FileOptions(contentType: contentType, upsert: false))`; `createSignedUrl` mengembalikan `String?`; `createSignedUrls` memetakan `SignedUrlSuccess.path/url` dan mengabaikan `SignedUrlFailure` (nilai null); `remove(paths)`.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/library/supabase_track_repository_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib/core/supabase flutter/lib/features/library flutter/test/features/library
git commit -m "feat(flutter): add Supabase track repository and gateways"
```

---

### Task 4: Playlist Repository

**Files:**
- Create: `flutter/lib/features/library/domain/playlist_repository.dart`, `flutter/lib/features/library/data/supabase_playlist_repository.dart`
- Modify: `flutter/lib/core/supabase/gateways.dart` (tambah `PlaylistRemoteDataSource`), `flutter/lib/core/supabase/supabase_gateways.dart` (implementasi)
- Test: `flutter/test/features/library/supabase_playlist_repository_test.dart`

**Interfaces:**
- Consumes: Task 2 model, Task 3 `StorageGateway`/`TrackRow`/`PlaylistRow`/`PlaylistTrackRow`.
- Produces:
  - `abstract class PlaylistRemoteDataSource { Future<List<PlaylistRow>> listPlaylists(String userId); Future<List<PlaylistTrackRow>> listPlaylistTracks(String userId, String playlistId); Future<void> insertPlaylist({required String id, required String userId, required String name, String? description}); Future<void> deletePlaylistRow(String userId, String playlistId); Future<void> insertPlaylistTrack(String playlistId, String trackId, int position); Future<void> deletePlaylistTrack(String playlistId, String trackId); Future<void> updatePlaylistTrackPosition(String playlistId, String trackId, int position); }`
  - `abstract class PlaylistRepository { Future<List<Playlist>> getPlaylists(); Future<List<Track>> getPlaylistTracks(String playlistId); Future<Playlist> createPlaylist(String name, String? description); Future<void> deletePlaylist(String playlistId); Future<void> addTrack(String playlistId, String trackId); Future<void> removeTrack(String playlistId, String trackId); Future<void> reorderTracks(String playlistId, List<String> orderedTrackIds); }`
  - `class SupabasePlaylistRepository implements PlaylistRepository { SupabasePlaylistRepository({required PlaylistRemoteDataSource remote, required StorageGateway storage, required String? Function() currentUserId, String Function()? idGenerator}); }`
  - `class SupabasePlaylistRemoteDataSource implements PlaylistRemoteDataSource`

- [ ] **Step 1: Tulis test yang gagal**

Test fake remote + storage:
```dart
test('unsigned repo throws Not signed in', () async {
  await expectLater(repo.getPlaylists(), throwsA(isA<ValidationException>()));
});
test('getPlaylists maps rows with track count and ownership', () async {
  remote.playlists = [PlaylistRow.fromMap({'id': 'p1', 'user_id': 'u1', 'name': 'Mix', 'description': null, 'track_count': 3})];
  final list = await repo.getPlaylists();
  expect(list.single.title, 'Mix');
  expect(list.single.trackCount, 3);
  expect(list.single.isOwner, isTrue);
});
test('getPlaylistTracks sorts by position, signs covers in batch, keeps missing cover null', () async {
  remote.tracks = [rowTrack(position: 1, id: 'b', cover: 'u/b.jpg'), rowTrack(position: 0, id: 'a')];
  storage.signedUrls['covers'] = ['u/b.jpg': 'https://b'];
  final tracks = await repo.getPlaylistTracks('p1');
  expect(tracks.map((t) => t.videoId), ['a', 'b']);
  expect(tracks.map((t) => t.thumbnailUrl), [null, 'https://b']);
});
test('createPlaylist trims title, rejects blank, normalizes blank description to null', () async {
  await expectLater(repo.createPlaylist('  ', null), throwsA(predicate((e) => e.toString().contains('Playlist name is required'))));
  final p = await repo.createPlaylist('  Road Trip ', '   ');
  expect(p.title, 'Road Trip');
  expect(remote.insertedPlaylists.single.description, isNull);
  expect(p.playlistId, 'playlist-1');
});
test('addTrack is no-op when already present, else appends max position + 1', () async {
  remote.tracks = [rowTrack(position: 0, id: 'a'), rowTrack(position: 4, id: 'b')];
  await repo.addTrack('p1', 'a');
  expect(remote.insertedTrackCalls, isEmpty);
  await repo.addTrack('p1', 'c');
  expect(remote.insertedTrackCalls.single, (playlistId: 'p1', trackId: 'c', position: 5));
});
test('removeTrack deletes then densifies remaining positions 0..n-1', () async {
  remote.tracksAfterDelete = [rowTrack(position: 1, id: 'b'), rowTrack(position: 3, id: 'c')];
  await repo.removeTrack('p1', 'a');
  expect(remote.deletedTrackCalls, [('p1', 'a')]);
  expect(remote.positionUpdates, [('p1', 'b', 0), ('p1', 'c', 1)]);
});
test('reorderTracks rejects non-permutation before any write', () async {
  remote.tracks = [rowTrack(position: 0, id: 'a'), rowTrack(position: 1, id: 'b')];
  await expectLater(repo.reorderTracks('p1', ['a']), throwsA(predicate((e) => e.toString().contains('Track order does not match playlist tracks'))));
  await expectLater(repo.reorderTracks('p1', ['a', 'a']), throwsA(isA<ValidationException>()));
  expect(remote.positionUpdates, isEmpty);
});
test('reorderTracks writes ordered ids as positions 0..n-1', () async {
  remote.tracks = [rowTrack(position: 0, id: 'a'), rowTrack(position: 1, id: 'b')];
  await repo.reorderTracks('p1', ['b', 'a']);
  expect(remote.positionUpdates, [('p1', 'b', 0), ('p1', 'a', 1)]);
});
test('deletePlaylist filters by userId and id', () async {
  await repo.deletePlaylist('p1');
  expect(remote.deletedPlaylists, [('u1', 'p1')]);
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/library/supabase_playlist_repository_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi**

`SupabasePlaylistRepository`: semua method cek `currentUserId()` → `ValidationException('Not signed in')`. `getPlaylists` map `PlaylistRow` → `Playlist(playlistId: id, title: name, description, thumbnailUrl: null, trackCount, isOwner: true)`. `getPlaylistTracks`: `listPlaylistTracks` di-sort `position`, batch sign cover (gagal → map kosong), map `TrackRow` → `Track` seperti Task 3. `createPlaylist`: trim name, kosong → `ValidationException('Playlist name is required')`; description trim lalu null jika kosong; id dari `idGenerator` default `Uuid().v4`; panggil `insertPlaylist`; return `Playlist(playlistId: id, title: trimmedName, description: normalized, trackCount: 0, isOwner: true)`. `deletePlaylist` panggil `deletePlaylistRow`. `addTrack`: list rows; jika ada `trackId` return; `nextPosition = (rows.isEmpty ? -1 : rows.map(position).reduce(max)) + 1`; insert. `removeTrack`: `deletePlaylistTrack`, list ulang, sort position, `forEachIndexed` update posisi = index. `reorderTracks`: list rows, cek `orderedTrackIds.length == rows.length && orderedTrackIds.toSet().length == rows.length && setEquals(...)`; gagal → `ValidationException('Track order does not match playlist tracks')`; lalu update posisi tiap index.
`SupabasePlaylistRemoteDataSource`: query `playlists` dengan count `playlist_tracks(count)` → map `track_count`; `listPlaylistTracks` gunakan nested select `playlist_tracks?select=position,track_id,tracks(*)` (ubah ke `PlaylistTrackRow`); insert playlist; delete dengan `.eq('user_id', userId).eq('id', playlistId)`; insert track; delete track; update position `.update({'position': position}).eq('playlist_id', playlistId).eq('track_id', trackId)`.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/library/supabase_playlist_repository_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib/core/supabase flutter/lib/features/library flutter/test/features/library
git commit -m "feat(flutter): add Supabase playlist repository"
```

---

### Task 5: History Repository

**Files:**
- Create: `flutter/lib/features/history/domain/history_repository.dart`, `flutter/lib/features/history/data/supabase_history_repository.dart`
- Modify: `flutter/lib/core/supabase/gateways.dart` (tambah `HistoryRemoteDataSource`), `flutter/lib/core/supabase/supabase_gateways.dart` (implementasi)
- Test: `flutter/test/features/history/supabase_history_repository_test.dart`

**Interfaces:**
- Consumes: Task 2 models, Task 3 `TrackRepository`/`HistoryRow`.
- Produces:
  - `abstract class HistoryRemoteDataSource { Future<void> insertPlayHistory(String userId, String trackId); Future<List<HistoryRow>> listPlayHistory(String userId, int limit); }`
  - `abstract class HistoryRepository { Future<void> recordPlay(String trackId); Future<List<HistoryEntry>> getRecent({int limit = 100}); }`
  - `class SupabaseHistoryRepository implements HistoryRepository { SupabaseHistoryRepository({required HistoryRemoteDataSource remote, required TrackRepository trackRepository, required String? Function() currentUserId}); }`
  - `class SupabaseHistoryRemoteDataSource implements HistoryRemoteDataSource`

- [ ] **Step 1: Tulis test yang gagal**

```dart
test('recordPlay no-ops silently when signed out or remote fails', () async {
  // currentUserId null -> completes normally, remote not called
  // remote insert throws -> completes normally
});
test('getRecent unsigned throws Not signed in', () async {
  await expectLater(repo.getRecent(), throwsA(isA<ValidationException>()));
});
test('getRecent coerces limit into 1..100', () async {
  await repo.getRecent(limit: 0); expect(remote.lastLimit, 1);
  await repo.getRecent(limit: 500); expect(remote.lastLimit, 100);
});
test('getRecent preserves remote order, skips deleted tracks, keeps timestamp string', () async {
  remote.rows = [HistoryRow(trackId: 'gone', playedAt: 't3'), HistoryRow(trackId: 'a', playedAt: 't2'), HistoryRow(trackId: 'b', playedAt: 't1')];
  trackRepo.tracks = [track('a'), track('b')];
  final entries = await repo.getRecent();
  expect(entries.map((e) => e.track.videoId), ['a', 'b']);
  expect(entries.map((e) => e.playedAt), ['t2', 't1']);
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/history/supabase_history_repository_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi**

`recordPlay`: `userId = currentUserId(); if (userId == null) return; try { await remote.insertPlayHistory(userId, trackId); } catch (_) {}` (kegagalan history tidak boleh mengganggu playback). `getRecent`: userId null → `throw ValidationException('Not signed in')`; `effectiveLimit = limit.clamp(1, 100)`; `rows = await remote.listPlayHistory(userId, effectiveLimit)`; `tracks = await trackRepository.getTracks()`; `byId = {for (final t in tracks) t.videoId: t}`; `rows.where((r) => byId.containsKey(r.trackId)).map(...HistoryEntry(track: byId[r.trackId]!, playedAt: r.playedAt))` — pertahankan urutan remote.
`SupabaseHistoryRemoteDataSource`: insert `{'user_id': userId, 'track_id': trackId}` ke `play_history`; list select nested `play_history?select=track_id,played_at` `.eq('user_id', userId).order('played_at', ascending: false).limit(limit)`.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/history/supabase_history_repository_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib/core/supabase flutter/lib/features/history flutter/test/features/history
git commit -m "feat(flutter): add Supabase history repository"
```

---

### Task 6: Auth Gateway, Session Controller, Repository Providers, dan Auth Screen

**Files:**
- Create: `flutter/lib/features/auth/domain/auth_gateway.dart`, `flutter/lib/features/auth/data/supabase_auth_gateway.dart`, `flutter/lib/features/auth/presentation/auth_providers.dart`, `flutter/lib/features/auth/presentation/auth_screen.dart`, `flutter/lib/features/library/presentation/library_providers.dart`, `flutter/lib/features/history/presentation/history_providers.dart`
- Test: `flutter/test/features/auth/session_controller_test.dart`, `flutter/test/features/auth/auth_screen_test.dart`

**Interfaces:**
- Consumes: Task 2 Auth models/errors, Task 3–5 repositories/remote data sources/storage gateway, Task 1 `supabaseConfigProvider`, `supabaseClientProvider`.
- Produces:
  - `abstract class AuthGateway { Future<AuthSession?> currentSession(); Future<AuthUser> signUp(String email, String password); Future<AuthUser> signIn(String email, String password); Future<void> signOut(); }`
  - `class SupabaseAuthGateway implements AuthGateway { SupabaseAuthGateway(SupabaseClient client); }`
  - `class SessionController extends Notifier<AuthState> { Future<void> ensureInitialized(); Future<void> signIn(String email, String password); Future<void> signUp(String email, String password); Future<void> signOut(); String? get currentUserId; }`
  - `final authGatewayProvider = Provider<AuthGateway>(...)`; `final sessionControllerProvider = NotifierProvider<SessionController, AuthState>(SessionController.new)`
  - `final trackRepositoryProvider = Provider<TrackRepository>(...)`; `final playlistRepositoryProvider = Provider<PlaylistRepository>(...)` (di `library_providers.dart`)
  - `final historyRepositoryProvider = Provider<HistoryRepository>(...)` (di `history_providers.dart`)

- [ ] **Step 1: Tulis test yang gagal**

`test/features/auth/session_controller_test.dart` memakai fake `AuthGateway` dan `ProviderContainer(overrides: [authGatewayProvider.overrideWithValue(fake)])`:
```dart
test('ensureInitialized restores session once and is idempotent', () async {
  fake.session = const AuthSession(userId: 'u1', email: 'demo@sonara.app');
  final c = container.read(sessionControllerProvider.notifier);
  await c.ensureInitialized();
  await c.ensureInitialized();
  expect(container.read(sessionControllerProvider), isA<AuthSignedIn>());
  expect(fake.currentSessionCalls, 1);
  expect(c.currentUserId, 'u1');
});
test('ensureInitialized maps null/exception to SignedOut', () async { ... });
test('signIn validates email and password before gateway', () async {
  await expectLater(c.signIn('  ', '123456'), throwsA(isA<ValidationException>().having((e) => e.message, 'message', 'Email is required')));
  await expectLater(c.signIn('a@b.c', '12345'), throwsA(isA<ValidationException>().having((e) => e.message, 'message', 'Password must be at least 6 characters')));
  expect(fake.signInCalls, isEmpty);
});
test('signIn trims email and sets SignedIn; failure leaves previous state', () async {
  await c.signIn(' demo@sonara.app ', 'sonara12345');
  expect(fake.signInCalls.single, ('demo@sonara.app', 'sonara12345'));
  expect(container.read(sessionControllerProvider), isA<AuthSignedIn>());
});
test('signOut always clears local state even when gateway throws', () async {
  // start SignedIn; fake.signOutError = Exception('network')
  await expectLater(c.signOut(), throwsA(isA<AppException>()));
  expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
});
```
`test/features/auth/auth_screen_test.dart` (override `authGatewayProvider`, `supabaseConfigProvider` configured) pump `MaterialApp(home: AuthScreen())`:
- submit kosong → teks `Email is required.`, gateway tidak dipanggil.
- mode `Create account`, password `abcdef`, confirm `abcdeg` → `Passwords do not match.`
- fake signIn memakai `Completer`: setelah tap tombol submit, tombol disabled dan ada `CircularProgressIndicator`; tap kedua tidak menambah panggilan; selesai → fake error ditampilkan + tombol `Dismiss` menghapus error.
- sukses signIn → `container.read(sessionControllerProvider)` menjadi `AuthSignedIn`.
- `SupabaseConfig(url: '', anonKey: '')` → tampil `kSupabaseNotConfiguredMessage`.

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/auth/session_controller_test.dart test/features/auth/auth_screen_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi**

`SupabaseAuthGateway`: `currentSession()` memanggil `client.auth.currentSession`, exception → null, session/user null → null; `signIn` `client.auth.signInWithPassword(email: email, password: password)` lalu baca `response.user ?? client.auth.currentUser`, null → `AppException('Sign in did not produce a user session.')`; `signUp` `client.auth.signUp(email: email, password: password)`, `response.user == null` → `AppException('Sign up did not return a user. Please confirm your email and sign in.')`; `signOut` `client.auth.signOut()`. Kembalikan `AuthUser(userId: user.id, email: user.email ?? email)`.

`SessionController`: `build()` mengembalikan `const AuthLoading()` dan memanggil `Future.microtask(ensureInitialized)`; `ensureInitialized` idempotent (simpan Future in-flight; sukses → `AuthSignedIn(session)` atau `AuthSignedOut()`; kegagalan/cancel tidak menandai initialized). `signIn`/`signUp` validasi: email trim kosong → `ValidationException('Email is required')`; password.length < 6 → `ValidationException('Password must be at least 6 characters')`; panggil gateway dengan email trim; sukses → state `AuthSignedIn(AuthSession(userId: user.userId, email: user.email))`; error gateway dibungkus `AppException(friendlyErrorMessage(e, fallback: 'Authentication failed.'))` dan state sebelumnya dipertahankan. `signOut`: coba gateway; `finally` state = `const AuthSignedOut()`; error gateway dibungkus `AppException(friendlyErrorMessage(e, fallback: 'Could not log out.'))`. `currentUserId`: `(state as AuthSignedIn?)?.session.userId`.

Repository providers: `trackRepositoryProvider`/`playlistRepositoryProvider` membuat `SupabaseTrackRepository`/`SupabasePlaylistRepository` dengan `SupabaseTrackRemoteDataSource`/`SupabasePlaylistRemoteDataSource` + `SupabaseStorageGateway` dari `supabaseClientProvider`, `currentUserId: () => ref.read(sessionControllerProvider).currentUserId`; `historyRepositoryProvider` membuat `SupabaseHistoryRepository` dengan remote + `ref.watch(trackRepositoryProvider)` + currentUserId yang sama.

`AuthScreen`: StatefulWidget dengan enum lokal `_AuthMode.signIn/signUp`; judul `Sonara`, tagline `Your music, your library.`, TabBar `Sign in` / `Create account`; field Email, Password, Confirm password (hanya sign up) dengan key `email-field`, `password-field`, `confirm-password-field`; submit `FilledButton` key `auth-submit` label `Sign in`/`Create account`, saat loading menampilkan `CircularProgressIndicator` dan disabled; validasi lokal persis `Email is required.`, `Password must be at least 6 characters.`, `Passwords do not match.`; error card dengan teks error + `TextButton` `Dismiss` key `auth-dismiss`; pindah tab mengosongkan confirm password dan error. Jika `supabaseConfigProvider` tidak configured tampilkan `kSupabaseNotConfiguredMessage` dan tombol submit disabled. Panggil `sessionControllerProvider.notifier.signIn/signUp`, tangkap `AppException`/lainnya → tampil `friendlyErrorMessage(e, fallback: 'Authentication failed.')`; selesai reset password/confirm (loading false). Jangan navigasi manual.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/auth/session_controller_test.dart test/features/auth/auth_screen_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib/features/auth flutter/lib/features/library/presentation/library_providers.dart flutter/lib/features/history/presentation/history_providers.dart flutter/test/features/auth
git commit -m "feat(flutter): add Supabase auth, session controller, and login screen"
```

---

### Task 7: Persistensi Tema dan Wiring Tema Aplikasi

**Files:**
- Create: `flutter/lib/features/settings/domain/theme_repository.dart`, `flutter/lib/features/settings/data/shared_prefs_theme_repository.dart`, `flutter/lib/features/settings/presentation/theme_providers.dart`
- Modify: `flutter/lib/app.dart`, `flutter/lib/main.dart` (override `themeRepositoryProvider` otomatis lewat `sharedPreferencesProvider`), `flutter/test/app_test.dart`
- Test: `flutter/test/features/settings/theme_controller_test.dart`

**Interfaces:**
- Consumes: Task 1 `AppTheme`, `buildThemeData`, `sharedPreferencesProvider`; Task 2 error types.
- Produces:
  - `abstract class ThemeRepository { AppTheme read(); Future<void> save(AppTheme theme); }`
  - `class SharedPreferencesThemeRepository implements ThemeRepository { SharedPreferencesThemeRepository(SharedPreferences prefs); }` (key `theme`)
  - `final themeRepositoryProvider = Provider<ThemeRepository>((ref) => SharedPreferencesThemeRepository(ref.watch(sharedPreferencesProvider)));`
  - `class ThemeController extends Notifier<AppTheme> { @override AppTheme build(); Future<void> setTheme(AppTheme theme); }`; `final themeControllerProvider = NotifierProvider<ThemeController, AppTheme>(ThemeController.new)`
  - `class SonaraApp extends ConsumerWidget { const SonaraApp({super.key}); }` (watch `themeControllerProvider`)

- [ ] **Step 1: Tulis test yang gagal**

`theme_controller_test.dart` (SharedPreferences.setMockInitialValues):
```dart
test('shared prefs repository reads default and persists storage key', () async {
  SharedPreferences.setMockInitialValues({});
  final prefs = await SharedPreferences.getInstance();
  final repo = SharedPreferencesThemeRepository(prefs);
  expect(repo.read(), AppTheme.youtubeMusic);
  await repo.save(AppTheme.darkNoRed);
  expect(prefs.getString('theme'), 'dark_no_red');
  expect(repo.read(), AppTheme.darkNoRed);
});
test('controller updates state and saves theme', () async {
  // ProviderContainer with sharedPreferencesProvider override
  await container.read(themeControllerProvider.notifier).setTheme(AppTheme.darkNoRed);
  expect(container.read(themeControllerProvider), AppTheme.darkNoRed);
  expect(prefs.getString('theme'), 'dark_no_red');
});
```
Update `test/app_test.dart`: pump `ProviderScope(overrides: [sharedPreferencesProvider.overrideWithValue(prefs)], child: const SonaraApp())`, expect text `Sonara` and material primary `0xFFFF0000`; set prefs `theme: dark_no_red` before container creation → primary `0xFF8AB4F8` (tanpa flash tema).

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/settings/theme_controller_test.dart test/app_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi**

`SharedPreferencesThemeRepository.read()` = `AppTheme.fromStorage(prefs.getString('theme'))`; `save` = `await prefs.setString('theme', theme.storageKey)`. `ThemeController.build()` = `ref.watch(themeRepositoryProvider).read()`; `setTheme` set `state = theme` lalu `await repo.save(theme)`. `SonaraApp` menjadi `ConsumerWidget` yang `ref.watch(themeControllerProvider)` dan memakai `theme: buildThemeData(theme)`; `main.dart` tetap membaca prefs sebelum `runApp` sehingga build pertama sudah tema tersimpan (tidak ada kilatan tema). `main.dart` tidak lagi mengirim argumen `theme` ke `SonaraApp`.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/settings/theme_controller_test.dart test/app_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib/features/settings flutter/lib/app.dart flutter/lib/main.dart flutter/test/features/settings flutter/test/app_test.dart
git commit -m "feat(flutter): persist and wire app theme"
```

---

### Task 8: Playback Engine, PlayerController, dan Provider

**Files:**
- Create: `flutter/lib/features/player/domain/playback_engine.dart`, `flutter/lib/features/player/domain/player_controller.dart`, `flutter/lib/features/player/data/just_audio_engine.dart`, `flutter/lib/features/player/presentation/player_providers.dart`
- Test: `flutter/test/features/player/player_controller_test.dart`

**Interfaces:**
- Consumes: Task 2 `PlaybackSnapshot`/`RepeatMode`/`LikeStatus`/Track/errors, Task 3 `TrackRepository.getSignedAudioUrls`/`getSignedAudioUrl`/`setLiked`, Task 5 `HistoryRepository.recordPlay`.
- Produces:
  - `class EngineQueueItem { final String trackId, url, title, artist; final String? artUrl; const EngineQueueItem({required this.trackId, required this.url, required this.title, required this.artist, this.artUrl}); }`
  - `abstract class PlaybackEngine { Stream<int?> get currentIndexStream; Stream<bool> get playingStream; Stream<Duration> get positionStream; Stream<Duration> get durationStream; Stream<bool> get completedStream; Future<void> setQueue(List<EngineQueueItem> items, {required int initialIndex}); Future<void> playIndex(int index); Future<void> play(); Future<void> pause(); Future<void> seek(Duration position); Future<void> setVolume(double volume); Future<void> setLoopMode(RepeatMode mode); Future<void> stop(); Future<void> dispose(); }`
  - `class JustAudioEngine implements PlaybackEngine { JustAudioEngine({AudioPlayer? player}); }`
  - `class PlayerController extends Notifier<PlaybackSnapshot> { Future<void> playTrack(Track track, {List<Track> queue = const [], int index = 0}); Future<void> next(); Future<void> previous(); Future<void> playAt(int index); Future<void> togglePlayPause(); Future<void> pause(); Future<void> resume(); void seekTo(int positionMs); Future<void> setShuffle(bool enabled); void setRepeat(RepeatMode mode); void cycleRepeat(); void setVolume(double volume); void setMuted(bool muted); void toggleMute(); Future<void> toggleLike(); Future<void> setLiked(bool liked); void stop(); void clearError(); }`
  - `final playbackEngineProvider = Provider<PlaybackEngine>(...)`; `final playerControllerProvider = NotifierProvider<PlayerController, PlaybackSnapshot>(PlayerController.new)`

- [ ] **Step 1: Tulis test yang gagal**

`player_controller_test.dart` memakai `FakePlaybackEngine` (stream controllers broadcast, mencatat `setQueueCalls`, `playIndexCalls`, `seekCalls`, `volumeCalls`, `loopModeCalls`, `stopCalls`, methods emit currentIndex/playing/position/duration/completed), `FakeTrackRepository` (map trackId→url, daftar `signedAudioUrlsCalls`, optional `Completer` untuk race, `failLike`), `FakeHistoryRepository` (`recorded` list). Helper `container` override `playbackEngineProvider`, `trackRepositoryProvider`, `historyRepositoryProvider`. Test wajib:
```dart
test('playTrack resolves queue URLs in batch, sets queue, plays, records history once', () async {
  await controller.playTrack(track('a'), queue: [track('a'), track('b')], index: 0);
  expect(trackRepo.signedAudioUrlsCalls.single.map((t) => t.videoId), ['a', 'b']);
  expect(engine.setQueueCalls.single.items.map((i) => i.url), ['https://a', 'https://b']);
  expect(engine.playCalls, 1);
  expect(history.recorded, ['a']);
  expect(state.track!.videoId, 'a');
  expect(state.isPlaying, isTrue);
});
test('playTrack empty queue uses [track] and invalid index picks track id', () async {
  await controller.playTrack(track('a'));
  expect(state.queue.map((t) => t.videoId), ['a']);
  await controller.playTrack(track('b'), queue: [track('a'), track('b')], index: 99);
  expect(state.track!.videoId, 'b');
  expect(state.currentIndex, 1);
});
test('generation race: stale playTrack URL resolution does not override newer play', () async {
  // completer untuk 'a'; panggil playTrack(a) tanpa await, lalu playTrack(b) selesai,
  // selesaikan completer a -> state tetap b, engine tetap queue b, history hanya ['b']
});
test('partial URL failure filters queue and active failure sets Could not play this song.', () async {
  // urls: a null, b https://b -> playTrack(queue [a,b]) -> error, no setQueue
  // urls: a https://a, b null -> playTrack(queue [a,b]) -> queue [a], plays a
});
test('shuffle starts active track then shuffled rest; off restores original order keeping active', () async {
  await controller.playTrack(track('b'), queue: [track('a'), track('b'), track('c')], index: 1);
  controller.setShuffle(true);
  expect(state.queue.first.videoId, 'b');
  expect(state.queue.map((t) => t.videoId).toSet(), {'a', 'b', 'c'});
  expect(state.currentIndex, 0);
  // playAt(1) -> current second track; setShuffle(false) -> original order, currentIndex = index of active
});
test('next/previous honor repeat ALL boundaries and no-op at NONE', () async {
  // queue [a,b], index 0; previous -> seek 0; next -> b; at b next with NONE no-op;
  // repeat ALL: next from b -> a; previous from a -> b; repeat cycle none->all->one->none calls engine.setLoopMode
});
test('playAt invalid index sets error "Invalid queue index: 9"', () async {
  await controller.playAt(9);
  expect(state.error, 'Invalid queue index: 9');
});
test('engine auto-advance updates current index and records history once; repeat one same index does not duplicate', () async {
  // playTrack(a,[a,b]); engine.emitIndex(1) -> state b, history ['a','b']; engine.emitIndex(1) again -> still ['a','b']
});
test('completed at end with repeat NONE stops at last duration; repeat ALL/ONE rely on engine loop mode', () async {
  // play a at queue [a] repeat none; engine.emitCompleted(true) -> isPlaying false, positionMs = a.durationMs
  // setRepeat(all)/setRepeat(one) -> engine.loopModeCalls last all/one
});
test('seek clamps to 0..duration; volume clamps 0..1; mute sends 0 and unmute restores', () async {
  // durationMs 100000 -> seek -5 -> 0, 200000 -> 100000; volume -1 -> 0, 2 -> 1; mute -> engine volume 0; unmute -> 1
});
test('toggleLike success updates active track, queue, original queue; failure leaves state and sets error', () async {
  // like success -> track.isLiked true, likeStatus like, queue entry true; second toggle false
  // repo.failLike = true -> state unchanged, error 'Could not update like.'
});
test('resume without track sets No track loaded; before queue loaded sets No audio source loaded', () async {
  await controller.resume(); expect(state.error, 'No track loaded');
  await expectLater(controller.toggleLike(), ...); // no track -> error 'No track loaded'
});
test('stop clears queue/track/shuffle/repeat, stops engine, and cancels in-flight play', () async {
  // playTrack(a); stop(); -> state reset except volume/muted; engine.stopCalls == 1
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/player/player_controller_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi PlaybackEngine & JustAudioEngine**

`JustAudioEngine` constructor: `player ?? AudioPlayer()`; inisialisasi `AudioSession.instance.then((s) => s.configure(const AudioSessionConfiguration.music()))`. Streams dipetakan dari `AudioPlayer`: `currentIndexStream` → `currentIndexStream`; `playingStream` → `playingStream`; `positionStream`; `durationStream` → map null ke `Duration.zero`; `completedStream` → `processingStateStream.map((s) => s == ProcessingState.completed).distinct()`. `setQueue`: `ConcatenatingAudioSource(children: [for (final item in items) AudioSource.uri(Uri.parse(item.url), tag: MediaItem(id: item.trackId, title: item.title, artist: item.artist, artUri: item.artUrl == null ? null : Uri.tryParse(item.artUrl!)))])` lalu `player.setAudioSource(source, initialIndex: initialIndex)`. `playIndex`: `await player.seek(Duration.zero, index: index); unawaited(player.play());` (jangan await `play()` karena Future selesai saat pause/stop). `play`: `unawaited(player.play())`; `pause`/`seek`/`setVolume`/`stop`/`dispose` meneruskan ke player. `setLoopMode`: `none → LoopMode.off`, `all → LoopMode.all`, `one → LoopMode.one` via `player.setLoopMode`.

- [ ] **Step 4: Implementasi PlayerController**

Field internal: `_generation`, `_resolvedUrls`, `_engineHasQueue`, `_originalQueue`, subscriptions stream, `Random`. `build()` membuat state `const PlaybackSnapshot()`, subscribe ke 5 stream dan daftarkan `ref.onDispose` untuk cancel; subscription menangani:
- `currentIndexStream`: jika `index != null && index != state.currentIndex && index in queue bounds` → set track = queue[index], currentIndex, positionMs 0, likeStatus dari track.isLiked; panggil `_recordHistorySafe(track)`.
- `playingStream`: update `isPlaying` (kecuali jika state.track null).
- `positionStream`: jika track nonnull clamp `0..durationMs` (jika duration > 0) lalu update `positionMs` jika beda.
- `durationStream`: update `durationMs = max(0, d.inMilliseconds)`.
- `completedStream` true: jika track/queue kosong return; jika `repeatMode == RepeatMode.none && currentIndex == queue.length - 1` → set `isPlaying = false`, `positionMs = queue[currentIndex].durationMs`. Mode all/one ditangani engine `LoopMode`; untuk track terakhir mode all, engine mengubah currentIndex ke 0 (ditangani currentIndexStream).
`playTrack` sesuai deskripsi di atas: hitung `effectiveQueue`/`effectiveIndex`; `gen = ++_generation`; siapkan `nextQueue` (shuffle aktif: `_originalQueue = effectiveQueue`, buang track aktif, `[track, ...rest.shuffled(_random)]`, index 0; selain itu `_originalQueue = effectiveQueue`, index efektif); set state awal (track, queue, currentIndex, isPlaying false, positionMs 0, durationMs 0, likeStatus dari `track.isLiked`, error null); `urls = await trackRepository.getSignedAudioUrls(nextQueue)`; cek `gen != _generation` → return; `playable = nextQueue.where(urls[id] != null).toList()`; jika track aktif tidak ada di playable → set `error: 'Could not play this song.'`, isPlaying false, return; `target = playable.indexWhere(id == track.videoId)`; `_resolvedUrls = urls`; `_engineHasQueue = true`; update state queue `playable`, currentIndex `target`, track `playable[target]`; `await engine.setQueue(_itemsFor(playable, urls), initialIndex: target)`; `await engine.setLoopMode(state.repeatMode)`; `await engine.setVolume(_effectiveVolume)`; `await engine.play()`; update state isPlaying true; `_recordHistorySafe(activeTrack)`. Semua error dari repo/engine ditangkap → state error `friendlyErrorMessage(e, fallback: 'Could not play this song.')` + isPlaying false (jangan lempar).
`loadQueueIndex(index)`: validasi index (invalid → error `Invalid queue index: $index`); `gen=++_generation`; track = queue[index]; url = `_resolvedUrls[track.videoId]`; set state track/currentIndex/position 0/isPlaying false/likeStatus/error null; jika url null resolve `getSignedAudioUrl(track)` dengan cek gen (catch → error 'Could not play this song.'); cek gen; panggil `engine.setLoopMode`, `engine.setVolume`, `engine.playIndex(index)`; set isPlaying true; record history sekali. `next`/`previous`/`playAt` memakai `loadQueueIndex` sesuai aturan Kotlin (next: index<last → +1; else repeat ALL → 0; else no-op. previous: index>0 → -1; else repeat ALL && length>1 → last; else seekTo(0). playAt invalid → error `Invalid queue index: $index`).
`setShuffle`: jika sama return; aktif tanpa track → set shuffle true saja; aktif dengan track: `_originalQueue = state.queue`, `[current, ...rest tanpa current diacak]`, currentIndex 0, shuffle true, rebuild engine queue dengan `_resolvedUrls` + `setQueue(initialIndex: 0)`, `setLoopMode`, `setVolume`, dan `play()` bila sebelumnya playing (state isPlaying dipertahankan). Nonaktif: restored `_originalQueue` jika nonempty; cari index track aktif (fallback 0); set queue/currentIndex/shuffle false; rebuild engine queue initialIndex tsb; resume bila sebelumnya playing. Pada kedua arah rebuild, saring queue agar hanya berisi track yang ada di `_resolvedUrls` (track yang URL-nya gagal tidak boleh masuk engine) dan sesuaikan index track aktif setelah penyaringan; bila track aktif tidak punya URL, set error `Could not play this song.` tanpa memanggil engine. Proses rebuild dibungkus try/catch → error fallback `Could not play this song.`.
`setRepeat`: set state lalu `engine.setLoopMode(mode)` (fire-and-forget dengan catch → error). `cycleRepeat`: `none→all→one→none`. `setVolume`: clamp 0..1, simpan state, `engine.setVolume(_effectiveVolume)`; `setMuted`: update state, `engine.setVolume(_effectiveVolume)`; `toggleMute`; `_effectiveVolume = muted ? 0 : volume`.
`setLiked`: track null → error `No track loaded`; panggil repo; gagal → state error `friendlyErrorMessage(e, fallback: 'Could not update like.')` tanpa ubah track/queue/likeStatus; sukses update `_originalQueue`, state.track, state.queue entries dengan videoId sama, likeStatus `like`/`indifferent`. `toggleLike`: liked = `track.isLiked || likeStatus == like`; panggil `setLiked(!liked)`.
`togglePlayPause`: playing ? pause : resume. `pause`: `engine.pause()`, state isPlaying false. `resume`: track null → error `No track loaded`; `!_engineHasQueue` → error `No audio source loaded`; `engine.play()`, state isPlaying true, error null; catch error `Could not play this song.`. `seekTo`: clamp `0..durationMs` bila duration > 0 else max 0; `engine.seek(Duration(milliseconds: clamped))`; update positionMs. `stop`: `_generation++`, `engine.stop()`, `_engineHasQueue=false`, `_resolvedUrls.clear()`, `_originalQueue.clear()`, state copy track null/queue []/currentIndex 0/isPlaying false/positionMs 0/durationMs 0/likeStatus indifferent/shuffle false/repeatMode none/error null (volume & muted dipertahankan). `clearError` → state.error null. `_recordHistorySafe`: `try { await historyRepository.recordPlay(track.videoId); } catch (_) {}` — dipanggil sekali per load baru; guard duplikasi dengan state.currentIndex/track check pada `currentIndexStream`.
`player_providers.dart`: `playbackEngineProvider` membuat `JustAudioEngine`, `ref.onDispose(engine.dispose)`; `playerControllerProvider` `NotifierProvider`.

- [ ] **Step 5: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/player/player_controller_test.dart`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add flutter/lib/features/player flutter/test/features/player
git commit -m "feat(flutter): add playback engine wrapper and player controller"
```

---

### Task 9: Router, Shell 5 Tab, Auth Gate, dan Redirect

**Files:**
- Create: `flutter/lib/core/router/app_router.dart`, `flutter/lib/core/navigation/app_shell.dart`, `flutter/lib/core/navigation/placeholder_screen.dart`
- Modify: `flutter/lib/app.dart`, `flutter/lib/features/auth/presentation/auth_screen.dart`, `flutter/test/app_test.dart`, `flutter/test/features/auth/auth_screen_test.dart`
- Test: `flutter/test/core/router/app_router_test.dart`

**Interfaces:**
- Consumes: Task 6 `SessionController`/`sessionControllerProvider`/`AuthScreen`, Task 7 `themeControllerProvider`/`SonaraApp`.
- Produces:
  - `GoRouter createAppRouter({required Listenable refreshListenable, required AuthState Function() readAuthState})`
  - `final routerProvider = Provider<GoRouter>(...)`
  - `class AppShell extends StatelessWidget { const AppShell({super.key, required this.navigationShell}); }` — `NavigationBar` 5 destinasi label `Library`, `Playing`, `Search`, `History`, `Settings`; ikon `Icons.library_music`, `Icons.play_circle`, `Icons.search`, `Icons.history`, `Icons.settings`; key `nav-library`, `nav-playing`, `nav-search`, `nav-history`, `nav-settings`.
  - `class PlaceholderScreen extends StatelessWidget { const PlaceholderScreen({super.key, required this.title, required this.keyName}); }` → `Scaffold(appBar: AppBar(title: Text(title)), body: Center(child: Text(title, key: ValueKey('screen-$keyName'))))`.

- [ ] **Step 1: Tulis test yang gagal**

`test/core/router/app_router_test.dart` (fake `AuthGateway` sesi null atau `AuthSession(userId: 'u1', email: 'demo@sonara.app')`; override `sharedPreferencesProvider`, `supabaseConfigProvider` configured, `authGatewayProvider`):
```dart
testWidgets('signed out user is redirected to AuthScreen', (tester) async {
  await pumpApp(tester, session: null);
  await tester.pumpAndSettle();
  expect(find.byType(AuthScreen), findsOneWidget);
  expect(find.byType(NavigationBar), findsNothing);
});
testWidgets('signed in user lands on /library with 5 single-line labels at 360dp', (tester) async {
  tester.view.physicalSize = const Size(360 * 3, 640 * 3);
  tester.view.devicePixelRatio = 3;
  addTearDown(tester.view.reset);
  await pumpApp(tester, session: const AuthSession(userId: 'u1', email: 'demo@sonara.app'));
  await tester.pumpAndSettle();
  expect(find.byKey(const ValueKey('screen-library')), findsOneWidget);
  expect(find.byType(NavigationBar), findsOneWidget);
  for (final label in ['Library', 'Playing', 'Search', 'History', 'Settings']) {
    expect(find.text(label), findsOneWidget);
    expect(tester.getSize(find.text(label)).height, lessThan(20), reason: '$label must not wrap');
  }
});
testWidgets('tabs switch branches and nested library routes keep the bottom bar', (tester) async {
  final container = await pumpApp(tester, session: signedIn);
  await tester.tap(find.byKey(const ValueKey('nav-search')));
  await tester.pumpAndSettle();
  expect(find.byKey(const ValueKey('screen-search')), findsOneWidget);
  container.read(routerProvider).go('/library/upload');
  await tester.pumpAndSettle();
  expect(find.byKey(const ValueKey('screen-upload')), findsOneWidget);
  expect(find.byType(NavigationBar), findsOneWidget);
  container.read(routerProvider).go('/library/playlists/p1');
  await tester.pumpAndSettle();
  expect(find.byKey(const ValueKey('screen-playlist-detail')), findsOneWidget);
});
testWidgets('signOut redirects back to AuthScreen and auth loading shows spinner', (tester) async {
  final container = await pumpApp(tester, session: signedIn);
  await tester.pumpAndSettle();
  await container.read(sessionControllerProvider.notifier).signOut();
  await tester.pumpAndSettle();
  expect(find.byType(AuthScreen), findsOneWidget);
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/core/router/app_router_test.dart`
Expected: FAIL karena router/AppShell belum ada.

- [ ] **Step 3: Implementasi router, shell, dan auth loading**

`createAppRouter`:
```dart
final router = GoRouter(
  initialLocation: '/library',
  refreshListenable: refreshListenable,
  redirect: (context, state) {
    final auth = readAuthState();
    final onLogin = state.matchedLocation == '/login';
    if (auth is AuthSignedIn) return onLogin ? '/library' : null;
    return onLogin ? null : '/login'; // AuthLoading & AuthSignedOut
  },
  routes: [
    GoRoute(path: '/login', builder: (_, __) => const AuthScreen()),
    StatefulShellRoute.indexedStack(
      builder: (_, __, shell) => AppShell(navigationShell: shell),
      branches: [
        StatefulShellBranch(routes: [GoRoute(path: '/library', builder: ... PlaceholderScreen(title: 'Library', keyName: 'library'), routes: [
          GoRoute(path: 'upload', builder: ... PlaceholderScreen(title: 'Upload', keyName: 'upload')),
          GoRoute(path: 'playlists/:id', builder: (_, state) => PlaceholderScreen(title: 'Playlist', keyName: 'playlist-detail')),
        ])]),
        ...playing/search/history/settings branches (PlaceholderScreen keyName sama dengan path)
      ],
    ),
  ],
);
```
`routerProvider`: buat `ValueNotifier<AuthState>(ref.read(sessionControllerProvider))`, `ref.listen(sessionControllerProvider, (_, next) => notifier.value = next)`, `ref.onDispose(notifier.dispose)` dan `router.dispose`. Jangan `ref.watch(sessionControllerProvider)` di provider router (mencegah router dibuat ulang). Test lama `test/app_test.dart` diubah memakai `ProviderScope` dengan override `authGatewayProvider` fake + `supabaseConfigProvider` configured, lalu memeriksa `find.byType(AuthScreen)`/warna primary; Karena SonaraApp sekarang `MaterialApp.router`, test lama `find.byType(MaterialApp)` diganti `tester.widget<MaterialApp>(find.byType(MaterialApp)).theme`.

`AppShell`: `Scaffold(body: navigationShell, bottomNavigationBar: NavigationBarTheme(data: NavigationBarThemeData(labelTextStyle: WidgetStateProperty.resolveWith((states) => TextStyle(fontSize: 11, fontWeight: states.contains(WidgetState.selected) ? FontWeight.w600 : FontWeight.w500))), child: NavigationBar(selectedIndex: navigationShell.currentIndex, onDestinationSelected: (i) => navigationShell.goBranch(i, initialLocation: i == navigationShell.currentIndex), destinations: [...])))`. Pastikan label tidak wrap (huruf 11sp muat di 360dp).

`AuthScreen`: saat `ref.watch(sessionControllerProvider)` adalah `AuthLoading`, `build` mengembalikan `Scaffold(body: Center(child: CircularProgressIndicator()))`; form hanya dirender untuk `AuthSignedOut`/`AuthSignedIn` (di `/login`, SignedIn akan segera di-redirect). Tambah test widget: dengan fake gateway `currentSession` yang belum selesai (`Completer`), pump sekali → `CircularProgressIndicator` ada.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/core/router/app_router_test.dart test/features/auth/auth_screen_test.dart test/app_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib flutter/test
git commit -m "feat(flutter): add router, 5-tab shell, and auth redirect"
```

---

### Task 10: Now Playing dan Queue Sheet

**Files:**
- Create: `flutter/lib/core/widgets/cover_art.dart`, `flutter/lib/features/player/presentation/now_playing_screen.dart`, `flutter/lib/features/player/presentation/queue_sheet.dart`
- Modify: `flutter/lib/core/router/app_router.dart` (branch `/playing` memakai `NowPlayingScreen`)
- Test: `flutter/test/features/player/now_playing_screen_test.dart`

**Interfaces:**
- Consumes: Task 8 `playerControllerProvider`/`PlaybackSnapshot`, Task 2 `Track`/`RepeatMode`, Task 1 tema.
- Produces:
  - `class CoverArt extends StatelessWidget { const CoverArt({super.key, this.url, required double size, double radius = 12}); }` — `url` null/kosong → kotak `colorScheme.surfaceContainerHighest` dengan `Icon(Icons.music_note)`; url ada → `CachedNetworkImage(imageUrl: url!, width: size, height: size, fit: BoxFit.cover, errorWidget: fallback, placeholder: fallback)` dibungkus `ClipRRect(borderRadius: BorderRadius.circular(radius))`.
  - `class NowPlayingScreen extends ConsumerStatefulWidget { const NowPlayingScreen({super.key}); }` — key: `now-playing-scroll`, `now-playing-artwork`, `now-playing-title`, `now-playing-artist`, `like-button`, `seek-slider`, `previous-button`, `play-pause-button`, `next-button`, `shuffle-button`, `repeat-button`, `volume-slider`, `mute-button`, `queue-button`.
  - `class QueueSheet extends ConsumerWidget { const QueueSheet({super.key}); }` — key `queue-item-$index`, highlight aktif `queue-active-$index`.

- [ ] **Step 1: Tulis test yang gagal**

Test memakai fake engine/track repo/history repo Task 8 + `ProviderScope(overrides: ...)`; `pump(WidgetTester tester, {Size size = const Size(390, 844)})` mengatur viewport, mem-pump `MaterialApp(theme: buildThemeData(AppTheme.youtubeMusic), home: const NowPlayingScreen())`, lalu pemanggilan `controller.playTrack(...)` dilakukan lewat `ProviderScope.containerOf(containerElement)` sebelum/sesudah pump.
```dart
testWidgets('empty state shows Nothing playing and hint', (tester) async { ... });
testWidgets('active track renders title, artist, like and toggles play/pause', (tester) async {
  // playTrack(a, [a,b]) -> find 'Now Playing', 'Track a', 'Artist a'
  // tap play-pause-button -> engine.pauseCalls == 1, icon play_arrow; tap lagi -> engine.playCalls bertambah
});
testWidgets('next/previous/shuffle/repeat controls drive controller state', (tester) async {
  // tap next-button -> engine.playIndexCalls.last == 1; previous -> 0
  // tap shuffle-button -> container.read(playerControllerProvider).shuffle true
  // tap repeat-button 3x: repeatMode all -> one -> none, engine.loopModeCalls berurutan
});
testWidgets('like button calls setLiked and toggles icon', (tester) async {
  // tap like-button -> trackRepo.likedCalls.single == ('a', true); Icons.favorite ada
});
testWidgets('seek drag uses local scrub value and seeks clamped on release', (tester) async {
  // engine.emitDuration(100000ms); drag seek-slider 200px ke kanan; engine.seekCalls tidak kosong, 0 <= last <= 100000
});
testWidgets('mute and volume slider update engine volume', (tester) async {
  // tap mute -> engine.volumeCalls.last == 0.0; tap lagi -> 1.0
  // drag volume-slider -> 0 <= engine.volumeCalls.last <= 1
});
testWidgets('queue sheet lists queue, highlights active, tap plays index and closes', (tester) async {
  // playTrack(b, [a,b,c], 1) -> tap queue-button -> find 'Track a','Track b','Track c'
  // expect(find.byKey(ValueKey('queue-active-1')), findsOneWidget)
  // tap queue-item-2 -> engine.playIndexCalls.last == 2, sheet closed
});
testWidgets('short landscape/small screen scrolls without overflow and artwork <= 82% width', (tester) async {
  // size 320x480 -> pump track -> expect(tester.takeException(), isNull)
  // size artwork width <= 0.82 * 320 + 0.5
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/player/now_playing_screen_test.dart`
Expected: FAIL karena `NowPlayingScreen` belum ada.

- [ ] **Step 3: Implementasi Now Playing dan QueueSheet**

Struktur `NowPlayingScreen`: `Scaffold` dengan `Stack`: background ambient (jika track punya `thumbnailUrl`: `ImageFiltered(imageFilter: ImageFilter.blur(sigmaX: 48, sigmaY: 48), child: CachedNetworkImage(...))` + `ColoredBox(color: colorScheme.surface.withValues(alpha: 0.86))`), lalu `SafeArea(child: Column(header, Expanded(...)))`. Header: `Text('Now Playing', style: titleLarge)` dan `IconButton(key: queue-button, icon: Icon(Icons.queue_music), tooltip: 'Queue', onPressed: showQueueSheet)`.
Jika `state.track == null` → empty state `Text('Nothing playing')`, `Text('Pick a song from your library')`, header tetap tampil.
Jika ada track: `LayoutBuilder` + `SingleChildScrollView(key: now-playing-scroll, padding: ...)` berisi `ConstrainedBox(minHeight: constraints.maxHeight)` `Column`: `CoverArt` dalam `SizedBox(key: now-playing-artwork, width: artSize, height: artSize)` dengan `artSize = min(constraints.maxWidth * 0.82, max(140.0, constraints.maxHeight - 330.0))`; judul `maxLines: 2`, artis `maxLines: 1`, `IconButton(like)` (ikon `Icons.favorite` jika liked, selain `Icons.favorite_border`;`onPressed: controller.toggleLike`); `_SeekBar` (StatefulWidget dengan `double? _dragMs`, label waktu `formatDuration(displayed)` / `formatDuration(durationMs)`, `Slider(key: seek-slider, min: 0, max: durationMs > 0 ? durationMs.toDouble() : 1, value: displayed.clamp(0, max), onChanged: duration>0 ? ... : null, onChangeEnd: (v) { setState(() => _dragMs = null); controller.seekTo(v.round()); })`); baris kontrol: shuffle (`Icons.shuffle`, warna primary saat aktif), previous (`Icons.skip_previous`), play/pause (`Icons.pause_circle_filled`/`Icons.play_circle_filled`, ukuran 64), next, repeat (`Icons.repeat_one` untuk one, `Icons.repeat` untuk all, abu saat none); baris volume: mute (`Icons.volume_off`/`Icons.volume_up`), `Expanded(Slider(key: volume-slider, min: 0, max: 1, value: state.muted ? 0 : state.volume, onChanged: (v) => controller.setMuted(false) lalu controller.setVolume(v)))`; jika `state.error != null` tampilkan **SnackBar** lewat `ref.listen(playerControllerProvider.select((s) => s.error), ...)` (bukan inline) dengan action `Dismiss` memanggil `clearError`.
`QueueSheet`: `SafeArea` + `Column(mainAxisSize: min)` judul `Text('Queue')`, `Flexible(ListView.builder)` item `ListTile(key: Key('queue-item-$i'), tileColor: i == currentIndex ? colorScheme.primaryContainer : null, ` judul track, durasi, tap → `controller.playAt(i); Navigator.of(context).pop();`; bungkus `Container(key: ValueKey('queue-active-$i'))` untuk item aktif). `showQueueSheet`: `showModalBottomSheet(context: context, isScrollControlled: true, builder: (_) => const QueueSheet())`.
Ganti branch `/playing` di router menjadi `const NowPlayingScreen()`.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/player/now_playing_screen_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib flutter/test
git commit -m "feat(flutter): add Now Playing screen and queue sheet"
```

---

### Task 11: Library (Songs, Liked, Playlists, Dialog Hapus/Buat)

**Files:**
- Create: `flutter/lib/core/widgets/confirm_dialog.dart`, `flutter/lib/features/library/presentation/library_screen.dart`, `flutter/lib/features/library/presentation/songs_tab.dart`, `flutter/lib/features/library/presentation/liked_tab.dart`, `flutter/lib/features/library/presentation/playlists_tab.dart`
- Modify: `flutter/lib/features/library/presentation/library_providers.dart` (tambah `LibrarySnapshot`, `LibraryController`, `libraryControllerProvider`), `flutter/lib/features/player/presentation/player_providers.dart` (helper feedback), `flutter/lib/core/router/app_router.dart` (branch `/library` memakai `LibraryScreen`)
- Test: `flutter/test/features/library/library_controller_test.dart`, `flutter/test/features/library/library_screen_test.dart`

**Interfaces:**
- Consumes: Task 3 `TrackRepository`, Task 4 `PlaylistRepository`, Task 8 `PlayerController`, Task 2 `ConfirmDialog` tidak ada (buat di sini), Task 10 `CoverArt`.
- Produces:
  - `class LibrarySnapshot { final List<Track> tracks, liked; final List<Playlist> playlists; const LibrarySnapshot({this.tracks = const [], this.liked = const [], this.playlists = const []}); LibrarySnapshot copyWith({...}); }`
  - `class LibraryController extends AsyncNotifier<LibrarySnapshot> { @override Future<LibrarySnapshot> build(); Future<void> refresh(); Future<void> deleteTrack(Track track); Future<void> unlike(Track track); Future<Playlist> createPlaylist(String title, String? description); Future<void> deletePlaylist(Playlist playlist); }`
  - `final libraryControllerProvider = AsyncNotifierProvider<LibraryController, LibrarySnapshot>(LibraryController.new);`
  - `Future<bool> showConfirmDialog(BuildContext context, {required String title, required String message, required String confirmLabel, String cancelLabel = 'Cancel'})` — tombol confirm key `confirm-dialog-confirm`, cancel key `confirm-dialog-cancel`.
  - `Future<void> playWithFeedback(WidgetRef ref, BuildContext context, Track track, {List<Track> queue = const [], int index = 0})` di `player_providers.dart` — await `playTrack`, jika state.error non-null tampilkan `SnackBar(content: Text(error), action: SnackBarAction(label: 'Dismiss', onPressed: clearError))`.
  - `void showErrorMessage(BuildContext context, String message)` di `confirm_dialog.dart` atau `lib/core/widgets/snackbars.dart` (SnackBar dengan action `Dismiss`).

- [ ] **Step 1: Tulis test yang gagal**

`library_controller_test.dart` (fake `TrackRepository`/`PlaylistRepository`, `ProviderContainer` override `trackRepositoryProvider`, `playlistRepositoryProvider`):
```dart
test('build loads tracks, liked, playlists together', () async {
  final s = await container.read(libraryControllerProvider.future);
  expect(s.tracks.map((t) => t.videoId), ['a', 'b']);
  expect(s.liked, hasLength(1));
  expect(s.playlists.single.title, 'Mix');
});
test('deleteTrack removes track from songs and liked', () async { ... });
test('unlike removes liked row optimistically and reverts on failure', () async {
  // failSetLiked = true -> expectLater(controller.unlike(track), throwsA(isA<AppException>()));
  // state.liked kembali memuat track
});
test('createPlaylist inserts at front and deletePlaylist removes it', () async { ... });
test('build failure surfaces AppException with library fallback', () async {
  // repo.failGetTracks = true -> container.read(libraryControllerProvider.future) throws
  // friendlyErrorMessage(error, fallback: 'Could not load your library.') == 'Could not load your library.'
});
```
`library_screen_test.dart`: pump `MaterialApp(theme: ..., home: LibraryScreen())` dalam ProviderScope berisi overrides track/playlist/player/history + fake engine; helper `pumpLibrary`.
```dart
testWidgets('Songs tab lists tracks, Play all plays queue, Shuffle plays shuffled', ...);
testWidgets('delete song asks confirmation; Cancel keeps row, Delete removes it and calls repository', ...);
testWidgets('Liked tab shows empty state, tap plays liked queue, swipe unlike removes row, failure restores row + snackbar', ...);
testWidgets('Playlists tab shows empty state, create dialog disabled when blank, creates and pushes detail route', ...);
testWidgets('delete playlist asks confirmation and removes card', ...);
testWidgets('Upload FAB visible on Songs/Liked and hidden on Playlists tab', ...);
```
(Catatan: test create-playlist navigation memakai router sederhana `GoRouter(routes: [GoRoute(path: '/library', builder: ... LibraryScreen()), GoRoute(path: '/library/playlists/:id', builder: (_, s) => Text('detail-${s.pathParameters['id']}'))])` via `MaterialApp.router`.)

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/library/library_controller_test.dart test/features/library/library_screen_test.dart`
Expected: FAIL karena controller/screen belum ada.

- [ ] **Step 3: Implementasi controller**

`LibraryController.build`: `Future.wait([trackRepository.getTracks(), trackRepository.getLikedTracks(), playlistRepository.getPlaylists()])` → `LibrarySnapshot`; kegagalan dibungkus `AppException(friendlyErrorMessage(e, fallback: 'Could not load your library.'))`. `refresh`: `state = const AsyncLoading<LibrarySnapshot>().copyWithPrevious(state); state = await AsyncValue.guard(build)` — pertahankan data lama saat refresh (UI tidak berkedip); bila gagal set `AsyncError(AppException(...), stack)`.
`deleteTrack`: `try { await trackRepository.deleteTrack(track); } catch (e) { throw AppException(friendlyErrorMessage(e, fallback: 'Could not delete this song.')); }` lalu update state: buang track dari `tracks` dan `liked` (by `videoId`).
`unlike`: simpan `previous = state.valueOrNull`; segera set state data tanpa track liked tsb; `try { await trackRepository.setLiked(track.videoId, false); } catch (e) { state = AsyncData(previous!); throw AppException(friendlyErrorMessage(e, fallback: 'Could not update like.')); }`.
`createPlaylist`: `try { final p = await playlistRepository.createPlaylist(title, description); state = AsyncData(current.copyWith(playlists: [p, ...current.playlists])); return p; } catch (e) { throw AppException(friendlyErrorMessage(e, fallback: 'Could not create playlist.')); }` — validasi nama kosong dibiarkan dilakukan repository/dialog; fallback tetap.
`deletePlaylist`: repo delete → buang playlist dari state; error fallback `'Could not delete this playlist.'`.

- [ ] **Step 4: Implementasi widget Library**

`LibraryScreen` (ConsumerStatefulWidget, `SingleTickerProviderStateMixin`, `WidgetsBindingObserver`):
- `TabController(length: 3, vsync: this)` + listener `setState`; `initState` add observer + `WidgetsBinding.instance.addPostFrameCallback((_) => ref.read(libraryControllerProvider.notifier).refresh())`? Jangan refresh ganda saat build pertama; cukup andalkan `build()` AsyncNotifier dan refresh saat resume (`didChangeAppLifecycleState == resumed`). Saat kembali dari push (`upload`, `playlist detail`) panggil `refresh()`.
- `AppBar(title: Text('Library'), bottom: TabBar(controller: _tabController, tabs: [Tab(text: 'Songs'), Tab(text: 'Liked'), Tab(text: 'Playlists')]))`
- Body: `ref.watch(libraryControllerProvider).when(data: (snap) => TabBarView(controller: ..., children: [SongsTab(...), LikedTab(...), PlaylistsTab(...)]), loading: () => Center(CircularProgressIndicator()), error: (e, _) => Center(Column(Text(friendlyErrorMessage(e, fallback: 'Could not load your library.')), FilledButton(onPressed: refresh, child: Text('Retry')))))`. Saat refresh dengan data lama, `AsyncLoading` memiliki `value`; pakai `valueOrNull` untuk tetap menampilkan data sambil loading (jika `value != null` render TabBarView).
- FAB: `_tabController.index < 2` → `FloatingActionButton.extended(key: Key('upload-fab'), onPressed: () async { await context.push('/library/upload'); if (mounted) ref.read(libraryControllerProvider.notifier).refresh(); }, icon: Icon(Icons.upload), label: Text('Upload'))`; index 2 → `FloatingActionButton(key: Key('new-playlist-fab'), tooltip: 'Create playlist', child: Icon(Icons.add), onPressed: _openCreatePlaylistDialog)`.
- Dialog New playlist: `AlertDialog(title: Text('New playlist'), content: Column(TextField(key: playlist-title-field, labelText: 'Title'), TextField(key: playlist-description-field, labelText: 'Description')), actions: [TextButton('Cancel'), FilledButton('Create')])`. Tombol `Create` disabled saat `title.trim().isEmpty` (update via `StatefulBuilder`/controller). Saat Create: `try { final p = await controller.createPlaylist(title, description); if (context.mounted) { Navigator.of(context).pop(); await context.push('/library/playlists/${p.playlistId}'); ...refresh } } catch (e) { tutup dialog? tampilkan error di dialog atau snackbar }`. Pilihan: tampilkan error di dalam dialog (state `_error`) dan tetap buka.
- SongsTab: tombol `Play all` → `playWithFeedback(ref, context, tracks.first, queue: tracks, index: 0)`; `Shuffle`: set shuffle on lalu play track pertama dari daftar acak — implementasi: `final controller = ref.read(playerControllerProvider.notifier); await controller.setShuffle(true); if (tracks.isNotEmpty) await controller.playTrack(tracks[Random().nextInt(tracks.length)], queue: tracks);` lalu feedback. Baris `ListTile` + `CoverArt` 48 + judul + artis + durasi + `IconButton(tooltip: 'Delete song')`; tap → `playWithFeedback(..., tracks[i], queue: tracks, index: i)`. Empty: `Text('No songs yet. Tap Upload to add an MP3.')`. Delete confirm: judul `Delete song?`, pesan `'"${track.title}" will be removed from your library, along with its audio file.'`, confirm `Delete`; jika ya panggil controller.deleteTrack, error → `showErrorMessage(context, e.message)`.
- LikedTab: tombol `Play all`/`Shuffle` sama; `Dismissible(key: ValueKey('liked-${track.videoId}'), direction: DismissDirection.endToStart, background: Container(color: colorScheme.error, alignment: Alignment.centerRight, child: Icon(Icons.delete)), confirmDismiss: (_) async => true, onDismissed: (_) => _unlike(track))` membungkus `ListTile` (cover, judul, artis, durasi, tooltip `Remove from liked songs` pada ikon hati terisi). Handler `_unlike` di LibraryScreen memanggil `controller.unlike(track)` di dalam try/catch; `LibraryController.unlike` menghapus track dari `liked` secara sinkron sebelum `await repository.setLiked(...)` (dipanggil dari `onDismissed` sehingga baris langsung hilang), dan saat gagal mengembalikan snapshot sebelumnya (baris kembali ke posisi semula) lalu melempar `AppException`; LibraryScreen menangkapnya dan memanggil `showErrorMessage` dengan pesan error (`Could not update like.` fallback). Empty: `Text('No liked songs yet. Tap the like button on Now Playing to save one.')`. Tap baris → `playWithFeedback(..., queue: liked, index: i)`.
- PlaylistsTab: `GridView.builder(padding: ..., gridDelegate: SliverGridDelegateWithMaxCrossAxisExtent(maxCrossAxisExtent: 220, mainAxisExtent: 200, crossAxisSpacing: 12, mainAxisSpacing: 12))`; kartu `Card` + `InkWell(key: ValueKey('playlist-${p.playlistId}'), onTap: () async { await context.push('/library/playlists/${p.playlistId}'); if (context.mounted) ref.read(libraryControllerProvider.notifier).refresh(); })`; isi: area cover (ikon `Icons.queue_music` bila `thumbnailUrl == null`), judul `maxLines: 1`, teks `p.trackCount == 1 ? '1 track' : '${p.trackCount} tracks'`, `IconButton(tooltip: 'Delete playlist')`. Delete confirm: judul `Delete playlist?`, pesan `'"${p.title}" and its track list will be removed.'`, confirm `Delete`; error fallback `Could not delete this playlist.`. Empty: `Text('No playlists yet. Tap + to create one.')`.
- Router: branch `/library` memakai `const LibraryScreen()`; branch `/playing` sudah `NowPlayingScreen` dari Task 10; tambahkan `PlaylistDetailScreen` menyusul Task 12 (placeholder dulu tetap dipakai untuk `/library/playlists/:id`, `upload` placeholder tetap untuk Task 13).

- [ ] **Step 5: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/library/library_controller_test.dart test/features/library/library_screen_test.dart`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add flutter/lib flutter/test
git commit -m "feat(flutter): add Library tabs, controller, and playlist creation"
```

---

### Task 12: Playlist Detail, Reorder Optimistic, dan Add Songs Sheet

**Files:**
- Create: `flutter/lib/features/library/presentation/playlist_detail_controller.dart`, `flutter/lib/features/library/presentation/playlist_detail_screen.dart`, `flutter/lib/features/library/presentation/add_songs_sheet.dart`
- Modify: `flutter/lib/core/router/app_router.dart` (route `/library/playlists/:id` memakai `PlaylistDetailScreen(playlistId: state.pathParameters['id']!)`), `flutter/lib/features/library/presentation/library_providers.dart` (provider controller)
- Test: `flutter/test/features/library/playlist_detail_controller_test.dart`, `flutter/test/features/library/playlist_detail_screen_test.dart`

**Interfaces:**
- Consumes: Task 4 `PlaylistRepository`, Task 3 `TrackRepository`, Task 10 `CoverArt`, Task 11 `showConfirmDialog`/`showErrorMessage`/`playWithFeedback` (tanpa bergantung pada `libraryControllerProvider`; `LibraryScreen` me-refresh daftar playlist sendiri setelah push kembali).
- Produces:
  - `class PlaylistDetailController extends ChangeNotifier { PlaylistDetailController({required PlaylistRepository playlistRepository, required TrackRepository trackRepository, required String playlistId}); Playlist? get playlist; List<Track> get tracks; bool get isLoading; String? get error; Future<void> load(); Future<void> deletePlaylist(); Future<void> removeTrack(Track track); Future<void> reorder(int oldIndex, int newIndex); Future<List<Track>> availableForAdd(); Future<void> addTrack(Track track); }`
  - `final playlistDetailControllerProvider = Provider.autoDispose.family<PlaylistDetailController, String>(...)` (membuat controller dari `playlistRepositoryProvider` + `trackRepositoryProvider`, `ref.onDispose(controller.dispose)`).
  - `class PlaylistDetailScreen extends ConsumerStatefulWidget { const PlaylistDetailScreen({super.key, required this.playlistId}); }`
  - `class AddSongsSheet extends StatefulWidget { const AddSongsSheet({super.key, required this.controller}); }`

- [ ] **Step 1: Tulis test yang gagal**

`playlist_detail_controller_test.dart` (fake `PlaylistRepository` + `TrackRepository`, controller langsung):
```dart
test('load fetches playlist metadata and tracks; failure sets Could not load this playlist.', () async {
  // success: playlist.title == 'Mix', tracks ids ['a','b']
  // repo.failGetPlaylistTracks = true -> load() -> controller.error == 'Could not load this playlist.'
});
test('reorder applies optimistic order before repository completes and keeps it on success', () async {
  final completer = Completer<void>(); repo.reorderCompleter = completer;
  final future = controller.reorder(0, 2); // 0->2 tanpa adjustment (controller menerima final index)
  expect(controller.tracks.map((t) => t.videoId), ['b', 'c', 'a']);
  expect(repo.reorderCalls.single, ('p1', ['b', 'c', 'a']));
  completer.complete(); await future;
  expect(controller.tracks.map((t) => t.videoId), ['b', 'c', 'a']);
});
test('reorder failure reverts order and throws AppException with fallback', () async {
  repo.failReorder = true;
  await expectLater(controller.reorder(0, 2), throwsA(isA<AppException>().having((e) => e.message, 'message', 'Could not reorder this playlist.')));
  expect(controller.tracks.map((t) => t.videoId), ['a', 'b', 'c']);
});
test('removeTrack calls repository and removes row; failure keeps row and throws', ...);
test('availableForAdd excludes tracks already in playlist; addTrack calls repository and refreshes', ...);
test('deletePlaylist calls repository and surfaces Could not delete this playlist. on failure', ...);
```
`playlist_detail_screen_test.dart`: pump `MaterialApp` dengan `ProviderScope` override `playlistRepositoryProvider`, `trackRepositoryProvider`, `playerControllerProvider`/engine fakes, route `/library/playlists/p1`:
```dart
testWidgets('renders header, description, track count, and empty state', ...);
testWidgets('tap track plays with playlist as queue', ...);
testWidgets('reorder success updates order; failure reverts list and shows snackbar', () async {
  final list = tester.widget<ReorderableListView>(find.byType(ReorderableListView));
  // For ReorderableListView.builder, the widget is ReorderableListView; panggil list.onReorder!(0, 2) langsung
  ...
});
testWidgets('Add songs sheet lists only songs not in playlist; Add calls repo and removes row', ...);
testWidgets('remove row button removes track and delete playlist confirms then pops', ...);
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/library/playlist_detail_controller_test.dart test/features/library/playlist_detail_screen_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi controller**

`load`: set `_isLoading = true; _error = null; notifyListeners()`; `try { final playlists = await playlistRepository.getPlaylists(); _playlist = playlists.where((p) => p.playlistId == playlistId).firstOrNull; _tracks = await playlistRepository.getPlaylistTracks(playlistId); } catch (e) { _error = 'Could not load this playlist.'; } finally { _isLoading = false; notifyListeners(); }`. Simpan `_loaded = true`; tambahkan `bool get hasLoaded` agar `load()` tidak diulang saat rebuild.
`reorder(oldIndex, newIndex)`: `final previous = List<Track>.from(_tracks); if (newIndex < 0 || newIndex >= _tracks.length || oldIndex == newIndex) return; final moved = _tracks.removeAt(oldIndex); _tracks.insert(newIndex, moved); notifyListeners(); try { await playlistRepository.reorderTracks(playlistId, _tracks.map((t) => t.videoId).toList()); } catch (e) { _tracks = previous; notifyListeners(); throw AppException(friendlyErrorMessage(e, fallback: 'Could not reorder this playlist.')); }` — Catatan: `ReorderableListView` mengirim `newIndex` yang bisa `== length` saat drop di akhir; screen menyesuaikan `if (newIndex > oldIndex) newIndex -= 1;` sebelum memanggil controller.
`removeTrack(track)`: `try { await playlistRepository.removeTrack(playlistId, track.videoId); } catch (e) { throw AppException(friendlyErrorMessage(e, fallback: 'Could not remove the track from this playlist.')); } _tracks = _tracks.where((t) => t.videoId != track.videoId).toList(); notifyListeners();`.
`availableForAdd`: `tracks = await trackRepository.getTracks(); ids = _tracks.map(videoId).toSet(); return tracks.where((t) => !ids.contains(t.videoId)).toList();` (error dibungkus `'Could not load your library.'`).
`addTrack`: `try { await playlistRepository.addTrack(playlistId, track.videoId); } catch (e) { throw AppException(friendlyErrorMessage(e, fallback: 'Could not add the track to this playlist.')); } final fresh = await playlistRepository.getPlaylistTracks(playlistId) catch ... ; _tracks = fresh; notifyListeners();` (atau append track langsung; refresh dari repo memastikan urutan server).
`deletePlaylist`: `try { await playlistRepository.deletePlaylist(playlistId); } catch (e) { throw AppException(friendlyErrorMessage(e, fallback: 'Could not delete this playlist.')); }`.

- [ ] **Step 4: Implementasi screen & AddSongsSheet**

`PlaylistDetailScreen`: `initState` → `WidgetsBinding.instance.addPostFrameCallback((_) => ref.read(playlistDetailControllerProvider(playlistId)).load())` (hanya sekali; controller `hasLoaded` guard). `build`: `final controller = ref.watch(playlistDetailControllerProvider(playlistId)); return ListenableBuilder(listenable: controller, builder: ...)`; `Scaffold(appBar: AppBar(title: Text(controller.playlist?.title ?? 'Playlist'), actions: [IconButton(tooltip: 'Delete playlist', icon: Icon(Icons.delete_outline), onPressed: _confirmDelete)]), body: ...)`.
- Loading → `CircularProgressIndicator`; error → pesan + `Retry` memanggil `controller.load()`; data:
  - Header: judul besar, deskripsi (jika nonblank), `Text('${tracks.length} tracks')`, baris tombol `Play all` (`playWithFeedback(..., tracks.first, queue: tracks, index: 0)`), `Shuffle` (`setShuffle(true)` lalu `playTrack(tracks[Random().nextInt(len)], queue: tracks)` + feedback jika kosong hanya toggle), `Add songs` (buka bottom sheet); semua disabled bila tracks kosong kecuali Add songs.
  - Empty: `Text('This playlist is empty. Tap Add songs to add from your library.')`.
  - `Expanded(ReorderableListView.builder(buildDefaultDragHandles: false, itemCount: tracks.length, onReorder: (oldIndex, newIndex) async { final target = newIndex > oldIndex ? newIndex - 1 : newIndex; try { await controller.reorder(oldIndex, target); } catch (e) { if (mounted) showErrorMessage(context, e is AppException ? e.message : 'Could not reorder this playlist.'); } }, itemBuilder: (context, i) { final track = tracks[i]; return ListTile(key: ValueKey(track.videoId), leading: Row(mainAxisSize: MainAxisSize.min, children: [ReorderableDragStartListener(index: i, child: Tooltip(message: 'Reorder ${track.title}', child: Icon(Icons.drag_handle))), CoverArt(url: track.thumbnailUrl, size: 48)]), title: Text(track.title, maxLines: 1, overflow: TextOverflow.ellipsis), subtitle: Text(track.artist, maxLines: 1, overflow: TextOverflow.ellipsis), trailing: Row(mainAxisSize: min, children: [Text(track.durationLabel), IconButton(tooltip: 'Remove ${track.title}', icon: Icon(Icons.close), onPressed: () => _remove(track))]), onTap: () => playWithFeedback(ref, context, track, queue: tracks, index: i)) })))`.
  - `_remove(track)`: `try { await controller.removeTrack(track); } catch (e) { showErrorMessage(context, e is AppException ? e.message : 'Could not remove the track from this playlist.'); }`.
  - `_confirmDelete`: `showConfirmDialog(context, title: 'Delete playlist?', message: '"${playlist.title}" and its track list will be removed.', confirmLabel: 'Delete')` → jika ya `try { await controller.deletePlaylist(); if (mounted) Navigator.of(context).pop(); } catch (e) { showErrorMessage(... 'Could not delete this playlist.'); }`.
  - `_openAddSongs`: `showModalBottomSheet(context: context, isScrollControlled: true, builder: (_) => AddSongsSheet(controller: controller))`.
`AddSongsSheet` (StatefulWidget): `initState` load `widget.controller.availableForAdd()`; state: loading / error (`'Could not load your library.'` + Retry) / empty (`Text('All songs in your library are already in this playlist.')`) / list; tiap row judul+artis+`TextButton(key: Key('add-song-${track.videoId}'), child: Text('Add'))`; tap Add: `try { await controller.addTrack(track); setState(remove); if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Added to playlist'))); } catch (e) { if (mounted) showErrorMessage(context, e is AppException ? e.message : 'Could not add the track to this playlist.'); }`. Judul sheet `Text('Add songs')`.

- [ ] **Step 5: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/library/playlist_detail_controller_test.dart test/features/library/playlist_detail_screen_test.dart`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add flutter/lib flutter/test
git commit -m "feat(flutter): add playlist detail, optimistic reorder, and add songs sheet"
```

---

### Task 13: Upload Flow (File Picker, Metadata, Controller, Screen)

**Files:**
- Create: `flutter/lib/features/upload/domain/media_file_reader.dart`, `flutter/lib/features/upload/data/file_picker_media_reader.dart`, `flutter/lib/features/upload/presentation/upload_providers.dart`, `flutter/lib/features/upload/presentation/upload_controller.dart`, `flutter/lib/features/upload/presentation/upload_screen.dart`
- Modify: `flutter/lib/core/router/app_router.dart` (route `/library/upload` memakai `UploadScreen`)
- Test: `flutter/test/features/upload/upload_controller_test.dart`, `flutter/test/features/upload/upload_screen_test.dart`

**Interfaces:**
- Consumes: Task 2 `UploadTrackInput`/`defaultTitleFromFileName`/`formatDuration`/errors, Task 3 `TrackRepository.uploadTrack`.
- Produces:
  - `class PickedAudio { final String fileName; final int durationMs; final Uint8List bytes; const PickedAudio({required this.fileName, required this.durationMs, required this.bytes}); }`
  - `class PickedImage { final Uint8List bytes; final String extension; const PickedImage({required this.bytes, required this.extension}); }` (`extension` tanpa titik, lowercase)
  - `abstract class MediaFileReader { Future<PickedAudio?> pickAudio(); Future<PickedImage?> pickCover(); }` (null = user membatalkan)
  - `class FilePickerMediaReader implements MediaFileReader { const FilePickerMediaReader(); }`
  - `const int kMaxAudioBytes = 50 * 1024 * 1024; const int kMaxCoverBytes = 5 * 1024 * 1024;`
  - `String normalizeCoverExtension(String? fileNameOrExtension)` (`jpg|jpeg`→`jpg`, `png`→`png`, `webp`→`webp`, lainnya→`jpg`)
  - `class UploadState { final bool hasAudio; final String? fileName; final int durationMs; final String title, artist, album; final bool hasCover; final String? coverName; final bool isUploading; final String? error; final bool isUploaded; ... copyWith }`
  - `class UploadController extends ChangeNotifier { UploadController({required MediaFileReader reader, required TrackRepository trackRepository}); UploadState get state; bool get canUpload; Future<void> pickAudio(); Future<void> pickCover(); void setTitle(String); void setArtist(String); void setAlbum(String); void dismissError(); Future<Track?> upload(); }`
  - `final mediaFileReaderProvider = Provider<MediaFileReader>(...)`; `final uploadControllerProvider = Provider.autoDispose<UploadController>(...)`; `class UploadScreen extends ConsumerStatefulWidget`.

- [ ] **Step 1: Tulis test yang gagal**

`upload_controller_test.dart` (fake `MediaFileReader` dengan hasil/error/Completer, fake `TrackRepository`):
```dart
test('pickAudio fills file name, duration, and default title only when title blank', () async {
  reader.audio = PickedAudio(fileName: 'My Song.mp3', durationMs: 212000, bytes: Uint8List.fromList([1]));
  await c.pickAudio();
  expect(c.state.fileName, 'My Song.mp3');
  expect(c.state.durationMs, 212000);
  expect(c.state.title, 'My Song');
  c.setTitle('Custom');
  await c.pickAudio(); // file lain
  expect(c.state.title, 'Custom');
});
test('pickAudio cancel and failure keep state and set readable error', () async {
  reader.audio = null; await c.pickAudio(); expect(c.state.hasAudio, isFalse); expect(c.state.error, isNull);
  reader.audioError = true; await c.pickAudio();
  expect(c.state.hasAudio, isFalse);
  expect(c.state.error, 'Could not read that audio file.');
});
test('pickCover stores cover.png name and failure sets Could not read that cover image.', () async { ... });
test('canUpload requires audio, nonblank title, and not uploading', () async { ... });
test('upload guard ignores double submit while uploading', () async {
  // repo.uploadCompleter = Completer(); final f1 = c.upload(); final f2 = c.upload();
  // expect(await f2, isNull); expect(repo.uploadCalls, hasLength(1)); completer.complete(track); expect(await f1, track);
});
test('upload sends trimmed fields and sets isUploaded', () async {
  // title '  Song  ', artist ' A ', album '', cover bytes/ext 'png' -> input title 'Song', artist 'A', album null/''?
  // expect input matches controller state values trimmed; state.isUploaded true; isUploading false
});
test('upload failure sets Upload failed. and keeps input for retry', () async {
  // repo.failUpload = true; expect(await c.upload(), isNull); error == 'Upload failed.'; isUploaded false;
});
test('normalizeCoverExtension maps jpg/jpeg/png/webp and defaults others', () {
  expect(normalizeCoverExtension('photo.JPEG'), 'jpg');
  expect(normalizeCoverExtension('a.png'), 'png');
  expect(normalizeCoverExtension('a.webp'), 'webp');
  expect(normalizeCoverExtension('a.gif'), 'jpg');
  expect(normalizeCoverExtension(null), 'jpg');
});
```
`upload_screen_test.dart` (override `mediaFileReaderProvider`, `trackRepositoryProvider`; pump via `MaterialApp(home: Builder(... push UploadScreen))` atau `MaterialApp(initialRoute: '/upload', routes: {'/': home, '/upload': (_) => UploadScreen()})`):
```dart
testWidgets('submit disabled until an audio file is picked', ...);
testWidgets('picking audio shows name, duration, and default title; picking cover shows cover.png', ...);
testWidgets('successful upload sends input and pops back to Library', ...);
testWidgets('failure shows error text and Dismiss clears it', ...);
testWidgets('while uploading submit shows spinner and is disabled', ...);
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/upload/upload_controller_test.dart test/features/upload/upload_screen_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi reader dan controller**

`FilePickerMediaReader.pickAudio`: `FilePicker.platform.pickFiles(type: FileType.custom, allowedExtensions: ['mp3'], withData: true)`; null → null; ambil `PlatformFile file = result.files.single`; bytes = `file.bytes ?? await File(file.path!).readAsBytes()`; jika `bytes.isEmpty` throw `ValidationException('Audio file is empty')`; jika `bytes.length > kMaxAudioBytes` throw `ValidationException('Audio file exceeds the 50 MB limit')`; durasi: `try { final metadata = readMetadata(File(file.path!), getImage: false); durationMs = clampDurationMs(metadata.duration.inMilliseconds); } catch (_) { durationMs = 0; }` — bila `file.path == null`, tulis bytes ke `File('${Directory.systemTemp.path}/sonara_meta_${...}.mp3')` lalu hapus setelah membaca, atau duration 0; semua kegagalan baca file dibungkus `AppException('Could not read that audio file.')`.
`pickCover`: `allowedExtensions: ['jpg', 'jpeg', 'png', 'webp']`, `withData: true`; null → null; bytes; `bytes.isEmpty` → `ValidationException('Cover image is empty')`; `> kMaxCoverBytes` → `ValidationException('Cover image exceeds the 5 MB limit')`; `extension = normalizeCoverExtension(file.extension ?? file.name)`; return `PickedImage(bytes, extension)`; kegagalan → `AppException('Could not read that cover image.')`.
`UploadController`:
- `pickAudio`: `try { final audio = await reader.pickAudio(); if (audio == null) return; state = state.copyWith(hasAudio: true, fileName: audio.fileName, durationMs: audio.durationMs, title: state.title.trim().isEmpty ? defaultTitleFromFileName(audio.fileName) : state.title, error: null); } catch (e) { state = state.copyWith(error: e is AppException ? e.message : 'Could not read that audio file.'); } finally { notifyListeners(); }` — simpan `_pickedAudio`.
- `pickCover`: sama; `_pickedCover = image`; `coverName = 'cover.${image.extension}'`; error `'Could not read that cover image.'`.
- `upload`: `if (state.isUploading || !state.hasAudio || state.title.trim().isEmpty) return null;` set `isUploading: true, error: null`; `try { final track = await trackRepository.uploadTrack(UploadTrackInput(title: state.title.trim(), artist: state.artist.trim().isEmpty ? null : state.artist.trim(), album: state.album.trim().isEmpty ? null : state.album.trim(), durationMs: state.durationMs, audioBytes: _pickedAudio!.bytes, coverBytes: _pickedCover?.bytes, coverExtension: _pickedCover?.extension)); state = state.copyWith(isUploading: false, isUploaded: true); return track; } catch (e) { state = state.copyWith(isUploading: false, error: e is AppException ? e.message : friendlyErrorMessage(e, fallback: 'Upload failed.')); return null; } finally { notifyListeners(); }` — Hati-hati: `catch` mengembalikan null dan `finally` boleh notify, tetapi state assignment di `try` juga perlu notify lewat finally. `UploadTrackInput.artist/album` nullable; trim kosong → null.
- `dismissError`: clear error + notify. `setTitle/Artist/Album`: copyWith + notify.

- [ ] **Step 4: Implementasi UploadScreen**

`UploadScreen` `ConsumerStatefulWidget`; `build` `final controller = ref.watch(uploadControllerProvider); return ListenableBuilder(listenable: controller, builder: (context, _) { final s = controller.state; return Scaffold(appBar: AppBar(title: Text('Upload')), body: ListView(padding: EdgeInsets.all(16), children: [
  FilledButton.tonal(key: Key('pick-audio-button'), onPressed: s.isUploading ? null : controller.pickAudio, child: Text('Choose MP3')),
  if (s.fileName != null) Padding(... Text(s.fileName!, key: Key('upload-file-name')) + Text(formatDuration(s.durationMs), key: Key('upload-duration'))),
  TextField(key: Key('upload-title'), controller? ...) // gunakan TextField dengan `controller: TextEditingController` yang disinkronkan? Lebih sederhana: `TextFormField(initialValue: s.title, key: ValueKey('upload-title-${s.title}'))`? Hati-hati kehilangan fokus. Rekomendasi: simpan `TextEditingController _titleController, _artistController, _albumController` di State; listener → controller.setTitle; saat pickAudio mengisi default title, sinkronkan `_titleController.text = controller.state.title` setelah `await controller.pickAudio()`.
  TextField(key: Key('upload-artist'), ...), TextField(key: Key('upload-album'), ...),
  OutlinedButton(key: Key('pick-cover-button'), onPressed: s.isUploading ? null : controller.pickCover, child: Text('Choose cover (optional)')),
  if (s.coverName != null) Text(s.coverName!, key: Key('upload-cover-name')),
  if (s.error != null) Row(children: [Expanded(Text(s.error!, key: Key('upload-error'))), TextButton(key: Key('upload-dismiss'), onPressed: controller.dismissError, child: Text('Dismiss'))]),
  FilledButton(key: Key('upload-submit'), onPressed: controller.canUpload ? () async { final track = await controller.upload(); if (track != null && mounted) Navigator.of(context).maybePop(); } : null, child: s.isUploading ? SizedBox(width: 20, height: 20, child: CircularProgressIndicator(strokeWidth: 2)) : Text('Upload')),
]) }); }`; label field: `InputDecoration(labelText: 'Judul')`, `'Artis'`, `'Album'`.
Setelah `pickAudio` dari tombol: `await controller.pickAudio(); if (mounted) setState(() { _titleController.text = controller.state.title; });`.
Router: ganti placeholder `/library/upload` dengan `const UploadScreen()`.

- [ ] **Step 5: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/upload/upload_controller_test.dart test/features/upload/upload_screen_test.dart`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add flutter/lib flutter/test
git commit -m "feat(flutter): add MP3 upload flow with metadata and validation"
```

---

### Task 14: Search (Debounce 300 ms, Race Token, Long-press Actions)

**Files:**
- Create: `flutter/lib/features/search/presentation/search_controller.dart`, `flutter/lib/features/search/presentation/search_providers.dart`, `flutter/lib/features/search/presentation/search_screen.dart`
- Modify: `flutter/lib/core/router/app_router.dart` (branch `/search` memakai `SearchScreen`)
- Test: `flutter/test/features/search/search_controller_test.dart`, `flutter/test/features/search/search_screen_test.dart`

**Interfaces:**
- Consumes: Task 3 `TrackRepository.searchTracks`, Task 4 `PlaylistRepository.getPlaylists`/`addTrack`, Task 8/11 `playWithFeedback`, Task 10 `CoverArt`.
- Produces:
  - `class SearchState { final String query; final bool isSearching; final bool hasSearched; final List<Track> results; final String? error; final String? message; ... copyWith }`
  - `class SearchController extends Notifier<SearchState> { @override SearchState build(); void onQueryChanged(String query); Future<void> submit(); void clear(); Future<List<Playlist>> loadPlaylists(); Future<void> addTrackToPlaylist(Track track, Playlist playlist); void dismissMessage(); }` — nama class `SongSearchController` untuk menghindari bentrok `SearchController` Material. Pakai `SongSearchController`.
  - `final searchControllerProvider = NotifierProvider.autoDispose<SongSearchController, SearchState>(SongSearchController.new);`
  - `class SearchScreen extends ConsumerStatefulWidget { const SearchScreen({super.key}); }` — key `search-field`, `search-clear`, `search-result-$index`.

- [ ] **Step 1: Tulis test yang gagal**

`search_controller_test.dart` (fake repo dengan `Completer` untuk race, `ProviderContainer` overrides):
```dart
test('onQueryChanged debounces 300ms before calling repository', () {
  fakeAsync((async) {
    // buat container & controller di dalam fakeAsync? Notifier build memakai ref; gunakan container.read(searchControllerProvider.notifier)
    c.onQueryChanged('so'); c.onQueryChanged('son');
    async.elapse(const Duration(milliseconds: 299));
    expect(repo.searchCalls, isEmpty);
    async.elapse(const Duration(milliseconds: 1));
    expect(repo.searchCalls.single, 'son');
    async.flushMicrotasks();
  });
});
test('blank query clears results without remote call', () async { ... });
test('submit cancels debounce timer and searches immediately, avoiding duplicate call', () async {
  // onQueryChanged('son'); submit(); elapse 300ms -> searchCalls length 1 with 'son'
});
test('stale response arriving after newer query is ignored', () async {
  // repo completers: 'so' -> c1, 'son' -> c2; onQueryChanged('so'); elapse; onQueryChanged('son'); elapse;
  // c2.complete([track('son')]); pump microtasks -> results son
  // c1.complete([track('stale')]); -> results tetap son
});
test('search failure sets error Could not search your library.', ...);
test('clear resets query/results/hasSearched and cancels pending search', ...);
test('addTrackToPlaylist success sets Added to <title>; failure sets Could not add the track to that playlist.', ...);
```
Catatan `fakeAsync` + Riverpod: `NotifierProvider.autoDispose` butuh container alive; gunakan `container.listen(searchControllerProvider, (_, __) {})` agar autoDispose tidak membuang state. Untuk timer debounce lebih sederhana gunakan widget test dengan `tester.pump`; tetapi unit test fake_async sudah ditambahkan di pubspec Task 1. Bila `fakeAsync` menyulitkan dengan microtask provider, alternatif: inject clock? Tetap tulis test dengan `fakeAsync` dan `container.listen`.
`search_screen_test.dart` (overrides `trackRepositoryProvider`, `playlistRepositoryProvider`, player/history + fake engine):
```dart
testWidgets('shows hint when empty, spinner while searching, results after debounce', ...);
testWidgets('typing triggers debounce 300ms; submit searches immediately; clear button resets', ...);
testWidgets('no results shows No songs in your library match "<query>".', ...);
testWidgets('tap result plays with results as queue', ...);
testWidgets('long-press opens actions: Play now plays; Add to playlist lists playlists and shows Added to <title>', ...);
testWidgets('empty playlists shows No playlists yet. Create one in Library first.', ...);
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/search/search_controller_test.dart test/features/search/search_screen_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi controller**

`SongSearchController`:
- Field `Timer? _debounce; int _token = 0;`; `build()` mendaftarkan `ref.onDispose(() => _debounce?.cancel())` dan mengembalikan `const SearchState()`.
- `onQueryChanged(q)`: `_debounce?.cancel(); state = state.copyWith(query: q, error: null, message: null); if (q.trim().isEmpty) { _token++; _debounce = null; state = const SearchState(); return; } _debounce = Timer(const Duration(milliseconds: 300), () { _run(q); });`
- `submit()`: `_debounce?.cancel(); _debounce = null; final q = state.query; if (q.trim().isEmpty) return; await _run(q);`
- `_run(String q)`: `final token = ++_token; final trimmed = q.trim(); state = state.copyWith(isSearching: true, error: null, hasSearched: true); try { final results = await trackRepository.searchTracks(trimmed); if (token != _token || state.query != q) return; state = state.copyWith(isSearching: false, results: results, hasSearched: true); } catch (e) { if (token != _token || state.query != q) return; state = state.copyWith(isSearching: false, results: [], error: 'Could not search your library.'); }`
- `clear()`: `_debounce?.cancel(); _debounce = null; _token++; state = const SearchState();`
- `loadPlaylists()`: `try { return await playlistRepository.getPlaylists(); } catch (e) { throw AppException(friendlyErrorMessage(e, fallback: 'Could not load your playlists.')); }`
- `addTrackToPlaylist(track, playlist)`: `try { await playlistRepository.addTrack(playlist.playlistId, track.videoId); state = state.copyWith(message: 'Added to ${playlist.title}'); } catch (e) { state = state.copyWith(message: e is AppException ? e.message : 'Could not add the track to that playlist.'); }` — atau lempar ke screen? Karena snackbar sukses/gagal, `message` state dipakai screen lewat `ref.listen(searchControllerProvider.select((s) => s.message), ...)` untuk SnackBar; setelah tampil panggil `dismissMessage()`. Untuk error tambah: fallback `'Could not add the track to that playlist.'` (tetap pakai `friendlyErrorMessage(e, fallback: 'Could not add the track to that playlist.')`).
- `dismissMessage()`: clear message. `copyWith` harus bisa mengosongkan `error`/`message` (gunakan flag atau sentinel; jelaskan: `clearError: true`, `clearMessage: true`).

- [ ] **Step 4: Implementasi SearchScreen**

`SearchScreen`: `TextEditingController _queryController`; `TextField(key: Key('search-field'), controller: _queryController, textInputAction: TextInputAction.search, onChanged: (v) => ref.read(searchControllerProvider.notifier).onQueryChanged(v), onSubmitted: (_) => ref.read(searchControllerProvider.notifier).submit(), decoration: InputDecoration(prefixIcon: Icon(Icons.search), hintText: 'Search your library', suffixIcon: query.isEmpty ? null : IconButton(key: Key('search-clear'), tooltip: 'Clear search', icon: Icon(Icons.clear), onPressed: () { _queryController.clear(); ref.read(searchControllerProvider.notifier).clear(); })))`.
Body `ref.watch(searchControllerProvider)`:
- `isSearching && results.isEmpty` → spinner;
- `error != null && results.isEmpty` → `Text(error)` + retry `submit()`;
- `!hasSearched` → hint `Text('Search songs, artists or albums in your library.')`;
- `hasSearched && results.isEmpty` → `Text('No songs in your library match "${state.query.trim()}".')`;
- results → `ListView.builder` rows `ListTile(key: Key('search-result-$i'), leading: CoverArt(...48), title, subtitle artist, trailing duration)`; tap → `playWithFeedback(ref, context, track, queue: results, index: i)`; long-press → `showModalBottomSheet` action sheet: `ListTile(leading: Icon(Icons.play_arrow), title: Text('Play now'), onTap: pop + playWithFeedback(...))`, divider/header `Text('Add to playlist')`, isi daftar playlist dari `controller.loadPlaylists()` (FutureBuilder): loading spinner, error `Text('Could not load your playlists.')` + retry? minimal error text, kosong `Text('No playlists yet. Create one in Library first.')`, ada → `ListTile(key: Key('add-to-playlist-${p.playlistId}'), leading: Icon(Icons.playlist_add), title: Text(p.title, maxLines: 1), onTap: () { pop; controller.addTrackToPlaylist(track, p); })`.
SnackBar message: `ref.listen(searchControllerProvider.select((s) => s.message), (prev, next) { if (next != null && mounted) { ScaffoldMessenger.of(context)..hideCurrentSnackBar()..showSnackBar(SnackBar(content: Text(next), action: SnackBarAction(label: 'Dismiss', onPressed: () => ref.read(searchControllerProvider.notifier).dismissMessage()))); } })`. Error/search messages? Search error shown inline.
Router branch `/search` → `const SearchScreen()`.

- [ ] **Step 5: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/search/search_controller_test.dart test/features/search/search_screen_test.dart`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add flutter/lib flutter/test
git commit -m "feat(flutter): add search with debounce, race protection, and playlist actions"
```

---

### Task 15: History Screen

**Files:**
- Create: `flutter/lib/features/history/presentation/history_screen.dart`
- Modify: `flutter/lib/features/history/presentation/history_providers.dart` (tambah `HistoryController` + `historyControllerProvider`), `flutter/lib/core/router/app_router.dart` (branch `/history` memakai `HistoryScreen`)
- Test: `flutter/test/features/history/history_controller_test.dart`, `flutter/test/features/history/history_screen_test.dart`

**Interfaces:**
- Consumes: Task 5 `HistoryRepository`, Task 2 `HistoryEntry`/`formatPlayedAt`, Task 10 `CoverArt`, Task 11 `playWithFeedback`.
- Produces:
  - `class HistoryController extends AsyncNotifier<List<HistoryEntry>> { @override Future<List<HistoryEntry>> build(); Future<void> refresh(); }` — `build` memanggil `historyRepositoryProvider.getRecent()`; kegagalan dibungkus `AppException(friendlyErrorMessage(e, fallback: 'Could not load your history.'))`; `refresh` memuat ulang tanpa membuang data lama saat loading (`state = await AsyncValue.guard(_load)`).
  - `final historyControllerProvider = AsyncNotifierProvider<HistoryController, List<HistoryEntry>>(HistoryController.new);`
  - `class HistoryScreen extends ConsumerStatefulWidget { const HistoryScreen({super.key}); }` — key `history-row-$index`.

- [ ] **Step 1: Tulis test yang gagal**

`history_controller_test.dart` (fake `HistoryRepository`, `ProviderContainer` override `historyRepositoryProvider`):
```dart
test('build loads recent history entries', () async {
  fake.entries = [HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:45')];
  final entries = await container.read(historyControllerProvider.future);
  expect(entries.single.track.videoId, 'a');
});
test('build failure surfaces AppException with history fallback', () async {
  fake.failGetRecent = true;
  await expectLater(container.read(historyControllerProvider.future), throwsA(isA<AppException>().having((e) => e.message, 'message', 'Could not load your history.')));
});
test('refresh reloads entries and replaces previous list', () async {
  // entries ['a'] -> refresh dengan entries ['b','a'] -> state.value ids ['b','a']
});
```
`history_screen_test.dart` (overrides `historyRepositoryProvider`, player engine/repo fakes):
```dart
testWidgets('empty state shows No plays yet. Play a song from your library.', ...);
testWidgets('rows show title, artist, formatted timestamp, duration', ...);
testWidgets('tap row plays with history order as queue at tapped index', ...);
testWidgets('error shows Could not load your history. and Retry reloads', ...);
testWidgets('resume triggers refresh', (tester) async {
  // render, clear fake.getRecentCalls count, tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
  // await tester.pumpAndSettle(); expect(fake.getRecentCalls, 1);
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/history/history_controller_test.dart test/features/history/history_screen_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi controller dan screen**

`HistoryController._load` membungkus error seperti di `build`. `HistoryScreen` `ConsumerStatefulWidget` + `WidgetsBindingObserver`; `initState` menambah observer; `didChangeAppLifecycleState(resumed)` → `ref.read(historyControllerProvider.notifier).refresh()`; `dispose` remove observer. `build`: `Scaffold(appBar: AppBar(title: Text('History')), body: ref.watch(historyControllerProvider).when(data: ..., loading: ..., error: ...))` — gunakan `valueOrNull` agar refresh tidak mengosongkan daftar. Data kosong → `Center(Text('No plays yet. Play a song from your library.'))`. Daftar → `ListView.builder` baris `ListTile(key: Key('history-row-$i'), leading: CoverArt(url: track.thumbnailUrl, size: 48), title: Text(track.title, maxLines: 1, overflow: ellipsis), subtitle: Text(track.artist, maxLines: 1, overflow: ellipsis), trailing: Column(mainAxisSize: min, crossAxisAlignment: end, children: [Text(track.durationLabel), Text(formatPlayedAt(entry.playedAt), style: bodySmall)]), onTap: () => playWithFeedback(ref, context, entry.track, queue: entries.map((e) => e.track).toList(), index: i))`. Error → `Text(friendlyErrorMessage(e, fallback: 'Could not load your history.'))` + `FilledButton(child: Text('Retry'), onPressed: refresh)`.
Router branch `/history` → `const HistoryScreen()`.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/history/history_controller_test.dart test/features/history/history_screen_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib flutter/test
git commit -m "feat(flutter): add history screen with resume refresh"
```

---

### Task 16: Settings (Account, Theme, About, Log out)

**Files:**
- Create: `flutter/lib/core/app_info.dart`, `flutter/lib/features/settings/presentation/settings_screen.dart`
- Modify: `flutter/lib/core/router/app_router.dart` (branch `/settings` memakai `SettingsScreen`)
- Test: `flutter/test/features/settings/settings_screen_test.dart`

**Interfaces:**
- Consumes: Task 6 `sessionControllerProvider`, Task 7 `themeControllerProvider`/`AppTheme`, Task 8 `playerControllerProvider`, Task 11 `showErrorMessage`.
- Produces:
  - `const String kAppVersion = '1.0.0';` di `lib/core/app_info.dart` (samakan dengan `version:` di `pubspec.yaml`, `1.0.0+1`).
  - `class SettingsScreen extends ConsumerStatefulWidget { const SettingsScreen({super.key}); }` — key `logout-button`, `theme-youtube-music`, `theme-dark`.

- [ ] **Step 1: Tulis test yang gagal**

`settings_screen_test.dart` (pump `SonaraApp` dalam `ProviderScope` dengan fake `AuthGateway` sesi signedIn, prefs mock, fake engine/track repo/history repo, `supabaseConfigProvider` configured; buka tab Settings lewat `nav-settings` atau `routerProvider.go('/settings')`):
```dart
testWidgets('shows account email, theme radio labels/descriptions, and version', (tester) async {
  // expect 'demo@sonara.app', 'Signed in with Supabase', 'YouTube Music', 'Dark theme with YouTube Music red accents', 'Dark', 'Dark theme without red accents', 'Version 1.0.0'
});
testWidgets('selecting Dark updates theme and persists dark_no_red', (tester) async {
  await tester.tap(find.byKey(const ValueKey('theme-dark')));
  await tester.pumpAndSettle();
  expect(prefs.getString('theme'), 'dark_no_red');
  final app = tester.widget<MaterialApp>(find.byType(MaterialApp));
  expect(app.theme!.colorScheme.primary, const Color(0xFF8AB4F8));
});
testWidgets('log out shows Logging out…, stops playback, signs out, and redirects to AuthScreen', (tester) async {
  // start playback via controller.playTrack(a); fake auth.signOutCompleter = Completer();
  // tap logout-button -> pump -> find 'Logging out…' & button disabled; engine.stopCalls == 1
  // complete signOut -> pumpAndSettle -> find.byType(AuthScreen) findsOneWidget
});
testWidgets('log out still clears local session and redirects when remote signOut fails', (tester) async {
  // fake auth.signOutError = Exception('network'); tap logout -> pumpAndSettle -> AuthScreen; engine.stopCalls == 1
});
```

- [ ] **Step 2: Jalankan test untuk memastikan gagal**

Run: `flutter test test/features/settings/settings_screen_test.dart`
Expected: FAIL.

- [ ] **Step 3: Implementasi SettingsScreen**

`ConsumerStatefulWidget` dengan `bool _isLoggingOut = false`.
`Scaffold(appBar: AppBar(title: Text('Settings')), body: ListView(children: [...]))`:
- `_SectionHeader('Account')`: `ListTile(leading: Icon(Icons.account_circle), title: Text(email ?? 'Not signed in'), subtitle: Text('Signed in with Supabase'))`; email dari `ref.watch(sessionControllerProvider)` — `AuthSignedIn` → `session.email`, lainnya → null.
- `_SectionHeader('Theme')`: `RadioGroup<AppTheme>(groupValue: theme, onChanged: (value) { if (value != null) unawaited(ref.read(themeControllerProvider.notifier).setTheme(value)); }, child: Column(children: [RadioListTile<AppTheme>(key: Key('theme-youtube-music'), value: AppTheme.youtubeMusic, title: Text('YouTube Music'), subtitle: Text('Dark theme with YouTube Music red accents')), RadioListTile<AppTheme>(key: Key('theme-dark'), value: AppTheme.darkNoRed, title: Text('Dark'), subtitle: Text('Dark theme without red accents'))]))` — jangan memakai `groupValue`/`onChanged` pada `RadioListTile` (deprecated di Flutter 3.50).
- `_SectionHeader('About')`: `ListTile(leading: Icon(Icons.info_outline), title: Text('Sonara'), subtitle: Text('Version $kAppVersion'))`.
- `Padding`: `FilledButton.icon(key: Key('logout-button'), style: FilledButton.styleFrom(backgroundColor: colorScheme.error, foregroundColor: colorScheme.onError), onPressed: _isLoggingOut ? null : _logout, icon: _isLoggingOut ? SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2)) : Icon(Icons.logout), label: Text(_isLoggingOut ? 'Logging out…' : 'Log out'))`.
`_logout`: `setState(() => _isLoggingOut = true); ref.read(playerControllerProvider.notifier).stop(); try { await ref.read(sessionControllerProvider.notifier).signOut(); } catch (e) { if (mounted) showErrorMessage(context, e is AppException ? e.message : 'Could not log out.'); } finally { if (mounted) setState(() => _isLoggingOut = false); }`. Redirect ke `/login` terjadi otomatis dari router saat state menjadi `AuthSignedOut` (termasuk saat remote logout gagal).
Router branch `/settings` → `const SettingsScreen()`; sebelum commit, pastikan `main.dart` tetap memuat tema awal dari prefs lewat `sharedPreferencesProvider` override dan `JustAudioBackground.init`/`Supabase.initialize` sesuai Task 1. Update `pubspec.yaml` `version: 1.0.0+1` bila `flutter create` menghasilkan versi lain agar cocok `kAppVersion`.

- [ ] **Step 4: Jalankan test untuk memastikan lulus**

Run: `flutter test test/features/settings/settings_screen_test.dart`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add flutter/lib flutter/test flutter/pubspec.yaml
git commit -m "feat(flutter): add settings screen with theme switch and logout"
```

---

### Task 17: Verifikasi Akhir, Build APK, dan Uji Emulator

**Files:**
- Modify (hanya bila verifikasi menemukan bug): file Flutter terkait + test baru
- No test file baru wajib; seluruh suite harus hijau.

**Interfaces:**
- Consumes: seluruh task 1–16.
- Produces: bukti verifikasi (output analyze/test/build + hasil uji emulator) untuk laporan akhir.

- [ ] **Step 1: Analisis statis dan seluruh test**

Run:
```bash
flutter analyze
flutter test
```
Expected: `No issues found!`; semua test PASS; catat jumlah test di laporan.

- [ ] **Step 2: Pastikan rahasia & backend tidak tersentuh**

Run:
```bash
git status --short
git check-ignore -v flutter/config/supabase.json
git diff 928bc3f --stat -- android supabase server extension web-app
```
Expected: `flutter/config/supabase.json` ignored; tidak ada perubahan pada `android/`, `supabase/`, `server/`, `extension/`, `web-app/`; hanya key `sb_publishable_...` di `flutter/config/supabase.json` (tidak ada `service_role` di repo: `git grep -n "service_role" -- flutter` kosong).

- [ ] **Step 3: Build APK debug dengan config Supabase**

Run (dari `project/flutter/`):
```bash
flutter build apk --debug --dart-define-from-file=config/supabase.json
```
Expected: sukses; APK di `flutter/build/app/outputs/flutter-apk/app-debug.apk`.

- [ ] **Step 4: Pasang dan uji di emulator**

Run:
```bash
adb -s emulator-5554 install -r build/app/outputs/flutter-apk/app-debug.apk
adb -s emulator-5554 shell monkey -p com.sonara.app -c android.intent.category.LAUNCHER 1
adb -s emulator-5554 logcat -d -s flutter:* AndroidRuntime:E
```
Verifikasi manual dengan akun `demo@sonara.app` / `sonara12345`:
1. Login → `/library`, tab Songs memuat 100 lagu + cover (signed URL bekerja); tab Liked/Playlists sesuai data demo.
2. Play lagu → `/playing` menampilkan judul/artis/cover, play/pause/next/prev/seek/shuffle/repeat/volume/mute/like; queue sheet menampilkan urutan dan bisa lompat track.
3. Notifikasi media muncul di shade/lockscreen; tombol play/pause dan next mengubah track yang sama di app.
4. Search (debounce, ketik kata kunci) → hasil muncul; long-press → Play now dan Add to playlist; snackbar `Added to <playlist>`.
5. Playlists: buat playlist baru (langsung masuk detail), Add songs, reorder drag, hapus track, hapus playlist; Library me-refresh setelah kembali.
6. History bertambah setelah playback dan tampil dengan timestamp; tap baris memutar.
7. Settings: ganti tema `Dark` (aksen biru), force-stop lalu buka lagi → tema tetap `Dark`; kembali ke `YouTube Music` → merah.
8. Logout → kembali ke form login; login lagi → data tetap.
9. Jika ada MP3 kecil buatan sendiri: upload lewat form (judul default, durasi terbaca, cover opsional), tampil di Songs, lalu hapus lagi lagu uji tersebut agar akun demo bersih (hapus juga playlist uji coba).
10. Periksa logcat tidak ada error fatal/exception Supabase.

- [ ] **Step 5: Perbaiki bug yang ditemukan dengan siklus TDD**

Jika ada kegagalan: tulis/ubah test yang mereproduksi (RED), perbaiki implementasi (GREEN), jalankan `flutter test` penuh, lalu commit perbaikan dengan pesan `fix(flutter): ...` (lokal saja, tanpa push).

- [ ] **Step 6: Laporan akhir**

Ringkas hasil: jumlah test lulus, status `flutter analyze`, path APK, hasil uji emulator (termasuk yang tidak bisa diuji dan alasannya), daftar commit lokal. Pastikan `git status` bersih dan tidak ada push ke remote.

---

## Catatan Eksekusi

- Setiap task mengasumsikan task sebelumnya sudah di-commit; jangan melompati test RED.
- Bila signature package stable yang di-resolve Task 1 berbeda dari contoh (mis. nama parameter Riverpod/just_audio/supabase_flutter), sesuaikan implementasi dengan dokumentasi package yang terpasang dan pertahankan kontrak interface di atas.
- Jangan menambah dependency di luar Task 1 tanpa alasan kuat; jangan memakai code generation.

