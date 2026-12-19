import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/features/history/domain/history_entry.dart';
import 'package:sonara/features/history/domain/history_repository.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/domain/track_repository.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/player/domain/playback_engine.dart';
import 'package:sonara/features/player/domain/playback_models.dart';
import 'package:sonara/features/player/domain/player_controller.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';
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
  Future<void> setQueue(List<EngineQueueItem> items, {required int initialIndex}) async {
    setQueueCalls.add(
      SetQueueCall(items: List<EngineQueueItem>.unmodifiable(items), initialIndex: initialIndex),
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
        if (urls.containsKey(track.videoId)) track.videoId: urls[track.videoId]!,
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
  Future<Track> uploadTrack(UploadTrackInput input) async => throw UnimplementedError();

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

Track track(String id, {int durationMs = 100000, bool isLiked = false}) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: durationMs,
    thumbnailUrl: 'https://art/$id',
    isLiked: isLiked,
  );
}

/// Lets chained fire-and-forget engine calls (each awaiting a completed future)
/// finish before assertions.
Future<void> settle() async {
  for (var i = 0; i < 10; i++) {
    await Future<void>.delayed(Duration.zero);
  }
}

void main() {
  late FakePlaybackEngine engine;
  late FakeTrackRepository trackRepo;
  late FakeHistoryRepository history;
  late ProviderContainer container;
  late PlayerController controller;

  setUp(() {
    engine = FakePlaybackEngine();
    trackRepo = FakeTrackRepository();
    history = FakeHistoryRepository();
    container = ProviderContainer(
      overrides: [
        playbackEngineProvider.overrideWithValue(engine),
        trackRepositoryProvider.overrideWithValue(trackRepo),
        historyRepositoryProvider.overrideWithValue(history),
      ],
    );
    controller = container.read(playerControllerProvider.notifier);
  });

  tearDown(() async {
    container.dispose();
    await engine.dispose();
  });

  test('playTrack resolves queue URLs in batch, sets queue, plays, records history once', () async {
    final a = track('a');
    final b = track('b');

    await controller.playTrack(a, queue: [a, b], index: 0);

    expect(trackRepo.signedAudioUrlsCalls.single.map((t) => t.videoId), ['a', 'b']);
    final queueCall = engine.setQueueCalls.single;
    expect(queueCall.items.map((i) => i.url), ['https://a', 'https://b']);
    expect(queueCall.items.map((i) => i.trackId), ['a', 'b']);
    expect(queueCall.items.first.title, 'Track a');
    expect(queueCall.items.first.artist, 'Artist a');
    expect(queueCall.items.first.artUrl, 'https://art/a');
    expect(queueCall.initialIndex, 0);
    expect(engine.playCalls, 1);
    expect(engine.loopModeCalls.last, RepeatMode.none);
    expect(engine.volumeCalls.last, 1.0);
    expect(history.recorded, ['a']);

    final state = controller.state;
    expect(state.track!.videoId, 'a');
    expect(state.isPlaying, isTrue);
    expect(state.queue.map((t) => t.videoId), ['a', 'b']);
    expect(state.currentIndex, 0);
    expect(state.error, isNull);
  });

  test('playTrack empty queue uses [track] and invalid index picks track id', () async {
    await controller.playTrack(track('a'));
    expect(controller.state.queue.map((t) => t.videoId), ['a']);
    expect(controller.state.track!.videoId, 'a');
    expect(controller.state.currentIndex, 0);

    await controller.playTrack(track('b'), queue: [track('a'), track('b')], index: 99);
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.currentIndex, 1);
    expect(controller.state.queue.map((t) => t.videoId), ['a', 'b']);
    expect(engine.setQueueCalls.last.initialIndex, 1);
    expect(engine.setQueueCalls.last.items.map((i) => i.url), ['https://a', 'https://b']);
    expect(history.recorded, ['a', 'b']);
  });

  test('generation race: stale playTrack URL resolution does not override newer play', () async {
    final gate = Completer<void>();
    trackRepo.blockNextUrls = gate;

    final stale = controller.playTrack(track('a'));
    expect(trackRepo.signedAudioUrlsCalls, hasLength(1));

    await controller.playTrack(track('b'));
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.queue.map((t) => t.videoId), ['b']);
    expect(engine.setQueueCalls, hasLength(1));
    expect(engine.setQueueCalls.single.items.map((i) => i.url), ['https://b']);
    expect(engine.playCalls, 1);
    expect(history.recorded, ['b']);

    gate.complete();
    await stale;

    expect(trackRepo.signedAudioUrlsCalls, hasLength(2));
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.queue.map((t) => t.videoId), ['b']);
    expect(engine.setQueueCalls, hasLength(1));
    expect(engine.setQueueCalls.single.items.map((i) => i.url), ['https://b']);
    expect(engine.playCalls, 1);
    expect(history.recorded, ['b']);
  });

  test('partial URL failure filters queue and active failure sets Could not play this song.', () async {
    final a = track('a');
    final b = track('b');

    trackRepo.urls.remove('a');
    await controller.playTrack(a, queue: [a, b], index: 0);
    expect(controller.state.error, 'Could not play this song.');
    expect(controller.state.isPlaying, isFalse);
    expect(engine.setQueueCalls, isEmpty);
    expect(engine.playCalls, 0);
    expect(history.recorded, isEmpty);

    trackRepo.urls['a'] = 'https://a';
    trackRepo.urls.remove('b');
    await controller.playTrack(a, queue: [a, b], index: 0);
    expect(controller.state.error, isNull);
    expect(controller.state.queue.map((t) => t.videoId), ['a']);
    expect(controller.state.currentIndex, 0);
    expect(engine.setQueueCalls.single.items.map((i) => i.url), ['https://a']);
    expect(engine.setQueueCalls.single.initialIndex, 0);
    expect(engine.playCalls, 1);
    expect(history.recorded, ['a']);
  });

  test('partial URL failure before active adjusts filtered queue index', () async {
    final a = track('a');
    final b = track('b');
    trackRepo.urls.remove('a');

    await controller.playTrack(b, queue: [a, b], index: 1);

    expect(controller.state.error, isNull);
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.queue.map((t) => t.videoId), ['b']);
    expect(controller.state.currentIndex, 0);
    expect(engine.setQueueCalls.single.initialIndex, 0);
    expect(engine.setQueueCalls.single.items.map((i) => i.url), ['https://b']);
    expect(history.recorded, ['b']);
  });

  test('failed playTrack stops stale engine playback, filters queue, and resume reports No audio source loaded', () async {
    final a = track('a');
    final b = track('b');
    await controller.playTrack(a);
    expect(controller.state.isPlaying, isTrue);
    expect(engine.setQueueCalls, hasLength(1));
    expect(engine.playCalls, 1);

    trackRepo.urls.remove('b');
    await controller.playTrack(b, queue: [a, b], index: 1);

    expect(controller.state.error, 'Could not play this song.');
    expect(controller.state.isPlaying, isFalse);
    expect(engine.stopCalls, 1);
    expect(controller.state.queue.map((t) => t.videoId), ['a']);

    await controller.resume();
    expect(controller.state.error, 'No audio source loaded');
    expect(controller.state.isPlaying, isFalse);
    expect(engine.playCalls, 1);
    expect(history.recorded, ['a']);
  });

  test('playTrack repository failure stops previously playing engine and clears stale queue', () async {
    await controller.playTrack(track('a'));
    expect(controller.state.isPlaying, isTrue);

    trackRepo.urlsError = Exception('network');
    await controller.playTrack(track('b'));

    expect(controller.state.error, 'Could not play this song.');
    expect(controller.state.isPlaying, isFalse);
    expect(controller.state.queue, isEmpty);
    expect(engine.stopCalls, 1);

    await controller.resume();
    expect(controller.state.error, 'No audio source loaded');
    expect(engine.playCalls, 1);
  });

  test('failed queue track load stops engine and resume reports No audio source loaded', () async {
    final a = track('a');
    final b = track('b');
    await controller.playTrack(a, queue: [a, b], index: 0);
    expect(controller.state.isPlaying, isTrue);

    engine.playIndexError = Exception('decode failed');
    await controller.playAt(1);

    expect(controller.state.error, 'Could not play this song.');
    expect(controller.state.isPlaying, isFalse);
    expect(engine.playIndexCalls, [1]);
    expect(engine.stopCalls, 1);
    expect(controller.state.queue.map((t) => t.videoId), ['a']);

    await controller.resume();
    expect(controller.state.error, 'No audio source loaded');
    expect(controller.state.isPlaying, isFalse);
    expect(engine.playCalls, 1);
  });

  test('playTrack catches repository failure without throwing', () async {
    trackRepo.urlsError = Exception('network');

    await controller.playTrack(track('a'));

    expect(controller.state.error, 'Could not play this song.');
    expect(controller.state.isPlaying, isFalse);
    expect(engine.setQueueCalls, isEmpty);
    expect(engine.playCalls, 0);
    expect(history.recorded, isEmpty);
  });

  test('shuffle starts active track then shuffled rest; off restores original order keeping active', () async {
    final a = track('a');
    final b = track('b');
    final c = track('c');
    await controller.playTrack(b, queue: [a, b, c], index: 1);
    expect(controller.state.isPlaying, isTrue);

    await controller.setShuffle(true);
    expect(controller.state.shuffle, isTrue);
    expect(controller.state.queue.first.videoId, 'b');
    expect(controller.state.queue.map((t) => t.videoId).toSet(), {'a', 'b', 'c'});
    expect(controller.state.queue, hasLength(3));
    expect(controller.state.currentIndex, 0);
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.isPlaying, isTrue);
    expect(engine.setQueueCalls, hasLength(2));
    expect(engine.setQueueCalls.last.initialIndex, 0);
    expect(engine.setQueueCalls.last.items.first.url, 'https://b');
    expect(engine.loopModeCalls.last, RepeatMode.none);
    expect(engine.volumeCalls.last, 1.0);
    expect(engine.playCalls, 2);

    await controller.playAt(1);
    final active = controller.state.track!.videoId;
    expect(active, isNot('b'));
    expect(controller.state.currentIndex, 1);
    expect(controller.state.isPlaying, isTrue);
    expect(engine.playIndexCalls.last, 1);
    expect(engine.setQueueCalls, hasLength(2));

    await controller.setShuffle(false);
    final expectedIndex = [a, b, c].indexWhere((t) => t.videoId == active);
    expect(controller.state.shuffle, isFalse);
    expect(controller.state.queue.map((t) => t.videoId), ['a', 'b', 'c']);
    expect(controller.state.currentIndex, expectedIndex);
    expect(controller.state.track!.videoId, active);
    expect(controller.state.isPlaying, isTrue);
    expect(engine.setQueueCalls, hasLength(3));
    expect(
      engine.setQueueCalls.last.items.map((i) => i.url),
      ['https://a', 'https://b', 'https://c'],
    );
    expect(engine.setQueueCalls.last.initialIndex, expectedIndex);
    expect(engine.playCalls, 3);
  });

  test('setShuffle filters unresolved tracks when restoring original queue', () async {
    await controller.setShuffle(true);
    expect(controller.state.shuffle, isTrue);
    expect(engine.setQueueCalls, isEmpty);

    trackRepo.urls.remove('b');
    await controller.playTrack(track('a'), queue: [track('a'), track('b')], index: 0);
    expect(controller.state.queue.map((t) => t.videoId), ['a']);
    expect(engine.setQueueCalls.single.items.map((i) => i.url), ['https://a']);

    await controller.setShuffle(false);
    expect(controller.state.shuffle, isFalse);
    expect(controller.state.track!.videoId, 'a');
    expect(controller.state.queue.map((t) => t.videoId), ['a']);
    expect(controller.state.currentIndex, 0);
    expect(engine.setQueueCalls, hasLength(2));
    expect(engine.setQueueCalls.last.items.map((i) => i.url), ['https://a']);
    expect(engine.setQueueCalls.last.initialIndex, 0);
  });

  test('setShuffle active track without URL sets error without engine call', () async {
    trackRepo.urls.remove('a');
    await controller.playTrack(track('a'), queue: [track('a'), track('b')], index: 0);
    expect(controller.state.error, 'Could not play this song.');
    expect(engine.setQueueCalls, isEmpty);

    await controller.setShuffle(true);

    expect(controller.state.error, 'Could not play this song.');
    expect(controller.state.shuffle, isFalse);
    expect(engine.setQueueCalls, isEmpty);
    expect(engine.playCalls, 0);
  });

  test('next/previous honor repeat ALL boundaries and no-op at NONE', () async {
    final a = track('a');
    final b = track('b');
    await controller.playTrack(a, queue: [a, b], index: 0);

    await controller.previous();
    expect(engine.seekCalls.last, Duration.zero);
    expect(controller.state.currentIndex, 0);
    expect(engine.playIndexCalls, isEmpty);
    expect(history.recorded, ['a']);

    await controller.next();
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.currentIndex, 1);
    expect(engine.playIndexCalls, [1]);
    expect(history.recorded, ['a', 'b']);

    await controller.next();
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.currentIndex, 1);
    expect(engine.playIndexCalls, [1]);
    expect(history.recorded, ['a', 'b']);

    controller.setRepeat(RepeatMode.all);
    await settle();
    expect(controller.state.repeatMode, RepeatMode.all);
    expect(engine.loopModeCalls.last, RepeatMode.all);

    await controller.next();
    expect(controller.state.track!.videoId, 'a');
    expect(controller.state.currentIndex, 0);
    expect(engine.playIndexCalls, [1, 0]);
    expect(history.recorded, ['a', 'b', 'a']);

    await controller.previous();
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.currentIndex, 1);
    expect(engine.playIndexCalls, [1, 0, 1]);
    expect(history.recorded, ['a', 'b', 'a', 'b']);

    controller.setRepeat(RepeatMode.none);
    await settle();
    expect(engine.loopModeCalls.last, RepeatMode.none);
    controller.cycleRepeat();
    expect(controller.state.repeatMode, RepeatMode.all);
    await settle();
    expect(engine.loopModeCalls.last, RepeatMode.all);
    controller.cycleRepeat();
    expect(controller.state.repeatMode, RepeatMode.one);
    await settle();
    expect(engine.loopModeCalls.last, RepeatMode.one);
    controller.cycleRepeat();
    expect(controller.state.repeatMode, RepeatMode.none);
    await settle();
    expect(engine.loopModeCalls.last, RepeatMode.none);
  });

  test('playAt invalid index sets error "Invalid queue index: 9"', () async {
    await controller.playAt(9);
    expect(controller.state.error, 'Invalid queue index: 9');
    expect(engine.playIndexCalls, isEmpty);
    expect(engine.setQueueCalls, isEmpty);
  });

  test('engine auto-advance updates current index and records history once; repeat one same index does not duplicate', () async {
    final a = track('a');
    final b = track('b', isLiked: true);
    await controller.playTrack(a, queue: [a, b], index: 0);
    expect(history.recorded, ['a']);

    engine.emitDuration(const Duration(milliseconds: 5000));
    engine.emitIndex(1);
    expect(controller.state.track!.videoId, 'b');
    expect(controller.state.currentIndex, 1);
    expect(controller.state.positionMs, 0);
    expect(controller.state.likeStatus, LikeStatus.like);
    expect(history.recorded, ['a', 'b']);

    engine.emitIndex(1);
    controller.setRepeat(RepeatMode.one);
    await settle();
    engine.emitIndex(1);
    expect(history.recorded, ['a', 'b']);
    expect(controller.state.track!.videoId, 'b');

    engine.emitIndex(99);
    expect(controller.state.track!.videoId, 'b');
    expect(history.recorded, ['a', 'b']);
  });

  test('engine streams update playing, position, and duration', () async {
    engine.emitPlaying(true);
    expect(controller.state.isPlaying, isFalse);

    await controller.playTrack(track('a'));
    engine.emitPlaying(false);
    expect(controller.state.isPlaying, isFalse);
    engine.emitPlaying(true);
    expect(controller.state.isPlaying, isTrue);

    engine.emitDuration(const Duration(milliseconds: -5));
    expect(controller.state.durationMs, 0);
    engine.emitDuration(const Duration(milliseconds: 100000));
    expect(controller.state.durationMs, 100000);

    engine.emitPosition(const Duration(milliseconds: 120000));
    expect(controller.state.positionMs, 100000);
    engine.emitPosition(const Duration(milliseconds: -20));
    expect(controller.state.positionMs, 0);
    engine.emitPosition(const Duration(milliseconds: 42000));
    expect(controller.state.positionMs, 42000);
  });

  test('completed at end with repeat NONE stops at last duration; repeat ALL/ONE rely on engine loop mode', () async {
    final a = track('a', durationMs: 100000);
    await controller.playTrack(a, queue: [a], index: 0);
    expect(controller.state.isPlaying, isTrue);

    engine.emitCompleted(false);
    expect(controller.state.isPlaying, isTrue);
    engine.emitCompleted(true);
    expect(controller.state.isPlaying, isFalse);
    expect(controller.state.positionMs, 100000);

    await controller.playTrack(a, queue: [a], index: 0);
    expect(controller.state.isPlaying, isTrue);
    expect(controller.state.positionMs, 0);
    controller.setRepeat(RepeatMode.all);
    await settle();
    expect(engine.loopModeCalls.last, RepeatMode.all);
    engine.emitCompleted(true);
    expect(controller.state.isPlaying, isTrue);
    expect(controller.state.positionMs, 0);

    controller.setRepeat(RepeatMode.one);
    await settle();
    expect(engine.loopModeCalls.last, RepeatMode.one);
    engine.emitCompleted(true);
    expect(controller.state.isPlaying, isTrue);
    expect(controller.state.positionMs, 0);
  });

  test('seek clamps to 0..duration; volume clamps 0..1; mute sends 0 and unmute restores', () async {
    await controller.playTrack(track('a', durationMs: 100000));
    engine.emitDuration(const Duration(milliseconds: 100000));

    controller.seekTo(-5);
    expect(controller.state.positionMs, 0);
    expect(engine.seekCalls.last, Duration.zero);

    controller.seekTo(200000);
    expect(controller.state.positionMs, 100000);
    expect(engine.seekCalls.last, const Duration(milliseconds: 100000));

    controller.seekTo(50000);
    expect(controller.state.positionMs, 50000);
    expect(engine.seekCalls.last, const Duration(milliseconds: 50000));

    controller.setVolume(-1);
    expect(controller.state.volume, 0);
    expect(engine.volumeCalls.last, 0);
    controller.setVolume(2);
    expect(controller.state.volume, 1);
    expect(engine.volumeCalls.last, 1);
    controller.setVolume(0.4);
    expect(controller.state.volume, 0.4);
    expect(engine.volumeCalls.last, 0.4);

    controller.setMuted(true);
    expect(controller.state.muted, isTrue);
    expect(engine.volumeCalls.last, 0);
    controller.setMuted(false);
    expect(controller.state.muted, isFalse);
    expect(engine.volumeCalls.last, 0.4);

    controller.setVolume(1);
    controller.setMuted(true);
    expect(engine.volumeCalls.last, 0);
    controller.setMuted(false);
    expect(engine.volumeCalls.last, 1);

    controller.toggleMute();
    expect(controller.state.muted, isTrue);
    expect(engine.volumeCalls.last, 0);
    controller.toggleMute();
    expect(controller.state.muted, isFalse);
    expect(engine.volumeCalls.last, 1);
  });

  test('toggleLike success updates active track, queue, original queue; failure leaves state and sets error', () async {
    final a = track('a');
    final b = track('b');
    final c = track('c');
    await controller.playTrack(a, queue: [a, b, c], index: 0);
    await controller.setShuffle(true);
    expect(controller.state.track!.videoId, 'a');

    await controller.toggleLike();
    expect(trackRepo.setLikedCalls, [('a', true)]);
    expect(controller.state.track!.isLiked, isTrue);
    expect(controller.state.likeStatus, LikeStatus.like);
    expect(
      controller.state.queue.firstWhere((t) => t.videoId == 'a').isLiked,
      isTrue,
    );
    expect(
      controller.state.queue.where((t) => t.videoId != 'a').every((t) => !t.isLiked),
      isTrue,
    );

    await controller.setShuffle(false);
    expect(controller.state.queue.map((t) => t.videoId).toSet(), {'a', 'b', 'c'});
    expect(
      controller.state.queue.firstWhere((t) => t.videoId == 'a').isLiked,
      isTrue,
    );
    expect(controller.state.track!.videoId, 'a');
    expect(controller.state.track!.isLiked, isTrue);

    await controller.toggleLike();
    expect(trackRepo.setLikedCalls, [('a', true), ('a', false)]);
    expect(controller.state.track!.isLiked, isFalse);
    expect(controller.state.likeStatus, LikeStatus.indifferent);
    expect(
      controller.state.queue.firstWhere((t) => t.videoId == 'a').isLiked,
      isFalse,
    );

    final before = controller.state;
    trackRepo.failLike = true;
    await controller.toggleLike();
    expect(trackRepo.setLikedCalls, [('a', true), ('a', false), ('a', true)]);
    expect(controller.state.error, 'Could not update like.');
    expect(controller.state.track!.videoId, before.track!.videoId);
    expect(controller.state.track!.isLiked, before.track!.isLiked);
    expect(controller.state.likeStatus, before.likeStatus);
    expect(
      controller.state.queue.map((t) => (t.videoId, t.isLiked)).toList(),
      before.queue.map((t) => (t.videoId, t.isLiked)).toList(),
    );
  });

  test('resume without track sets No track loaded; before queue loaded sets No audio source loaded', () async {
    await controller.resume();
    expect(controller.state.error, 'No track loaded');
    expect(engine.playCalls, 0);

    await expectLater(controller.toggleLike(), completes);
    expect(controller.state.error, 'No track loaded');
    expect(trackRepo.setLikedCalls, isEmpty);

    trackRepo.urls.remove('a');
    await controller.playTrack(track('a'), queue: [track('a'), track('b')], index: 0);
    expect(controller.state.track!.videoId, 'a');
    expect(controller.state.error, 'Could not play this song.');
    expect(engine.setQueueCalls, isEmpty);

    await controller.resume();
    expect(controller.state.error, 'No audio source loaded');
    expect(engine.playCalls, 0);
  });

  test('pause and togglePlayPause drive engine and isPlaying', () async {
    await controller.playTrack(track('a'));
    expect(controller.state.isPlaying, isTrue);

    await controller.pause();
    expect(engine.pauseCalls, 1);
    expect(controller.state.isPlaying, isFalse);

    await controller.togglePlayPause();
    expect(engine.playCalls, 2);
    expect(controller.state.isPlaying, isTrue);
    expect(controller.state.error, isNull);

    await controller.togglePlayPause();
    expect(controller.state.isPlaying, isFalse);
    expect(engine.pauseCalls, 2);
  });

  test('stop clears queue/track/shuffle/repeat, stops engine, and preserves volume/muted', () async {
    await controller.playTrack(track('a'), queue: [track('a'), track('b')], index: 0);
    await controller.setShuffle(true);
    controller.setRepeat(RepeatMode.all);
    await settle();
    controller.setVolume(0.6);
    controller.setMuted(true);
    await settle();
    engine.emitDuration(const Duration(milliseconds: 42000));
    engine.emitPosition(const Duration(milliseconds: 12000));
    expect(controller.state.shuffle, isTrue);
    expect(controller.state.repeatMode, RepeatMode.all);

    controller.stop();

    expect(engine.stopCalls, 1);
    final state = controller.state;
    expect(state.track, isNull);
    expect(state.queue, isEmpty);
    expect(state.currentIndex, 0);
    expect(state.isPlaying, isFalse);
    expect(state.positionMs, 0);
    expect(state.durationMs, 0);
    expect(state.likeStatus, LikeStatus.indifferent);
    expect(state.shuffle, isFalse);
    expect(state.repeatMode, RepeatMode.none);
    expect(state.error, isNull);
    expect(state.volume, 0.6);
    expect(state.muted, isTrue);
  });

  test('stop cancels in-flight playTrack URL resolution', () async {
    final gate = Completer<void>();
    trackRepo.blockNextUrls = gate;

    final pending = controller.playTrack(track('c'));
    expect(trackRepo.signedAudioUrlsCalls, hasLength(1));
    expect(controller.state.track!.videoId, 'c');

    controller.stop();
    expect(engine.stopCalls, 1);
    expect(controller.state.track, isNull);
    expect(controller.state.queue, isEmpty);

    gate.complete();
    await pending;

    expect(controller.state.track, isNull);
    expect(controller.state.queue, isEmpty);
    expect(controller.state.error, isNull);
    expect(engine.setQueueCalls, isEmpty);
    expect(engine.playCalls, 0);
    expect(history.recorded, isEmpty);
  });
}
