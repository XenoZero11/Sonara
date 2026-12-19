import '../../../core/errors/app_exception.dart';
import '../../../core/supabase/gateways.dart';
import '../../library/domain/track_repository.dart';
import '../domain/history_entry.dart';
import '../domain/history_repository.dart';

class SupabaseHistoryRepository implements HistoryRepository {
  SupabaseHistoryRepository({
    required this.remote,
    required this.trackRepository,
    required this.currentUserId,
  });

  final HistoryRemoteDataSource remote;
  final TrackRepository trackRepository;
  final String? Function() currentUserId;

  @override
  Future<void> recordPlay(String trackId) async {
    final userId = currentUserId();
    if (userId == null) return;
    try {
      await remote.insertPlayHistory(userId, trackId);
    } catch (_) {
      // Playback history is non-critical; failures must not interrupt playback.
    }
  }

  @override
  Future<List<HistoryEntry>> getRecent({int limit = 100}) async {
    final userId = currentUserId();
    if (userId == null) {
      throw const ValidationException('Not signed in');
    }
    final effectiveLimit = limit.clamp(1, 100);
    final rows = await remote.listPlayHistory(userId, effectiveLimit);
    final tracks = await trackRepository.getTracks();
    final byId = {for (final track in tracks) track.videoId: track};
    return [
      for (final row in rows)
        if (byId.containsKey(row.trackId))
          HistoryEntry(track: byId[row.trackId]!, playedAt: row.playedAt),
    ];
  }
}
