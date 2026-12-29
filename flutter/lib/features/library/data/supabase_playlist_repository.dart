import 'dart:math';

import 'package:flutter/foundation.dart';
import 'package:uuid/uuid.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/supabase/gateways.dart';
import '../../../core/supabase/rows.dart';
import '../../../core/utils/formatters.dart';
import '../domain/playlist.dart';
import '../domain/playlist_repository.dart';
import '../domain/track.dart';

class SupabasePlaylistRepository implements PlaylistRepository {
  SupabasePlaylistRepository({
    required this.remote,
    required this.storage,
    required this.currentUserId,
    this.idGenerator,
  });

  static const int _signedUrlTtlSeconds = 3600;

  final PlaylistRemoteDataSource remote;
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
  Future<List<Playlist>> getPlaylists() async {
    final userId = _requireUserId();
    final rows = await remote.listPlaylists(userId);
    return [
      for (final row in rows)
        Playlist(
          playlistId: row.id,
          title: row.name,
          description: row.description,
          thumbnailUrl: null,
          trackCount: row.trackCount,
          isOwner: true,
        ),
    ];
  }

  @override
  Future<List<Track>> getPlaylistTracks(String playlistId) async {
    final userId = _requireUserId();
    final rows = await remote.listPlaylistTracks(userId, playlistId);
    final sorted = [...rows]..sort((a, b) => a.position.compareTo(b.position));
    final signedCovers = await _signCovers(sorted);
    return [
      for (final row in sorted) _toTrack(row.track, signedCovers: signedCovers),
    ];
  }

  @override
  Future<Playlist> createPlaylist(String name, String? description) async {
    final userId = _requireUserId();
    final trimmedName = name.trim();
    if (trimmedName.isEmpty) {
      throw const ValidationException('Playlist name is required');
    }
    final trimmedDescription = description?.trim();
    final normalizedDescription =
        (trimmedDescription == null || trimmedDescription.isEmpty)
        ? null
        : trimmedDescription;
    final playlistId = (idGenerator ?? const Uuid().v4)();
    await remote.insertPlaylist(
      id: playlistId,
      userId: userId,
      name: trimmedName,
      description: normalizedDescription,
    );
    return Playlist(
      playlistId: playlistId,
      title: trimmedName,
      description: normalizedDescription,
      thumbnailUrl: null,
      trackCount: 0,
      isOwner: true,
    );
  }

  @override
  Future<void> updatePlaylist(
    String playlistId,
    String name,
    String? description,
  ) async {
    final userId = _requireUserId();
    final trimmedName = name.trim();
    if (trimmedName.isEmpty) {
      throw const ValidationException('Playlist name is required');
    }
    final trimmedDescription = description?.trim();
    final normalizedDescription =
        (trimmedDescription == null || trimmedDescription.isEmpty)
        ? null
        : trimmedDescription;
    await remote.updatePlaylistRow(
      userId: userId,
      playlistId: playlistId,
      name: trimmedName,
      description: normalizedDescription,
    );
  }

  @override
  Future<void> deletePlaylist(String playlistId) async {
    final userId = _requireUserId();
    await remote.deletePlaylistRow(userId, playlistId);
  }

  @override
  Future<void> addTrack(String playlistId, String trackId) async {
    final userId = _requireUserId();
    final rows = await remote.listPlaylistTracks(userId, playlistId);
    if (rows.any((row) => row.trackId == trackId)) return;
    final nextPosition =
        (rows.isEmpty ? -1 : rows.map((row) => row.position).reduce(max)) + 1;
    await remote.insertPlaylistTrack(playlistId, trackId, nextPosition);
  }

  @override
  Future<void> removeTrack(String playlistId, String trackId) async {
    final userId = _requireUserId();
    await remote.deletePlaylistTrack(playlistId, trackId);
    try {
      final remaining = await remote.listPlaylistTracks(userId, playlistId);
      final sorted = [...remaining]
        ..sort((a, b) => a.position.compareTo(b.position));
      for (var index = 0; index < sorted.length; index++) {
        await remote.updatePlaylistTrackPosition(
          playlistId,
          sorted[index].trackId,
          index,
        );
      }
    } catch (_) {
      // Best-effort position densification; deletion already succeeded.
    }
  }

  @override
  Future<void> reorderTracks(
    String playlistId,
    List<String> orderedTrackIds,
  ) async {
    final userId = _requireUserId();
    final rows = await remote.listPlaylistTracks(userId, playlistId);
    final currentIds = rows.map((row) => row.trackId).toSet();
    final orderedIds = orderedTrackIds.toSet();
    if (orderedTrackIds.length != rows.length ||
        orderedIds.length != rows.length ||
        !setEquals(orderedIds, currentIds)) {
      throw const ValidationException(
        'Track order does not match playlist tracks',
      );
    }
    for (var index = 0; index < orderedTrackIds.length; index++) {
      await remote.updatePlaylistTrackPosition(
        playlistId,
        orderedTrackIds[index],
        index,
      );
    }
  }

  Future<Map<String, String?>> _signCovers(
    List<PlaylistTrackRow> rows,
  ) async {
    final paths = <String>{};
    for (final row in rows) {
      final coverPath = row.track.coverPath;
      if (coverPath != null && coverPath.trim().isNotEmpty) {
        paths.add(coverPath);
      }
    }
    if (paths.isEmpty) return const {};
    try {
      return await storage.createSignedUrls(
        'covers',
        paths.toList(),
        expiresIn: _signedUrlTtlSeconds,
      );
    } catch (_) {
      return const {};
    }
  }

  Track _toTrack(
    TrackRow row, {
    required Map<String, String?> signedCovers,
  }) {
    return Track(
      videoId: row.id,
      title: row.title,
      artist: row.artist ?? '',
      album: row.album,
      durationMs: clampDurationMs(row.durationMs ?? 0),
      thumbnailUrl: row.coverPath == null ? null : signedCovers[row.coverPath],
      isLiked: false,
      audioPath: row.audioPath,
      coverPath: row.coverPath,
      ownerId: row.userId,
    );
  }
}
