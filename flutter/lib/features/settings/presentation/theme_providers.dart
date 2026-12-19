import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:sonara/core/providers.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/features/settings/data/shared_prefs_theme_repository.dart';
import 'package:sonara/features/settings/domain/theme_repository.dart';

final themeRepositoryProvider = Provider<ThemeRepository>(
  (ref) => SharedPreferencesThemeRepository(ref.watch(sharedPreferencesProvider)),
);

final themeControllerProvider =
    NotifierProvider<ThemeController, AppTheme>(ThemeController.new);

class ThemeController extends Notifier<AppTheme> {
  @override
  AppTheme build() => ref.watch(themeRepositoryProvider).read();

  Future<void> setTheme(AppTheme theme) async {
    state = theme;
    await ref.read(themeRepositoryProvider).save(theme);
  }
}
