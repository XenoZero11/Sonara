import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:sonara/core/providers.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/features/settings/data/shared_prefs_theme_repository.dart';
import 'package:sonara/features/settings/presentation/theme_providers.dart';

void main() {
  test('shared prefs repository reads default and persists storage key', () async {
    SharedPreferences.setMockInitialValues({});
    final prefs = await SharedPreferences.getInstance();
    final repo = SharedPreferencesThemeRepository(prefs);
    expect(repo.read(), AppTheme.youtubeMusic);
    await repo.save(AppTheme.darkNoRed);
    expect(prefs.getString('theme'), 'dark_no_red');
    expect(repo.read(), AppTheme.darkNoRed);
  });

  test('shared prefs repository falls back to default on unknown value', () async {
    SharedPreferences.setMockInitialValues({'theme': 'unknown_theme'});
    final prefs = await SharedPreferences.getInstance();
    final repo = SharedPreferencesThemeRepository(prefs);
    expect(repo.read(), AppTheme.youtubeMusic);
  });

  test('controller builds from stored theme and updates state and saves', () async {
    SharedPreferences.setMockInitialValues({'theme': 'dark_no_red'});
    final prefs = await SharedPreferences.getInstance();
    final container = ProviderContainer(
      overrides: [sharedPreferencesProvider.overrideWithValue(prefs)],
    );
    addTearDown(container.dispose);

    expect(container.read(themeControllerProvider), AppTheme.darkNoRed);

    await container
        .read(themeControllerProvider.notifier)
        .setTheme(AppTheme.youtubeMusic);
    expect(container.read(themeControllerProvider), AppTheme.youtubeMusic);
    expect(prefs.getString('theme'), 'youtube_music');
  });

  test('controller updates state and saves theme', () async {
    SharedPreferences.setMockInitialValues({});
    final prefs = await SharedPreferences.getInstance();
    final container = ProviderContainer(
      overrides: [sharedPreferencesProvider.overrideWithValue(prefs)],
    );
    addTearDown(container.dispose);

    expect(container.read(themeControllerProvider), AppTheme.youtubeMusic);

    await container
        .read(themeControllerProvider.notifier)
        .setTheme(AppTheme.darkNoRed);
    expect(container.read(themeControllerProvider), AppTheme.darkNoRed);
    expect(prefs.getString('theme'), 'dark_no_red');
  });
}
