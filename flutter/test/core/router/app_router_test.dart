import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:sonara/app.dart';
import 'package:sonara/core/config/supabase_config.dart';
import 'package:sonara/core/providers.dart';
import 'package:sonara/core/router/app_router.dart';
import 'package:sonara/features/auth/domain/auth_gateway.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';
import 'package:sonara/features/auth/presentation/auth_providers.dart';
import 'package:sonara/features/auth/presentation/auth_screen.dart';
import 'package:sonara/features/history/domain/history_entry.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/history/presentation/history_screen.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/library/presentation/library_screen.dart';
import 'package:sonara/features/library/presentation/playlist_detail_screen.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';
import 'package:sonara/features/search/presentation/search_screen.dart';
import 'package:sonara/features/settings/presentation/settings_screen.dart';
import 'package:sonara/features/upload/presentation/upload_providers.dart';
import 'package:sonara/features/upload/presentation/upload_screen.dart';

import '../../features/player/support/player_fakes.dart';
import '../../features/upload/support/upload_fakes.dart';

class FakeAuthGateway implements AuthGateway {
  FakeAuthGateway({this.session});

  AuthSession? session;
  Completer<AuthSession?>? currentSessionCompleter;
  int currentSessionCalls = 0;
  int signOutCalls = 0;

  @override
  Future<AuthSession?> currentSession() async {
    currentSessionCalls++;
    final pending = currentSessionCompleter;
    if (pending != null) return pending.future;
    return session;
  }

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
    session = null;
  }
}

const _configured = SupabaseConfig(
  url: 'https://example.supabase.co',
  anonKey: 'anon-key',
);

const signedIn = AuthSession(userId: 'u1', email: 'demo@sonara.app');

Future<ProviderContainer> pumpApp(
  WidgetTester tester, {
  AuthSession? session,
  FakeAuthGateway? gateway,
  FakeHistoryRepository? historyRepository,
}) async {
  SharedPreferences.setMockInitialValues({});
  final prefs = await SharedPreferences.getInstance();
  final fakeGateway = gateway ?? FakeAuthGateway(session: session);
  final engine = FakePlaybackEngine();
  addTearDown(engine.dispose);
  final playlistRepo = FakePlaylistRepository()
    ..playlists = [const Playlist(playlistId: 'p1', title: 'Mix')];
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        sharedPreferencesProvider.overrideWithValue(prefs),
        supabaseConfigProvider.overrideWithValue(_configured),
        authGatewayProvider.overrideWithValue(fakeGateway),
        playbackEngineProvider.overrideWithValue(engine),
        trackRepositoryProvider.overrideWithValue(FakeTrackRepository()),
        playlistRepositoryProvider.overrideWithValue(playlistRepo),
        historyRepositoryProvider.overrideWithValue(
          historyRepository ?? FakeHistoryRepository(),
        ),
        mediaFileReaderProvider.overrideWithValue(FakeMediaFileReader()),
      ],
      child: const SonaraApp(),
    ),
  );
  return ProviderScope.containerOf(
    tester.element(find.byType(SonaraApp)),
    listen: false,
  );
}

Finder navLabel(String label) {
  return find.descendant(
    of: find.byType(NavigationBar),
    matching: find.text(label),
  );
}

void main() {
  testWidgets('signed out user is redirected to AuthScreen', (tester) async {
    await pumpApp(tester, session: null);
    await tester.pumpAndSettle();
    expect(find.byType(AuthScreen), findsOneWidget);
    expect(find.byType(NavigationBar), findsNothing);
  });

  testWidgets(
    'signed in user lands on /library with 5 single-line labels at 360dp',
    (tester) async {
      tester.view.physicalSize = const Size(360 * 3, 640 * 3);
      tester.view.devicePixelRatio = 3;
      addTearDown(tester.view.reset);
      await pumpApp(tester, session: signedIn);
      await tester.pumpAndSettle();
      expect(find.byType(LibraryScreen), findsOneWidget);
      expect(find.byKey(const ValueKey('screen-library')), findsNothing);
      expect(find.byType(NavigationBar), findsOneWidget);
      for (final label in [
        'Library',
        'Playing',
        'Search',
        'History',
        'Settings',
      ]) {
        expect(navLabel(label), findsOneWidget);
        expect(
          tester.getSize(navLabel(label)).height,
          lessThan(20),
          reason: '$label must not wrap',
        );
      }
    },
  );

  testWidgets(
    'tabs switch branches and nested library routes keep the bottom bar',
    (tester) async {
      final container = await pumpApp(tester, session: signedIn);
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const ValueKey('nav-search')));
      await tester.pumpAndSettle();
      expect(find.byType(SearchScreen), findsOneWidget);
      expect(find.byKey(const ValueKey('screen-search')), findsNothing);
      container.read(routerProvider).go('/library/upload');
      await tester.pumpAndSettle();
      expect(find.byType(UploadScreen), findsOneWidget);
      expect(find.byKey(const ValueKey('screen-upload')), findsNothing);
      expect(find.byType(NavigationBar), findsOneWidget);
      container.read(routerProvider).go('/library/playlists/p1');
      await tester.pumpAndSettle();
      expect(find.byType(PlaylistDetailScreen), findsOneWidget);
      expect(
        find.byKey(const ValueKey('screen-playlist-detail')),
        findsNothing,
      );
      expect(find.text('Mix'), findsWidgets);
      expect(find.byType(NavigationBar), findsOneWidget);
    },
  );

  testWidgets('history tab shows HistoryScreen with repository entries', (
    tester,
  ) async {
    final history = FakeHistoryRepository()
      ..entries = [
        HistoryEntry(
          track: const Track(
            videoId: 'h1',
            title: 'History Track',
            artist: 'History Artist',
            durationMs: 125000,
          ),
          playedAt: '2026-12-18T10:30:00',
        ),
      ];
    await pumpApp(
      tester,
      session: signedIn,
      historyRepository: history,
    );
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('nav-history')));
    await tester.pumpAndSettle();

    expect(find.byType(HistoryScreen), findsOneWidget);
    expect(find.byKey(const ValueKey('screen-history')), findsNothing);
    expect(find.text('History Track'), findsOneWidget);
    expect(find.text('History Artist'), findsOneWidget);
    expect(find.byKey(const Key('history-row-0')), findsOneWidget);
  });

  testWidgets('settings tab shows SettingsScreen with account and version', (
    tester,
  ) async {
    await pumpApp(tester, session: signedIn);
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('nav-settings')));
    await tester.pumpAndSettle();

    expect(find.byType(SettingsScreen), findsOneWidget);
    expect(find.byKey(const ValueKey('screen-settings')), findsNothing);
    expect(find.text('demo@sonara.app'), findsOneWidget);
    expect(find.text('Version 1.0.0'), findsOneWidget);
    expect(find.byType(NavigationBar), findsOneWidget);
  });

  testWidgets('signOut redirects back to AuthScreen', (tester) async {
    final container = await pumpApp(tester, session: signedIn);
    await tester.pumpAndSettle();
    await container.read(sessionControllerProvider.notifier).signOut();
    await tester.pumpAndSettle();
    expect(find.byType(AuthScreen), findsOneWidget);
    expect(find.byType(NavigationBar), findsNothing);
  });

  testWidgets('auth loading shows spinner on login route then redirects', (
    tester,
  ) async {
    final gateway = FakeAuthGateway()
      ..currentSessionCompleter = Completer<AuthSession?>();
    await pumpApp(tester, gateway: gateway);
    await tester.pump();
    expect(find.byType(AuthScreen), findsOneWidget);
    expect(find.byType(CircularProgressIndicator), findsOneWidget);
    expect(find.byType(NavigationBar), findsNothing);

    gateway.currentSessionCompleter!.complete(signedIn);
    await tester.pumpAndSettle();
    expect(find.byType(LibraryScreen), findsOneWidget);
    expect(find.byType(NavigationBar), findsOneWidget);
  });
}
