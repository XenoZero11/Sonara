import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/providers.dart';
import '../../../core/supabase/supabase_gateways.dart';
import '../../auth/presentation/auth_providers.dart';
import '../../library/presentation/library_providers.dart';
import '../data/supabase_history_repository.dart';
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
