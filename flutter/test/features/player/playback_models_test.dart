import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/player/domain/playback_models.dart';

void main() {
  test('PlaybackSnapshot defaults match Kotlin snapshot defaults', () {
    const s = PlaybackSnapshot();
    expect(s.volume, 1.0);
    expect(s.repeatMode, RepeatMode.none);
    expect(s.likeStatus, LikeStatus.indifferent);
    expect(s.queue, isEmpty);
    expect(s.track, isNull);
    expect(s.currentIndex, 0);
    expect(s.positionMs, 0);
    expect(s.durationMs, 0);
    expect(s.isPlaying, isFalse);
    expect(s.muted, isFalse);
    expect(s.shuffle, isFalse);
    expect(s.error, isNull);
  });

  test('Track.durationLabel uses formatDuration', () {
    expect(
      const Track(videoId: 't1', title: 'T', durationMs: 212000).durationLabel,
      '3:32',
    );
  });

  test('PlaybackSnapshot.copyWith overrides and preserves fields', () {
    const track = Track(videoId: 't1', title: 'One');
    const other = Track(videoId: 't2', title: 'Two');
    const original = PlaybackSnapshot(
      track: track,
      queue: [track],
      currentIndex: 0,
      positionMs: 1000,
      durationMs: 212000,
      isPlaying: true,
      muted: false,
      shuffle: false,
      volume: 0.8,
      repeatMode: RepeatMode.all,
      likeStatus: LikeStatus.like,
      error: 'oops',
    );

    final updated = original.copyWith(
      track: other,
      queue: const [other],
      currentIndex: 1,
      positionMs: 2000,
      durationMs: 300000,
      isPlaying: false,
      muted: true,
      shuffle: true,
      volume: 0.5,
      repeatMode: RepeatMode.one,
      likeStatus: LikeStatus.dislike,
      error: 'new error',
    );

    expect(updated.track, other);
    expect(updated.queue, const [other]);
    expect(updated.currentIndex, 1);
    expect(updated.positionMs, 2000);
    expect(updated.durationMs, 300000);
    expect(updated.isPlaying, isFalse);
    expect(updated.muted, isTrue);
    expect(updated.shuffle, isTrue);
    expect(updated.volume, 0.5);
    expect(updated.repeatMode, RepeatMode.one);
    expect(updated.likeStatus, LikeStatus.dislike);
    expect(updated.error, 'new error');

    final preserved = original.copyWith(positionMs: 1500);
    expect(preserved.positionMs, 1500);
    expect(preserved.track, track);
    expect(preserved.volume, 0.8);
    expect(preserved.repeatMode, RepeatMode.all);
    expect(preserved.likeStatus, LikeStatus.like);
    expect(preserved.error, 'oops');
  });

  test('PlaybackSnapshot.copyWith can clear error and track', () {
    const s = PlaybackSnapshot(error: 'boom');
    final cleared = s.copyWith(error: null);
    expect(cleared.error, isNull);

    final preserved = s.copyWith(positionMs: 500);
    expect(preserved.error, 'boom');

    final replaced = s.copyWith(error: 'again');
    expect(replaced.error, 'again');

    const withTrack = PlaybackSnapshot(track: Track(videoId: 't', title: 'T'));
    expect(withTrack.copyWith(track: null).track, isNull);
  });

  test('enums expose expected values', () {
    expect(RepeatMode.values, [RepeatMode.none, RepeatMode.all, RepeatMode.one]);
    expect(LikeStatus.values, [
      LikeStatus.like,
      LikeStatus.dislike,
      LikeStatus.indifferent,
    ]);
  });
}
