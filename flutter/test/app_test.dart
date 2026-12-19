import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:sonara/app.dart';
import 'package:sonara/core/providers.dart';

void main() {
  testWidgets('SonaraApp renders Sonara with the default theme', (tester) async {
    SharedPreferences.setMockInitialValues({});
    final prefs = await SharedPreferences.getInstance();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [sharedPreferencesProvider.overrideWithValue(prefs)],
        child: const SonaraApp(),
      ),
    );
    expect(find.text('Sonara'), findsOneWidget);
    final materialApp = tester.widget<MaterialApp>(find.byType(MaterialApp));
    expect(materialApp.theme!.colorScheme.primary, const Color(0xFFFF0000));
  });

  testWidgets('SonaraApp uses the persisted theme on the first frame', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({'theme': 'dark_no_red'});
    final prefs = await SharedPreferences.getInstance();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [sharedPreferencesProvider.overrideWithValue(prefs)],
        child: const SonaraApp(),
      ),
    );
    expect(find.text('Sonara'), findsOneWidget);
    final materialApp = tester.widget<MaterialApp>(find.byType(MaterialApp));
    expect(materialApp.theme!.colorScheme.primary, const Color(0xFF8AB4F8));
  });
}
