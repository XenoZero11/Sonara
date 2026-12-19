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
