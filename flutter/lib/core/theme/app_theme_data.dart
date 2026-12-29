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
  secondaryContainer: Color(0xFF3A1A1A),
  onSecondaryContainer: Color(0xFFFFDAD6),
  error: Color(0xFFF2B8B5),
  onError: Color(0xFF601410),
  errorContainer: Color(0xFF5C1714),
  onErrorContainer: Color(0xFFFFDAD6),
  surface: Color(0xFF121212),
  onSurface: Color(0xFFF1F1F1),
  surfaceContainerLowest: Color(0xFF0C0C0C),
  surfaceContainerLow: Color(0xFF171717),
  surfaceContainer: Color(0xFF1C1C1C),
  surfaceContainerHigh: Color(0xFF222222),
  surfaceContainerHighest: Color(0xFF282828),
  onSurfaceVariant: Color(0xFFB3B3B3),
  outline: Color(0xFF8E8E8E),
  outlineVariant: Color(0xFF2E2E2E),
  inverseSurface: Color(0xFFF1F1F1),
  onInverseSurface: Color(0xFF1A1A1A),
  inversePrimary: Color(0xFFB91C1C),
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
  secondaryContainer: Color(0xFF172554),
  onSecondaryContainer: Color(0xFFDBEAFE),
  error: Color(0xFFF2B8B5),
  onError: Color(0xFF601410),
  errorContainer: Color(0xFF5C1714),
  onErrorContainer: Color(0xFFFFDAD6),
  surface: Color(0xFF0F1624),
  onSurface: Color(0xFFF1F5F9),
  surfaceContainerLowest: Color(0xFF080C14),
  surfaceContainerLow: Color(0xFF121A2B),
  surfaceContainer: Color(0xFF162033),
  surfaceContainerHigh: Color(0xFF1A253B),
  surfaceContainerHighest: Color(0xFF1B263B),
  onSurfaceVariant: Color(0xFF94A3B8),
  outline: Color(0xFF475569),
  outlineVariant: Color(0xFF243247),
  inverseSurface: Color(0xFFF1F5F9),
  onInverseSurface: Color(0xFF0F1624),
  inversePrimary: Color(0xFF1D4ED8),
  // ignore: deprecated_member_use
  background: Color(0xFF0B0F19),
  // ignore: deprecated_member_use
  onBackground: Color(0xFFF1F5F9),
);

/// Builds the Material 3 dark theme for [theme].
ThemeData buildThemeData(AppTheme theme) {
  final isRed = theme == AppTheme.youtubeMusic;
  final colors = isRed ? _youtubeMusicColors : _darkNoRedColors;
  final scaffoldBg = isRed ? const Color(0xFF121212) : const Color(0xFF0B0F19);
  final readableAccent = isRed
      ? const Color(0xFFFF6B6B)
      : const Color(0xFF60A5FA);

  return ThemeData(
    useMaterial3: true,
    brightness: Brightness.dark,
    colorScheme: colors,
    scaffoldBackgroundColor: scaffoldBg,
    dividerTheme: DividerThemeData(
      color: colors.outlineVariant,
      thickness: 1,
    ),
    tabBarTheme: TabBarThemeData(
      dividerColor: colors.outlineVariant,
      labelColor: readableAccent,
      unselectedLabelColor: colors.onSurfaceVariant,
      indicatorColor: colors.primary,
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        foregroundColor: readableAccent,
        side: BorderSide(color: colors.outline),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        foregroundColor: readableAccent,
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      floatingLabelStyle: TextStyle(color: readableAccent),
      enabledBorder: UnderlineInputBorder(
        borderSide: BorderSide(color: colors.outline),
      ),
      focusedBorder: UnderlineInputBorder(
        borderSide: BorderSide(color: readableAccent, width: 2),
      ),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: colors.surfaceContainerHigh,
      showDragHandle: true,
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: colors.surfaceContainerHigh,
    ),
  );
}
