import 'package:uuid/uuid.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/supabase/gateways.dart';
import '../../../core/supabase/rows.dart';
import '../../../core/utils/formatters.dart';
import '../../upload/domain/upload_track_input.dart';
import '../domain/track.dart';
import '../domain/track_repository.dart';

class SupabaseTrackRepository implements TrackRepository {
  SupabaseTrackRepository({
    required this.remote,
    required this.storage,
    required this.currentUserId,
    this.idGenerator,
  });

  static const int _maxAudioBytes = 50 * 1024 * 1024;
  static const int _signedUrlTtlSeconds = 3600;
  static final RegExp _leadingDots = RegExp(r'^\.+');

  final TrackRemoteDataSource remote;
  final StorageGateway storage;
  final String? Function() currentUserId;
  final String Function()? idGenerator;

  String _requireUserId() {
    final userId = currentUserId();
    if (userId == null) {
      throw const ValidationException('Not signed in');
    }
    return userId;
  }

  @override
  Future<List<Track>> getTracks() async {
    final userId = _requireUserId();
    final rows = await remote.listTracks();
    final likedIds = (await remote.listLikedSongIds(userId)).toSet();
    return _mapRows(rows, likedIds);
  }

  @override
  Future<List<Track>> searchTracks(String query) async {
    final userId = _requireUserId();
    final trimmed = query.trim();
    if (trimmed.isEmpty) return const [];
    final pattern = '%${escapeLikePattern(trimmed)}%';
    final rows = await remote.searchTracks(pattern);
    final likedIds = (await remote.listLikedSongIds(userId)).toSet();
    return _mapRows(rows, likedIds);
  }

  @override
  Future<Track> uploadTrack(UploadTrackInput input) async {
    final userId = _requireUserId();
    final title = input.title.trim();
    if (title.isEmpty) {
      throw const ValidationException('Title is required');
    }
    if (input.audioBytes.isEmpty) {
      throw const ValidationException('Audio file is empty');
    }
    if (input.audioBytes.length > _maxAudioBytes) {
      throw const ValidationException('Audio file exceeds the 50 MB limit');
    }

    final trackId = (idGenerator ?? const Uuid().v4)();
    final audioPath = '$userId/$trackId.mp3';
    final coverBytes = input.coverBytes;
    String? coverPath;
    String? coverContentType;
    if (coverBytes != null) {
      final format = _resolveCoverFormat(input.coverExtension);
      coverPath = '$userId/$trackId.${format.extension}';
      coverContentType = format.contentType;
    }

    await storage.upload(
      bucket: 'audio',
      path: audioPath,
      bytes: input.audioBytes,
      contentType: 'audio/mpeg',
    );

    if (coverBytes != null) {
      try {
        await storage.upload(
          bucket: 'covers',
          path: coverPath!,
          bytes: coverBytes,
          contentType: coverContentType!,
        );
      } catch (_) {
        await _bestEffortRemove('audio', [audioPath]);
        rethrow;
      }
    }

    final row = TrackRow(
      id: trackId,
      userId: userId,
      title: title,
      artist: input.artist,
      album: input.album,
      durationMs: clampDurationMs(input.durationMs),
      audioPath: audioPath,
      coverPath: coverPath,
    );

    try {
      await remote.insertTrack(row);
    } catch (_) {
      if (coverPath != null) {
        await _bestEffortRemove('covers', [coverPath]);
      }
      await _bestEffortRemove('audio', [audioPath]);
      rethrow;
    }

    return Track(
      videoId: row.id,
      title: row.title,
      artist: row.artist ?? '',
      album: row.album,
      durationMs: clampDurationMs(row.durationMs ?? 0),
      thumbnailUrl: null,
      isLiked: false,
      audioPath: row.audioPath,
      coverPath: row.coverPath,
      ownerId: userId,
    );
  }

  @override
  Future<void> deleteTrack(Track track) async {
    final userId = _requireUserId();
    if (track.ownerId != null && track.ownerId != userId) {
      throw const ValidationException('Cannot delete another user\'s track');
    }
    final audioPath = track.audioPath;
    if (audioPath != null && audioPath.trim().isNotEmpty) {
      await storage.remove('audio', [audioPath]);
    }
    final coverPath = track.coverPath;
    if (coverPath != null && coverPath.trim().isNotEmpty) {
      await storage.remove('covers', [coverPath]);
    }
    await remote.deleteTrackRow(userId, track.videoId);
  }

  @override
  Future<String> getSignedAudioUrl(Track track) async {
    _requireUserId();
    final audioPath = track.audioPath;
    if (audioPath == null || audioPath.trim().isEmpty) {
      throw const ValidationException('Track has no audio');
    }
    final url = await storage.createSignedUrl(
      'audio',
      audioPath,
      expiresIn: _signedUrlTtlSeconds,
    );
    if (url == null) {
      throw const AppException('Track has no audio');
    }
    return url;
  }

  @override
  Future<Map<String, String>> getSignedAudioUrls(List<Track> tracks) async {
    _requireUserId();
    final eligible = <Track>[];
    final paths = <String>[];
    for (final track in tracks) {
      final audioPath = track.audioPath;
      if (audioPath != null && audioPath.trim().isNotEmpty) {
        eligible.add(track);
        paths.add(audioPath);
      }
    }
    if (eligible.isEmpty) return {};

    Map<String, String?> batch = const {};
    try {
      batch = await storage.createSignedUrls(
        'audio',
        paths,
        expiresIn: _signedUrlTtlSeconds,
      );
    } catch (_) {
      batch = const {};
    }

    final urls = <String, String>{};
    for (final track in eligible) {
      final signed = batch[track.audioPath!];
      if (signed != null && signed.isNotEmpty) {
        urls[track.videoId] = signed;
        continue;
      }
      try {
        urls[track.videoId] = await getSignedAudioUrl(track);
      } catch (_) {
        continue;
      }
    }
    return urls;
  }

  @override
  Future<List<Track>> getLikedTracks() async {
    final userId = _requireUserId();
    final likedIds = await remote.listLikedSongIds(userId);
    final rows = await remote.listTracks();
    final rowsById = <String, TrackRow>{for (final row in rows) row.id: row};
    final likedRows = <TrackRow>[];
    for (final id in likedIds) {
      final row = rowsById[id];
      if (row != null) likedRows.add(row);
    }
    final signedCovers = await _signCovers(likedRows);
    return [
      for (final row in likedRows)
        _toTrack(row, isLiked: true, signedCovers: signedCovers),
    ];
  }

  @override
  Future<void> setLiked(String trackId, bool liked) async {
    final userId = _requireUserId();
    if (liked) {
      await remote.insertLikedSong(userId, trackId);
    } else {
      await remote.deleteLikedSong(userId, trackId);
    }
  }

  Future<List<Track>> _mapRows(
    List<TrackRow> rows,
    Set<String> likedIds,
  ) async {
    final signedCovers = await _signCovers(rows);
    return [
      for (final row in rows)
        _toTrack(
          row,
          isLiked: likedIds.contains(row.id),
          signedCovers: signedCovers,
        ),
    ];
  }

  Future<Map<String, String?>> _signCovers(Iterable<TrackRow> rows) async {
    final paths = <String>{};
    for (final row in rows) {
      final coverPath = row.coverPath;
      if (coverPath != null && coverPath.trim().isNotEmpty) {
        paths.add(coverPath);
      }
    }
    if (paths.isEmpty) return const {};
    try {
      return await storage.createSignedUrls('covers', paths.toList());
    } catch (_) {
      return const {};
    }
  }

  Track _toTrack(
    TrackRow row, {
    required bool isLiked,
    required Map<String, String?> signedCovers,
  }) {
    return Track(
      videoId: row.id,
      title: row.title,
      artist: row.artist ?? '',
      album: row.album,
      durationMs: clampDurationMs(row.durationMs ?? 0),
      thumbnailUrl: row.coverPath == null ? null : signedCovers[row.coverPath],
      isLiked: isLiked,
      audioPath: row.audioPath,
      coverPath: row.coverPath,
      ownerId: row.userId,
    );
  }

  Future<void> _bestEffortRemove(String bucket, List<String> paths) async {
    try {
      await storage.remove(bucket, paths);
    } catch (_) {
      return;
    }
  }

  ({String extension, String contentType}) _resolveCoverFormat(
    String? rawExtension,
  ) {
    final normalized = (rawExtension ?? '').trim().toLowerCase().replaceFirst(
      _leadingDots,
      '',
    );
    switch (normalized) {
      case 'png':
        return (extension: 'png', contentType: 'image/png');
      case 'webp':
        return (extension: 'webp', contentType: 'image/webp');
      case 'jpg':
      case 'jpeg':
      default:
        return (extension: 'jpg', contentType: 'image/jpeg');
    }
  }
}
