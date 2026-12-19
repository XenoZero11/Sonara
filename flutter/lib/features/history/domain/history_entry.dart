import '../../library/domain/track.dart';

/// A single playback-history row: a [Track] plus the instant it was played.
/// `playedAt` is an ISO-8601 string so it survives JSON round-trips to the
/// Supabase `playback_history` table without custom serialization.
class HistoryEntry {
  const HistoryEntry({required this.track, required this.playedAt});

  final Track track;
  final String playedAt;
}
