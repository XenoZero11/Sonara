import 'package:sonara/core/theme/app_theme.dart';

/// Persists and restores the selected application theme.
abstract class ThemeRepository {
  AppTheme read();

  Future<void> save(AppTheme theme);
}
