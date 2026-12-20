import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/config/supabase_config.dart';
import 'package:sonara/main.dart';

void main() {
  test('trims values and reports missing fields', () {
    final config = const SupabaseConfig(
      url: ' https://x.supabase.co ',
      anonKey: ' key ',
    ).trimmed();
    expect(config.url, 'https://x.supabase.co');
    expect(config.anonKey, 'key');
    expect(config.isConfigured, isTrue);
  });

  test('bootstrap resolves whitespace-padded config to trimmed values', () {
    final config = resolveSupabaseConfig(
      const SupabaseConfig(url: ' https://x.supabase.co\n', anonKey: ' key\n'),
    );
    expect(config.url, 'https://x.supabase.co');
    expect(config.anonKey, 'key');
    expect(config.isConfigured, isTrue);
  });

  test('missingFields lists SUPABASE_URL and SUPABASE_ANON_KEY when blank', () {
    const config = SupabaseConfig(url: '', anonKey: '  ');
    expect(config.missingFields(), ['SUPABASE_URL', 'SUPABASE_ANON_KEY']);
    expect(config.isConfigured, isFalse);
  });
}
