import 'package:shared_preferences/shared_preferences.dart';

import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/features/settings/domain/theme_repository.dart';

class SharedPreferencesThemeRepository implements ThemeRepository {
  SharedPreferencesThemeRepository(this._prefs);

  static const String storageKey = 'theme';

  final SharedPreferences _prefs;

  @override
  AppTheme read() => AppTheme.fromStorage(_prefs.getString(storageKey));

  @override
  Future<void> save(AppTheme theme) =>
      _prefs.setString(storageKey, theme.storageKey);
}
