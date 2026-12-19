import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sonara/app.dart';
import 'package:sonara/core/theme/app_theme.dart';

void main() {
  testWidgets('SonaraApp renders Sonara with the given theme', (
    tester,
  ) async {
    await tester.pumpWidget(const SonaraApp(theme: AppTheme.youtubeMusic));
    expect(find.text('Sonara'), findsOneWidget);
    final materialApp = tester.widget<MaterialApp>(find.byType(MaterialApp));
    expect(materialApp.theme!.colorScheme.primary, const Color(0xFFFF0000));
  });
}
