import 'package:material_ui/material_ui.dart';

import 'package:sonara/core/theme/app_theme.dart';

const _youtubeMusicColors = ColorScheme(
  brightness: Brightness.dark,
  primary: Color(0xFFFF0000),
  onPrimary: Color(0xFFFFFFFF),
  primaryContainer: Color(0xFF5C0000),
  onPrimaryContainer: Color(0xFFFFDAD6),
  secondary: Color(0xFFFF5252),
  onSecondary: Color(0xFF000000),
  error: Color(0xFFF2B8B5),
  onError: Color(0xFF601410),
  surface: Color(0xFF121212),
  onSurface: Color(0xFFF1F1F1),
  surfaceContainerHighest: Color(0xFF282828),
  onSurfaceVariant: Color(0xFFB3B3B3),
  outline: Color(0xFF8E8E8E),
  // ignore: deprecated_member_use
  background: Color(0xFF121212),
  // ignore: deprecated_member_use
  onBackground: Color(0xFFF1F1F1),
);

const _darkNoRedColors = ColorScheme(
  brightness: Brightness.dark,
  primary: Color(0xFF3B82F6),
  onPrimary: Color(0xFFFFFFFF),
  primaryContainer: Color(0xFF172554),
  onPrimaryContainer: Color(0xFFBFDBFE),
  secondary: Color(0xFF60A5FA),
  onSecondary: Color(0xFF08111F),
  error: Color(0xFFF2B8B5),
  onError: Color(0xFF601410),
  surface: Color(0xFF0F1624),
  onSurface: Color(0xFFF1F5F9),
  surfaceContainerHighest: Color(0xFF1B263B),
  onSurfaceVariant: Color(0xFF94A3B8),
  outline: Color(0xFF475569),
  // ignore: deprecated_member_use
  background: Color(0xFF0B0F19),
  // ignore: deprecated_member_use
  onBackground: Color(0xFFF1F5F9),
);

/// Builds the Material 3 dark theme for [theme].
ThemeData buildThemeData(AppTheme theme) {
  return switch (theme) {
    AppTheme.youtubeMusic => ThemeData(
      useMaterial3: true,
      brightness: Brightness.dark,
      colorScheme: _youtubeMusicColors,
      scaffoldBackgroundColor: const Color(0xFF121212),
    ),
    AppTheme.darkNoRed => ThemeData(
      useMaterial3: true,
      brightness: Brightness.dark,
      colorScheme: _darkNoRedColors,
      scaffoldBackgroundColor: const Color(0xFF0B0F19),
    ),
  };
}
