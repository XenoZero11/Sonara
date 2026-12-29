import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show ProviderBase;
import 'package:shared_preferences/shared_preferences.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

import 'package:sonara/core/config/supabase_config.dart';

/// Overridden in `main` with the instance loaded before `runApp`.
final sharedPreferencesProvider = Provider<SharedPreferences>((ref) {
  throw UnimplementedError(
    'sharedPreferencesProvider must be overridden before use.',
  );
});

final supabaseConfigProvider = Provider<SupabaseConfig>(
  (ref) => SupabaseConfig.fromEnvironment(),
);

final supabaseClientProvider = Provider<SupabaseClient>(
  (ref) => Supabase.instance.client,
);

/// Returns true if [provider] currently has an active element in [ref]'s
/// container, avoiding instantiating unrelated providers during cross-feature
/// synchronization or unit tests.
bool isProviderActive(Ref ref, ProviderBase<Object?> provider) {
  // Riverpod 3.5.0 deprecated `exists` in favor of `provider.exist`, which is
  // not yet exposed on `NotifierProvider`/`AsyncNotifierProvider`.
  // ignore: deprecated_member_use
  return ref.exists(provider);
}
