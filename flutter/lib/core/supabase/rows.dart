/// Row shapes for the Supabase tables in `supabase/migrations/0001_init.sql`.
///
/// `*Row` types mirror what PostgREST returns (including DB-generated columns).
class TrackRow {
  const TrackRow({
    required this.id,
    required this.userId,
    required this.title,
    this.artist,
    this.album,
    this.durationMs,
    this.audioPath,
    this.coverPath,
  });

  final String id;
  final String userId;
  final String title;
  final String? artist;
  final String? album;
  final int? durationMs;
  final String? audioPath;
  final String? coverPath;

  factory TrackRow.fromMap(Map<String, dynamic> map) {
    final rawDuration = map['duration_ms'];
    return TrackRow(
      id: map['id']?.toString() ?? '',
      userId: map['user_id']?.toString() ?? '',
      title: map['title']?.toString() ?? '',
      artist: map['artist']?.toString(),
      album: map['album']?.toString(),
      durationMs: rawDuration is num ? rawDuration.toInt() : null,
      audioPath: map['audio_path']?.toString(),
      coverPath: map['cover_path']?.toString(),
    );
  }

  Map<String, dynamic> toInsertMap() {
    return {
      'id': id,
      'user_id': userId,
      'title': title,
      'artist': artist,
      'album': album,
      'duration_ms': durationMs,
      'audio_path': audioPath,
      'cover_path': coverPath,
    };
  }
}

class PlaylistRow {
  const PlaylistRow({
    required this.id,
    required this.userId,
    required this.name,
    this.description,
    this.trackCount = 0,
  });

  final String id;
  final String userId;
  final String name;
  final String? description;
  final int trackCount;

  factory PlaylistRow.fromMap(Map<String, dynamic> map) {
    return PlaylistRow(
      id: map['id']?.toString() ?? '',
      userId: map['user_id']?.toString() ?? '',
      name: map['name']?.toString() ?? '',
      description: map['description']?.toString(),
      trackCount: _parseTrackCount(map),
    );
  }
}

int _parseTrackCount(Map<String, dynamic> map) {
  final direct = map['track_count'];
  final directInt = _asInt(direct);
  if (directInt != null) return directInt;

  final nested = map['playlist_tracks'];
  if (nested is List && nested.isNotEmpty) {
    final first = nested.first;
    if (first is Map) return _asInt(first['count']) ?? 0;
    return _asInt(first) ?? 0;
  }
  if (nested is Map) return _asInt(nested['count']) ?? 0;
  return _asInt(nested) ?? 0;
}

int? _asInt(Object? value) {
  if (value is num) return value.toInt();
  if (value is String) return int.tryParse(value);
  return null;
}

class PlaylistTrackRow {
  const PlaylistTrackRow({required this.position, required this.track});

  final int position;
  final TrackRow track;

  String get trackId => track.id;

  factory PlaylistTrackRow.fromMap(Map<String, dynamic> map) {
    final rawTrack = map['track'];
    final trackMap = rawTrack is Map
        ? Map<String, dynamic>.from(rawTrack)
        : const <String, dynamic>{};
    return PlaylistTrackRow(
      position: _asInt(map['position']) ?? 0,
      track: TrackRow.fromMap(trackMap),
    );
  }
}

class HistoryRow {
  const HistoryRow({required this.trackId, required this.playedAt});

  final String trackId;
  final String playedAt;

  factory HistoryRow.fromMap(Map<String, dynamic> map) {
    return HistoryRow(
      trackId: map['track_id']?.toString() ?? '',
      playedAt: map['played_at']?.toString() ?? '',
    );
  }
}
