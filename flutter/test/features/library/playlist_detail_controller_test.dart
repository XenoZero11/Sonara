import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/playlist_detail_controller.dart';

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
  late FakePlaylistRepository repo;
  late FakeTrackRepository trackRepo;

  setUp(() {
    repo = FakePlaylistRepository()
      ..playlists = [
        const Playlist(
          playlistId: 'p1',
          title: 'Mix',
          description: 'Chill songs',
        ),
      ];
    trackRepo = FakeTrackRepository();
  });

  PlaylistDetailController createController() {
    return PlaylistDetailController(
      playlistRepository: repo,
      trackRepository: trackRepo,
      playlistId: 'p1',
    );
  }

  test(
    'load fetches playlist metadata and tracks; failure sets Could not load this playlist.',
    () async {
      repo.playlistTracks = [track('a'), track('b')];
      final controller = createController();
      expect(controller.hasLoaded, isFalse);
      expect(controller.isLoading, isFalse);

      await controller.load();

      expect(controller.hasLoaded, isTrue);
      expect(controller.isLoading, isFalse);
      expect(controller.error, isNull);
      expect(controller.playlist?.title, 'Mix');
      expect(controller.playlist?.description, 'Chill songs');
      expect(controller.tracks.map((t) => t.videoId), ['a', 'b']);

      repo.failGetPlaylistTracks = true;
      final failing = createController();
      await failing.load();
      expect(failing.error, 'Could not load this playlist.');
      expect(failing.isLoading, isFalse);
      expect(failing.hasLoaded, isTrue);
    },
  );

  test(
    'reorder applies optimistic order before repository completes and keeps it on success',
    () async {
      repo.playlistTracks = [track('a'), track('b'), track('c')];
      final controller = createController();
      await controller.load();

      final completer = Completer<void>();
      repo.reorderCompleter = completer;
      final future = controller.reorder(0, 2);
      expect(controller.tracks.map((t) => t.videoId), ['b', 'c', 'a']);
      expect(repo.reorderCalls.single.$1, 'p1');
      expect(repo.reorderCalls.single.$2, ['b', 'c', 'a']);
      completer.complete();
      await future;
      expect(controller.tracks.map((t) => t.videoId), ['b', 'c', 'a']);
    },
  );

  test('reorder failure reverts order and throws AppException with fallback', () async {
    repo.playlistTracks = [track('a'), track('b'), track('c')];
    final controller = createController();
    await controller.load();
    repo.failReorder = true;

    await expectLater(
      controller.reorder(0, 2),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not reorder this playlist.',
        ),
      ),
    );
    expect(controller.tracks.map((t) => t.videoId), ['a', 'b', 'c']);
  });

  test('reorder ignores out-of-range or no-op moves', () async {
    repo.playlistTracks = [track('a'), track('b')];
    final controller = createController();
    await controller.load();

    await controller.reorder(0, 0);
    await controller.reorder(0, 2);
    await controller.reorder(-1, 1);

    expect(repo.reorderCalls, isEmpty);
    expect(controller.tracks.map((t) => t.videoId), ['a', 'b']);
  });

  test('removeTrack calls repository and removes row; failure keeps row and throws', () async {
    repo.playlistTracks = [track('a'), track('b'), track('c')];
    final controller = createController();
    await controller.load();

    await controller.removeTrack(track('b'));
    expect(repo.removeTrackCalls.single, ('p1', 'b'));
    expect(controller.tracks.map((t) => t.videoId), ['a', 'c']);

    repo.failRemoveTrack = true;
    await expectLater(
      controller.removeTrack(track('a')),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not remove the track from this playlist.',
        ),
      ),
    );
    expect(controller.tracks.map((t) => t.videoId), ['a', 'c']);
  });

  test(
    'availableForAdd excludes tracks already in playlist; addTrack calls repository and refreshes',
    () async {
      repo.playlistTracks = [track('a'), track('b')];
      trackRepo.tracks = [track('a'), track('b'), track('c'), track('d')];
      repo.catalog = {'c': track('c'), 'd': track('d')};
      final controller = createController();
      await controller.load();

      final available = await controller.availableForAdd();
      expect(available.map((t) => t.videoId), ['c', 'd']);

      await controller.addTrack(track('c'));
      expect(repo.addTrackCalls.single, ('p1', 'c'));
      expect(repo.getPlaylistTracksCalls, 2);
      expect(controller.tracks.map((t) => t.videoId), ['a', 'b', 'c']);

      repo.failAddTrack = true;
      await expectLater(
        controller.addTrack(track('d')),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Could not add the track to this playlist.',
          ),
        ),
      );
      expect(controller.tracks.map((t) => t.videoId), ['a', 'b', 'c']);

      trackRepo.failGetTracks = true;
      await expectLater(
        controller.availableForAdd(),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Could not load your library.',
          ),
        ),
      );
    },
  );

  test(
    'addTrack succeeds locally when post-add refresh fails',
    () async {
      repo.playlistTracks = [track('a'), track('b')];
      final controller = createController();
      await controller.load();
      repo.failGetPlaylistTracks = true;

      await controller.addTrack(track('c'));

      expect(repo.addTrackCalls.single, ('p1', 'c'));
      expect(controller.tracks.map((t) => t.videoId), ['a', 'b', 'c']);
    },
  );

  test('deletePlaylist calls repository and surfaces Could not delete this playlist. on failure', () async {
    repo.playlistTracks = [track('a')];
    final controller = createController();
    await controller.load();

    await controller.deletePlaylist();
    expect(repo.deleteCalls.single, 'p1');

    repo.failDelete = true;
    await expectLater(
      controller.deletePlaylist(),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not delete this playlist.',
        ),
      ),
    );
  });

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
}
