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
  primary: Color(0xFF8AB4F8),
  onPrimary: Color(0xFF0A1A2F),
  primaryContainer: Color(0xFF1F3A5F),
  onPrimaryContainer: Color(0xFFD6E4FF),
  secondary: Color(0xFFB0C4DE),
  onSecondary: Color(0xFF0A1A2F),
  error: Color(0xFFF2B8B5),
  onError: Color(0xFF601410),
  surface: Color(0xFF14171A),
  onSurface: Color(0xFFE8EAED),
  surfaceContainerHighest: Color(0xFF262A2F),
  onSurfaceVariant: Color(0xFFAFB4BB),
  outline: Color(0xFF8A9099),
  // ignore: deprecated_member_use
  background: Color(0xFF101214),
  // ignore: deprecated_member_use
  onBackground: Color(0xFFE5E7EB),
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
      scaffoldBackgroundColor: const Color(0xFF101214),
    ),
  };
}
