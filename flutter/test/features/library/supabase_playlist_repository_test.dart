import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/core/supabase/gateways.dart';
import 'package:sonara/core/supabase/rows.dart';
import 'package:sonara/features/library/data/supabase_playlist_repository.dart';
import 'package:sonara/features/library/domain/playlist_repository.dart';

class FakePlaylistRemoteDataSource implements PlaylistRemoteDataSource {
  final List<String> calls = [];
  List<PlaylistRow> playlists = [];
  List<PlaylistTrackRow> tracks = [];
  List<PlaylistTrackRow>? tracksAfterDelete;

  final List<String> listPlaylistsCalls = [];
  final List<(String, String)> listPlaylistTracksCalls = [];
  final List<
      ({String id, String userId, String name, String? description})>
      insertedPlaylists = [];
  final List<(String, String)> deletedPlaylists = [];
  final List<
    ({String userId, String playlistId, String name, String? description})
  >
  updatedPlaylists = [];
  final List<({String playlistId, String trackId, int position})>
      insertedTrackCalls = [];
  final List<(String, String)> deletedTrackCalls = [];
  final List<(String, String, int)> positionUpdates = [];

  @override
  Future<List<PlaylistRow>> listPlaylists(String userId) async {
    calls.add('listPlaylists');
    listPlaylistsCalls.add(userId);
    return List.of(playlists);
  }

  @override
  Future<List<PlaylistTrackRow>> listPlaylistTracks(
    String userId,
    String playlistId,
  ) async {
    calls.add('listPlaylistTracks');
    listPlaylistTracksCalls.add((userId, playlistId));
    return List.of(tracks);
  }

  @override
  Future<void> insertPlaylist({
    required String id,
    required String userId,
    required String name,
    String? description,
  }) async {
    calls.add('insertPlaylist');
    insertedPlaylists.add((
      id: id,
      userId: userId,
      name: name,
      description: description,
    ));
  }

  @override
  Future<void> deletePlaylistRow(String userId, String playlistId) async {
    calls.add('deletePlaylistRow');
    deletedPlaylists.add((userId, playlistId));
  }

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

  @override
  Future<void> insertPlaylistTrack(
    String playlistId,
    String trackId,
    int position,
  ) async {
    calls.add('insertPlaylistTrack');
    insertedTrackCalls.add((
      playlistId: playlistId,
      trackId: trackId,
      position: position,
    ));
  }

  @override
  Future<void> deletePlaylistTrack(String playlistId, String trackId) async {
    calls.add('deletePlaylistTrack');
    deletedTrackCalls.add((playlistId, trackId));
    final after = tracksAfterDelete;
    if (after != null) tracks = List.of(after);
  }

  @override
  Future<void> updatePlaylistTrackPosition(
    String playlistId,
    String trackId,
    int position,
  ) async {
    calls.add('updatePlaylistTrackPosition');
    positionUpdates.add((playlistId, trackId, position));
  }
}

class FakePlaylistStorageGateway implements StorageGateway {
  final Map<String, Map<String, String>> signedUrls = {};
  bool failSignedUrls = false;
  int signedBatchCalls = 0;
  final List<(String, List<String>)> signedBatchRequests = [];

  @override
  Future<void> upload({
    required String bucket,
    required String path,
    required Uint8List bytes,
    required String contentType,
  }) async {}

  @override
  Future<String?> createSignedUrl(
    String bucket,
    String path, {
    int expiresIn = 3600,
  }) async {
    if (failSignedUrls) throw Exception('sign failed');
    return signedUrls[bucket]?[path];
  }

  @override
  Future<Map<String, String?>> createSignedUrls(
    String bucket,
    List<String> paths, {
    int expiresIn = 3600,
  }) async {
    signedBatchCalls++;
    signedBatchRequests.add((bucket, List.of(paths)));
    if (failSignedUrls) throw Exception('sign failed');
    final urls = signedUrls[bucket] ?? const <String, String>{};
    return {
      for (final path in paths)
        if (urls.containsKey(path)) path: urls[path],
    };
  }

  @override
  Future<void> remove(String bucket, List<String> paths) async {}
}

late FakePlaylistRemoteDataSource remote;
late FakePlaylistStorageGateway storage;
late String? userId;
late int nextId;
late int idGeneratorCalls;
late PlaylistRepository repo;

SupabasePlaylistRepository buildRepo({String Function()? idGenerator}) {
  return SupabasePlaylistRepository(
    remote: remote,
    storage: storage,
    currentUserId: () => userId,
    idGenerator:
        idGenerator ??
        () {
          idGeneratorCalls++;
          return 'playlist-${++nextId}';
        },
  );
}

PlaylistTrackRow rowTrack({
  required int position,
  required String id,
  String? cover,
  String? artist = 'Artist',
  String? album,
  int? durationMs = 1234,
}) {
  return PlaylistTrackRow(
    position: position,
    track: TrackRow(
      id: id,
      userId: 'u1',
      title: 'Track $id',
      artist: artist,
      album: album,
      durationMs: durationMs,
      audioPath: 'u1/$id.mp3',
      coverPath: cover,
    ),
  );
}

void main() {
  setUp(() {
    remote = FakePlaylistRemoteDataSource();
    storage = FakePlaylistStorageGateway();
    userId = 'u1';
    nextId = 0;
    idGeneratorCalls = 0;
    repo = buildRepo();
  });

  group('SupabasePlaylistRepository', () {
    test('unsigned repo throws Not signed in', () async {
      userId = null;
      await expectLater(
        repo.getPlaylists(),
        throwsA(isA<ValidationException>()),
      );
    });

    test(
      'unsigned repo rejects every operation without touching remote or storage',
      () async {
        userId = null;
        final operations = <Future<Object?> Function()>[
          () => repo.getPlaylists(),
          () => repo.getPlaylistTracks('p1'),
          () => repo.createPlaylist('Mix', null),
          () => repo.updatePlaylist('p1', 'Mix', null),
          () => repo.deletePlaylist('p1'),
          () => repo.addTrack('p1', 'a'),
          () => repo.removeTrack('p1', 'a'),
          () => repo.reorderTracks('p1', ['a']),
        ];
        for (final operation in operations) {
          await expectLater(
            operation(),
            throwsA(
              isA<ValidationException>().having(
                (e) => e.message,
                'message',
                'Not signed in',
              ),
            ),
          );
        }
        expect(remote.calls, isEmpty);
        expect(storage.signedBatchCalls, 0);
        expect(idGeneratorCalls, 0);
      },
    );

    test('getPlaylists maps rows with track count and ownership', () async {
      remote.playlists = [
        PlaylistRow.fromMap({
          'id': 'p1',
          'user_id': 'u1',
          'name': 'Mix',
          'description': null,
          'track_count': 3,
        }),
      ];
      final list = await repo.getPlaylists();
      expect(list.single.title, 'Mix');
      expect(list.single.trackCount, 3);
      expect(list.single.isOwner, isTrue);
      expect(list.single.playlistId, 'p1');
      expect(list.single.description, isNull);
      expect(list.single.thumbnailUrl, isNull);
      expect(remote.listPlaylistsCalls, ['u1']);
    });

    test('getPlaylists maps description and nested count rows', () async {
      remote.playlists = [
        PlaylistRow.fromMap({
          'id': 'p1',
          'user_id': 'u1',
          'name': 'Road Trip',
          'description': 'Driving songs',
          'playlist_tracks': [
            {'count': 2},
          ],
        }),
        PlaylistRow.fromMap({
          'id': 'p2',
          'user_id': 'u1',
          'name': 'Empty',
          'playlist_tracks': [
            {'count': 0},
          ],
        }),
      ];
      final list = await repo.getPlaylists();
      expect(list.map((p) => p.playlistId), ['p1', 'p2']);
      expect(list.map((p) => p.description), ['Driving songs', null]);
      expect(list.map((p) => p.trackCount), [2, 0]);
      expect(list.every((p) => p.isOwner), isTrue);
    });

    test(
      'getPlaylistTracks sorts by position, signs covers in batch, keeps missing cover null',
      () async {
        remote.tracks = [
          rowTrack(position: 1, id: 'b', cover: 'u/b.jpg'),
          rowTrack(position: 0, id: 'a'),
        ];
        storage.signedUrls['covers'] = {'u/b.jpg': 'https://b'};
        final tracks = await repo.getPlaylistTracks('p1');
        expect(tracks.map((t) => t.videoId), ['a', 'b']);
        expect(tracks.map((t) => t.thumbnailUrl), [null, 'https://b']);
        expect(remote.listPlaylistTracksCalls, [('u1', 'p1')]);
        expect(storage.signedBatchCalls, 1);
        expect(storage.signedBatchRequests.single.$1, 'covers');
        expect(storage.signedBatchRequests.single.$2, ['u/b.jpg']);
      },
    );

    test(
      'getPlaylistTracks maps track fields and survives cover signing failure',
      () async {
        remote.tracks = [
          rowTrack(
            position: 0,
            id: 'a',
            cover: 'u/a.jpg',
            artist: null,
            album: 'Album',
            durationMs: null,
          ),
          rowTrack(position: 1, id: 'b', cover: 'u/b.jpg', durationMs: -5),
        ];
        storage.failSignedUrls = true;
        final tracks = await repo.getPlaylistTracks('p1');
        expect(tracks.map((t) => t.videoId), ['a', 'b']);
        expect(tracks.first.artist, '');
        expect(tracks.first.album, 'Album');
        expect(tracks.first.durationMs, 0);
        expect(tracks.last.durationMs, 0);
        expect(tracks.first.audioPath, 'u1/a.mp3');
        expect(tracks.first.coverPath, 'u/a.jpg');
        expect(tracks.first.isLiked, isFalse);
        expect(tracks.map((t) => t.thumbnailUrl), [null, null]);
        expect(storage.signedBatchCalls, 1);
      },
    );

    test(
      'getPlaylistTracks returns empty without signing when playlist is empty',
      () async {
        final tracks = await repo.getPlaylistTracks('p1');
        expect(tracks, isEmpty);
        expect(storage.signedBatchCalls, 0);
      },
    );

    test(
      'createPlaylist trims title, rejects blank, normalizes blank description to null',
      () async {
        await expectLater(
          repo.createPlaylist('  ', null),
          throwsA(
            predicate(
              (e) => e.toString().contains('Playlist name is required'),
            ),
          ),
        );
        expect(remote.insertedPlaylists, isEmpty);
        expect(idGeneratorCalls, 0);
        final p = await repo.createPlaylist('  Road Trip ', '   ');
        expect(p.title, 'Road Trip');
        expect(remote.insertedPlaylists.single.description, isNull);
        expect(p.playlistId, 'playlist-1');
        expect(p.description, isNull);
        expect(p.trackCount, 0);
        expect(p.isOwner, isTrue);
        expect(p.thumbnailUrl, isNull);
        expect(remote.insertedPlaylists.single.id, 'playlist-1');
        expect(remote.insertedPlaylists.single.userId, 'u1');
        expect(remote.insertedPlaylists.single.name, 'Road Trip');
        expect(idGeneratorCalls, 1);
      },
    );

    test('createPlaylist trims nonblank description and returns generated id', () async {
      final p = await repo.createPlaylist('  Chill ', '  Late night  ');
      expect(p.playlistId, 'playlist-1');
      expect(p.title, 'Chill');
      expect(p.description, 'Late night');
      expect(remote.insertedPlaylists.single.description, 'Late night');
    });

    test(
      'addTrack is no-op when already present, else appends max position + 1',
      () async {
        remote.tracks = [
          rowTrack(position: 0, id: 'a'),
          rowTrack(position: 4, id: 'b'),
        ];
        await repo.addTrack('p1', 'a');
        expect(remote.insertedTrackCalls, isEmpty);
        await repo.addTrack('p1', 'c');
        expect(remote.insertedTrackCalls.single, (
          playlistId: 'p1',
          trackId: 'c',
          position: 5,
        ));
      },
    );

    test('addTrack starts at position 0 for an empty playlist', () async {
      await repo.addTrack('p1', 'a');
      expect(remote.insertedTrackCalls.single, (
        playlistId: 'p1',
        trackId: 'a',
        position: 0,
      ));
      expect(remote.listPlaylistTracksCalls, [('u1', 'p1')]);
    });

    test('removeTrack deletes then densifies remaining positions 0..n-1', () async {
      remote.tracksAfterDelete = [
        rowTrack(position: 1, id: 'b'),
        rowTrack(position: 3, id: 'c'),
      ];
      await repo.removeTrack('p1', 'a');
      expect(remote.deletedTrackCalls, [('p1', 'a')]);
      expect(remote.positionUpdates, [('p1', 'b', 0), ('p1', 'c', 1)]);
    });

    test('removeTrack sorts unsorted remaining rows before densifying', () async {
      remote.tracksAfterDelete = [
        rowTrack(position: 5, id: 'c'),
        rowTrack(position: 2, id: 'b'),
      ];
      await repo.removeTrack('p1', 'a');
      expect(remote.deletedTrackCalls, [('p1', 'a')]);
      expect(remote.positionUpdates, [('p1', 'b', 0), ('p1', 'c', 1)]);
      expect(remote.listPlaylistTracksCalls, [('u1', 'p1')]);
    });

    test('removeTrack makes no position updates when playlist becomes empty', () async {
      remote.tracksAfterDelete = [];
      await repo.removeTrack('p1', 'a');
      expect(remote.deletedTrackCalls, [('p1', 'a')]);
      expect(remote.positionUpdates, isEmpty);
    });

    test('reorderTracks rejects non-permutation before any write', () async {
      remote.tracks = [
        rowTrack(position: 0, id: 'a'),
        rowTrack(position: 1, id: 'b'),
      ];
      await expectLater(
        repo.reorderTracks('p1', ['a']),
        throwsA(
          predicate(
            (e) =>
                e.toString().contains('Track order does not match playlist tracks'),
          ),
        ),
      );
      await expectLater(
        repo.reorderTracks('p1', ['a', 'a']),
        throwsA(isA<ValidationException>()),
      );
      await expectLater(
        repo.reorderTracks('p1', ['a', 'x']),
        throwsA(isA<ValidationException>()),
      );
      expect(remote.positionUpdates, isEmpty);
    });

    test('reorderTracks writes ordered ids as positions 0..n-1', () async {
      remote.tracks = [
        rowTrack(position: 0, id: 'a'),
        rowTrack(position: 1, id: 'b'),
      ];
      await repo.reorderTracks('p1', ['b', 'a']);
      expect(remote.positionUpdates, [('p1', 'b', 0), ('p1', 'a', 1)]);
    });

    test('deletePlaylist filters by userId and id', () async {
      await repo.deletePlaylist('p1');
      expect(remote.deletedPlaylists, [('u1', 'p1')]);
    });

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
  });
}
