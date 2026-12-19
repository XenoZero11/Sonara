import 'dart:async';

import 'package:fake_async/fake_async.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/search/presentation/search_controller.dart';
import 'package:sonara/features/search/presentation/search_providers.dart';

import '../player/support/player_fakes.dart';

Track track(String id) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: 60000,
  );
}

void main() {
  late FakeTrackRepository trackRepo;
  late FakePlaylistRepository playlistRepo;
  late ProviderContainer container;

  setUp(() {
    trackRepo = FakeTrackRepository();
    playlistRepo = FakePlaylistRepository()
      ..playlists = [const Playlist(playlistId: 'p1', title: 'Mix')];
    container = ProviderContainer(
      overrides: [
        trackRepositoryProvider.overrideWithValue(trackRepo),
        playlistRepositoryProvider.overrideWithValue(playlistRepo),
      ],
    );
    // Keep the autoDispose provider alive for the duration of each test.
    container.listen(searchControllerProvider, (_, _) {});
  });

  tearDown(() {
    container.dispose();
  });

  SongSearchController controller() {
    return container.read(searchControllerProvider.notifier);
  }

  SearchState state() => container.read(searchControllerProvider);

  test('onQueryChanged debounces 300ms before calling repository', () {
    fakeAsync((async) {
      final repo = FakeTrackRepository()..searchResults = [track('a')];
      final pending = Completer<List<Track>>();
      repo.searchCompleters['son'] = pending;
      final scoped = ProviderContainer(
        overrides: [trackRepositoryProvider.overrideWithValue(repo)],
      );
      scoped.listen(searchControllerProvider, (_, _) {});
      final c = scoped.read(searchControllerProvider.notifier);

      c.onQueryChanged('so');
      c.onQueryChanged('son');
      async.elapse(const Duration(milliseconds: 299));
      expect(repo.searchCalls, isEmpty);
      expect(scoped.read(searchControllerProvider).isSearching, isFalse);

      async.elapse(const Duration(milliseconds: 1));
      expect(repo.searchCalls.single, 'son');
      expect(scoped.read(searchControllerProvider).isSearching, isTrue);
      expect(scoped.read(searchControllerProvider).results, isEmpty);

      pending.complete([track('a')]);
      async.flushMicrotasks();
      expect(scoped.read(searchControllerProvider).isSearching, isFalse);
      expect(
        scoped.read(searchControllerProvider).results.map((t) => t.videoId),
        ['a'],
      );
      scoped.dispose();
    });
  });

  test('blank query clears results without remote call', () {
    fakeAsync((async) {
      final c = controller();
      trackRepo.searchResults = [track('a')];
      c.onQueryChanged('son');
      async.elapse(const Duration(milliseconds: 300));
      async.flushMicrotasks();
      expect(state().results.map((t) => t.videoId), ['a']);
      expect(trackRepo.searchCalls, ['son']);

      c.onQueryChanged('   ');
      expect(state().query, isEmpty);
      expect(state().results, isEmpty);
      expect(state().hasSearched, isFalse);
      expect(state().isSearching, isFalse);
      expect(state().error, isNull);

      async.elapse(const Duration(milliseconds: 300));
      async.flushMicrotasks();
      expect(trackRepo.searchCalls, ['son']);
    });
  });

  test(
    'submit cancels debounce timer and searches immediately, avoiding duplicate call',
    () {
      fakeAsync((async) {
        final c = controller();
        trackRepo.searchResults = [track('a')];
        c.onQueryChanged('son');
        unawaited(c.submit());

        expect(trackRepo.searchCalls, ['son']);
        async.elapse(const Duration(milliseconds: 300));
        expect(trackRepo.searchCalls, ['son']);

        async.flushMicrotasks();
        expect(state().results.map((t) => t.videoId), ['a']);
        expect(state().isSearching, isFalse);
      });
    },
  );

  test('stale response arriving after newer query is ignored', () {
    fakeAsync((async) {
      final c = controller();
      final c1 = Completer<List<Track>>();
      final c2 = Completer<List<Track>>();
      trackRepo.searchCompleters['so'] = c1;
      trackRepo.searchCompleters['son'] = c2;

      c.onQueryChanged('so');
      async.elapse(const Duration(milliseconds: 300));
      c.onQueryChanged('son');
      async.elapse(const Duration(milliseconds: 300));
      expect(trackRepo.searchCalls, ['so', 'son']);

      c2.complete([track('son')]);
      async.flushMicrotasks();
      expect(state().results.map((t) => t.videoId), ['son']);
      expect(state().isSearching, isFalse);

      c1.complete([track('stale')]);
      async.flushMicrotasks();
      expect(state().results.map((t) => t.videoId), ['son']);
      expect(state().isSearching, isFalse);
      expect(state().query, 'son');
    });
  });

  test('search failure sets error Could not search your library.', () async {
    final c = controller();
    trackRepo.failSearch = true;

    c.onQueryChanged('boom');
    await c.submit();

    expect(state().error, 'Could not search your library.');
    expect(state().results, isEmpty);
    expect(state().isSearching, isFalse);
    expect(state().hasSearched, isTrue);
  });

  test('clear resets query/results/hasSearched and cancels pending search', () {
    fakeAsync((async) {
      final c = controller();
      trackRepo.searchResults = [track('a')];
      c.onQueryChanged('son');
      async.elapse(const Duration(milliseconds: 300));
      async.flushMicrotasks();
      expect(state().hasSearched, isTrue);
      expect(state().results, hasLength(1));

      c.onQueryChanged('next');
      c.clear();

      expect(state().query, isEmpty);
      expect(state().results, isEmpty);
      expect(state().hasSearched, isFalse);
      expect(state().isSearching, isFalse);
      expect(state().error, isNull);
      expect(state().message, isNull);

      async.elapse(const Duration(milliseconds: 300));
      expect(trackRepo.searchCalls, ['son']);
    });
  });

  test(
    'addTrackToPlaylist success sets Added to <title>; failure sets Could not add the track to that playlist.',
    () async {
      final c = controller();
      const playlist = Playlist(playlistId: 'p1', title: 'Mix');

      await c.addTrackToPlaylist(track('a'), playlist);
      expect(playlistRepo.addTrackCalls.single, ('p1', 'a'));
      expect(state().message, 'Added to Mix');

      c.dismissMessage();
      expect(state().message, isNull);

      playlistRepo
        ..failAddTrack = true
        ..addTrackError = null;
      await c.addTrackToPlaylist(track('b'), playlist);
      expect(state().message, 'Could not add the track to that playlist.');

      playlistRepo.addTrackError = const AppException('Not your playlist.');
      await c.addTrackToPlaylist(track('c'), playlist);
      expect(state().message, 'Not your playlist.');

      playlistRepo.addTrackError = const ValidationException(
        'Track already added.',
      );
      await c.addTrackToPlaylist(track('c'), playlist);
      expect(state().message, 'Track already added.');
    },
  );

  test('copyWith clears nullable error and message explicitly', () {
    const base = SearchState(query: 'x', error: 'e', message: 'm');

    expect(base.copyWith(clearError: true).error, isNull);
    expect(base.copyWith(clearError: true).message, 'm');
    expect(base.copyWith(clearMessage: true).message, isNull);
    expect(base.copyWith(clearMessage: true).error, 'e');
    expect(base.copyWith().error, 'e');
    expect(base.copyWith().message, 'm');
    expect(base.copyWith(query: 'y').query, 'y');
  });

  test('onQueryChanged clears previous error and message', () async {
    final c = controller();
    trackRepo.failSearch = true;
    c.onQueryChanged('boom');
    await c.submit();
    expect(state().error, 'Could not search your library.');

    trackRepo.failSearch = false;
    trackRepo.searchResults = [track('a')];
    c.onQueryChanged('son');
    expect(state().error, isNull);
    expect(state().message, isNull);
  });

  test('loadPlaylists returns playlists and wraps failures in AppException', () async {
    final c = controller();
    final playlists = await c.loadPlaylists();
    expect(playlists.single.title, 'Mix');
    expect(playlistRepo.getPlaylistsCalls, 1);

    playlistRepo.failGetPlaylists = true;
    await expectLater(
      c.loadPlaylists(),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not load your playlists.',
        ),
      ),
    );

    playlistRepo.getPlaylistsError = const AppException('Session expired.');
    await expectLater(
      c.loadPlaylists(),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Session expired.',
        ),
      ),
    );
  });
}
