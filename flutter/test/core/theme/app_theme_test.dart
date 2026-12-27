import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/theme/app_theme_data.dart';

void main() {
  test('fromStorage defaults to youtube_music and parses dark_no_red', () {
    expect(AppTheme.fromStorage(null), AppTheme.youtubeMusic);
    expect(AppTheme.fromStorage('dark_no_red'), AppTheme.darkNoRed);
    expect(AppTheme.fromStorage('nope'), AppTheme.youtubeMusic);
  });

  test('youtubeMusic theme pins Kotlin brand colors', () {
    final t = buildThemeData(AppTheme.youtubeMusic);
    expect(t.brightness, Brightness.dark);
    expect(t.useMaterial3, isTrue);
    expect(t.colorScheme.primary, const Color(0xFFFF0000));
    expect(t.colorScheme.onPrimary, const Color(0xFFFFFFFF));
    expect(t.colorScheme.secondary, const Color(0xFFFF5252));
    expect(t.colorScheme.surface, const Color(0xFF121212));
    expect(t.scaffoldBackgroundColor, const Color(0xFF121212));
    expect(t.colorScheme.onSurface, const Color(0xFFF1F1F1));
    expect(t.colorScheme.onSurfaceVariant, const Color(0xFFB3B3B3));
    expect(t.colorScheme.outline, const Color(0xFF8E8E8E));
  });

  test('darkNoRed theme pins midnight sapphire blue scheme', () {
    final t = buildThemeData(AppTheme.darkNoRed);
    expect(t.colorScheme.primary, const Color(0xFF3B82F6));
    expect(t.colorScheme.onPrimary, const Color(0xFFFFFFFF));
    expect(t.colorScheme.secondary, const Color(0xFF60A5FA));
    expect(t.colorScheme.surface, const Color(0xFF0F1624));
    expect(t.scaffoldBackgroundColor, const Color(0xFF0B0F19));
    expect(t.colorScheme.onSurface, const Color(0xFFF1F5F9));
    expect(t.colorScheme.onSurfaceVariant, const Color(0xFF94A3B8));
    expect(t.colorScheme.outline, const Color(0xFF475569));
  });
}
