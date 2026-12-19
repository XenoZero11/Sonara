import '../../library/domain/track.dart';

const Object _unset = Object();

/// The playback snapshot both transports produce.
///
/// The control socket's `STATE` message and the REST `/api/playback/state`
/// fallback carry the same fields, so they share one shape and one mapper.
///
/// [volume] defaults to 1.0 rather than 0.0: an omitted volume means "we don't
/// know", and a slider stuck at silence looks like a broken app.
class PlaybackSnapshot {
  const PlaybackSnapshot({
    this.track,
    this.queue = const [],
    this.currentIndex = 0,
    this.positionMs = 0,
    this.durationMs = 0,
    this.isPlaying = false,
    this.muted = false,
    this.shuffle = false,
    this.volume = 1.0,
    this.repeatMode = RepeatMode.none,
    this.likeStatus = LikeStatus.indifferent,
    this.error,
  });

  final Track? track;
  final List<Track> queue;
  final int currentIndex;
  final int positionMs;
  final int durationMs;
  final bool isPlaying;
  final bool muted;
  final bool shuffle;
  final double volume;
  final RepeatMode repeatMode;
  final LikeStatus likeStatus;
  final String? error;

  bool get hasTrack => track != null;

  /// Returns a copy with the provided fields replaced.
  ///
  /// `track` may be cleared by explicitly passing `null`; `error` is cleared
  /// with [clearError] because omitting `error` preserves the current value,
  /// matching Kotlin `copy(error = ...)`.
  PlaybackSnapshot copyWith({
    Object? track = _unset,
    List<Track>? queue,
    int? currentIndex,
    int? positionMs,
    int? durationMs,
    bool? isPlaying,
    bool? muted,
    bool? shuffle,
    double? volume,
    RepeatMode? repeatMode,
    LikeStatus? likeStatus,
    String? error,
    bool clearError = false,
  }) {
    return PlaybackSnapshot(
      track: identical(track, _unset) ? this.track : track as Track?,
      queue: queue ?? this.queue,
      currentIndex: currentIndex ?? this.currentIndex,
      positionMs: positionMs ?? this.positionMs,
      durationMs: durationMs ?? this.durationMs,
      isPlaying: isPlaying ?? this.isPlaying,
      muted: muted ?? this.muted,
      shuffle: shuffle ?? this.shuffle,
      volume: volume ?? this.volume,
      repeatMode: repeatMode ?? this.repeatMode,
      likeStatus: likeStatus ?? this.likeStatus,
      error: clearError ? null : (error ?? this.error),
    );
  }
}

/// The spec's `repeatMode`: `NONE` | `ALL` | `ONE`.
enum RepeatMode { none, all, one }

/// The spec's `feedback.likeStatus`: `LIKE` | `DISLIKE` | `INDIFFERENT`.
enum LikeStatus { like, dislike, indifferent }
