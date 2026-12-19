import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import 'package:sonara/core/router/app_router.dart';
import 'package:sonara/core/theme/app_theme_data.dart';
import 'package:sonara/features/settings/presentation/theme_providers.dart';

class SonaraApp extends ConsumerWidget {
  const SonaraApp({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = ref.watch(themeControllerProvider);
    final router = ref.watch(routerProvider);
    return MaterialApp.router(
      title: 'Sonara',
      debugShowCheckedModeBanner: false,
      theme: buildThemeData(theme),
      routerConfig: router,
    );
  }
}
