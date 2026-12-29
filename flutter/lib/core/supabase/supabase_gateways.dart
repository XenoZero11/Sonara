import 'dart:typed_data';

import 'package:supabase_flutter/supabase_flutter.dart';

import '../utils/formatters.dart';
import 'gateways.dart';
import 'rows.dart';

class SupabaseTrackRemoteDataSource implements TrackRemoteDataSource {
  SupabaseTrackRemoteDataSource(this._client);

  final SupabaseClient _client;

  @override
  Future<List<TrackRow>> listTracks() async {
    final data = await _client
        .from('tracks')
        .select()
        .order('created_at', ascending: false);
    return data.map(TrackRow.fromMap).toList();
  }

  @override
  Future<List<TrackRow>> searchTracks(String pattern) async {
    final data = await _client
        .from('tracks')
        .select()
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

class SupabasePlaylistRemoteDataSource implements PlaylistRemoteDataSource {
  SupabasePlaylistRemoteDataSource(this._client);

  final SupabaseClient _client;

  @override
  Future<List<PlaylistRow>> listPlaylists(String userId) async {
    final data = await _client
        .from('playlists')
        .select('*, playlist_tracks(count)')
        .eq('user_id', userId)
        .order('created_at', ascending: false);
    return data.map(PlaylistRow.fromMap).toList();
  }

  @override
  Future<List<PlaylistTrackRow>> listPlaylistTracks(
    String userId,
    String playlistId,
  ) async {
    final data = await _client
        .from('playlist_tracks')
        .select('position, track_id, tracks(*)')
        .eq('playlist_id', playlistId)
        .order('position', ascending: true);
    final result = <PlaylistTrackRow>[];
    for (final row in data) {
      final trackMap = _extractTrack(row['tracks']);
      final id = trackMap['id']?.toString() ?? '';
      if (id.isEmpty) continue;
      result.add(
        PlaylistTrackRow.fromMap({
          'position': row['position'],
          'track': trackMap,
        }),
      );
    }
    return result;
  }

  Map<String, dynamic> _extractTrack(Object? raw) {
    if (raw is Map) return Map<String, dynamic>.from(raw);
    if (raw is List && raw.isNotEmpty && raw.first is Map) {
      return Map<String, dynamic>.from(raw.first as Map);
    }
    return const <String, dynamic>{};
  }

  @override
  Future<void> insertPlaylist({
    required String id,
    required String userId,
    required String name,
    String? description,
  }) async {
    await _client.from('playlists').insert({
      'id': id,
      'user_id': userId,
      'name': name,
      'description': description,
    });
  }

  @override
  Future<void> updatePlaylistRow({
    required String userId,
    required String playlistId,
    required String name,
    String? description,
  }) async {
    await _client
        .from('playlists')
        .update({
          'name': name,
          'description': description,
          'updated_at': DateTime.now().toUtc().toIso8601String(),
        })
        .eq('user_id', userId)
        .eq('id', playlistId);
  }

  @override
  Future<void> deletePlaylistRow(String userId, String playlistId) async {
    await _client
        .from('playlists')
        .delete()
        .eq('user_id', userId)
        .eq('id', playlistId);
  }

  @override
  Future<void> insertPlaylistTrack(
    String playlistId,
    String trackId,
    int position,
  ) async {
    await _client.from('playlist_tracks').upsert(
      {
        'playlist_id': playlistId,
        'track_id': trackId,
        'position': position,
      },
      onConflict: 'playlist_id,track_id',
      ignoreDuplicates: true,
    );
  }

  @override
  Future<void> deletePlaylistTrack(String playlistId, String trackId) async {
    await _client
        .from('playlist_tracks')
        .delete()
        .eq('playlist_id', playlistId)
        .eq('track_id', trackId);
  }

  @override
  Future<void> updatePlaylistTrackPosition(
    String playlistId,
    String trackId,
    int position,
  ) async {
    await _client
        .from('playlist_tracks')
        .update({'position': position})
        .eq('playlist_id', playlistId)
        .eq('track_id', trackId);
  }
}

class SupabaseHistoryRemoteDataSource implements HistoryRemoteDataSource {
  SupabaseHistoryRemoteDataSource(this._client);

  final SupabaseClient _client;

  @override
  Future<void> insertPlayHistory(String userId, String trackId) async {
    await _client.from('play_history').insert({
      'user_id': userId,
      'track_id': trackId,
    });
  }

  @override
  Future<List<HistoryRow>> listPlayHistory(String userId, int limit) async {
    final data = await _client
        .from('play_history')
        .select('track_id, played_at')
        .eq('user_id', userId)
        .order('played_at', ascending: false)
        .limit(limit);
    return data.map(HistoryRow.fromMap).toList();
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
    if (paths.isEmpty) return const {};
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
