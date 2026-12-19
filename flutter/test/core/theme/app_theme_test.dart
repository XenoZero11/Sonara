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

  test('darkNoRed theme pins Kotlin blue scheme', () {
    final t = buildThemeData(AppTheme.darkNoRed);
    expect(t.colorScheme.primary, const Color(0xFF8AB4F8));
    expect(t.colorScheme.onPrimary, const Color(0xFF0A1A2F));
    expect(t.colorScheme.secondary, const Color(0xFFB0C4DE));
    expect(t.colorScheme.surface, const Color(0xFF14171A));
    expect(t.scaffoldBackgroundColor, const Color(0xFF101214));
    expect(t.colorScheme.onSurface, const Color(0xFFE8EAED));
    expect(t.colorScheme.onSurfaceVariant, const Color(0xFFAFB4BB));
    expect(t.colorScheme.outline, const Color(0xFF8A9099));
  });
}
