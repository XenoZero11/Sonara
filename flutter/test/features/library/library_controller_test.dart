import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/core/errors/friendly_error.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';

import '../player/support/player_fakes.dart';

Track track(String id, {bool isLiked = false}) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: 100000,
    isLiked: isLiked,
  );
}

void main() {
  late FakeTrackRepository trackRepo;
  late FakePlaylistRepository playlistRepo;
  late ProviderContainer container;

  setUp(() {
    trackRepo = FakeTrackRepository()
      ..tracks = [track('a', isLiked: true), track('b')]
      ..liked = [track('a', isLiked: true)]
      ..urls.addAll({'a': 'https://a', 'b': 'https://b'});
    playlistRepo = FakePlaylistRepository()
      ..playlists = [const Playlist(playlistId: 'p1', title: 'Mix')];
    container = ProviderContainer(
      overrides: [
        trackRepositoryProvider.overrideWithValue(trackRepo),
        playlistRepositoryProvider.overrideWithValue(playlistRepo),
      ],
    );
  });

  tearDown(() {
    container.dispose();
  });

  test('build loads tracks, liked, playlists together', () async {
    final snapshot = await container.read(libraryControllerProvider.future);

    expect(snapshot.tracks.map((t) => t.videoId), ['a', 'b']);
    expect(snapshot.liked, hasLength(1));
    expect(snapshot.liked.single.isLiked, isTrue);
    expect(snapshot.playlists.single.title, 'Mix');
    expect(trackRepo.getTracksCalls, 1);
    expect(trackRepo.getLikedTracksCalls, 0);
    expect(playlistRepo.getPlaylistsCalls, 1);
  });

  test('deleteTrack removes track from songs and liked', () async {
    await container.read(libraryControllerProvider.future);
    final controller = container.read(libraryControllerProvider.notifier);

    await controller.deleteTrack(track('a'));

    expect(trackRepo.deletedTracks.single.videoId, 'a');
    final snapshot = container.read(libraryControllerProvider).value!;
    expect(snapshot.tracks.map((t) => t.videoId), ['b']);
    expect(snapshot.liked, isEmpty);
  });

  test('deleteTrack failure surfaces Could not delete this song.', () async {
    await container.read(libraryControllerProvider.future);
    trackRepo.failDeleteTrack = true;
    final controller = container.read(libraryControllerProvider.notifier);

    await expectLater(
      controller.deleteTrack(track('a')),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not delete this song.',
        ),
      ),
    );
    final snapshot = container.read(libraryControllerProvider).value!;
    expect(snapshot.tracks.map((t) => t.videoId), ['a', 'b']);
    expect(snapshot.liked.map((t) => t.videoId), ['a']);
  });

  test(
    'unlike removes liked row optimistically and reverts on failure',
    () async {
      await container.read(libraryControllerProvider.future);
      final likedTrack = track('a', isLiked: true);
      trackRepo.failSetLiked = true;
      final controller = container.read(libraryControllerProvider.notifier);

      final future = controller.unlike(likedTrack);
      expect(
        container.read(libraryControllerProvider).value!.liked,
        isEmpty,
        reason: 'optimistic removal sync before awaiting repository',
      );
      expect(trackRepo.setLikedCalls.single, ('a', false));

      await expectLater(
        future,
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Could not update like.',
          ),
        ),
      );
      expect(
        container
            .read(libraryControllerProvider)
            .value!
            .liked
            .map((t) => t.videoId),
        ['a'],
      );
    },
  );

  test('unlike success keeps row removed and calls repository', () async {
    await container.read(libraryControllerProvider.future);
    final controller = container.read(libraryControllerProvider.notifier);

    await controller.unlike(track('a', isLiked: true));

    expect(trackRepo.setLikedCalls.single, ('a', false));
    expect(container.read(libraryControllerProvider).value!.liked, isEmpty);
  });

  test(
    'createPlaylist inserts at front and deletePlaylist removes it',
    () async {
      await container.read(libraryControllerProvider.future);
      final controller = container.read(libraryControllerProvider.notifier);

      final created = await controller.createPlaylist('New Mix', 'Late night');

      expect(created.title, 'New Mix');
      expect(created.description, 'Late night');
      expect(playlistRepo.createCalls.single, ('New Mix', 'Late night'));
      var snapshot = container.read(libraryControllerProvider).value!;
      expect(snapshot.playlists.map((p) => p.title), ['New Mix', 'Mix']);

      await controller.deletePlaylist(snapshot.playlists.last);

      expect(playlistRepo.deleteCalls.single, 'p1');
      snapshot = container.read(libraryControllerProvider).value!;
      expect(snapshot.playlists.map((p) => p.title), ['New Mix']);
    },
  );

  test('createPlaylist failure surfaces Could not create playlist.', () async {
    await container.read(libraryControllerProvider.future);
    playlistRepo.failCreate = true;
    final controller = container.read(libraryControllerProvider.notifier);

    await expectLater(
      controller.createPlaylist('New Mix', null),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not create playlist.',
        ),
      ),
    );
    final snapshot = container.read(libraryControllerProvider).value!;
    expect(snapshot.playlists.map((p) => p.title), ['Mix']);
  });

  test(
    'deletePlaylist failure surfaces Could not delete this playlist.',
    () async {
      await container.read(libraryControllerProvider.future);
      playlistRepo.failDelete = true;
      final controller = container.read(libraryControllerProvider.notifier);
      final playlist = container
          .read(libraryControllerProvider)
          .value!
          .playlists
          .single;

      await expectLater(
        controller.deletePlaylist(playlist),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Could not delete this playlist.',
          ),
        ),
      );
      final snapshot = container.read(libraryControllerProvider).value!;
      expect(snapshot.playlists.single.title, 'Mix');
    },
  );

  test('build failure surfaces AppException with library fallback', () async {
    trackRepo.failGetTracks = true;
    Object? caught;
    try {
      await container.read(libraryControllerProvider.future);
    } catch (error) {
      caught = error;
    }

    expect(caught, isA<AppException>());
    expect(
      friendlyErrorMessage(caught!, fallback: 'Could not load your library.'),
      'Could not load your library.',
    );
  });

  test(
    'refresh keeps previous data while loading and sets error on failure',
    () async {
      await container.read(libraryControllerProvider.future);
      final controller = container.read(libraryControllerProvider.notifier);

      final gate = Completer<void>();
      trackRepo.blockNextGetTracks = gate;
      final refresh = controller.refresh();

      final loading = container.read(libraryControllerProvider);
      expect(loading.isLoading, isTrue);
      expect(loading.value!.tracks.map((t) => t.videoId), [
        'a',
        'b',
      ], reason: 'existing library data stays available during refresh');

      gate.complete();
      await refresh;
      expect(
        container
            .read(libraryControllerProvider)
            .value!
            .tracks
            .map((t) => t.videoId),
        ['a', 'b'],
      );

      trackRepo.failGetTracks = true;
      await controller.refresh();

      final failed = container.read(libraryControllerProvider);
      expect(failed.hasError, isTrue);
      expect(
        failed.error,
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not load your library.',
        ),
      );
    },
  );
}
