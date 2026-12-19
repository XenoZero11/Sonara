import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/features/history/domain/history_entry.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/upload/domain/upload_track_input.dart';

void main() {
  group('Track', () {
    test('defaults match contract', () {
      const t = Track(videoId: 'v1', title: 'Song');
      expect(t.videoId, 'v1');
      expect(t.title, 'Song');
      expect(t.artist, '');
      expect(t.album, isNull);
      expect(t.durationMs, 0);
      expect(t.thumbnailUrl, isNull);
      expect(t.isLiked, isFalse);
      expect(t.setVideoId, isNull);
      expect(t.audioPath, isNull);
      expect(t.coverPath, isNull);
      expect(t.durationLabel, '0:00');
    });

    test('constructs with all fields', () {
      const t = Track(
        videoId: 'v1',
        title: 'Song',
        artist: 'Artist',
        album: 'Album',
        durationMs: 212000,
        thumbnailUrl: 'https://img',
        isLiked: true,
        setVideoId: 'set1',
        audioPath: 'user/audio.mp3',
        coverPath: 'user/cover.jpg',
      );
      expect(t.artist, 'Artist');
      expect(t.album, 'Album');
      expect(t.durationMs, 212000);
      expect(t.thumbnailUrl, 'https://img');
      expect(t.isLiked, isTrue);
      expect(t.setVideoId, 'set1');
      expect(t.audioPath, 'user/audio.mp3');
      expect(t.coverPath, 'user/cover.jpg');
      expect(t.durationLabel, '3:32');
    });

    test('copyWith overrides fields and preserves omitted ones', () {
      const original = Track(
        videoId: 'v1',
        title: 'Song',
        artist: 'Artist',
        album: 'Album',
        thumbnailUrl: 'https://img',
        setVideoId: 'set1',
        audioPath: 'a',
        coverPath: 'c',
      );
      final updated = original.copyWith(
        videoId: 'v2',
        title: 'New',
        artist: 'Other',
        album: 'New Album',
        durationMs: 1000,
        thumbnailUrl: 'https://img2',
        isLiked: true,
        setVideoId: 'set2',
        audioPath: 'a2',
        coverPath: 'c2',
      );
      expect(updated.videoId, 'v2');
      expect(updated.title, 'New');
      expect(updated.artist, 'Other');
      expect(updated.album, 'New Album');
      expect(updated.durationMs, 1000);
      expect(updated.thumbnailUrl, 'https://img2');
      expect(updated.isLiked, isTrue);
      expect(updated.setVideoId, 'set2');
      expect(updated.audioPath, 'a2');
      expect(updated.coverPath, 'c2');

      final preserved = original.copyWith(isLiked: true);
      expect(preserved.isLiked, isTrue);
      expect(preserved.videoId, 'v1');
      expect(preserved.title, 'Song');
      expect(preserved.artist, 'Artist');
      expect(preserved.album, 'Album');
      expect(preserved.thumbnailUrl, 'https://img');
      expect(preserved.setVideoId, 'set1');
      expect(preserved.audioPath, 'a');
      expect(preserved.coverPath, 'c');
    });

    test('copyWith can clear nullable fields', () {
      const original = Track(
        videoId: 'v1',
        title: 'Song',
        album: 'Album',
        thumbnailUrl: 'https://img',
        setVideoId: 'set1',
        audioPath: 'a',
        coverPath: 'c',
      );
      final cleared = original.copyWith(
        album: null,
        thumbnailUrl: null,
        setVideoId: null,
        audioPath: null,
        coverPath: null,
      );
      expect(cleared.album, isNull);
      expect(cleared.thumbnailUrl, isNull);
      expect(cleared.setVideoId, isNull);
      expect(cleared.audioPath, isNull);
      expect(cleared.coverPath, isNull);
      expect(cleared.videoId, 'v1');
      expect(cleared.title, 'Song');
    });
  });

  group('Playlist', () {
    test('defaults match contract', () {
      const p = Playlist(playlistId: 'p1', title: 'Mix');
      expect(p.playlistId, 'p1');
      expect(p.title, 'Mix');
      expect(p.description, isNull);
      expect(p.thumbnailUrl, isNull);
      expect(p.trackCount, 0);
      expect(p.isOwner, isTrue);
    });

    test('constructs with all fields', () {
      const p = Playlist(
        playlistId: 'p1',
        title: 'Mix',
        description: 'Desc',
        thumbnailUrl: 'https://img',
        trackCount: 12,
        isOwner: false,
      );
      expect(p.description, 'Desc');
      expect(p.thumbnailUrl, 'https://img');
      expect(p.trackCount, 12);
      expect(p.isOwner, isFalse);
    });
  });

  group('HistoryEntry', () {
    test('holds track and playedAt', () {
      const entry = HistoryEntry(
        track: Track(videoId: 'v1', title: 'Song'),
        playedAt: '2026-12-18T10:30:45',
      );
      expect(entry.track.videoId, 'v1');
      expect(entry.track.title, 'Song');
      expect(entry.playedAt, '2026-12-18T10:30:45');
    });
  });

  group('UploadTrackInput', () {
    test('holds required and optional fields', () {
      final input = UploadTrackInput(
        title: 'Demo',
        artist: 'Artist',
        album: 'Album',
        coverExtension: 'jpg',
        durationMs: 123000,
        audioBytes: Uint8List.fromList([1, 2, 3]),
        coverBytes: Uint8List.fromList([4, 5]),
      );
      expect(input.title, 'Demo');
      expect(input.artist, 'Artist');
      expect(input.album, 'Album');
      expect(input.coverExtension, 'jpg');
      expect(input.durationMs, 123000);
      expect(input.audioBytes, [1, 2, 3]);
      expect(input.coverBytes, [4, 5]);
    });

    test('optional fields default to null', () {
      final input = UploadTrackInput(
        title: 'Demo',
        durationMs: 0,
        audioBytes: Uint8List(0),
      );
      expect(input.artist, isNull);
      expect(input.album, isNull);
      expect(input.coverExtension, isNull);
      expect(input.coverBytes, isNull);
    });
  });
}
