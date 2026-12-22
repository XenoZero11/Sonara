import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/core/supabase/gateways.dart';
import 'package:sonara/core/supabase/rows.dart';
import 'package:sonara/features/library/data/supabase_track_repository.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/upload/domain/upload_track_input.dart';

class FakeTrackRemoteDataSource implements TrackRemoteDataSource {
  final List<String> calls = [];
  List<TrackRow> tracks = [];
  List<String> likedIds = [];
  final List<String> searchPatterns = [];
  TrackRow? inserted;
  final List<TrackRow> insertedRows = [];
  bool failInsert = false;
  final List<(String, String)> deletedRows = [];
  final List<(String, String, String)> likedOps = [];

  @override
  Future<List<TrackRow>> listTracks() async {
    calls.add('listTracks');
    return List.of(tracks);
  }

  @override
  Future<List<TrackRow>> searchTracks(String pattern) async {
    calls.add('searchTracks');
    searchPatterns.add(pattern);
    return List.of(tracks);
  }

  @override
  Future<List<String>> listLikedSongIds(String userId) async {
    calls.add('listLikedSongIds');
    return List.of(likedIds);
  }

  @override
  Future<void> insertTrack(TrackRow row) async {
    calls.add('insertTrack');
    if (failInsert) throw Exception('insert failed');
    inserted = row;
    insertedRows.add(row);
  }

  @override
  Future<void> deleteTrackRow(String userId, String trackId) async {
    calls.add('deleteTrackRow');
    deletedRows.add((userId, trackId));
  }

  @override
  Future<void> insertLikedSong(String userId, String trackId) async {
    calls.add('insertLikedSong');
    likedOps.add(('insert', userId, trackId));
  }

  @override
  Future<void> deleteLikedSong(String userId, String trackId) async {
    calls.add('deleteLikedSong');
    likedOps.add(('delete', userId, trackId));
  }
}

class FakeStorageGateway implements StorageGateway {
  List<String> uploadOrder = [];
  final Map<String, Map<String, String>> signedUrls = {};
  bool failSignedUrls = false;
  int signedBatchCalls = 0;
  String? failUploadBucket;
  final Set<String> batchOmittedPaths = {};
  final Set<String> failSignedUrlPaths = {};
  List<(String, List<String>)> removed = [];
  List<(String, List<String>)> removalAttempts = [];
  bool failRemove = false;

  @override
  Future<void> upload({
    required String bucket,
    required String path,
    required Uint8List bytes,
    required String contentType,
  }) async {
    uploadOrder.add('$bucket:$path:$contentType');
    if (failUploadBucket == bucket) {
      throw Exception('upload failed for $bucket');
    }
  }

  @override
  Future<String?> createSignedUrl(
    String bucket,
    String path, {
    int expiresIn = 3600,
  }) async {
    if (failSignedUrls) throw Exception('sign failed');
    if (failSignedUrlPaths.contains(path)) {
      throw Exception('per-track sign failed for $path');
    }
    return signedUrls[bucket]?[path];
  }

  @override
  Future<Map<String, String?>> createSignedUrls(
    String bucket,
    List<String> paths, {
    int expiresIn = 3600,
  }) async {
    signedBatchCalls++;
    if (failSignedUrls) throw Exception('sign failed');
    final urls = signedUrls[bucket] ?? const <String, String>{};
    return {
      for (final path in paths)
        if (!batchOmittedPaths.contains(path) &&
            !failSignedUrlPaths.contains(path) &&
            urls.containsKey(path))
          path: urls[path],
    };
  }

  @override
  Future<void> remove(String bucket, List<String> paths) async {
    removalAttempts.add((bucket, List.of(paths)));
    if (failRemove) throw Exception('remove failed');
    removed.add((bucket, List.of(paths)));
  }
}

late FakeTrackRemoteDataSource remote;
late FakeStorageGateway storage;
late String? userId;
late int nextId;
late SupabaseTrackRepository repo;

SupabaseTrackRepository buildRepo({String Function()? idGenerator}) {
  return SupabaseTrackRepository(
    remote: remote,
    storage: storage,
    currentUserId: () => userId,
    idGenerator: idGenerator ?? () => 'track-${++nextId}',
  );
}

TrackRow row({
  String id = 't',
  String userId = 'user-1',
  String? cover,
  String? audio,
  String? artist,
  String? album,
  int? durationMs,
}) {
  return TrackRow(
    id: id,
    userId: userId,
    title: 'Title $id',
    artist: artist,
    album: album,
    durationMs: durationMs,
    audioPath: audio,
    coverPath: cover,
  );
}

UploadTrackInput input({
  String title = 'Song',
  String? artist,
  String? album,
  String? coverExtension,
  int durationMs = 1000,
  Uint8List? audioBytes,
  Uint8List? coverBytes,
}) {
  return UploadTrackInput(
    title: title,
    artist: artist,
    album: album,
    coverExtension: coverExtension,
    durationMs: durationMs,
    audioBytes: audioBytes ?? Uint8List.fromList([1]),
    coverBytes: coverBytes,
  );
}

Track trackWithPath(String id) =>
    Track(videoId: id, title: 'Track $id', audioPath: 'u/$id.mp3');

void main() {
  setUp(() {
    remote = FakeTrackRemoteDataSource();
    storage = FakeStorageGateway();
    userId = 'user-1';
    nextId = 0;
    repo = buildRepo();
  });

  group('rows', () {
    test(
      'TrackRow.fromMap reads snake_case columns and toInsertMap writes them',
      () {
        final trackRow = TrackRow.fromMap({
          'id': 't1',
          'user_id': 'u1',
          'title': 'Song',
          'artist': null,
          'album': null,
          'duration_ms': 123000,
          'audio_path': 'u1/t1.mp3',
          'cover_path': null,
          'created_at': '2026-12-18T00:00:00Z',
        });
        expect(trackRow.id, 't1');
        expect(trackRow.userId, 'u1');
        expect(trackRow.title, 'Song');
        expect(trackRow.artist, isNull);
        expect(trackRow.album, isNull);
        expect(trackRow.durationMs, 123000);
        expect(trackRow.audioPath, 'u1/t1.mp3');
        expect(trackRow.coverPath, isNull);

        final insert = TrackRow(
          id: 't2',
          userId: 'u1',
          title: 'New',
          artist: 'Artist',
          album: 'Album',
          durationMs: 1000,
          audioPath: 'u1/t2.mp3',
          coverPath: 'u1/t2.jpg',
        ).toInsertMap();
        expect(insert, {
          'id': 't2',
          'user_id': 'u1',
          'title': 'New',
          'artist': 'Artist',
          'album': 'Album',
          'duration_ms': 1000,
          'audio_path': 'u1/t2.mp3',
          'cover_path': 'u1/t2.jpg',
        });
      },
    );

    test(
      'PlaylistRow.fromMap handles list, map, direct count, and missing count',
      () {
        final fromList = PlaylistRow.fromMap({
          'id': 'p1',
          'user_id': 'u1',
          'name': 'Mix',
          'description': null,
          'playlist_tracks': [
            {'count': 2},
          ],
        });
        expect(fromList.id, 'p1');
        expect(fromList.userId, 'u1');
        expect(fromList.name, 'Mix');
        expect(fromList.description, isNull);
        expect(fromList.trackCount, 2);

        final fromMap = PlaylistRow.fromMap({
          'id': 'p2',
          'user_id': 'u1',
          'name': 'Map count',
          'description': 'desc',
          'playlist_tracks': {'count': 3},
        });
        expect(fromMap.description, 'desc');
        expect(fromMap.trackCount, 3);

        final direct = PlaylistRow.fromMap({
          'id': 'p3',
          'user_id': 'u1',
          'name': 'Direct',
          'track_count': 4,
        });
        expect(direct.trackCount, 4);

        final absent = PlaylistRow.fromMap({
          'id': 'p4',
          'user_id': 'u1',
          'name': 'Absent',
        });
        expect(absent.trackCount, 0);
      },
    );

    test('PlaylistTrackRow.fromMap reads position and nested track', () {
      final playlistTrack = PlaylistTrackRow.fromMap({
        'position': 3,
        'track': {
          'id': 't1',
          'user_id': 'u1',
          'title': 'Song',
          'artist': 'Artist',
          'album': 'Album',
          'duration_ms': 42000,
          'audio_path': 'u1/t1.mp3',
          'cover_path': 'u1/t1.jpg',
        },
      });
      expect(playlistTrack.position, 3);
      expect(playlistTrack.trackId, 't1');
      expect(playlistTrack.track.title, 'Song');
      expect(playlistTrack.track.artist, 'Artist');
      expect(playlistTrack.track.audioPath, 'u1/t1.mp3');
      expect(playlistTrack.track.coverPath, 'u1/t1.jpg');
    });

    test('HistoryRow.fromMap reads track_id and played_at', () {
      final history = HistoryRow.fromMap({
        'track_id': 't1',
        'played_at': '2026-12-18T00:00:00Z',
      });
      expect(history.trackId, 't1');
      expect(history.playedAt, '2026-12-18T00:00:00Z');
      const direct = HistoryRow(trackId: 't2', playedAt: 'now');
      expect(direct.trackId, 't2');
    });
  });

  group('SupabaseTrackRepository', () {
    test('unsigned repo throws ValidationException(Not signed in) without touching remote', () async {
      userId = null;
      await expectLater(
        repo.getTracks(),
        throwsA(
          isA<ValidationException>().having(
            (e) => e.message,
            'message',
            'Not signed in',
          ),
        ),
      );
      expect(remote.calls, isEmpty);
    });

    test('unsigned repo rejects every operation without touching remote or storage', () async {
      userId = null;
      const track = Track(videoId: 't', title: 'T', audioPath: 'u/t.mp3');
      final operations = <Future<Object?> Function()>[
        () => repo.getTracks(),
        () => repo.searchTracks('query'),
        () => repo.uploadTrack(input()),
        () => repo.deleteTrack(track),
        () => repo.getSignedAudioUrl(track),
        () => repo.getSignedAudioUrls([track]),
        () => repo.getLikedTracks(),
        () => repo.setLiked('t', true),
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
      expect(storage.uploadOrder, isEmpty);
      expect(storage.removalAttempts, isEmpty);
      expect(storage.signedBatchCalls, 0);
    });

    test(
      'getTracks maps rows with liked set and batch-signed covers',
      () async {
        remote.tracks = [row(id: 'a', cover: 'u/a.jpg'), row(id: 'b')];
        remote.likedIds = ['b'];
        storage.signedUrls['covers'] = {'u/a.jpg': 'https://cover-a'};
        final tracks = await repo.getTracks();
        expect(tracks.map((t) => t.thumbnailUrl), ['https://cover-a', null]);
        expect(tracks.map((t) => t.isLiked), [false, true]);
        expect(tracks.first.artist, '');
        expect(tracks.first.durationMs, 0);
        expect(storage.signedBatchCalls, 1);
      },
    );

    test(
      'getTracks returns empty without signing covers when there are no rows',
      () async {
        final tracks = await repo.getTracks();
        expect(tracks, isEmpty);
        expect(storage.signedBatchCalls, 0);
      },
    );

    test(
      'getTracks still succeeds with null covers when signing throws',
      () async {
        remote.tracks = [row(id: 'a', cover: 'u/a.jpg')];
        storage.failSignedUrls = true;
        final tracks = await repo.getTracks();
        expect(tracks.single.thumbnailUrl, isNull);
        expect(storage.signedBatchCalls, 1);
      },
    );

    test('searchTracks trims, returns [] without remote for blank, escapes wildcard', () async {
      expect(await repo.searchTracks('   '), isEmpty);
      expect(remote.searchPatterns, isEmpty);
      await repo.searchTracks(r' 50%_off\x ');
      expect(remote.searchPatterns.single, r'%50\%\_off\\x%');
    });

    test(
      'getTracks includes songs from other users and maps ownerId',
      () async {
        remote.tracks = [
          row(id: 'a', userId: 'user-1'),
          row(id: 'b', userId: 'user-2'),
        ];
        final tracks = await repo.getTracks();
        expect(tracks.map((t) => t.videoId), ['a', 'b']);
        expect(tracks.map((t) => t.ownerId), ['user-1', 'user-2']);
      },
    );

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

    test('searchTracks maps rows with liked set and signed covers', () async {
      remote.tracks = [row(id: 'a', cover: 'u/a.jpg'), row(id: 'b')];
      remote.likedIds = ['a'];
      storage.signedUrls['covers'] = {'u/a.jpg': 'https://cover-a'};
      final tracks = await repo.searchTracks('song');
      expect(remote.searchPatterns.single, '%song%');
      expect(tracks.map((t) => t.thumbnailUrl), ['https://cover-a', null]);
      expect(tracks.map((t) => t.isLiked), [true, false]);
      expect(storage.signedBatchCalls, 1);
    });

    test('upload validates title, empty audio, and 50 MB + 1 byte', () async {
      await expectLater(
        repo.uploadTrack(input(title: '  ')),
        throwsA(predicate((e) => e.toString().contains('Title is required'))),
      );
      await expectLater(
        repo.uploadTrack(input(audioBytes: Uint8List(0))),
        throwsA(predicate((e) => e.toString().contains('Audio file is empty'))),
      );
      await expectLater(
        repo.uploadTrack(input(audioBytes: Uint8List(50 * 1024 * 1024 + 1))),
        throwsA(
          predicate(
            (e) => e.toString().contains('Audio file exceeds the 50 MB limit'),
          ),
        ),
      );
      expect(storage.uploadOrder, isEmpty);
      expect(remote.inserted, isNull);
    });

    test(
      'upload accepts exactly 50 MB and uploads audio, cover, then inserts row',
      () async {
        storage.uploadOrder = [];
        final track = await repo.uploadTrack(
          input(
            audioBytes: Uint8List(50 * 1024 * 1024),
            coverBytes: Uint8List.fromList([1]),
            coverExtension: '.PNG',
          ),
        );
        expect(storage.uploadOrder, [
          'audio:user-1/track-1.mp3:audio/mpeg',
          'covers:user-1/track-1.png:image/png',
        ]);
        expect(
          remote.inserted!.toInsertMap(),
          containsPair('cover_path', 'user-1/track-1.png'),
        );
        expect(track.videoId, 'track-1');
        expect(track.isLiked, isFalse);
        expect(track.thumbnailUrl, isNull);
        expect(track.ownerId, 'user-1');
      },
    );

    test('cover extension defaults jpg and maps jpeg/jpg/webp', () async {
      final expected = {
        'jpg': (ext: 'jpg', contentType: 'image/jpeg'),
        'jpeg': (ext: 'jpg', contentType: 'image/jpeg'),
        'WEBP': (ext: 'webp', contentType: 'image/webp'),
        'gif': (ext: 'jpg', contentType: 'image/jpeg'),
      };
      for (final entry in expected.entries) {
        nextId = 0;
        storage.uploadOrder = [];
        remote.inserted = null;
        final track = await repo.uploadTrack(
          input(coverBytes: Uint8List.fromList([1]), coverExtension: entry.key),
        );
        expect(storage.uploadOrder, [
          'audio:user-1/track-1.mp3:audio/mpeg',
          'covers:user-1/track-1.${entry.value.ext}:${entry.value.contentType}',
        ]);
        expect(track.coverPath, 'user-1/track-1.${entry.value.ext}');
        expect(remote.inserted!.coverPath, 'user-1/track-1.${entry.value.ext}');
      }

      nextId = 0;
      storage.uploadOrder = [];
      await repo.uploadTrack(input(coverBytes: Uint8List.fromList([1])));
      expect(storage.uploadOrder.last, 'covers:user-1/track-1.jpg:image/jpeg');
    });

    test('upload duration is clamped 0..Int.MAX_VALUE', () async {
      final low = await repo.uploadTrack(input(durationMs: -1));
      final high = await repo.uploadTrack(input(durationMs: 2147483648));
      expect(remote.insertedRows.last.durationMs, 2147483647);
      expect(low.durationMs, 0);
      expect(high.durationMs, 2147483647);
    });

    test(
      'cover upload failure compensates by deleting audio and rethrows',
      () async {
        storage.failUploadBucket = 'covers';
        await expectLater(
          repo.uploadTrack(input(coverBytes: Uint8List.fromList([1]))),
          throwsA(isA<Exception>()),
        );
        expect(storage.removed.map((r) => r.$1), ['audio']);
        expect(storage.removed.single.$2, ['user-1/track-1.mp3']);
        expect(remote.inserted, isNull);
      },
    );

    test('row insert failure deletes cover then audio; cleanup failure does not mask original', () async {
      remote.failInsert = true;
      storage.failRemove = true;
      await expectLater(
        repo.uploadTrack(input(coverBytes: Uint8List.fromList([1]))),
        throwsA(
          predicate(
            (e) => e is Exception && e.toString().contains('insert failed'),
          ),
        ),
      );
      expect(storage.removalAttempts.map((r) => r.$1), ['covers', 'audio']);
      expect(storage.removalAttempts[0].$2, ['user-1/track-1.jpg']);
      expect(storage.removalAttempts[1].$2, ['user-1/track-1.mp3']);
    });

    test('row insert failure without cover deletes only audio', () async {
      remote.failInsert = true;
      await expectLater(repo.uploadTrack(input()), throwsA(isA<Exception>()));
      expect(storage.removalAttempts.map((r) => r.$1), ['audio']);
      expect(storage.removalAttempts.single.$2, ['user-1/track-1.mp3']);
    });

    test(
      'deleteTrack removes audio, then cover, then row and skips blank cover',
      () async {
        await repo.deleteTrack(
          Track(
            videoId: 't1',
            title: 'T',
            audioPath: 'u/t1.mp3',
            coverPath: 'u/t1.jpg',
          ),
        );
        expect(storage.removed.map((r) => r.$1), ['audio', 'covers']);
        expect(storage.removed[0].$2, ['u/t1.mp3']);
        expect(storage.removed[1].$2, ['u/t1.jpg']);
        expect(remote.deletedRows, [('user-1', 't1')]);

        storage.removed = [];
        remote.deletedRows.clear();
        await repo.deleteTrack(
          Track(
            videoId: 't2',
            title: 'T',
            audioPath: 'u/t2.mp3',
            coverPath: '   ',
          ),
        );
        expect(storage.removed.map((r) => r.$1), ['audio']);
        expect(storage.removed.single.$2, ['u/t2.mp3']);
        expect(remote.deletedRows, [('user-1', 't2')]);
      },
    );

    test(
      'deleteTrack rejects tracks owned by another user before storage',
      () async {
        await expectLater(
          repo.deleteTrack(
            Track(
              videoId: 't1',
              title: 'T',
              audioPath: 'u/t1.mp3',
              ownerId: 'someone-else',
            ),
          ),
          throwsA(isA<ValidationException>()),
        );
        expect(storage.removalAttempts, isEmpty);
        expect(remote.deletedRows, isEmpty);
      },
    );

    test('deleteTrack storage failure stops before row is deleted', () async {
      storage.failRemove = true;
      await expectLater(
        repo.deleteTrack(
          Track(
            videoId: 't1',
            title: 'T',
            audioPath: 'u/t1.mp3',
            coverPath: 'u/t1.jpg',
          ),
        ),
        throwsA(isA<Exception>()),
      );
      expect(storage.removalAttempts.map((r) => r.$1), ['audio']);
      expect(remote.deletedRows, isEmpty);
    });

    test(
      'getSignedAudioUrl throws Track has no audio for blank path',
      () async {
        await expectLater(
          repo.getSignedAudioUrl(const Track(videoId: 't', title: 'T')),
          throwsA(
            predicate((e) => e.toString().contains('Track has no audio')),
          ),
        );
      },
    );

    test(
      'getSignedAudioUrl throws AppException when signing returns null',
      () async {
        await expectLater(
          repo.getSignedAudioUrl(trackWithPath('a')),
          throwsA(
            isA<AppException>().having(
              (e) => e.message,
              'message',
              'Track has no audio',
            ),
          ),
        );
      },
    );

    test('getSignedAudioUrl returns signed url for a valid track', () async {
      storage.signedUrls['audio'] = {'u/a.mp3': 'https://a'};
      expect(await repo.getSignedAudioUrl(trackWithPath('a')), 'https://a');
    });

    test(
      'getSignedAudioUrls batches and falls back per missing/failed track',
      () async {
        storage.signedUrls['audio'] = {
          'u/a.mp3': 'https://a',
          'u/b.mp3': 'https://b',
          'u/c.mp3': 'https://c',
        };
        storage.batchOmittedPaths.add('u/b.mp3');
        storage.failSignedUrlPaths.add('u/c.mp3');
        final urls = await repo.getSignedAudioUrls([
          trackWithPath('a'),
          trackWithPath('b'),
          trackWithPath('c'),
        ]);
        expect(urls, {'a': 'https://a', 'b': 'https://b'});
        expect(storage.signedBatchCalls, 1);
      },
    );

    test(
      'getSignedAudioUrls ignores tracks without audio and skips signing',
      () async {
        final urls = await repo.getSignedAudioUrls([
          const Track(videoId: 'x', title: 'X'),
          const Track(videoId: 'y', title: 'Y', audioPath: '   '),
        ]);
        expect(urls, isEmpty);
        expect(storage.signedBatchCalls, 0);
      },
    );

    test(
      'getLikedTracks preserves liked_at order and skips missing tracks',
      () async {
        remote.likedIds = ['c', 'gone', 'a'];
        remote.tracks = [row(id: 'a'), row(id: 'c')];
        final tracks = await repo.getLikedTracks();
        expect(tracks.map((t) => t.videoId), ['c', 'a']);
        expect(tracks.every((t) => t.isLiked), isTrue);
      },
    );

    test('getLikedTracks batch-signs covers of matched tracks', () async {
      remote.likedIds = ['c', 'a'];
      remote.tracks = [
        row(id: 'a', cover: 'u/a.jpg'),
        row(id: 'c', cover: 'u/c.jpg'),
      ];
      storage.signedUrls['covers'] = {
        'u/a.jpg': 'https://a',
        'u/c.jpg': 'https://c',
      };
      final tracks = await repo.getLikedTracks();
      expect(tracks.map((t) => t.thumbnailUrl), ['https://c', 'https://a']);
      expect(storage.signedBatchCalls, 1);
    });

    test('setLiked inserts when liked and deletes when unliked', () async {
      await repo.setLiked('t1', true);
      await repo.setLiked('t1', false);
      expect(remote.likedOps, [
        ('insert', 'user-1', 't1'),
        ('delete', 'user-1', 't1'),
      ]);
    });
  });
}
