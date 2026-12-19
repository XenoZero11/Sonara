import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/errors/friendly_error.dart';
import '../../../core/providers.dart';
import '../../../core/supabase/supabase_gateways.dart';
import '../../auth/presentation/auth_providers.dart';
import '../../library/presentation/library_providers.dart';
import '../data/supabase_history_repository.dart';
import '../domain/history_entry.dart';
import '../domain/history_repository.dart';

final historyRepositoryProvider = Provider<HistoryRepository>((ref) {
  final client = ref.watch(supabaseClientProvider);
  return SupabaseHistoryRepository(
    remote: SupabaseHistoryRemoteDataSource(client),
    trackRepository: ref.watch(trackRepositoryProvider),
    currentUserId: () =>
        ref.read(sessionControllerProvider.notifier).currentUserId,
  );
});

class HistoryController extends AsyncNotifier<List<HistoryEntry>> {
  Future<List<HistoryEntry>> _load() async {
    try {
      return await ref.read(historyRepositoryProvider).getRecent();
    } catch (error) {
      throw AppException(
        friendlyErrorMessage(error, fallback: 'Could not load your history.'),
      );
    }
  }

  @override
  Future<List<HistoryEntry>> build() => _load();

  Future<void> refresh() async {
    final next = await AsyncValue.guard<List<HistoryEntry>>(_load);
    if (!ref.mounted) return;
    state = next;
  }
}

final historyControllerProvider =
    AsyncNotifierProvider<HistoryController, List<HistoryEntry>>(
      HistoryController.new,
      retry: (_, _) => null,
    );
