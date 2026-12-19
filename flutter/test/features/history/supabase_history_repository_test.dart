import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/core/supabase/gateways.dart';
import 'package:sonara/core/supabase/rows.dart';
import 'package:sonara/features/history/data/supabase_history_repository.dart';
import 'package:sonara/features/history/domain/history_entry.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/domain/track_repository.dart';
import 'package:sonara/features/upload/domain/upload_track_input.dart';

class FakeHistoryRemoteDataSource implements HistoryRemoteDataSource {
  final List<(String, String)> insertCalls = [];
  final List<(String, int)> listCalls = [];
  List<HistoryRow> rows = [];
  bool failInsert = false;
  int? lastLimit;
  String? lastUserId;

  @override
  Future<void> insertPlayHistory(String userId, String trackId) async {
    insertCalls.add((userId, trackId));
    if (failInsert) throw Exception('insert failed');
  }

  @override
  Future<List<HistoryRow>> listPlayHistory(String userId, int limit) async {
    listCalls.add((userId, limit));
    lastUserId = userId;
    lastLimit = limit;
    return List.of(rows);
  }
}

class FakeTrackRepository implements TrackRepository {
  List<Track> tracks = [];
  int getTracksCalls = 0;

  @override
  Future<List<Track>> getTracks() async {
    getTracksCalls++;
    return List.of(tracks);
  }

  @override
  Future<List<Track>> searchTracks(String query) async =>
      throw UnimplementedError();

  @override
  Future<Track> uploadTrack(UploadTrackInput input) async =>
      throw UnimplementedError();

  @override
  Future<void> deleteTrack(Track track) async => throw UnimplementedError();

  @override
  Future<String> getSignedAudioUrl(Track track) async =>
      throw UnimplementedError();

  @override
  Future<Map<String, String>> getSignedAudioUrls(List<Track> tracks) async =>
      throw UnimplementedError();

  @override
  Future<List<Track>> getLikedTracks() async => throw UnimplementedError();

  @override
  Future<void> setLiked(String trackId, bool liked) async =>
      throw UnimplementedError();
}

late FakeHistoryRemoteDataSource remote;
late FakeTrackRepository trackRepo;
late String? userId;
late SupabaseHistoryRepository repo;

Track track(String id) => Track(videoId: id, title: 'Track $id');

void main() {
  setUp(() {
    remote = FakeHistoryRemoteDataSource();
    trackRepo = FakeTrackRepository();
    userId = 'u1';
    repo = SupabaseHistoryRepository(
      remote: remote,
      trackRepository: trackRepo,
      currentUserId: () => userId,
    );
  });

  group('SupabaseHistoryRepository', () {
    test('recordPlay inserts userId and trackId when signed in', () async {
      await repo.recordPlay('a');
      expect(remote.insertCalls, [('u1', 'a')]);
    });

    test(
      'recordPlay no-ops silently when signed out or remote fails',
      () async {
        userId = null;
        await repo.recordPlay('a');
        expect(remote.insertCalls, isEmpty);

        userId = 'u1';
        remote.failInsert = true;
        await repo.recordPlay('a');
        expect(remote.insertCalls, [('u1', 'a')]);
      },
    );

    test('getRecent unsigned throws Not signed in', () async {
      userId = null;
      await expectLater(
        repo.getRecent(),
        throwsA(
          isA<ValidationException>().having(
            (e) => e.message,
            'message',
            'Not signed in',
          ),
        ),
      );
      expect(remote.listCalls, isEmpty);
      expect(trackRepo.getTracksCalls, 0);
    });

    test('getRecent coerces limit into 1..100', () async {
      await repo.getRecent(limit: 0);
      expect(remote.lastLimit, 1);
      expect(remote.listCalls.last, ('u1', 1));

      await repo.getRecent(limit: 500);
      expect(remote.lastLimit, 100);
      expect(remote.listCalls.last, ('u1', 100));

      await repo.getRecent();
      expect(remote.lastLimit, 100);

      await repo.getRecent(limit: 7);
      expect(remote.lastLimit, 7);
    });

    test('getRecent preserves remote order, skips deleted tracks, keeps timestamp string', () async {
      remote.rows = [
        HistoryRow(trackId: 'gone', playedAt: 't3'),
        HistoryRow(trackId: 'a', playedAt: 't2'),
        HistoryRow(trackId: 'b', playedAt: 't1'),
      ];
      trackRepo.tracks = [track('a'), track('b')];
      final List<HistoryEntry> entries = await repo.getRecent();
      expect(entries.map((e) => e.track.videoId), ['a', 'b']);
      expect(entries.map((e) => e.playedAt), ['t2', 't1']);
      expect(entries.map((e) => e.track.title), ['Track a', 'Track b']);
      expect(remote.listCalls, [('u1', 100)]);
      expect(trackRepo.getTracksCalls, 1);
    });

    test('getRecent returns empty when remote is empty', () async {
      final entries = await repo.getRecent();
      expect(entries, isEmpty);
      expect(trackRepo.getTracksCalls, 1);
    });
  });
}
