import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/theme/app_theme_data.dart';
import 'package:sonara/features/auth/presentation/auth_providers.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/library/presentation/library_screen.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';

import '../player/support/player_fakes.dart';

Track track(
  String id, {
  int durationMs = 100000,
  bool isLiked = false,
  String? thumbnailUrl,
  String? ownerId,
}) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: durationMs,
    thumbnailUrl: thumbnailUrl,
    isLiked: isLiked,
    ownerId: ownerId,
  );
}

void main() {
  late FakePlaybackEngine engine;
  late FakeTrackRepository trackRepo;
  late FakePlaylistRepository playlistRepo;
  late FakeHistoryRepository history;

  setUp(() {
    engine = FakePlaybackEngine();
    trackRepo = FakeTrackRepository();
    playlistRepo = FakePlaylistRepository();
    history = FakeHistoryRepository();
  });

  tearDown(() async {
    await engine.dispose();
  });

  Future<ProviderContainer> pumpLibrary(
    WidgetTester tester, {
    Size size = const Size(390, 844),
    String? currentUserId = 'me',
  }) async {
    tester.view.physicalSize = Size(size.width * 3, size.height * 3);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          playbackEngineProvider.overrideWithValue(engine),
          trackRepositoryProvider.overrideWithValue(trackRepo),
          playlistRepositoryProvider.overrideWithValue(playlistRepo),
          historyRepositoryProvider.overrideWithValue(history),
          currentUserIdProvider.overrideWithValue(currentUserId),
        ],
        child: MaterialApp(
          theme: buildThemeData(AppTheme.youtubeMusic),
          home: const LibraryScreen(),
        ),
      ),
    );
    await tester.pumpAndSettle();
    return ProviderScope.containerOf(
      tester.element(find.byType(LibraryScreen)),
      listen: false,
    );
  }

  Future<(ProviderContainer, GoRouter)> pumpLibraryRouter(
    WidgetTester tester, {
    String? currentUserId = 'me',
  }) async {
    tester.view.physicalSize = const Size(390 * 3, 844 * 3);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    final router = GoRouter(
      initialLocation: '/library',
      routes: [
        GoRoute(path: '/library', builder: (_, _) => const LibraryScreen()),
        GoRoute(
          path: '/library/playlists/:id',
          builder: (_, state) =>
              Scaffold(body: Text('detail-${state.pathParameters['id']}')),
        ),
      ],
    );
    addTearDown(router.dispose);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          playbackEngineProvider.overrideWithValue(engine),
          trackRepositoryProvider.overrideWithValue(trackRepo),
          playlistRepositoryProvider.overrideWithValue(playlistRepo),
          historyRepositoryProvider.overrideWithValue(history),
          currentUserIdProvider.overrideWithValue(currentUserId),
        ],
        child: MaterialApp.router(
          theme: buildThemeData(AppTheme.youtubeMusic),
          routerConfig: router,
        ),
      ),
    );
    await tester.pumpAndSettle();
    final container = ProviderScope.containerOf(
      tester.element(find.byType(LibraryScreen)),
      listen: false,
    );
    return (container, router);
  }

  testWidgets(
    'Songs tab lists tracks, Play all plays queue, Shuffle plays shuffled',
    (tester) async {
      trackRepo
        ..tracks = [track('a'), track('b')]
        ..liked = [track('a', isLiked: true)];
      final container = await pumpLibrary(tester);

      expect(find.text('Library'), findsOneWidget);
      expect(find.text('Songs'), findsOneWidget);
      expect(find.text('Liked'), findsOneWidget);
      expect(find.text('Playlists'), findsOneWidget);
      expect(find.text('Track a'), findsOneWidget);
      expect(find.text('Track b'), findsOneWidget);
      expect(find.text('Artist a'), findsOneWidget);
      expect(find.text('1:40'), findsNWidgets(2));

      await tester.tap(find.text('Play all'));
      await tester.pumpAndSettle();

      var state = container.read(playerControllerProvider);
      expect(engine.playCalls, 1);
      expect(state.track!.videoId, 'a');
      expect(state.queue.map((t) => t.videoId), ['a', 'b']);
      expect(state.currentIndex, 0);
      expect(state.isPlaying, isTrue);

      await tester.tap(find.text('Track b'));
      await tester.pumpAndSettle();
      state = container.read(playerControllerProvider);
      expect(state.track!.videoId, 'b');
      expect(state.currentIndex, 1);
      expect(state.queue.map((t) => t.videoId), ['a', 'b']);
      expect(engine.playCalls, 2);

      await tester.tap(find.text('Shuffle'));
      await tester.pumpAndSettle();
      state = container.read(playerControllerProvider);
      expect(state.shuffle, isTrue);
      expect(state.track, isNotNull);
      expect(state.track!.videoId, isIn(['a', 'b']));
      expect(state.queue.map((t) => t.videoId).toSet(), {'a', 'b'});
      expect(engine.playCalls, greaterThanOrEqualTo(3));
      expect(engine.setQueueCalls.last.items.map((i) => i.trackId).toSet(), {
        'a',
        'b',
      });
    },
  );

  testWidgets(
    'delete song asks confirmation; Cancel keeps row, Delete removes it and calls repository',
    (tester) async {
      trackRepo
        ..tracks = [track('a', ownerId: 'me'), track('b', ownerId: 'me')]
        ..liked = [track('a', isLiked: true)];
      await pumpLibrary(tester);

      await tester.tap(find.byTooltip('Delete song').first);
      await tester.pumpAndSettle();
      expect(find.text('Delete song?'), findsOneWidget);
      expect(
        find.text(
          '"Track a" will be removed from your library, along with its audio file.',
        ),
        findsOneWidget,
      );
      expect(find.byKey(const Key('confirm-dialog-cancel')), findsOneWidget);
      expect(find.byKey(const Key('confirm-dialog-confirm')), findsOneWidget);
      expect(find.text('Cancel'), findsOneWidget);
      expect(find.text('Delete'), findsOneWidget);

      await tester.tap(find.byKey(const Key('confirm-dialog-cancel')));
      await tester.pumpAndSettle();
      expect(find.text('Delete song?'), findsNothing);
      expect(find.text('Track a'), findsOneWidget);
      expect(trackRepo.deletedTracks, isEmpty);

      await tester.tap(find.byTooltip('Delete song').first);
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('confirm-dialog-confirm')));
      await tester.pumpAndSettle();
      expect(trackRepo.deletedTracks.single.videoId, 'a');
      expect(find.text('Track a'), findsNothing);
      expect(find.text('Track b'), findsOneWidget);
    },
  );

  testWidgets('delete song failure keeps row and shows error snackbar', (
    tester,
  ) async {
    trackRepo
      ..tracks = [track('a', ownerId: 'me')]
      ..failDeleteTrack = true;
    await pumpLibrary(tester);

    await tester.tap(find.byTooltip('Delete song'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('confirm-dialog-confirm')));
    await tester.pumpAndSettle();

    expect(find.text('Track a'), findsOneWidget);
    expect(find.text('Could not delete this song.'), findsOneWidget);
    expect(find.text('Dismiss'), findsOneWidget);
  });

  testWidgets('hides delete button for songs owned by other users', (
    tester,
  ) async {
    trackRepo
      ..tracks = [
        track('mine', ownerId: 'me'),
        track('other', ownerId: 'someone-else'),
        track('legacy'),
      ]
      ..liked = [];
    await pumpLibrary(tester);

    expect(find.text('Track mine'), findsOneWidget);
    expect(find.text('Track other'), findsOneWidget);
    expect(find.text('Track legacy'), findsOneWidget);
    expect(find.byTooltip('Delete song'), findsOneWidget);

    await tester.tap(find.byTooltip('Delete song'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('confirm-dialog-confirm')));
    await tester.pumpAndSettle();
    expect(trackRepo.deletedTracks.single.videoId, 'mine');
    expect(find.text('Track other'), findsOneWidget);
  });

  testWidgets('hides delete buttons when current user is unknown', (
    tester,
  ) async {
    trackRepo
      ..tracks = [track('a', ownerId: 'me')]
      ..liked = [];
    await pumpLibrary(tester, currentUserId: null);

    expect(find.byTooltip('Delete song'), findsNothing);
  });

  testWidgets('Liked tab shows empty state', (tester) async {
    await pumpLibrary(tester);
    await tester.tap(find.text('Liked'));
    await tester.pumpAndSettle();

    expect(
      find.text(
        'No liked songs yet. Tap the like button on Now Playing to save one.',
      ),
      findsOneWidget,
    );
  });

  testWidgets('Liked tab tap plays liked queue and swipe unlike removes row', (
    tester,
  ) async {
    trackRepo.tracks = [track('a', isLiked: true), track('b', isLiked: true)];
    final container = await pumpLibrary(tester);
    await tester.tap(find.text('Liked'));
    await tester.pumpAndSettle();

    expect(find.text('Track a'), findsOneWidget);
    expect(find.byTooltip('Remove from liked songs'), findsNWidgets(2));
    expect(find.text('Play all'), findsOneWidget);
    expect(find.text('Shuffle'), findsOneWidget);

    await tester.tap(find.text('Track b'));
    await tester.pumpAndSettle();
    var state = container.read(playerControllerProvider);
    expect(state.track!.videoId, 'b');
    expect(state.queue.map((t) => t.videoId), ['a', 'b']);
    expect(state.currentIndex, 1);

    await tester.drag(
      find.byKey(const ValueKey('liked-a')),
      const Offset(-500, 0),
    );
    await tester.pumpAndSettle();

    expect(trackRepo.setLikedCalls.single, ('a', false));
    expect(find.text('Track a'), findsNothing);
    expect(find.text('Track b'), findsOneWidget);
    state = container.read(playerControllerProvider);
    expect(state.track!.videoId, 'b');
    final snapshot = container.read(libraryControllerProvider).value!;
    expect(snapshot.liked.map((t) => t.videoId), ['b']);
  });

  testWidgets('Liked tab unlike failure restores row and shows snackbar', (
    tester,
  ) async {
    trackRepo
      ..tracks = [track('a', isLiked: true)]
      ..failSetLiked = true;
    final container = await pumpLibrary(tester);
    await tester.tap(find.text('Liked'));
    await tester.pumpAndSettle();

    await tester.drag(
      find.byKey(const ValueKey('liked-a')),
      const Offset(-500, 0),
    );
    await tester.pumpAndSettle();

    expect(trackRepo.setLikedCalls.single, ('a', false));
    expect(find.text('Track a'), findsOneWidget);
    expect(
      container
          .read(libraryControllerProvider)
          .value!
          .liked
          .map((t) => t.videoId),
      ['a'],
    );
    expect(find.text('Could not update like.'), findsOneWidget);
    expect(find.text('Dismiss'), findsOneWidget);

    await tester.tap(find.text('Dismiss'));
    await tester.pumpAndSettle();
    expect(find.byType(SnackBar), findsNothing);
  });

  testWidgets(
    'play failure shows error snackbar and Dismiss clears player error',
    (tester) async {
      trackRepo
        ..tracks = [track('a')]
        ..urls.clear();
      final container = await pumpLibrary(tester);

      await tester.tap(find.text('Play all'));
      await tester.pumpAndSettle();

      expect(
        container.read(playerControllerProvider).error,
        'Could not play this song.',
      );
      expect(find.byType(SnackBar), findsOneWidget);
      expect(find.text('Could not play this song.'), findsOneWidget);
      expect(find.text('Dismiss'), findsOneWidget);

      await tester.tap(find.text('Dismiss'));
      await tester.pumpAndSettle();
      expect(container.read(playerControllerProvider).error, isNull);
      expect(find.byType(SnackBar), findsNothing);
    },
  );

  testWidgets(
    'Playlists tab shows empty state, create dialog disabled when blank, creates and pushes detail route',
    (tester) async {
      final (container, router) = await pumpLibraryRouter(tester);
      await tester.tap(find.text('Playlists'));
      await tester.pumpAndSettle();

      expect(
        find.text('No playlists yet. Tap + to create one.'),
        findsOneWidget,
      );
      expect(find.byKey(const Key('new-playlist-fab')), findsOneWidget);

      await tester.tap(find.byKey(const Key('new-playlist-fab')));
      await tester.pumpAndSettle();
      expect(find.text('New playlist'), findsOneWidget);
      expect(find.byKey(const Key('playlist-title-field')), findsOneWidget);
      expect(
        find.byKey(const Key('playlist-description-field')),
        findsOneWidget,
      );
      final createFinder = find.widgetWithText(FilledButton, 'Create');
      expect(createFinder, findsOneWidget);
      expect(tester.widget<FilledButton>(createFinder).onPressed, isNull);

      await tester.enterText(
        find.byKey(const Key('playlist-title-field')),
        '   ',
      );
      await tester.pump();
      expect(tester.widget<FilledButton>(createFinder).onPressed, isNull);

      await tester.enterText(
        find.byKey(const Key('playlist-title-field')),
        'Chill Mix',
      );
      await tester.enterText(
        find.byKey(const Key('playlist-description-field')),
        'Late night',
      );
      await tester.pump();
      expect(tester.widget<FilledButton>(createFinder).onPressed, isNotNull);

      await tester.tap(createFinder);
      await tester.pumpAndSettle();

      expect(playlistRepo.createCalls.single, ('Chill Mix', 'Late night'));
      expect(find.text('detail-p1'), findsOneWidget);
      expect(find.text('New playlist'), findsNothing);

      router.pop();
      await tester.pumpAndSettle();
      expect(find.text('Chill Mix'), findsOneWidget);
      expect(playlistRepo.getPlaylistsCalls, 2);
      expect(
        container.read(libraryControllerProvider).value!.playlists.single.title,
        'Chill Mix',
      );
    },
  );

  testWidgets(
    'create playlist failure shows error inside dialog and keeps it open',
    (tester) async {
      playlistRepo.failCreate = true;
      await pumpLibrary(tester);
      await tester.tap(find.text('Playlists'));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('new-playlist-fab')));
      await tester.pumpAndSettle();

      await tester.enterText(
        find.byKey(const Key('playlist-title-field')),
        'Broken',
      );
      await tester.pump();
      await tester.tap(find.widgetWithText(FilledButton, 'Create'));
      await tester.pumpAndSettle();

      expect(playlistRepo.createCalls.single, ('Broken', null));
      expect(find.text('Could not create playlist.'), findsOneWidget);
      expect(find.text('New playlist'), findsOneWidget);
    },
  );

  testWidgets('delete playlist asks confirmation and removes card', (
    tester,
  ) async {
    playlistRepo.playlists = [
      const Playlist(playlistId: 'p1', title: 'Mix', trackCount: 2),
      const Playlist(playlistId: 'p2', title: 'Solo', trackCount: 1),
    ];
    await pumpLibrary(tester);
    await tester.tap(find.text('Playlists'));
    await tester.pumpAndSettle();

    expect(find.byKey(const ValueKey('playlist-p1')), findsOneWidget);
    expect(find.byKey(const ValueKey('playlist-p2')), findsOneWidget);
    expect(find.text('2 tracks'), findsOneWidget);
    expect(find.text('1 track'), findsOneWidget);
    expect(find.byIcon(Icons.queue_music), findsNWidgets(2));

    await tester.tap(find.byTooltip('Delete playlist').first);
    await tester.pumpAndSettle();
    expect(find.text('Delete playlist?'), findsOneWidget);
    expect(
      find.text('"Mix" and its track list will be removed.'),
      findsOneWidget,
    );
    await tester.tap(find.byKey(const Key('confirm-dialog-cancel')));
    await tester.pumpAndSettle();
    expect(find.text('Mix'), findsOneWidget);
    expect(playlistRepo.deleteCalls, isEmpty);

    await tester.tap(find.byTooltip('Delete playlist').first);
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('confirm-dialog-confirm')));
    await tester.pumpAndSettle();
    expect(playlistRepo.deleteCalls.single, 'p1');
    expect(find.text('Mix'), findsNothing);
    expect(find.text('Solo'), findsOneWidget);
  });

  testWidgets('delete playlist failure keeps card and shows error snackbar', (
    tester,
  ) async {
    playlistRepo
      ..playlists = [const Playlist(playlistId: 'p1', title: 'Mix')]
      ..failDelete = true;
    await pumpLibrary(tester);
    await tester.tap(find.text('Playlists'));
    await tester.pumpAndSettle();

    await tester.tap(find.byTooltip('Delete playlist'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('confirm-dialog-confirm')));
    await tester.pumpAndSettle();

    expect(find.text('Mix'), findsOneWidget);
    expect(find.text('Could not delete this playlist.'), findsOneWidget);
  });

  testWidgets('Upload FAB visible on Songs/Liked and hidden on Playlists tab', (
    tester,
  ) async {
    await pumpLibrary(tester);
    expect(find.byKey(const Key('upload-fab')), findsOneWidget);
    expect(find.byKey(const Key('new-playlist-fab')), findsNothing);

    await tester.tap(find.text('Liked'));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('upload-fab')), findsOneWidget);
    expect(find.byKey(const Key('new-playlist-fab')), findsNothing);

    await tester.tap(find.text('Playlists'));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('upload-fab')), findsNothing);
    expect(find.byKey(const Key('new-playlist-fab')), findsOneWidget);
  });

  testWidgets('load failure shows fallback message and Retry reloads', (
    tester,
  ) async {
    trackRepo
      ..tracks = [track('a')]
      ..failGetTracks = true;
    await pumpLibrary(tester);

    expect(find.text('Could not load your library.'), findsOneWidget);
    expect(find.text('Retry'), findsOneWidget);

    trackRepo.failGetTracks = false;
    await tester.tap(find.text('Retry'));
    await tester.pumpAndSettle();
    expect(find.text('Track a'), findsOneWidget);
    expect(find.text('Could not load your library.'), findsNothing);
  });

  testWidgets(
    'refresh keeps existing data visible while loading and resumes refresh',
    (tester) async {
      trackRepo.tracks = [track('a')];
      final container = await pumpLibrary(tester);
      expect(find.text('Track a'), findsOneWidget);
      final callsBefore = trackRepo.getTracksCalls;

      final gate = Completer<void>();
      trackRepo.blockNextGetTracks = gate;
      final refresh = container
          .read(libraryControllerProvider.notifier)
          .refresh();
      await tester.pump();

      expect(find.text('Track a'), findsOneWidget);
      expect(find.byType(CircularProgressIndicator), findsNothing);
      gate.complete();
      await refresh;
      await tester.pumpAndSettle();
      expect(trackRepo.getTracksCalls, callsBefore + 1);

      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      await tester.pumpAndSettle();
      expect(trackRepo.getTracksCalls, callsBefore + 2);
    },
  );
}
