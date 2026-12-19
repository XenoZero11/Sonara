import 'dart:async';

import 'playback_models.dart';

class EngineQueueItem {
  const EngineQueueItem({
    required this.trackId,
    required this.url,
    required this.title,
    required this.artist,
    this.artUrl,
  });

  final String trackId;
  final String url;
  final String title;
  final String artist;
  final String? artUrl;
}

abstract class PlaybackEngine {
  Stream<int?> get currentIndexStream;
  Stream<bool> get playingStream;
  Stream<Duration> get positionStream;
  Stream<Duration> get durationStream;
  Stream<bool> get completedStream;

  Future<void> setQueue(List<EngineQueueItem> items, {required int initialIndex});
  Future<void> playIndex(int index);
  Future<void> play();
  Future<void> pause();
  Future<void> seek(Duration position);
  Future<void> setVolume(double volume);
  Future<void> setLoopMode(RepeatMode mode);
  Future<void> stop();
  Future<void> dispose();
}
