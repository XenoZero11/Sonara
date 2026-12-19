import 'history_entry.dart';

abstract class HistoryRepository {
  Future<void> recordPlay(String trackId);
  Future<List<HistoryEntry>> getRecent({int limit = 100});
}
