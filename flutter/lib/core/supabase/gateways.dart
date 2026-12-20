import 'dart:typed_data';

import 'rows.dart';

abstract class TrackRemoteDataSource {
  Future<List<TrackRow>> listTracks(String userId);
  Future<List<TrackRow>> searchTracks(String userId, String pattern);
  Future<List<String>> listLikedSongIds(String userId);
  Future<void> insertTrack(TrackRow row);
  Future<void> deleteTrackRow(String userId, String trackId);
  Future<void> insertLikedSong(String userId, String trackId);
  Future<void> deleteLikedSong(String userId, String trackId);
}

abstract class PlaylistRemoteDataSource {
  Future<List<PlaylistRow>> listPlaylists(String userId);
  Future<List<PlaylistTrackRow>> listPlaylistTracks(
    String userId,
    String playlistId,
  );
  Future<void> insertPlaylist({
    required String id,
    required String userId,
    required String name,
    String? description,
  });
  Future<void> updatePlaylistRow({
    required String userId,
    required String playlistId,
    required String name,
    String? description,
  });
  Future<void> deletePlaylistRow(String userId, String playlistId);
  Future<void> insertPlaylistTrack(
    String playlistId,
    String trackId,
    int position,
  );
  Future<void> deletePlaylistTrack(String playlistId, String trackId);
  Future<void> updatePlaylistTrackPosition(
    String playlistId,
    String trackId,
    int position,
  );
}

abstract class HistoryRemoteDataSource {
  Future<void> insertPlayHistory(String userId, String trackId);
  Future<List<HistoryRow>> listPlayHistory(String userId, int limit);
}

abstract class StorageGateway {
  Future<void> upload({
    required String bucket,
    required String path,
    required Uint8List bytes,
    required String contentType,
  });
  Future<String?> createSignedUrl(
    String bucket,
    String path, {
    int expiresIn = 3600,
  });
  Future<Map<String, String?>> createSignedUrls(
    String bucket,
    List<String> paths, {
    int expiresIn = 3600,
  });
  Future<void> remove(String bucket, List<String> paths);
}
