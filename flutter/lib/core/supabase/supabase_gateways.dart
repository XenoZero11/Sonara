import 'dart:typed_data';

import 'package:supabase_flutter/supabase_flutter.dart';

import '../utils/formatters.dart';
import 'gateways.dart';
import 'rows.dart';

class SupabaseTrackRemoteDataSource implements TrackRemoteDataSource {
  SupabaseTrackRemoteDataSource(this._client);

  final SupabaseClient _client;

  @override
  Future<List<TrackRow>> listTracks(String userId) async {
    final data = await _client
        .from('tracks')
        .select()
        .eq('user_id', userId)
        .order('created_at', ascending: false);
    return data.map(TrackRow.fromMap).toList();
  }

  @override
  Future<List<TrackRow>> searchTracks(String userId, String pattern) async {
    final data = await _client
        .from('tracks')
        .select()
        .eq('user_id', userId)
        .or(buildSearchFilter(pattern))
        .order('created_at', ascending: false);
    return data.map(TrackRow.fromMap).toList();
  }

  @override
  Future<List<String>> listLikedSongIds(String userId) async {
    final data = await _client
        .from('liked_songs')
        .select('track_id')
        .eq('user_id', userId)
        .order('liked_at', ascending: false);
    return [
      for (final row in data)
        if (row['track_id'] != null) row['track_id'].toString(),
    ];
  }

  @override
  Future<void> insertTrack(TrackRow row) async {
    await _client.from('tracks').insert(row.toInsertMap());
  }

  @override
  Future<void> deleteTrackRow(String userId, String trackId) async {
    await _client
        .from('tracks')
        .delete()
        .eq('user_id', userId)
        .eq('id', trackId);
  }

  @override
  Future<void> insertLikedSong(String userId, String trackId) async {
    await _client.from('liked_songs').upsert({
      'user_id': userId,
      'track_id': trackId,
    }, ignoreDuplicates: true);
  }

  @override
  Future<void> deleteLikedSong(String userId, String trackId) async {
    await _client
        .from('liked_songs')
        .delete()
        .eq('user_id', userId)
        .eq('track_id', trackId);
  }
}

class SupabaseStorageGateway implements StorageGateway {
  SupabaseStorageGateway(this._client);

  final SupabaseClient _client;

  @override
  Future<void> upload({
    required String bucket,
    required String path,
    required Uint8List bytes,
    required String contentType,
  }) async {
    await _client.storage
        .from(bucket)
        .uploadBinary(
          path,
          bytes,
          fileOptions: FileOptions(contentType: contentType, upsert: false),
        );
  }

  @override
  Future<String?> createSignedUrl(
    String bucket,
    String path, {
    int expiresIn = 3600,
  }) async {
    try {
      return await _client.storage
          .from(bucket)
          .createSignedUrl(path, expiresIn);
    } catch (_) {
      return null;
    }
  }

  @override
  Future<Map<String, String?>> createSignedUrls(
    String bucket,
    List<String> paths, {
    int expiresIn = 3600,
  }) async {
    final results = await _client.storage
        .from(bucket)
        .createSignedUrlsResult(paths, expiresIn);
    final signed = <String, String?>{};
    for (final result in results) {
      if (result is SignedUrlSuccess) {
        signed[result.path] = result.signedUrl;
      }
    }
    return signed;
  }

  @override
  Future<void> remove(String bucket, List<String> paths) async {
    await _client.storage.from(bucket).remove(paths);
  }
}
