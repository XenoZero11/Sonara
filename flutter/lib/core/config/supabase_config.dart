/// Supabase configuration sourced from `--dart-define-from-file`.
class SupabaseConfig {
  const SupabaseConfig({required this.url, required this.anonKey});

  /// Reads `SUPABASE_URL` and `SUPABASE_ANON_KEY` provided at build time.
  factory SupabaseConfig.fromEnvironment() {
    return const SupabaseConfig(
      url: String.fromEnvironment('SUPABASE_URL'),
      anonKey: String.fromEnvironment('SUPABASE_ANON_KEY'),
    );
  }

  final String url;
  final String anonKey;

  /// Returns a copy with surrounding whitespace removed.
  SupabaseConfig trimmed() {
    return SupabaseConfig(url: url.trim(), anonKey: anonKey.trim());
  }

  /// Field names that are blank, in `SUPABASE_URL` / `SUPABASE_ANON_KEY` order.
  List<String> missingFields() {
    final missing = <String>[];
    if (url.trim().isEmpty) {
      missing.add('SUPABASE_URL');
    }
    if (anonKey.trim().isEmpty) {
      missing.add('SUPABASE_ANON_KEY');
    }
    return missing;
  }

  bool get isConfigured => missingFields().isEmpty;
}

const kSupabaseNotConfiguredMessage =
    'Supabase is not configured. Add config/supabase.json and rebuild.';
