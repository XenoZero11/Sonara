import 'dart:async';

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
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';
import 'package:sonara/features/settings/presentation/settings_screen.dart';
import 'package:sonara/features/upload/presentation/upload_providers.dart';

import '../player/support/player_fakes.dart';
import '../upload/support/upload_fakes.dart';

class FakeAuthGateway implements AuthGateway {
  FakeAuthGateway({this.session});

  AuthSession? session;
  int signOutCalls = 0;
  Completer<void>? signOutCompleter;
  Object? signOutError;

  @override
  Future<AuthSession?> currentSession() async => session;

  @override
  Future<AuthUser> signIn(String email, String password) async {
    return AuthUser(userId: 'u1', email: email);
  }

  @override
  Future<AuthUser> signUp(String email, String password) async {
    return AuthUser(userId: 'u1', email: email);
  }

  @override
  Future<void> signOut() async {
    signOutCalls++;
    final pending = signOutCompleter;
    if (pending != null) await pending.future;
    final error = signOutError;
    if (error != null) throw error;
    session = null;
  }
}

const _configured = SupabaseConfig(
  url: 'https://example.supabase.co',
  anonKey: 'anon-key',
);

const _signedIn = AuthSession(userId: 'u1', email: 'demo@sonara.app');

Future<ProviderContainer> pumpSettingsApp(
  WidgetTester tester, {
  required SharedPreferences prefs,
  required FakeAuthGateway gateway,
  required FakePlaybackEngine engine,
}) async {
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        sharedPreferencesProvider.overrideWithValue(prefs),
        supabaseConfigProvider.overrideWithValue(_configured),
        authGatewayProvider.overrideWithValue(gateway),
        playbackEngineProvider.overrideWithValue(engine),
        trackRepositoryProvider.overrideWithValue(FakeTrackRepository()),
        playlistRepositoryProvider.overrideWithValue(FakePlaylistRepository()),
        historyRepositoryProvider.overrideWithValue(FakeHistoryRepository()),
        mediaFileReaderProvider.overrideWithValue(FakeMediaFileReader()),
      ],
      child: const SonaraApp(),
    ),
  );
  await tester.pumpAndSettle();
  await tester.tap(find.byKey(const ValueKey('nav-settings')));
  await tester.pumpAndSettle();
  return ProviderScope.containerOf(
    tester.element(find.byType(SonaraApp)),
    listen: false,
  );
}

void main() {
  testWidgets('shows account email, theme radio labels/descriptions, and version', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({});
    final prefs = await SharedPreferences.getInstance();
    final gateway = FakeAuthGateway(session: _signedIn);
    final engine = FakePlaybackEngine();
    addTearDown(engine.dispose);

    await pumpSettingsApp(
      tester,
      prefs: prefs,
      gateway: gateway,
      engine: engine,
    );

    expect(find.byType(SettingsScreen), findsOneWidget);
    expect(find.text('Account'), findsOneWidget);
    expect(find.text('demo@sonara.app'), findsOneWidget);
    expect(find.text('Signed in with Supabase'), findsOneWidget);
    expect(find.text('Theme'), findsOneWidget);
    expect(find.text('Red Themes'), findsOneWidget);
    expect(
      find.text('Dark theme with vibrant red accents'),
      findsOneWidget,
    );
    expect(find.text('Blue Themes'), findsOneWidget);
    expect(
      find.text('Midnight dark theme with sapphire blue accents'),
      findsOneWidget,
    );
    expect(find.text('About'), findsOneWidget);
    expect(find.text('Sonara'), findsOneWidget);
    expect(find.text('Version 1.0.2'), findsOneWidget);
    expect(find.text('Log out'), findsOneWidget);
    expect(
      find.byKey(const ValueKey('theme-youtube-music')),
      findsOneWidget,
    );
    expect(find.byKey(const ValueKey('theme-dark')), findsOneWidget);
    expect(find.byKey(const Key('logout-button')), findsOneWidget);
  });

  testWidgets('selecting Dark updates theme and persists dark_no_red', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({});
    final prefs = await SharedPreferences.getInstance();
    final gateway = FakeAuthGateway(session: _signedIn);
    final engine = FakePlaybackEngine();
    addTearDown(engine.dispose);

    await pumpSettingsApp(
      tester,
      prefs: prefs,
      gateway: gateway,
      engine: engine,
    );

    await tester.tap(find.byKey(const ValueKey('theme-dark')));
    await tester.pumpAndSettle();

    expect(prefs.getString('theme'), 'dark_no_red');
    final app = tester.widget<MaterialApp>(find.byType(MaterialApp));
    expect(app.theme!.colorScheme.primary, const Color(0xFF3B82F6));
  });

  testWidgets(
    'log out shows Logging out…, stops playback, signs out, and redirects to AuthScreen',
    (tester) async {
      SharedPreferences.setMockInitialValues({});
      final prefs = await SharedPreferences.getInstance();
      final gateway = FakeAuthGateway(session: _signedIn);
      final engine = FakePlaybackEngine();
      addTearDown(engine.dispose);

      final container = await pumpSettingsApp(
        tester,
        prefs: prefs,
        gateway: gateway,
        engine: engine,
      );

      await container
          .read(playerControllerProvider.notifier)
          .playTrack(
            const Track(
              videoId: 'a',
              title: 'Track A',
              artist: 'Artist A',
              durationMs: 100000,
            ),
          );
      await tester.pump();
      expect(find.byKey(const ValueKey('mini-player-bar')), findsOneWidget);

      gateway.signOutCompleter = Completer<void>();
      await tester.scrollUntilVisible(
        find.byKey(const Key('logout-button')),
        200,
        scrollable: find.byType(Scrollable).first,
      );
      await tester.tap(find.byKey(const Key('logout-button')));
      await tester.pump();

      expect(find.text('Logging out…'), findsOneWidget);
      expect(find.text('Log out'), findsNothing);
      final button = tester.widget<FilledButton>(
        find.byKey(const Key('logout-button')),
      );
      expect(button.onPressed, isNull);
      expect(engine.stopCalls, 1);
      expect(gateway.signOutCalls, 1);
      expect(find.byType(CircularProgressIndicator), findsOneWidget);

      gateway.signOutCompleter!.complete();
      await tester.pumpAndSettle();

      expect(find.byType(AuthScreen), findsOneWidget);
      expect(engine.stopCalls, 1);
      expect(gateway.signOutCalls, 1);
    },
  );

  testWidgets(
    'log out still clears local session and redirects when remote signOut fails',
    (tester) async {
      SharedPreferences.setMockInitialValues({});
      final prefs = await SharedPreferences.getInstance();
      final gateway = FakeAuthGateway(session: _signedIn)
        ..signOutError = Exception('network');
      final engine = FakePlaybackEngine();
      addTearDown(engine.dispose);

      final container = await pumpSettingsApp(
        tester,
        prefs: prefs,
        gateway: gateway,
        engine: engine,
      );

      await container
          .read(playerControllerProvider.notifier)
          .playTrack(
            const Track(
              videoId: 'a',
              title: 'Track A',
              artist: 'Artist A',
              durationMs: 100000,
            ),
          );
      await tester.pump();
      expect(find.byKey(const ValueKey('mini-player-bar')), findsOneWidget);

      await tester.scrollUntilVisible(
        find.byKey(const Key('logout-button')),
        200,
        scrollable: find.byType(Scrollable).first,
      );
      await tester.tap(find.byKey(const Key('logout-button')));
      await tester.pumpAndSettle();

      expect(find.byType(AuthScreen), findsOneWidget);
      expect(engine.stopCalls, 1);
      expect(gateway.signOutCalls, 1);
      expect(tester.takeException(), isNull);
    },
  );
}
