import 'package:flutter/foundation.dart' show kIsWeb;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:just_audio_background/just_audio_background.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

import 'package:sonara/app.dart';
import 'package:sonara/core/config/supabase_config.dart';
import 'package:sonara/core/providers.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final prefs = await SharedPreferences.getInstance();
  final config = resolveSupabaseConfig(SupabaseConfig.fromEnvironment());
  if (config.isConfigured) {
    await Supabase.initialize(url: config.url, publishableKey: config.anonKey);
  }
  if (!kIsWeb) {
    await JustAudioBackground.init(
      androidNotificationChannelId: 'com.sonara.app.channel.playback',
      androidNotificationChannelName: 'Playback',
      androidNotificationOngoing: true,
    );
  }
  runApp(
    ProviderScope(
      overrides: [
        sharedPreferencesProvider.overrideWithValue(prefs),
        supabaseConfigProvider.overrideWithValue(config),
      ],
      child: const SonaraApp(),
    ),
  );
}

/// Normalizes the build-time Supabase config before initialization and use.
SupabaseConfig resolveSupabaseConfig(SupabaseConfig config) => config.trimmed();
