import 'dart:async';

import 'package:audio_session/audio_session.dart';
import 'package:just_audio/just_audio.dart';
import 'package:just_audio_background/just_audio_background.dart';

import '../domain/playback_engine.dart';
import '../domain/playback_models.dart';

class JustAudioEngine implements PlaybackEngine {
  JustAudioEngine({AudioPlayer? player}) : _player = player ?? AudioPlayer() {
    unawaited(configureAudioSession(AudioSession.instance));
  }

  final AudioPlayer _player;

  @override
  Stream<int?> get currentIndexStream => _player.currentIndexStream;

  @override
  Stream<bool> get playingStream => _player.playingStream;

  @override
  Stream<Duration> get positionStream => _player.positionStream;

  @override
  Stream<Duration> get durationStream =>
      _player.durationStream.map((duration) => duration ?? Duration.zero);

  @override
  Stream<bool> get completedStream => _player.processingStateStream
      .map((state) => state == ProcessingState.completed)
      .distinct();

  @override
  Future<void> setQueue(List<EngineQueueItem> items, {required int initialIndex}) async {
    await _player.setAudioSources(
      [
        for (final item in items)
          AudioSource.uri(
            Uri.parse(item.url),
            tag: MediaItem(
              id: item.trackId,
              title: item.title,
              artist: item.artist,
              artUri: item.artUrl == null ? null : Uri.tryParse(item.artUrl!),
            ),
          ),
      ],
      initialIndex: initialIndex,
    );
  }

  @override
  Future<void> playIndex(int index) async {
    await _player.seek(Duration.zero, index: index);
    unawaited(_player.play().catchError((_) {}));
  }

  @override
  Future<void> play() async {
    if (_player.processingState == ProcessingState.completed) {
      await _player.pause();
      await _player.seek(Duration.zero);
    }
    unawaited(_player.play().catchError((_) {}));
  }

  @override
  Future<void> pause() => _player.pause();

  @override
  Future<void> seek(Duration position) => _player.seek(position);

  @override
  Future<void> setVolume(double volume) => _player.setVolume(volume);

  @override
  Future<void> setLoopMode(RepeatMode mode) {
    final loopMode = switch (mode) {
      RepeatMode.none => LoopMode.off,
      RepeatMode.all => LoopMode.all,
      RepeatMode.one => LoopMode.one,
    };
    return _player.setLoopMode(loopMode);
  }

  @override
  Future<void> stop() => _player.stop();

  @override
  Future<void> dispose() => _player.dispose();
}

/// Configures the platform audio session for music playback, swallowing
/// failures so playback is not blocked when audio focus configuration fails.
Future<void> configureAudioSession(Future<AudioSession> sessionFuture) async {
  try {
    final session = await sessionFuture;
    await session.configure(const AudioSessionConfiguration.music());
  } catch (_) {
    // Best-effort: playback can proceed without audio-session configuration.
  }
}
