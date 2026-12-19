import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:sonara/app.dart';
import 'package:sonara/core/config/supabase_config.dart';
import 'package:sonara/core/providers.dart';
import 'package:sonara/features/auth/domain/auth_gateway.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';
import 'package:sonara/features/auth/presentation/auth_providers.dart';
import 'package:sonara/features/auth/presentation/auth_screen.dart';

class FakeAuthGateway implements AuthGateway {
  @override
  Future<AuthSession?> currentSession() async => null;

  @override
  Future<AuthUser> signIn(String email, String password) async {
    return AuthUser(userId: 'u1', email: email);
  }

  @override
  Future<AuthUser> signUp(String email, String password) async {
    return AuthUser(userId: 'u1', email: email);
  }

  @override
  Future<void> signOut() async {}
}

const _configured = SupabaseConfig(
  url: 'https://example.supabase.co',
  anonKey: 'anon-key',
);

void main() {
  testWidgets('SonaraApp renders Sonara with the default theme', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({});
    final prefs = await SharedPreferences.getInstance();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sharedPreferencesProvider.overrideWithValue(prefs),
          supabaseConfigProvider.overrideWithValue(_configured),
          authGatewayProvider.overrideWithValue(FakeAuthGateway()),
        ],
        child: const SonaraApp(),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.byType(AuthScreen), findsOneWidget);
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
        overrides: [
          sharedPreferencesProvider.overrideWithValue(prefs),
          supabaseConfigProvider.overrideWithValue(_configured),
          authGatewayProvider.overrideWithValue(FakeAuthGateway()),
        ],
        child: const SonaraApp(),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.byType(AuthScreen), findsOneWidget);
    expect(find.text('Sonara'), findsOneWidget);
    final materialApp = tester.widget<MaterialApp>(find.byType(MaterialApp));
    expect(materialApp.theme!.colorScheme.primary, const Color(0xFF8AB4F8));
  });
}
