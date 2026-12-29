import 'dart:async';
import 'dart:math';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/errors/friendly_error.dart';
import '../../../core/providers.dart';
import '../../history/domain/history_repository.dart';
import '../../history/presentation/history_providers.dart';
import '../../library/domain/track.dart';
import '../../library/domain/track_repository.dart';
import '../../library/presentation/library_providers.dart';
import '../presentation/player_providers.dart';
import 'playback_engine.dart';
import 'playback_models.dart';

class PlayerController extends Notifier<PlaybackSnapshot> {
  static const Duration _signedUrlMaxAge = Duration(minutes: 50);

  int _generation = 0;
  Map<String, String> _resolvedUrls = {};
  DateTime? _resolvedUrlsAt;
  bool _engineHasQueue = false;
  bool _atQueueEnd = false;
  bool _suppressIndexEvents = false;
  List<Track> _originalQueue = [];
  List<StreamSubscription<dynamic>> _subscriptions = [];
  final Random _random = Random();

  TrackRepository get _trackRepository => ref.read(trackRepositoryProvider);
  HistoryRepository get _historyRepository => ref.read(historyRepositoryProvider);
  PlaybackEngine get _engine => ref.read(playbackEngineProvider);

  bool _isCurrent(int generation) => ref.mounted && generation == _generation;

  bool get _urlsExpired {
    final at = _resolvedUrlsAt;
    if (at == null) return true;
    return DateTime.now().difference(at) >= _signedUrlMaxAge;
  }

  @override
  PlaybackSnapshot build() {
    final engine = ref.watch(playbackEngineProvider);
    _generation = 0;
    _resolvedUrls = {};
    _resolvedUrlsAt = null;
    _engineHasQueue = false;
    _atQueueEnd = false;
    _suppressIndexEvents = false;
    _originalQueue = [];
    _subscriptions = [
      engine.currentIndexStream.listen(_onCurrentIndex),
      engine.playingStream.listen(_onPlaying),
      engine.positionStream.listen(_onPosition),
      engine.durationStream.listen(_onDuration),
      engine.completedStream.listen(_onCompleted),
    ];
    ref.onDispose(() {
      for (final subscription in _subscriptions) {
        unawaited(subscription.cancel());
      }
      _subscriptions = [];
    });
    return const PlaybackSnapshot();
  }

  void _onCurrentIndex(int? index) {
    if (_suppressIndexEvents) return;
    final snapshot = state;
    if (index == null ||
        index == snapshot.currentIndex ||
        index < 0 ||
        index >= snapshot.queue.length) {
      return;
    }
    final track = snapshot.queue[index];
    _atQueueEnd = false;
    state = snapshot.copyWith(
      track: track,
      currentIndex: index,
      positionMs: 0,
      durationMs: 0,
      likeStatus: track.isLiked ? LikeStatus.like : LikeStatus.indifferent,
    );
    unawaited(_recordHistorySafe(track));
  }

  void _onPlaying(bool playing) {
    final snapshot = state;
    if (snapshot.track == null || snapshot.isPlaying == playing) return;
    state = snapshot.copyWith(isPlaying: playing);
  }

  void _onPosition(Duration position) {
    if (_suppressIndexEvents) return;
    final snapshot = state;
    if (snapshot.track == null) return;
    final raw = position.inMilliseconds;
    final maxPosition = snapshot.durationMs;
    final clamped = maxPosition > 0
        ? raw.clamp(0, maxPosition).toInt()
        : (raw < 0 ? 0 : raw);
    if (clamped != snapshot.positionMs) {
      state = snapshot.copyWith(positionMs: clamped);
    }
  }

  void _onDuration(Duration duration) {
    if (_suppressIndexEvents) return;
    final raw = duration.inMilliseconds;
    final durationMs = raw < 0 ? 0 : raw;
    if (durationMs != state.durationMs) {
      state = state.copyWith(durationMs: durationMs);
    }
  }

  void _onCompleted(bool completed) {
    if (!completed) return;
    final snapshot = state;
    if (snapshot.track == null || snapshot.queue.isEmpty) return;
    final index = snapshot.currentIndex;
    if (snapshot.repeatMode == RepeatMode.none &&
        index >= 0 &&
        index < snapshot.queue.length &&
        index == snapshot.queue.length - 1) {
      _atQueueEnd = true;
      final endPosition = snapshot.durationMs > 0
          ? snapshot.durationMs
          : snapshot.queue[index].durationMs;
      state = snapshot.copyWith(
        isPlaying: false,
        positionMs: endPosition,
      );
    }
  }

  Future<void> playTrack(
    Track track, {
    List<Track> queue = const [],
    int index = 0,
  }) async {
    final effectiveQueue = queue.isEmpty ? <Track>[track] : queue;
    final int effectiveIndex;
    if (index >= 0 && index < effectiveQueue.length) {
      effectiveIndex = index;
    } else {
      final found = effectiveQueue.indexWhere(
        (entry) => entry.videoId == track.videoId,
      );
      effectiveIndex = found >= 0 ? found : 0;
    }

    final shuffleActive = state.shuffle;
    final generation = ++_generation;
    _atQueueEnd = false;

    final List<Track> nextQueue;
    final int nextIndex;
    if (shuffleActive) {
      _originalQueue = List<Track>.from(effectiveQueue);
      final rest = effectiveQueue.toList();
      final removalIndex =
          effectiveIndex >= 0 &&
              effectiveIndex < rest.length &&
              rest[effectiveIndex].videoId == track.videoId
          ? effectiveIndex
          : rest.indexWhere((entry) => entry.videoId == track.videoId);
      if (removalIndex >= 0 && removalIndex < rest.length) {
        rest.removeAt(removalIndex);
      }
      rest.shuffle(_random);
      nextQueue = [track, ...rest];
      nextIndex = 0;
    } else {
      _originalQueue = List<Track>.from(effectiveQueue);
      nextQueue = List<Track>.from(effectiveQueue);
      nextIndex = effectiveIndex;
    }

    state = state.copyWith(
      track: track,
      queue: nextQueue,
      currentIndex: nextIndex,
      isPlaying: false,
      positionMs: 0,
      durationMs: 0,
      likeStatus: track.isLiked ? LikeStatus.like : LikeStatus.indifferent,
      error: null,
    );

    List<Track>? playable;
    try {
      final urls = await _trackRepository.getSignedAudioUrls(nextQueue);
      if (!_isCurrent(generation)) return;

      playable = <Track>[];
      var target = -1;
      for (var i = 0; i < nextQueue.length; i++) {
        final entry = nextQueue[i];
        if (urls[entry.videoId] != null) {
          if (i == nextIndex && entry.videoId == track.videoId) {
            target = playable.length;
          }
          playable.add(entry);
        }
      }
      if (target < 0) {
        target = playable.indexWhere(
          (entry) => entry.videoId == track.videoId,
        );
      }
      if (target < 0) {
        await _abortPlayback(
          error: 'Could not play this song.',
          queue: playable,
          currentIndex: 0,
        );
        return;
      }

      _resolvedUrls = {
        for (final entry in playable) entry.videoId: urls[entry.videoId]!,
      };
      _resolvedUrlsAt = DateTime.now();
      final activeTrack = playable[target];
      state = state.copyWith(
        queue: playable,
        currentIndex: target,
        track: activeTrack,
        likeStatus: activeTrack.isLiked
            ? LikeStatus.like
            : LikeStatus.indifferent,
      );

      final engine = _engine;
      _suppressIndexEvents = true;
      try {
        await engine.setQueue(
          _itemsFor(playable, _resolvedUrls),
          initialIndex: target,
        );
        if (!_isCurrent(generation)) return;
        _engineHasQueue = true;

        await engine.setLoopMode(state.repeatMode);
        if (!_isCurrent(generation)) return;

        await engine.setVolume(_effectiveVolume);
        if (!_isCurrent(generation)) return;

        await engine.play();
        if (!_isCurrent(generation)) return;
      } finally {
        if (generation == _generation) {
          _suppressIndexEvents = false;
        }
      }

      state = state.copyWith(isPlaying: true);
      await _recordHistorySafe(activeTrack);
    } catch (error) {
      if (!_isCurrent(generation)) return;
      await _abortPlayback(
        error: friendlyErrorMessage(error, fallback: 'Could not play this song.'),
        queue: playable ?? const <Track>[],
        currentIndex: 0,
      );
    }
  }

  Future<void> next() async {
    final snapshot = state;
    final queue = snapshot.queue;
    if (snapshot.track == null || queue.isEmpty) return;
    final currentIndex = snapshot.currentIndex;
    if (currentIndex >= 0 && currentIndex < queue.length - 1) {
      await _loadQueueIndex(currentIndex + 1);
      return;
    }
    if (snapshot.repeatMode == RepeatMode.all) {
      await _loadQueueIndex(0);
    }
  }

  Future<void> previous() async {
    final snapshot = state;
    final queue = snapshot.queue;
    if (snapshot.track == null || queue.isEmpty) return;
    final currentIndex = snapshot.currentIndex;
    if (currentIndex > 0 && currentIndex < queue.length) {
      await _loadQueueIndex(currentIndex - 1);
      return;
    }
    if (snapshot.repeatMode == RepeatMode.all && queue.length > 1) {
      await _loadQueueIndex(queue.length - 1);
      return;
    }
    seekTo(0);
  }

  Future<void> playAt(int index) async {
    final queue = state.queue;
    if (index < 0 || index >= queue.length) {
      state = state.copyWith(error: 'Invalid queue index: $index');
      return;
    }
    await _loadQueueIndex(index);
  }

  Future<void> _loadQueueIndex(int index) async {
    final snapshot = state;
    final queue = snapshot.queue;
    if (index < 0 || index >= queue.length) {
      state = snapshot.copyWith(error: 'Invalid queue index: $index');
      return;
    }
    final track = queue[index];
    if (!_engineHasQueue || _urlsExpired) {
      await playTrack(track, queue: queue, index: index);
      return;
    }

    final generation = ++_generation;
    _atQueueEnd = false;
    state = snapshot.copyWith(
      track: track,
      currentIndex: index,
      positionMs: 0,
      durationMs: 0,
      isPlaying: false,
      likeStatus: track.isLiked ? LikeStatus.like : LikeStatus.indifferent,
      error: null,
    );

    try {
      var url = _resolvedUrls[track.videoId];
      if (url == null) {
        url = await _trackRepository.getSignedAudioUrl(track);
        if (!_isCurrent(generation)) return;
        _resolvedUrls[track.videoId] = url;
      }
      if (!_isCurrent(generation)) return;

      final engine = _engine;
      _suppressIndexEvents = true;
      try {
        await engine.setLoopMode(state.repeatMode);
        if (!_isCurrent(generation)) return;

        await engine.setVolume(_effectiveVolume);
        if (!_isCurrent(generation)) return;

        await engine.playIndex(index);
        if (!_isCurrent(generation)) return;
      } finally {
        if (generation == _generation) {
          _suppressIndexEvents = false;
        }
      }

      state = state.copyWith(isPlaying: true);
      await _recordHistorySafe(track);
    } catch (error) {
      if (!_isCurrent(generation)) return;
      final remaining = state.queue
          .where((entry) => entry.videoId != track.videoId)
          .toList();
      await _abortPlayback(
        error: friendlyErrorMessage(error, fallback: 'Could not play this song.'),
        queue: remaining,
        currentIndex: 0,
      );
    }
  }

  Future<void> togglePlayPause() async {
    if (state.isPlaying) {
      await pause();
    } else {
      await resume();
    }
  }

  Future<void> pause() async {
    try {
      await _engine.pause();
    } catch (error) {
      if (!ref.mounted) return;
      state = state.copyWith(
        error: friendlyErrorMessage(error, fallback: 'Could not play this song.'),
        isPlaying: false,
      );
      return;
    }
    if (!ref.mounted) return;
    state = state.copyWith(isPlaying: false);
  }

  Future<void> resume() async {
    final snapshot = state;
    if (snapshot.track == null) {
      state = snapshot.copyWith(error: 'No track loaded');
      return;
    }
    if (!_engineHasQueue) {
      state = snapshot.copyWith(error: 'No audio source loaded');
      return;
    }
    try {
      if (_atQueueEnd) {
        await _engine.seek(Duration.zero);
        if (!ref.mounted) return;
        _atQueueEnd = false;
        state = state.copyWith(positionMs: 0);
      }
      await _engine.play();
    } catch (error) {
      if (!ref.mounted) return;
      state = state.copyWith(
        error: friendlyErrorMessage(error, fallback: 'Could not play this song.'),
        isPlaying: false,
      );
      return;
    }
    if (!ref.mounted) return;
    state = state.copyWith(isPlaying: true, error: null);
  }

  void seekTo(int positionMs) {
    final snapshot = state;
    final duration = snapshot.durationMs;
    final clamped = duration > 0
        ? positionMs.clamp(0, duration).toInt()
        : (positionMs < 0 ? 0 : positionMs);
    _atQueueEnd = false;
    state = snapshot.copyWith(positionMs: clamped);
    unawaited(_applySeek(clamped));
  }

  Future<void> _applySeek(int positionMs) async {
    final generation = _generation;
    try {
      await _engine.seek(Duration(milliseconds: positionMs));
    } catch (error) {
      if (!_isCurrent(generation)) return;
      state = state.copyWith(
        error: friendlyErrorMessage(error, fallback: 'Could not play this song.'),
      );
    }
  }

  Future<void> setShuffle(bool enabled) async {
    final snapshot = state;
    if (snapshot.shuffle == enabled) return;

    if (enabled) {
      final current = snapshot.track;
      if (current == null) {
        _originalQueue = List<Track>.from(snapshot.queue);
        state = snapshot.copyWith(shuffle: true);
        return;
      }
      if (!_resolvedUrls.containsKey(current.videoId)) {
        state = snapshot.copyWith(error: 'Could not play this song.');
        return;
      }
      _originalQueue = List<Track>.from(snapshot.queue);
      final rest = <Track>[];
      var removedCurrent = false;
      for (var i = 0; i < snapshot.queue.length; i++) {
        final entry = snapshot.queue[i];
        if (!removedCurrent &&
            i == snapshot.currentIndex &&
            entry.videoId == current.videoId) {
          removedCurrent = true;
          continue;
        }
        if (_resolvedUrls.containsKey(entry.videoId)) {
          rest.add(entry);
        }
      }
      if (!removedCurrent) {
        final idx = rest.indexWhere((entry) => entry.videoId == current.videoId);
        if (idx >= 0) rest.removeAt(idx);
      }
      rest.shuffle(_random);
      final shuffledQueue = [current, ...rest];
      final wasPlaying = snapshot.isPlaying;
      _atQueueEnd = false;
      state = snapshot.copyWith(
        queue: shuffledQueue,
        currentIndex: 0,
        shuffle: true,
      );
      final generation = ++_generation;
      await _rebuildEngineQueue(
        shuffledQueue,
        0,
        resume: wasPlaying,
        generation: generation,
      );
    } else {
      final current = snapshot.track;
      if (current != null && !_resolvedUrls.containsKey(current.videoId)) {
        state = snapshot.copyWith(error: 'Could not play this song.');
        return;
      }
      final source = _originalQueue.isNotEmpty ? _originalQueue : snapshot.queue;
      final restored = source
          .where((entry) => _resolvedUrls.containsKey(entry.videoId))
          .toList();
      var restoredIndex = 0;
      if (current != null) {
        final found = restored.indexWhere(
          (entry) => entry.videoId == current.videoId,
        );
        if (found >= 0) restoredIndex = found;
      }
      final wasPlaying = snapshot.isPlaying;
      _atQueueEnd = false;
      state = snapshot.copyWith(
        queue: restored,
        currentIndex: restoredIndex,
        shuffle: false,
      );
      if (restored.isEmpty) return;
      final generation = ++_generation;
      await _rebuildEngineQueue(
        restored,
        restoredIndex,
        resume: wasPlaying,
        generation: generation,
      );
    }
  }

  Future<void> _rebuildEngineQueue(
    List<Track> queue,
    int initialIndex, {
    required bool resume,
    required int generation,
  }) async {
    try {
      final engine = _engine;
      _suppressIndexEvents = true;
      try {
        await engine.setQueue(
          _itemsFor(queue, _resolvedUrls),
          initialIndex: initialIndex,
        );
        if (!_isCurrent(generation)) return;

        await engine.setLoopMode(state.repeatMode);
        if (!_isCurrent(generation)) return;

        await engine.setVolume(_effectiveVolume);
        if (!_isCurrent(generation)) return;

        if (resume) {
          await engine.play();
          if (!_isCurrent(generation)) return;
        }
      } finally {
        if (generation == _generation) {
          _suppressIndexEvents = false;
        }
      }
    } catch (error) {
      if (!_isCurrent(generation)) return;
      await _abortPlayback(
        error: friendlyErrorMessage(error, fallback: 'Could not play this song.'),
        queue: state.queue,
        currentIndex: state.currentIndex,
      );
    }
  }

  void setRepeat(RepeatMode mode) {
    state = state.copyWith(repeatMode: mode);
    unawaited(_applyLoopMode(mode));
  }

  Future<void> _applyLoopMode(RepeatMode mode) async {
    final generation = _generation;
    try {
      await _engine.setLoopMode(mode);
    } catch (error) {
      if (!_isCurrent(generation)) return;
      state = state.copyWith(
        error: friendlyErrorMessage(error, fallback: 'Could not play this song.'),
      );
    }
  }

  void cycleRepeat() {
    final nextMode = switch (state.repeatMode) {
      RepeatMode.none => RepeatMode.all,
      RepeatMode.all => RepeatMode.one,
      RepeatMode.one => RepeatMode.none,
    };
    setRepeat(nextMode);
  }

  double get _effectiveVolume => state.muted ? 0 : state.volume;

  void setVolume(double volume) {
    final clamped = volume.clamp(0.0, 1.0).toDouble();
    state = state.copyWith(volume: clamped);
    unawaited(_pushVolume());
  }

  void setMuted(bool muted) {
    state = state.copyWith(muted: muted);
    unawaited(_pushVolume());
  }

  void toggleMute() {
    setMuted(!state.muted);
  }

  Future<void> _pushVolume() async {
    final generation = _generation;
    try {
      await _engine.setVolume(_effectiveVolume);
    } catch (error) {
      if (!_isCurrent(generation)) return;
      state = state.copyWith(
        error: friendlyErrorMessage(error, fallback: 'Could not play this song.'),
      );
    }
  }

  Future<void> toggleLike() async {
    final snapshot = state;
    if (snapshot.track == null) {
      state = snapshot.copyWith(error: 'No track loaded');
      return;
    }
    final liked =
        snapshot.track!.isLiked || snapshot.likeStatus == LikeStatus.like;
    await setLiked(!liked);
  }

  Future<void> setLiked(bool liked) async {
    final track = state.track;
    if (track == null) {
      state = state.copyWith(error: 'No track loaded');
      return;
    }
    try {
      await _trackRepository.setLiked(track.videoId, liked);
    } catch (error) {
      if (!ref.mounted) return;
      state = state.copyWith(
        error: friendlyErrorMessage(error, fallback: 'Could not update like.'),
      );
      return;
    }
    if (!ref.mounted) return;

    syncTrackLiked(track.videoId, liked);
    if (isProviderActive(ref, libraryControllerProvider)) {
      ref
          .read(libraryControllerProvider.notifier)
          .syncTrackLiked(track.videoId, liked, track: track);
    }
    if (isProviderActive(ref, historyControllerProvider)) {
      ref
          .read(historyControllerProvider.notifier)
          .syncTrackLiked(track.videoId, liked);
    }
  }

  /// Synchronizes local liked state across the active track and queues without
  /// issuing a remote write.
  void syncTrackLiked(String videoId, bool liked) {
    _originalQueue = [
      for (final entry in _originalQueue)
        entry.videoId == videoId ? entry.copyWith(isLiked: liked) : entry,
    ];
    final snapshot = state;
    final currentTrack = snapshot.track;
    final updatedQueue = [
      for (final entry in snapshot.queue)
        entry.videoId == videoId ? entry.copyWith(isLiked: liked) : entry,
    ];
    if (currentTrack != null && currentTrack.videoId == videoId) {
      state = snapshot.copyWith(
        track: currentTrack.copyWith(isLiked: liked),
        queue: updatedQueue,
        likeStatus: liked ? LikeStatus.like : LikeStatus.indifferent,
      );
    } else if (snapshot.queue.any((entry) => entry.videoId == videoId)) {
      state = snapshot.copyWith(queue: updatedQueue);
    }
  }

  /// Removes a deleted track from active playback and queues cleanly.
  Future<void> removeTrack(String videoId) async {
    _resolvedUrls.remove(videoId);
    _originalQueue = [
      for (final entry in _originalQueue)
        if (entry.videoId != videoId) entry,
    ];
    final snapshot = state;
    final wasActive = snapshot.track?.videoId == videoId;
    final remaining = [
      for (final entry in snapshot.queue)
        if (entry.videoId != videoId) entry,
    ];
    if (!wasActive && remaining.length == snapshot.queue.length) return;

    if (remaining.isEmpty) {
      stop();
      return;
    }

    if (wasActive) {
      final nextIndex = snapshot.currentIndex.clamp(0, remaining.length - 1);
      if (snapshot.isPlaying) {
        await playTrack(remaining[nextIndex], queue: remaining, index: nextIndex);
      } else {
        stop();
      }
      return;
    }

    final currentTrack = snapshot.track;
    final newIndex = currentTrack == null
        ? 0
        : remaining.indexWhere((t) => t.videoId == currentTrack.videoId);
    final safeIndex = newIndex >= 0 ? newIndex : 0;
    state = snapshot.copyWith(queue: remaining, currentIndex: safeIndex);
    if (_engineHasQueue &&
        remaining.every((entry) => _resolvedUrls.containsKey(entry.videoId))) {
      final generation = ++_generation;
      await _rebuildEngineQueue(
        remaining,
        safeIndex,
        resume: snapshot.isPlaying,
        generation: generation,
      );
    }
  }

  void stop() {
    _generation++;
    _engineHasQueue = false;
    _atQueueEnd = false;
    _resolvedUrls.clear();
    _resolvedUrlsAt = null;
    _originalQueue.clear();
    state = state.copyWith(
      track: null,
      queue: const [],
      currentIndex: 0,
      isPlaying: false,
      positionMs: 0,
      durationMs: 0,
      likeStatus: LikeStatus.indifferent,
      shuffle: false,
      repeatMode: RepeatMode.none,
      error: null,
    );
    final engine = _engine;
    unawaited(_stopEngine(engine));
  }

  Future<void> _stopEngine(PlaybackEngine engine) async {
    try {
      await engine.stop();
    } catch (_) {}
  }

  /// Invalidates any engine queue that no longer matches the snapshot and
  /// stops stale audio after a failed load so [resume] cannot revive it.
  Future<void> _abortPlayback({
    required String error,
    required List<Track> queue,
    required int currentIndex,
  }) async {
    _engineHasQueue = false;
    _atQueueEnd = false;
    _resolvedUrls.clear();
    _resolvedUrlsAt = null;
    _originalQueue.clear();
    state = state.copyWith(
      error: error,
      isPlaying: false,
      queue: queue,
      currentIndex: currentIndex,
    );
    await _stopEngine(_engine);
  }

  void clearError() {
    state = state.copyWith(error: null);
  }

  Future<void> _recordHistorySafe(Track track) async {
    try {
      await _historyRepository.recordPlay(track.videoId);
      if (ref.mounted && isProviderActive(ref, historyControllerProvider)) {
        unawaited(ref.read(historyControllerProvider.notifier).refresh());
      }
    } catch (_) {}
  }

  List<EngineQueueItem> _itemsFor(
    List<Track> tracks,
    Map<String, String> urls,
  ) {
    return [
      for (final track in tracks)
        EngineQueueItem(
          trackId: track.videoId,
          url: urls[track.videoId]!,
          title: track.title,
          artist: track.artist,
          artUrl: track.thumbnailUrl,
        ),
    ];
  }
}
