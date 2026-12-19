import 'dart:async';

import 'package:sonara/features/history/domain/history_entry.dart';
import 'package:sonara/features/history/domain/history_repository.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/domain/track_repository.dart';
import 'package:sonara/features/player/domain/playback_engine.dart';
import 'package:sonara/features/player/domain/playback_models.dart';
import 'package:sonara/features/upload/domain/upload_track_input.dart';

class SetQueueCall {
  const SetQueueCall({required this.items, required this.initialIndex});

  final List<EngineQueueItem> items;
  final int initialIndex;
}

class FakePlaybackEngine implements PlaybackEngine {
  final _currentIndex = StreamController<int?>.broadcast(sync: true);
  final _playing = StreamController<bool>.broadcast(sync: true);
  final _position = StreamController<Duration>.broadcast(sync: true);
  final _duration = StreamController<Duration>.broadcast(sync: true);
  final _completed = StreamController<bool>.broadcast(sync: true);

  final List<SetQueueCall> setQueueCalls = [];
  final List<int> playIndexCalls = [];
  final List<Duration> seekCalls = [];
  final List<double> volumeCalls = [];
  final List<RepeatMode> loopModeCalls = [];
  int playCalls = 0;
  int pauseCalls = 0;
  int stopCalls = 0;
  int disposeCalls = 0;
  Object? setQueueError;
  Object? playIndexError;

  @override
  Stream<int?> get currentIndexStream => _currentIndex.stream;

  @override
  Stream<bool> get playingStream => _playing.stream;

  @override
  Stream<Duration> get positionStream => _position.stream;

  @override
  Stream<Duration> get durationStream => _duration.stream;

  @override
  Stream<bool> get completedStream => _completed.stream;

  void emitIndex(int? index) => _currentIndex.add(index);
  void emitPlaying(bool playing) => _playing.add(playing);
  void emitPosition(Duration position) => _position.add(position);
  void emitDuration(Duration duration) => _duration.add(duration);
  void emitCompleted(bool completed) => _completed.add(completed);

  @override
  Future<void> setQueue(
    List<EngineQueueItem> items, {
    required int initialIndex,
  }) async {
    setQueueCalls.add(
      SetQueueCall(
        items: List<EngineQueueItem>.unmodifiable(items),
        initialIndex: initialIndex,
      ),
    );
    final error = setQueueError;
    if (error != null) throw error;
  }

  @override
  Future<void> playIndex(int index) async {
    playIndexCalls.add(index);
    final error = playIndexError;
    if (error != null) throw error;
  }

  @override
  Future<void> play() async {
    playCalls++;
  }

  @override
  Future<void> pause() async {
    pauseCalls++;
  }

  @override
  Future<void> seek(Duration position) async {
    seekCalls.add(position);
  }

  @override
  Future<void> setVolume(double volume) async {
    volumeCalls.add(volume);
  }

  @override
  Future<void> setLoopMode(RepeatMode mode) async {
    loopModeCalls.add(mode);
  }

  @override
  Future<void> stop() async {
    stopCalls++;
  }

  @override
  Future<void> dispose() async {
    disposeCalls++;
    await _currentIndex.close();
    await _playing.close();
    await _position.close();
    await _duration.close();
    await _completed.close();
  }
}

class FakeTrackRepository implements TrackRepository {
  final Map<String, String> urls = {
    'a': 'https://a',
    'b': 'https://b',
    'c': 'https://c',
  };
  final List<List<Track>> signedAudioUrlsCalls = [];
  final List<Track> signedAudioUrlCalls = [];
  final List<(String, bool)> setLikedCalls = [];
  Completer<void>? blockNextUrls;
  Object? urlsError;
  bool failLike = false;

  @override
  Future<Map<String, String>> getSignedAudioUrls(List<Track> tracks) async {
    signedAudioUrlsCalls.add(List<Track>.unmodifiable(tracks));
    final gate = blockNextUrls;
    if (gate != null) {
      blockNextUrls = null;
      await gate.future;
    }
    final error = urlsError;
    if (error != null) throw error;
    return {
      for (final track in tracks)
        if (urls.containsKey(track.videoId))
          track.videoId: urls[track.videoId]!,
    };
  }

  @override
  Future<String> getSignedAudioUrl(Track track) async {
    signedAudioUrlCalls.add(track);
    final url = urls[track.videoId];
    if (url == null) throw Exception('No signed URL for ${track.videoId}');
    return url;
  }

  @override
  Future<void> setLiked(String trackId, bool liked) async {
    setLikedCalls.add((trackId, liked));
    if (failLike) throw Exception('like failed');
  }

  @override
  Future<List<Track>> getTracks() async => [];

  @override
  Future<List<Track>> searchTracks(String query) async => [];

  @override
  Future<Track> uploadTrack(UploadTrackInput input) async =>
      throw UnimplementedError();

  @override
  Future<void> deleteTrack(Track track) async {}

  @override
  Future<List<Track>> getLikedTracks() async => [];
}

class FakeHistoryRepository implements HistoryRepository {
  final List<String> recorded = [];

  @override
  Future<void> recordPlay(String trackId) async {
    recorded.add(trackId);
  }

  @override
  Future<List<HistoryEntry>> getRecent({int limit = 100}) async => [];
}
