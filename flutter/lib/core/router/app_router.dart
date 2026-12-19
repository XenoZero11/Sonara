import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'package:sonara/core/navigation/app_shell.dart';
import 'package:sonara/core/navigation/placeholder_screen.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';
import 'package:sonara/features/auth/presentation/auth_providers.dart';
import 'package:sonara/features/auth/presentation/auth_screen.dart';
import 'package:sonara/features/library/presentation/library_screen.dart';
import 'package:sonara/features/library/presentation/playlist_detail_screen.dart';
import 'package:sonara/features/player/presentation/now_playing_screen.dart';

GoRouter createAppRouter({
  required Listenable refreshListenable,
  required AuthState Function() readAuthState,
}) {
  return GoRouter(
    initialLocation: '/library',
    refreshListenable: refreshListenable,
    redirect: (context, state) {
      final auth = readAuthState();
      final onLogin = state.matchedLocation == '/login';
      if (auth is AuthSignedIn) return onLogin ? '/library' : null;
      return onLogin ? null : '/login';
    },
    routes: [
      GoRoute(path: '/login', builder: (_, _) => const AuthScreen()),
      StatefulShellRoute.indexedStack(
        builder: (_, _, shell) => AppShell(navigationShell: shell),
        branches: [
          StatefulShellBranch(
            routes: [
              GoRoute(
                path: '/library',
                builder: (_, _) => const LibraryScreen(),
                routes: [
                  GoRoute(
                    path: 'upload',
                    builder: (_, _) => const PlaceholderScreen(
                      title: 'Upload',
                      keyName: 'upload',
                    ),
                  ),
                  GoRoute(
                    path: 'playlists/:id',
                    builder: (_, state) => PlaylistDetailScreen(
                      playlistId: state.pathParameters['id']!,
                    ),
                  ),
                ],
              ),
            ],
          ),
          StatefulShellBranch(
            routes: [
              GoRoute(
                path: '/playing',
                builder: (_, _) => const NowPlayingScreen(),
              ),
            ],
          ),
          StatefulShellBranch(
            routes: [
              GoRoute(
                path: '/search',
                builder: (_, _) =>
                    const PlaceholderScreen(title: 'Search', keyName: 'search'),
              ),
            ],
          ),
          StatefulShellBranch(
            routes: [
              GoRoute(
                path: '/history',
                builder: (_, _) => const PlaceholderScreen(
                  title: 'History',
                  keyName: 'history',
                ),
              ),
            ],
          ),
          StatefulShellBranch(
            routes: [
              GoRoute(
                path: '/settings',
                builder: (_, _) => const PlaceholderScreen(
                  title: 'Settings',
                  keyName: 'settings',
                ),
              ),
            ],
          ),
        ],
      ),
    ],
  );
}

final routerProvider = Provider<GoRouter>((ref) {
  final notifier = ValueNotifier<AuthState>(
    ref.read(sessionControllerProvider),
  );
  ref.listen<AuthState>(sessionControllerProvider, (_, next) {
    notifier.value = next;
  });
  final router = createAppRouter(
    refreshListenable: notifier,
    readAuthState: () => notifier.value,
  );
  ref.onDispose(() {
    router.dispose();
    notifier.dispose();
  });
  return router;
});
